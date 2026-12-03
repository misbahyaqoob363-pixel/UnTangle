"""Five-Level Deep Conversation Intelligence Helpers for UnTangle.

Organizes relationship analysis across five connected levels:
1. Message Level      -> individual tone, intent, and verified quote checks
2. Interaction Level  -> chronological batches preserving before/after exchanges
3. Incident Level     -> KeyMoment clusters with surrounding exchanges & counter-evidence
4. Pattern Level      -> HiddenBehaviors, WordsVsActions contradictions, RecurringCycles
5. Relationship Level -> CounterEvidenceSummary, RelationshipSnapshot, RealityCheck
"""

from __future__ import annotations

import re
from collections import defaultdict
from typing import Any

from schemas import (
    BehaviorEvent,
    CounterEvidenceSummary,
    CoverageInfo,
    DeterministicStats,
    HiddenBehaviorFinding,
    KeyMoment,
    RealityCheck,
    RecurringCycle,
    RelationshipSnapshot,
    Report,
    VerifiedEvidence,
    WordsVsActionsItem,
)
from stats import parse_ts
from taxonomy import TAXONOMY, classify_episode_type

# Claim / promise / apology / stated-care matchers for Words-vs-Actions analysis (Level 4)
_CLAIM_RE = re.compile(
    r"\b(sorry|maaf|mazrat|apologize|i won'?t do (?:this|that|it) again|promise|i care about|"
    r"trying my best|respect your|give you space|i'?ll change|won'?t hurt you|dil se|never meant to)\b",
    re.IGNORECASE,
)
_CONTRADICTION_RE = re.compile(
    r"\b(your fault|you made me|you keep making me|too sensitive|just a joke|shut up|pathetic|"
    r"stupid|idiot|pagal|jahil|badtameez|block|goodbye|khuda hafiz|remove my number|whatever|don'?t care|leave me alone)\b",
    re.IGNORECASE,
)
_SPACE_REQUEST_RE = re.compile(
    r"\b(need (?:some )?space|talk tomorrow|talk later|swamped|overwhelmed|cool off|need a break|"
    r"let'?s talk cleanly|busy tonight|baad mein baat|kal baat)\b",
    re.IGNORECASE,
)
_REPAIR_FOLLOWUP_RE = re.compile(
    r"\b(i understand|thank you for telling me|you were right|my mistake|i hear you|take care|"
    r"let'?s fix|here to listen|khayal rakhna)\b",
    re.IGNORECASE,
)

DISGUISED_BEHAVIOR_IDS = {
    "manip_conditional_apology",
    "manip_humiliation_as_humor",
    "manip_care_as_pressure",
    "manip_guilt_tripping",
    "manip_blame_shifting_darvo",
    "manip_minimizing_feelings",
    "manip_double_standards",
    "manip_emotional_blackmail",
    "support_protective_scolding",
    "healthy_space_communication",
    "accountability_genuine_repair",
}


def plan_chronological_batches(
    indexed_messages: list[dict[str, Any]],
    *,
    batch_size: int = 180,
    overlap: int = 12,
    max_deep_batches: int = 6,
) -> tuple[list[dict[str, Any]], CoverageInfo]:
    """Builds chronological contextual batches preserving inter-batch overlap and honest coverage metrics."""
    n = len(indexed_messages)
    if n == 0:
        return [], CoverageInfo(total_messages=0, messages_analyzed_deeply=0, batches_processed=0, coverage_percent=0.0, mode="full_hybrid")

    max_deep_msgs = batch_size * max_deep_batches

    if n <= max_deep_msgs:
        batches: list[dict[str, Any]] = []
        covered_indices: set[int] = set()
        step = max(1, batch_size - overlap)
        start = 0
        b_num = 0
        while start < n and b_num < max_deep_batches + 1:
            end = min(n, start + batch_size)
            chunk = indexed_messages[start:end]
            ctx = indexed_messages[max(0, start - overlap) : start]
            for m in chunk:
                covered_indices.add(int(m["index"]))
            b_num += 1
            batches.append({"batch_num": b_num, "context": ctx, "messages": chunk})
            if end >= n:
                break
            start += step

        deep_count = len(covered_indices)
        pct = round((deep_count / max(1, n)) * 100.0, 1)
        return batches, CoverageInfo(
            total_messages=n,
            messages_analyzed_deeply=deep_count,
            batches_processed=len(batches),
            coverage_percent=pct,
            mode="full_hybrid",
            note=f"100% of all {n} messages analyzed sequentially across {len(batches)} chronological batch(es) plus full-transcript deterministic forensics.",
        )

    # Very large chat (>1,080 msgs): sample contiguous chronological blocks evenly across early/mid/late + conflict/repair peaks
    batches = []
    covered_indices = set()
    stride = (n - batch_size) / max(1, max_deep_batches - 1)
    for b_idx in range(max_deep_batches):
        start = min(max(0, n - batch_size), int(round(b_idx * stride)))
        end = min(n, start + batch_size)
        chunk = indexed_messages[start:end]
        ctx = indexed_messages[max(0, start - overlap) : start]
        for m in chunk:
            covered_indices.add(int(m["index"]))
        batches.append({"batch_num": b_idx + 1, "context": ctx, "messages": chunk})

    deep_count = len(covered_indices)
    pct = round((deep_count / max(1, n)) * 100.0, 1)
    return batches, CoverageInfo(
        total_messages=n,
        messages_analyzed_deeply=deep_count,
        batches_processed=len(batches),
        coverage_percent=pct,
        mode="chronological_sampled_hybrid",
        note=f"{deep_count} of {n} messages ({pct}%) deeply inspected across {len(batches)} chronological windows; 100% of {n} messages scanned deterministically for metrics, claims, counter-evidence, and incident bursts.",
    )


def _surrounding_exchange_lines(
    indexed_messages: list[dict[str, Any]],
    center_index: int,
    radius_before: int = 2,
    radius_after: int = 2,
) -> list[str]:
    pos = max(0, center_index - 1)
    lo = max(0, pos - radius_before)
    hi = min(len(indexed_messages), pos + radius_after + 1)
    lines: list[str] = []
    for m in indexed_messages[lo:hi]:
        lines.append(f"[#{m['index']}] {m['sender']}: {m['text'][:180]}")
    return lines


def build_words_vs_actions(
    indexed_messages: list[dict[str, Any]],
    verified_events: list[VerifiedEvidence],
    person_a: str,
    person_b: str,
) -> list[WordsVsActionsItem]:
    """Level 4: Compares claims, apologies, and promises against subsequent actions in the chat."""
    n = len(indexed_messages)
    if n < 3:
        return []

    items: list[WordsVsActionsItem] = []
    last_claim_pos_by_speaker: dict[str, int] = {}

    for pos, msg in enumerate(indexed_messages):
        text = msg.get("text", "")
        speaker = msg.get("sender", "")
        if not _CLAIM_RE.search(text):
            continue
        prev_pos = last_claim_pos_by_speaker.get(speaker, -100)
        if pos - prev_pos < 12:
            continue
        last_claim_pos_by_speaker[speaker] = pos

        # Scan next up to 60 messages for same speaker's actions & verified events
        window = indexed_messages[pos + 1 : min(n, pos + 61)]
        same_later = [m for m in window if m.get("sender", "").lower() == speaker.lower()]
        if not same_later:
            continue

        contradictions = [m for m in same_later if _CONTRADICTION_RE.search(m.get("text", ""))]
        repairs = [m for m in same_later if _REPAIR_FOLLOWUP_RE.search(m.get("text", "")) or _SPACE_REQUEST_RE.search(m.get("text", ""))]
        neg_events = [
            ev
            for ev in verified_events
            if ev.speaker.lower() == speaker.lower()
            and pos + 1 < ev.message_index <= pos + 61
            and TAXONOMY.get(ev.behavior_id, {}).get("category") in ("manipulation_patterns", "disrespect_rudeness", "control_jealousy")
        ]

        if len(contradictions) >= 1 or len(neg_events) >= 1:
            hit = contradictions[0] if contradictions else {"index": neg_events[0].message_index, "text": neg_events[0].quote}
            rep_count = len(contradictions) + len(neg_events)
            status = "contradicted" if rep_count >= 2 else "mixed"
            items.append(
                WordsVsActionsItem(
                    speaker=speaker,
                    status=status,
                    claim_or_promise="Apology, reassurance, or stated care",
                    claim_quote=text[:150],
                    claim_index=int(msg["index"]),
                    claim_ts=msg.get("ts", ""),
                    subsequent_behavior=f"Followed by {rep_count} conflicting turn(s) shifting blame, dismissing, or escalating",
                    follow_up_quote=hit["text"][:150],
                    follow_up_index=int(hit["index"]),
                    repetition_count=rep_count,
                    interpretation=(
                        "Single slip — watch whether accountability sticks over time."
                        if status == "mixed"
                        else "Words and subsequent behaviour diverge: soothing phrases are followed by repeated friction."
                    ),
                )
            )
        elif repairs:
            hit = repairs[0]
            items.append(
                WordsVsActionsItem(
                    speaker=speaker,
                    status="consistent",
                    claim_or_promise="Apology or stated willingness to repair",
                    claim_quote=text[:150],
                    claim_index=int(msg["index"]),
                    claim_ts=msg.get("ts", ""),
                    subsequent_behavior="Followed by calmer, accountable follow-through without repeat hostility",
                    follow_up_quote=hit["text"][:150],
                    follow_up_index=int(hit["index"]),
                    repetition_count=0,
                    interpretation="Words align with subsequent actions in the messages that follow.",
                )
            )
        else:
            items.append(
                WordsVsActionsItem(
                    speaker=speaker,
                    status="inconclusive",
                    claim_or_promise="Apology or reassurance statement",
                    claim_quote=text[:150],
                    claim_index=int(msg["index"]),
                    claim_ts=msg.get("ts", ""),
                    subsequent_behavior="Insufficient follow-up messages after this point to confirm change",
                    follow_up_quote=same_later[-1]["text"][:120],
                    follow_up_index=int(same_later[-1]["index"]),
                    repetition_count=0,
                    interpretation="Follow-through remains inconclusive from the remaining text log.",
                )
            )

    # Sort contradicted/mixed & consistent first, keeping top 4 concise items
    priority = {"contradicted": 0, "mixed": 1, "consistent": 2, "inconclusive": 3}
    items.sort(key=lambda x: (priority.get(x.status, 3), -x.repetition_count, x.claim_index))
    return items[:4]


def build_key_moments(
    verified_events: list[VerifiedEvidence],
    indexed_messages: list[dict[str, Any]],
) -> list[KeyMoment]:
    """Level 3: Groups related verified findings chronologically into Key Moments with full exchange & counter-evidence."""
    if not verified_events:
        return []

    sorted_evs = sorted(verified_events, key=lambda e: e.message_index)
    clusters: list[list[VerifiedEvidence]] = []
    for ev in sorted_evs:
        if not clusters:
            clusters.append([ev])
            continue
        last = clusters[-1][-1]
        if abs(ev.message_index - last.message_index) <= 10:
            clusters[-1].append(ev)
        else:
            clusters.append([ev])

    moments: list[KeyMoment] = []
    for i, cluster in enumerate(clusters[:8], 1):
        primary = max(cluster, key=lambda e: e.confidence)
        tax = TAXONOMY.get(primary.behavior_id, {})
        cat = tax.get("category", "")
        is_healthy = cat in ("emotional_support", "accountability", "honesty_transparency", "loyalty_consistency_reliability", "conflict_style") and primary.behavior_id not in ("loyalty_evasiveness_contradictions",)
        sev = "healthy" if is_healthy else ("high" if primary.behavior_id in ("manip_emotional_blackmail", "manip_ultimatums_threats", "disrespect_contempt_insults") else "moderate")
        conf = "high" if primary.confidence >= 0.8 else ("medium" if primary.confidence >= 0.55 else "low")
        participants = list(dict.fromkeys(e.speaker for e in cluster if e.speaker))
        indices = sorted({e.message_index for e in cluster})
        quotes = [f"{e.speaker}: \"{e.quote}\"" for e in cluster[:3]]
        exchange = _surrounding_exchange_lines(indexed_messages, primary.message_index, radius_before=2, radius_after=2)
        linked = list(dict.fromkeys(TAXONOMY.get(e.behavior_id, {}).get("label", e.behavior_id) for e in cluster))
        counter_ev = primary.innocent_alternative or tax.get("not_confused_with", "")
        moments.append(
            KeyMoment(
                incident_id=f"INC-{i}",
                title=tax.get("label", primary.behavior_id),
                incident_type=classify_episode_type(primary.behavior_id, primary.quote, primary.tone, primary.reason_behind_behavior),
                participants=participants,
                timestamp=primary.timestamp or f"Msg #{primary.message_index}",
                message_indices=indices,
                supporting_quotes=quotes,
                surrounding_exchange=exchange,
                short_interpretation=primary.context_note or primary.why_it_matters[:160],
                linked_patterns=linked[:3],
                counter_evidence=counter_ev,
                severity=sev,
                confidence=conf,
            )
        )
    return moments


def build_hidden_behaviors(
    verified_events: list[VerifiedEvidence],
    indexed_messages: list[dict[str, Any]],
) -> list[HiddenBehaviorFinding]:
    """Level 4: Elevates contextual / disguised behaviors with recurrence count, separate severity & confidence, and expandable context."""
    grouped: dict[tuple[str, str], list[VerifiedEvidence]] = defaultdict(list)
    for ev in verified_events:
        grouped[(ev.speaker, ev.behavior_id)].append(ev)

    findings: list[HiddenBehaviorFinding] = []
    for (speaker, b_id), evs in grouped.items():
        evs_sorted = sorted(evs, key=lambda e: -e.confidence)
        top = evs_sorted[0]
        tax = TAXONOMY.get(b_id, {})
        cat = tax.get("category", "")
        is_healthy = b_id in ("support_protective_scolding", "accountability_genuine_repair", "healthy_space_communication", "support_empathy_active_listening", "conflict_constructive_communication", "honesty_transparency", "loyalty_consistency_reliability")
        sev = "healthy" if is_healthy else ("high" if b_id in ("manip_emotional_blackmail", "manip_ultimatums_threats", "disrespect_contempt_insults", "manip_humiliation_as_humor", "manip_blame_shifting_darvo") else "moderate")
        count = len(evs)
        rec_label = "pervasive" if count >= 4 else ("recurring" if count >= 2 else "isolated")
        conf = "high" if (top.confidence >= 0.8 and count >= 2) else ("medium" if top.confidence >= 0.55 else ("low" if count == 1 else "uncertain"))

        # Check counter-evidence near other turns by same speaker
        counter_notes: list[str] = []
        if top.innocent_alternative:
            counter_notes.append(top.innocent_alternative)
        for m in indexed_messages:
            if m.get("sender", "").lower() == speaker.lower() and _SPACE_REQUEST_RE.search(m.get("text", "")):
                counter_notes.append(f"Communicated need for space cleanly (#{m['index']}): \"{m['text'][:100]}\"")
                break

        findings.append(
            HiddenBehaviorFinding(
                title=tax.get("label", b_id),
                behavior_id=b_id,
                speaker=speaker,
                quote=top.quote,
                message_index=top.message_index,
                timestamp=top.timestamp,
                explanation=(top.reason_behind_behavior or tax.get("definition", ""))[:200],
                recurrence_count=count,
                recurrence_label=rec_label,
                severity=sev,
                confidence=conf,
                surrounding_exchange=_surrounding_exchange_lines(indexed_messages, top.message_index, 2, 2),
                counter_evidence=list(dict.fromkeys(counter_notes))[:3],
                related_indices=[e.message_index for e in evs[:5]],
            )
        )

    # Prefer disguised red/watch items plus top healthy balance signals
    findings.sort(
        key=lambda f: (
            0 if f.behavior_id in DISGUISED_BEHAVIOR_IDS else 1,
            0 if f.severity == "high" else (1 if f.severity == "moderate" else 2),
            -f.recurrence_count,
        )
    )
    return findings[:6]


def build_recurring_cycles(
    key_moments: list[KeyMoment],
    words_vs_actions: list[WordsVsActionsItem],
    stats: DeterministicStats,
) -> list[RecurringCycle]:
    """Level 4: Connects distinct chronological incidents into evidenced behavioral cycles (>=2 incidents)."""
    cycles: list[RecurringCycle] = []

    conflict_moms = [m for m in key_moments if m.incident_type in ("blame_shifting", "conflict_escalation", "guilt_induction", "invalidation", "controlling_coercion")]
    repair_moms = [m for m in key_moments if m.incident_type in ("repair_attempt", "reassurance_support", "protective_concern")]
    contradicted_wva = [w for w in words_vs_actions if w.status in ("contradicted", "mixed")]

    if len(conflict_moms) >= 2 and (repair_moms or contradicted_wva):
        steps = ["Tension / Boundary Raised", "Blame-Shifting or Defensive Pushback", "Apology / Soothing Claim", "Short Calm", "Pattern Repeats"]
        support_ids = [m.incident_id for m in (conflict_moms + repair_moms)[:4]]
        cycles.append(
            RecurringCycle(
                cycle_id="CYC-1",
                pattern_name="Friction → Apology → Repeat Cycle",
                steps=steps,
                occurrences=max(2, len(conflict_moms)),
                participants_involved=list(dict.fromkeys(p for m in conflict_moms for p in m.participants))[:2],
                summary="Arguments or boundary requests escalate defensively, smooth over via apologies, and recur later without sustained change.",
                supporting_incident_ids=support_ids,
                counter_evidence="Repair attempts occur after tension, showing mutual wish to stay connected even when conflict habits repeat.",
            )
        )

    withdraw_moms = [m for m in key_moments if m.incident_type in ("emotional_withdrawal", "boundary_violation")]
    if (abs(stats.initiation_a - stats.initiation_b) >= 20.0 or len(withdraw_moms) >= 2) and len(key_moments) >= 2:
        cycles.append(
            RecurringCycle(
                cycle_id=f"CYC-{len(cycles) + 1}",
                pattern_name="Pursuit vs Distance Rhythm",
                steps=["High-Effort Check-In / Follow-Ups", "Short or Delayed Reply", "Pursuer Re-Engages or Calls It Out", "Temporary Warmth"],
                occurrences=max(2, len(withdraw_moms)),
                participants_involved=list(dict.fromkeys(p for m in key_moments for p in m.participants))[:2],
                summary=f"Initiation asymmetry ({round(stats.initiation_a)}% vs {round(stats.initiation_b)}%) reinforces a pursue-and-pull-back loop.",
                supporting_incident_ids=[m.incident_id for m in (withdraw_moms or key_moments)[:3]],
                counter_evidence="Busy schedules or communicated breaks may account for some response gaps outside acute conflict.",
            )
        )

    if not cycles and len(repair_moms) >= 2:
        cycles.append(
            RecurringCycle(
                cycle_id="CYC-1",
                pattern_name="Constructive Repair Cycle",
                steps=["Misunderstanding Raised", "Calmer Perspective / Space Respected", "Specific Ownership / Care", "Connection Reset"],
                occurrences=len(repair_moms),
                participants_involved=list(dict.fromkeys(p for m in repair_moms for p in m.participants))[:2],
                summary="Disagreements or stress appear to de-escalate through ownership, check-ins, or protective care.",
                supporting_incident_ids=[m.incident_id for m in repair_moms[:3]],
                counter_evidence="Short-term smoothing can still hide unresolved topics if underlying concerns are not revisited.",
            )
        )

    return cycles[:3]


def build_counter_evidence(
    indexed_messages: list[dict[str, Any]],
    verified_events: list[VerifiedEvidence],
    words_vs_actions: list[WordsVsActionsItem],
) -> CounterEvidenceSummary:
    """Level 5: Actively surfaces evidence challenging negative interpretations + marks uncertain areas."""
    healthy_signals: list[str] = []
    challenged: list[str] = []
    uncertain: list[str] = []
    alternatives: list[str] = []

    for m in indexed_messages:
        if _SPACE_REQUEST_RE.search(m.get("text", "")):
            healthy_signals.append(f"{m['sender']} communicated need for space directly (#{m['index']}): \"{m['text'][:100]}\"")
            if len(healthy_signals) >= 2:
                break

    for ev in verified_events:
        if ev.behavior_id in ("accountability_genuine_repair", "support_protective_scolding", "healthy_space_communication"):
            healthy_signals.append(f"{ev.speaker} (#{ev.message_index}): \"{ev.quote[:100]}\"")
        if ev.innocent_alternative and ev.innocent_alternative not in alternatives:
            alternatives.append(ev.innocent_alternative)

    for w in words_vs_actions:
        if w.status == "consistent":
            challenged.append(f"{w.speaker}'s statement (#{w.claim_index}) matched calmer follow-through (#{w.follow_up_index}).")
        elif w.status == "inconclusive":
            uncertain.append(f"Limited follow-up messages after {w.speaker}'s claim (#{w.claim_index}) to confirm lasting change.")

    if len(verified_events) < 3:
        uncertain.append("Fewer than 3 verified behavioral incidents extracted — intent conclusions remain tentative.")
    if not uncertain:
        uncertain.append("Text logs cannot capture offline voice calls, facial tone, or external life stress between messages.")

    return CounterEvidenceSummary(
        claims_challenged=list(dict.fromkeys(challenged))[:3],
        healthy_counter_signals=list(dict.fromkeys(healthy_signals))[:4],
        uncertain_or_inconclusive=list(dict.fromkeys(uncertain))[:3],
        alternative_interpretations=list(dict.fromkeys(alternatives))[:3],
    )


def enrich_report_five_levels(
    *,
    report: Report,
    indexed_messages: list[dict[str, Any]],
    verified_events: list[VerifiedEvidence],
    coverage: CoverageInfo,
    person_a: str,
    person_b: str,
) -> Report:
    """Connects Levels 1-5 deterministically onto the synthesized Report without losing LLM insights."""
    report.schema_version = 3
    report.coverage_info = coverage

    if not report.words_vs_actions:
        report.words_vs_actions = build_words_vs_actions(indexed_messages, verified_events, person_a, person_b)
    if not report.key_moments:
        report.key_moments = build_key_moments(verified_events, indexed_messages)
    if not report.hidden_behaviors:
        report.hidden_behaviors = build_hidden_behaviors(verified_events, indexed_messages)
    if not report.recurring_cycles:
        report.recurring_cycles = build_recurring_cycles(report.key_moments, report.words_vs_actions, report.stats)

    det_counter = build_counter_evidence(indexed_messages, verified_events, report.words_vs_actions)
    if not report.counter_evidence.healthy_counter_signals and not report.counter_evidence.claims_challenged:
        report.counter_evidence = det_counter
    else:
        if not report.counter_evidence.uncertain_or_inconclusive:
            report.counter_evidence.uncertain_or_inconclusive = det_counter.uncertain_or_inconclusive

    # Ensure Reality Check & Relationship Snapshot are always grounded and never blank
    if not report.relationship_snapshot.overall_dynamic:
        report.relationship_snapshot = RelationshipSnapshot(
            overall_dynamic=report.headline_verdict.split(".")[0].strip() if report.headline_verdict else f"{person_a} & {person_b} ({report.lens_used})",
            primary_pattern=(report.recurring_cycles[0].pattern_name if report.recurring_cycles else (report.hidden_behaviors[0].title if report.hidden_behaviors else "No clear recurring negative pattern detected")),
            healthy_dynamic=(report.counter_evidence.healthy_counter_signals[0] if report.counter_evidence.healthy_counter_signals else (report.person_a_profile.green_flags[:1] + report.person_b_profile.green_flags[:1] or ["Balanced neutral communication in routine exchanges"])[0]),
            main_concern=(report.hidden_behaviors[0].title if any(h.severity in ("moderate", "high") for h in report.hidden_behaviors) else "No clear concerning pattern detected"),
            short_summary=report.headline_verdict or report.summary,
            confidence_note=f"Grounded in {coverage.messages_analyzed_deeply}/{coverage.total_messages} deeply analyzed messages ({coverage.coverage_percent}%).",
        )

    if not report.reality_check.whats_happening:
        top_evidence = [f"{m.supporting_quotes[0]}" for m in report.key_moments[:2] if m.supporting_quotes]
        report.reality_check = RealityCheck(
            whats_happening=report.headline_verdict or report.dynamics.effort_and_power_balance,
            strongest_evidence=top_evidence or [f"Initiation share: {person_a} {round(report.stats.initiation_a)}% vs {person_b} {round(report.stats.initiation_b)}%"],
            whats_uncertain=report.counter_evidence.uncertain_or_inconclusive[:2],
            what_to_watch_next=report.action_plan.together[:2] or ["Track whether apologies translate into consistent 14-day behavioral change."],
        )

    return report
