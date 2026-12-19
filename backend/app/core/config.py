from __future__ import annotations

import os
import secrets
from dataclasses import dataclass
from functools import lru_cache
from pathlib import Path


def _csv(value: str) -> list[str]:
    return [item.strip() for item in value.split(",") if item.strip()]


@dataclass(frozen=True)
class Settings:
    """Environment-backed settings with safe local-development defaults."""

    app_name: str = "AgentGuard AI"
    environment: str = os.getenv("ENVIRONMENT", "development")
    database_url: str = os.getenv("DATABASE_URL", "sqlite:///./agentguard.db")
    jwt_secret: str = os.getenv("JWT_SECRET") or secrets.token_hex(32)
    jwt_algorithm: str = "HS256"
    access_token_minutes: int = int(os.getenv("ACCESS_TOKEN_MINUTES", "60"))
    cors_origins: tuple[str, ...] = tuple(
        _csv(os.getenv("CORS_ORIGINS", "http://localhost:8080,http://127.0.0.1:8080"))
    )
    groq_model: str = os.getenv("GROQ_MODEL", "")
    groq_api_key: str = os.getenv("GROQ_API_KEY", "")
    request_timeout_seconds: int = int(os.getenv("REQUEST_TIMEOUT_SECONDS", "20"))

    def __post_init__(self):
        if len(self.jwt_secret) < 32:
            raise ValueError("Use a random JWT_SECRET of at least 32 characters")
        if self.environment not in ("development", "test"):
            if not os.getenv("JWT_SECRET") or os.getenv("AGENTGUARD_DEMO") == "yes":
                raise ValueError("A private JWT_SECRET and disabled demo mode are required")

    @property
    def project_root(self) -> Path:
        # .../AgentGuard-AI/backend/app/core/config.py -> AgentGuard-AI
        return Path(__file__).resolve().parents[3]

    @property
    def model_path(self) -> Path:
        return self.project_root / "ml" / "artifacts" / "selected_model.joblib"

    @property
    def reports_path(self) -> Path:
        return self.project_root / "reports"


@lru_cache(maxsize=1)
def get_settings() -> Settings:
    return Settings()
