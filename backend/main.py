"""FastAPI Application for UnTangle Relationship Intelligence Engine.

Preserves all existing endpoints:
- GET  /api/health
- GET  /api/lenses
- GET  /api/progress/{job_id}
- POST /api/uploads
- POST /api/analyses
- GET  /api/analyses
- GET  /api/analyses/{id}
- DELETE /api/analyses/{id}
- DELETE /api/uploads
- DELETE /api/analyses
- POST /api/advisor
"""

import json
import os
import threading
import uuid
from datetime import datetime, timezone
from pathlib import Path

from dotenv import load_dotenv

load_dotenv("../.env")
load_dotenv()

from fastapi import FastAPI, File, Header, HTTPException, UploadFile
from fastapi.concurrency import run_in_threadpool
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel

import ai
import advisor as advisor_svc
import parser as P
from db import get_last_db_error, get_vector_store, validate_password_strength
from lenses import LENSES
from schemas import AdvisorRequest, AdvisorResponse

def _resolve_data_dir() -> Path:
    if os.getenv("VERCEL") or os.getenv("AWS_LAMBDA_FUNCTION_NAME"):
        p = Path("/tmp/untangle_data")
        p.mkdir(parents=True, exist_ok=True)
        return p
    p = Path(__file__).parent / "data"
    try:
        p.mkdir(parents=True, exist_ok=True)
        return p
    except OSError:
        p = Path("/tmp/untangle_data")
        p.mkdir(parents=True, exist_ok=True)
        return p


DATA = _resolve_data_dir()
LOCK = threading.Lock()

JOB_PROGRESS = {}


def load(n: str):
    f = DATA / f"{n}.json"
    return json.loads(f.read_text("utf-8")) if f.exists() else []


def save(n: str, v):
    with LOCK:
        (DATA / f"{n}.json").write_text(json.dumps(v, ensure_ascii=False), "utf-8")


app = FastAPI(title="UnTangle Relationship Intelligence Engine")
app.add_middleware(CORSMiddleware, allow_origins=["*"], allow_methods=["*"], allow_headers=["*"])

MAX = 10 * 1024 * 1024


class Req(BaseModel):
    upload_id: str
    person_a: str
    person_b: str
    name_a: str | None = None
    name_b: str | None = None
    relationship_type: str = "situationship"
    context_note: str | None = None
    user_id: str | None = None


def _resolve_user_id(body_uid: str | None = None, header_uid: str | None = None) -> str:
    return (body_uid or header_uid or "default_user").strip() or "default_user"


class SignUpReq(BaseModel):
    name: str
    email: str
    password: str
    user_char: str = "sparky"
    them_char: str = "boba"


class SignInReq(BaseModel):
    email: str
    password: str


class ProfileUpdateReq(BaseModel):
    email: str
    name: str
    bio: str = ""
    user_char: str = "sparky"
    them_char: str = "boba"


class PasswordUpdateReq(BaseModel):
    email: str
    current_password: str
    new_password: str


@app.post("/api/auth/signup")
def auth_signup(req: SignUpReq):
    pw_err = validate_password_strength(req.password)
    if pw_err:
        raise HTTPException(400, pw_err)
    res = get_vector_store().sign_up_profile(
        name=req.name,
        email=req.email,
        password=req.password,
        user_char=req.user_char,
        them_char=req.them_char,
    )
    if not res.get("success"):
        raise HTTPException(409, res.get("error", "Sign up failed"))
    return {"ok": True, "profile": res["profile"]}


@app.post("/api/auth/signin")
def auth_signin(req: SignInReq):
    res = get_vector_store().sign_in_profile(email=req.email, password=req.password)
    if not res.get("success"):
        raise HTTPException(401, res.get("error", "Invalid credentials"))
    return {"ok": True, "profile": res["profile"]}


@app.post("/api/profile")
def profile_update(req: ProfileUpdateReq):
    res = get_vector_store().update_profile(
        email=req.email,
        name=req.name,
        bio=req.bio,
        user_char=req.user_char,
        them_char=req.them_char,
    )
    if not res.get("success"):
        raise HTTPException(400, res.get("error", "Profile update failed"))
    return {"ok": True, "profile": res["profile"]}


@app.post("/api/auth/password")
def auth_password(req: PasswordUpdateReq):
    pw_err = validate_password_strength(req.new_password)
    if pw_err:
        raise HTTPException(400, pw_err)
    res = get_vector_store().update_password(
        email=req.email,
        current_password=req.current_password,
        new_password=req.new_password,
    )
    if not res.get("success"):
        raise HTTPException(400, res.get("error", "Password update failed"))
    return {"ok": True}


@app.delete("/api/auth/account")
def auth_delete(email: str, x_user_id: str | None = Header(default=None)):
    uid = _resolve_user_id(header_uid=x_user_id)
    get_vector_store().delete_account(email=email, user_id=uid)
    return {"ok": True}


@app.get("/")
def root():
    return {
        "ok": True,
        "service": "UnTangle Relationship Intelligence Engine",
        "health": "/api/health",
    }


@app.get("/api/health")
def health():
    store = get_vector_store()
    db_configured = bool(os.getenv("DATABASE_URL") or os.getenv("POSTGRES_URL") or os.getenv("NEON_DATABASE_URL"))
    return {
        "ok": True,
        "gemini_key_set": bool(os.getenv("GEMINI_API_KEY")),
        "database_url_set": db_configured,
        "model": ai.MODEL,
        "embedding_model": os.getenv("EMBEDDING_MODEL", "gemini-embedding-001"),
        "embedding_dim": int(os.getenv("EMBEDDING_DIM", "768")),
        "vector_backend": store.backend_name,
        "vector_error": get_last_db_error(),
        "supported_relationship_types": list(LENSES.keys()),
    }


@app.get("/api/lenses")
def get_lenses():
    return LENSES


@app.get("/api/progress/{job_id}")
def get_progress(job_id: str):
    return JOB_PROGRESS.get(job_id, {"status": "idle", "message": "", "percent": 0})


@app.post("/api/uploads")
async def upload(file: UploadFile = File(...), x_user_id: str | None = Header(default=None)):
    if not file.filename.lower().endswith((".txt", ".csv")):
        raise HTTPException(400, "Only .txt (WhatsApp export) or .csv files are supported.")
    raw = await file.read()
    if len(raw) > MAX:
        raise HTTPException(400, "File exceeds 10 MB.")
    try:
        msgs = P.parse(file.filename, raw)
    except ValueError as e:
        raise HTTPException(400, str(e))
    senders = sorted({m["sender"] for m in msgs}, key=lambda s: -sum(m["sender"] == s for m in msgs))
    uid = str(uuid.uuid4())
    user_id = _resolve_user_id(header_uid=x_user_id)
    upload_row = {
        "id": uid,
        "user_id": user_id,
        "filename": file.filename,
        "messages": msgs,
        "participants": senders,
    }
    get_vector_store().save_upload(upload_row)
    return {"upload_id": uid, "participants": senders, "count": len(msgs), "preview": msgs[:30]}


@app.post("/api/analyses")
async def analyze(r: Req, x_user_id: str | None = Header(default=None)):
    if not os.getenv("GEMINI_API_KEY"):
        raise HTTPException(500, "GEMINI_API_KEY is not set. Add it to backend/.env or Vercel Environment Variables.")
    user_id = _resolve_user_id(r.user_id, x_user_id)
    store = get_vector_store()
    up = store.get_upload(r.upload_id)
    if not up:
        raise HTTPException(404, "Upload not found (it may have been deleted).")
    if up.get("user_id") and up["user_id"] != user_id and up["user_id"] != "default_user":
        raise HTTPException(403, "Access denied for this upload.")
    if r.person_a == r.person_b:
        raise HTTPException(400, "Choose two different participants.")

    na, nb = r.name_a or r.person_a, r.name_b or r.person_b
    msgs = [
        {**m, "sender": na if m["sender"] == r.person_a else nb}
        for m in up["messages"]
        if m["sender"] in (r.person_a, r.person_b)
    ]
    if len(msgs) < 10:
        raise HTTPException(400, "Selected participants have fewer than 10 messages between them.")

    job_id = str(uuid.uuid4())
    JOB_PROGRESS[job_id] = {"status": "running", "message": "Starting hybrid analysis...", "percent": 5}

    def update_prog(msg: str, pct: int):
        JOB_PROGRESS[job_id] = {"status": "running", "message": msg, "percent": pct}

    try:
        rep = await run_in_threadpool(
            ai.analyze,
            msgs,
            na,
            nb,
            r.relationship_type,
            update_prog,
            analysis_id=job_id,
            user_id=user_id,
            context_note=r.context_note or "",
        )
        JOB_PROGRESS[job_id] = {"status": "done", "message": "Done", "percent": 100}
    except Exception as e:
        JOB_PROGRESS[job_id] = {"status": "error", "message": str(e), "percent": 0}
        raise HTTPException(502, f"AI analysis failed: {e}")

    row = {
        "id": job_id,
        "user_id": user_id,
        "person_a": na,
        "person_b": nb,
        "relationship_type": r.relationship_type,
        "created_at": datetime.now(timezone.utc).isoformat(),
        "report": rep.model_dump(),
    }
    store.save_analysis_report(row)
    return row


class StreamAnalyzeReq(BaseModel):
    chatText: str
    lens: str = "situationship"
    personAName: str | None = None
    context: str | dict | None = None
    user_id: str | None = None


@app.post("/api/analyze")
async def analyze_stream_compat(r: StreamAnalyzeReq, x_user_id: str | None = Header(default=None)):
    """Compatibility endpoint accepting raw chatText (also supports Android/web clients)."""
    if not os.getenv("GEMINI_API_KEY"):
        raise HTTPException(500, "GEMINI_API_KEY is not set.")
    user_id = _resolve_user_id(r.user_id, x_user_id)
    msgs = P.parse("chat.txt", r.chatText.encode("utf-8"))
    senders = sorted({m["sender"] for m in msgs}, key=lambda s: -sum(m["sender"] == s for m in msgs))
    if len(senders) < 2:
        raise HTTPException(400, "Need at least two distinct participants.")
    person_a = r.personAName if r.personAName in senders else senders[0]
    person_b = next((s for s in senders if s != person_a), senders[1])
    ctx_note = r.context if isinstance(r.context, str) else json.dumps(r.context or {})
    job_id = str(uuid.uuid4())
    rep = await run_in_threadpool(
        ai.analyze,
        msgs,
        person_a,
        person_b,
        r.lens,
        None,
        analysis_id=job_id,
        user_id=user_id,
        context_note=ctx_note,
    )
    row = {
        "id": job_id,
        "user_id": user_id,
        "person_a": person_a,
        "person_b": person_b,
        "relationship_type": r.lens,
        "created_at": datetime.now(timezone.utc).isoformat(),
        "report": rep.model_dump(),
    }
    get_vector_store().save_analysis_report(row)
    return row


@app.post("/api/advisor", response_model=AdvisorResponse)
async def advisor_endpoint(req: AdvisorRequest, x_user_id: str | None = Header(default=None)):
    if not os.getenv("GEMINI_API_KEY"):
        raise HTTPException(500, "GEMINI_API_KEY is not set.")
    uid = _resolve_user_id(req.user_id, x_user_id)
    store = get_vector_store()

    # Enforce analysis ownership before retrieving any vectors
    if req.analysis_id:
        existing = store.get_analysis_report(req.analysis_id) or next(
            (x for x in load("analyses") if x["id"] == req.analysis_id), None
        )
        if existing and existing.get("user_id", "default_user") != uid and existing.get("user_id", "default_user") != "default_user":
            raise HTTPException(403, "Cross-user analysis access denied.")

    scoped_req = req.model_copy(update={"user_id": uid})
    resp = await run_in_threadpool(advisor_svc.consult_advisor, scoped_req)
    if req.analysis_id:
        try:
            store.save_advisor_turn(req.analysis_id, uid, req.question, resp.model_dump())
        except Exception:
            pass
    return resp


@app.get("/api/analyses")
def history(q: str = "", x_user_id: str | None = Header(default=None)):
    uid = _resolve_user_id(header_uid=x_user_id)
    return get_vector_store().list_analysis_reports(uid, q=q)


@app.get("/api/analyses/{id}")
def get(id: str, x_user_id: str | None = Header(default=None)):
    uid = _resolve_user_id(header_uid=x_user_id)
    r = get_vector_store().get_analysis_report(id)
    if not r:
        raise HTTPException(404, "Not found")
    if r.get("user_id", "default_user") != uid and r.get("user_id", "default_user") != "default_user":
        raise HTTPException(403, "Access denied")
    return r


@app.delete("/api/analyses/{id}")
def delete(id: str, x_user_id: str | None = Header(default=None)):
    uid = _resolve_user_id(header_uid=x_user_id)
    store = get_vector_store()
    existing = store.get_analysis_report(id)
    if existing and existing.get("user_id", "default_user") != uid and existing.get("user_id", "default_user") != "default_user":
        raise HTTPException(403, "Access denied")
    store.delete_analysis_data(user_id=uid, analysis_id=id)
    return {"ok": True}


@app.delete("/api/uploads")
def del_uploads(x_user_id: str | None = Header(default=None)):
    uid = _resolve_user_id(header_uid=x_user_id)
    get_vector_store().clear_uploads(uid)
    return {"ok": True}


@app.delete("/api/analyses")
def del_all(x_user_id: str | None = Header(default=None)):
    uid = _resolve_user_id(header_uid=x_user_id)
    get_vector_store().clear_all_user_data(uid)
    return {"ok": True}
