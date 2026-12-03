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

SYSTEM_RULES = """You are UnTangle's Relationship Intelligence & Behavioral Communication Analyst. Be razor-sharp, realistic, and unapologetically direct.
Your core rules:
1. Describe BEHAVIOR PATTERNS clearly without clinical disorder diagnoses (no "narcissist" or "borderline"), AND never soften real emotional blackmail, threats, guilt-tripping, contempt, ultimatums, or hot-and-cold breadcrumbing into vague therapist-speak.
2. Catch the actual drama across English, Urdu, Roman Urdu, Hindi, Hinglish, emojis, and sarcasm. Explain what happened plainly, quote verbatim from the transcript, and provide short English translations where helpful.
3. PERFORMATIVE / MARTYR NON-APOLOGY RULE: NEVER classify conditional, sweeping, or dramatic farewell apologies ("if I ever hurt you", "agr mre vja sy hurt howa houn to dil sy mazrat", "maaf kar dena", "ab nahi disturb karunga/karungi") as Green Flags or Genuine Repair. When paired with goodbye drama or victimhood without concrete accountability, classify them as `manip_guilt_tripping` / dramatic farewell pressure.
4. Separate observable facts from interpretations, and include `innocent_alternative` for contested points. Judge BOTH participants by the exact same standard.
5. TONE & INTENT GUARDRAIL: Never misclassify genuine protective care or tough-love concern for wellbeing (health, safety, sleep, exams, driving safely, career) as disrespect or control unless paired with humiliation or coercion.
6. NO GENERIC CLICHÉS IN ADVICE OR SUMMARIES: Never write filler like "practice reassurance", "self-soothe", "use I-statements", "communicate openly", or "set healthy boundaries" without tying it to an exact observed chat habit and concrete words to use or stop using.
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
    analysis_subset = _select_high_signal_slice(indexed_messages, max_count=160)

    vec_store = store or get_vector_store()
    emb_service = embedder
    if enable_embeddings and emb_service is None and os.getenv("GEMINI_API_KEY"):
        emb_service = GeminiEmbeddingService(store=vec_store)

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

FULL-CHAT DRAMA SCAN (100% of {total_msgs} messages):
{json.dumps(full_forensics, ensure_ascii=False)}

TAXONOMY OF BEHAVIORS TO DETECT:
{taxonomy_prompt}

CHUNK {n}/{len(chunks)} (Messages {chunk_msgs[0]['index']} to {chunk_msgs[-1]['index']}):
"""
        if ctx_msgs:
            prompt += f"\n--- PRIOR CONTEXT (background only, do not extract events from here) ---\n{fmt_indexed(ctx_msgs)}\n"

        prompt += f"""\n--- ACTIVE CHUNK TO ANALYZE ---\n{fmt_indexed(chunk_msgs)}

TASK:
Catch the sharpest behavioral & drama events for BOTH {person_a} and {person_b} (aim for the 3-4 strongest patterns per person covering manipulation/red, friction/watch, and genuine warmth/green where evidenced).
For each event:
1. message_index: exact integer matching [idx].
2. speaker: exact name ({person_a} or {person_b}).
3. behavior_id: from the taxonomy.
4. quote: EXACT verbatim excerpt from that message. NEVER paraphrase or invent.
5. context_note: what triggered it and what followed.
6. tone: primary emotional tone; AND populate `tones` (multi-label from: affectionate, supportive, protective, reassuring, neutral, frustrated, angry, sarcastic, dismissive, defensive, contemptuous, hurt, anxious, passive_aggressive, playful, apologetic).
7. behaviors: multi-label from: emotional_support, active_listening, reassurance, reciprocity, accountability, boundary_setting, avoidance, stonewalling, blame_shifting, guilt_induction, invalidation, controlling_behavior, threatening_behavior, repair_attempts, deflection, emotional_withdrawal.
8. reason_behind_behavior: WHY the speaker said this. Remember: genuine protective concern (health, safety, studies, sleep) is `support_protective_scolding` (Green); conditional/dramatic farewell apologies ("if I ever hurt you", "agr hurt howa houn to dil sy mazrat") are `manip_guilt_tripping` (Red), NOT repair.
9. intensity (1..3), confidence (0.0..1.0), innocent_alternative, translation (if Urdu/Roman Urdu/Hindi/Hinglish).
"""
        try:
            res: ChunkBehaviorEvents = _call_gemini(prompt, ChunkBehaviorEvents)
            return res.events, (f"Section {n}: {res.section_summary}" if res.section_summary else "")
        except Exception:
            return [], f"Section {n}: Analyzed ({len(chunk_msgs)} messages)"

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
        progress_callback("Extracting behavior & vector embeddings in parallel...", 35)

    msg_vec_count = 0
    ctx_vec_count = 0
    with ThreadPoolExecutor(max_workers=4) as pool:
        msg_fut = pool.submit(_embed_messages_task)
        ctx_fut = pool.submit(_embed_contexts_task)
        chunk_futures = [pool.submit(_run_chunk, pair) for pair in enumerate(chunks, 1)]
        for fut in chunk_futures:
            evts, summary_line = fut.result()
            all_candidate_events.extend(evts)
            if summary_line:
                chunk_summaries.append(summary_line)
        msg_vec_count = msg_fut.result()
        ctx_vec_count = ctx_fut.result()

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

FULL-CHAT DRAMA & CONFLICT SCAN (100% of {total_msgs} messages):
{json.dumps(full_forensics, ensure_ascii=False)}

SECTION FACTUAL SUMMARIES:
{chr(10).join(chunk_summaries)}

VALIDATED BEHAVIORAL EPISODES:
{episodes_json}

SEMANTICALLY RETRIEVED CONVERSATION WINDOWS:
{chr(10).join(retrieved_context_snippets)}

VERIFIED EVIDENCE DATABASE (ONLY cite quotes from here):
{verified_events_json}

INSTRUCTIONS:
1. headline_verdict: 2-3 sharp, plain-English, unmistakable sentences calling out the real dynamic and central drama under the {lens['label']} lens (who chases vs who pulls back, main conflict trigger, and emotional cost). Never write vague filler.
2. For both {person_a} and {person_b}, complete PersonProfileV2:
   - All 8 trait_evaluations (manipulation_patterns, disrespect_rudeness, control_jealousy, loyalty_reliability, honesty_transparency, emotional_support, accountability, conflict_style) with crisp, direct 1-sentence explanations naming actual habits.
   - top_patterns: pick the TOP 3-4 highest-impact behaviors with verified evidence (prefer distinct patterns across Red, Watch Out, and Green so the full dynamic is clear; keep why_it_matters to 1 punchy sentence).
   - green_flags and red_flags: up to 3 concrete, punchy, plain-English bullets per side (NO martyr non-apologies in green_flags, NO protective health/safety care in red_flags).
3. dynamics: describe exact initiation asymmetry, pursue/withdraw trap, power balance, and step-by-step conflict loop observed in this chat.
4. lens_insights: 2-3 sharpest insights tailored to {lens['label']}.
5. action_plan (CRITICAL ANTI-CLICHÉ MANDATE):
   - NEVER write generic therapist advice ("practice reassurance", "self-soothe", "use I-statements", "communicate openly", "build trust").
   - Every item in `person_a`, `person_b`, `together`, and `if_treated_this_way_guidance` MUST name an exact recurring habit/phrase from THIS chat and give a concrete behavioral move or ready-to-send reply/boundary script matching their tone.
6. risk_screen and limitations.
"""

    report: Report = _call_gemini(synthesis_prompt, Report)
    _post_audit_report(report, full_forensics)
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


def _post_audit_report(report: Report, full_forensics: dict[str, Any]) -> None:
    """Rejects martyr non-apologies from green_flags and preserves sharp top-3 per-person lists."""
    for prof in (report.person_a_profile, report.person_b_profile):
        cleaned_greens: list[str] = []
        moved_reds: list[str] = []
        for g in prof.green_flags:
            if _MARTYR_APOLOGY_RE.search(g or ""):
                moved_reds.append(f"Dramatic / conditional non-apology: {g}")
            else:
                cleaned_greens.append(g)
        prof.green_flags = cleaned_greens[:3]
        prof.red_flags = (moved_reds + list(prof.red_flags))[:3]

    # Ensure deterministic martyr non-apologies from full-chat scan surface if red_flags are empty
    martyrs = full_forensics.get("martyr_non_apologies") or []
    for mq in martyrs[:2]:
        sp = mq.get("speaker", "")
        txt = mq.get("text", "")
        idx = mq.get("index", "")
        for prof in (report.person_a_profile, report.person_b_profile):
            if prof.name and (prof.name.lower() in sp.lower() or sp.lower() in prof.name.lower()):
                if len(prof.red_flags) < 3 and not any("non-apology" in r.lower() for r in prof.red_flags):
                    prof.red_flags.append(f"Guilt-loaded / conditional apology (#{idx}): \"{txt}\"")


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
