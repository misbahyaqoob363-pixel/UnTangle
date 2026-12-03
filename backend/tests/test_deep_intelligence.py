"""Tests covering 14 realistic relationship & behavioral scenarios for UnTangle Deep Intelligence."""

from __future__ import annotations

import os
import sys

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

import advisor as advisor_svc
from db import LocalSqliteVectorStore
from deep_engine import (
    build_counter_evidence,
    build_hidden_behaviors,
    build_key_moments,
    build_recurring_cycles,
    build_words_vs_actions,
    enrich_report_five_levels,
    plan_chronological_batches,
)
from schemas import (
    AdvisorEvidence,
    AdvisorRequest,
    AdvisorResponse,
    BehaviorEvent,
    DeterministicStats,
    Report,
)
from taxonomy import evaluate_apology_in_context, normalize_behavior_id
from verifier import verify_and_filter_events


def _msgs(pairs: list[tuple[str, str, str]]):
    return [
        {"index": i, "ts": ts, "sender": sp, "text": txt}
        for i, (ts, sp, txt) in enumerate(pairs, 1)
    ]


def test_1_genuine_apology_with_improvement_not_misclassified():
    indexed = _msgs([
        ("10/01/25, 8:00 PM", "A", "You snapped at me in front of everyone today."),
        ("10/01/25, 8:02 PM", "B", "If I ever hurt you today, heartfelt apologies. I was wrong and I shouldn't have spoken like that."),
        ("10/02/25, 10:00 AM", "B", "I hear you and appreciate you telling me calmly. Let's talk tonight respectfully."),
        ("10/02/25, 10:05 AM", "A", "Thank you for actually owning it."),
    ])
    ev = BehaviorEvent(
        message_index=2,
        speaker="B",
        behavior_id="accountability_genuine_repair",
        quote="If I ever hurt you today, heartfelt apologies. I was wrong",
        context_note="Own accountability followed by calm repair",
    )
    verified = verify_and_filter_events([ev], indexed)
    assert len(verified) == 1
    assert verified[0].behavior_id == "accountability_genuine_repair"


def test_2_apology_that_repeatedly_redirects_blame():
    indexed = _msgs([
        ("10/01/25, 8:00 PM", "A", "Please stop mocking my grades."),
        ("10/01/25, 8:01 PM", "B", "I'm sorry, I guess I'm always the bad person and you keep making me act this way."),
        ("10/01/25, 8:03 PM", "B", "You're too sensitive anyway, your fault for picking fights."),
    ])
    cls, _ = evaluate_apology_in_context(
        indexed[1]["text"],
        context_before=[indexed[0]["text"]],
        context_after=[indexed[2]["text"]],
        repeated_offense=True,
    )
    assert cls == "manip_conditional_apology"


def test_3_humiliation_disguised_as_joke():
    indexed = _msgs([
        ("11/01/25, 9:00 PM", "B", "Honestly nobody takes your work seriously haha look at you."),
        ("11/01/25, 9:01 PM", "A", "That actually hurt me and felt demeaning, please stop."),
        ("11/01/25, 9:02 PM", "B", "It was just a joke, why are you so sensitive?"),
    ])
    ev = BehaviorEvent(
        message_index=3,
        speaker="B",
        behavior_id="manip_humiliation_as_humor",
        quote="It was just a joke, why are you so sensitive",
        reason_behind_behavior="Dismisses humiliation under the guise of humor",
    )
    verified = verify_and_filter_events([ev], indexed)
    assert len(verified) == 1
    assert verified[0].behavior_id == "manip_humiliation_as_humor"


def test_4_harmless_mutual_banter_stays_benign():
    indexed = _msgs([
        ("11/01/25, 9:00 PM", "B", "Look at your terrible parallel parking haha"),
        ("11/01/25, 9:01 PM", "A", "Lmao okay fair that was hilarious 😂"),
    ])
    norm = normalize_behavior_id(
        "manip_humiliation_as_humor",
        indexed[0]["text"],
        context_before=[],
        context_after=[indexed[1]["text"]],
    )
    assert norm == "support_empathy_active_listening"


def test_5_protective_concern_respecting_boundaries():
    indexed = _msgs([
        ("12/01/25, 11:15 PM", "A", "Please don't drive home if you're feeling sleepy. Rest first and text me when home."),
        ("12/01/25, 11:20 PM", "B", "Okay, resting 20 mins, appreciate you caring."),
    ])
    ev = BehaviorEvent(
        message_index=1,
        speaker="A",
        behavior_id="disrespect_dismissiveness",
        quote="Please don't drive home if you're feeling sleepy",
        tone="firm concern",
        reason_behind_behavior="Worried about safety while driving",
    )
    verified = verify_and_filter_events([ev], indexed)
    assert len(verified) == 1
    assert verified[0].behavior_id == "support_protective_scolding"


def test_6_concern_used_to_create_guilt():
    indexed = _msgs([
        ("13/01/25, 7:00 PM", "B", "I don't want to hurt you, but you keep making me act this way because of your stubbornness."),
        ("13/01/25, 7:02 PM", "A", "Wait how did I make you shout at me?"),
    ])
    norm = normalize_behavior_id("manip_care_as_pressure", indexed[0]["text"])
    assert norm == "manip_care_as_pressure"


def test_7_and_8_blame_shifting_vs_genuine_accountability():
    indexed = _msgs([
        ("14/01/25, 6:00 PM", "A", "You skipped our call without letting me know."),
        ("14/01/25, 6:01 PM", "B", "No, you always complain about everything! Look what you did last month."),
        ("15/01/25, 6:00 PM", "B", "Wait—looking back, that was my mistake. I take full ownership and I'm sorry."),
    ])
    ev_blame = BehaviorEvent(message_index=2, speaker="B", behavior_id="manip_blame_shifting_darvo", quote="you always complain about everything")
    ev_repair = BehaviorEvent(message_index=3, speaker="B", behavior_id="accountability_genuine_repair", quote="that was my mistake. I take full ownership")
    verified = verify_and_filter_events([ev_blame, ev_repair], indexed)
    assert [v.behavior_id for v in verified] == ["manip_blame_shifting_darvo", "accountability_genuine_repair"]


def test_9_person_needing_space_without_manipulation():
    indexed = _msgs([
        ("16/01/25, 4:00 PM", "A", "Hey can we talk right now?"),
        ("16/01/25, 4:05 PM", "B", "I'm swamped and overwhelmed right now, let's talk tomorrow cleanly at 7pm."),
        ("17/01/25, 7:00 PM", "B", "Hey I'm free now as promised — let's talk through everything."),
    ])
    ce = build_counter_evidence(indexed, [], [])
    assert any("space" in s.lower() or "swamped" in s.lower() for s in ce.healthy_counter_signals)


def test_10_contradictory_words_and_actions_and_cycles():
    indexed = _msgs([
        ("18/01/25, 8:00 PM", "B", "I promise I care about your feelings and won't hurt you again."),
        ("18/01/25, 8:15 PM", "A", "Thanks, please don't insult me when upset."),
        ("18/01/25, 8:20 PM", "B", "You're too sensitive, always your fault."),
        ("18/01/25, 8:25 PM", "B", "Just shut up and remove my number."),
    ])
    wva = build_words_vs_actions(indexed, [], "A", "B")
    assert len(wva) >= 1
    assert wva[0].status == "contradicted"
    assert wva[0].speaker == "B"


def test_11_and_12_mutual_unhealthy_and_insufficient_evidence():
    # Case 12: isolated low-signal chat -> insufficient uncertainty surfaced
    light = _msgs([
        ("19/01/25, 1:00 PM", "A", "Hey did you reach class?"),
        ("19/01/25, 1:05 PM", "B", "Yes just reached."),
        ("19/01/25, 1:10 PM", "A", "Cool good luck!"),
    ])
    rep = Report()
    enriched = enrich_report_five_levels(
        report=rep,
        indexed_messages=light,
        verified_events=[],
        coverage=plan_chronological_batches(light)[1],
        person_a="A",
        person_b="B",
    )
    assert "no clear" in enriched.relationship_snapshot.main_concern.lower()
    assert any("fewer than 3" in u.lower() or "tentative" in u.lower() for u in enriched.counter_evidence.uncertain_or_inconclusive)


def test_13_long_conversation_full_batches_and_far_apart_cycles():
    pairs = []
    for i in range(1, 241):
        day = 1 + (i // 30)
        if i in (20, 210):
            pairs.append((f"{day:02d}/01/25, 9:00 PM", "B", "You keep making me act this way, block me and goodbye"))
        elif i in (22, 212):
            pairs.append((f"{day:02d}/01/25, 9:10 PM", "B", "Sorry if you felt bad, I won't do it again"))
        else:
            sp = "A" if i % 2 == 0 else "B"
            pairs.append((f"{day:02d}/01/25, 5:00 PM", sp, f"Routine message turn {i}"))
    indexed = _msgs(pairs)
    batches, cov = plan_chronological_batches(indexed, batch_size=180, overlap=12, max_deep_batches=6)
    assert cov.coverage_percent == 100.0
    assert cov.batches_processed >= 2

    evs = verify_and_filter_events(
        [
            BehaviorEvent(message_index=20, speaker="B", behavior_id="manip_blame_shifting_darvo", quote="You keep making me act this way"),
            BehaviorEvent(message_index=22, speaker="B", behavior_id="accountability_genuine_repair", quote="Sorry if you felt bad, I won't do it again"),
            BehaviorEvent(message_index=210, speaker="B", behavior_id="manip_blame_shifting_darvo", quote="You keep making me act this way"),
        ],
        indexed,
    )
    moments = build_key_moments(evs, indexed)
    cycles = build_recurring_cycles(moments, [], DeterministicStats(total_messages=240, initiation_a=65.0, initiation_b=35.0))
    assert len(moments) >= 2
    assert len(cycles) >= 1


def test_14_multilingual_roman_urdu_and_advisor_evidence(tmp_path):
    indexed = _msgs([
        ("20/01/25, 10:00 PM", "A", "Mujhe bura laga jab tumne sab ke samne mazak banaya."),
        ("20/01/25, 10:02 PM", "B", "Agr mre vja sy hurt howa houn to dil sy mazrat, ab nii disturb karunga."),
        ("20/01/25, 10:05 PM", "B", "Tum har waqt overreact karti ho, sab tumhari galti hai."),
    ])
    ev = BehaviorEvent(
        message_index=2,
        speaker="B",
        behavior_id="manip_conditional_apology",
        quote="Agr mre vja sy hurt howa houn to dil sy mazrat",
        reason_behind_behavior="Conditional farewell followed immediately by blame reversal",
    )
    verified = verify_and_filter_events([ev], indexed)
    assert len(verified) == 1
    assert verified[0].behavior_id == "manip_conditional_apology"

    store = LocalSqliteVectorStore(db_path=tmp_path / "adv.db", expected_dim=768)
    rep = Report(person_a_profile={"name": "A"}, person_b_profile={"name": "B"})
    enrich_report_five_levels(
        report=rep,
        indexed_messages=indexed,
        verified_events=verified,
        coverage=plan_chronological_batches(indexed)[1],
        person_a="A",
        person_b="B",
    )
    req = AdvisorRequest(question="Was that apology genuine?", person_a="A", person_b="B", analysis=rep)
    res = advisor_svc.consult_advisor(
        req,
        store=store,
        llm_caller=lambda prompt, schema: AdvisorResponse(
            directResponse="No — the apology shifts focus and is followed 3 minutes later by blaming you.",
            evidenceQuotes=[AdvisorEvidence(speaker="B", quote="Agr mre vja sy hurt howa houn to dil sy mazrat", message_index=2)],
            alternativeExplanations=["Stress during argument, though accountability is missing."],
        ),
    )
    assert len(res.evidenceQuotes) == 1
    assert "dil sy mazrat" in res.evidenceQuotes[0].quote
