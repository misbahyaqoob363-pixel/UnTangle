# UnTangle — Vector Embeddings & Hybrid Semantic Relationship Intelligence

## Architecture Overview
- **Embedding Model**: `gemini-embedding-001` (configurable via `EMBEDDING_MODEL`, `EMBEDDING_DIM=768`, `EMBEDDING_VERSION=v1`, `EMBEDDING_BATCH_SIZE=32`). Supports Matryoshka dimensionality reduction with explicit L2 normalization and `task_type` specialization (`RETRIEVAL_DOCUMENT`, `RETRIEVAL_QUERY`). Also supports `gemini-embedding-2` with `Content`-wrapped per-item batching.
- **Database**: Neon PostgreSQL + `pgvector` (`migrations/001_pgvector_schema.sql`, `db.py`) with `psycopg_pool` connection pooling, `HNSW` cosine similarity indexes (`m=16, ef_construction=64`), `GIN` full-text indexes (`to_tsvector('simple', ...)`), and strict `(user_id, analysis_id)` isolation. Falls back cleanly to `LocalSqliteVectorStore` when `DATABASE_URL` is unset.
- **3-Level Embeddings (`vector_pipeline.py`)**:
  - **Level A (`message_embeddings`)**: Individual messages with stable IDs, sender attribution, timestamp, and content hash.
  - **Level B (`context_embeddings`)**: Overlapping conversational windows (`window_size=6`, `overlap=2`) split automatically across `>=4h` session gaps.
  - **Level C (`episode_embeddings`)**: Validated interaction episodes generated strictly from verified behavioral events (never from raw similarity alone).
- **Hybrid Retrieval (`retrieval.py`)**: Combines vector cosine similarity, FTS lexical score, behavioral episode hints, speaker/index filters, and verified-evidence confidence reranking with TTL caching.
- **AI Advisor RAG (`advisor.py`)**: Routes general conceptual questions without forcing retrieval, runs scoped hybrid retrieval for chat-grounded questions, and validates every cited quote against canonical transcripts before returning `AdvisorResponse`.
- **Android Integration (`c:\Users\misba\Desktop\untangle`)**: Sends `X-User-Id` isolation headers via `AppModule`, supports both FastAPI (`/api/health`, `/api/uploads`, `/api/analyses`, `/api/advisor`) and Vercel stream endpoints, preserves all existing Compose screens & PDF export, and mirrors the protective-concern & martyr non-apology guardrails in `BehaviorTaxonomy.kt`.
