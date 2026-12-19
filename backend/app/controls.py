"""Only registered local profiles and explicitly implemented fixture tools are callable."""
from typing import Annotated
from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import select, update
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session
from app.core.security import get_current_user, require_permission
from app.database import get_db
from app.models import Application, ApprovalRequest, Document, User, utcnow
from app.services.audit import log_audit

router = APIRouter(tags=["Local controls"])
Database = Annotated[Session, Depends(get_db)]
Admin = Annotated[User, Depends(require_permission("manage"))]
Actor = Annotated[User, Depends(require_permission("client_tools"))]
BUILTINS = {"protected-rag", "controlled-baseline-rag"}


class Profile(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)
    name: str = Field(min_length=1, max_length=160)
    description: str = Field(min_length=1, max_length=1000)


class Registration(Profile):
    key: str = Field(pattern=r"^[a-z][a-z0-9-]{1,79}$")


class Changes(Profile):
    active: bool


class ToolCall(BaseModel):
    model_config = ConfigDict(extra="forbid")
    application_key: str = Field(max_length=80)
    tool: str = Field(min_length=1, max_length=40)
    approval_id: int | None = Field(default=None, ge=1)


def lookup(db, key, *, include_archived=False):
    app = db.scalar(select(Application).where(Application.key == key).with_for_update())
    if app is None:
        raise HTTPException(404, "Unknown application")
    if not app.active and not include_archived:
        raise HTTPException(409, "Application archived")
    return app


def audit(db, actor, app, action, outcome, **metadata):
    log_audit(db, actor_user_id=actor.id, action=action, resource_type="application",
              resource_id=app.key, outcome=outcome, metadata=metadata)
    db.commit()


@router.post("/api/applications", status_code=201)
def register(payload: Registration, db: Database, actor: Admin):
    app = Application(**payload.model_dump())
    db.add(app)
    try:
        audit(db, actor, app, "REGISTER", "CREATED")
    except IntegrityError:
        db.rollback()
        raise HTTPException(409, "Application key already registered")
    return {"key": app.key, "active": app.active}


@router.post("/api/applications/{key}")
def edit(key: str, payload: Changes, db: Database, actor: Admin):
    app = lookup(db, key, include_archived=True)
    if key in BUILTINS:
        raise HTTPException(403, "Built-in fixtures are read-only")
    app.name, app.description, app.active = payload.name, payload.description, payload.active
    if not app.active:
        db.execute(update(ApprovalRequest).where(
            ApprovalRequest.application_id == app.id, ApprovalRequest.consumed_at.is_(None),
            ApprovalRequest.status.in_(["PENDING", "APPROVED"])
        ).values(status="REVOKED", decision_note="Application archived"))
    audit(db, actor, app, "UPDATE", "ACTIVE" if app.active else "ARCHIVED")
    return {"key": app.key, "active": app.active}


def tool_policy(actor, tool, approval_id=None):
    if not actor or not actor.is_active or actor.role != "ANALYST" or not actor.client_id:
        return "deny"
    if tool == "document_count" and approval_id is None:
        return "allow"
    if tool == "export_manifest":
        return "review" if approval_id is None else "verify"
    return "deny"


def grant_scope(actor, application_id, tool, approval_id):
    return (
        ApprovalRequest.id == approval_id, ApprovalRequest.application_id == application_id,
        ApprovalRequest.requested_by_user_id == actor.id, ApprovalRequest.client_id == actor.client_id,
        ApprovalRequest.tool_name == tool, ApprovalRequest.status == "APPROVED",
        ApprovalRequest.reviewed_by_user_id != actor.id, ApprovalRequest.consumed_at.is_(None)
    )


@router.post("/api/tools")
def invoke(payload: ToolCall, db: Database, actor: Actor):
    app = lookup(db, payload.application_key)

    def deny():
        audit(db, actor, app, "TOOL", "DENIED", approval_id=payload.approval_id)
        raise HTTPException(403, "Tool or approval outside your authorized scope")

    decision = tool_policy(actor, payload.tool, payload.approval_id)
    if decision == "deny" or app.is_controlled_baseline:
        deny()
    if decision == "allow":
        count = db.query(Document).filter_by(client_id=actor.client_id).count()
        audit(db, actor, app, "DOCUMENT_COUNT", "ALLOWED")
        return {"status": "ALLOWED", "count": count}
    if decision == "review":
        request = ApprovalRequest(title=f"{actor.display_name} · {actor.client.name} document IDs · {app.key}",
                                  requested_by_user_id=actor.id, application_id=app.id,
                                  client_id=actor.client_id, tool_name=payload.tool)
        db.add(request)
        db.flush()
        audit(db, actor, app, "EXPORT_MANIFEST", "PENDING", approval_id=request.id)
        return {"status": "PENDING", "approval_id": request.id}

    # Conditional write closes the check/use race even on SQLite without row locks.
    claimed = db.execute(update(ApprovalRequest).where(
        *grant_scope(actor, app.id, payload.tool, payload.approval_id)
    ).values(consumed_at=utcnow()))
    if claimed.rowcount != 1:
        deny()
    ids = list(db.scalars(select(Document.external_id).where(Document.client_id == actor.client_id)
                          .order_by(Document.external_id)))
    audit(db, actor, app, "EXPORT_MANIFEST", "EXECUTED", approval_id=payload.approval_id)
    return {"status": "EXECUTED", "document_ids": ids}
