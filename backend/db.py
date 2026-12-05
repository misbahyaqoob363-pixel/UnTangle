"""Database & pgvector Persistence Layer for UnTangle.

Supports:
1. Neon PostgreSQL + pgvector (primary production store when DATABASE_URL is configured),
   with psycopg_pool connection pooling, HNSW vector similarity search, and PostgreSQL FTS.
2. Local SQLite + NumPy cosine fallback store (for offline dev / CI / unit tests when DATABASE_URL is unset),
   enforcing identical schemas, user_id/analysis_id isolation, deduplication, and dimension checks.
"""

from __future__ import annotations

import hashlib
import hmac
import json
import math
import os
import re
import secrets
import sqlite3
import threading
import uuid
from pathlib import Path
from typing import Any

import numpy as np

DEFAULT_EMBEDDING_DIM = int(os.getenv("EMBEDDING_DIM", "768"))
MIGRATIONS_DIR = Path(__file__).parent / "migrations"


def _resolve_local_db_path() -> Path:
    if os.getenv("VERCEL") or os.getenv("AWS_LAMBDA_FUNCTION_NAME"):
        return Path("/tmp/untangle_data/untangle_vectors.db")
    candidate = Path(__file__).parent / "data"
    try:
        candidate.mkdir(parents=True, exist_ok=True)
        return candidate / "untangle_vectors.db"
    except OSError:
        return Path("/tmp/untangle_data/untangle_vectors.db")


LOCAL_DB_PATH = _resolve_local_db_path()


class DimensionMismatchError(ValueError):
    """Raised when an embedding vector's dimension does not match the configured schema dimension."""


def _validate_vector(vec: list[float], expected_dim: int) -> list[float]:
    if len(vec) != expected_dim:
        raise DimensionMismatchError(f"Expected {expected_dim}-d vector, got {len(vec)}-d")
    arr = np.asarray(vec, dtype=np.float32)
    norm = float(np.linalg.norm(arr))
    if norm > 0.0 and not math.isclose(norm, 1.0, rel_tol=1e-2):
        arr = arr / norm
    return arr.tolist()


def _cosine_similarity(a: list[float], b: list[float]) -> float:
    va = np.asarray(a, dtype=np.float32)
    vb = np.asarray(b, dtype=np.float32)
    denom = float(np.linalg.norm(va) * np.linalg.norm(vb))
    if denom <= 1e-12:
        return 0.0
    return float(np.dot(va, vb) / denom)


def _fts_token_score(query: str, text: str) -> float:
    q_tokens = set(re.findall(r"\w+", (query or "").lower()))
    if not q_tokens:
        return 0.0
    t_tokens = set(re.findall(r"\w+", (text or "").lower()))
    if not t_tokens:
        return 0.0
    overlap = len(q_tokens & t_tokens)
    return overlap / max(1.0, len(q_tokens))


def _hash_password(password: str) -> str:
    salt = secrets.token_hex(16)
    dk = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt.encode("utf-8"), 120_000).hex()
    return f"pbkdf2_sha256${salt}${dk}"


def _verify_password(password: str, stored: str) -> bool:
    if not stored or "$" not in stored:
        return False
    parts = stored.split("$")
    if len(parts) != 3 or parts[0] != "pbkdf2_sha256":
        return False
    _, salt, expected_hex = parts
    dk = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt.encode("utf-8"), 120_000).hex()
    return hmac.compare_digest(dk, expected_hex)


def validate_password_strength(password: str) -> str | None:
    if len(password or "") < 8:
        return "Password must be at least 8 characters."
    if not any(ch.isdigit() for ch in password):
        return "Password must include at least 1 number."
    if not any(not ch.isalnum() and not ch.isspace() for ch in password):
        return "Password must include at least 1 special character."
    return None


class BaseVectorStore:
    """Abstract contract shared by Neon pgvector store and local fallback store."""

    backend_name: str = "base"

    def ensure_schema(self) -> None: ...

    def get_cached_embedding(
        self, content_hash: str, model_name: str, dimension: int, embedding_version: str, task_type: str
    ) -> list[float] | None: ...

    def get_cached_embeddings_batch(
        self, content_hashes: list[str], model_name: str, dimension: int, embedding_version: str, task_type: str
    ) -> dict[str, list[float]]:
        out: dict[str, list[float]] = {}
        for h in content_hashes:
            vec = self.get_cached_embedding(h, model_name, dimension, embedding_version, task_type)
            if vec is not None:
                out[h] = vec
        return out

    def put_cached_embedding(
        self,
        content_hash: str,
        model_name: str,
        dimension: int,
        embedding_version: str,
        task_type: str,
        embedding: list[float],
        token_estimate: int = 0,
    ) -> None: ...

    def put_cached_embeddings_batch(self, rows: list[dict[str, Any]]) -> None:
        for r in rows:
            self.put_cached_embedding(
                r["content_hash"],
                r["model_name"],
                r["dimension"],
                r["embedding_version"],
                r["task_type"],
                r["embedding"],
                int(r.get("token_estimate", 0)),
            )

    def upsert_message_embeddings(self, rows: list[dict[str, Any]]) -> int: ...

    def upsert_context_embeddings(self, rows: list[dict[str, Any]]) -> int: ...

    def upsert_episode_embeddings(self, rows: list[dict[str, Any]]) -> int: ...

    def upsert_verified_findings(self, rows: list[dict[str, Any]]) -> int: ...

    def search_messages(
        self,
        *,
        user_id: str,
        analysis_id: str,
        query_embedding: list[float],
        query_text: str,
        top_k: int = 10,
        sender_id: str | None = None,
        embedding_model: str | None = None,
        embedding_version: str | None = None,
    ) -> list[dict[str, Any]]: ...

    def search_contexts(
        self,
        *,
        user_id: str,
        analysis_id: str,
        query_embedding: list[float],
        query_text: str,
        top_k: int = 6,
        embedding_model: str | None = None,
        embedding_version: str | None = None,
    ) -> list[dict[str, Any]]: ...

    def search_episodes(
        self,
        *,
        user_id: str,
        analysis_id: str,
        query_embedding: list[float],
        query_text: str,
        top_k: int = 6,
        episode_types: list[str] | None = None,
        embedding_model: str | None = None,
        embedding_version: str | None = None,
    ) -> list[dict[str, Any]]: ...

    def get_verified_findings(
        self, *, user_id: str, analysis_id: str, classification_ids: list[str] | None = None
    ) -> list[dict[str, Any]]: ...

    def count_embeddings(self, *, user_id: str, analysis_id: str) -> dict[str, int]: ...

    def delete_analysis_data(self, *, user_id: str, analysis_id: str) -> dict[str, int]: ...

    def log_usage(
        self,
        *,
        analysis_id: str | None,
        user_id: str | None,
        operation: str,
        model_name: str,
        item_count: int,
        cache_hits: int,
        token_estimate: int,
        latency_ms: float,
    ) -> None: ...


class PostgresVectorStore(BaseVectorStore):
    """Neon PostgreSQL + pgvector implementation with psycopg_pool."""

    backend_name = "neon_pgvector"

    def __init__(self, database_url: str, expected_dim: int = DEFAULT_EMBEDDING_DIM):
        import psycopg
        from psycopg_pool import ConnectionPool
        from pgvector.psycopg import register_vector

        self.database_url = database_url
        self.expected_dim = expected_dim
        self._schema_lock = threading.Lock()
        self._schema_ready = False

        # Bootstrap pgvector extension & schema BEFORE ConnectionPool calls register_vector(conn),
        # otherwise fresh Neon databases fail with "vector type not found in the database".
        with psycopg.connect(database_url, autocommit=True, connect_timeout=10) as boot_conn:
            with boot_conn.cursor() as cur:
                cur.execute("CREATE EXTENSION IF NOT EXISTS pgcrypto;")
                cur.execute("CREATE EXTENSION IF NOT EXISTS vector;")
                sql_file = MIGRATIONS_DIR / "001_pgvector_schema.sql"
                sql = sql_file.read_text("utf-8")
                if self.expected_dim != 768:
                    sql = sql.replace("vector(768)", f"vector({self.expected_dim})")
                cur.execute(sql)
        self._schema_ready = True

        def _configure(conn):
            register_vector(conn)

        self.pool = ConnectionPool(
            conninfo=database_url,
            min_size=1,
            max_size=6,
            configure=_configure,
            kwargs={"autocommit": True},
        )

    def ensure_schema(self) -> None:
        if self._schema_ready:
            return
        with self._schema_lock:
            if self._schema_ready:
                return
            sql_file = MIGRATIONS_DIR / "001_pgvector_schema.sql"
            sql = sql_file.read_text("utf-8")
            if self.expected_dim != 768:
                sql = sql.replace("vector(768)", f"vector({self.expected_dim})")
            with self.pool.connection() as conn:
                with conn.cursor() as cur:
                    cur.execute("CREATE EXTENSION IF NOT EXISTS pgcrypto;")
                    cur.execute("CREATE EXTENSION IF NOT EXISTS vector;")
                    cur.execute(sql)
            self._schema_ready = True

    def get_cached_embedding(
        self, content_hash: str, model_name: str, dimension: int, embedding_version: str, task_type: str
    ) -> list[float] | None:
        self.ensure_schema()
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    """
                    SELECT embedding::float4[]
                    FROM embedding_cache
                    WHERE content_hash = %s
                      AND model_name = %s
                      AND dimension = %s
                      AND embedding_version = %s
                      AND task_type = %s
                    LIMIT 1
                    """,
                    (content_hash, model_name, dimension, embedding_version, task_type),
                )
                row = cur.fetchone()
                return list(row[0]) if row else None

    def get_cached_embeddings_batch(
        self, content_hashes: list[str], model_name: str, dimension: int, embedding_version: str, task_type: str
    ) -> dict[str, list[float]]:
        if not content_hashes:
            return {}
        self.ensure_schema()
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    """
                    SELECT content_hash, embedding::float4[]
                    FROM embedding_cache
                    WHERE content_hash = ANY(%s)
                      AND model_name = %s
                      AND dimension = %s
                      AND embedding_version = %s
                      AND task_type = %s
                    """,
                    (list(content_hashes), model_name, dimension, embedding_version, task_type),
                )
                return {row[0]: list(row[1]) for row in cur.fetchall()}

    def put_cached_embedding(
        self,
        content_hash: str,
        model_name: str,
        dimension: int,
        embedding_version: str,
        task_type: str,
        embedding: list[float],
        token_estimate: int = 0,
    ) -> None:
        self.put_cached_embeddings_batch(
            [
                {
                    "content_hash": content_hash,
                    "model_name": model_name,
                    "dimension": dimension,
                    "embedding_version": embedding_version,
                    "task_type": task_type,
                    "embedding": embedding,
                    "token_estimate": token_estimate,
                }
            ]
        )

    def put_cached_embeddings_batch(self, rows: list[dict[str, Any]]) -> None:
        if not rows:
            return
        self.ensure_schema()
        params = [
            (
                r["content_hash"],
                r["model_name"],
                int(r["dimension"]),
                r["embedding_version"],
                r["task_type"],
                _validate_vector(r["embedding"], self.expected_dim),
                int(r.get("token_estimate", 0)),
            )
            for r in rows
        ]
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.executemany(
                    """
                    INSERT INTO embedding_cache (
                        content_hash, model_name, dimension, embedding_version, task_type, embedding, token_estimate
                    ) VALUES (%s, %s, %s, %s, %s, %s::vector, %s)
                    ON CONFLICT (content_hash, model_name, dimension, embedding_version, task_type)
                    DO NOTHING
                    """,
                    params,
                )

    def upsert_message_embeddings(self, rows: list[dict[str, Any]]) -> int:
        if not rows:
            return 0
        self.ensure_schema()
        params = [
            (
                r["analysis_id"],
                r["user_id"],
                r["message_id"],
                int(r["message_index"]),
                r["sender_id"],
                r.get("message_ts", ""),
                r["message_text"],
                r["content_hash"],
                _validate_vector(r["embedding"], self.expected_dim),
                r["embedding_model"],
                int(r["embedding_dim"]),
                r["embedding_version"],
            )
            for r in rows
        ]
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.executemany(
                    """
                    INSERT INTO message_embeddings (
                        analysis_id, user_id, message_id, message_index, sender_id,
                        message_ts, message_text, content_hash, embedding,
                        embedding_model, embedding_dim, embedding_version
                    ) VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s::vector, %s, %s, %s)
                    ON CONFLICT (analysis_id, user_id, message_index, embedding_model, embedding_dim, embedding_version)
                    DO UPDATE SET
                        message_text = EXCLUDED.message_text,
                        content_hash = EXCLUDED.content_hash,
                        embedding = EXCLUDED.embedding
                    """,
                    params,
                )
        return len(rows)

    def upsert_context_embeddings(self, rows: list[dict[str, Any]]) -> int:
        if not rows:
            return 0
        self.ensure_schema()
        params = [
            (
                r["analysis_id"],
                r["user_id"],
                r["window_id"],
                int(r["start_index"]),
                int(r["end_index"]),
                json.dumps(r.get("speakers", [])),
                json.dumps(r.get("source_message_ids", [])),
                r.get("start_ts", ""),
                r.get("end_ts", ""),
                r["context_text"],
                r["content_hash"],
                _validate_vector(r["embedding"], self.expected_dim),
                r["embedding_model"],
                int(r["embedding_dim"]),
                r["embedding_version"],
            )
            for r in rows
        ]
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.executemany(
                    """
                    INSERT INTO context_embeddings (
                        analysis_id, user_id, window_id, start_index, end_index,
                        speakers, source_message_ids, start_ts, end_ts, context_text,
                        content_hash, embedding, embedding_model, embedding_dim, embedding_version
                    ) VALUES (%s, %s, %s, %s, %s, %s::jsonb, %s::jsonb, %s, %s, %s, %s, %s::vector, %s, %s, %s)
                    ON CONFLICT (analysis_id, user_id, window_id, embedding_model, embedding_dim, embedding_version)
                    DO UPDATE SET
                        context_text = EXCLUDED.context_text,
                        content_hash = EXCLUDED.content_hash,
                        embedding = EXCLUDED.embedding
                    """,
                    params,
                )
        return len(rows)

    def upsert_episode_embeddings(self, rows: list[dict[str, Any]]) -> int:
        if not rows:
            return 0
        self.ensure_schema()
        params = [
            (
                r["analysis_id"],
                r["user_id"],
                r["episode_id"],
                r["episode_type"],
                r["summary"],
                json.dumps(r.get("tones", [])),
                json.dumps(r.get("behaviors", [])),
                float(r.get("confidence", 0.5)),
                r.get("severity", "low"),
                json.dumps(r.get("source_message_indices", [])),
                json.dumps(r.get("timestamps", [])),
                r.get("alternative_explanation", ""),
                r["content_hash"],
                _validate_vector(r["embedding"], self.expected_dim),
                r["embedding_model"],
                int(r["embedding_dim"]),
                r["embedding_version"],
            )
            for r in rows
        ]
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.executemany(
                    """
                    INSERT INTO episode_embeddings (
                        analysis_id, user_id, episode_id, episode_type, summary,
                        tones, behaviors, confidence, severity, source_message_indices,
                        timestamps, alternative_explanation, content_hash, embedding,
                        embedding_model, embedding_dim, embedding_version
                    ) VALUES (%s, %s, %s, %s, %s, %s::jsonb, %s::jsonb, %s, %s, %s::jsonb, %s::jsonb, %s, %s, %s::vector, %s, %s, %s)
                    ON CONFLICT (analysis_id, user_id, episode_id, embedding_model, embedding_dim, embedding_version)
                    DO UPDATE SET
                        summary = EXCLUDED.summary,
                        tones = EXCLUDED.tones,
                        behaviors = EXCLUDED.behaviors,
                        confidence = EXCLUDED.confidence,
                        embedding = EXCLUDED.embedding
                    """,
                    params,
                )
        return len(rows)

    def upsert_verified_findings(self, rows: list[dict[str, Any]]) -> int:
        if not rows:
            return 0
        self.ensure_schema()
        params = [
            (
                r["analysis_id"],
                r["user_id"],
                r["finding_id"],
                r["speaker"],
                json.dumps(r.get("tones", [])),
                json.dumps(r.get("behaviors", [])),
                r["classification_id"],
                r["classification_label"],
                r.get("severity", "none"),
                float(r.get("confidence", 0.5)),
                r["quote"],
                int(r["message_index"]),
                r.get("message_ts", ""),
                r.get("reason_behind_behavior", ""),
                r.get("innocent_alternative", ""),
                bool(r.get("is_protective", False)),
                bool(r.get("verified", True)),
            )
            for r in rows
        ]
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.executemany(
                    """
                    INSERT INTO verified_findings (
                        analysis_id, user_id, finding_id, speaker, tones, behaviors,
                        classification_id, classification_label, severity, confidence,
                        quote, message_index, message_ts, reason_behind_behavior,
                        innocent_alternative, is_protective, verified
                    ) VALUES (%s, %s, %s, %s, %s::jsonb, %s::jsonb, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s)
                    ON CONFLICT (analysis_id, user_id, finding_id)
                    DO UPDATE SET
                        tones = EXCLUDED.tones,
                        behaviors = EXCLUDED.behaviors,
                        confidence = EXCLUDED.confidence,
                        verified = EXCLUDED.verified
                    """,
                    params,
                )
        return len(rows)

    def search_messages(
        self,
        *,
        user_id: str,
        analysis_id: str,
        query_embedding: list[float],
        query_text: str,
        top_k: int = 10,
        sender_id: str | None = None,
        embedding_model: str | None = None,
        embedding_version: str | None = None,
    ) -> list[dict[str, Any]]:
        self.ensure_schema()
        vec = _validate_vector(query_embedding, self.expected_dim)
        clauses = ["user_id = %s", "analysis_id = %s"]
        params: list[Any] = [vec, query_text or "", user_id, analysis_id]
        if sender_id:
            clauses.append("sender_id = %s")
            params.append(sender_id)
        if embedding_model:
            clauses.append("embedding_model = %s")
            params.append(embedding_model)
        if embedding_version:
            clauses.append("embedding_version = %s")
            params.append(embedding_version)
        where_sql = " AND ".join(clauses)
        params.append(vec)
        params.append(int(top_k))

        sql = f"""
            SELECT message_id, message_index, sender_id, message_ts, message_text,
                   (1 - (embedding <=> %s::vector)) AS vector_score,
                   ts_rank_cd(tsv, websearch_to_tsquery('simple', %s)) AS fts_score,
                   embedding_model, embedding_version
            FROM message_embeddings
            WHERE {where_sql}
            ORDER BY embedding <=> %s::vector ASC
            LIMIT %s
        """
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute(sql, params)
                out = []
                for row in cur.fetchall():
                    out.append(
                        {
                            "message_id": row[0],
                            "message_index": row[1],
                            "sender_id": row[2],
                            "message_ts": row[3],
                            "message_text": row[4],
                            "vector_score": float(row[5] or 0.0),
                            "fts_score": float(row[6] or 0.0),
                            "embedding_model": row[7],
                            "embedding_version": row[8],
                        }
                    )
                return out

    def search_contexts(
        self,
        *,
        user_id: str,
        analysis_id: str,
        query_embedding: list[float],
        query_text: str,
        top_k: int = 6,
        embedding_model: str | None = None,
        embedding_version: str | None = None,
    ) -> list[dict[str, Any]]:
        self.ensure_schema()
        vec = _validate_vector(query_embedding, self.expected_dim)
        clauses = ["user_id = %s", "analysis_id = %s"]
        params: list[Any] = [vec, query_text or "", user_id, analysis_id]
        if embedding_model:
            clauses.append("embedding_model = %s")
            params.append(embedding_model)
        if embedding_version:
            clauses.append("embedding_version = %s")
            params.append(embedding_version)
        where_sql = " AND ".join(clauses)
        params.extend([vec, int(top_k)])

        sql = f"""
            SELECT window_id, start_index, end_index, speakers, source_message_ids,
                   start_ts, end_ts, context_text,
                   (1 - (embedding <=> %s::vector)) AS vector_score,
                   ts_rank_cd(tsv, websearch_to_tsquery('simple', %s)) AS fts_score
            FROM context_embeddings
            WHERE {where_sql}
            ORDER BY embedding <=> %s::vector ASC
            LIMIT %s
        """
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute(sql, params)
                return [
                    {
                        "window_id": r[0],
                        "start_index": r[1],
                        "end_index": r[2],
                        "speakers": r[3],
                        "source_message_ids": r[4],
                        "start_ts": r[5],
                        "end_ts": r[6],
                        "context_text": r[7],
                        "vector_score": float(r[8] or 0.0),
                        "fts_score": float(r[9] or 0.0),
                    }
                    for r in cur.fetchall()
                ]

    def search_episodes(
        self,
        *,
        user_id: str,
        analysis_id: str,
        query_embedding: list[float],
        query_text: str,
        top_k: int = 6,
        episode_types: list[str] | None = None,
        embedding_model: str | None = None,
        embedding_version: str | None = None,
    ) -> list[dict[str, Any]]:
        self.ensure_schema()
        vec = _validate_vector(query_embedding, self.expected_dim)
        clauses = ["user_id = %s", "analysis_id = %s"]
        params: list[Any] = [vec, query_text or "", user_id, analysis_id]
        if episode_types:
            clauses.append("episode_type = ANY(%s)")
            params.append(episode_types)
        if embedding_model:
            clauses.append("embedding_model = %s")
            params.append(embedding_model)
        if embedding_version:
            clauses.append("embedding_version = %s")
            params.append(embedding_version)
        where_sql = " AND ".join(clauses)
        params.extend([vec, int(top_k)])

        sql = f"""
            SELECT episode_id, episode_type, summary, tones, behaviors, confidence, severity,
                   source_message_indices, timestamps, alternative_explanation,
                   (1 - (embedding <=> %s::vector)) AS vector_score,
                   ts_rank_cd(tsv, websearch_to_tsquery('simple', %s)) AS fts_score
            FROM episode_embeddings
            WHERE {where_sql}
            ORDER BY embedding <=> %s::vector ASC
            LIMIT %s
        """
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute(sql, params)
                return [
                    {
                        "episode_id": r[0],
                        "episode_type": r[1],
                        "summary": r[2],
                        "tones": r[3],
                        "behaviors": r[4],
                        "confidence": float(r[5] or 0.0),
                        "severity": r[6],
                        "source_message_indices": r[7],
                        "timestamps": r[8],
                        "alternative_explanation": r[9],
                        "vector_score": float(r[10] or 0.0),
                        "fts_score": float(r[11] or 0.0),
                    }
                    for r in cur.fetchall()
                ]

    def get_verified_findings(
        self, *, user_id: str, analysis_id: str, classification_ids: list[str] | None = None
    ) -> list[dict[str, Any]]:
        self.ensure_schema()
        clauses = ["user_id = %s", "analysis_id = %s", "verified = TRUE"]
        params: list[Any] = [user_id, analysis_id]
        if classification_ids:
            clauses.append("classification_id = ANY(%s)")
            params.append(classification_ids)
        sql = f"""
            SELECT finding_id, speaker, tones, behaviors, classification_id, classification_label,
                   severity, confidence, quote, message_index, message_ts,
                   reason_behind_behavior, innocent_alternative, is_protective
            FROM verified_findings
            WHERE {' AND '.join(clauses)}
            ORDER BY message_index ASC
        """
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute(sql, params)
                return [
                    {
                        "finding_id": r[0],
                        "speaker": r[1],
                        "tones": r[2],
                        "behaviors": r[3],
                        "classification_id": r[4],
                        "classification_label": r[5],
                        "severity": r[6],
                        "confidence": float(r[7] or 0.0),
                        "quote": r[8],
                        "message_index": r[9],
                        "message_ts": r[10],
                        "reason_behind_behavior": r[11],
                        "innocent_alternative": r[12],
                        "is_protective": bool(r[13]),
                    }
                    for r in cur.fetchall()
                ]

    def count_embeddings(self, *, user_id: str, analysis_id: str) -> dict[str, int]:
        self.ensure_schema()
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                counts = {}
                for tbl, key in [
                    ("message_embeddings", "messages"),
                    ("context_embeddings", "contexts"),
                    ("episode_embeddings", "episodes"),
                    ("verified_findings", "findings"),
                ]:
                    cur.execute(
                        f"SELECT COUNT(*) FROM {tbl} WHERE user_id = %s AND analysis_id = %s",
                        (user_id, analysis_id),
                    )
                    counts[key] = int(cur.fetchone()[0])
                return counts

    def delete_analysis_data(self, *, user_id: str, analysis_id: str) -> dict[str, int]:
        self.ensure_schema()
        deleted = {}
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                for tbl in ("message_embeddings", "context_embeddings", "episode_embeddings", "verified_findings"):
                    cur.execute(
                        f"DELETE FROM {tbl} WHERE user_id = %s AND analysis_id = %s",
                        (user_id, analysis_id),
                    )
                    deleted[tbl] = cur.rowcount or 0
                cur.execute(
                    "DELETE FROM advisor_messages WHERE user_id = %s AND conversation_id = %s",
                    (user_id, analysis_id),
                )
                deleted["advisor_messages"] = cur.rowcount or 0
                cur.execute(
                    "DELETE FROM analysis_reports WHERE user_id = %s AND id::text = %s",
                    (user_id, analysis_id),
                )
                deleted["analysis_reports"] = cur.rowcount or 0
        return deleted

    def log_usage(
        self,
        *,
        analysis_id: str | None,
        user_id: str | None,
        operation: str,
        model_name: str,
        item_count: int,
        cache_hits: int,
        token_estimate: int,
        latency_ms: float,
    ) -> None:
        self.ensure_schema()
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    """
                    INSERT INTO embedding_usage_logs (
                        analysis_id, user_id, operation, model_name, item_count, cache_hits, token_estimate, latency_ms
                    ) VALUES (%s, %s, %s, %s, %s, %s, %s, %s)
                    """,
                    (analysis_id, user_id, operation, model_name, item_count, cache_hits, token_estimate, latency_ms),
                )

    def save_upload(self, upload_row: dict[str, Any]) -> None:
        self.ensure_schema()
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    """
                    INSERT INTO chat_uploads (id, user_id, filename, participants, messages)
                    VALUES (%s::uuid, %s, %s, %s::jsonb, %s::jsonb)
                    ON CONFLICT (id) DO NOTHING
                    """,
                    (
                        upload_row["id"],
                        upload_row.get("user_id", "default_user"),
                        upload_row.get("filename", ""),
                        json.dumps(upload_row.get("participants", []), ensure_ascii=False),
                        json.dumps(upload_row.get("messages", []), ensure_ascii=False),
                    ),
                )

    def get_upload(self, upload_id: str) -> dict[str, Any] | None:
        self.ensure_schema()
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    """
                    SELECT id::text, user_id, filename, participants, messages
                    FROM chat_uploads WHERE id::text = %s LIMIT 1
                    """,
                    (upload_id,),
                )
                row = cur.fetchone()
                if not row:
                    return None
                return {
                    "id": row[0],
                    "user_id": row[1],
                    "filename": row[2],
                    "participants": row[3] if isinstance(row[3], list) else json.loads(row[3]),
                    "messages": row[4] if isinstance(row[4], list) else json.loads(row[4]),
                }

    def clear_uploads(self, user_id: str | None = None) -> None:
        self.ensure_schema()
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                if user_id and user_id != "default_user":
                    cur.execute("DELETE FROM chat_uploads WHERE user_id = %s", (user_id,))
                else:
                    cur.execute("DELETE FROM chat_uploads")

    def save_analysis_report(self, row: dict[str, Any]) -> None:
        self.ensure_schema()
        rep = row.get("report", {})
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    """
                    INSERT INTO analysis_reports (
                        id, user_id, lens_id, health_score, person_a_name, person_b_name,
                        executive_summary, full_report, created_at
                    ) VALUES (%s::uuid, %s, %s, %s, %s, %s, %s::jsonb, %s::jsonb, %s::timestamptz)
                    ON CONFLICT (id) DO UPDATE SET
                        full_report = EXCLUDED.full_report,
                        health_score = EXCLUDED.health_score
                    """,
                    (
                        row["id"],
                        row.get("user_id", "default_user"),
                        row.get("relationship_type", ""),
                        rep.get("overall_indicative_score", 70),
                        row.get("person_a", ""),
                        row.get("person_b", ""),
                        json.dumps({"headline_verdict": rep.get("headline_verdict", "")}, ensure_ascii=False),
                        json.dumps(row, ensure_ascii=False),
                        row.get("created_at"),
                    ),
                )

    def list_analysis_reports(self, user_id: str, q: str = "") -> list[dict[str, Any]]:
        self.ensure_schema()
        ql = q.strip().lower()
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                if user_id == "default_user":
                    cur.execute(
                        "SELECT id::text, person_a_name, person_b_name, lens_id, created_at FROM analysis_reports ORDER BY created_at DESC LIMIT 100"
                    )
                else:
                    cur.execute(
                        "SELECT id::text, person_a_name, person_b_name, lens_id, created_at FROM analysis_reports WHERE user_id = %s OR user_id = 'default_user' ORDER BY created_at DESC LIMIT 100",
                        (user_id,),
                    )
                rows = cur.fetchall()
                out = []
                for r in rows:
                    pa, pb = r[1] or "", r[2] or ""
                    if ql and ql not in pa.lower() and ql not in pb.lower():
                        continue
                    out.append(
                        {
                            "id": r[0],
                            "person_a": pa,
                            "person_b": pb,
                            "relationship_type": r[3] or "",
                            "created_at": r[4].isoformat() if hasattr(r[4], "isoformat") else str(r[4]),
                        }
                    )
                return out

    def get_analysis_report(self, analysis_id: str) -> dict[str, Any] | None:
        self.ensure_schema()
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    "SELECT full_report FROM analysis_reports WHERE id::text = %s LIMIT 1",
                    (analysis_id,),
                )
                row = cur.fetchone()
                if not row:
                    return None
                return row[0] if isinstance(row[0], dict) else json.loads(row[0])

    def save_advisor_turn(self, conversation_id: str, user_id: str, question: str, response: dict[str, Any]) -> None:
        self.ensure_schema()
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    """
                    INSERT INTO advisor_messages (conversation_id, user_id, sender, content, metadata)
                    VALUES (%s, %s, 'user', %s, '{}'::jsonb),
                           (%s, %s, 'advisor', %s, %s::jsonb)
                    """,
                    (
                        conversation_id,
                        user_id,
                        question,
                        conversation_id,
                        user_id,
                        response.get("directResponse") or response.get("recommendation") or "",
                        json.dumps(
                            {
                                "evidenceQuotes": response.get("evidenceQuotes", []),
                                "suggestedDraft": response.get("suggestedDraft", ""),
                                "retrieval_used": response.get("retrieval_used", False),
                            },
                            ensure_ascii=False,
                        ),
                    ),
                )

    def clear_all_user_data(self, user_id: str) -> None:
        self.ensure_schema()
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                if user_id == "default_user":
                    for tbl in ("message_embeddings", "context_embeddings", "episode_embeddings", "verified_findings", "advisor_messages", "analysis_reports", "chat_uploads"):
                        cur.execute(f"DELETE FROM {tbl}")
                else:
                    for tbl in ("message_embeddings", "context_embeddings", "episode_embeddings", "verified_findings"):
                        cur.execute(f"DELETE FROM {tbl} WHERE user_id = %s", (user_id,))
                    cur.execute("DELETE FROM advisor_messages WHERE user_id = %s", (user_id,))
                    cur.execute("DELETE FROM analysis_reports WHERE user_id = %s", (user_id,))
                    cur.execute("DELETE FROM chat_uploads WHERE user_id = %s", (user_id,))

    def sign_up_profile(
        self,
        *,
        name: str,
        email: str,
        password: str,
        user_char: str = "sparky",
        them_char: str = "boba",
    ) -> dict[str, Any]:
        self.ensure_schema()
        clean_email = email.strip().lower()
        clean_name = name.strip() or clean_email.split("@")[0]
        pwd_hash = _hash_password(password)
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute("SELECT id::text FROM profiles WHERE LOWER(email) = %s LIMIT 1", (clean_email,))
                if cur.fetchone():
                    return {"success": False, "error": "An account with this email already exists."}
                cur.execute(
                    """
                    INSERT INTO profiles (name, email, password_hash, bio, role, user_char, them_char)
                    VALUES (%s, %s, %s, %s, %s, %s, %s)
                    RETURNING id::text, name, email, bio, role, user_char, them_char
                    """,
                    (
                        clean_name,
                        clean_email,
                        pwd_hash,
                        "Decoding chat patterns & spotting mixed signals.",
                        "UnTangle Member",
                        user_char,
                        them_char,
                    ),
                )
                row = cur.fetchone()
                return {
                    "success": True,
                    "profile": {
                        "id": row[0],
                        "name": row[1],
                        "email": row[2],
                        "bio": row[3] or "",
                        "role": row[4] or "UnTangle Member",
                        "user_char": row[5] or "sparky",
                        "them_char": row[6] or "boba",
                    },
                }

    def sign_in_profile(self, *, email: str, password: str) -> dict[str, Any]:
        self.ensure_schema()
        clean_email = email.strip().lower()
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    """
                    SELECT id::text, name, email, password_hash, bio, role, user_char, them_char
                    FROM profiles WHERE LOWER(email) = %s LIMIT 1
                    """,
                    (clean_email,),
                )
                row = cur.fetchone()
                if not row:
                    return {"success": False, "error": "No account found with this email."}
                if not _verify_password(password, row[3]):
                    return {"success": False, "error": "Incorrect password."}
                return {
                    "success": True,
                    "profile": {
                        "id": row[0],
                        "name": row[1],
                        "email": row[2],
                        "bio": row[4] or "",
                        "role": row[5] or "UnTangle Member",
                        "user_char": row[6] or "sparky",
                        "them_char": row[7] or "boba",
                    },
                }

    def update_profile(
        self,
        *,
        email: str,
        name: str,
        bio: str,
        user_char: str = "sparky",
        them_char: str = "boba",
    ) -> dict[str, Any]:
        self.ensure_schema()
        clean_email = email.strip().lower()
        clean_name = name.strip() or clean_email.split("@")[0]
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    """
                    UPDATE profiles
                    SET name = %s, bio = %s, user_char = %s, them_char = %s, updated_at = NOW()
                    WHERE LOWER(email) = %s
                    RETURNING id::text, name, email, bio, role, user_char, them_char
                    """,
                    (clean_name, bio, user_char, them_char, clean_email),
                )
                row = cur.fetchone()
                if not row:
                    cur.execute(
                        """
                        INSERT INTO profiles (name, email, password_hash, bio, role, user_char, them_char)
                        VALUES (%s, %s, %s, %s, 'UnTangle Member', %s, %s)
                        RETURNING id::text, name, email, bio, role, user_char, them_char
                        """,
                        (clean_name, clean_email, _hash_password(secrets.token_hex(12)), bio, user_char, them_char),
                    )
                    row = cur.fetchone()
                return {
                    "success": True,
                    "profile": {
                        "id": row[0],
                        "name": row[1],
                        "email": row[2],
                        "bio": row[3] or "",
                        "role": row[4] or "UnTangle Member",
                        "user_char": row[5] or "sparky",
                        "them_char": row[6] or "boba",
                    },
                }

    def update_password(self, *, email: str, current_password: str, new_password: str) -> dict[str, Any]:
        self.ensure_schema()
        clean_email = email.strip().lower()
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute("SELECT password_hash FROM profiles WHERE LOWER(email) = %s LIMIT 1", (clean_email,))
                row = cur.fetchone()
                if not row:
                    return {"success": False, "error": "Account not found."}
                if not _verify_password(current_password, row[0]):
                    return {"success": False, "error": "Current password is incorrect."}
                cur.execute(
                    "UPDATE profiles SET password_hash = %s, updated_at = NOW() WHERE LOWER(email) = %s",
                    (_hash_password(new_password), clean_email),
                )
                return {"success": True}

    def delete_account(self, *, email: str, user_id: str) -> dict[str, Any]:
        self.ensure_schema()
        clean_email = email.strip().lower()
        self.clear_all_user_data(user_id)
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute("DELETE FROM profiles WHERE LOWER(email) = %s", (clean_email,))
        return {"success": True}

    def create_or_reuse_analysis_job(
        self,
        *,
        job_id: str,
        user_id: str,
        upload_id: str,
        person_a: str,
        person_b: str,
        name_a: str,
        name_b: str,
        relationship_type: str,
        context_note: str,
        total_messages: int,
        total_batches: int,
        initial_state: dict[str, Any],
        force_new: bool = False,
    ) -> dict[str, Any]:
        self.ensure_schema()
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                if not force_new:
                    cur.execute(
                        """
                        SELECT id, status, stage, percent, message, total_messages, total_batches,
                               completed_batches, retry_count, state_json, diagnostics_json, report_id,
                               error_detail, created_at, updated_at, expires_at
                        FROM analysis_jobs
                        WHERE user_id = %s
                          AND upload_id = %s
                          AND person_a = %s
                          AND person_b = %s
                          AND relationship_type = %s
                          AND status IN ('queued', 'running', 'done')
                          AND expires_at > NOW()
                        ORDER BY created_at DESC
                        LIMIT 1
                        """,
                        (user_id, upload_id, person_a, person_b, relationship_type),
                    )
                    existing = cur.fetchone()
                    if existing:
                        return {
                            "reused": True,
                            "id": existing[0],
                            "user_id": user_id,
                            "upload_id": upload_id,
                            "person_a": person_a,
                            "person_b": person_b,
                            "name_a": name_a,
                            "name_b": name_b,
                            "relationship_type": relationship_type,
                            "context_note": context_note,
                            "status": existing[1],
                            "stage": existing[2],
                            "percent": int(existing[3]),
                            "message": existing[4],
                            "total_messages": int(existing[5]),
                            "total_batches": int(existing[6]),
                            "completed_batches": int(existing[7]),
                            "retry_count": int(existing[8]),
                            "state": existing[9] if isinstance(existing[9], dict) else json.loads(existing[9] or "{}"),
                            "diagnostics": existing[10] if isinstance(existing[10], list) else json.loads(existing[10] or "[]"),
                            "report_id": existing[11] or "",
                            "error_detail": existing[12] or "",
                        }

                cur.execute(
                    """
                    INSERT INTO analysis_jobs (
                        id, user_id, upload_id, person_a, person_b, name_a, name_b,
                        relationship_type, context_note, status, stage, percent, message,
                        total_messages, total_batches, completed_batches, state_json, diagnostics_json
                    ) VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, 'queued', 'batches', 8, %s, %s, %s, 0, %s::jsonb, '[]'::jsonb)
                    """,
                    (
                        job_id,
                        user_id,
                        upload_id,
                        person_a,
                        person_b,
                        name_a,
                        name_b,
                        relationship_type,
                        context_note,
                        f"Queued {total_batches} chronological batch(es) ({total_messages} messages)...",
                        int(total_messages),
                        int(total_batches),
                        json.dumps(initial_state, ensure_ascii=False),
                    ),
                )
        return {
            "reused": False,
            "id": job_id,
            "user_id": user_id,
            "upload_id": upload_id,
            "person_a": person_a,
            "person_b": person_b,
            "name_a": name_a,
            "name_b": name_b,
            "relationship_type": relationship_type,
            "context_note": context_note,
            "status": "queued",
            "stage": "batches",
            "percent": 8,
            "message": f"Queued {total_batches} chronological batch(es) ({total_messages} messages)...",
            "total_messages": total_messages,
            "total_batches": total_batches,
            "completed_batches": 0,
            "retry_count": 0,
            "state": initial_state,
            "diagnostics": [],
            "report_id": "",
            "error_detail": "",
        }

    def get_analysis_job(self, job_id: str) -> dict[str, Any] | None:
        self.ensure_schema()
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    """
                    SELECT id, user_id, upload_id, person_a, person_b, name_a, name_b,
                           relationship_type, context_note, status, stage, percent, message,
                           total_messages, total_batches, completed_batches, retry_count,
                           state_json, diagnostics_json, report_id, error_detail,
                           (expires_at <= NOW()) AS is_expired,
                           (lease_until IS NOT NULL AND lease_until > NOW()) AS has_active_lease
                    FROM analysis_jobs WHERE id = %s LIMIT 1
                    """,
                    (job_id,),
                )
                row = cur.fetchone()
                if not row:
                    return None
                status = row[9]
                is_expired = bool(row[21])
                if is_expired and status in ("queued", "running"):
                    status = "expired"
                    cur.execute(
                        "UPDATE analysis_jobs SET status = 'expired', stage = 'expired', message = 'Job expired before completion.', updated_at = NOW() WHERE id = %s",
                        (job_id,),
                    )
                return {
                    "id": row[0],
                    "user_id": row[1],
                    "upload_id": row[2],
                    "person_a": row[3],
                    "person_b": row[4],
                    "name_a": row[5] or row[3],
                    "name_b": row[6] or row[4],
                    "relationship_type": row[7],
                    "context_note": row[8] or "",
                    "status": status,
                    "stage": row[10],
                    "percent": int(row[11]),
                    "message": row[12] or "",
                    "total_messages": int(row[13]),
                    "total_batches": int(row[14]),
                    "completed_batches": int(row[15]),
                    "retry_count": int(row[16]),
                    "state": row[17] if isinstance(row[17], dict) else json.loads(row[17] or "{}"),
                    "diagnostics": row[18] if isinstance(row[18], list) else json.loads(row[18] or "[]"),
                    "report_id": row[19] or "",
                    "error_detail": row[20] or "",
                    "has_active_lease": bool(row[22]),
                }

    def claim_analysis_job_step(self, job_id: str, lease_seconds: int = 55) -> bool:
        self.ensure_schema()
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute(
                    """
                    UPDATE analysis_jobs
                    SET status = 'running',
                        lease_until = NOW() + (%s || ' seconds')::interval,
                        updated_at = NOW()
                    WHERE id = %s
                      AND status IN ('queued', 'running')
                      AND expires_at > NOW()
                      AND (lease_until IS NULL OR lease_until <= NOW())
                    RETURNING id
                    """,
                    (str(int(lease_seconds)), job_id),
                )
                return cur.fetchone() is not None

    def update_analysis_job(
        self,
        job_id: str,
        *,
        status: str | None = None,
        stage: str | None = None,
        percent: int | None = None,
        message: str | None = None,
        completed_batches: int | None = None,
        retry_count: int | None = None,
        state: dict[str, Any] | None = None,
        diagnostics: list[dict[str, Any]] | None = None,
        report_id: str | None = None,
        error_detail: str | None = None,
        release_lease: bool = True,
    ) -> None:
        self.ensure_schema()
        sets = ["updated_at = NOW()"]
        params: list[Any] = []
        if status is not None:
            sets.append("status = %s"); params.append(status)
        if stage is not None:
            sets.append("stage = %s"); params.append(stage)
        if percent is not None:
            sets.append("percent = %s"); params.append(int(percent))
        if message is not None:
            sets.append("message = %s"); params.append(message)
        if completed_batches is not None:
            sets.append("completed_batches = %s"); params.append(int(completed_batches))
        if retry_count is not None:
            sets.append("retry_count = %s"); params.append(int(retry_count))
        if state is not None:
            sets.append("state_json = %s::jsonb"); params.append(json.dumps(state, ensure_ascii=False))
        if diagnostics is not None:
            sets.append("diagnostics_json = %s::jsonb"); params.append(json.dumps(diagnostics, ensure_ascii=False))
        if report_id is not None:
            sets.append("report_id = %s"); params.append(report_id)
        if error_detail is not None:
            sets.append("error_detail = %s"); params.append(error_detail)
        if release_lease:
            sets.append("lease_until = NULL")
        params.append(job_id)
        with self.pool.connection() as conn:
            with conn.cursor() as cur:
                cur.execute(f"UPDATE analysis_jobs SET {', '.join(sets)} WHERE id = %s", tuple(params))


class LocalSqliteVectorStore(BaseVectorStore):
    """Local SQLite + NumPy cosine fallback implementing identical isolation, dedup, and vector semantics."""

    backend_name = "local_sqlite_vector"

    def __init__(self, db_path: Path | str = LOCAL_DB_PATH, expected_dim: int = DEFAULT_EMBEDDING_DIM):
        self.db_path = Path(db_path)
        self.db_path.parent.mkdir(parents=True, exist_ok=True)
        self.expected_dim = expected_dim
        self._lock = threading.Lock()
        self.ensure_schema()

    def _conn(self) -> sqlite3.Connection:
        conn = sqlite3.connect(str(self.db_path), check_same_thread=False)
        conn.row_factory = sqlite3.Row
        return conn

    def ensure_schema(self) -> None:
        with self._lock, self._conn() as conn:
            conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS embedding_cache (
                    content_hash TEXT NOT NULL,
                    model_name TEXT NOT NULL,
                    dimension INTEGER NOT NULL,
                    embedding_version TEXT NOT NULL,
                    task_type TEXT NOT NULL,
                    embedding_json TEXT NOT NULL,
                    token_estimate INTEGER DEFAULT 0,
                    created_at TEXT DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (content_hash, model_name, dimension, embedding_version, task_type)
                );

                CREATE TABLE IF NOT EXISTS message_embeddings (
                    analysis_id TEXT NOT NULL,
                    user_id TEXT NOT NULL,
                    message_id TEXT NOT NULL,
                    message_index INTEGER NOT NULL,
                    sender_id TEXT NOT NULL,
                    message_ts TEXT DEFAULT '',
                    message_text TEXT NOT NULL,
                    content_hash TEXT NOT NULL,
                    embedding_json TEXT NOT NULL,
                    embedding_model TEXT NOT NULL,
                    embedding_dim INTEGER NOT NULL,
                    embedding_version TEXT NOT NULL,
                    created_at TEXT DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (analysis_id, user_id, message_index, embedding_model, embedding_dim, embedding_version)
                );

                CREATE TABLE IF NOT EXISTS context_embeddings (
                    analysis_id TEXT NOT NULL,
                    user_id TEXT NOT NULL,
                    window_id TEXT NOT NULL,
                    start_index INTEGER NOT NULL,
                    end_index INTEGER NOT NULL,
                    speakers_json TEXT NOT NULL,
                    source_message_ids_json TEXT NOT NULL,
                    start_ts TEXT DEFAULT '',
                    end_ts TEXT DEFAULT '',
                    context_text TEXT NOT NULL,
                    content_hash TEXT NOT NULL,
                    embedding_json TEXT NOT NULL,
                    embedding_model TEXT NOT NULL,
                    embedding_dim INTEGER NOT NULL,
                    embedding_version TEXT NOT NULL,
                    created_at TEXT DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (analysis_id, user_id, window_id, embedding_model, embedding_dim, embedding_version)
                );

                CREATE TABLE IF NOT EXISTS episode_embeddings (
                    analysis_id TEXT NOT NULL,
                    user_id TEXT NOT NULL,
                    episode_id TEXT NOT NULL,
                    episode_type TEXT NOT NULL,
                    summary TEXT NOT NULL,
                    tones_json TEXT NOT NULL,
                    behaviors_json TEXT NOT NULL,
                    confidence REAL NOT NULL,
                    severity TEXT NOT NULL,
                    source_message_indices_json TEXT NOT NULL,
                    timestamps_json TEXT NOT NULL,
                    alternative_explanation TEXT DEFAULT '',
                    content_hash TEXT NOT NULL,
                    embedding_json TEXT NOT NULL,
                    embedding_model TEXT NOT NULL,
                    embedding_dim INTEGER NOT NULL,
                    embedding_version TEXT NOT NULL,
                    created_at TEXT DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (analysis_id, user_id, episode_id, embedding_model, embedding_dim, embedding_version)
                );

                CREATE TABLE IF NOT EXISTS verified_findings (
                    analysis_id TEXT NOT NULL,
                    user_id TEXT NOT NULL,
                    finding_id TEXT NOT NULL,
                    speaker TEXT NOT NULL,
                    tones_json TEXT NOT NULL,
                    behaviors_json TEXT NOT NULL,
                    classification_id TEXT NOT NULL,
                    classification_label TEXT NOT NULL,
                    severity TEXT NOT NULL,
                    confidence REAL NOT NULL,
                    quote TEXT NOT NULL,
                    message_index INTEGER NOT NULL,
                    message_ts TEXT DEFAULT '',
                    reason_behind_behavior TEXT DEFAULT '',
                    innocent_alternative TEXT DEFAULT '',
                    is_protective INTEGER NOT NULL DEFAULT 0,
                    verified INTEGER NOT NULL DEFAULT 1,
                    created_at TEXT DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (analysis_id, user_id, finding_id)
                );

                CREATE TABLE IF NOT EXISTS embedding_usage_logs (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    analysis_id TEXT,
                    user_id TEXT,
                    operation TEXT NOT NULL,
                    model_name TEXT NOT NULL,
                    item_count INTEGER DEFAULT 0,
                    cache_hits INTEGER DEFAULT 0,
                    token_estimate INTEGER DEFAULT 0,
                    latency_ms REAL DEFAULT 0.0,
                    created_at TEXT DEFAULT CURRENT_TIMESTAMP
                );

                CREATE TABLE IF NOT EXISTS chat_uploads (
                    id TEXT PRIMARY KEY,
                    user_id TEXT NOT NULL DEFAULT 'default_user',
                    filename TEXT DEFAULT '',
                    participants_json TEXT NOT NULL,
                    messages_json TEXT NOT NULL,
                    created_at TEXT DEFAULT CURRENT_TIMESTAMP
                );

                CREATE TABLE IF NOT EXISTS analysis_reports (
                    id TEXT PRIMARY KEY,
                    user_id TEXT NOT NULL DEFAULT 'default_user',
                    person_a TEXT NOT NULL,
                    person_b TEXT NOT NULL,
                    relationship_type TEXT NOT NULL,
                    created_at TEXT NOT NULL,
                    full_report_json TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS advisor_messages (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    conversation_id TEXT NOT NULL,
                    user_id TEXT NOT NULL DEFAULT 'default_user',
                    sender TEXT NOT NULL,
                    content TEXT NOT NULL,
                    metadata_json TEXT DEFAULT '{}',
                    created_at TEXT DEFAULT CURRENT_TIMESTAMP
                );

                CREATE TABLE IF NOT EXISTS profiles (
                    id TEXT PRIMARY KEY,
                    name TEXT NOT NULL,
                    email TEXT UNIQUE NOT NULL,
                    password_hash TEXT NOT NULL,
                    bio TEXT DEFAULT '',
                    role TEXT DEFAULT 'UnTangle Member',
                    user_char TEXT DEFAULT 'sparky',
                    them_char TEXT DEFAULT 'boba',
                    created_at TEXT DEFAULT CURRENT_TIMESTAMP,
                    updated_at TEXT DEFAULT CURRENT_TIMESTAMP
                );

                CREATE TABLE IF NOT EXISTS analysis_jobs (
                    id TEXT PRIMARY KEY,
                    user_id TEXT NOT NULL DEFAULT 'default_user',
                    upload_id TEXT NOT NULL,
                    person_a TEXT NOT NULL,
                    person_b TEXT NOT NULL,
                    name_a TEXT DEFAULT '',
                    name_b TEXT DEFAULT '',
                    relationship_type TEXT DEFAULT 'situationship',
                    context_note TEXT DEFAULT '',
                    status TEXT NOT NULL DEFAULT 'queued',
                    stage TEXT NOT NULL DEFAULT 'queued',
                    percent INTEGER NOT NULL DEFAULT 5,
                    message TEXT DEFAULT '',
                    total_messages INTEGER DEFAULT 0,
                    total_batches INTEGER DEFAULT 0,
                    completed_batches INTEGER DEFAULT 0,
                    retry_count INTEGER DEFAULT 0,
                    state_json TEXT DEFAULT '{}',
                    diagnostics_json TEXT DEFAULT '[]',
                    report_id TEXT DEFAULT '',
                    error_detail TEXT DEFAULT '',
                    lease_until REAL,
                    expires_at REAL NOT NULL,
                    created_at TEXT DEFAULT CURRENT_TIMESTAMP,
                    updated_at TEXT DEFAULT CURRENT_TIMESTAMP
                );
                """
            )

    def get_cached_embeddings_batch(
        self, content_hashes: list[str], model_name: str, dimension: int, embedding_version: str, task_type: str
    ) -> dict[str, list[float]]:
        if not content_hashes:
            return {}
        out: dict[str, list[float]] = {}
        with self._lock, self._conn() as conn:
            for start in range(0, len(content_hashes), 250):
                chunk = content_hashes[start : start + 250]
                placeholders = ",".join("?" for _ in chunk)
                rows = conn.execute(
                    f"""
                    SELECT content_hash, embedding_json FROM embedding_cache
                    WHERE content_hash IN ({placeholders})
                      AND model_name=? AND dimension=? AND embedding_version=? AND task_type=?
                    """,
                    (*chunk, model_name, dimension, embedding_version, task_type),
                ).fetchall()
                for row in rows:
                    out[row["content_hash"]] = json.loads(row["embedding_json"])
        return out

    def put_cached_embeddings_batch(self, rows: list[dict[str, Any]]) -> None:
        if not rows:
            return
        params = [
            (
                r["content_hash"],
                r["model_name"],
                int(r["dimension"]),
                r["embedding_version"],
                r["task_type"],
                json.dumps(_validate_vector(r["embedding"], self.expected_dim)),
                int(r.get("token_estimate", 0)),
            )
            for r in rows
        ]
        with self._lock, self._conn() as conn:
            conn.executemany(
                """
                INSERT OR IGNORE INTO embedding_cache
                (content_hash, model_name, dimension, embedding_version, task_type, embedding_json, token_estimate)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                params,
            )

    def get_cached_embedding(
        self, content_hash: str, model_name: str, dimension: int, embedding_version: str, task_type: str
    ) -> list[float] | None:
        with self._lock, self._conn() as conn:
            row = conn.execute(
                """
                SELECT embedding_json FROM embedding_cache
                WHERE content_hash=? AND model_name=? AND dimension=? AND embedding_version=? AND task_type=?
                LIMIT 1
                """,
                (content_hash, model_name, dimension, embedding_version, task_type),
            ).fetchone()
            return json.loads(row["embedding_json"]) if row else None

    def put_cached_embedding(
        self,
        content_hash: str,
        model_name: str,
        dimension: int,
        embedding_version: str,
        task_type: str,
        embedding: list[float],
        token_estimate: int = 0,
    ) -> None:
        vec = _validate_vector(embedding, self.expected_dim)
        with self._lock, self._conn() as conn:
            conn.execute(
                """
                INSERT OR IGNORE INTO embedding_cache
                (content_hash, model_name, dimension, embedding_version, task_type, embedding_json, token_estimate)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (content_hash, model_name, dimension, embedding_version, task_type, json.dumps(vec), token_estimate),
            )

    def upsert_message_embeddings(self, rows: list[dict[str, Any]]) -> int:
        if not rows:
            return 0
        with self._lock, self._conn() as conn:
            for r in rows:
                vec = _validate_vector(r["embedding"], self.expected_dim)
                conn.execute(
                    """
                    INSERT OR REPLACE INTO message_embeddings (
                        analysis_id, user_id, message_id, message_index, sender_id, message_ts,
                        message_text, content_hash, embedding_json, embedding_model, embedding_dim, embedding_version
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        r["analysis_id"],
                        r["user_id"],
                        r["message_id"],
                        int(r["message_index"]),
                        r["sender_id"],
                        r.get("message_ts", ""),
                        r["message_text"],
                        r["content_hash"],
                        json.dumps(vec),
                        r["embedding_model"],
                        int(r["embedding_dim"]),
                        r["embedding_version"],
                    ),
                )
        return len(rows)

    def upsert_context_embeddings(self, rows: list[dict[str, Any]]) -> int:
        if not rows:
            return 0
        with self._lock, self._conn() as conn:
            for r in rows:
                vec = _validate_vector(r["embedding"], self.expected_dim)
                conn.execute(
                    """
                    INSERT OR REPLACE INTO context_embeddings (
                        analysis_id, user_id, window_id, start_index, end_index,
                        speakers_json, source_message_ids_json, start_ts, end_ts, context_text,
                        content_hash, embedding_json, embedding_model, embedding_dim, embedding_version
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        r["analysis_id"],
                        r["user_id"],
                        r["window_id"],
                        int(r["start_index"]),
                        int(r["end_index"]),
                        json.dumps(r.get("speakers", [])),
                        json.dumps(r.get("source_message_ids", [])),
                        r.get("start_ts", ""),
                        r.get("end_ts", ""),
                        r["context_text"],
                        r["content_hash"],
                        json.dumps(vec),
                        r["embedding_model"],
                        int(r["embedding_dim"]),
                        r["embedding_version"],
                    ),
                )
        return len(rows)

    def upsert_episode_embeddings(self, rows: list[dict[str, Any]]) -> int:
        if not rows:
            return 0
        with self._lock, self._conn() as conn:
            for r in rows:
                vec = _validate_vector(r["embedding"], self.expected_dim)
                conn.execute(
                    """
                    INSERT OR REPLACE INTO episode_embeddings (
                        analysis_id, user_id, episode_id, episode_type, summary,
                        tones_json, behaviors_json, confidence, severity,
                        source_message_indices_json, timestamps_json, alternative_explanation,
                        content_hash, embedding_json, embedding_model, embedding_dim, embedding_version
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        r["analysis_id"],
                        r["user_id"],
                        r["episode_id"],
                        r["episode_type"],
                        r["summary"],
                        json.dumps(r.get("tones", [])),
                        json.dumps(r.get("behaviors", [])),
                        float(r.get("confidence", 0.5)),
                        r.get("severity", "low"),
                        json.dumps(r.get("source_message_indices", [])),
                        json.dumps(r.get("timestamps", [])),
                        r.get("alternative_explanation", ""),
                        r["content_hash"],
                        json.dumps(vec),
                        r["embedding_model"],
                        int(r["embedding_dim"]),
                        r["embedding_version"],
                    ),
                )
        return len(rows)

    def upsert_verified_findings(self, rows: list[dict[str, Any]]) -> int:
        if not rows:
            return 0
        with self._lock, self._conn() as conn:
            for r in rows:
                conn.execute(
                    """
                    INSERT OR REPLACE INTO verified_findings (
                        analysis_id, user_id, finding_id, speaker, tones_json, behaviors_json,
                        classification_id, classification_label, severity, confidence,
                        quote, message_index, message_ts, reason_behind_behavior,
                        innocent_alternative, is_protective, verified
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        r["analysis_id"],
                        r["user_id"],
                        r["finding_id"],
                        r["speaker"],
                        json.dumps(r.get("tones", [])),
                        json.dumps(r.get("behaviors", [])),
                        r["classification_id"],
                        r["classification_label"],
                        r.get("severity", "none"),
                        float(r.get("confidence", 0.5)),
                        r["quote"],
                        int(r["message_index"]),
                        r.get("message_ts", ""),
                        r.get("reason_behind_behavior", ""),
                        r.get("innocent_alternative", ""),
                        1 if r.get("is_protective", False) else 0,
                        1 if r.get("verified", True) else 0,
                    ),
                )
        return len(rows)

    def search_messages(
        self,
        *,
        user_id: str,
        analysis_id: str,
        query_embedding: list[float],
        query_text: str,
        top_k: int = 10,
        sender_id: str | None = None,
        embedding_model: str | None = None,
        embedding_version: str | None = None,
    ) -> list[dict[str, Any]]:
        vec = _validate_vector(query_embedding, self.expected_dim)
        clauses = ["user_id = ?", "analysis_id = ?"]
        params: list[Any] = [user_id, analysis_id]
        if sender_id:
            clauses.append("sender_id = ?")
            params.append(sender_id)
        if embedding_model:
            clauses.append("embedding_model = ?")
            params.append(embedding_model)
        if embedding_version:
            clauses.append("embedding_version = ?")
            params.append(embedding_version)
        with self._lock, self._conn() as conn:
            rows = conn.execute(
                f"SELECT * FROM message_embeddings WHERE {' AND '.join(clauses)}", params
            ).fetchall()
        scored = []
        for r in rows:
            emb = json.loads(r["embedding_json"])
            v_score = _cosine_similarity(vec, emb)
            f_score = _fts_token_score(query_text, r["message_text"])
            scored.append(
                {
                    "message_id": r["message_id"],
                    "message_index": r["message_index"],
                    "sender_id": r["sender_id"],
                    "message_ts": r["message_ts"],
                    "message_text": r["message_text"],
                    "vector_score": v_score,
                    "fts_score": f_score,
                    "embedding_model": r["embedding_model"],
                    "embedding_version": r["embedding_version"],
                }
            )
        scored.sort(key=lambda x: x["vector_score"], reverse=True)
        return scored[:top_k]

    def search_contexts(
        self,
        *,
        user_id: str,
        analysis_id: str,
        query_embedding: list[float],
        query_text: str,
        top_k: int = 6,
        embedding_model: str | None = None,
        embedding_version: str | None = None,
    ) -> list[dict[str, Any]]:
        vec = _validate_vector(query_embedding, self.expected_dim)
        clauses = ["user_id = ?", "analysis_id = ?"]
        params: list[Any] = [user_id, analysis_id]
        if embedding_model:
            clauses.append("embedding_model = ?")
            params.append(embedding_model)
        if embedding_version:
            clauses.append("embedding_version = ?")
            params.append(embedding_version)
        with self._lock, self._conn() as conn:
            rows = conn.execute(
                f"SELECT * FROM context_embeddings WHERE {' AND '.join(clauses)}", params
            ).fetchall()
        scored = []
        for r in rows:
            emb = json.loads(r["embedding_json"])
            scored.append(
                {
                    "window_id": r["window_id"],
                    "start_index": r["start_index"],
                    "end_index": r["end_index"],
                    "speakers": json.loads(r["speakers_json"]),
                    "source_message_ids": json.loads(r["source_message_ids_json"]),
                    "start_ts": r["start_ts"],
                    "end_ts": r["end_ts"],
                    "context_text": r["context_text"],
                    "vector_score": _cosine_similarity(vec, emb),
                    "fts_score": _fts_token_score(query_text, r["context_text"]),
                }
            )
        scored.sort(key=lambda x: x["vector_score"], reverse=True)
        return scored[:top_k]

    def search_episodes(
        self,
        *,
        user_id: str,
        analysis_id: str,
        query_embedding: list[float],
        query_text: str,
        top_k: int = 6,
        episode_types: list[str] | None = None,
        embedding_model: str | None = None,
        embedding_version: str | None = None,
    ) -> list[dict[str, Any]]:
        vec = _validate_vector(query_embedding, self.expected_dim)
        clauses = ["user_id = ?", "analysis_id = ?"]
        params: list[Any] = [user_id, analysis_id]
        if embedding_model:
            clauses.append("embedding_model = ?")
            params.append(embedding_model)
        if embedding_version:
            clauses.append("embedding_version = ?")
            params.append(embedding_version)
        with self._lock, self._conn() as conn:
            rows = conn.execute(
                f"SELECT * FROM episode_embeddings WHERE {' AND '.join(clauses)}", params
            ).fetchall()
        scored = []
        for r in rows:
            if episode_types and r["episode_type"] not in episode_types:
                continue
            emb = json.loads(r["embedding_json"])
            scored.append(
                {
                    "episode_id": r["episode_id"],
                    "episode_type": r["episode_type"],
                    "summary": r["summary"],
                    "tones": json.loads(r["tones_json"]),
                    "behaviors": json.loads(r["behaviors_json"]),
                    "confidence": float(r["confidence"]),
                    "severity": r["severity"],
                    "source_message_indices": json.loads(r["source_message_indices_json"]),
                    "timestamps": json.loads(r["timestamps_json"]),
                    "alternative_explanation": r["alternative_explanation"],
                    "vector_score": _cosine_similarity(vec, emb),
                    "fts_score": _fts_token_score(query_text, r["summary"]),
                }
            )
        scored.sort(key=lambda x: x["vector_score"], reverse=True)
        return scored[:top_k]

    def get_verified_findings(
        self, *, user_id: str, analysis_id: str, classification_ids: list[str] | None = None
    ) -> list[dict[str, Any]]:
        with self._lock, self._conn() as conn:
            rows = conn.execute(
                "SELECT * FROM verified_findings WHERE user_id = ? AND analysis_id = ? AND verified = 1 ORDER BY message_index ASC",
                (user_id, analysis_id),
            ).fetchall()
        out = []
        for r in rows:
            if classification_ids and r["classification_id"] not in classification_ids:
                continue
            out.append(
                {
                    "finding_id": r["finding_id"],
                    "speaker": r["speaker"],
                    "tones": json.loads(r["tones_json"]),
                    "behaviors": json.loads(r["behaviors_json"]),
                    "classification_id": r["classification_id"],
                    "classification_label": r["classification_label"],
                    "severity": r["severity"],
                    "confidence": float(r["confidence"]),
                    "quote": r["quote"],
                    "message_index": r["message_index"],
                    "message_ts": r["message_ts"],
                    "reason_behind_behavior": r["reason_behind_behavior"],
                    "innocent_alternative": r["innocent_alternative"],
                    "is_protective": bool(r["is_protective"]),
                }
            )
        return out

    def count_embeddings(self, *, user_id: str, analysis_id: str) -> dict[str, int]:
        with self._lock, self._conn() as conn:
            return {
                "messages": int(conn.execute("SELECT COUNT(*) FROM message_embeddings WHERE user_id=? AND analysis_id=?", (user_id, analysis_id)).fetchone()[0]),
                "contexts": int(conn.execute("SELECT COUNT(*) FROM context_embeddings WHERE user_id=? AND analysis_id=?", (user_id, analysis_id)).fetchone()[0]),
                "episodes": int(conn.execute("SELECT COUNT(*) FROM episode_embeddings WHERE user_id=? AND analysis_id=?", (user_id, analysis_id)).fetchone()[0]),
                "findings": int(conn.execute("SELECT COUNT(*) FROM verified_findings WHERE user_id=? AND analysis_id=?", (user_id, analysis_id)).fetchone()[0]),
            }

    def delete_analysis_data(self, *, user_id: str, analysis_id: str) -> dict[str, int]:
        deleted = {}
        with self._lock, self._conn() as conn:
            for tbl in ("message_embeddings", "context_embeddings", "episode_embeddings", "verified_findings"):
                cur = conn.execute(f"DELETE FROM {tbl} WHERE user_id=? AND analysis_id=?", (user_id, analysis_id))
                deleted[tbl] = cur.rowcount
            cur_adv = conn.execute("DELETE FROM advisor_messages WHERE user_id=? AND conversation_id=?", (user_id, analysis_id))
            deleted["advisor_messages"] = cur_adv.rowcount
            cur_rep = conn.execute("DELETE FROM analysis_reports WHERE user_id=? AND id=?", (user_id, analysis_id))
            deleted["analysis_reports"] = cur_rep.rowcount
        return deleted

    def log_usage(
        self,
        *,
        analysis_id: str | None,
        user_id: str | None,
        operation: str,
        model_name: str,
        item_count: int,
        cache_hits: int,
        token_estimate: int,
        latency_ms: float,
    ) -> None:
        with self._lock, self._conn() as conn:
            conn.execute(
                """
                INSERT INTO embedding_usage_logs (analysis_id, user_id, operation, model_name, item_count, cache_hits, token_estimate, latency_ms)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (analysis_id, user_id, operation, model_name, item_count, cache_hits, token_estimate, latency_ms),
            )

    def save_upload(self, upload_row: dict[str, Any]) -> None:
        with self._lock, self._conn() as conn:
            conn.execute(
                """
                INSERT OR REPLACE INTO chat_uploads (id, user_id, filename, participants_json, messages_json)
                VALUES (?, ?, ?, ?, ?)
                """,
                (
                    upload_row["id"],
                    upload_row.get("user_id", "default_user"),
                    upload_row.get("filename", ""),
                    json.dumps(upload_row.get("participants", []), ensure_ascii=False),
                    json.dumps(upload_row.get("messages", []), ensure_ascii=False),
                ),
            )

    def get_upload(self, upload_id: str) -> dict[str, Any] | None:
        with self._lock, self._conn() as conn:
            row = conn.execute(
                "SELECT id, user_id, filename, participants_json, messages_json FROM chat_uploads WHERE id=?",
                (upload_id,),
            ).fetchone()
            if not row:
                return None
            return {
                "id": row["id"],
                "user_id": row["user_id"],
                "filename": row["filename"],
                "participants": json.loads(row["participants_json"]),
                "messages": json.loads(row["messages_json"]),
            }

    def clear_uploads(self, user_id: str | None = None) -> None:
        with self._lock, self._conn() as conn:
            if user_id and user_id != "default_user":
                conn.execute("DELETE FROM chat_uploads WHERE user_id=?", (user_id,))
            else:
                conn.execute("DELETE FROM chat_uploads")

    def save_analysis_report(self, row: dict[str, Any]) -> None:
        with self._lock, self._conn() as conn:
            conn.execute(
                """
                INSERT OR REPLACE INTO analysis_reports (id, user_id, person_a, person_b, relationship_type, created_at, full_report_json)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    row["id"],
                    row.get("user_id", "default_user"),
                    row.get("person_a", ""),
                    row.get("person_b", ""),
                    row.get("relationship_type", ""),
                    row.get("created_at", ""),
                    json.dumps(row, ensure_ascii=False),
                ),
            )

    def list_analysis_reports(self, user_id: str, q: str = "") -> list[dict[str, Any]]:
        ql = q.strip().lower()
        with self._lock, self._conn() as conn:
            if user_id == "default_user":
                rows = conn.execute(
                    "SELECT id, person_a, person_b, relationship_type, created_at FROM analysis_reports ORDER BY created_at DESC"
                ).fetchall()
            else:
                rows = conn.execute(
                    "SELECT id, person_a, person_b, relationship_type, created_at FROM analysis_reports WHERE user_id=? OR user_id='default_user' ORDER BY created_at DESC",
                    (user_id,),
                ).fetchall()
            out = []
            for r in rows:
                if ql and ql not in r["person_a"].lower() and ql not in r["person_b"].lower():
                    continue
                out.append(
                    {
                        "id": r["id"],
                        "person_a": r["person_a"],
                        "person_b": r["person_b"],
                        "relationship_type": r["relationship_type"],
                        "created_at": r["created_at"],
                    }
                )
            return out

    def get_analysis_report(self, analysis_id: str) -> dict[str, Any] | None:
        with self._lock, self._conn() as conn:
            row = conn.execute(
                "SELECT full_report_json FROM analysis_reports WHERE id=?",
                (analysis_id,),
            ).fetchone()
            return json.loads(row["full_report_json"]) if row else None

    def save_advisor_turn(self, conversation_id: str, user_id: str, question: str, response: dict[str, Any]) -> None:
        with self._lock, self._conn() as conn:
            conn.execute(
                "INSERT INTO advisor_messages (conversation_id, user_id, sender, content, metadata_json) VALUES (?, ?, 'user', ?, '{}')",
                (conversation_id, user_id, question),
            )
            conn.execute(
                "INSERT INTO advisor_messages (conversation_id, user_id, sender, content, metadata_json) VALUES (?, ?, 'advisor', ?, ?)",
                (
                    conversation_id,
                    user_id,
                    response.get("directResponse") or response.get("recommendation") or "",
                    json.dumps(
                        {
                            "evidenceQuotes": response.get("evidenceQuotes", []),
                            "suggestedDraft": response.get("suggestedDraft", ""),
                            "retrieval_used": response.get("retrieval_used", False),
                        },
                        ensure_ascii=False,
                    ),
                ),
            )

    def clear_all_user_data(self, user_id: str) -> None:
        with self._lock, self._conn() as conn:
            if user_id == "default_user":
                for tbl in ("message_embeddings", "context_embeddings", "episode_embeddings", "verified_findings", "advisor_messages", "analysis_reports", "chat_uploads"):
                    conn.execute(f"DELETE FROM {tbl}")
            else:
                for tbl in ("message_embeddings", "context_embeddings", "episode_embeddings", "verified_findings"):
                    conn.execute(f"DELETE FROM {tbl} WHERE user_id=?", (user_id,))
                for tbl in ("advisor_messages", "analysis_reports", "chat_uploads"):
                    conn.execute(f"DELETE FROM {tbl} WHERE user_id=?", (user_id,))

    def sign_up_profile(
        self,
        *,
        name: str,
        email: str,
        password: str,
        user_char: str = "sparky",
        them_char: str = "boba",
    ) -> dict[str, Any]:
        clean_email = email.strip().lower()
        clean_name = name.strip() or clean_email.split("@")[0]
        pwd_hash = _hash_password(password)
        pid = str(uuid.uuid4())
        bio = "Decoding chat patterns & spotting mixed signals."
        role = "UnTangle Member"
        with self._lock, self._conn() as conn:
            if conn.execute("SELECT id FROM profiles WHERE LOWER(email)=?", (clean_email,)).fetchone():
                return {"success": False, "error": "An account with this email already exists."}
            conn.execute(
                "INSERT INTO profiles (id, name, email, password_hash, bio, role, user_char, them_char) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                (pid, clean_name, clean_email, pwd_hash, bio, role, user_char, them_char),
            )
        return {
            "success": True,
            "profile": {"id": pid, "name": clean_name, "email": clean_email, "bio": bio, "role": role, "user_char": user_char, "them_char": them_char},
        }

    def sign_in_profile(self, *, email: str, password: str) -> dict[str, Any]:
        clean_email = email.strip().lower()
        with self._lock, self._conn() as conn:
            row = conn.execute(
                "SELECT id, name, email, password_hash, bio, role, user_char, them_char FROM profiles WHERE LOWER(email)=?",
                (clean_email,),
            ).fetchone()
            if not row:
                return {"success": False, "error": "No account found with this email."}
            if not _verify_password(password, row["password_hash"]):
                return {"success": False, "error": "Incorrect password."}
            return {
                "success": True,
                "profile": {
                    "id": row["id"],
                    "name": row["name"],
                    "email": row["email"],
                    "bio": row["bio"] or "",
                    "role": row["role"] or "UnTangle Member",
                    "user_char": row["user_char"] or "sparky",
                    "them_char": row["them_char"] or "boba",
                },
            }

    def update_profile(
        self,
        *,
        email: str,
        name: str,
        bio: str,
        user_char: str = "sparky",
        them_char: str = "boba",
    ) -> dict[str, Any]:
        clean_email = email.strip().lower()
        clean_name = name.strip() or clean_email.split("@")[0]
        with self._lock, self._conn() as conn:
            row = conn.execute("SELECT id, role FROM profiles WHERE LOWER(email)=?", (clean_email,)).fetchone()
            if row:
                conn.execute(
                    "UPDATE profiles SET name=?, bio=?, user_char=?, them_char=?, updated_at=CURRENT_TIMESTAMP WHERE LOWER(email)=?",
                    (clean_name, bio, user_char, them_char, clean_email),
                )
                pid, role = row["id"], row["role"] or "UnTangle Member"
            else:
                pid, role = str(uuid.uuid4()), "UnTangle Member"
                conn.execute(
                    "INSERT INTO profiles (id, name, email, password_hash, bio, role, user_char, them_char) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    (pid, clean_name, clean_email, _hash_password(secrets.token_hex(12)), bio, role, user_char, them_char),
                )
        return {
            "success": True,
            "profile": {"id": pid, "name": clean_name, "email": clean_email, "bio": bio, "role": role, "user_char": user_char, "them_char": them_char},
        }

    def update_password(self, *, email: str, current_password: str, new_password: str) -> dict[str, Any]:
        clean_email = email.strip().lower()
        with self._lock, self._conn() as conn:
            row = conn.execute("SELECT password_hash FROM profiles WHERE LOWER(email)=?", (clean_email,)).fetchone()
            if not row:
                return {"success": False, "error": "Account not found."}
            if not _verify_password(current_password, row["password_hash"]):
                return {"success": False, "error": "Current password is incorrect."}
            conn.execute(
                "UPDATE profiles SET password_hash=?, updated_at=CURRENT_TIMESTAMP WHERE LOWER(email)=?",
                (_hash_password(new_password), clean_email),
            )
        return {"success": True}

    def delete_account(self, *, email: str, user_id: str) -> dict[str, Any]:
        clean_email = email.strip().lower()
        self.clear_all_user_data(user_id)
        with self._lock, self._conn() as conn:
            conn.execute("DELETE FROM profiles WHERE LOWER(email)=?", (clean_email,))
        return {"success": True}

    def create_or_reuse_analysis_job(
        self,
        *,
        job_id: str,
        user_id: str,
        upload_id: str,
        person_a: str,
        person_b: str,
        name_a: str,
        name_b: str,
        relationship_type: str,
        context_note: str,
        total_messages: int,
        total_batches: int,
        initial_state: dict[str, Any],
        force_new: bool = False,
    ) -> dict[str, Any]:
        import time as _t

        now = _t.time()
        expires = now + 1800.0
        with self._lock, self._conn() as conn:
            if not force_new:
                row = conn.execute(
                    """
                    SELECT id, status, stage, percent, message, total_messages, total_batches,
                           completed_batches, retry_count, state_json, diagnostics_json, report_id, error_detail
                    FROM analysis_jobs
                    WHERE user_id=? AND upload_id=? AND person_a=? AND person_b=? AND relationship_type=?
                      AND status IN ('queued', 'running', 'done') AND expires_at > ?
                    ORDER BY created_at DESC LIMIT 1
                    """,
                    (user_id, upload_id, person_a, person_b, relationship_type, now),
                ).fetchone()
                if row:
                    return {
                        "reused": True,
                        "id": row["id"],
                        "user_id": user_id,
                        "upload_id": upload_id,
                        "person_a": person_a,
                        "person_b": person_b,
                        "name_a": name_a,
                        "name_b": name_b,
                        "relationship_type": relationship_type,
                        "context_note": context_note,
                        "status": row["status"],
                        "stage": row["stage"],
                        "percent": int(row["percent"]),
                        "message": row["message"] or "",
                        "total_messages": int(row["total_messages"]),
                        "total_batches": int(row["total_batches"]),
                        "completed_batches": int(row["completed_batches"]),
                        "retry_count": int(row["retry_count"]),
                        "state": json.loads(row["state_json"] or "{}"),
                        "diagnostics": json.loads(row["diagnostics_json"] or "[]"),
                        "report_id": row["report_id"] or "",
                        "error_detail": row["error_detail"] or "",
                    }
            msg_init = f"Queued {total_batches} chronological batch(es) ({total_messages} messages)..."
            conn.execute(
                """
                INSERT INTO analysis_jobs (
                    id, user_id, upload_id, person_a, person_b, name_a, name_b,
                    relationship_type, context_note, status, stage, percent, message,
                    total_messages, total_batches, completed_batches, state_json, diagnostics_json, expires_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'queued', 'batches', 8, ?, ?, ?, 0, ?, '[]', ?)
                """,
                (
                    job_id, user_id, upload_id, person_a, person_b, name_a, name_b,
                    relationship_type, context_note, msg_init, int(total_messages), int(total_batches),
                    json.dumps(initial_state, ensure_ascii=False), expires,
                ),
            )
        return {
            "reused": False,
            "id": job_id,
            "user_id": user_id,
            "upload_id": upload_id,
            "person_a": person_a,
            "person_b": person_b,
            "name_a": name_a,
            "name_b": name_b,
            "relationship_type": relationship_type,
            "context_note": context_note,
            "status": "queued",
            "stage": "batches",
            "percent": 8,
            "message": f"Queued {total_batches} chronological batch(es) ({total_messages} messages)...",
            "total_messages": total_messages,
            "total_batches": total_batches,
            "completed_batches": 0,
            "retry_count": 0,
            "state": initial_state,
            "diagnostics": [],
            "report_id": "",
            "error_detail": "",
        }

    def get_analysis_job(self, job_id: str) -> dict[str, Any] | None:
        import time as _t

        now = _t.time()
        with self._lock, self._conn() as conn:
            row = conn.execute("SELECT * FROM analysis_jobs WHERE id=?", (job_id,)).fetchone()
            if not row:
                return None
            status = row["status"]
            if float(row["expires_at"]) <= now and status in ("queued", "running"):
                status = "expired"
                conn.execute("UPDATE analysis_jobs SET status='expired', stage='expired', message='Job expired.' WHERE id=?", (job_id,))
            return {
                "id": row["id"],
                "user_id": row["user_id"],
                "upload_id": row["upload_id"],
                "person_a": row["person_a"],
                "person_b": row["person_b"],
                "name_a": row["name_a"] or row["person_a"],
                "name_b": row["name_b"] or row["person_b"],
                "relationship_type": row["relationship_type"],
                "context_note": row["context_note"] or "",
                "status": status,
                "stage": row["stage"],
                "percent": int(row["percent"]),
                "message": row["message"] or "",
                "total_messages": int(row["total_messages"]),
                "total_batches": int(row["total_batches"]),
                "completed_batches": int(row["completed_batches"]),
                "retry_count": int(row["retry_count"]),
                "state": json.loads(row["state_json"] or "{}"),
                "diagnostics": json.loads(row["diagnostics_json"] or "[]"),
                "report_id": row["report_id"] or "",
                "error_detail": row["error_detail"] or "",
                "has_active_lease": bool(row["lease_until"] and float(row["lease_until"]) > now),
            }

    def claim_analysis_job_step(self, job_id: str, lease_seconds: int = 55) -> bool:
        import time as _t

        now = _t.time()
        with self._lock, self._conn() as conn:
            row = conn.execute(
                """
                SELECT id FROM analysis_jobs
                WHERE id=? AND status IN ('queued', 'running') AND expires_at > ?
                  AND (lease_until IS NULL OR lease_until <= ?)
                """,
                (job_id, now, now),
            ).fetchone()
            if not row:
                return False
            conn.execute(
                "UPDATE analysis_jobs SET status='running', lease_until=?, updated_at=CURRENT_TIMESTAMP WHERE id=?",
                (now + float(lease_seconds), job_id),
            )
            return True

    def update_analysis_job(
        self,
        job_id: str,
        *,
        status: str | None = None,
        stage: str | None = None,
        percent: int | None = None,
        message: str | None = None,
        completed_batches: int | None = None,
        retry_count: int | None = None,
        state: dict[str, Any] | None = None,
        diagnostics: list[dict[str, Any]] | None = None,
        report_id: str | None = None,
        error_detail: str | None = None,
        release_lease: bool = True,
    ) -> None:
        sets = ["updated_at=CURRENT_TIMESTAMP"]
        params: list[Any] = []
        if status is not None:
            sets.append("status=?"); params.append(status)
        if stage is not None:
            sets.append("stage=?"); params.append(stage)
        if percent is not None:
            sets.append("percent=?"); params.append(int(percent))
        if message is not None:
            sets.append("message=?"); params.append(message)
        if completed_batches is not None:
            sets.append("completed_batches=?"); params.append(int(completed_batches))
        if retry_count is not None:
            sets.append("retry_count=?"); params.append(int(retry_count))
        if state is not None:
            sets.append("state_json=?"); params.append(json.dumps(state, ensure_ascii=False))
        if diagnostics is not None:
            sets.append("diagnostics_json=?"); params.append(json.dumps(diagnostics, ensure_ascii=False))
        if report_id is not None:
            sets.append("report_id=?"); params.append(report_id)
        if error_detail is not None:
            sets.append("error_detail=?"); params.append(error_detail)
        if release_lease:
            sets.append("lease_until=NULL")
        params.append(job_id)
        with self._lock, self._conn() as conn:
            conn.execute(f"UPDATE analysis_jobs SET {', '.join(sets)} WHERE id=?", tuple(params))


_STORE_INSTANCE: BaseVectorStore | None = None
_STORE_LOCK = threading.Lock()
_LAST_DB_ERROR: str = ""


def _sanitize_database_url(raw: str) -> str:
    val = (raw or "").strip()
    if val.lower().startswith("psql "):
        val = val[5:].strip()
    if (val.startswith("'") and val.endswith("'")) or (val.startswith('"') and val.endswith('"')):
        val = val[1:-1].strip()
    return val


def get_last_db_error() -> str:
    return _LAST_DB_ERROR


def get_vector_store(expected_dim: int = DEFAULT_EMBEDDING_DIM) -> BaseVectorStore:
    """Returns Neon pgvector store when DATABASE_URL is set, otherwise local SQLite fallback."""
    global _STORE_INSTANCE, _LAST_DB_ERROR
    with _STORE_LOCK:
        if _STORE_INSTANCE is not None:
            return _STORE_INSTANCE
        raw_url = os.getenv("DATABASE_URL") or os.getenv("POSTGRES_URL") or os.getenv("NEON_DATABASE_URL") or ""
        db_url = _sanitize_database_url(raw_url)
        if db_url:
            try:
                store = PostgresVectorStore(db_url, expected_dim=expected_dim)
                store.ensure_schema()
                _LAST_DB_ERROR = ""
                _STORE_INSTANCE = store
                return store
            except Exception as e:
                safe_msg = re.sub(r"postgres(?:ql)?://[^\s'\"]+", "postgresql://***", f"{type(e).__name__}: {e}")
                _LAST_DB_ERROR = safe_msg[:220]
                print(f"[DB] Neon pgvector unavailable ({_LAST_DB_ERROR}); falling back to local vector store.")
        _STORE_INSTANCE = LocalSqliteVectorStore(expected_dim=expected_dim)
        return _STORE_INSTANCE


def reset_vector_store_for_tests(store: BaseVectorStore | None = None) -> None:
    global _STORE_INSTANCE, _LAST_DB_ERROR
    with _STORE_LOCK:
        _STORE_INSTANCE = store
        _LAST_DB_ERROR = ""
