"""Comprehensive Automated Tests for UnTangle Vector Embeddings, Hybrid Retrieval,
Multi-Label Taxonomy, Privacy Isolation, and RAG-Grounded AI Advisor.
"""

from __future__ import annotations

import math
from types import SimpleNamespace

import numpy as np
import pytest

import advisor as advisor_svc
import parser as P
from db import DimensionMismatchError, LocalSqliteVectorStore
from embeddings import EmbeddingConfig, GeminiEmbeddingService
from retrieval import HybridRetriever
from schemas import AdvisorEvidence, AdvisorHistoryTurn, AdvisorRequest, AdvisorResponse, BehaviorEvent, Report
from taxonomy import (
    classify_episode_type,
    extract_tones_and_behaviors,
    is_drama_non_apology,
    is_protective_concern,
    normalize_behavior_id,
)
from vector_pipeline import (
    build_context_windows,
    build_validated_episodes,
    index_context_embeddings,
    index_episode_embeddings,
    index_message_embeddings,
    persist_verified_findings,
)
from verifier import verify_and_filter_events


def _semantic_mock_vec(text: str, dim: int = 768) -> list[float]:
    """Deterministic semantic vector projecting behavioral themes onto clean axes for Recall@K tests."""
    tl = (text or "").lower()
    vec = np.zeros(dim, dtype=np.float32)

    axes = {
        0: ("sleep", "sleepy", "drive", "health", "exam", "eat", "safety", "care", "worr", "parhai"),
        1: ("ignore", "silent", "ghost", "reply", "late", "wait", "avoid", "withdraw"),
        2: ("blame", "fault", "you always", "you never", "darvo", "your problem"),
        3: ("sorry", "apolog", "maaf", "my bad", "make it right", "repair"),
        4: ("sarcas", "brilliant", "slow clap", "oh great", "yeah right"),
        5: ("boundary", "space", "tomorrow", "respect", "calmly"),
        6: ("guilt", "mazrat", "khush raho", "disturb", "after everything"),
    }
    for axis_idx, kws in axes.items():
        score = sum(1.0 for kw in kws if kw in tl)
        vec[axis_idx] = score

    # Small deterministic hash residual so distinct texts remain separable
    for ch_i, ch in enumerate(tl[:64]):
        vec[16 + (ord(ch) % 64)] += 0.02 * ((ch_i % 3) + 1)

    norm = float(np.linalg.norm(vec))
    if norm <= 1e-9:
        vec[10] = 1.0
        norm = 1.0
    return (vec / norm).tolist()


class FakeGenAIClient:
    def __init__(self, *, dim: int = 768, fail_times: int = 0, wrong_dim: int | None = None):
        self.dim = dim
        self.fail_times = fail_times
        self.wrong_dim = wrong_dim
        self.calls = 0
        self.models = self

    def embed_content(self, *, model: str, contents, config=None):
        self.calls += 1
        if self.calls <= self.fail_times:
            raise RuntimeError("429 RESOURCE_EXHAUSTED temporary spike")
        items = contents if isinstance(contents, list) else [contents]
        out_dim = self.wrong_dim or self.dim
        embs = []
        for item in items:
            txt = item if isinstance(item, str) else str(item)
            v = _semantic_mock_vec(txt, dim=out_dim)
            embs.append(SimpleNamespace(values=v))
        return SimpleNamespace(embeddings=embs)


@pytest.fixture()
def store(tmp_path):
    return LocalSqliteVectorStore(db_path=tmp_path / "test_vectors.db", expected_dim=768)


# -------------------------------------------------------------
# 1. EMBEDDING SERVICE TESTS
# -------------------------------------------------------------
def test_embedding_batch_cache_and_retry(store):
    fake = FakeGenAIClient(dim=768, fail_times=2)
    svc = GeminiEmbeddingService(
        store=store,
        config=EmbeddingConfig(model_name="gemini-embedding-001", dimension=768, batch_size=2, base_backoff_sec=0.01),
        client_factory=lambda: fake,
    )

    texts = ["Don't drive if you're feeling sleepy.", "Please take care of your health.", "Why ignore me?"]
    vecs = svc.embed_texts(texts, analysis_id="a1", user_id="u1")
    assert len(vecs) == 3
    assert all(len(v) == 768 for v in vecs)
    # L2 normalized
    assert math.isclose(float(np.linalg.norm(vecs[0])), 1.0, rel_tol=1e-3)
    # 2 failures + 2 batches (size 2 + size 1) = 4 calls
    calls_after_first = fake.calls
    assert calls_after_first == 4

    # Repeat call must hit cache (0 new API calls)
    vecs_cached = svc.embed_texts(texts, analysis_id="a1", user_id="u1")
    assert fake.calls == calls_after_first
    assert vecs_cached == vecs


def test_embedding_model_version_change_and_dimension_mismatch(store):
    fake_v1 = FakeGenAIClient(dim=768)
    svc_v1 = GeminiEmbeddingService(
        store=store,
        config=EmbeddingConfig(model_name="gemini-embedding-001", dimension=768, embedding_version="v1"),
        client_factory=lambda: fake_v1,
    )
    svc_v1.embed_texts(["Hello there"], analysis_id="a1", user_id="u1")
    assert fake_v1.calls == 1

    # Different embedding_version must NOT reuse v1 cache
    svc_v2 = GeminiEmbeddingService(
        store=store,
        config=EmbeddingConfig(model_name="gemini-embedding-001", dimension=768, embedding_version="v2"),
        client_factory=lambda: fake_v1,
    )
    svc_v2.embed_texts(["Hello there"], analysis_id="a1", user_id="u1")
    assert fake_v1.calls == 2

    # Dimension mismatch must raise DimensionMismatchError
    bad_client = FakeGenAIClient(dim=768, wrong_dim=512)
    bad_svc = GeminiEmbeddingService(
        store=store,
        config=EmbeddingConfig(model_name="gemini-embedding-001", dimension=768, max_retries=1),
        client_factory=lambda: bad_client,
    )
    with pytest.raises(DimensionMismatchError):
        bad_svc.embed_texts(["Mismatch test"])


def test_idempotent_persistence_and_duplicate_prevention(store):
    fake = FakeGenAIClient(dim=768)
    svc = GeminiEmbeddingService(store=store, client_factory=lambda: fake)
    msgs = [
        {"index": 1, "ts": "12/05/2025 09:00", "sender": "Aisha", "text": "Please take care of your health."},
        {"index": 2, "ts": "12/05/2025 09:05", "sender": "Zara", "text": "Thanks, I will rest tonight."},
    ]
    index_message_embeddings(indexed_messages=msgs, analysis_id="a_dup", user_id="u1", embedder=svc, store=store)
    index_message_embeddings(indexed_messages=msgs, analysis_id="a_dup", user_id="u1", embedder=svc, store=store)

    counts = store.count_embeddings(user_id="u1", analysis_id="a_dup")
    assert counts["messages"] == 2  # No duplicates created


# -------------------------------------------------------------
# 2. THREE-LEVEL EMBEDDINGS, HYBRID RETRIEVAL & ISOLATION TESTS
# -------------------------------------------------------------
def test_three_level_embeddings_hybrid_retrieval_and_isolation(store):
    fake = FakeGenAIClient(dim=768)
    svc = GeminiEmbeddingService(store=store, client_factory=lambda: fake)

    msgs_u1 = [
        {"index": 1, "ts": "12/05/2025 09:00", "sender": "Aisha", "text": "Don't drive if you're feeling sleepy, please rest."},
        {"index": 2, "ts": "12/05/2025 09:02", "sender": "Zara", "text": "Okay, I'll take a cab instead."},
        {"index": 3, "ts": "12/05/2025 09:04", "sender": "Aisha", "text": "Thank you, I am telling you this because I care about you."},
        {"index": 4, "ts": "13/05/2025 20:00", "sender": "Zara", "text": "Why do you keep ignoring my messages for hours?"},
        {"index": 5, "ts": "13/05/2025 20:10", "sender": "Aisha", "text": "Sorry I was stuck in lab, my bad for not texting earlier."},
    ]
    index_message_embeddings(indexed_messages=msgs_u1, analysis_id="ana_1", user_id="user_1", embedder=svc, store=store)
    windows = index_context_embeddings(indexed_messages=msgs_u1, analysis_id="ana_1", user_id="user_1", embedder=svc, store=store)
    # 4h+ gap between #3 and #4 must split sessions cleanly
    assert len(windows) >= 2

    verified = verify_and_filter_events(
        [
            BehaviorEvent(
                message_index=1,
                speaker="Aisha",
                behavior_id="disrespect_contempt_insults",  # Deliberately wrong label to verify guardrail overrides!
                quote="Don't drive if you're feeling sleepy",
                tone="firm concern",
                reason_behind_behavior="Worried about Zara's road safety",
            ),
            BehaviorEvent(
                message_index=4,
                speaker="Zara",
                behavior_id="manip_silent_treatment_punishment",
                quote="ignoring my messages for hours",
                tone="hurt",
                reason_behind_behavior="Expressing distress over delayed replies",
            ),
            BehaviorEvent(
                message_index=5,
                speaker="Aisha",
                behavior_id="accountability_genuine_repair",
                quote="my bad for not texting earlier",
                tone="apologetic",
                reason_behind_behavior="Owning missed reply",
            ),
        ],
        msgs_u1,
    )
    assert verified[0].behavior_id == "support_protective_scolding"

    episodes = build_validated_episodes(verified_events=verified, indexed_messages=msgs_u1)
    assert any(ep["episode_type"] == "protective_concern" for ep in episodes)
    persist_verified_findings(verified_events=verified, analysis_id="ana_1", user_id="user_1", store=store)
    index_episode_embeddings(episodes=episodes, analysis_id="ana_1", user_id="user_1", embedder=svc, store=store)

    # Second user / second analysis private chat
    msgs_u2 = [
        {"index": 1, "ts": "14/05/2025 10:00", "sender": "SecretUser", "text": "Secret private health password message."},
    ]
    index_message_embeddings(indexed_messages=msgs_u2, analysis_id="ana_2", user_id="user_2", embedder=svc, store=store)

    retriever = HybridRetriever(store=store, embedder=svc)
    ret = retriever.retrieve(user_id="user_1", analysis_id="ana_1", query="safety and health driving concern", top_messages=3)

    assert len(ret.messages) >= 1
    assert ret.messages[0]["message_index"] in (1, 3)  # Recall@3 hits protective safety messages
    # Strict isolation: user_2's secret message MUST NOT appear
    assert all("Secret" not in m["message_text"] for m in ret.messages)

    # Cross-user retrieval on ana_2 as user_1 returns empty
    isolated_ret = retriever.retrieve(user_id="user_1", analysis_id="ana_2", query="secret password")
    assert isolated_ret.messages == []

    # Deletion wipes all derived vector data
    deleted = store.delete_analysis_data(user_id="user_1", analysis_id="ana_1")
    assert deleted["message_embeddings"] == 5
    assert store.count_embeddings(user_id="user_1", analysis_id="ana_1")["messages"] == 0


# -------------------------------------------------------------
# 3. MULTILINGUAL PARSER, PROTECTIVE CONCERN & PRECISION/F1 TESTS
# -------------------------------------------------------------
def test_multilingual_formats_and_protective_precision():
    txt_sample = (
        "12/05/2025, 09:10 - Aisha: Assalam o alaikum, parhai aur health ka khayal rakho!\n"
        "Neend puri karo exam se pehle.\n"
        "[12/05/25, 9:15:00 PM] Zara: Jee zaroor, shukriya!\n"
    )
    parsed_txt = P.parse_whatsapp(txt_sample)
    assert len(parsed_txt) == 2
    assert "Neend puri karo" in parsed_txt[0]["text"]

    csv_sample = b'timestamp,sender,message\n"2025-05-12 10:00","Aisha","Please take care of your health"\n"2025-05-12 10:05","Zara","Thank you"'
    parsed_csv = P.parse_csv(csv_sample.decode("utf-8"))
    assert len(parsed_csv) == 2

    # Labeled evaluation cases for protective concern vs real hostility vs martyr non-apology
    eval_cases = [
        ("Please don't do that, I'm worried about your safety.", "support_protective_scolding", True),
        ("I am telling you this because I care about you.", "support_protective_scolding", True),
        ("Don't drive if you're feeling sleepy.", "support_protective_scolding", True),
        ("Please take care of your health.", "support_protective_scolding", True),
        ("You are pathetic and worthless.", "disrespect_contempt_insults", False),
    ]
    tp = fp = fn = 0
    for text, expected_id, expected_protective in eval_cases:
        pred_protective = is_protective_concern(text)
        if expected_protective and pred_protective:
            tp += 1
        elif not expected_protective and pred_protective:
            fp += 1
        elif expected_protective and not pred_protective:
            fn += 1
        assert normalize_behavior_id("disrespect_contempt_insults", text) == expected_id

    precision = tp / max(1, tp + fp)
    recall = tp / max(1, tp + fn)
    f1 = (2 * precision * recall) / max(1e-9, precision + recall)
    assert precision == 1.0
    assert recall == 1.0
    assert f1 == 1.0

    # Conditional/martyr apology must NOT auto-convict from text alone,
    # and MUST reclassify to manip_conditional_apology when context shows blame-shifting or repeated behavior
    non_apology = "Agr mre vja sy khein be kbe be hurt Howa houn to Dil sy mazrat"
    assert is_drama_non_apology(non_apology) is True
    assert normalize_behavior_id("accountability_genuine_repair", non_apology) == "accountability_genuine_repair"
    assert (
        normalize_behavior_id(
            "accountability_genuine_repair",
            non_apology,
            context_after=["Tum har waqt overreact karti ho, sab tumhari galti hai."],
            repeated_offense=True,
        )
        == "manip_conditional_apology"
    )

    tones, behaviors = extract_tones_and_behaviors(
        behavior_id="support_protective_scolding",
        tone="protective / caring",
        quote="Please take care of your health.",
        reason="Care for recipient wellbeing",
    )
    assert "protective" in tones
    assert "emotional_support" in behaviors
    assert classify_episode_type("support_protective_scolding") == "protective_concern"


# -------------------------------------------------------------
# 4. RAG-GROUNDED AI ADVISOR TESTS
# -------------------------------------------------------------
def test_advisor_rag_retrieval_general_vs_chat_and_quote_verification(store):
    fake = FakeGenAIClient(dim=768)
    svc = GeminiEmbeddingService(store=store, client_factory=lambda: fake)

    msgs = [
        {"index": 1, "ts": "12/05/2025 09:00", "sender": "Aisha", "text": "Don't drive if you're feeling sleepy."},
        {"index": 2, "ts": "12/05/2025 09:05", "sender": "Zara", "text": "Okay, I am taking a cab."},
    ]
    index_message_embeddings(indexed_messages=msgs, analysis_id="ana_adv", user_id="u_adv", embedder=svc, store=store)
    index_context_embeddings(indexed_messages=msgs, analysis_id="ana_adv", user_id="u_adv", embedder=svc, store=store)

    def mock_llm(prompt, schema):
        # Intentionally include 1 real quote + 1 fabricated quote to verify validator drops fabrication
        return AdvisorResponse(
            directResponse="Aisha was expressing protective care for your safety.",
            suggestedDraft="Thanks for looking out for me, I grabbed a cab!",
            followUpQuestion="How balanced are our check-ins?",
            alternativeExplanations=["Direct warning motivated by road safety concern."],
            evidenceQuotes=[
                AdvisorEvidence(speaker="Aisha", quote="Don't drive if you're feeling sleepy.", timestamp="12/05/2025 09:00"),
                AdvisorEvidence(speaker="Aisha", quote="I totally fabricated this fake insult", timestamp=""),
            ],
        )

    # 1. Chat-specific question uses vector retrieval & drops fabricated quote
    resp_chat = advisor_svc.consult_advisor(
        AdvisorRequest(
            question="Was Aisha being rude when she told me not to drive?",
            analysis_id="ana_adv",
            user_id="u_adv",
            person_a="Zara",
            person_b="Aisha",
            relationship_type="friends",
            analysis=Report(headline_verdict="Supportive dynamic"),
            conversationHistory=[AdvisorHistoryTurn(role="user", text="Tell me about our tone")],
        ),
        store=store,
        embedder=svc,
        llm_caller=mock_llm,
    )
    assert resp_chat.retrieval_used is True
    assert resp_chat.retrieved_counts["messages"] >= 1
    assert len(resp_chat.evidenceQuotes) == 1
    assert resp_chat.evidenceQuotes[0].quote == "Don't drive if you're feeling sleepy."

    # 2. General relationship question does NOT force vector retrieval
    resp_gen = advisor_svc.consult_advisor(
        AdvisorRequest(
            question="What is healthy boundary setting in general?",
            analysis_id="ana_adv",
            user_id="u_adv",
        ),
        store=store,
        embedder=svc,
        llm_caller=lambda p, s: AdvisorResponse(directResponse="Stating limits clearly without punishment."),
    )
    assert resp_gen.retrieval_used is False


def test_fastapi_endpoints_compatibility_and_user_isolation(tmp_path, monkeypatch):
    from fastapi.testclient import TestClient
    import main as app_main
    from db import reset_vector_store_for_tests

    local_store = LocalSqliteVectorStore(db_path=tmp_path / "api_vectors.db", expected_dim=768)
    reset_vector_store_for_tests(local_store)
    monkeypatch.setattr(app_main, "DATA", tmp_path)
    monkeypatch.setenv("GEMINI_API_KEY", "test-key-present")

    client = TestClient(app_main.app)

    # /api/health & /api/lenses
    r_health = client.get("/api/health")
    assert r_health.status_code == 200
    assert r_health.json()["ok"] is True
    assert r_health.json()["embedding_model"] == "gemini-embedding-001"
    assert client.get("/api/lenses").status_code == 200

    # /api/uploads
    chat_bytes = (
        "12/05/2025, 09:00 - Aisha: Hey!\n"
        "12/05/2025, 09:01 - Zara: Hi!\n"
        "12/05/2025, 09:02 - Aisha: How is exam prep?\n"
        "12/05/2025, 09:03 - Zara: Almost done\n"
        "12/05/2025, 09:04 - Aisha: Eat something healthy!\n"
        "12/05/2025, 09:05 - Zara: Will do\n"
        "12/05/2025, 09:06 - Aisha: Sleep on time\n"
        "12/05/2025, 09:07 - Zara: Okay!\n"
        "12/05/2025, 09:08 - Aisha: Good luck\n"
        "12/05/2025, 09:09 - Zara: Thank you!\n"
    ).encode("utf-8")
    r_up = client.post(
        "/api/uploads",
        files={"file": ("chat.txt", chat_bytes, "text/plain")},
        headers={"X-User-Id": "user_alpha"},
    )
    assert r_up.status_code == 200
    up_id = r_up.json()["upload_id"]

    # Cross-user upload access must be blocked (403)
    r_forbid = client.post(
        "/api/analyses",
        json={"upload_id": up_id, "person_a": "Aisha", "person_b": "Zara", "relationship_type": "friends"},
        headers={"X-User-Id": "user_beta"},
    )
    assert r_forbid.status_code == 403

    # /api/advisor isolation check when analysis belongs to user_alpha
    app_main.save("analyses", [{"id": "ana_priv", "user_id": "user_alpha", "person_a": "Aisha", "person_b": "Zara", "relationship_type": "friends", "created_at": "2026-12-03"}])
    r_adv_forbid = client.post(
        "/api/advisor",
        json={"question": "What happened?", "analysis_id": "ana_priv"},
        headers={"X-User-Id": "user_beta"},
    )
    assert r_adv_forbid.status_code == 403

    reset_vector_store_for_tests(None)


def test_auth_profiles_and_password_rules(tmp_path):
    from fastapi.testclient import TestClient
    import main as app_main
    from db import reset_vector_store_for_tests

    local_store = LocalSqliteVectorStore(db_path=tmp_path / "auth_vectors.db", expected_dim=768)
    reset_vector_store_for_tests(local_store)
    client = TestClient(app_main.app)

    # Weak password must be rejected
    r_weak = client.post("/api/auth/signup", json={"name": "Misbah", "email": "misbah@test.com", "password": "simplepw"})
    assert r_weak.status_code == 400

    # Valid password (8+ chars, number, special char) creates profile
    r_ok = client.post("/api/auth/signup", json={"name": "Misbah", "email": "misbah@test.com", "password": "Pass@1234"})
    assert r_ok.status_code == 200
    assert r_ok.json()["profile"]["email"] == "misbah@test.com"

    # Duplicate email returns 409
    r_dup = client.post("/api/auth/signup", json={"name": "Misbah", "email": "misbah@test.com", "password": "Pass@1234"})
    assert r_dup.status_code == 409

    # Wrong password returns 401
    r_bad_pw = client.post("/api/auth/signin", json={"email": "misbah@test.com", "password": "Wrong@999"})
    assert r_bad_pw.status_code == 401

    # Sign in & profile update
    r_in = client.post("/api/auth/signin", json={"email": "misbah@test.com", "password": "Pass@1234"})
    assert r_in.status_code == 200
    assert r_in.json()["profile"]["name"] == "Misbah"

    r_prof = client.post("/api/profile", json={
        "email": "misbah@test.com",
        "name": "Misbah Yaqoob",
        "bio": "Clear boundaries",
        "user_char": "nova",
        "them_char": "mochi",
    })
    assert r_prof.status_code == 200
    assert r_prof.json()["profile"]["user_char"] == "nova"

    reset_vector_store_for_tests(None)


def test_stepped_durable_job_flow_and_schema_fallback(tmp_path, monkeypatch):
    from fastapi.testclient import TestClient
    import main as app_main
    import ai as ai_engine
    import schemas as sc
    from db import reset_vector_store_for_tests

    local_store = LocalSqliteVectorStore(db_path=tmp_path / "jobs_vectors.db", expected_dim=768)
    reset_vector_store_for_tests(local_store)
    monkeypatch.setattr(app_main, "DATA", tmp_path)
    monkeypatch.setenv("GEMINI_API_KEY", "test-key-present")

    fake_embedder = GeminiEmbeddingService(store=local_store, client_factory=lambda: FakeGenAIClient(dim=768))
    monkeypatch.setattr(ai_engine, "GeminiEmbeddingService", lambda store=None, **kw: fake_embedder)

    class FakeStepGenAIClient(FakeGenAIClient):
        def __init__(self):
            super().__init__(dim=768)
            self.saw_schema_400 = False
            self.recovered_json_fallback = False

        def generate_content(self, *, model: str, contents: str, config=None):
            schema = getattr(config, "response_schema", None)
            if schema is sc.SynthesisCoreOutput:
                self.saw_schema_400 = True
                raise RuntimeError(
                    "400 INVALID_ARGUMENT: The specified schema produces a constraint that has too many states for serving."
                )
            if schema is sc.ChunkBehaviorEvents:
                txt = sc.ChunkBehaviorEvents(events=[], section_summary="Supportive check-in.").model_dump_json()
            else:
                self.recovered_json_fallback = True
                txt = sc.SynthesisCoreOutput(
                    headline_verdict="Grounded supportive dynamic with one clear check-in.",
                    limitations="Sample excerpt only.",
                ).model_dump_json()
            return SimpleNamespace(
                text=txt,
                usage_metadata=SimpleNamespace(prompt_token_count=120, candidates_token_count=45),
            )

    fake_llm_client = FakeStepGenAIClient()
    monkeypatch.setattr(ai_engine, "_client", lambda timeout_sec=42.0: fake_llm_client)

    client = TestClient(app_main.app)
    chat_bytes = (
        "12/05/2025, 09:00 - Aisha: Hey!\n"
        "12/05/2025, 09:01 - Zara: Hi!\n"
        "12/05/2025, 09:02 - Aisha: How is exam prep?\n"
        "12/05/2025, 09:03 - Zara: Almost done\n"
        "12/05/2025, 09:04 - Aisha: Eat something healthy!\n"
        "12/05/2025, 09:05 - Zara: Will do\n"
        "12/05/2025, 09:06 - Aisha: Sleep on time\n"
        "12/05/2025, 09:07 - Zara: Okay!\n"
        "12/05/2025, 09:08 - Aisha: Good luck\n"
        "12/05/2025, 09:09 - Zara: Thank you!\n"
        "12/05/2025, 09:10 - Aisha: Text me once done\n"
        "12/05/2025, 09:11 - Zara: Definitely will\n"
    ).encode("utf-8")

    r_up = client.post(
        "/api/uploads",
        files={"file": ("chat.txt", chat_bytes, "text/plain")},
        headers={"X-User-Id": "user_jobs"},
    )
    assert r_up.status_code == 200
    up_id = r_up.json()["upload_id"]

    job_req = {
        "upload_id": up_id,
        "person_a": "Aisha",
        "person_b": "Zara",
        "relationship_type": "friends",
    }
    r_job = client.post("/api/analyses/jobs", json=job_req, headers={"X-User-Id": "user_jobs"})
    assert r_job.status_code == 200
    job = r_job.json()
    job_id = job["job_id"]
    assert job_id
    assert job["reused"] is False

    # Duplicate request for same upload/participants reuses existing active/completed job
    r_dup = client.post("/api/analyses/jobs", json=job_req, headers={"X-User-Id": "user_jobs"})
    assert r_dup.status_code == 200
    assert r_dup.json()["job_id"] == job_id
    assert r_dup.json()["reused"] is True

    prev_pct = job["percent"]
    steps = 0
    while job["status"] not in ("done", "error", "expired") and steps < 10:
        steps += 1
        r_step = client.post(f"/api/analyses/jobs/{job_id}/step", headers={"X-User-Id": "user_jobs"})
        assert r_step.status_code == 200
        job = r_step.json()
        assert job["percent"] >= prev_pct
        prev_pct = job["percent"]

    assert job["status"] == "done"
    assert job["percent"] == 100
    report_id = job["report_id"]
    assert report_id

    r_prog = client.get(f"/api/progress/{job_id}", headers={"X-User-Id": "user_jobs"})
    assert r_prog.status_code == 200
    assert r_prog.json()["status"] == "done"
    assert r_prog.json()["report_id"] == report_id

    r_detail = client.get(f"/api/analyses/{report_id}", headers={"X-User-Id": "user_jobs"})
    assert r_detail.status_code == 200
    detail = r_detail.json()
    assert detail["id"] == report_id
    assert detail["report"]["headline_verdict"] == "Grounded supportive dynamic with one clear check-in."

    assert fake_llm_client.saw_schema_400 is True
    assert fake_llm_client.recovered_json_fallback is True
    reset_vector_store_for_tests(None)



