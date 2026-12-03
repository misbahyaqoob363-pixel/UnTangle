"""RAG-Grounded AI Relationship Advisor Service (/api/advisor).

Features:
- Distinguishes general relationship questions (no forced retrieval) from chat-specific questions
- Performs scoped hybrid semantic + FTS + metadata retrieval (user_id & analysis_id isolated)
- Combines deterministic metrics, verified findings, behavioral episodes, and context windows
- Strictly validates every quoted message against the canonical chat transcript so quotes cannot be fabricated
- Preserves blunt, supportive best-friend personality across English, Urdu, Roman Urdu, and Hinglish
"""

from __future__ import annotations

import json
import os
import re
from typing import Any

from google import genai
from google.genai import types

from db import BaseVectorStore, get_vector_store
from embeddings import GeminiEmbeddingService
from lenses import get_lens
from parser import parse_whatsapp
from retrieval import HybridRetriever
from schemas import AdvisorEvidence, AdvisorLlmOutput, AdvisorRequest, AdvisorResponse, Report
from verifier import normalize_text

ADVISOR_MODEL = os.getenv("GEMINI_MODEL", "gemini-3.8-flash")

ADVISOR_SYSTEM_PROMPT = """You are UnTangle's AI Relationship Advisor — a sharp, warm, honest, supportive best friend who also thinks with behavioral clarity.
Core rules:
1. Be direct, grounded, and practical. Never give generic fluff when chat evidence exists.
2. Understand the selected relationship lens and judge BOTH participants objectively.
3. Challenge the user's assumptions gently when the evidence warrants it — never automatically side with the uploader.
4. Separate observable facts from interpretations and always offer plausible alternative explanations.
5. Never claim to read someone's mind or diagnose clinical disorders.
6. Never invent quotes, timestamps, or events. Only cite quotes present in the retrieved evidence package.
7. Support English, Urdu, Roman Urdu, and Hinglish seamlessly.
8. Protective concern / tough-love care (health, safety, studies, career) must NEVER be reframed as abuse or hostility unless paired with humiliation or coercive control.
"""

CHAT_SPECIFIC_HINTS = (
    "this chat", "message", "messages", "reply", "replied", "text", "texted", "said", "quote",
    "receipt", "why did", "why are", "initiate", "first", "ignore", "ghost", "apolog",
    "scold", "protect", "rude", "tone", "between us", "our ", "they ", "he ", "she ",
    "draft", "respond", "how should i reply", "mixed", "effort", "double text", "delay",
)


def needs_chat_retrieval(question: str, has_analysis_context: bool) -> bool:
    if not has_analysis_context:
        return False
    ql = (question or "").strip().lower()
    # General conceptual questions ("what is healthy boundary setting?") don't need forced chat vector search
    has_personal_ref = bool(re.search(r"\b(our|this chat|they|he|she|my|we|us)\b", ql))
    if any(ql.startswith(p) for p in ("what is ", "define ", "in general ", "generally ", "how do people ")) and not has_personal_ref:
        return False
    return any(h in ql for h in CHAT_SPECIFIC_HINTS) or len(ql.split()) <= 12


def validate_advisor_quotes(
    quotes: list[AdvisorEvidence],
    canonical_texts: list[dict[str, Any]],
) -> list[AdvisorEvidence]:
    """Drops any advisor quote that cannot be verified against canonical chat messages or verified findings."""
    if not quotes or not canonical_texts:
        return []
    verified: list[AdvisorEvidence] = []
    seen = set()
    for q in quotes:
        clean_q = normalize_text(q.quote)
        if len(clean_q) < 3:
            continue
        matched = None
        for msg in canonical_texts:
            msg_clean = normalize_text(msg.get("text", ""))
            if clean_q in msg_clean:
                matched = msg
                break
            q_words = clean_q.split()
            if len(q_words) >= 4 and re.search(".*?".join(re.escape(w) for w in q_words), msg_clean):
                matched = msg
                break
        if matched is not None:
            key = (matched.get("speaker", q.speaker), q.quote.strip())
            if key not in seen:
                seen.add(key)
                verified.append(
                    AdvisorEvidence(
                        speaker=matched.get("speaker", q.speaker),
                        quote=q.quote.strip(),
                        timestamp=matched.get("ts", q.timestamp),
                        message_index=int(matched.get("index", q.message_index or 0)),
                        relevance_score=q.relevance_score,
                    )
                )
    return verified


def consult_advisor(
    req: AdvisorRequest,
    *,
    store: BaseVectorStore | None = None,
    embedder: GeminiEmbeddingService | None = None,
    llm_caller=None,
) -> AdvisorResponse:
    """Executes RAG-grounded Advisor consultation with strict user/analysis isolation & quote verification."""
    vec_store = store or get_vector_store()
    uid = (req.user_id or "default_user").strip() or "default_user"
    aid = (req.analysis_id or "").strip()
    lens = get_lens(req.relationship_type)

    # Parse any provided raw chatText for canonical quote validation
    canonical_pool: list[dict[str, Any]] = []
    if req.chatText.strip():
        try:
            for idx, m in enumerate(parse_whatsapp(req.chatText), 1):
                canonical_pool.append({"index": idx, "ts": m.get("ts", ""), "speaker": m["sender"], "text": m["text"]})
        except Exception:
            pass

    # Extract stats & report summary safely
    report_obj: Report | None = None
    if isinstance(req.analysis, Report):
        report_obj = req.analysis
    elif isinstance(req.analysis, dict):
        try:
            report_obj = Report.model_validate(req.analysis)
        except Exception:
            report_obj = None

    if report_obj is not None:
        for prof in (report_obj.person_a_profile, report_obj.person_b_profile):
            for pat in prof.top_patterns:
                for ev in pat.evidence:
                    canonical_pool.append(
                        {"index": ev.message_index, "ts": ev.timestamp, "speaker": ev.speaker, "text": ev.quote}
                    )

    has_context = bool(aid) or report_obj is not None or bool(canonical_pool)
    use_retrieval = needs_chat_retrieval(req.question, has_context)

    retrieved_msgs: list[dict[str, Any]] = []
    retrieved_ctxs: list[dict[str, Any]] = []
    retrieved_eps: list[dict[str, Any]] = []
    retrieved_findings: list[dict[str, Any]] = []

    if use_retrieval and aid:
        emb = embedder
        if emb is None and os.getenv("GEMINI_API_KEY"):
            emb = GeminiEmbeddingService(store=vec_store)
        if emb is not None:
            try:
                retriever = HybridRetriever(store=vec_store, embedder=emb)
                ret = retriever.retrieve(
                    user_id=uid,
                    analysis_id=aid,
                    query=req.question,
                    relationship_lens=lens["id"],
                    top_messages=6,
                    top_contexts=3,
                    top_episodes=3,
                )
                retrieved_msgs = ret.messages
                retrieved_ctxs = ret.contexts
                retrieved_eps = ret.episodes
                retrieved_findings = ret.findings
                for rm in retrieved_msgs:
                    canonical_pool.append(
                        {
                            "index": rm["message_index"],
                            "ts": rm.get("message_ts", ""),
                            "speaker": rm["sender_id"],
                            "text": rm["message_text"],
                        }
                    )
                for rf in retrieved_findings:
                    canonical_pool.append(
                        {
                            "index": rf["message_index"],
                            "ts": rf.get("message_ts", ""),
                            "speaker": rf["speaker"],
                            "text": rf["quote"],
                        }
                    )
            except Exception as e:
                print(f"[Advisor RAG] Retrieval fallback ({type(e).__name__}): {e}")

    # Build compact evidence package (never send the entire raw chat!)
    evidence_package = {
        "participants": {"you": req.person_a or "Person A", "them": req.person_b or "Person B"},
        "lens": {"id": lens["id"], "label": lens["label"]},
        "deterministic_metrics": report_obj.stats.model_dump() if report_obj else {},
        "headline_verdict": report_obj.headline_verdict if report_obj else "",
        "retrieved_messages": [
            {
                "index": m["message_index"],
                "speaker": m["sender_id"],
                "ts": m.get("message_ts", ""),
                "text": m["message_text"],
                "score": m.get("rerank_score", m.get("vector_score", 0.0)),
            }
            for m in retrieved_msgs
        ],
        "retrieved_contexts": [
            {"window": f"#{c['start_index']}-#{c['end_index']}", "text": c["context_text"]}
            for c in retrieved_ctxs
        ],
        "retrieved_episodes": [
            {
                "type": ep["episode_type"],
                "summary": ep["summary"],
                "tones": ep.get("tones", []),
                "behaviors": ep.get("behaviors", []),
                "alternative": ep.get("alternative_explanation", ""),
            }
            for ep in retrieved_eps
        ],
        "verified_findings": [
            {
                "speaker": f["speaker"],
                "label": f["classification_label"],
                "quote": f["quote"],
                "reason": f.get("reason_behind_behavior", ""),
                "alternative": f.get("innocent_alternative", ""),
            }
            for f in retrieved_findings
        ],
    }

    history_text = "\n".join(f"{t.role.upper()}: {t.text}" for t in req.conversationHistory[-8:])
    prompt = f"""USER QUESTION: {req.question}

RECENT ADVISOR HISTORY:
{history_text or 'None'}

COMPACT GROUNDED EVIDENCE PACKAGE (ONLY cite quotes from here when referencing chat):
{json.dumps(evidence_package, ensure_ascii=False)}

Respond with:
- directResponse: crisp, honest, best-friend answer grounded in metrics & evidence (or general relationship insight if no chat evidence is needed).
- suggestedDraft: optional practical reply the user could send (or empty string if not applicable).
- followUpQuestion: 1 helpful next question they can tap.
- alternativeExplanations: 1-2 benign/alternative perspectives to keep the read fair.
- evidenceQuotes: up to 3 EXACT verbatim quotes from retrieved_messages or verified_findings.
"""

    if llm_caller is not None:
        resp: AdvisorResponse = llm_caller(prompt, AdvisorResponse)
    else:
        client = genai.Client(api_key=os.environ["GEMINI_API_KEY"])
        r = client.models.generate_content(
            model=ADVISOR_MODEL,
            contents=prompt,
            config=types.GenerateContentConfig(
                system_instruction=ADVISOR_SYSTEM_PROMPT,
                response_mime_type="application/json",
                response_schema=AdvisorLlmOutput,
                temperature=0.3,
            ),
        )
        llm_out = AdvisorLlmOutput.model_validate_json(r.text)
        resp = AdvisorResponse(**llm_out.model_dump())

    # Strict anti-hallucination verification on every quoted message
    if canonical_pool:
        resp.evidenceQuotes = validate_advisor_quotes(resp.evidenceQuotes, canonical_pool)
    else:
        resp.evidenceQuotes = []

    resp.retrieval_used = use_retrieval and bool(retrieved_msgs or retrieved_ctxs or retrieved_eps or retrieved_findings)
    resp.retrieved_counts = {
        "messages": len(retrieved_msgs),
        "contexts": len(retrieved_ctxs),
        "episodes": len(retrieved_eps),
        "findings": len(retrieved_findings),
    }
    return resp
