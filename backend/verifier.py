"""Strict Evidence Verification Service (Pass B)
Verifies that every candidate quote exists verbatim or near-verbatim in the canonical message index.
Drops unverified, fabricated, or hallucinated events, and enforces protective-concern & non-apology guardrails.
"""

import re
from schemas import BehaviorEvent, VerifiedEvidence
from taxonomy import TAXONOMY, extract_tones_and_behaviors, normalize_behavior_id


def normalize_text(text: str) -> str:
    """Normalize text for reliable fuzzy/exact quote matching."""
    t = text.lower()
    t = re.sub(r"[\u200e\u200f\u202a-\u202e]", "", t)
    t = re.sub(r"[^\w\s]", " ", t)
    t = re.sub(r"\s+", " ", t).strip()
    return t


def verify_event(event: BehaviorEvent, indexed_messages: list[dict]) -> VerifiedEvidence | None:
    """Checks if event.quote exists in indexed_messages at or around event.message_index."""
    quote_clean = normalize_text(event.quote)
    if not quote_clean or len(quote_clean) < 3:
        return None

    target_idx = event.message_index - 1
    candidate_msgs = []

    if 0 <= target_idx < len(indexed_messages):
        candidate_msgs.append((event.message_index, indexed_messages[target_idx]))

    for offset in [-1, 1, -2, 2, -3, 3]:
        idx = target_idx + offset
        if 0 <= idx < len(indexed_messages):
            candidate_msgs.append((idx + 1, indexed_messages[idx]))

    matched_msg = None
    actual_idx = event.message_index

    for m_idx, msg in candidate_msgs:
        msg_clean = normalize_text(msg["text"])
        if event.speaker and event.speaker.lower() not in msg["sender"].lower() and msg["sender"].lower() not in event.speaker.lower():
            continue
        if quote_clean in msg_clean:
            matched_msg = msg
            actual_idx = m_idx
            break
        q_words = quote_clean.split()
        if len(q_words) >= 4:
            pattern = ".*?".join(re.escape(w) for w in q_words)
            if re.search(pattern, msg_clean):
                matched_msg = msg
                actual_idx = m_idx
                break

    if not matched_msg:
        for idx, msg in enumerate(indexed_messages, 1):
            if event.speaker and event.speaker.lower() not in msg["sender"].lower() and msg["sender"].lower() not in event.speaker.lower():
                continue
            msg_clean = normalize_text(msg["text"])
            if quote_clean in msg_clean:
                matched_msg = msg
                actual_idx = idx
                break

    if not matched_msg:
        return None

    pos = max(0, actual_idx - 1)
    ctx_before = [m["text"] for m in indexed_messages[max(0, pos - 2) : pos]]
    ctx_after = [m["text"] for m in indexed_messages[pos + 1 : min(len(indexed_messages), pos + 4)]]
    later_by_same_speaker = [
        m["text"].lower()
        for m in indexed_messages[pos + 1 : min(len(indexed_messages), pos + 35)]
        if m.get("sender", "").lower() == matched_msg.get("sender", "").lower()
    ]
    repeated_harsh = any(
        any(tok in t for tok in (
            "you made me", "your fault", "too sensitive", "block", "goodbye", "shut up",
            "pathetic", "tumhari galti", "overreact", "ab nii disturb", "mazak tha",
        ))
        for t in later_by_same_speaker
    )
    subsequent_calm = bool(later_by_same_speaker) and not repeated_harsh and any(
        any(tok in t for tok in ("let's", "understand", "respect", "sorry", "thank", "calm", "take care"))
        for t in later_by_same_speaker
    )

    norm_behavior_id = normalize_behavior_id(
        behavior_id=event.behavior_id,
        quote=event.quote,
        tone=event.tone,
        reason_behind_behavior=event.reason_behind_behavior,
        context_before=ctx_before,
        context_after=ctx_after,
        subsequent_improved=subsequent_calm,
        repeated_offense=repeated_harsh,
    )
    tones, behaviors = extract_tones_and_behaviors(
        behavior_id=norm_behavior_id,
        tone=event.tone,
        quote=event.quote,
        reason=event.reason_behind_behavior,
        existing_tones=event.tones,
        existing_behaviors=event.behaviors,
    )

    tax_item = TAXONOMY.get(norm_behavior_id, {})
    label = tax_item.get("label", norm_behavior_id)
    why_it_matters = tax_item.get("definition", f"Demonstrates pattern of {label}")
    if event.reason_behind_behavior.strip():
        why_it_matters = f"{why_it_matters} Reason: {event.reason_behind_behavior.strip()}"

    return VerifiedEvidence(
        message_index=actual_idx,
        timestamp=matched_msg.get("ts", ""),
        speaker=matched_msg.get("sender", event.speaker),
        behavior_id=norm_behavior_id,
        quote=event.quote.strip(),
        context_note=event.context_note.strip() or f"In message #{actual_idx}",
        tone=event.tone.strip() or (", ".join(tones) if tones else ""),
        tones=tones,
        behaviors=behaviors,
        confidence=float(getattr(event, "confidence", 0.75) or 0.75),
        reason_behind_behavior=event.reason_behind_behavior.strip(),
        why_it_matters=why_it_matters,
        innocent_alternative=event.innocent_alternative.strip()
        or tax_item.get("not_confused_with", "May reflect situational stress or miscommunication."),
        translation=event.translation.strip(),
    )


def verify_and_filter_events(events: list[BehaviorEvent], indexed_messages: list[dict]) -> list[VerifiedEvidence]:
    verified = []
    seen = set()
    for ev in events:
        v = verify_event(ev, indexed_messages)
        if v:
            key = (v.message_index, v.speaker, v.quote)
            if key not in seen:
                seen.add(key)
                verified.append(v)
    return verified
