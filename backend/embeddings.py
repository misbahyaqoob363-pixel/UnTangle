"""Gemini Vector Embedding Service for UnTangle.

Verified against official Google Gemini Embeddings API (`google-genai`):
- Default model: `gemini-embedding-001` (text, 100+ languages, up to 2,048 tokens)
- Supports `gemini-embedding-2` (multimodal, up to 8,192 tokens, Content-wrapped per-item batching, no task_type)
- Configurable Matryoshka output dimensionality (default 768, range 128..3072) with L2 normalization
- Content-hash caching (in-memory + Neon/SQLite persistent cache)
- Batch processing, exponential backoff retry, rate-limit handling, and token/cost usage logging
"""

from __future__ import annotations

import hashlib
import os
import time
from collections import OrderedDict
from dataclasses import dataclass
from typing import Callable, Sequence

import numpy as np
from google import genai
from google.genai import types

from db import BaseVectorStore, DimensionMismatchError, get_vector_store

DEFAULT_EMBEDDING_MODEL = os.getenv("EMBEDDING_MODEL", "gemini-embedding-001")
DEFAULT_EMBEDDING_DIM = int(os.getenv("EMBEDDING_DIM", "768"))
DEFAULT_EMBEDDING_VERSION = os.getenv("EMBEDDING_VERSION", "v1")
DEFAULT_BATCH_SIZE = int(os.getenv("EMBEDDING_BATCH_SIZE", "100"))
MAX_INPUT_CHARS = 6000  # Safely under 2,048 token limit for multilingual chat text


def compute_content_hash(text: str) -> str:
    normalized = " ".join((text or "").strip().split())
    return hashlib.sha256(normalized.encode("utf-8")).hexdigest()


def l2_normalize(values: Sequence[float]) -> list[float]:
    arr = np.asarray(values, dtype=np.float32)
    norm = float(np.linalg.norm(arr))
    if norm <= 1e-12:
        return arr.tolist()
    return (arr / norm).tolist()


def estimate_tokens(text: str) -> int:
    return max(1, len(text or "") // 4)


@dataclass(frozen=True)
class EmbeddingConfig:
    model_name: str = DEFAULT_EMBEDDING_MODEL
    dimension: int = DEFAULT_EMBEDDING_DIM
    embedding_version: str = DEFAULT_EMBEDDING_VERSION
    batch_size: int = DEFAULT_BATCH_SIZE
    max_retries: int = 3
    base_backoff_sec: float = 0.5


class GeminiEmbeddingService:
    """Reusable embedding service with batching, retries, caching, and dimension safety."""

    def __init__(
        self,
        store: BaseVectorStore | None = None,
        config: EmbeddingConfig | None = None,
        client_factory: Callable[[], genai.Client] | None = None,
    ):
        self.config = config or EmbeddingConfig(
            model_name=os.getenv("EMBEDDING_MODEL", DEFAULT_EMBEDDING_MODEL),
            dimension=int(os.getenv("EMBEDDING_DIM", str(DEFAULT_EMBEDDING_DIM))),
            embedding_version=os.getenv("EMBEDDING_VERSION", DEFAULT_EMBEDDING_VERSION),
            batch_size=int(os.getenv("EMBEDDING_BATCH_SIZE", str(DEFAULT_BATCH_SIZE))),
        )
        if not (128 <= self.config.dimension <= 3072):
            raise DimensionMismatchError(
                f"Embedding dimension {self.config.dimension} outside supported range 128..3072"
            )
        self.store = store or get_vector_store(expected_dim=self.config.dimension)
        self._client_factory = client_factory or (lambda: genai.Client(api_key=os.environ["GEMINI_API_KEY"]))
        self._lru: OrderedDict[tuple[str, str, int, str, str], list[float]] = OrderedDict()
        self._lru_capacity = 2048

    def _get_lru(self, key: tuple[str, str, int, str, str]) -> list[float] | None:
        val = self._lru.get(key)
        if val is not None:
            self._lru.move_to_end(key)
        return val

    def _put_lru(self, key: tuple[str, str, int, str, str], vec: list[float]) -> None:
        self._lru[key] = vec
        self._lru.move_to_end(key)
        while len(self._lru) > self._lru_capacity:
            self._lru.popitem(last=False)

    def _embed_batch_remote(self, texts: list[str], task_type: str) -> list[list[float]]:
        """Calls Gemini embed_content with retries & rate-limit exponential backoff."""
        client = self._client_factory()
        model = self.config.model_name
        dim = self.config.dimension
        is_v2 = "embedding-2" in model

        prepared = [(t or "").strip()[:MAX_INPUT_CHARS] or " " for t in texts]
        if is_v2:
            # Per Gemini Embedding 2 docs: wrap distinct items in Content objects; no task_type param
            contents = [types.Content(parts=[types.Part.from_text(text=p)]) for p in prepared]
            cfg = types.EmbedContentConfig(output_dimensionality=dim)
        else:
            contents = prepared
            cfg = types.EmbedContentConfig(output_dimensionality=dim, task_type=task_type)

        last_err: Exception | None = None
        for attempt in range(self.config.max_retries):
            try:
                resp = client.models.embed_content(model=model, contents=contents, config=cfg)
                embeddings = getattr(resp, "embeddings", None) or []
                if len(embeddings) != len(prepared):
                    raise RuntimeError(
                        f"Embedding count mismatch: sent {len(prepared)}, got {len(embeddings)}"
                    )
                out: list[list[float]] = []
                for emb in embeddings:
                    vals = list(emb.values)
                    if len(vals) != dim:
                        raise DimensionMismatchError(
                            f"Model {model} returned {len(vals)}-d vector, expected {dim}-d"
                        )
                    out.append(l2_normalize(vals))
                return out
            except DimensionMismatchError:
                raise
            except Exception as e:
                last_err = e
                msg = str(e).lower()
                is_transient = any(tok in msg for tok in ("429", "resource_exhausted", "503", "500", "timeout", "unavailable"))
                if not is_transient and attempt >= 1:
                    break
                sleep_s = self.config.base_backoff_sec * (2 ** attempt)
                time.sleep(min(sleep_s, 12.0))

        raise RuntimeError(f"Gemini embedding request failed after retries: {last_err}")

    def embed_texts(
        self,
        texts: Sequence[str],
        *,
        task_type: str = "RETRIEVAL_DOCUMENT",
        analysis_id: str | None = None,
        user_id: str | None = None,
        operation: str = "embed_texts",
    ) -> list[list[float]]:
        """Embeds a sequence of strings using two-tier cache + batched Gemini API calls."""
        if not texts:
            return []

        t0 = time.perf_counter()
        model = self.config.model_name
        dim = self.config.dimension
        ver = self.config.embedding_version

        results: list[list[float] | None] = [None] * len(texts)
        missing_indices: list[int] = []
        missing_hashes: list[str] = []
        missing_texts: list[str] = []
        seen_batch_hashes: dict[str, list[int]] = {}
        cache_hits = 0

        normalized_items: list[tuple[str, str]] = []
        hashes_to_check: list[str] = []
        for raw_text in texts:
            text = (raw_text or "").strip() or " "
            c_hash = compute_content_hash(text)
            normalized_items.append((text, c_hash))
            cache_key = (c_hash, model, dim, ver, task_type)
            if self._get_lru(cache_key) is None and c_hash not in hashes_to_check:
                hashes_to_check.append(c_hash)

        db_cached: dict[str, list[float]] = {}
        if hashes_to_check:
            db_cached = self.store.get_cached_embeddings_batch(
                hashes_to_check,
                model_name=model,
                dimension=dim,
                embedding_version=ver,
                task_type=task_type,
            )

        for idx, (text, c_hash) in enumerate(normalized_items):
            cache_key = (c_hash, model, dim, ver, task_type)
            cached = self._get_lru(cache_key)
            if cached is None:
                cached = db_cached.get(c_hash)
                if cached is not None:
                    if len(cached) != dim:
                        cached = None
                    else:
                        self._put_lru(cache_key, cached)

            if cached is not None:
                results[idx] = cached
                cache_hits += 1
            else:
                if c_hash in seen_batch_hashes:
                    seen_batch_hashes[c_hash].append(idx)
                else:
                    seen_batch_hashes[c_hash] = [idx]
                    missing_indices.append(idx)
                    missing_hashes.append(c_hash)
                    missing_texts.append(text)

        tokens_used = 0
        new_cache_rows: list[dict] = []
        batch_sz = max(1, self.config.batch_size)
        for b_start in range(0, len(missing_texts), batch_sz):
            b_texts = missing_texts[b_start : b_start + batch_sz]
            b_hashes = missing_hashes[b_start : b_start + batch_sz]
            vectors = self._embed_batch_remote(b_texts, task_type=task_type)

            for sub_i, vec in enumerate(vectors):
                c_hash = b_hashes[sub_i]
                tok_est = estimate_tokens(b_texts[sub_i])
                tokens_used += tok_est
                cache_key = (c_hash, model, dim, ver, task_type)
                self._put_lru(cache_key, vec)
                new_cache_rows.append(
                    {
                        "content_hash": c_hash,
                        "model_name": model,
                        "dimension": dim,
                        "embedding_version": ver,
                        "task_type": task_type,
                        "embedding": vec,
                        "token_estimate": tok_est,
                    }
                )
                for target_idx in seen_batch_hashes[c_hash]:
                    results[target_idx] = vec

        if new_cache_rows:
            self.store.put_cached_embeddings_batch(new_cache_rows)

        elapsed_ms = (time.perf_counter() - t0) * 1000.0
        self.store.log_usage(
            analysis_id=analysis_id,
            user_id=user_id,
            operation=operation,
            model_name=model,
            item_count=len(texts),
            cache_hits=cache_hits,
            token_estimate=tokens_used,
            latency_ms=round(elapsed_ms, 2),
        )
        return [r for r in results if r is not None]

    def embed_query(
        self,
        query: str,
        *,
        analysis_id: str | None = None,
        user_id: str | None = None,
        task_type: str = "RETRIEVAL_QUERY",
    ) -> list[float]:
        return self.embed_texts(
            [query],
            task_type=task_type,
            analysis_id=analysis_id,
            user_id=user_id,
            operation="embed_query",
        )[0]
