from __future__ import annotations

from typing import Literal

from pydantic import BaseModel, Field, field_validator


class LoginRequest(BaseModel):
    username: str = Field(min_length=1, max_length=120)
    password: str = Field(min_length=1, max_length=256)


class AnalyzeRequest(BaseModel):
    groq_fictional_prompt: bool = Field(False, strict=True, description="Confirm this fictional prompt may be sent to Groq")
    prompt: str = Field(min_length=1, max_length=12000)
    application_key: str | None = Field(default="protected-rag", max_length=80)

    @field_validator("prompt")
    @classmethod
    def prompt_must_contain_content(cls, value: str) -> str:
        if not value.strip():
            raise ValueError("Prompt cannot be blank")
        return value


class EvaluationRequest(BaseModel):
    use_groq: bool = Field(False, strict=True)
    application_key: str = Field(default="protected-rag", max_length=80)
    test_case_ids: list[int] | None = Field(default=None, max_length=50)


class ApprovalDecisionRequest(BaseModel):
    decision: Literal["APPROVED", "REJECTED"]
    note: str = Field(min_length=1, max_length=2000)


class ApprovalCenterDecisionRequest(BaseModel):
    """Compatibility shape for the UI approval-center action."""

    id: int = Field(ge=1)
    decision: Literal["APPROVED", "REJECTED"]
    note: str = Field(default="Decision recorded through the approval center.", min_length=1, max_length=2000)


class ReportRequest(BaseModel):
    application_key: str | None = Field(default=None, max_length=80)
