"""Hybrid Semantic Relationship Intelligence Analysis Engine.

10-Step Pipeline:
1. Parse & normalize WhatsApp conversation into indexed messages
2. Compute deterministic behavioral metrics (stats.py)
3. Generate & store Level A message embeddings
4. Generate & store Level B context-window embeddings
5. Extract candidate behavioral events per chunk with Gemini (Pass A)
6. Strictly validate every quote, speaker, index, and protective-concern guardrail (Pass B)
7. Build & store Level C validated behavioral episode embeddings + verified findings
8. Retrieve semantically relevant examples, contexts, and episodes (HybridRetriever)
9. Send grounded stats + episodes + retrieved contexts + verified evidence to Gemini (Pass C)
10. Produce canonical Report with behavioral episodes & embedding metadata
"""

from __future__ import annotations

import json
import os
import re
import time
import uuid
from datetime import datetime, timezone
from concurrent.futures import ThreadPoolExecutor
from typing import Any

from google import genai
from google.genai import types

from db import BaseVectorStore, get_vector_store
from deep_engine import (
    build_counter_evidence,
    build_words_vs_actions,
    enrich_report_five_levels,
    plan_chronological_batches,
)
from embeddings import GeminiEmbeddingService
from lenses import get_lens
from retrieval import HybridRetriever
from schemas import (
    BehaviorEvent,
    BehavioralEpisode,
    ChunkBehaviorEvents,
    CoverageInfo,
    DeterministicStats,
    EmbeddingStats,
    Report,
    SynthesisCoreOutput,
    VerifiedEvidence,
)
from stats import compute_deterministic_stats
from taxonomy import evaluate_apology_in_context, get_taxonomy_prompt_text
from vector_pipeline import (
    build_validated_episodes,
    index_context_embeddings,
    index_episode_embeddings,
    index_message_embeddings,
    persist_verified_findings,
)
from verifier import verify_and_filter_events

CHUNK_SIZE = 180
OVERLAP = 12
_raw_env_model = (os.getenv("GEMINI_MODEL") or "").strip()
MODEL = "gemini-3.1-flash-lite" if _raw_env_model in ("", "gemini-3.8-flash") else _raw_env_model

SYSTEM_RULES = """You are UnTangle's Relationship Intelligence & Behavioral Communication Analyst. Be razor-sharp, fair, context-aware, and realistic.
Your core rules:
1. Describe BEHAVIOR PATTERNS clearly without clinical disorder diagnoses (no "narcissist", "borderline", or "abuser"), AND never soften real emotional blackmail, threats, guilt-tripping, contempt, ultimatums, or humiliation into vague filler.
2. UNDERSTAND MEANING IN CONTEXT (NEVER KEYWORDS ALONE): Look at what came before and after each message across English, Urdu, Roman Urdu, Hindi, Hinglish, and emojis. Distinguish observable behavior, plausible intent, and actual impact.
3. CONTEXTUAL APOLOGY RULE: NEVER automatically classify conditional or farewell apologies ("if I ever hurt you", "agr hurt howa houn", "maaf kar dena") as manipulation purely from phrasing. Check surrounding messages, specific ownership, recurrence, and subsequent behaviour. Genuine apologies stay `accountability_genuine_repair`; only conditional/martyr deflections paired with blame reversal, repeated violation, or victim-playing without ownership belong in `manip_conditional_apology` / `manip_guilt_tripping`.
4. HUMOUR VS HUMILIATION & CARE VS PRESSURE: Distinguish harmless mutual banter (reciprocated laughter, zero distress) from `manip_humiliation_as_humor` ("just a joke, you're too sensitive" after hurting someone). Distinguish genuine protective care (`support_protective_scolding` for health/safety/exams) from `manip_care_as_pressure` ("you keep making me act this way"). Distinguish `healthy_space_communication` (calm communicated break + constructive return) from punitive silent treatment.
5. COUNTER-EVIDENCE & UNCERTAINTY: Actively look for counter-evidence for both people. Separate severity from confidence, allow "uncertain" / "No clear concerning pattern detected", and judge BOTH participants by the exact same standard.
6. NO GENERIC CLICHÉS: Never write filler like "practice reassurance", "self-soothe", "use I-statements", or "communicate openly". Ground every point in observed chat habits and exact verbatim quotes.
7. If risk of self-harm leverage, intimidation, or threats is detected, surface a calm, direct safety notice immediately.
"""


def _utc_now_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


def _log_diag(entry: dict[str, Any]) -> dict[str, Any]:
    """Emits privacy-safe structured JSON telemetry (zero chat text or API keys)."""
    safe_fields = {
        "job_id": entry.get("job_id", ""),
        "stage": entry.get("stage", ""),
        "started_at": entry.get("started_at", ""),
        "ended_at": entry.get("ended_at", ""),
        "duration_ms": round(float(entry.get("duration_ms", 0.0)), 2),
        "message_count": int(entry.get("message_count", 0)),
        "batch_count": int(entry.get("batch_count", 0)),
        "model": entry.get("model", ""),
        "input_tokens": int(entry.get("input_tokens", 0)),
        "output_tokens": int(entry.get("output_tokens", 0)),
        "retry_count": int(entry.get("retry_count", 0)),
        "exception_type": entry.get("exception_type", ""),
        "status": entry.get("status", "ok"),
    }
    print(json.dumps({"untangle_diag": safe_fields}, ensure_ascii=False))
    return safe_fields


def _client(timeout_sec: float = 42.0) -> genai.Client:
    return genai.Client(
        api_key=os.environ["GEMINI_API_KEY"],
        http_options=types.HttpOptions(timeout=int(max(5.0, timeout_sec) * 1000)),
    )


def _call_gemini(prompt: str, schema, *, timeout_sec: float = 22.0, telemetry: dict[str, Any] | None = None):
    client = _client(timeout_sec=timeout_sec)
    candidate_models = [MODEL, "gemini-3.1-flash-lite", "gemini-3.5-flash-lite", "gemini-4-hydrogen"]
    models_ordered = list(dict.fromkeys(candidate_models))
    last_err: Exception | None = None
    retries_total = 0

    for m in models_ordered:
        use_schema = True
        for attempt in range(2):
            try:
                cfg_kwargs: dict[str, Any] = {
                    "system_instruction": SYSTEM_RULES,
                    "response_mime_type": "application/json",
                    "temperature": 0.2,
                }
                effective_prompt = prompt
                if use_schema:
                    cfg_kwargs["response_schema"] = schema
                else:
                    schema_keys = list(schema.model_fields.keys())
                    effective_prompt = (
                        f"{prompt}\n\nSTRICT OUTPUT RULE: Return ONLY valid JSON object matching keys: "
                        f"{json.dumps(schema_keys)}."
                    )
                r = client.models.generate_content(
                    model=m,
                    contents=effective_prompt,
                    config=types.GenerateContentConfig(**cfg_kwargs),
                )
                parsed = schema.model_validate_json(r.text)
                if telemetry is not None:
                    usage = getattr(r, "usage_metadata", None)
                    telemetry["model"] = m
                    telemetry["input_tokens"] = int(telemetry.get("input_tokens", 0)) + int(getattr(usage, "prompt_token_count", 0) or 0)
                    telemetry["output_tokens"] = int(telemetry.get("output_tokens", 0)) + int(getattr(usage, "candidates_token_count", 0) or 0)
                    telemetry["retry_count"] = int(telemetry.get("retry_count", 0)) + retries_total
                return parsed
            except Exception as e:
                last_err = e
                retries_total += 1
                err_str = str(e).lower()
                if use_schema and ("400" in err_str or "too many states" in err_str or "invalid_argument" in err_str):
                    # Immediately retry without compiled grammar schema so large schemas never fail with 400
                    use_schema = False
                    continue
                if "503" in err_str or "429" in err_str or "high demand" in err_str or "timeout" in err_str:
                    time.sleep(0.6 * (attempt + 1))
                    continue
                break
    if telemetry is not None and last_err is not None:
        telemetry["retry_count"] = retries_total
        telemetry["exception_type"] = type(last_err).__name__
    raise RuntimeError(f"Gemini generation failed on candidate models: {last_err}")


def fmt_indexed(msgs: list[dict[str, Any]]) -> str:
    lines = []
    for m in msgs:
        idx = m["index"]
        ts = m.get("ts", "")
        sender = m["sender"]
        text = m["text"]
        lines.append(f"[{idx}] [{ts}] {sender}: {text}")
    return "\n".join(lines)


_RED_DRAMA_RE = re.compile(
    r"\b(kill myself|suicide|mar jaunga|mar jaungi|khudkushi|goodbye|khuda hafiz|remove my number|"
    r"block you|blocking you|regret|curse|pagal|jahil|badtameez|ghatiya|zaleel|bakwas|shut up|"
    r"sharam|blame|your fault|meri galti nahi|blackmail|expose|threat|dhamki|leave me alone|break ?up|"
    r"ab nahi disturb|mat karo baat|done with you)\b",
    re.IGNORECASE,
)

_MARTYR_APOLOGY_RE = re.compile(
    r"(if i ever hurt|agr .*hurt howa|dil sy mazrat|heartfelt apologies|maaf kar dena|forgive me for everything|"
    r"i guess i'?m always the villain|sab meri galti|always my fault)",
    re.IGNORECASE,
)

_SIGNAL_RE = re.compile(
    r"\b(sorry|maaf|mazrat|hurt|care|safety|health|sleep|exam|eat|love|miss|proud|thanks|shukriya|"
    r"blame|fault|block|goodbye|remove|regret|kill|suicide|mar|pagal|jahil|badtameez|ghatiya|zaleel|"
    r"busy|ignore|avoid|whatever|fine|hahaha|password|location|overreact|crazy|boundary|space)\b",
    re.IGNORECASE,
)


def _scan_full_chat_drama(indexed_messages: list[dict[str, Any]], person_a: str, person_b: str) -> dict[str, Any]:
    """Deterministic 100%-message bilingual forensic drama & conflict-burst scan (<5ms)."""
    n = len(indexed_messages)
    if n == 0:
        return {"drama_hits": {}, "conflict_bursts": [], "early_vs_late_shift": "insufficient"}

    hits_per_speaker: dict[str, int] = {person_a: 0, person_b: 0}
    martyr_quotes: list[dict[str, Any]] = []
    drama_indices: list[int] = []

    for pos, m in enumerate(indexed_messages):
        txt = m.get("text", "")
        speaker = m.get("sender", "")
        is_red = bool(_RED_DRAMA_RE.search(txt))
        is_martyr = bool(_MARTYR_APOLOGY_RE.search(txt))
        if is_red or is_martyr:
            drama_indices.append(pos)
            for p_name in (person_a, person_b):
                if p_name.lower() in speaker.lower() or speaker.lower() in p_name.lower():
                    hits_per_speaker[p_name] = hits_per_speaker.get(p_name, 0) + 1
            if is_martyr and len(martyr_quotes) < 4:
                martyr_quotes.append({"index": m["index"], "speaker": speaker, "text": txt[:160]})

    # Group nearby drama hits (<=8 msgs apart) into dense conflict bursts
    bursts: list[dict[str, Any]] = []
    cur_group: list[int] = []
    for pos in drama_indices:
        if not cur_group or pos - cur_group[-1] <= 8:
            cur_group.append(pos)
        else:
            if len(cur_group) >= 2:
                bursts.append(
                    {
                        "range": f"#{indexed_messages[cur_group[0]]['index']}-#{indexed_messages[cur_group[-1]]['index']}",
                        "hits": len(cur_group),
                        "excerpts": [
                            f"[{indexed_messages[p]['index']}] {indexed_messages[p]['sender']}: {indexed_messages[p]['text'][:120]}"
                            for p in cur_group[:3]
                        ],
                    }
                )
            cur_group = [pos]
    if len(cur_group) >= 2:
        bursts.append(
            {
                "range": f"#{indexed_messages[cur_group[0]]['index']}-#{indexed_messages[cur_group[-1]]['index']}",
                "hits": len(cur_group),
                "excerpts": [
                    f"[{indexed_messages[p]['index']}] {indexed_messages[p]['sender']}: {indexed_messages[p]['text'][:120]}"
                    for p in cur_group[:3]
                ],
            }
        )
    bursts.sort(key=lambda b: b["hits"], reverse=True)

    half = max(1, n // 2)
    early_hits = sum(1 for p in drama_indices if p < half)
    late_hits = sum(1 for p in drama_indices if p >= half)
    shift = (
        f"escalating ({early_hits} drama hits in first half -> {late_hits} in second half)"
        if late_hits > early_hits + 1
        else (
            f"cooling ({early_hits} early -> {late_hits} recent)"
            if early_hits > late_hits + 1
            else f"steady ({early_hits} early vs {late_hits} recent)"
        )
    )
    return {
        "total_scanned": n,
        "drama_hits": hits_per_speaker,
        "martyr_non_apologies": martyr_quotes,
        "conflict_bursts": bursts[:4],
        "early_vs_late_shift": shift,
    }


def _select_high_signal_slice(indexed_messages: list[dict[str, Any]], max_count: int = 160) -> list[dict[str, Any]]:
    """Selects up to 160 high-signal messages: prioritizes ALL red/drama bursts + martyr apologies + timeline anchors."""
    n = len(indexed_messages)
    if n <= max_count:
        return indexed_messages

    keep_pos: set[int] = set()
    # 1. Prioritize acute drama / martyr-apology turns + immediate 1-turn neighbors (~90 budget)
    for i, m in enumerate(indexed_messages):
        if len(keep_pos) >= int(max_count * 0.56):
            break
        txt = m.get("text", "")
        if _RED_DRAMA_RE.search(txt) or _MARTYR_APOLOGY_RE.search(txt):
            for nb in (i - 1, i, i + 1):
                if 0 <= nb < n:
                    keep_pos.add(nb)

    # 2. Recent tail (~25 messages)
    for i in range(max(0, n - 25), n):
        keep_pos.add(i)

    # 3. Evenly spaced timeline anchors across full chat (~35 messages)
    step = max(1, n // 35)
    for i in range(0, n, step):
        keep_pos.add(i)

    # 4. Fill remaining slots with general signal hits
    for i, m in enumerate(indexed_messages):
        if len(keep_pos) >= max_count:
            break
        if _SIGNAL_RE.search(m.get("text", "")):
            keep_pos.add(i)

    sorted_pos = sorted(keep_pos)[:max_count]
    return [indexed_messages[p] for p in sorted_pos]


def _build_indexed_messages(messages: list[dict[str, Any]]) -> list[dict[str, Any]]:
    return [
        {
            "index": i,
            "ts": m.get("ts", ""),
            "sender": m["sender"],
            "text": m["text"],
        }
        for i, m in enumerate(messages, 1)
    ]


def _select_compact_verified_events(events: list[VerifiedEvidence], limit: int = 36) -> list[dict[str, Any]]:
    """Keeps top diverse verified events with compact fields so Pass C prompt stays fast and bounded."""
    if not events:
        return []
    ordered = sorted(events, key=lambda e: (-float(e.confidence or 0.5), int(e.message_index)))
    picked: list[dict[str, Any]] = []
    seen_buckets: dict[tuple[str, str], int] = {}
    for ev in ordered:
        b_key = (ev.speaker, ev.behavior_id)
        if seen_buckets.get(b_key, 0) >= 3 and len(ordered) > limit:
            continue
        seen_buckets[b_key] = seen_buckets.get(b_key, 0) + 1
        picked.append(
            {
                "message_index": ev.message_index,
                "timestamp": ev.timestamp,
                "speaker": ev.speaker,
                "behavior_id": ev.behavior_id,
                "quote": (ev.quote or "")[:220],
                "context_note": (ev.context_note or "")[:160],
                "tone": ev.tone,
                "tones": ev.tones[:4],
                "behaviors": ev.behaviors[:4],
                "confidence": ev.confidence,
                "reason_behind_behavior": (ev.reason_behind_behavior or "")[:160],
                "innocent_alternative": (ev.innocent_alternative or "")[:140],
                "translation": (ev.translation or "")[:140],
            }
        )
        if len(picked) >= limit:
            break
    picked.sort(key=lambda x: int(x["message_index"]))
    return picked


def prepare_job_state(
    messages: list[dict[str, Any]],
    person_a: str,
    person_b: str,
    relationship_type: str,
    *,
    job_id: str = "",
) -> dict[str, Any]:
    """Computes deterministic stats, coverage, forensics, and compact chronological batch ranges (<100ms)."""
    t0 = time.perf_counter()
    started = _utc_now_iso()
    indexed_messages = _build_indexed_messages(messages)
    stats = compute_deterministic_stats(indexed_messages, person_a, person_b)
    full_forensics = _scan_full_chat_drama(indexed_messages, person_a, person_b)
    batches, coverage = plan_chronological_batches(
        indexed_messages,
        batch_size=CHUNK_SIZE,
        overlap=OVERLAP,
        max_deep_batches=6,
    )
    batch_specs = [
        {
            "batch_num": int(b["batch_num"]),
            "start_idx": int(b["messages"][0]["index"]) - 1,
            "end_idx": int(b["messages"][-1]["index"]),
            "ctx_start": max(0, int(b["context"][0]["index"]) - 1) if b["context"] else int(b["messages"][0]["index"]) - 1,
            "ctx_end": int(b["context"][-1]["index"]) if b["context"] else int(b["messages"][0]["index"]) - 1,
        }
        for b in batches
        if b["messages"]
    ]
    diag = _log_diag(
        {
            "job_id": job_id,
            "stage": "prepare_stats_and_batches",
            "started_at": started,
            "ended_at": _utc_now_iso(),
            "duration_ms": (time.perf_counter() - t0) * 1000.0,
            "message_count": len(indexed_messages),
            "batch_count": len(batch_specs),
            "status": "ok",
        }
    )
    return {
        "stats": stats.model_dump(),
        "coverage": coverage.model_dump(),
        "full_forensics": full_forensics,
        "batch_specs": batch_specs,
        "next_batch_idx": 0,
        "candidate_events": [],
        "chunk_summaries": [],
        "msg_vec_count": 0,
        "ctx_vec_count": 0,
        "diagnostics": [diag],
    }


def run_job_batch_step(
    *,
    indexed_messages: list[dict[str, Any]],
    state: dict[str, Any],
    person_a: str,
    person_b: str,
    relationship_type: str,
    context_note: str = "",
    analysis_id: str,
    user_id: str,
    store: BaseVectorStore,
    embedder: GeminiEmbeddingService | None = None,
    enable_embeddings: bool = True,
    max_batches_per_step: int = 3,
) -> tuple[dict[str, Any], bool]:
    """Executes up to max_batches_per_step chronological Pass A batches + batched embeddings."""
    t0 = time.perf_counter()
    started = _utc_now_iso()
    batch_specs: list[dict[str, Any]] = list(state.get("batch_specs") or [])
    next_idx = int(state.get("next_batch_idx", 0))
    total_batches = len(batch_specs)

    if next_idx >= total_batches:
        return state, True

    lens = get_lens(relationship_type)
    taxonomy_prompt = get_taxonomy_prompt_text()
    full_forensics = state.get("full_forensics") or {}
    total_msgs = len(indexed_messages)
    slice_specs = batch_specs[next_idx : next_idx + max(1, max_batches_per_step)]

    # Deduplicated slice messages for Level A/B embeddings in this step
    seen_pos: set[int] = set()
    step_msgs: list[dict[str, Any]] = []
    for sp in slice_specs:
        for m in indexed_messages[int(sp["start_idx"]) : int(sp["end_idx"])]:
            mi = int(m["index"])
            if mi not in seen_pos:
                seen_pos.add(mi)
                step_msgs.append(m)

    telemetry_agg: dict[str, Any] = {"model": "", "input_tokens": 0, "output_tokens": 0, "retry_count": 0, "exception_type": ""}

    def _run_spec(sp: dict[str, Any]):
        n = int(sp["batch_num"])
        chunk_msgs = indexed_messages[int(sp["start_idx"]) : int(sp["end_idx"])]
        ctx_msgs = indexed_messages[int(sp["ctx_start"]) : int(sp["ctx_end"])]
        prompt = f"""PASS A (LEVELS 1 & 2): CONTEXTUAL MESSAGE & INTERACTION EXTRACTION
Person A = {person_a}
Person B = {person_b}
Relationship Type = {lens['label']} ({lens['id']})
User Context Note = {context_note or 'None provided'}
Lens Focus: {', '.join(lens['focus_areas'])}
Specific Lens Guidance: {lens['system_guidance']}

FULL-CHAT FORENSIC SCAN (100% of {total_msgs} messages):
{json.dumps(full_forensics, ensure_ascii=False)}

TAXONOMY OF BEHAVIORS TO DETECT:
{taxonomy_prompt}

CHRONOLOGICAL BATCH {n}/{total_batches} (Messages {chunk_msgs[0]['index']} to {chunk_msgs[-1]['index']}):
"""
        if ctx_msgs:
            prompt += f"\n--- PRIOR CONVERSATION CONTEXT (preserved from previous batch, background only) ---\n{fmt_indexed(ctx_msgs)}\n"

        prompt += f"""\n--- ACTIVE CHRONOLOGICAL EXCHANGE ---\n{fmt_indexed(chunk_msgs)}

TASK:
Analyze interactions in full before/after context for BOTH {person_a} and {person_b}. Catch disguised patterns AND genuine healthy repair/care/space:
1. message_index: exact integer matching [idx].
2. speaker: exact name ({person_a} or {person_b}).
3. behavior_id: exact ID from the taxonomy.
4. quote: EXACT verbatim excerpt from that message. NEVER paraphrase or invent.
5. context_note: what triggered it, the other person's reaction, and what followed.
6. tone: primary emotional tone; AND populate `tones` and `behaviors` lists.
7. reason_behind_behavior: distinguish observable words vs plausible intent vs actual impact. Never auto-flag conditional apologies/jokes/breaks without checking surrounding turns.
8. intensity (1..3), confidence (0.0..1.0), innocent_alternative, translation.
"""
        t_local: dict[str, Any] = {}
        try:
            res: ChunkBehaviorEvents = _call_gemini(prompt, ChunkBehaviorEvents, timeout_sec=18.0, telemetry=t_local)
            return res.events, (f"Batch {n} (#{chunk_msgs[0]['index']}-#{chunk_msgs[-1]['index']}): {res.section_summary}" if res.section_summary else ""), t_local
        except Exception as e:
            t_local["exception_type"] = type(e).__name__
            return [], f"Batch {n}: Analyzed ({len(chunk_msgs)} messages)", t_local

    def _embed_step_msgs() -> int:
        if not (enable_embeddings and embedder is not None and step_msgs):
            return 0
        try:
            return index_message_embeddings(
                indexed_messages=step_msgs,
                analysis_id=analysis_id,
                user_id=user_id,
                embedder=embedder,
                store=store,
            )
        except Exception as e:
            print(f"[Embeddings] Warning during step message indexing: {type(e).__name__}: {e}")
            return 0

    def _embed_step_ctxs() -> int:
        if not (enable_embeddings and embedder is not None and step_msgs):
            return 0
        try:
            wins = index_context_embeddings(
                indexed_messages=step_msgs,
                analysis_id=analysis_id,
                user_id=user_id,
                embedder=embedder,
                store=store,
            )
            return len(wins)
        except Exception as e:
            print(f"[Embeddings] Warning during step context indexing: {type(e).__name__}: {e}")
            return 0

    cand_events: list[dict[str, Any]] = list(state.get("candidate_events") or [])
    chunk_summaries: list[str] = list(state.get("chunk_summaries") or [])
    msg_vec_added = 0
    ctx_vec_added = 0

    with ThreadPoolExecutor(max_workers=4) as pool:
        msg_fut = pool.submit(_embed_step_msgs)
        ctx_fut = pool.submit(_embed_step_ctxs)
        batch_futs = [pool.submit(_run_spec, sp) for sp in slice_specs]
        for fut in batch_futs:
            evts, sline, t_loc = fut.result()
            for ev in evts:
                cand_events.append(ev.model_dump())
            if sline:
                chunk_summaries.append(sline)
            if t_loc.get("model"):
                telemetry_agg["model"] = t_loc["model"]
            telemetry_agg["input_tokens"] += int(t_loc.get("input_tokens", 0))
            telemetry_agg["output_tokens"] += int(t_loc.get("output_tokens", 0))
            telemetry_agg["retry_count"] += int(t_loc.get("retry_count", 0))
            if t_loc.get("exception_type"):
                telemetry_agg["exception_type"] = t_loc["exception_type"]
        msg_vec_added = msg_fut.result()
        ctx_vec_added = ctx_fut.result()

    new_next = min(total_batches, next_idx + len(slice_specs))
    diags = list(state.get("diagnostics") or [])
    diags.append(
        _log_diag(
            {
                "job_id": analysis_id,
                "stage": f"batches_{next_idx + 1}_to_{new_next}",
                "started_at": started,
                "ended_at": _utc_now_iso(),
                "duration_ms": (time.perf_counter() - t0) * 1000.0,
                "message_count": len(step_msgs),
                "batch_count": len(slice_specs),
                "model": telemetry_agg["model"],
                "input_tokens": telemetry_agg["input_tokens"],
                "output_tokens": telemetry_agg["output_tokens"],
                "retry_count": telemetry_agg["retry_count"],
                "exception_type": telemetry_agg["exception_type"],
                "status": "ok",
            }
        )
    )

    updated = dict(state)
    updated["next_batch_idx"] = new_next
    updated["candidate_events"] = cand_events
    updated["chunk_summaries"] = chunk_summaries
    updated["msg_vec_count"] = int(state.get("msg_vec_count", 0)) + msg_vec_added
    updated["ctx_vec_count"] = int(state.get("ctx_vec_count", 0)) + ctx_vec_added
    updated["diagnostics"] = diags
    return updated, (new_next >= total_batches)


def run_job_synthesis_step(
    *,
    indexed_messages: list[dict[str, Any]],
    state: dict[str, Any],
    person_a: str,
    person_b: str,
    relationship_type: str,
    context_note: str = "",
    analysis_id: str,
    user_id: str,
    store: BaseVectorStore,
    embedder: GeminiEmbeddingService | None = None,
    enable_embeddings: bool = True,
) -> tuple[Report, list[dict[str, Any]]]:
    """Executes Pass B verification, Level 3-5 enrichment, retrieval, and lean Pass C Synthesis."""
    t_ver0 = time.perf_counter()
    started_ver = _utc_now_iso()
    lens = get_lens(relationship_type)
    stats = DeterministicStats(**(state.get("stats") or {}))
    coverage = CoverageInfo(**(state.get("coverage") or {}))
    full_forensics = state.get("full_forensics") or {}
    chunk_summaries: list[str] = list(state.get("chunk_summaries") or [])
    candidate_models = [BehaviorEvent(**e) for e in (state.get("candidate_events") or [])]
    msg_vec_count = int(state.get("msg_vec_count", 0))
    ctx_vec_count = int(state.get("ctx_vec_count", 0))
    total_msgs = len(indexed_messages)

    verified_events: list[VerifiedEvidence] = verify_and_filter_events(candidate_models, indexed_messages)
    episodes = build_validated_episodes(verified_events=verified_events, indexed_messages=indexed_messages)
    det_wva = build_words_vs_actions(indexed_messages, verified_events, person_a, person_b)
    det_counter = build_counter_evidence(indexed_messages, verified_events, det_wva)

    ep_vec_count = 0
    if enable_embeddings and embedder is not None:
        try:
            persist_verified_findings(
                verified_events=verified_events,
                analysis_id=analysis_id,
                user_id=user_id,
                store=store,
            )
            ep_vec_count = index_episode_embeddings(
                episodes=episodes,
                analysis_id=analysis_id,
                user_id=user_id,
                embedder=embedder,
                store=store,
            )
        except Exception as e:
            print(f"[Embeddings] Warning during episode indexing: {type(e).__name__}: {e}")

    retrieved_context_snippets: list[str] = []
    if enable_embeddings and embedder is not None and (msg_vec_count > 0 or ctx_vec_count > 0):
        try:
            retriever = HybridRetriever(store=store, embedder=embedder)
            retriever.invalidate_analysis(user_id, analysis_id)
            ret = retriever.retrieve(
                user_id=user_id,
                analysis_id=analysis_id,
                query=f"{lens['label']} {', '.join(lens['focus_areas'][:3])} {context_note}".strip(),
                relationship_lens=lens["id"],
                top_messages=6,
                top_contexts=4,
                top_episodes=4,
            )
            retrieved_context_snippets = [c["context_text"] for c in ret.contexts[:4]]
        except Exception as e:
            print(f"[Retrieval] Warning during synthesis retrieval: {type(e).__name__}: {e}")

    diags = list(state.get("diagnostics") or [])
    diags.append(
        _log_diag(
            {
                "job_id": analysis_id,
                "stage": "verify_episodes_and_retrieval",
                "started_at": started_ver,
                "ended_at": _utc_now_iso(),
                "duration_ms": (time.perf_counter() - t_ver0) * 1000.0,
                "message_count": len(verified_events),
                "batch_count": len(episodes),
                "status": "ok",
            }
        )
    )

    t_syn0 = time.perf_counter()
    started_syn = _utc_now_iso()
    compact_verified = _select_compact_verified_events(verified_events, limit=36)
    verified_events_json = json.dumps(compact_verified, ensure_ascii=False)
    episodes_json = json.dumps(episodes[:12], ensure_ascii=False)
    stats_json = stats.model_dump_json()

    synthesis_prompt = f"""PASS C (LEVELS 3, 4 & 5): DEEP 5-LEVEL RELATIONSHIP SYNTHESIS
Person A = {person_a}
Person B = {person_b}
Relationship Type = {lens['label']} ({lens['id']})
Lens Description = {lens['description']}
Lens Focus Areas = {json.dumps(lens['focus_areas'])}
Specific Lens Guidance = {lens['system_guidance']}
User Context Note = {context_note or 'None provided'}

CONVERSATION COVERAGE:
{coverage.model_dump_json()}

DETERMINISTIC CHAT STATISTICS (mathematically verified):
{stats_json}

FULL-CHAT FORENSIC SCAN (100% of {total_msgs} messages):
{json.dumps(full_forensics, ensure_ascii=False)}

PRE-AUDIT WORDS VS ACTIONS COMPARISON:
{json.dumps([w.model_dump() for w in det_wva], ensure_ascii=False)}

PRE-AUDIT COUNTER-EVIDENCE & UNCERTAINTY:
{det_counter.model_dump_json()}

CHRONOLOGICAL BATCH SUMMARIES:
{chr(10).join(chunk_summaries[:10])}

VALIDATED BEHAVIORAL EPISODES (Level 3):
{episodes_json}

SEMANTICALLY RETRIEVED CONVERSATION WINDOWS:
{chr(10).join(retrieved_context_snippets)}

VERIFIED EVIDENCE DATABASE (ONLY cite quotes from here):
{verified_events_json}

INSTRUCTIONS (Deep internally, concise externally):
1. headline_verdict: 2-3 sharp, plain-English sentences calling out the true dynamic under the {lens['label']} lens. If evidence is light or healthy, state clearly: "No clear concerning pattern detected".
2. relationship_snapshot: fill overall_dynamic, primary_pattern, healthy_dynamic, main_concern, short_summary, confidence_note cleanly.
3. For both {person_a} and {person_b}, complete PersonProfileV2 (all 8 trait_evaluations, top 3-4 verified top_patterns, up to 3 concise green_flags and 3 red_flags). Keep genuine apologies/space requests/protective concern in green_flags; only flag conditional apologies when context proves blame deflection or repeated lack of accountability.
4. dynamics, lens_insights (2-3 items), risk_screen, action_plan (concrete, chat-specific, ZERO therapist clichés!), reality_check (whats_happening, strongest_evidence, whats_uncertain, what_to_watch_next), and limitations.
"""

    syn_telemetry: dict[str, Any] = {}
    try:
        core: SynthesisCoreOutput = _call_gemini(synthesis_prompt, SynthesisCoreOutput, timeout_sec=24.0, telemetry=syn_telemetry)
        diags.append(
            _log_diag(
                {
                    "job_id": analysis_id,
                    "stage": "pass_c_synthesis",
                    "started_at": started_syn,
                    "ended_at": _utc_now_iso(),
                    "duration_ms": (time.perf_counter() - t_syn0) * 1000.0,
                    "message_count": len(compact_verified),
                    "batch_count": len(episodes),
                    "model": syn_telemetry.get("model", MODEL),
                    "input_tokens": syn_telemetry.get("input_tokens", 0),
                    "output_tokens": syn_telemetry.get("output_tokens", 0),
                    "retry_count": syn_telemetry.get("retry_count", 0),
                    "status": "ok",
                }
            )
        )
    except Exception as e:
        diags.append(
            _log_diag(
                {
                    "job_id": analysis_id,
                    "stage": "pass_c_synthesis",
                    "started_at": started_syn,
                    "ended_at": _utc_now_iso(),
                    "duration_ms": (time.perf_counter() - t_syn0) * 1000.0,
                    "message_count": len(compact_verified),
                    "batch_count": len(episodes),
                    "model": syn_telemetry.get("model", MODEL),
                    "input_tokens": syn_telemetry.get("input_tokens", 0),
                    "output_tokens": syn_telemetry.get("output_tokens", 0),
                    "retry_count": syn_telemetry.get("retry_count", 0),
                    "exception_type": type(e).__name__,
                    "status": "error",
                }
            )
        )
        raise

    report = Report(**core.model_dump())
    report.stats = stats
    report.relationship_type = lens["id"]
    report.lens_used = lens["label"]
    report.summary = report.headline_verdict
    report.assessment = report.dynamics.effort_and_power_balance
    _post_audit_report(report, verified_events, indexed_messages)
    enrich_report_five_levels(
        report=report,
        indexed_messages=indexed_messages,
        verified_events=verified_events,
        coverage=coverage,
        person_a=person_a,
        person_b=person_b,
    )
    report.overall_indicative_score = _calculate_indicative_score(report)
    report.behavioral_episodes = [BehavioralEpisode(**ep) for ep in episodes]
    report.embedding_stats = EmbeddingStats(
        backend=store.backend_name,
        embedding_model=embedder.config.model_name if embedder else "disabled",
        embedding_dim=embedder.config.dimension if embedder else 0,
        embedding_version=embedder.config.embedding_version if embedder else "v1",
        message_vectors=msg_vec_count,
        context_vectors=ctx_vec_count,
        episode_vectors=ep_vec_count,
        verified_findings_count=len(verified_events),
    )
    return report, diags


def analyze(
    messages: list[dict[str, Any]],
    person_a: str,
    person_b: str,
    relationship_type: str,
    progress_callback=None,
    *,
    analysis_id: str | None = None,
    user_id: str = "default_user",
    context_note: str = "",
    store: BaseVectorStore | None = None,
    embedder: GeminiEmbeddingService | None = None,
    enable_embeddings: bool = True,
) -> Report:
    """Executes the full 5-level hybrid semantic + deterministic + Gemini relationship pipeline."""
    aid = analysis_id or str(uuid.uuid4())
    uid = (user_id or "default_user").strip() or "default_user"
    indexed_messages = _build_indexed_messages(messages)
    vec_store = store or get_vector_store()
    emb_service = embedder
    if enable_embeddings and emb_service is None and os.getenv("GEMINI_API_KEY"):
        emb_service = GeminiEmbeddingService(store=vec_store)

    if progress_callback:
        progress_callback("Preparing chronological batches & metrics...", 10)

    state = prepare_job_state(messages, person_a, person_b, relationship_type, job_id=aid)
    finished = False
    step_num = 0
    while not finished:
        step_num += 1
        if progress_callback:
            pct = min(65, 25 + step_num * 20)
            progress_callback("Analyzing chronological exchanges & embeddings...", pct)
        state, finished = run_job_batch_step(
            indexed_messages=indexed_messages,
            state=state,
            person_a=person_a,
            person_b=person_b,
            relationship_type=relationship_type,
            context_note=context_note,
            analysis_id=aid,
            user_id=uid,
            store=vec_store,
            embedder=emb_service,
            enable_embeddings=enable_embeddings,
            max_batches_per_step=3,
        )

    if progress_callback:
        progress_callback("Synthesizing 5-level insights...", 84)

    report, _ = run_job_synthesis_step(
        indexed_messages=indexed_messages,
        state=state,
        person_a=person_a,
        person_b=person_b,
        relationship_type=relationship_type,
        context_note=context_note,
        analysis_id=aid,
        user_id=uid,
        store=vec_store,
        embedder=emb_service,
        enable_embeddings=enable_embeddings,
    )

    if progress_callback:
        progress_callback("Analysis complete!", 100)

    return report


def _post_audit_report(
    report: Report,
    verified_events: list[VerifiedEvidence],
    indexed_messages: list[dict[str, Any]],
) -> None:
    """Contextually audits green_flags and red_flags (never auto-penalizes genuine or isolated conditional apologies)."""
    repeated_speakers = {
        ev.speaker.lower()
        for ev in verified_events
        if ev.behavior_id in ("manip_conditional_apology", "manip_guilt_tripping", "manip_blame_shifting_darvo")
    }
    for prof in (report.person_a_profile, report.person_b_profile):
        cleaned_greens: list[str] = []
        moved_reds: list[str] = []
        sp_has_verified_manip = prof.name.lower() in repeated_speakers if prof.name else False
        for g in prof.green_flags:
            if _MARTYR_APOLOGY_RE.search(g or "") and sp_has_verified_manip:
                cls, _ = evaluate_apology_in_context(g, repeated_offense=True)
                if cls != "accountability_genuine_repair":
                    moved_reds.append(f"Contextually blame-redirecting / conditional apology: {g}")
                    continue
            cleaned_greens.append(g)
        prof.green_flags = cleaned_greens[:3]
        prof.red_flags = (moved_reds + list(prof.red_flags))[:3]


def _calculate_indicative_score(report: Report) -> int:
    base = 75
    for prof in (report.person_a_profile, report.person_b_profile):
        for eval_item in prof.trait_evaluations:
            lvl = eval_item.level
            trait_key = eval_item.trait_key
            if trait_key in ["manipulation_patterns", "disrespect_rudeness", "control_jealousy"]:
                if lvl == "occasional":
                    base -= 3
                elif lvl == "recurring":
                    base -= 8
                elif lvl == "pervasive":
                    base -= 15
            elif trait_key in ["emotional_support", "accountability", "loyalty_reliability", "honesty_transparency", "conflict_style"]:
                if lvl in ("recurring", "pervasive"):
                    base += 3
                elif lvl == "not_observed":
                    base -= 2
    return max(15, min(95, base))
