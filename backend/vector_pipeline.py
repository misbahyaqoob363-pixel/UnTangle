"""Three-Level Semantic Indexing Pipeline for UnTangle.

Level A: Message-level embeddings (individual messages with sender, timestamp, stable ID)
Level B: Context-level embeddings (overlapping conversational segments split by turn boundaries & time gaps)
Level C: Behavioral episode embeddings (validated interaction episodes linked back to verified evidence)
"""

from __future__ import annotations

import hashlib
import re
from typing import Any

from db import BaseVectorStore
from embeddings import GeminiEmbeddingService, compute_content_hash
from schemas import VerifiedEvidence
from stats import parse_ts
from taxonomy import TAXONOMY, classify_episode_type, extract_tones_and_behaviors


def _norm_sender_id(sender: str) -> str:
    return re.sub(r"\s+", "_", (sender or "unknown").strip().lower())


def index_message_embeddings(
    *,
    indexed_messages: list[dict[str, Any]],
    analysis_id: str,
    user_id: str,
    embedder: GeminiEmbeddingService,
    store: BaseVectorStore,
) -> int:
    """Level A: Generates and persists idempotent message-level embeddings."""
    if not indexed_messages:
        return 0

    texts = [f"{m['sender']}: {m['text']}" for m in indexed_messages]
    vectors = embedder.embed_texts(
        texts,
        task_type="RETRIEVAL_DOCUMENT",
        analysis_id=analysis_id,
        user_id=user_id,
        operation="message_embeddings",
    )

    rows = []
    for msg, vec in zip(indexed_messages, vectors):
        idx = int(msg["index"])
        rows.append(
            {
                "analysis_id": analysis_id,
                "user_id": user_id,
                "message_id": f"{analysis_id}:{idx}",
                "message_index": idx,
                "sender_id": msg["sender"],
                "message_ts": msg.get("ts", ""),
                "message_text": msg["text"],
                "content_hash": compute_content_hash(f"{msg['sender']}: {msg['text']}"),
                "embedding": vec,
                "embedding_model": embedder.config.model_name,
                "embedding_dim": embedder.config.dimension,
                "embedding_version": embedder.config.embedding_version,
            }
        )
    return store.upsert_message_embeddings(rows)


def build_context_windows(
    indexed_messages: list[dict[str, Any]],
    *,
    window_size: int = 6,
    overlap: int = 2,
    session_gap_hours: float = 4.0,
) -> list[dict[str, Any]]:
    """Level B segmentation: builds overlapping conversational segments, splitting cleanly at >=4h gaps."""
    if not indexed_messages:
        return []

    # First split into conversational sessions by >=4h gap so unrelated days stay separated
    sessions: list[list[dict[str, Any]]] = []
    current_session: list[dict[str, Any]] = []
    prev_dt = None

    for msg in indexed_messages:
        cur_dt = parse_ts(msg.get("ts", ""))
        if current_session and cur_dt and prev_dt:
            gap_h = (cur_dt - prev_dt).total_seconds() / 3600.0
            if gap_h >= session_gap_hours:
                sessions.append(current_session)
                current_session = []
        current_session.append(msg)
        if cur_dt:
            prev_dt = cur_dt

    if current_session:
        sessions.append(current_session)

    step = max(1, window_size - overlap)
    windows: list[dict[str, Any]] = []
    win_counter = 0

    for sess in sessions:
        if len(sess) <= window_size:
            chunks = [sess]
        else:
            chunks = []
            i = 0
            while i < len(sess):
                chunks.append(sess[i : i + window_size])
                if i + window_size >= len(sess):
                    break
                i += step

        for chunk in chunks:
            win_counter += 1
            start_idx = int(chunk[0]["index"])
            end_idx = int(chunk[-1]["index"])
            speakers = list(dict.fromkeys(m["sender"] for m in chunk))
            source_ids = [int(m["index"]) for m in chunk]
            lines = [f"[{m['index']}] [{m.get('ts', '')}] {m['sender']}: {m['text']}" for m in chunk]
            ctx_text = "\n".join(lines)
            windows.append(
                {
                    "window_id": f"win_{win_counter}_{start_idx}_{end_idx}",
                    "start_index": start_idx,
                    "end_index": end_idx,
                    "speakers": speakers,
                    "source_message_ids": source_ids,
                    "start_ts": chunk[0].get("ts", ""),
                    "end_ts": chunk[-1].get("ts", ""),
                    "context_text": ctx_text,
                }
            )
    return windows


def index_context_embeddings(
    *,
    indexed_messages: list[dict[str, Any]],
    analysis_id: str,
    user_id: str,
    embedder: GeminiEmbeddingService,
    store: BaseVectorStore,
    window_size: int = 6,
    overlap: int = 2,
) -> list[dict[str, Any]]:
    """Level B: Embeds and stores overlapping context windows."""
    windows = build_context_windows(indexed_messages, window_size=window_size, overlap=overlap)
    if not windows:
        return []

    vectors = embedder.embed_texts(
        [w["context_text"] for w in windows],
        task_type="RETRIEVAL_DOCUMENT",
        analysis_id=analysis_id,
        user_id=user_id,
        operation="context_embeddings",
    )

    rows = []
    for w, vec in zip(windows, vectors):
        rows.append(
            {
                "analysis_id": analysis_id,
                "user_id": user_id,
                "window_id": w["window_id"],
                "start_index": w["start_index"],
                "end_index": w["end_index"],
                "speakers": w["speakers"],
                "source_message_ids": w["source_message_ids"],
                "start_ts": w["start_ts"],
                "end_ts": w["end_ts"],
                "context_text": w["context_text"],
                "content_hash": compute_content_hash(w["context_text"]),
                "embedding": vec,
                "embedding_model": embedder.config.model_name,
                "embedding_dim": embedder.config.dimension,
                "embedding_version": embedder.config.embedding_version,
            }
        )
    store.upsert_context_embeddings(rows)
    return windows


def build_validated_episodes(
    *,
    verified_events: list[VerifiedEvidence],
    indexed_messages: list[dict[str, Any]],
    proximity_gap: int = 12,
) -> list[dict[str, Any]]:
    """Level C: Builds validated behavioral episodes strictly from contextually verified evidence.

    Never creates episodes from vector similarity alone; every episode links directly to verified
    source message indices, timestamps, multi-label tones/behaviors, and alternative explanations.
    """
    if not verified_events:
        return []

    sorted_events = sorted(verified_events, key=lambda ev: ev.message_index)
    groups: list[list[VerifiedEvidence]] = []

    for ev in sorted_events:
        ep_type = classify_episode_type(
            behavior_id=ev.behavior_id,
            quote=ev.quote,
            tone=ev.tone,
            reason=ev.reason_behind_behavior,
        )
        if not groups:
            groups.append([ev])
            continue

        last_group = groups[-1]
        last_ev = last_group[-1]
        last_type = classify_episode_type(
            behavior_id=last_ev.behavior_id,
            quote=last_ev.quote,
            tone=last_ev.tone,
            reason=last_ev.reason_behind_behavior,
        )
        if ep_type == last_type and abs(ev.message_index - last_ev.message_index) <= proximity_gap:
            last_group.append(ev)
        else:
            groups.append([ev])

    episodes: list[dict[str, Any]] = []
    for idx, grp in enumerate(groups, 1):
        primary = grp[0]
        ep_type = classify_episode_type(
            behavior_id=primary.behavior_id,
            quote=primary.quote,
            tone=primary.tone,
            reason=primary.reason_behind_behavior,
        )
        all_tones: list[str] = []
        all_behaviors: list[str] = []
        indices: list[int] = []
        timestamps: list[str] = []
        quotes_preview: list[str] = []
        reasons: list[str] = []
        alts: list[str] = []
        speakers: list[str] = []

        for ev in grp:
            t_list, b_list = extract_tones_and_behaviors(
                behavior_id=ev.behavior_id,
                tone=ev.tone,
                quote=ev.quote,
                reason=ev.reason_behind_behavior,
                existing_tones=ev.tones,
                existing_behaviors=ev.behaviors,
            )
            for t in t_list:
                if t not in all_tones:
                    all_tones.append(t)
            for b in b_list:
                if b not in all_behaviors:
                    all_behaviors.append(b)
            if ev.message_index not in indices:
                indices.append(ev.message_index)
            if ev.timestamp and ev.timestamp not in timestamps:
                timestamps.append(ev.timestamp)
            if ev.speaker and ev.speaker not in speakers:
                speakers.append(ev.speaker)
            quotes_preview.append(f'{ev.speaker}: "{ev.quote}"')
            if ev.reason_behind_behavior:
                reasons.append(ev.reason_behind_behavior)
            if ev.innocent_alternative:
                alts.append(ev.innocent_alternative)

        tax = TAXONOMY.get(primary.behavior_id, {})
        severity = "none" if ep_type in ("protective_concern", "reassurance_support", "repair_attempt", "reciprocal_effort") else (
            "high" if len(grp) >= 3 else "moderate" if len(grp) == 2 else "low"
        )
        confidence = min(0.95, 0.55 + 0.12 * len(grp))
        summary = (
            f"Episode ({ep_type.replace('_', ' ')}) involving {', '.join(speakers)}: "
            f"{'; '.join(reasons[:2]) or tax.get('definition', '')} "
            f"Quotes: {' | '.join(quotes_preview[:3])}"
        ).strip()
        ep_hash = hashlib.sha256(f"{ep_type}:{indices}:{summary}".encode("utf-8")).hexdigest()[:12]

        episodes.append(
            {
                "episode_id": f"ep_{idx}_{ep_hash}",
                "episode_type": ep_type,
                "summary": summary,
                "tones": all_tones,
                "behaviors": all_behaviors,
                "confidence": round(confidence, 2),
                "severity": severity,
                "source_message_indices": indices,
                "timestamps": timestamps,
                "alternative_explanation": alts[0] if alts else tax.get("not_confused_with", ""),
            }
        )
    return episodes


def index_episode_embeddings(
    *,
    episodes: list[dict[str, Any]],
    analysis_id: str,
    user_id: str,
    embedder: GeminiEmbeddingService,
    store: BaseVectorStore,
) -> int:
    """Level C: Generates embeddings for validated behavioral episodes and persists them."""
    if not episodes:
        return 0

    vectors = embedder.embed_texts(
        [ep["summary"] for ep in episodes],
        task_type="RETRIEVAL_DOCUMENT",
        analysis_id=analysis_id,
        user_id=user_id,
        operation="episode_embeddings",
    )

    rows = []
    for ep, vec in zip(episodes, vectors):
        rows.append(
            {
                "analysis_id": analysis_id,
                "user_id": user_id,
                "episode_id": ep["episode_id"],
                "episode_type": ep["episode_type"],
                "summary": ep["summary"],
                "tones": ep["tones"],
                "behaviors": ep["behaviors"],
                "confidence": ep["confidence"],
                "severity": ep["severity"],
                "source_message_indices": ep["source_message_indices"],
                "timestamps": ep["timestamps"],
                "alternative_explanation": ep["alternative_explanation"],
                "content_hash": compute_content_hash(ep["summary"]),
                "embedding": vec,
                "embedding_model": embedder.config.model_name,
                "embedding_dim": embedder.config.dimension,
                "embedding_version": embedder.config.embedding_version,
            }
        )
    return store.upsert_episode_embeddings(rows)


def persist_verified_findings(
    *,
    verified_events: list[VerifiedEvidence],
    analysis_id: str,
    user_id: str,
    store: BaseVectorStore,
) -> int:
    """Stores verified findings alongside multi-label tone & behavior tags."""
    if not verified_events:
        return 0

    rows = []
    for idx, ev in enumerate(verified_events, 1):
        t_list, b_list = extract_tones_and_behaviors(
            behavior_id=ev.behavior_id,
            tone=ev.tone,
            quote=ev.quote,
            reason=ev.reason_behind_behavior,
            existing_tones=ev.tones,
            existing_behaviors=ev.behaviors,
        )
        ep_type = classify_episode_type(
            behavior_id=ev.behavior_id,
            quote=ev.quote,
            tone=ev.tone,
            reason=ev.reason_behind_behavior,
        )
        is_protective = ev.behavior_id in ("support_protective_scolding", "protective_concern_or_tough_love") or ep_type == "protective_concern"
        tax = TAXONOMY.get(ev.behavior_id, {})
        rows.append(
            {
                "analysis_id": analysis_id,
                "user_id": user_id,
                "finding_id": f"find_{idx}_{ev.message_index}_{compute_content_hash(ev.quote)[:8]}",
                "speaker": ev.speaker,
                "tones": t_list,
                "behaviors": b_list,
                "classification_id": "protective_concern_or_tough_love" if is_protective else (ev.behavior_id or ep_type),
                "classification_label": "Protective Concern" if is_protective else tax.get("label", ev.behavior_id or ep_type),
                "severity": "none" if is_protective or ep_type in ("reassurance_support", "repair_attempt", "reciprocal_effort") else "moderate",
                "confidence": float(getattr(ev, "confidence", 0.75) or 0.75),
                "quote": ev.quote,
                "message_index": ev.message_index,
                "message_ts": ev.timestamp,
                "reason_behind_behavior": ev.reason_behind_behavior,
                "innocent_alternative": ev.innocent_alternative,
                "is_protective": is_protective,
                "verified": True,
            }
        )
    return store.upsert_verified_findings(rows)
