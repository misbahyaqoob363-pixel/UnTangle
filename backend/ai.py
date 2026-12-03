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
from concurrent.futures import ThreadPoolExecutor
from typing import Any

from google import genai
from google.genai import types

from db import BaseVectorStore, get_vector_store
from embeddings import GeminiEmbeddingService
from lenses import get_lens
from retrieval import HybridRetriever
from schemas import (
    BehaviorEvent,
    BehavioralEpisode,
    ChunkBehaviorEvents,
    EmbeddingStats,
    Report,
    VerifiedEvidence,
)
from stats import compute_deterministic_stats
from taxonomy import get_taxonomy_prompt_text
from vector_pipeline import (
    build_validated_episodes,
    index_context_embeddings,
    index_episode_embeddings,
    index_message_embeddings,
    persist_verified_findings,
)
from verifier import verify_and_filter_events

CHUNK_SIZE = 400
OVERLAP = 25
MODEL = os.getenv("GEMINI_MODEL", "gemini-3.8-flash")

SYSTEM_RULES = """You are an expert Relationship Intelligence & Behavioral Communication Analyst.
Your core rules:
1. Describe BEHAVIOR PATTERNS, not character verdicts. Never output diagnostic clinical labels like "narcissist", "abuser", "borderline", "toxic person", or any mental health disorder. Use phrases like "pattern consistent with...", "communication dynamic marked by...".
2. Base every observation on verifiable messages. Require repeated or clearly severe behavior before classifying as "recurring" or "pervasive".
3. Differentiate between healthy emotional expression (sadness, vulnerability, needing reassurance, communicating exhaustion) and manipulative/controlling patterns (guilt-tripping, silent treatment as punishment, DARVO blame-shifting, boundary violation).
4. Separate observable facts from possible interpretations. For every contested or critical item, include the innocent alternative reading.
5. Judge both people with the exact same objective standard.
6. Support English, Urdu, Roman Urdu, Hindi, Hinglish, emojis and sarcasm. Quote the original text accurately and add a short English translation when needed.
7. If the chat is mostly healthy and constructive, say so clearly. Avoid false positives.
8. If risk of intimidation, threats, or severe harassment is detected, generate a calm safety notice recommending trusted support. Never encourage direct confrontation.
9. TONE & INTENT OVER SURFACE HARSHNESS: Never label protective scolding, tough-love accountability, or firm concern for the other person's wellbeing (health, safety, studies, career, avoiding harm) as rudeness, disrespect, or manipulation. Examples like "Don't drive if you're feeling sleepy", "Please take care of your health", "I am telling you this because I care about you" are protective concern, NEVER controlling or abusive. Always populate multi-label `tones` and `behaviors`, `reason_behind_behavior`, and `innocent_alternative`.
"""


def _client() -> genai.Client:
    return genai.Client(api_key=os.environ["GEMINI_API_KEY"])


def _call_gemini(prompt: str, schema):
    client = _client()
    candidate_models = [MODEL, "gemini-3.1-flash-lite", "gemini-3.5-flash-lite", "gemini-3.8-flash"]
    # Deduplicate while preserving order
    models_ordered = list(dict.fromkeys(candidate_models))
    last_err = None

    for m in models_ordered:
        for attempt in range(3):
            try:
                r = client.models.generate_content(
                    model=m,
                    contents=prompt,
                    config=types.GenerateContentConfig(
                        system_instruction=SYSTEM_RULES,
                        response_mime_type="application/json",
                        response_schema=schema,
                        temperature=0.2,
                    ),
                )
                return schema.model_validate_json(r.text)
            except Exception as e:
                last_err = e
                err_str = str(e)
                if "503" in err_str or "429" in err_str or "high demand" in err_str.lower():
                    time.sleep(2 * (attempt + 1))
                    continue
                break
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


_SIGNAL_RE = re.compile(
    r"\b(sorry|maaf|mazrat|hurt|care|safety|health|sleep|exam|eat|love|miss|proud|thanks|shukriya|"
    r"blame|fault|block|goodbye|remove|regret|kill|suicide|mar|pagal|jahil|badtameez|ghatiya|zaleel|"
    r"busy|ignore|avoid|whatever|fine|hahaha|password|location|overreact|crazy|boundary|space)\b",
    re.IGNORECASE,
)


def _select_high_signal_slice(indexed_messages: list[dict[str, Any]], max_count: int = 450) -> list[dict[str, Any]]:
    """For very large exports (e.g., 5,000-15,000+ msgs), preserves timeline coverage + conflict/warmth bursts."""
    n = len(indexed_messages)
    if n <= max_count:
        return indexed_messages

    keep_pos: set[int] = set()
    # Evenly spaced timeline anchors (~180 messages)
    step = max(1, n // 180)
    for i in range(0, n, step):
        keep_pos.add(i)
    # Recent tail (~60 messages)
    for i in range(max(0, n - 60), n):
        keep_pos.add(i)

    # High-signal turns + immediate context neighbors
    for i, m in enumerate(indexed_messages):
        if len(keep_pos) >= max_count:
            break
        if _SIGNAL_RE.search(m.get("text", "")):
            for nb in (i - 1, i, i + 1):
                if 0 <= nb < n:
                    keep_pos.add(nb)

    sorted_pos = sorted(keep_pos)[:max_count]
    return [indexed_messages[p] for p in sorted_pos]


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
    """Executes the hybrid semantic + deterministic + Gemini relationship analysis pipeline."""
    aid = analysis_id or str(uuid.uuid4())
    uid = (user_id or "default_user").strip() or "default_user"

    indexed_messages = [
        {
            "index": i,
            "ts": m.get("ts", ""),
            "sender": m["sender"],
            "text": m["text"],
        }
        for i, m in enumerate(messages, 1)
    ]

    lens = get_lens(relationship_type)
    total_msgs = len(indexed_messages)
    taxonomy_prompt = get_taxonomy_prompt_text()

    if progress_callback:
        progress_callback("Computing deterministic conversation metrics...", 10)

    stats = compute_deterministic_stats(indexed_messages, person_a, person_b)
    analysis_subset = _select_high_signal_slice(indexed_messages, max_count=450)

    vec_store = store or get_vector_store()
    emb_service = embedder
    if enable_embeddings and emb_service is None and os.getenv("GEMINI_API_KEY"):
        emb_service = GeminiEmbeddingService(store=vec_store)

    msg_vec_count = 0
    ctx_vec_count = 0
    if enable_embeddings and emb_service is not None:
        if progress_callback:
            progress_callback("Generating message & context vector embeddings...", 22)
        try:
            msg_vec_count = index_message_embeddings(
                indexed_messages=analysis_subset,
                analysis_id=aid,
                user_id=uid,
                embedder=emb_service,
                store=vec_store,
            )
            ctx_windows = index_context_embeddings(
                indexed_messages=analysis_subset,
                analysis_id=aid,
                user_id=uid,
                embedder=emb_service,
                store=vec_store,
            )
            ctx_vec_count = len(ctx_windows)
        except Exception as e:
            print(f"[Embeddings] Warning during message/context indexing: {type(e).__name__}: {e}")

    chunks = [(i, analysis_subset[i : i + CHUNK_SIZE]) for i in range(0, len(analysis_subset), CHUNK_SIZE)]
    all_candidate_events: list[BehaviorEvent] = []
    chunk_summaries: list[str] = []

    def _run_chunk(args: tuple[int, tuple[int, list[dict[str, Any]]]]):
        n, (start_idx, chunk_msgs) = args
        ctx_msgs = analysis_subset[max(0, start_idx - OVERLAP) : start_idx]
        prompt = f"""PASS A: MULTI-LABEL BEHAVIORAL & TONE EXTRACTION
Person A = {person_a}
Person B = {person_b}
Relationship Type = {lens['label']} ({lens['id']})
User Context Note = {context_note or 'None provided'}
Lens Focus: {', '.join(lens['focus_areas'])}
Specific Lens Guidance: {lens['system_guidance']}

TAXONOMY OF BEHAVIORS TO DETECT:
{taxonomy_prompt}

CHUNK {n}/{len(chunks)} (Messages {chunk_msgs[0]['index']} to {chunk_msgs[-1]['index']}):
"""
        if ctx_msgs:
            prompt += f"\n--- PRIOR CONTEXT (background only, do not extract events from here) ---\n{fmt_indexed(ctx_msgs)}\n"

        prompt += f"""\n--- ACTIVE CHUNK TO ANALYZE ---\n{fmt_indexed(chunk_msgs)}

TASK:
Identify clear behavior events for both {person_a} and {person_b}.
For each event:
1. message_index: exact integer matching [idx].
2. speaker: exact name ({person_a} or {person_b}).
3. behavior_id: from the taxonomy.
4. quote: EXACT verbatim excerpt from that message. NEVER paraphrase or invent.
5. context_note: surrounding trigger and follow-through.
6. tone: primary emotional tone; AND populate `tones` (multi-label list from: affectionate, supportive, protective, reassuring, neutral, frustrated, angry, sarcastic, dismissive, defensive, contemptuous, hurt, anxious, passive_aggressive, playful, apologetic).
7. behaviors: multi-label list from: emotional_support, active_listening, reassurance, reciprocity, accountability, boundary_setting, avoidance, stonewalling, blame_shifting, guilt_induction, invalidation, controlling_behavior, threatening_behavior, repair_attempts, deflection, emotional_withdrawal.
8. reason_behind_behavior: WHY the speaker said this. Protective scolding/concern for health, safety, studies, or career MUST be `support_protective_scolding`, NEVER disrespect/rudeness/control.
9. intensity (1..3), confidence (0.0..1.0), innocent_alternative, translation (if Urdu/Roman Urdu/Hindi/Hinglish).
"""
        try:
            res: ChunkBehaviorEvents = _call_gemini(prompt, ChunkBehaviorEvents)
            return res.events, (f"Section {n}: {res.section_summary}" if res.section_summary else "")
        except Exception:
            return [], f"Section {n}: Analyzed ({len(chunk_msgs)} messages)"

    if progress_callback:
        progress_callback("Analyzing behavioral sections with Gemini...", 45)
    if len(chunks) <= 1:
        for pair in enumerate(chunks, 1):
            evts, summary_line = _run_chunk(pair)
            all_candidate_events.extend(evts)
            if summary_line:
                chunk_summaries.append(summary_line)
    else:
        with ThreadPoolExecutor(max_workers=min(3, len(chunks))) as pool:
            for evts, summary_line in pool.map(_run_chunk, enumerate(chunks, 1)):
                all_candidate_events.extend(evts)
                if summary_line:
                    chunk_summaries.append(summary_line)

    if progress_callback:
        progress_callback("Auditing verbatim evidence & building behavioral episodes...", 68)

    verified_events: list[VerifiedEvidence] = verify_and_filter_events(all_candidate_events, indexed_messages)
    episodes = build_validated_episodes(verified_events=verified_events, indexed_messages=indexed_messages)

    ep_vec_count = 0
    if enable_embeddings and emb_service is not None:
        try:
            persist_verified_findings(
                verified_events=verified_events,
                analysis_id=aid,
                user_id=uid,
                store=vec_store,
            )
            ep_vec_count = index_episode_embeddings(
                episodes=episodes,
                analysis_id=aid,
                user_id=uid,
                embedder=emb_service,
                store=vec_store,
            )
        except Exception as e:
            print(f"[Embeddings] Warning during episode indexing: {type(e).__name__}: {e}")

    # Semantic retrieval pass to enrich Pass C synthesis with relevant multi-window context
    retrieved_context_snippets: list[str] = []
    if enable_embeddings and emb_service is not None and (msg_vec_count > 0 or ctx_vec_count > 0):
        try:
            retriever = HybridRetriever(store=vec_store, embedder=emb_service)
            retriever.invalidate_analysis(uid, aid)
            ret = retriever.retrieve(
                user_id=uid,
                analysis_id=aid,
                query=f"{lens['label']} {', '.join(lens['focus_areas'][:3])} {context_note}".strip(),
                relationship_lens=lens["id"],
                top_messages=6,
                top_contexts=4,
                top_episodes=4,
            )
            retrieved_context_snippets = [c["context_text"] for c in ret.contexts[:4]]
        except Exception as e:
            print(f"[Retrieval] Warning during synthesis retrieval: {type(e).__name__}: {e}")

    if progress_callback:
        progress_callback("Synthesizing contextual relationship intelligence...", 84)

    verified_events_json = json.dumps([ve.model_dump() for ve in verified_events], ensure_ascii=False)
    episodes_json = json.dumps(episodes, ensure_ascii=False)
    stats_json = stats.model_dump_json()

    synthesis_prompt = f"""PASS C: MASTER HYBRID RELATIONSHIP INTELLIGENCE SYNTHESIS
Person A = {person_a}
Person B = {person_b}
Relationship Type = {lens['label']} ({lens['id']})
Lens Description = {lens['description']}
Lens Focus Areas = {json.dumps(lens['focus_areas'])}
Specific Lens Guidance = {lens['system_guidance']}
User Context Note = {context_note or 'None provided'}

DETERMINISTIC CHAT STATISTICS (mathematically verified):
{stats_json}

SECTION FACTUAL SUMMARIES:
{chr(10).join(chunk_summaries)}

VALIDATED BEHAVIORAL EPISODES:
{episodes_json}

SEMANTICALLY RETRIEVED CONVERSATION WINDOWS:
{chr(10).join(retrieved_context_snippets)}

VERIFIED EVIDENCE DATABASE (ONLY cite quotes from here):
{verified_events_json}

INSTRUCTIONS:
1. headline_verdict: 2-3 direct, plain, non-diagnostic sentences summarizing the true dynamic under the {lens['label']} lens.
2. For both {person_a} and {person_b}, complete PersonProfileV2:
   - All 8 trait_evaluations (manipulation_patterns, disrespect_rudeness, control_jealousy, loyalty_reliability, honesty_transparency, emotional_support, accountability, conflict_style).
   - top_patterns: 2-4 primary behaviors with verified evidence (including tone, tones, behaviors, reason_behind_behavior, innocent_alternative).
   - green_flags and red_flags: concrete observed items (never misclassify protective concern/tough love as a red flag!).
3. dynamics, lens_insights (2-4 items tailored to {lens['label']}), risk_screen, action_plan, limitations.
"""

    report: Report = _call_gemini(synthesis_prompt, Report)
    report.stats = stats
    report.relationship_type = lens["id"]
    report.lens_used = lens["label"]
    report.summary = report.headline_verdict
    report.assessment = report.dynamics.effort_and_power_balance
    report.overall_indicative_score = _calculate_indicative_score(report)
    report.behavioral_episodes = [BehavioralEpisode(**ep) for ep in episodes]
    report.embedding_stats = EmbeddingStats(
        backend=vec_store.backend_name,
        embedding_model=emb_service.config.model_name if emb_service else "disabled",
        embedding_dim=emb_service.config.dimension if emb_service else 0,
        embedding_version=emb_service.config.embedding_version if emb_service else "v1",
        message_vectors=msg_vec_count,
        context_vectors=ctx_vec_count,
        episode_vectors=ep_vec_count,
        verified_findings_count=len(verified_events),
    )

    if progress_callback:
        progress_callback("Analysis complete!", 100)

    return report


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
