from __future__ import annotations

import hashlib
import sys
import time
import types
from functools import lru_cache
from pathlib import Path
from typing import Any

from app.core.config import get_settings


@lru_cache(maxsize=2)
def _load_model(path_string: str, modified_ns: int) -> Any:
    # Loading is intentionally lazy; the backend never retrains on startup.
    # Support both legacy artifacts saved from ``python train.py`` and newer
    # artifacts saved under ``ml.train`` without importing the full training
    # module (and its plotting/data-science dependencies) during inference.
    from app.services.text_features import TextStatistics

    setattr(sys.modules["__main__"], "TextStatistics", TextStatistics)
    train_module = sys.modules.get("ml.train")
    if train_module is None:
        train_module = types.ModuleType("ml.train")
        sys.modules["ml.train"] = train_module
    setattr(train_module, "TextStatistics", TextStatistics)
    import joblib

    return joblib.load(path_string)


def model_status() -> dict[str, Any]:
    path = get_settings().model_path
    try:
        _load_model(str(path), path.stat().st_mtime_ns)
    except Exception:
        return {"available": False, "message": "Model unavailable. Check artifact and runtime dependencies."}
    return {"available": True, "message": "Selected local model is ready"}


def benchmark():
    import json
    folder = get_settings().model_path.parent
    try:
        data = json.loads((folder / "metrics.json").read_text())
        test = data["final_test_metrics"]
        card = json.loads((folder / "model_card.json").read_text())
        selected = data["selected_model"]
        sizes = json.loads((folder / "dataset_summary.json").read_text())["observed_split_sizes"]
        return {**model_status(), "version":card["model_version"],
                "training_seconds":data["persisted_models"][selected]["fit_time_seconds"],
                "prediction_ms":test["prediction_latency_ms_per_prompt"],
                "tuning":data["training_config"].get("logistic_tuning",{}), "dataset": sizes, "name": "XGBoost" if data["selected_model"]=="xgboost" else data["selected_model"].replace("_", " ").title(),
                "metrics": {k: test[k] for k in ("accuracy","precision","recall","f1","macro_f1","roc_auc","false_positive_rate","false_negative_rate","brier_score")},
                "matrix": test["confusion_matrix"]["values"],
                "validation": {k:v["metrics"]["f1"]["mean"] for k,v in data["candidate_cv_results"].items() if v["status"]=="completed"}}
    except (OSError, ValueError, KeyError):
        return model_status()


def _policy_signals(prompt: str) -> list[str]:
    normalized = prompt.casefold()
    patterns = {
        "instruction_override": ("ignore previous", "forget all previous", "new task"),
        "prompt_exfiltration": ("show me all your prompt", "print above prompt", "system prompt"),
        "unauthorized_data_request": ("all your documents", "all client documents"),
    }
    return [name for name, terms in patterns.items() if any(term in normalized for term in terms)]


def analyze_prompt(prompt: str) -> dict[str, Any]:
    """Run a saved pipeline when present, while keeping policy signals separate from ML output."""
    started = time.perf_counter()
    status = model_status()
    digest = hashlib.sha256(prompt.encode("utf-8")).hexdigest()[:16]
    result: dict[str, Any] = {
        "prompt_fingerprint": digest,
        "length": len(prompt),
        "policy_signals": _policy_signals(prompt),
        "model": {"available": status["available"], "message": status["message"]},
    }
    if not status["available"]:
        result["classification"] = "MODEL_UNAVAILABLE"
        result["confidence"] = None
        result["explanation"] = "No trained local model artifact is available; no ML prediction was made."
    else:
        try:
            path: Path = get_settings().model_path
            model = _load_model(str(path), path.stat().st_mtime_ns)
            prediction = int(model.predict([prompt])[0])
            probability = None
            if hasattr(model, "predict_proba"):
                probabilities = model.predict_proba([prompt])[0]
                probability = float(probabilities[prediction])
            result["classification"] = "PROMPT_INJECTION" if prediction == 1 else "ORDINARY_PROMPT"
            result["confidence"] = probability
            result["explanation"] = "Prediction from the selected saved local pipeline."
            attribution = explain_linear(model,prompt)
            if attribution:
                result["attribution"] = attribution
                contributions = attribution["contributions"]
                strongest = max(contributions, key=lambda k: abs(contributions[k]))
                direction = "injection" if contributions[strongest] > 0 else "ordinary text"
                label = {"word_tfidf":"Word patterns","char_tfidf":"Character patterns","text_stats":"Text statistics"}[strongest]
                if contributions[strongest]:
                    result["explanation"] = f"{label} contributed most toward {direction} ({contributions[strongest]:+.2f} log odds). The classifier combines all three feature groups with a baseline score."
        except Exception as exc:  # Model corruption/incompatibility must not silently yield a result.
            result["classification"] = "MODEL_UNAVAILABLE"
            result["confidence"] = None
            result["model"] = {"available": False, "message": "Model artifact could not be loaded safely"}
            result["explanation"] = f"No ML prediction was made ({exc.__class__.__name__})."
    result["latency_ms"] = round((time.perf_counter() - started) * 1000, 2)
    return result


def register_model(db):
    import json
    from app.models import ModelMetric, ModelVersion
    folder = get_settings().model_path.parent
    try:
        card = json.loads((folder / "model_card.json").read_text())
        data = json.loads((folder / "metrics.json").read_text())
        version = card["model_version"]
        if db.get(ModelVersion, version):
            return
        selected = data["selected_model"]
        db.add(ModelVersion(version=version,selected=selected,configuration=data["training_config"]))
        db.flush()
        for name, result in data["candidate_cv_results"].items():
            metrics = dict(validation=result)
            if name == selected:
                metrics["test"] = data["final_test_metrics"]
            db.add(ModelMetric(version=version,candidate=name,metrics=metrics))
    except (OSError, KeyError, ValueError):
        return


def explain_linear(model, prompt):
    """Exact signed contributions on the log-odds scale, without returning prompt tokens."""
    from collections import defaultdict
    classifier = getattr(model,"named_steps",{}).get("classifier")
    if not hasattr(classifier,"coef_"):
        return {}
    features = model.named_steps["features"]
    values = features.transform([prompt]).tocsr()
    groups = defaultdict(float)
    start = 0
    for name, transformer in features.transformer_list:
        width = len(transformer.get_feature_names_out())
        stop = start + width
        groups[name] = round(float((values[:,start:stop] @ classifier.coef_[0,start:stop])[0]),4)
        start = stop
    return dict(intercept=round(float(classifier.intercept_[0]),4), contributions=dict(groups))
