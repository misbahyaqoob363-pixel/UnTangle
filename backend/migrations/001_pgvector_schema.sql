-- UnTangle Neon PostgreSQL + pgvector Migration 001
-- Idempotent, migration-safe schema for 3-level embeddings, verified findings, and RAG isolation.

CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE IF NOT EXISTS schema_migrations (
    version TEXT PRIMARY KEY,
    description TEXT NOT NULL,
    applied_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Preserve existing Neon application tables (compatible with tangle_repo/core/neonService.js)
CREATE TABLE IF NOT EXISTS profiles (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name TEXT NOT NULL,
    email TEXT UNIQUE NOT NULL,
    password_hash TEXT NOT NULL,
    bio TEXT DEFAULT '',
    role TEXT DEFAULT 'TANGLE Member',
    user_char TEXT DEFAULT 'sparky',
    them_char TEXT DEFAULT 'boba',
    created_at TIMESTAMPTZ DEFAULT NOW(),
    updated_at TIMESTAMPTZ DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS analysis_reports (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id TEXT NOT NULL DEFAULT 'default_user',
    session_id TEXT,
    title TEXT,
    lens_id TEXT,
    health_score NUMERIC,
    person_a_name TEXT,
    person_b_name TEXT,
    participants JSONB DEFAULT '[]'::jsonb,
    executive_summary JSONB DEFAULT '{}'::jsonb,
    behavioral_markers JSONB DEFAULT '{}'::jsonb,
    participant_comparison JSONB DEFAULT '{}'::jsonb,
    timeline_events JSONB DEFAULT '[]'::jsonb,
    full_report JSONB DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS advisor_messages (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    conversation_id TEXT NOT NULL,
    user_id TEXT NOT NULL DEFAULT 'default_user',
    sender TEXT NOT NULL,
    content TEXT NOT NULL,
    metadata JSONB DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ DEFAULT NOW()
);

-- Embedding model registry & version compatibility tracking
CREATE TABLE IF NOT EXISTS embedding_models (
    model_key TEXT PRIMARY KEY,
    model_name TEXT NOT NULL,
    dimension INT NOT NULL,
    embedding_version TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Content-hash embedding cache to avoid regenerating unchanged messages/windows
CREATE TABLE IF NOT EXISTS embedding_cache (
    content_hash TEXT NOT NULL,
    model_name TEXT NOT NULL,
    dimension INT NOT NULL,
    embedding_version TEXT NOT NULL,
    task_type TEXT NOT NULL DEFAULT 'RETRIEVAL_DOCUMENT',
    embedding vector(768) NOT NULL,
    token_estimate INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (content_hash, model_name, dimension, embedding_version, task_type)
);

-- Level A: Message-level embeddings
CREATE TABLE IF NOT EXISTS message_embeddings (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    analysis_id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    message_id TEXT NOT NULL,
    message_index INT NOT NULL,
    sender_id TEXT NOT NULL,
    message_ts TEXT NOT NULL DEFAULT '',
    message_text TEXT NOT NULL,
    content_hash TEXT NOT NULL,
    tsv tsvector GENERATED ALWAYS AS (to_tsvector('simple', coalesce(message_text, ''))) STORED,
    embedding vector(768) NOT NULL,
    embedding_model TEXT NOT NULL,
    embedding_dim INT NOT NULL,
    embedding_version TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (analysis_id, user_id, message_index, embedding_model, embedding_dim, embedding_version)
);

-- Level B: Context-level embeddings (overlapping conversational segments)
CREATE TABLE IF NOT EXISTS context_embeddings (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    analysis_id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    window_id TEXT NOT NULL,
    start_index INT NOT NULL,
    end_index INT NOT NULL,
    speakers JSONB NOT NULL DEFAULT '[]'::jsonb,
    source_message_ids JSONB NOT NULL DEFAULT '[]'::jsonb,
    start_ts TEXT NOT NULL DEFAULT '',
    end_ts TEXT NOT NULL DEFAULT '',
    context_text TEXT NOT NULL,
    content_hash TEXT NOT NULL,
    tsv tsvector GENERATED ALWAYS AS (to_tsvector('simple', coalesce(context_text, ''))) STORED,
    embedding vector(768) NOT NULL,
    embedding_model TEXT NOT NULL,
    embedding_dim INT NOT NULL,
    embedding_version TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (analysis_id, user_id, window_id, embedding_model, embedding_dim, embedding_version)
);

-- Level C: Behavioral episode embeddings (validated interaction episodes)
CREATE TABLE IF NOT EXISTS episode_embeddings (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    analysis_id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    episode_id TEXT NOT NULL,
    episode_type TEXT NOT NULL,
    summary TEXT NOT NULL,
    tones JSONB NOT NULL DEFAULT '[]'::jsonb,
    behaviors JSONB NOT NULL DEFAULT '[]'::jsonb,
    confidence DOUBLE PRECISION NOT NULL DEFAULT 0.5,
    severity TEXT NOT NULL DEFAULT 'low',
    source_message_indices JSONB NOT NULL DEFAULT '[]'::jsonb,
    timestamps JSONB NOT NULL DEFAULT '[]'::jsonb,
    alternative_explanation TEXT NOT NULL DEFAULT '',
    content_hash TEXT NOT NULL,
    tsv tsvector GENERATED ALWAYS AS (to_tsvector('simple', coalesce(summary, '') || ' ' || coalesce(episode_type, ''))) STORED,
    embedding vector(768) NOT NULL,
    embedding_model TEXT NOT NULL,
    embedding_dim INT NOT NULL,
    embedding_version TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (analysis_id, user_id, episode_id, embedding_model, embedding_dim, embedding_version)
);

-- Verified behavioral findings linked to canonical evidence
CREATE TABLE IF NOT EXISTS verified_findings (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    analysis_id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    finding_id TEXT NOT NULL,
    speaker TEXT NOT NULL,
    tones JSONB NOT NULL DEFAULT '[]'::jsonb,
    behaviors JSONB NOT NULL DEFAULT '[]'::jsonb,
    classification_id TEXT NOT NULL,
    classification_label TEXT NOT NULL,
    severity TEXT NOT NULL DEFAULT 'none',
    confidence DOUBLE PRECISION NOT NULL DEFAULT 0.5,
    quote TEXT NOT NULL,
    message_index INT NOT NULL,
    message_ts TEXT NOT NULL DEFAULT '',
    reason_behind_behavior TEXT NOT NULL DEFAULT '',
    innocent_alternative TEXT NOT NULL DEFAULT '',
    is_protective BOOLEAN NOT NULL DEFAULT FALSE,
    verified BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (analysis_id, user_id, finding_id)
);

-- Usage & cost monitoring log
CREATE TABLE IF NOT EXISTS embedding_usage_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    analysis_id TEXT,
    user_id TEXT,
    operation TEXT NOT NULL,
    model_name TEXT NOT NULL,
    item_count INT NOT NULL DEFAULT 0,
    cache_hits INT NOT NULL DEFAULT 0,
    token_estimate INT NOT NULL DEFAULT 0,
    latency_ms DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Metadata isolation & lookup indexes
CREATE INDEX IF NOT EXISTS idx_msg_emb_scope ON message_embeddings (user_id, analysis_id, message_index);
CREATE INDEX IF NOT EXISTS idx_msg_emb_sender ON message_embeddings (user_id, analysis_id, sender_id);
CREATE INDEX IF NOT EXISTS idx_ctx_emb_scope ON context_embeddings (user_id, analysis_id, start_index, end_index);
CREATE INDEX IF NOT EXISTS idx_ep_emb_scope ON episode_embeddings (user_id, analysis_id, episode_type);
CREATE INDEX IF NOT EXISTS idx_findings_scope ON verified_findings (user_id, analysis_id, classification_id);
CREATE INDEX IF NOT EXISTS idx_reports_user ON analysis_reports (user_id, created_at DESC);

-- Full-text GIN indexes for hybrid search
CREATE INDEX IF NOT EXISTS idx_msg_emb_tsv ON message_embeddings USING GIN (tsv);
CREATE INDEX IF NOT EXISTS idx_ctx_emb_tsv ON context_embeddings USING GIN (tsv);
CREATE INDEX IF NOT EXISTS idx_ep_emb_tsv ON episode_embeddings USING GIN (tsv);

-- HNSW cosine indexes: ideal for incremental per-analysis growth without retraining centroids
CREATE INDEX IF NOT EXISTS idx_msg_emb_hnsw ON message_embeddings USING hnsw (embedding vector_cosine_ops) WITH (m = 16, ef_construction = 64);
CREATE INDEX IF NOT EXISTS idx_ctx_emb_hnsw ON context_embeddings USING hnsw (embedding vector_cosine_ops) WITH (m = 16, ef_construction = 64);
CREATE INDEX IF NOT EXISTS idx_ep_emb_hnsw ON episode_embeddings USING hnsw (embedding vector_cosine_ops) WITH (m = 16, ef_construction = 64);

-- Ephemeral/serverless-safe uploaded chat transcript storage
CREATE TABLE IF NOT EXISTS chat_uploads (
    id UUID PRIMARY KEY,
    user_id TEXT NOT NULL DEFAULT 'default_user',
    filename TEXT NOT NULL DEFAULT '',
    participants JSONB NOT NULL DEFAULT '[]'::jsonb,
    messages JSONB NOT NULL DEFAULT '[]'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_chat_uploads_user ON chat_uploads (user_id, created_at DESC);

-- Durable persistent analysis job state machine (serverless-safe stepped execution)
CREATE TABLE IF NOT EXISTS analysis_jobs (
    id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL DEFAULT 'default_user',
    upload_id TEXT NOT NULL,
    person_a TEXT NOT NULL,
    person_b TEXT NOT NULL,
    name_a TEXT NOT NULL DEFAULT '',
    name_b TEXT NOT NULL DEFAULT '',
    relationship_type TEXT NOT NULL DEFAULT 'situationship',
    context_note TEXT NOT NULL DEFAULT '',
    status TEXT NOT NULL DEFAULT 'queued',
    stage TEXT NOT NULL DEFAULT 'queued',
    percent INT NOT NULL DEFAULT 5,
    message TEXT NOT NULL DEFAULT 'Queued for analysis...',
    total_messages INT NOT NULL DEFAULT 0,
    total_batches INT NOT NULL DEFAULT 0,
    completed_batches INT NOT NULL DEFAULT 0,
    retry_count INT NOT NULL DEFAULT 0,
    state_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    diagnostics_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    report_id TEXT NOT NULL DEFAULT '',
    error_detail TEXT NOT NULL DEFAULT '',
    lease_until TIMESTAMPTZ,
    expires_at TIMESTAMPTZ NOT NULL DEFAULT (NOW() + INTERVAL '30 minutes'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_analysis_jobs_lookup ON analysis_jobs (user_id, upload_id, status, created_at DESC);

INSERT INTO schema_migrations (version, description)
VALUES ('001_pgvector_schema', 'Initial pgvector 3-level embeddings, verified findings, and hybrid search indexes')
ON CONFLICT (version) DO NOTHING;
