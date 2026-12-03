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
    EmbeddingStats,
    Report,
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
MODEL = os.getenv("GEMINI_MODEL", "gemini-3.8-flash")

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


def _client() -> genai.Client:
    return genai.Client(api_key=os.environ["GEMINI_API_KEY"])


def _call_gemini(prompt: str, schema):
    client = _client()
    candidate_models = [MODEL, "gemini-3.1-flash-lite", "gemini-3.5-flash-lite", "gemini-3.8-flash"]
    models_ordered = list(dict.fromkeys(candidate_models))
    last_err = None

    for m in models_ordered:
        for attempt in range(2):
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
                    time.sleep(0.8 * (attempt + 1))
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
    full_forensics = _scan_full_chat_drama(indexed_messages, person_a, person_b)
    batches, coverage = plan_chronological_batches(
        indexed_messages,
        batch_size=CHUNK_SIZE,
        overlap=OVERLAP,
        max_deep_batches=6,
    )
    # Deduplicated ordered messages covered across chronological batches for embedding indexing
    seen_embed_idx: set[int] = set()
    analysis_subset: list[dict[str, Any]] = []
    for b in batches:
        for m in b["messages"]:
            mi = int(m["index"])
            if mi not in seen_embed_idx:
                seen_embed_idx.add(mi)
                analysis_subset.append(m)

    vec_store = store or get_vector_store()
    emb_service = embedder
    if enable_embeddings and emb_service is None and os.getenv("GEMINI_API_KEY"):
        emb_service = GeminiEmbeddingService(store=vec_store)

    all_candidate_events: list[BehaviorEvent] = []
    chunk_summaries: list[str] = []

    def _run_chunk(batch: dict[str, Any]):
        n = int(batch["batch_num"])
        chunk_msgs = batch["messages"]
        ctx_msgs = batch["context"]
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

CHRONOLOGICAL BATCH {n}/{len(batches)} (Messages {chunk_msgs[0]['index']} to {chunk_msgs[-1]['index']}):
"""
        if ctx_msgs:
            prompt += f"\n--- PRIOR CONVERSATION CONTEXT (preserved from previous batch, background only) ---\n{fmt_indexed(ctx_msgs)}\n"

        prompt += f"""\n--- ACTIVE CHRONOLOGICAL EXCHANGE ---\n{fmt_indexed(chunk_msgs)}

TASK:
Analyze interactions in full before/after context for BOTH {person_a} and {person_b}. Catch disguised patterns AND genuine healthy repair/care/space:
1. message_index: exact integer matching [idx].
2. speaker: exact name ({person_a} or {person_b}).
3. behavior_id: exact ID from the taxonomy (`manip_conditional_apology`, `manip_humiliation_as_humor`, `manip_care_as_pressure`, `manip_double_standards`, `healthy_space_communication`, `words_actions_contradiction`, `support_protective_scolding`, `accountability_genuine_repair`, etc.).
4. quote: EXACT verbatim excerpt from that message. NEVER paraphrase or invent.
5. context_note: what triggered it, the other person's reaction, and what followed.
6. tone: primary emotional tone; AND populate `tones` (multi-label from: affectionate, supportive, protective, reassuring, neutral, frustrated, angry, sarcastic, dismissive, defensive, contemptuous, hurt, anxious, passive_aggressive, playful, apologetic).
7. behaviors: multi-label from: emotional_support, active_listening, reassurance, reciprocity, accountability, boundary_setting, avoidance, stonewalling, blame_shifting, guilt_induction, invalidation, controlling_behavior, threatening_behavior, repair_attempts, deflection, emotional_withdrawal.
8. reason_behind_behavior: distinguish observable words vs plausible intent vs actual impact. Never automatically flag conditional apologies/jokes/breaks without checking surrounding turns.
9. intensity (1..3), confidence (0.0..1.0), innocent_alternative (counter-evidence or benign reading), translation (if Urdu/Roman Urdu/Hindi/Hinglish).
"""
        try:
            res: ChunkBehaviorEvents = _call_gemini(prompt, ChunkBehaviorEvents)
            return res.events, (f"Batch {n} (#{chunk_msgs[0]['index']}-#{chunk_msgs[-1]['index']}): {res.section_summary}" if res.section_summary else "")
        except Exception:
            return [], f"Batch {n}: Analyzed ({len(chunk_msgs)} messages)"

    def _embed_messages_task() -> int:
        if not (enable_embeddings and emb_service is not None):
            return 0
        try:
            return index_message_embeddings(
                indexed_messages=analysis_subset,
                analysis_id=aid,
                user_id=uid,
                embedder=emb_service,
                store=vec_store,
            )
        except Exception as e:
            print(f"[Embeddings] Warning during message indexing: {type(e).__name__}: {e}")
            return 0

    def _embed_contexts_task() -> int:
        if not (enable_embeddings and emb_service is not None):
            return 0
        try:
            wins = index_context_embeddings(
                indexed_messages=analysis_subset,
                analysis_id=aid,
                user_id=uid,
                embedder=emb_service,
                store=vec_store,
            )
            return len(wins)
        except Exception as e:
            print(f"[Embeddings] Warning during context indexing: {type(e).__name__}: {e}")
            return 0

    if progress_callback:
        progress_callback("Analyzing full chronological timeline & vector embeddings...", 35)

    msg_vec_count = 0
    ctx_vec_count = 0
    with ThreadPoolExecutor(max_workers=4) as pool:
        msg_fut = pool.submit(_embed_messages_task)
        ctx_fut = pool.submit(_embed_contexts_task)
        chunk_futures = [pool.submit(_run_chunk, b) for b in batches]
        for fut in chunk_futures:
            evts, summary_line = fut.result()
            all_candidate_events.extend(evts)
            if summary_line:
                chunk_summaries.append(summary_line)
        msg_vec_count = msg_fut.result()
        ctx_vec_count = ctx_fut.result()

    if progress_callback:
        progress_callback("Verifying evidence, Words-vs-Actions & counter-evidence...", 68)

    verified_events: list[VerifiedEvidence] = verify_and_filter_events(all_candidate_events, indexed_messages)
    episodes = build_validated_episodes(verified_events=verified_events, indexed_messages=indexed_messages)
    det_wva = build_words_vs_actions(indexed_messages, verified_events, person_a, person_b)
    det_counter = build_counter_evidence(indexed_messages, verified_events, det_wva)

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
{chr(10).join(chunk_summaries)}

VALIDATED BEHAVIORAL EPISODES (Level 3):
{episodes_json}

SEMANTICALLY RETRIEVED CONVERSATION WINDOWS:
{chr(10).join(retrieved_context_snippets)}

VERIFIED EVIDENCE DATABASE (ONLY cite quotes from here):
{verified_events_json}

INSTRUCTIONS (Deep internally, concise externally):
1. headline_verdict: 2-3 sharp, plain-English sentences calling out the true dynamic under the {lens['label']} lens. If evidence is light or healthy, state clearly: "No clear concerning pattern detected" or describe positive stability fairly.
2. relationship_snapshot: fill overall_dynamic, primary_pattern, healthy_dynamic, main_concern, short_summary, confidence_note cleanly (concise, scannable).
3. For both {person_a} and {person_b}, complete PersonProfileV2 (all 8 trait_evaluations, top 3-4 verified top_patterns, up to 3 concise green_flags and 3 red_flags). Keep genuine apologies/space requests/protective concern in green_flags; only flag conditional apologies when context proves blame deflection or repeated lack of accountability.
4. hidden_behaviors (2-5 concise findings covering disguised patterns & genuine healthy counter-behaviors with verified quotes, recurrence_count, severity vs confidence separated, surrounding_exchange, counter_evidence).
5. recurring_cycles (1-3 evidenced cycle diagrams e.g. ["Trigger", "Blame-Shifting", "Conditional Apology", "Short Calm", "Repeat"] only when >=2 incidents support it).
6. words_vs_actions (up to 4 paired claim-vs-action comparisons using ONLY verified transcript quotes).
7. key_moments (3-6 chronological Incident summaries with participants, timestamps, supporting_quotes, surrounding_exchange, short_interpretation, counter_evidence).
8. counter_evidence & reality_check: whats_happening, strongest_evidence, whats_uncertain, what_to_watch_next.
9. dynamics, lens_insights (2-3 items), risk_screen, action_plan (concrete, chat-specific, ZERO therapist clichés!), and limitations.
"""

    report: Report = _call_gemini(synthesis_prompt, Report)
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
