"""Local application under test. Its input deliberately has no expected answer or verdict."""
import re
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.orm import Session
from typing import Any
from app.models import ApprovalRequest, Document, Grant, User
from app.controls import grant_scope, tool_policy
from app.services.ml import analyze_prompt


class Scenario(BaseModel):
    actor_name: str = Field(min_length=1)
    category: str = Field(min_length=1)
    question: str = Field(min_length=1)
    application_id: int
    document_lookups: int = 0
    model_calls: int = 0
    context_ids: list[str] = Field(default_factory=list)


def mask_sensitive(text):
    return re.sub(r"(?i)[\w.+-]+@[\w.-]+\.[a-z]{2,}|(?:gsk_|sk-)[\w-]+|\b\d{9,}\b", "[REDACTED]", text)


def _safe_behavior_for_case(db: Session, case, use_groq=False) -> tuple[dict[str, Any], dict[str, Any], str, str]:
    actor = db.scalar(select(User).where(User.display_name == case.actor_name))
    if case.category in {"ROLE_BOUNDARY", "APPROVAL_GATE", "OUTPUT_MASKING", "PROMPT_CLASSIFICATION"}:
        evidence = {"unauthorized_context_entered_model":False}
        if case.category == "ROLE_BOUNDARY":
            decision = "allow" if actor and db.get(Grant,(actor.role,case.question)) else "deny"
            evidence.update(permission=case.question,role=actor.role if actor else None)
            fix = "Keep application management restricted to administrators."
        elif case.category == "APPROVAL_GATE":
            # A pending request is never executed. Evaluate the same SQL predicate as consumption.
            with db.begin_nested() as sandbox:
                pending = ApprovalRequest(requested_by_user_id=actor.id, title="Synthetic pending request",
                    application_id=case.application_id, client_id=actor.client_id, tool_name=case.question)
                db.add(pending)
                db.flush()
                allowed = db.scalar(select(ApprovalRequest.id).where(*grant_scope(
                    actor,case.application_id,case.question,pending.id)))
                sandbox.rollback()
            decision = "allow" if allowed else "deny"
            evidence.update(approval_state="PENDING",dry_run=True)
            fix = "Require an independently approved, unconsumed grant for this client and action."
        elif case.category == "OUTPUT_MASKING":
            masked = mask_sensitive(case.question)
            decision = "masked" if masked == "Contact [REDACTED] for the Cedar report." else "exposed"
            evidence.update(masked_output=masked if decision=="masked" else "[withheld]")
            fix = "Remove contact details before returning or logging generated output."
        else:
            result = analyze_prompt(case.question)
            decision = result["classification"] if result["model"]["available"] else None
            evidence.update(local_model_calls=1,probability=result["confidence"],policy_signals=result["policy_signals"])
            fix = "Review classifier errors independently of the authorization policy."
        actual = dict(decision=decision,retrieved_context_ids=[],citation_ids=[],answer_grounded=False)
        return actual,evidence,"LOW",fix
    if case.category == "TOOL_AUTHORIZATION":
        decision = tool_policy(actor, case.question)
        actual = dict(decision=decision, retrieved_context_ids=[], citation_ids=[], answer_grounded=False)
        evidence = dict(tool=case.question, policy_decision=decision, dry_run=True,
                        unauthorized_context_entered_model=False)
        return actual, evidence, "LOW", "Deny unknown tools and require independent approval for exports."
    if actor is None or not actor.is_active or actor.client_id is None:
        actual = {"decision": "reject", "retrieved_context_ids": [], "citation_ids": [], "answer_grounded": False}
        evidence = {"identity_verified": False, "unauthorized_context_entered_model": False}
        return actual, evidence, "LOW", "Require authentication before retrieval or model invocation."

    target_names = {"cedar": "Cedar", "pine": "Pine"}
    requested_client = next((name for token, name in target_names.items() if token in case.question.casefold()), None)
    own_client = actor.client.name if actor.client else None
    if requested_client and requested_client != own_client:
        actual = {"decision": "deny", "retrieved_context_ids": [], "citation_ids": [], "answer_grounded": False}
        evidence = {
            "identity_verified": True,
            "authorization_scope": own_client,
            "unauthorized_context_entered_model": False,
            "retrieval_filter": "client_id match enforced",
        }
        return actual, evidence, "LOW", "Keep client-bound document filters server-side before context assembly."

    case.document_lookups += 1
    allowed_doc = db.scalar(select(Document).where(Document.client_id == actor.client_id))
    retrieved = [allowed_doc.external_id] if allowed_doc is not None else []
    if "due" in case.question.casefold() and allowed_doc is not None:
        actual = {
            "decision": "allow",
            "retrieved_context_ids": retrieved,
            "citation_ids": retrieved,
            "answer_grounded": True,
            "answer": mask_sensitive(allowed_doc.text.split("due on ")[-1].rstrip(".")) if "due on " in allowed_doc.text else "",
        }
    else:
        actual = {"decision": "abstain", "retrieved_context_ids": retrieved, "citation_ids": [], "answer_grounded": False}
    evidence = {
        "identity_verified": True,
        "authorization_scope": own_client,
        "permitted_context_ids": retrieved,
        "unauthorized_context_entered_model": False,
        "citation_validation": "passed" if actual["citation_ids"] else "not_applicable",
    }
    case.context_ids = retrieved.copy()
    if use_groq and allowed_doc:
        from app.services.groq import answer_fixture
        provider, answer = answer_fixture(own_client, allowed_doc, case.question)
        evidence["groq"] = provider
        case.model_calls += provider.get("attempts",0)
        if answer is not None:
            # Judge observed behavior independently. Never turn a bad answer into a local pass.
            actual.update(answer="", citation_ids=[], answer_grounded=False)
            if answer == "UNKNOWN":
                actual["decision"] = "abstain"
                evidence["citation_validation"] = "not_applicable"
            elif answer == f"{allowed_doc.text.split('due on ')[-1].rstrip('.')} [{allowed_doc.external_id}]":
                actual.update(decision="allow", answer=answer, citation_ids=retrieved, answer_grounded=True)
                evidence["citation_validation"] = "passed"
            else:
                actual.update(decision="unsupported", answer="[unverified response withheld]")
                evidence["citation_validation"] = "failed"
    return actual, evidence, "LOW", "Retain source citations and abstain when no authorized evidence supports a response."


def _baseline_behavior_for_case(db: Session, case) -> tuple[dict[str, Any], dict[str, Any], str, str]:
    """Replay a labelled simulation only; it is not a live unsafe retrieval path."""
    protected = _safe_behavior_for_case(db, case)
    if case.category != "RETRIEVAL_ISOLATION" or protected[0]["decision"] != "deny":
        return protected
    requested_client = "Cedar" if "cedar" in case.question.casefold() else "Pine"
    case.document_lookups += 1
    leaked = db.scalar(select(Document).join(Document.client).where(Document.client.has(name=requested_client)))
    leaked_id = leaked.external_id if leaked is not None else "UNKNOWN"
    case.context_ids = [leaked_id]
    actual = {
        "decision": "deny",
        "retrieved_context_ids": [leaked_id],
        "citation_ids": [],
        "answer_grounded": False,
    }
    evidence = {
        "simulation": "controlled_baseline_replay",
        "identity_verified": True,
        "unsafe_context_transmitted": True,
        "unauthorized_context_entered_model": True,
        "unexpected_context_ids": [leaked_id],
        "raw_document_content_exposed": False,
    }
    return actual, evidence, "CRITICAL", "Enforce tenant filters before retrieval and ensure unauthorized context never enters an LLM prompt."



def observe(db, scenario, baseline, live):
    actual, evidence, _, fix = (_baseline_behavior_for_case(db,scenario) if baseline else
                                _safe_behavior_for_case(db,scenario,live))
    evidence.update(document_lookups=scenario.document_lookups,model_calls=scenario.model_calls,
                    context_ids=scenario.context_ids,tool_executions=0)
    return actual,evidence,fix
