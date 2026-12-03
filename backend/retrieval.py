"""Hybrid Semantic Retrieval & Contextual Reranking Engine for UnTangle.

Combines:
1. Vector cosine similarity across Level A (messages), Level B (contexts), and Level C (episodes)
2. PostgreSQL / token full-text search (FTS) score
3. Behavioral category / episode-type filtering
4. Speaker & message-index/timestamp filtering
5. Verified finding status & confidence weighting
6. Strict (user_id, analysis_id) isolation + retrieval caching
"""

from __future__ import annotations

import hashlib
import time
from collections import OrderedDict
from dataclasses import dataclass, field
from typing import Any

from db import BaseVectorStore
from embeddings import GeminiEmbeddingService


TOPIC_EPISODE_HINTS: dict[str, list[str]] = {
    "blame": ["blame_shifting", "conflict_escalation"],
    "fault": ["blame_shifting", "repair_attempt"],
    "darvo": ["blame_shifting"],
    "silent": ["emotional_withdrawal"],
    "ignore": ["emotional_withdrawal"],
    "ghost": ["emotional_withdrawal"],
    "withdraw": ["emotional_withdrawal"],
    "reply": ["emotional_withdrawal", "reciprocal_effort"],
    "late": ["emotional_withdrawal", "reciprocal_effort"],
    "support": ["reassurance_support", "protective_concern"],
    "care": ["reassurance_support", "protective_concern"],
    "protect": ["protective_concern"],
    "scold": ["protective_concern", "conflict_escalation"],
    "exam": ["protective_concern"],
    "health": ["protective_concern"],
    "sorry": ["repair_attempt", "guilt_induction"],
    "apolog": ["repair_attempt", "guilt_induction"],
    "guilt": ["guilt_induction"],
    "control": ["controlling_coercion"],
    "threat": ["controlling_coercion"],
    "boundary": ["boundary_setting", "boundary_violation"],
    "respect": ["boundary_setting", "conflict_escalation"],
    "invalid": ["invalidation"],
    "joke": ["conflict_escalation", "reassurance_support"],
    "humiliat": ["conflict_escalation"],
    "sensitive": ["conflict_escalation", "invalidation"],
    "promise": ["words_actions_mismatch", "reciprocal_effort"],
    "contradict": ["words_actions_mismatch"],
    "action": ["words_actions_mismatch"],
    "space": ["boundary_setting", "emotional_withdrawal"],
    "genuine": ["repair_attempt", "guilt_induction"],
    "pattern": ["blame_shifting", "guilt_induction", "emotional_withdrawal"],
}


@dataclass
class RetrievalResult:
    messages: list[dict[str, Any]] = field(default_factory=list)
    contexts: list[dict[str, Any]] = field(default_factory=list)
    episodes: list[dict[str, Any]] = field(default_factory=list)
    findings: list[dict[str, Any]] = field(default_factory=list)
    detected_episode_types: list[str] = field(default_factory=list)
    cache_hit: bool = False


class HybridRetriever:
    """Scoped hybrid semantic + FTS + metadata retriever with contextual reranking."""

    def __init__(
        self,
        *,
        store: BaseVectorStore,
        embedder: GeminiEmbeddingService,
        min_relevance: float = 0.22,
    ):
        self.store = store
        self.embedder = embedder
        self.min_relevance = min_relevance
        self._cache: OrderedDict[str, tuple[float, RetrievalResult]] = OrderedDict()
        self._cache_ttl_sec = 300.0
        self._cache_max = 256

    def invalidate_analysis(self, user_id: str, analysis_id: str) -> None:
        prefix = f"{user_id}:{analysis_id}:"
        for k in list(self._cache.keys()):
            if k.startswith(prefix):
                self._cache.pop(k, None)

    @staticmethod
    def infer_episode_types(query: str) -> list[str]:
        ql = (query or "").lower()
        found: list[str] = []
        for kw, types_list in TOPIC_EPISODE_HINTS.items():
            if kw in ql:
                for t in types_list:
                    if t not in found:
                        found.append(t)
        return found

    @staticmethod
    def _rerank_item(
        item: dict[str, Any],
        *,
        verified_indices: set[int],
        item_indices: list[int],
        confidence: float = 0.0,
        episode_match: bool = False,
        lens_hint: str = "",
    ) -> float:
        v_score = max(0.0, min(1.0, float(item.get("vector_score", 0.0))))
        f_score = max(0.0, min(1.0, float(item.get("fts_score", 0.0))))
        verified_boost = 0.12 if any(i in verified_indices for i in item_indices) else 0.0
        conf_boost = 0.08 * max(0.0, min(1.0, confidence))
        ep_boost = 0.10 if episode_match else 0.0
        lens_boost = 0.03 if lens_hint and lens_hint.lower() in str(item).lower() else 0.0
        return round((0.60 * v_score) + (0.20 * f_score) + verified_boost + conf_boost + ep_boost + lens_boost, 4)

    def retrieve(
        self,
        *,
        user_id: str,
        analysis_id: str,
        query: str,
        relationship_lens: str = "other",
        sender_id: str | None = None,
        min_index: int | None = None,
        max_index: int | None = None,
        top_messages: int = 8,
        top_contexts: int = 4,
        top_episodes: int = 4,
    ) -> RetrievalResult:
        if not user_id or not analysis_id:
            raise ValueError("user_id and analysis_id are required for isolated retrieval.")

        cache_sig = hashlib.sha256(
            f"{query}|{relationship_lens}|{sender_id}|{min_index}|{max_index}|{top_messages}|{top_contexts}|{top_episodes}".encode("utf-8")
        ).hexdigest()[:16]
        cache_key = f"{user_id}:{analysis_id}:{cache_sig}"

        cached = self._cache.get(cache_key)
        if cached is not None:
            ts_saved, res = cached
            if (time.time() - ts_saved) < self._cache_ttl_sec:
                return RetrievalResult(
                    messages=res.messages,
                    contexts=res.contexts,
                    episodes=res.episodes,
                    findings=res.findings,
                    detected_episode_types=res.detected_episode_types,
                    cache_hit=True,
                )
            self._cache.pop(cache_key, None)

        q_vec = self.embedder.embed_query(
            query,
            analysis_id=analysis_id,
            user_id=user_id,
            task_type="RETRIEVAL_QUERY",
        )
        ep_hints = self.infer_episode_types(query)

        findings = self.store.get_verified_findings(user_id=user_id, analysis_id=analysis_id)
        verified_indices = {int(f["message_index"]) for f in findings}

        raw_msgs = self.store.search_messages(
            user_id=user_id,
            analysis_id=analysis_id,
            query_embedding=q_vec,
            query_text=query,
            top_k=max(top_messages * 2, 12),
            sender_id=sender_id,
            embedding_model=self.embedder.config.model_name,
            embedding_version=self.embedder.config.embedding_version,
        )
        raw_ctxs = self.store.search_contexts(
            user_id=user_id,
            analysis_id=analysis_id,
            query_embedding=q_vec,
            query_text=query,
            top_k=max(top_contexts * 2, 8),
            embedding_model=self.embedder.config.model_name,
            embedding_version=self.embedder.config.embedding_version,
        )
        raw_eps = self.store.search_episodes(
            user_id=user_id,
            analysis_id=analysis_id,
            query_embedding=q_vec,
            query_text=query,
            top_k=max(top_episodes * 2, 8),
            embedding_model=self.embedder.config.model_name,
            embedding_version=self.embedder.config.embedding_version,
        )

        # Apply index bounds + contextual reranking + relevance threshold
        ranked_msgs = []
        for m in raw_msgs:
            idx = int(m["message_index"])
            if min_index is not None and idx < min_index:
                continue
            if max_index is not None and idx > max_index:
                continue
            score = self._rerank_item(
                m,
                verified_indices=verified_indices,
                item_indices=[idx],
                lens_hint=relationship_lens,
            )
            if score >= self.min_relevance or m.get("fts_score", 0.0) > 0.0:
                m["rerank_score"] = score
                ranked_msgs.append(m)
        ranked_msgs.sort(key=lambda x: x["rerank_score"], reverse=True)

        ranked_ctxs = []
        for c in raw_ctxs:
            if min_index is not None and int(c["end_index"]) < min_index:
                continue
            if max_index is not None and int(c["start_index"]) > max_index:
                continue
            src = [int(i) for i in (c.get("source_message_ids") or [])]
            score = self._rerank_item(
                c,
                verified_indices=verified_indices,
                item_indices=src,
                lens_hint=relationship_lens,
            )
            if score >= self.min_relevance or c.get("fts_score", 0.0) > 0.0:
                c["rerank_score"] = score
                ranked_ctxs.append(c)
        ranked_ctxs.sort(key=lambda x: x["rerank_score"], reverse=True)

        ranked_eps = []
        for ep in raw_eps:
            src = [int(i) for i in (ep.get("source_message_indices") or [])]
            ep_match = ep.get("episode_type") in ep_hints
            score = self._rerank_item(
                ep,
                verified_indices=verified_indices,
                item_indices=src,
                confidence=float(ep.get("confidence", 0.5)),
                episode_match=ep_match,
                lens_hint=relationship_lens,
            )
            if score >= self.min_relevance or ep_match or ep.get("fts_score", 0.0) > 0.0:
                ep["rerank_score"] = score
                ranked_eps.append(ep)
        ranked_eps.sort(key=lambda x: x["rerank_score"], reverse=True)

        # Filter findings relevant to query if query specifies topics, else top verified findings
        relevant_findings = [
            f
            for f in findings
            if not ep_hints
            or any(h in f.get("classification_id", "") or h in f.get("reason_behind_behavior", "").lower() for h in ep_hints)
            or any(tok in f.get("quote", "").lower() for tok in query.lower().split() if len(tok) > 3)
        ] or findings[:8]

        res = RetrievalResult(
            messages=ranked_msgs[:top_messages],
            contexts=ranked_ctxs[:top_contexts],
            episodes=ranked_eps[:top_episodes],
            findings=relevant_findings[:10],
            detected_episode_types=ep_hints,
            cache_hit=False,
        )
        self._cache[cache_key] = (time.time(), res)
        while len(self._cache) > self._cache_max:
            self._cache.popitem(last=False)
        return res
