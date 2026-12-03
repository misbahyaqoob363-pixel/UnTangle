# UnTangle

Native **Kotlin + Jetpack Compose** Android application + **API-only Python FastAPI & Neon PostgreSQL (`pgvector`)** backend for context-aware relationship & WhatsApp conversation analysis.

## Repository Structure

- `app/` — Native Android app (Kotlin, Jetpack Compose, Hilt, Room SQLite, Retrofit/OkHttp, Material3, A4 PDF report export, on-device 3-level vector RAG + 57 Domain A–H flags & protective-concern guardrails).
- `backend/` — API-only FastAPI backend (Gemini reasoning + `gemini-embedding-001` 3-level embeddings + Neon PostgreSQL `pgvector` tables: `chat_uploads`, `analysis_reports`, `advisor_messages`, `message_embeddings`, `context_embeddings`, `episode_embeddings`, `verified_findings`). Zero web frontend.

## Deploying `backend/` (Vercel / Render / Railway)

1. Connect this GitHub repository to your hosting provider (Vercel, Render, or Railway).
2. Set the **Root Directory** to `backend`.
3. Add **Environment Variables** in your hosting dashboard (never commit `.env` or secrets to Git or inside the Android APK):
   - `GEMINI_API_KEY` — Your Gemini API key
   - `DATABASE_URL` — Your Neon PostgreSQL connection string (`postgresql://...?sslmode=require`)
   - `GEMINI_MODEL` — e.g. `gemini-3.8-flash`
   - `EMBEDDING_MODEL` — `gemini-embedding-001`
   - `EMBEDDING_DIM` — `768`
4. Start command (for Render/Railway): `uvicorn main:app --host 0.0.0.0 --port $PORT` (Vercel automatically uses `backend/vercel.json` + `backend/api/index.py`).
5. Copy your deployed HTTPS URL and enter it in **UnTangle Android → Settings → Server URL** (or update `DEFAULT_API_URL` in `UserPreferencesRepository.kt`).

## Running Android Builds & Tests Locally

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
```
