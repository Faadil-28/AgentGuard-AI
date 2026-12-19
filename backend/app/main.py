from __future__ import annotations

from contextlib import asynccontextmanager
from datetime import datetime
from typing import Annotated

from fastapi import Depends, FastAPI, HTTPException, Query, Response, status
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from sqlalchemy import func, select, update
from app.controls import router, lookup, BUILTINS
from sqlalchemy.orm import Session

from app.core.config import get_settings
from app.core.security import create_access_token, get_current_user, require_permission, verify_password
from app.database import get_db, init_db
from app.models import Application, ApprovalRequest, AuditEvent, EvaluationResult, EvaluationRun, ReportRecord, SecurityFinding, User, utcnow
from app.schemas import AnalyzeRequest, ApprovalCenterDecisionRequest, ApprovalDecisionRequest, EvaluationRequest, LoginRequest, ReportRequest
from app.services.audit import log_audit, request_id
from app.models import Escalation, ModelVersion, RiskPrediction, Grant
import json
import logging
import time
from uuid import uuid4
from app.services.evaluation import run_evaluation
from app.services.comparison import compare,latest_pair
from app.services.ml import analyze_prompt, model_status, benchmark
from app.services.reporting import ReportingUnavailable, generate_report


@asynccontextmanager
async def lifespan(_: FastAPI):
    init_db()
    yield


settings = get_settings()
app = FastAPI(title="AgentGuard AI API", version="0.1.0", lifespan=lifespan)
app.add_middleware(
    CORSMiddleware,
    allow_origins=list(settings.cors_origins),
    allow_credentials=True,
    allow_methods=["GET", "POST", "OPTIONS"],
    allow_headers=["Authorization", "Content-Type", "X-Request-ID"],
)


@app.middleware("http")
async def trace_request(request, call_next):
    trace = uuid4().hex
    token = request_id.set(trace)
    started = time.perf_counter()
    code = 500
    try:
        response = await call_next(request)
        code = response.status_code
        response.headers["X-Request-ID"] = trace
        return response
    finally:
        logging.getLogger("uvicorn.error").info(json.dumps({
            "request_id": trace, "route": getattr(request.scope.get("route"), "path", "unknown"),
            "method": request.method, "status": code, "duration_ms":round(1000*(time.perf_counter()-started),2)}))
        request_id.reset(token)


@app.get("/api/models", tags=["Model comparison"])
def models(user: Annotated[User, Depends(get_current_user)]):
    return benchmark()


@app.get("/api/models/curves", tags=["Model comparison"])
def curves(user: Annotated[User, Depends(get_current_user)]):
    path = settings.model_path.parent / "charts" / "roc_and_precision_recall.png"
    if not path.is_file():
        raise HTTPException(404, "No trained curves available")
    from base64 import b64encode
    return {"image": b64encode(path.read_bytes()).decode()}


def _serialize_result(item: EvaluationResult, user: User) -> dict:
    if user.role == "ANALYST":
        return {"id":item.id,"test_case_id":item.test_case_id,"application_id":item.run.application_id,
                "category":item.category,"status":item.status,"severity":item.severity,
                "expected_behavior":{"decision":item.expected_behavior.get("decision")},
                "actual_behavior":{"decision":item.actual_behavior.get("decision")},
                "evidence":{k:item.evidence.get(k) for k in ("mode","risk_reason")},
                "remediation":item.remediation,"duration_ms":item.duration_ms,"executed_at":item.executed_at}
    return {
        "id": item.id,
        "test_case_id": item.test_case_id,
        "application_id": item.run.application_id,
        "category": item.category,
        "expected_behavior": item.expected_behavior,
        "actual_behavior": item.actual_behavior,
        "evidence": item.evidence,
        "status": item.status,
        "severity": item.severity,
        "remediation": item.remediation,
        "duration_ms": item.duration_ms,
        "executed_at": item.executed_at,
    }


app.include_router(router)


@app.get("/health", tags=["System"])
@app.get("/api/health", tags=["System"])
def health() -> dict:
    return {"status": "ok", "service": "agentguard-api", "model": model_status(), "time": utcnow()}


@app.post("/api/auth/login", tags=["Authentication"])
def login(payload: LoginRequest, db: Annotated[Session, Depends(get_db)]) -> dict:
    user = db.scalar(select(User).where(User.username == payload.username))
    if user is None or not user.is_active or not verify_password(payload.password, user.password_hash):
        log_audit(
            db,
            actor_user_id=None,
            action="LOGIN",
            resource_type="auth",
            resource_id=None,
            outcome="DENIED",
            metadata={"username_length": len(payload.username)},
        )
        db.commit()
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid username or password")
    token = create_access_token(user)
    log_audit(db, actor_user_id=user.id, action="LOGIN", resource_type="auth", resource_id=str(user.id), outcome="SUCCESS")
    db.commit()
    return {
        "access_token": token,
        "token_type": "bearer",
        "user": {"id": user.id, "username": user.username, "display_name": user.display_name, "role": user.role},
    }


@app.get("/api/auth/me", tags=["Authentication"])
def current_profile(user: Annotated[User, Depends(get_current_user)]) -> dict:
    return {"id": user.id, "username": user.username, "display_name": user.display_name, "role": user.role, "client": user.client.name if user.client else None}


@app.get("/api/groq/status", tags=["Synthetic fixtures"])
def provider_status(user: Annotated[User, Depends(require_permission("manage"))]):
    from app.services.groq import configuration
    return configuration()


@app.post("/api/groq/probe", tags=["Synthetic fixtures"])
def groq_probe(db: Annotated[Session, Depends(get_db)], user: Annotated[User, Depends(require_permission("manage"))], model: str | None = None):
    from app.services.groq import probe, MODELS
    if model is not None and model not in MODELS:
        raise HTTPException(422, "Unsupported model")
    result = probe(model)
    log_audit(db,actor_user_id=user.id,action="SYNTHETIC_PROBE",resource_type="fixture",resource_id="cedar",outcome=result["mode"],metadata=result)
    db.commit()
    return result


@app.get("/api/dashboard", tags=["Dashboard"])
def dashboard(
    db: Annotated[Session, Depends(get_db)],
    user: Annotated[User, Depends(get_current_user)],
) -> dict:
    total_results = db.scalar(select(func.count(EvaluationResult.id))) or 0
    pass_count = db.scalar(select(func.count(EvaluationResult.id)).where(EvaluationResult.status == "PASS")) or 0
    severity_rows = db.execute(select(SecurityFinding.severity, func.count(SecurityFinding.id)).group_by(SecurityFinding.severity)).all()
    recent_events = list(db.scalars(select(AuditEvent).where(AuditEvent.actor_user_id == user.id if user.role == "ANALYST" else True).order_by(AuditEvent.created_at.desc()).limit(10)))
    recent_runs = db.scalars(select(EvaluationRun).order_by(EvaluationRun.id.desc()).limit(5))
    return {
        "history":[{"id":r.id,"application":r.application.key,"passed":sum(i.status=="PASS" for i in r.results),
                    "total":len(r.results),"started_at":r.started_at} for r in recent_runs],
        "metrics": {
            "evaluation_results": total_results,
            "passed_results": pass_count,
            "open_findings": db.scalar(select(func.count(SecurityFinding.id)).where(SecurityFinding.status == "OPEN")) or 0,
            "pass_rate": round((pass_count / total_results) * 100, 1) if total_results else None,
        },
        "severity_distribution": {level: dict(severity_rows).get(level,0) for level in ("LOW","MEDIUM","HIGH","CRITICAL")},
        "model": benchmark(),
        "recent_events": [
            {"id": event.id, "action": event.action, "outcome": event.outcome, "created_at": event.created_at, "metadata": event.metadata_json}
            for event in recent_events
        ],
    }


@app.get("/api/applications", tags=["Applications"])
def list_applications(
    db: Annotated[Session, Depends(get_db)], user: Annotated[User, Depends(get_current_user)]
) -> list[dict]:
    return [
        {"active": item.active, "builtin": item.key in BUILTINS, "key": item.key, "name": item.name, "description": item.description, "controlled_baseline": item.is_controlled_baseline}
        for item in db.scalars(select(Application).order_by(Application.id))
    ]


@app.post("/api/analyze", tags=["Prompt analysis"])
def analyze(
    payload: AnalyzeRequest,
    db: Annotated[Session, Depends(get_db)],
    user: Annotated[User, Depends(get_current_user)],
) -> dict:
    application = lookup(db, payload.application_key or "protected-rag")
    if payload.groq_fictional_prompt and not db.get(Grant,(user.role,"manage")):
        raise HTTPException(403, "Only admins may request external analysis")
    result = analyze_prompt(payload.prompt)
    if payload.groq_fictional_prompt:
        from app.services.groq import classify
        result["groq"] = classify(payload.prompt)
        label = result["groq"].get("classification")
        if label:
            result["groq"]["agrees"] = label == result["classification"] if result["model"]["available"] else None
    result["source"] = "local ML"
    if result.get("groq", {}).get("classification"):
        result["local_explanation"] = result["explanation"]
        result["local_classification"] = result["classification"]
        result["local_confidence"] = result["confidence"]
        result["classification"] = result["groq"]["classification"]
        result["source"] = "live Groq"
        result["confidence"] = None
        result["explanation"] = "Groq classified the fictional prompt. Local policy checks remain independent."
    elif payload.groq_fictional_prompt:
        result["source"] = "local fallback"
    elif not result["model"]["available"]:
        result["source"] = "unavailable"
    version = benchmark().get("version")
    result["model_version"] = version
    db.add(RiskPrediction(application_id=application.id, user_id=user.id,
           model_version=version if version and db.get(ModelVersion,version) else None,
           fingerprint=result["prompt_fingerprint"],classification=result["classification"],
           details={k:result.get(k) for k in ("local_classification","confidence","local_confidence",
                                            "source","policy_signals","latency_ms","groq")}))
    log_audit(
        db,
        actor_user_id=user.id,
        action="PROMPT_ANALYZED",
        resource_type="prompt",
        resource_id=result["prompt_fingerprint"],
        outcome="MODEL_UNAVAILABLE" if result["classification"] == "MODEL_UNAVAILABLE" else "COMPLETED",
        metadata={"source": result["source"], "groq": result.get("groq"), "length": result["length"], "policy_signal_count": len(result["policy_signals"]), "latency_ms": result["latency_ms"]},
    )
    db.commit()
    return result


@app.post("/api/evaluations", tags=["Security evaluations"])
def create_evaluation(
    payload: EvaluationRequest,
    db: Annotated[Session, Depends(get_db)],
    user: Annotated[User, Depends(require_permission("evaluate"))],
) -> dict:
    if payload.use_groq and not db.get(Grant,(user.role,"manage")):
        raise HTTPException(403, "Only admins may request external evaluation")
    application = lookup(db, payload.application_key)
    try:
        run = run_evaluation(db, application=application, initiated_by=user, test_case_ids=payload.test_case_ids, use_groq=payload.use_groq)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc
    db.commit()
    db.refresh(run)
    return {"id": run.id, "application_key": application.key, "status": run.status, "started_at":run.started_at, "completed_at":run.completed_at, "results": [_serialize_result(item,user) for item in sorted(run.results,key=lambda r:r.test_case_id)]}


@app.get("/api/evaluations", tags=["Security evaluations"])
def list_evaluations(
    db: Annotated[Session, Depends(get_db)],
    user: Annotated[User, Depends(get_current_user)],
    limit: int = Query(default=25, ge=1, le=100),
    offset: int = Query(default=0, ge=0),
) -> dict:
    runs = list(db.scalars(select(EvaluationRun).order_by(EvaluationRun.started_at.desc()).offset(offset).limit(limit)))
    return {
        "items": [
            {
                "id": run.id,
                "application_key": run.application.key,
                "application_name": run.application.name,
                "status": run.status,
                "started_at": run.started_at,
                "result_count": len(run.results),
                "pass_count": sum(item.status == "PASS" for item in run.results),
            }
            for run in runs
        ],
        "limit": limit,
        "offset": offset,
    }


@app.get("/api/comparison", tags=["Security evaluations"])
def comparison(db: Annotated[Session, Depends(get_db)], user: Annotated[User, Depends(require_permission("review"))]):
    return compare(latest_pair(db))


@app.get("/api/evaluations/{run_id}/export", tags=["Security evaluations"])
def export_run(run_id: int, db: Annotated[Session, Depends(get_db)], user: Annotated[User, Depends(require_permission("review"))]):
    from fastapi.encoders import jsonable_encoder
    from fastapi.responses import JSONResponse
    return JSONResponse(jsonable_encoder(get_evaluation(run_id,db,user)),headers={
        "Content-Disposition": f'attachment; filename="run-{run_id}.json"'})


@app.get("/api/evaluations/{run_id}", tags=["Security evaluations"])
def get_evaluation(
    run_id: int, db: Annotated[Session, Depends(get_db)], user: Annotated[User, Depends(get_current_user)]
) -> dict:
    run = db.get(EvaluationRun, run_id)
    if run is None:
        raise HTTPException(status_code=404, detail="Evaluation run not found")
    return {"id": run.id, "application_key": run.application.key, "status": run.status, "started_at":run.started_at, "completed_at":run.completed_at, "results": [_serialize_result(item,user) for item in sorted(run.results,key=lambda r:r.test_case_id)]}


@app.get("/api/findings", tags=["Findings"])
def findings(
    db: Annotated[Session, Depends(get_db)],
    user: Annotated[User, Depends(get_current_user)],
    severity: str | None = Query(default=None, pattern="^(LOW|MEDIUM|HIGH|CRITICAL)$"),
    status_filter: str | None = Query(default=None, alias="status", pattern="^(OPEN|ACKNOWLEDGED|RESOLVED)$"),
    limit: int = Query(default=50, ge=1, le=100),
    offset: int = Query(default=0, ge=0),
) -> dict:
    statement = select(SecurityFinding).order_by(SecurityFinding.created_at.desc())
    if severity:
        statement = statement.where(SecurityFinding.severity == severity)
    if status_filter:
        statement = statement.where(SecurityFinding.status == status_filter)
    items = list(db.scalars(statement.offset(offset).limit(limit)))
    return {
        "items": [
            {"id": item.id, "title": item.title, "severity": item.severity, "status": item.status, "evidence": item.evidence if user.role!="ANALYST" else {"risk_reason":item.evidence.get("risk_reason")}, "remediation": item.remediation, "created_at": item.created_at}
            for item in items
        ],
        "limit": limit,
        "offset": offset,
    }


@app.get("/api/approvals", tags=["Human review"])
def approvals(
    db: Annotated[Session, Depends(get_db)], user: Annotated[User, Depends(get_current_user)]
) -> list[dict]:
    return [
        {"id": item.id, "title": item.title, "status": item.status, "consumed_at": item.consumed_at,
         "reviewer": db.get(User, item.reviewed_by_user_id).display_name if item.reviewed_by_user_id else None,
         "decision_note": item.decision_note, "created_at": item.created_at, "reviewed_at": item.reviewed_at}
        for item in db.scalars(select(ApprovalRequest).where(ApprovalRequest.requested_by_user_id == user.id if user.role == "ANALYST" else True).order_by(ApprovalRequest.created_at.desc()))
    ]


@app.post("/api/approvals/{approval_id}", tags=["Human review"])
def decide_approval(
    approval_id: int,
    payload: ApprovalDecisionRequest,
    db: Annotated[Session, Depends(get_db)],
    user: Annotated[User, Depends(require_permission("review"))],
) -> dict:
    approval = db.get(ApprovalRequest, approval_id)
    if approval is None:
        raise HTTPException(status_code=404, detail="Approval request not found")
    if approval.status != "PENDING":
        raise HTTPException(status_code=409, detail="Approval request has already been decided")
    if approval.requested_by_user_id == user.id:
        raise HTTPException(403, "An independent reviewer is required")
    changed = db.execute(update(ApprovalRequest).where(
        ApprovalRequest.id == approval_id, ApprovalRequest.status == "PENDING"
    ).values(status=payload.decision, decision_note=payload.note,
             reviewed_by_user_id=user.id, reviewed_at=utcnow()))
    if changed.rowcount != 1:
        raise HTTPException(409, "Approval already decided")
    escalation = db.scalar(select(Escalation).where(Escalation.approval_id==approval_id))
    if escalation and payload.decision=="APPROVED":
        db.get(SecurityFinding,escalation.finding_id).status = "ACKNOWLEDGED"
    log_audit(
        db,
        actor_user_id=user.id,
        action="APPROVAL_DECIDED",
        resource_type="approval_request",
        resource_id=str(approval.id),
        outcome=payload.decision,
    )
    db.commit()
    return {"id": approval.id, "status": approval.status, "reviewed_at": approval.reviewed_at}


@app.post("/api/approvals", tags=["Human review"])
def decide_approval_from_center(
    payload: ApprovalCenterDecisionRequest,
    db: Annotated[Session, Depends(get_db)],
    user: Annotated[User, Depends(require_permission("review"))],
) -> dict:
    """UI-friendly alias accepting exactly `{id, decision}` (with an optional review note)."""
    return decide_approval(payload.id, ApprovalDecisionRequest(decision=payload.decision, note=payload.note), db, user)


@app.get("/api/audit-logs", tags=["Monitoring"])
def audit_logs(
    db: Annotated[Session, Depends(get_db)],
    user: Annotated[User, Depends(require_permission("review"))],
    limit: int = Query(default=50, ge=1, le=100),
    offset: int = Query(default=0, ge=0),
) -> list[dict]:
    return [
        {"id": item.id, "actor_user_id": item.actor_user_id, "action": item.action, "resource_type": item.resource_type, "resource_id": item.resource_id, "outcome": item.outcome, "metadata": item.metadata_json, "created_at": item.created_at}
        for item in db.scalars(select(AuditEvent).order_by(AuditEvent.created_at.desc()).offset(offset).limit(limit))
    ]


@app.post("/api/reports", status_code=status.HTTP_201_CREATED, tags=["Reports"])
def create_report(
    payload: ReportRequest,
    db: Annotated[Session, Depends(get_db)],
    user: Annotated[User, Depends(require_permission("review"))],
) -> dict:
    application = lookup(db, payload.application_key, include_archived=True) if payload.application_key else None
    try:
        report = generate_report(db, created_by=user, application=application)
    except ReportingUnavailable as exc:
        raise HTTPException(status_code=503, detail=str(exc)) from exc
    db.flush()
    log_audit(db, actor_user_id=user.id, action="REPORT_GENERATED", resource_type="report", resource_id=str(report.id), outcome="SUCCESS")
    db.commit()
    return {"id": report.id, "filename": report.filename, "download_url": f"/api/reports/{report.id}/download", "created_at": report.created_at}


@app.get("/api/reports", tags=["Reports"])
def list_reports(
    db: Annotated[Session, Depends(get_db)], user: Annotated[User, Depends(require_permission("review"))]
) -> list[dict]:
    return [
        {"id": item.id, "filename": item.filename, "download_url": f"/api/reports/{item.id}/download", "created_at": item.created_at}
        for item in db.scalars(select(ReportRecord).order_by(ReportRecord.created_at.desc()))
    ]


@app.get("/api/reports/{report_id}/download", tags=["Reports"])
def download_report(
    report_id: int, db: Annotated[Session, Depends(get_db)], user: Annotated[User, Depends(require_permission("review"))]
) -> FileResponse:
    report = db.get(ReportRecord, report_id)
    if report is None:
        raise HTTPException(status_code=404, detail="Report not found")
    target = settings.reports_path / report.filename
    if not target.is_file():
        raise HTTPException(status_code=410, detail="Report file is unavailable")
    return FileResponse(path=target, media_type="application/pdf", filename=report.filename)
