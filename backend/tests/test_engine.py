"""Unit Tests for Relationship Intelligence Engine
Tests parser, deterministic statistics, and strict evidence verification.
"""

import pytest
import parser as P
from stats import compute_deterministic_stats
from verifier import verify_event, verify_and_filter_events
from schemas import BehaviorEvent
from lenses import get_lens, LENSES
from taxonomy import TAXONOMY

def test_parser_whatsapp():
    sample = """[10/01/24, 10:00:00 AM] Alex: Good morning beautiful!
[10/01/24, 10:05:00 AM] Maya: Haha good morning Alex!
Multi-line message here
[10/01/24, 10:07:00 AM] Alex: Wonderful day!
"""
    msgs = P.parse_whatsapp(sample)
    assert len(msgs) == 3
    assert msgs[0]["sender"] == "Alex"
    assert msgs[0]["text"] == "Good morning beautiful!"
    assert "Multi-line message here" in msgs[1]["text"]

def test_lenses_and_taxonomy():
    assert len(LENSES) >= 8
    sit = get_lens("situationship")
    assert sit["id"] == "situationship"
    assert "breadcrumbing" in sit["description"].lower() or "mixed signals" in sit["description"].lower()

    sp = get_lens("husband/wife")
    assert sp["id"] == "spouses"

    assert "manip_guilt_tripping" in TAXONOMY
    assert "disrespect_contempt_insults" in TAXONOMY
    assert TAXONOMY["manip_guilt_tripping"]["category"] == "manipulation_patterns"

def test_deterministic_stats():
    indexed = [
        {"index": 1, "ts": "10/01/24, 10:00:00 AM", "sender": "Alex", "text": "Are you free tonight?"},
        {"index": 2, "ts": "10/01/24, 10:02:00 AM", "sender": "Alex", "text": "Let me know!"},
        {"index": 3, "ts": "10/01/24, 02:00:00 PM", "sender": "Maya", "text": "Sorry I was in meetings. Yes I am!"},
        {"index": 4, "ts": "10/01/24, 11:30:00 PM", "sender": "Alex", "text": "Great! Thinking of you tonight."}
    ]
    st = compute_deterministic_stats(indexed, "Alex", "Maya")
    assert st.total_messages == 4
    assert st.share_a == 75.0
    assert st.share_b == 25.0
    assert st.question_count_a >= 1
    assert st.apology_count_b >= 1
    assert st.late_night_a > 0
    assert st.double_text_a >= 1

def test_strict_evidence_verification_drop_hallucination():
    indexed = [
        {"index": 1, "ts": "10/01/24, 10:00:00 AM", "sender": "Tariq", "text": "You are so pathetic at handling basic coordination."},
        {"index": 2, "ts": "10/01/24, 10:05:00 AM", "sender": "Sarah", "text": "Please do not call me pathetic Tariq."}
    ]

    # Valid event with exact quote
    valid_ev = BehaviorEvent(
        message_index=1,
        speaker="Tariq",
        behavior_id="disrespect_contempt_insults",
        quote="You are so pathetic at handling basic coordination",
        context_note="Responding to daycare question",
        intensity=3
    )
    res = verify_event(valid_ev, indexed)
    assert res is not None
    assert res.message_index == 1
    assert "pathetic" in res.quote

    # Fake hallucinated quote: MUST BE DROPPED
    fake_ev = BehaviorEvent(
        message_index=1,
        speaker="Tariq",
        behavior_id="disrespect_contempt_insults",
        quote="I hate you and your whole family forever",
        context_note="Fabricated claim",
        intensity=3
    )
    res_fake = verify_event(fake_ev, indexed)
    assert res_fake is None, "Hallucinated quote must be dropped by verifier"

def test_verify_and_filter_events():
    indexed = [
        {"index": 1, "ts": "10/01/24 10:00:00", "sender": "A", "text": "Hello world, how are you today?"},
        {"index": 2, "ts": "10/01/24 10:05:00", "sender": "B", "text": "I am feeling great, thank you!"}
    ]
    events = [
        BehaviorEvent(message_index=1, speaker="A", behavior_id="support_empathy_active_listening", quote="how are you today"),
        BehaviorEvent(message_index=1, speaker="A", behavior_id="manip_guilt_tripping", quote="you never loved me") # Fake
    ]
    verified = verify_and_filter_events(events, indexed)
    assert len(verified) == 1
    assert verified[0].quote == "how are you today"

def test_protective_scolding_tone_and_reason():
    indexed = [
        {"index": 1, "ts": "10/01/24 22:00:00", "sender": "A", "text": "Why didn't you study for tomorrow's exam? Stop wasting time and sleep on time!"},
        {"index": 2, "ts": "10/01/24 22:02:00", "sender": "B", "text": "Sorry yaar, opening my notes right now."}
    ]
    ev = BehaviorEvent(
        message_index=1,
        speaker="A",
        behavior_id="support_protective_scolding",
        quote="Why didn't you study for tomorrow's exam? Stop wasting time",
        context_note="Checking in before exam",
        tone="firm concern / protective",
        reason_behind_behavior="Encouraging B to prepare for tomorrow's exam and rest",
        intensity=1,
    )
    res = verify_event(ev, indexed)
    assert res is not None
    assert res.tone == "firm concern / protective"
    assert "exam" in res.reason_behind_behavior.lower()
    assert "Reason:" in res.why_it_matters
