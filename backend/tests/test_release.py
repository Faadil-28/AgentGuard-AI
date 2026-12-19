"""Safety checks for an installation without local secrets."""
import pytest


def test_disabled_demo_does_not_touch_database(monkeypatch):
    from app.models import seed_database
    monkeypatch.delenv("AGENTGUARD_DEMO", raising=False)
    seed_database(None)


def test_reject_short_signing_key():
    from app.core.config import Settings
    with pytest.raises(ValueError):
        Settings(jwt_secret="short")


def test_no_production_demo(monkeypatch):
    from app.core.config import Settings
    monkeypatch.setenv("AGENTGUARD_DEMO", "yes")
    with pytest.raises(ValueError):
        Settings(environment="production")


def test_corrupt_dataset_rejected(tmp_path):
    import runpy
    from pathlib import Path
    module = runpy.run_path(str(Path(__file__).resolve().parents[2] / "scripts/prepare_data.py"))
    with pytest.raises(ValueError, match="checksum"):
        module["verify"](b"unexpected content", module["FILES"]["train"][2])
