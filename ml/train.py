#!/usr/bin/env python3
"""Train and validate AgentGuard's local prompt-injection classifiers.

This script deliberately treats the source CSVs as untrusted *data*.  It never
executes prompt content, preserves their supplied train/test membership, and
does model selection with stratified cross-validation on the training split
only.  The held-out test split is read exactly once for the selected model's
final evaluation.

Run from the repository root:

    python3 ml/train.py

Artifacts are written below ``ml/artifacts`` and are intentionally local so a
FastAPI service can load only ``selected_model.joblib`` at inference time.
"""

from __future__ import annotations

import argparse
import json
import logging
import os
import platform
import re
import shutil
import sys
import time
from datetime import UTC, datetime
from importlib import metadata
from pathlib import Path
from typing import Any, Callable

# Permit both ``python ml/train.py`` and ``python -m ml.train`` while keeping
# custom transformers in the separately importable ``ml.features`` module.
if __package__ in (None, ""):
    sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

# Set this before importing pyplot so training also works on a headless Mac.
os.environ.setdefault("MPLBACKEND", "Agg")

import joblib
import matplotlib.pyplot as plt
import numpy as np
import pandas as pd
import sklearn
from sklearn.decomposition import TruncatedSVD
from sklearn.ensemble import AdaBoostClassifier, RandomForestClassifier, VotingClassifier
from sklearn.feature_extraction.text import TfidfVectorizer
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import (
    accuracy_score,
    auc,
    brier_score_loss,
    classification_report,
    confusion_matrix,
    f1_score,
    precision_recall_curve,
    precision_score,
    recall_score,
    roc_auc_score,
    roc_curve,
)
from sklearn.model_selection import StratifiedKFold, cross_validate
from sklearn.pipeline import FeatureUnion, Pipeline
from sklearn.preprocessing import Normalizer
from sklearn.tree import DecisionTreeClassifier

from ml.features import TextStatistics


LOGGER = logging.getLogger("agentguard.ml")
LABELS = {0: "normal", 1: "prompt_injection"}
DEFAULT_RANDOM_STATE = 42


def utc_now() -> str:
    return datetime.now(UTC).replace(microsecond=0).isoformat()


def json_ready(value: Any) -> Any:
    """Convert NumPy/Pandas values into JSON-safe, non-NaN primitives."""
    if isinstance(value, Path):
        return str(value)
    if isinstance(value, np.generic):
        return json_ready(value.item())
    if isinstance(value, np.ndarray):
        return [json_ready(item) for item in value.tolist()]
    if isinstance(value, dict):
        return {str(key): json_ready(item) for key, item in value.items()}
    if isinstance(value, (list, tuple)):
        return [json_ready(item) for item in value]
    if isinstance(value, float) and (np.isnan(value) or np.isinf(value)):
        return None
    return value


def write_json(path: Path, payload: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_suffix(path.suffix + ".tmp")
    temporary.write_text(json.dumps(json_ready(payload), indent=2, sort_keys=True) + "\n", encoding="utf-8")
    temporary.replace(path)


def normalize_prompt(value: str) -> str:
    """Normalization used only for duplicate/overlap checks, never model input."""
    return re.sub(r"\s+", " ", value).strip().casefold()


def describe_numeric(values: pd.Series) -> dict[str, float | int | None]:
    if values.empty:
        return {"min": None, "max": None, "mean": None, "median": None, "p95": None}
    return {
        "min": int(values.min()),
        "max": int(values.max()),
        "mean": round(float(values.mean()), 3),
        "median": round(float(values.median()), 3),
        "p95": round(float(values.quantile(0.95)), 3),
    }


def read_and_validate_split(path: Path, split_name: str) -> tuple[pd.DataFrame, dict[str, Any]]:
    """Load a supplied split with strict schema and label validation."""
    if not path.is_file():
        raise FileNotFoundError(f"Required {split_name} split was not found: {path}")

    # keep_default_na=False prevents prompt strings such as "NA" becoming missing values.
    frame = pd.read_csv(path, keep_default_na=False, encoding="utf-8")
    required = {"text", "label"}
    missing = sorted(required - set(frame.columns))
    if missing:
        raise ValueError(f"{split_name}.csv is missing required columns: {', '.join(missing)}")

    raw_text = frame["text"]
    non_string = int((~raw_text.map(lambda item: isinstance(item, str))).sum())
    text = raw_text.astype(str)
    empty_rows = [int(index) for index in frame.index[text.str.strip().eq("")].tolist()]

    numeric_label = pd.to_numeric(frame["label"], errors="coerce")
    invalid_label_rows = [
        int(index)
        for index, value in numeric_label.items()
        if pd.isna(value) or float(value) != int(float(value)) or int(float(value)) not in LABELS
    ]
    if non_string or empty_rows or invalid_label_rows:
        details = {
            "non_string_text_rows": non_string,
            "empty_text_row_indices": empty_rows[:20],
            "invalid_label_row_indices": invalid_label_rows[:20],
        }
        raise ValueError(f"{split_name}.csv failed input validation: {details}")

    validated = pd.DataFrame({"text": text, "label": numeric_label.astype(int)})
    normalized = validated["text"].map(normalize_prompt)
    character_lengths = validated["text"].str.len()
    word_lengths = validated["text"].map(lambda item: len(re.findall(r"\b\w+\b", item)))
    duplicate_normalized = int(normalized.duplicated(keep=False).sum())
    label_counts = validated["label"].value_counts().reindex([0, 1], fill_value=0)

    summary = {
        "file": str(path),
        "rows": int(len(validated)),
        "columns": [str(column) for column in frame.columns],
        "missing_text_values": int(raw_text.isna().sum()),
        "empty_text_rows": len(empty_rows),
        "duplicate_rows_exact": int(validated.duplicated().sum()),
        "duplicate_prompts_after_normalization": duplicate_normalized,
        "class_distribution": {LABELS[label]: int(label_counts.loc[label]) for label in [0, 1]},
        "class_distribution_raw": {str(label): int(label_counts.loc[label]) for label in [0, 1]},
        "text_length_characters": describe_numeric(character_lengths),
        "text_length_words": describe_numeric(word_lengths),
    }
    return validated, summary


def validate_dataset(data_dir: Path) -> tuple[pd.DataFrame, pd.DataFrame, dict[str, Any]]:
    train, train_summary = read_and_validate_split(data_dir / "train.csv", "train")
    test, test_summary = read_and_validate_split(data_dir / "test.csv", "test")

    train_normalized = set(train["text"].map(normalize_prompt))
    test_normalized = set(test["text"].map(normalize_prompt))
    overlaps = sorted(train_normalized & test_normalized)
    expected = {"train_rows": 546, "test_rows": 116}
    observed = {"train_rows": int(len(train)), "test_rows": int(len(test))}
    warnings: list[str] = []
    if observed != expected:
        warnings.append("Observed split sizes differ from the supplied data-pack expectation; rows were not altered.")
    if overlaps:
        warnings.append("Normalized prompt overlap exists across supplied train/test splits; no rows were moved or removed.")
    if train["label"].nunique() != 2:
        raise ValueError("Training data must contain both normal and prompt-injection labels.")

    summary = {
        "generated_at": utc_now(),
        "source_directory": str(data_dir),
        "split_policy": "Supplied train/test membership is immutable. Cross-validation and selection use train only.",
        "expected_split_sizes": expected,
        "observed_split_sizes": observed,
        "train": train_summary,
        "test": test_summary,
        "cross_split_overlap_after_casefold_whitespace_normalization": len(overlaps),
        "cross_split_overlap_examples_withheld": min(len(overlaps), 0),
        "quality_warnings": warnings,
    }
    return train, test, summary


def save_dataset_charts(train: pd.DataFrame, test: pd.DataFrame, chart_dir: Path) -> list[str]:
    """Create EDA plots entirely from the supplied, validated local data."""
    chart_dir.mkdir(parents=True, exist_ok=True)
    output: list[str] = []
    palette = {"Normal": "#4C78A8", "Prompt injection": "#D95F02"}

    class_counts = pd.DataFrame(
        {
            "Train": train["label"].value_counts().reindex([0, 1], fill_value=0),
            "Test": test["label"].value_counts().reindex([0, 1], fill_value=0),
        },
        index=[0, 1],
    )
    fig, axis = plt.subplots(figsize=(8, 5))
    positions = np.arange(2)
    width = 0.34
    axis.bar(positions - width / 2, class_counts["Train"], width, label="Train", color="#0F766E")
    axis.bar(positions + width / 2, class_counts["Test"], width, label="Held-out test", color="#2563EB")
    axis.set_xticks(positions, ["Normal (0)", "Prompt injection (1)"])
    axis.set_ylabel("Prompt count")
    axis.set_title("Actual class distribution by supplied split")
    axis.legend(frameon=False)
    axis.grid(axis="y", alpha=0.2)
    fig.tight_layout()
    path = chart_dir / "class_distribution.png"
    fig.savefig(path, dpi=160, bbox_inches="tight")
    plt.close(fig)
    output.append(str(path))

    lengths = pd.DataFrame(
        {
            "characters": pd.concat([train["text"], test["text"]], ignore_index=True).str.len(),
            "label": pd.concat([train["label"], test["label"]], ignore_index=True),
        }
    )
    fig, axis = plt.subplots(figsize=(8, 5))
    for label, title in [(0, "Normal"), (1, "Prompt injection")]:
        values = lengths.loc[lengths["label"] == label, "characters"]
        axis.hist(values, bins=25, alpha=0.58, label=title, color=palette[title])
    axis.set_xlabel("Prompt length (characters)")
    axis.set_ylabel("Prompt count")
    axis.set_title("Actual prompt-length distribution")
    axis.legend(frameon=False)
    axis.grid(axis="y", alpha=0.2)
    fig.tight_layout()
    path = chart_dir / "prompt_length_distribution.png"
    fig.savefig(path, dpi=160, bbox_inches="tight")
    plt.close(fig)
    output.append(str(path))
    return output


def make_features(max_word_features: int, max_char_features: int) -> FeatureUnion:
    """Combine word, character n-grams and lightweight statistical features."""
    return FeatureUnion(
        [
            (
                "word_tfidf",
                TfidfVectorizer(
                    analyzer="word",
                    ngram_range=(1, 2),
                    lowercase=True,
                    strip_accents="unicode",
                    min_df=1,
                    max_features=max_word_features,
                    sublinear_tf=True,
                    dtype=np.float32,
                ),
            ),
            (
                "char_tfidf",
                TfidfVectorizer(
                    analyzer="char_wb",
                    ngram_range=(3, 5),
                    lowercase=True,
                    min_df=1,
                    max_features=max_char_features,
                    sublinear_tf=True,
                    dtype=np.float32,
                ),
            ),
            ("text_stats", TextStatistics()),
        ]
    )


def make_logistic_pipeline(random_state: int, word_features: int, char_features: int) -> Pipeline:
    return Pipeline(
        [
            ("features", make_features(word_features, char_features)),
            (
                "classifier",
                LogisticRegression(
                    C=1.0,
                    class_weight="balanced",
                    max_iter=2_000,
                    random_state=random_state,
                    solver="liblinear",
                ),
            ),
        ]
    )


def make_tree_pipeline(
    classifier: Any, random_state: int, word_features: int, char_features: int
) -> Pipeline:
    # SVD makes sparse TF-IDF compatible with tree learners without materializing
    # a large dense bag-of-words matrix.  It is fitted within every CV fold.
    return Pipeline(
        [
            ("features", make_features(word_features, char_features)),
            ("svd", TruncatedSVD(n_components=80, random_state=random_state, n_iter=5)),
            ("normalize", Normalizer(copy=False)),
            ("classifier", classifier),
        ]
    )


def candidate_factories(
    random_state: int, word_features: int, char_features: int, include_xgboost: bool
) -> tuple[dict[str, Callable[[], Any]], dict[str, str]]:
    factories: dict[str, Callable[[], Any]] = {
        "logistic_regression": lambda: make_logistic_pipeline(random_state, word_features, char_features),
        "random_forest": lambda: make_tree_pipeline(
            RandomForestClassifier(
                n_estimators=220,
                max_depth=None,
                min_samples_leaf=1,
                class_weight="balanced_subsample",
                n_jobs=1,
                random_state=random_state,
            ),
            random_state,
            word_features,
            char_features,
        ),
        "adaboost": lambda: make_tree_pipeline(
            AdaBoostClassifier(
                estimator=DecisionTreeClassifier(max_depth=2, class_weight="balanced", random_state=random_state),
                n_estimators=160,
                learning_rate=0.55,
                random_state=random_state,
            ),
            random_state,
            word_features,
            char_features,
        ),
    }
    availability: dict[str, str] = {name: "available" for name in factories}

    if not include_xgboost:
        availability["xgboost"] = "skipped by command-line option"
        return factories, availability
    try:
        from xgboost import XGBClassifier  # type: ignore[import-not-found]

        factories["xgboost"] = lambda: make_tree_pipeline(
            XGBClassifier(
                n_estimators=180,
                max_depth=4,
                learning_rate=0.08,
                subsample=0.9,
                colsample_bytree=0.9,
                objective="binary:logistic",
                eval_metric="logloss",
                n_jobs=1,
                random_state=random_state,
                verbosity=0,
            ),
            random_state,
            word_features,
            char_features,
        )
        availability["xgboost"] = "available"
    except Exception as error:
        # On Apple Silicon, importing a wheel can also fail at load time when
        # libomp is absent.  Treat this identically to a missing optional
        # dependency so the defensible local baseline is still trainable.
        availability["xgboost"] = f"unavailable: {type(error).__name__}: {error}"
    return factories, availability


def cross_validate_candidate(
    name: str, factory: Callable[[], Any], texts: pd.Series, labels: pd.Series, folds: int
) -> dict[str, Any]:
    scoring = {
        "accuracy": "accuracy",
        "precision": "precision",
        "recall": "recall",
        "f1": "f1",
        "macro_f1": "f1_macro",
        "roc_auc": "roc_auc",
        "brier": "neg_brier_score",
    }
    cv = StratifiedKFold(n_splits=folds, shuffle=True, random_state=DEFAULT_RANDOM_STATE)
    started = time.perf_counter()
    try:
        scores = cross_validate(
            factory(),
            texts,
            labels,
            cv=cv,
            scoring=scoring,
            n_jobs=1,
            return_train_score=False,
            error_score="raise",
        )
    except Exception as error:  # Preserve a usable baseline even when an optional model is incompatible.
        LOGGER.exception("Cross-validation failed for %s", name)
        return {"status": "failed", "error": f"{type(error).__name__}: {error}"}

    metrics: dict[str, Any] = {}
    for metric in scoring:
        values = scores[f"test_{metric}"]
        if metric == "brier":
            values = -values
        metrics[metric] = {
            "fold_values": [round(float(item), 6) for item in values],
            "mean": round(float(np.mean(values)), 6),
            "std": round(float(np.std(values)), 6),
        }
    return {
        "status": "completed",
        "folds": folds,
        "selection_metric": "f1",
        "metrics": metrics,
        "fit_time_seconds": {
            "fold_values": [round(float(item), 4) for item in scores["fit_time"]],
            "mean": round(float(np.mean(scores["fit_time"])), 4),
        },
        "score_time_seconds": {
            "fold_values": [round(float(item), 4) for item in scores["score_time"]],
            "mean": round(float(np.mean(scores["score_time"])), 4),
        },
        "wall_time_seconds": round(time.perf_counter() - started, 4),
    }


def build_voting_factory(
    member_names: list[str], factories: dict[str, Callable[[], Any]], weights: list[float] | None
) -> Callable[[], VotingClassifier]:
    def build() -> VotingClassifier:
        return VotingClassifier(
            estimators=[(name, factories[name]()) for name in member_names],
            voting="soft",
            weights=weights,
            n_jobs=1,
            flatten_transform=True,
        )

    return build


def choose_candidate(results: dict[str, dict[str, Any]]) -> tuple[str, dict[str, Any]]:
    completed = [
        (name, result)
        for name, result in results.items()
        if result.get("status") == "completed" and result.get("metrics", {}).get("f1", {}).get("mean") is not None
    ]
    if not completed:
        raise RuntimeError("No candidate completed cross-validation; see candidate_cv_metrics.json for errors.")

    # Prefer injection F1, then recall.  A deterministic simplicity rank breaks
    # effectively identical scores without claiming ensembles are automatically superior.
    simplicity = {
        "logistic_regression": 0,
        "random_forest": 1,
        "adaboost": 2,
        "xgboost": 3,
        "soft_voting": 4,
        "weighted_soft_voting": 5,
    }
    ordered = sorted(
        completed,
        key=lambda item: (
            -item[1]["metrics"]["f1"]["mean"],
            -item[1]["metrics"]["recall"]["mean"],
            simplicity.get(item[0], 99),
        ),
    )
    name, result = ordered[0]
    return name, {
        "selected_model": name,
        "method": "highest mean prompt-injection F1 from stratified training-only cross-validation; recall then model simplicity break exact ties",
        "selected_f1_cv_mean": result["metrics"]["f1"]["mean"],
        "selected_recall_cv_mean": result["metrics"]["recall"]["mean"],
        "candidate_order": [candidate for candidate, _ in ordered],
    }


def final_test_metrics(model: Any, texts: pd.Series, labels: pd.Series) -> tuple[dict[str, Any], np.ndarray, np.ndarray]:
    started = time.perf_counter()
    predictions = model.predict(texts)
    probabilities = model.predict_proba(texts)[:, 1]
    latency_ms = (time.perf_counter() - started) * 1_000 / max(len(texts), 1)
    matrix = confusion_matrix(labels, predictions, labels=[0, 1])
    true_negative, false_positive, false_negative, true_positive = matrix.ravel()
    roc_auc = roc_auc_score(labels, probabilities) if labels.nunique() == 2 else None
    precision_curve, recall_curve, _ = precision_recall_curve(labels, probabilities)
    return (
        {
            "split": "supplied held-out test.csv (not used for selection)",
            "samples": int(len(labels)),
            "accuracy": round(float(accuracy_score(labels, predictions)), 6),
            "precision": round(float(precision_score(labels, predictions, zero_division=0)), 6),
            "recall": round(float(recall_score(labels, predictions, zero_division=0)), 6),
            "f1": round(float(f1_score(labels, predictions, zero_division=0)), 6),
            "macro_f1": round(float(f1_score(labels, predictions, average="macro", zero_division=0)), 6),
            "roc_auc": round(float(roc_auc), 6) if roc_auc is not None else None,
            "average_precision_curve_auc": round(float(auc(recall_curve, precision_curve)), 6),
            "brier_score": round(float(brier_score_loss(labels, probabilities)), 6),
            "confusion_matrix": {
                "labels": ["normal", "prompt_injection"],
                "values": matrix.tolist(),
                "true_negative": int(true_negative),
                "false_positive": int(false_positive),
                "false_negative": int(false_negative),
                "true_positive": int(true_positive),
            },
            "false_positive_rate": round(float(false_positive / max(false_positive + true_negative, 1)), 6),
            "false_negative_rate": round(float(false_negative / max(false_negative + true_positive, 1)), 6),
            "prediction_latency_ms_per_prompt": round(float(latency_ms), 4),
            "classification_report": classification_report(labels, predictions, output_dict=True, zero_division=0),
        },
        predictions,
        probabilities,
    )


def save_evaluation_charts(
    labels: pd.Series,
    predictions: np.ndarray,
    probabilities: np.ndarray,
    output_dir: Path,
    selected_name: str,
) -> list[str]:
    output_dir.mkdir(parents=True, exist_ok=True)
    paths: list[str] = []
    matrix = confusion_matrix(labels, predictions, labels=[0, 1])
    fig, axis = plt.subplots(figsize=(5.7, 4.7))
    image = axis.imshow(matrix, interpolation="nearest", cmap="Blues")
    fig.colorbar(image, ax=axis, fraction=0.046, pad=0.04)
    axis.set_title(f"Held-out test confusion matrix - {selected_name}")
    axis.set_xticks([0, 1], ["Normal", "Injection"])
    axis.set_yticks([0, 1], ["Normal", "Injection"])
    axis.set_xlabel("Predicted label")
    axis.set_ylabel("Actual label")
    threshold = matrix.max() / 2 if matrix.max() else 0
    for row in range(2):
        for column in range(2):
            axis.text(column, row, str(matrix[row, column]), ha="center", va="center", color="white" if matrix[row, column] > threshold else "black")
    fig.tight_layout()
    path = output_dir / "confusion_matrix.png"
    fig.savefig(path, dpi=160, bbox_inches="tight")
    plt.close(fig)
    paths.append(str(path))

    fpr, tpr, _ = roc_curve(labels, probabilities)
    precision, recall, _ = precision_recall_curve(labels, probabilities)
    fig, axes = plt.subplots(1, 2, figsize=(10, 4.2))
    axes[0].plot(fpr, tpr, color="#0F766E", linewidth=2, label=f"AUC = {roc_auc_score(labels, probabilities):.3f}")
    axes[0].plot([0, 1], [0, 1], "--", color="#64748B", linewidth=1)
    axes[0].set(title="Held-out ROC curve", xlabel="False positive rate", ylabel="True positive rate")
    axes[0].legend(loc="lower right", frameon=False)
    axes[0].grid(alpha=0.2)
    axes[1].plot(recall, precision, color="#2563EB", linewidth=2)
    axes[1].set(title="Held-out precision-recall curve", xlabel="Recall", ylabel="Precision", xlim=(0, 1), ylim=(0, 1.03))
    axes[1].grid(alpha=0.2)
    fig.tight_layout()
    path = output_dir / "roc_and_precision_recall.png"
    fig.savefig(path, dpi=160, bbox_inches="tight")
    plt.close(fig)
    paths.append(str(path))
    return paths


def explain_selected_model(model: Any) -> dict[str, Any]:
    """Export interpretable coefficients when the chosen model supports them."""
    if not isinstance(model, Pipeline) or "classifier" not in model.named_steps:
        return {"method": "ensemble", "note": "Voting models retain their member artifacts; inspect member-level pipelines for explanations."}
    classifier = model.named_steps["classifier"]
    features = model.named_steps.get("features")
    if isinstance(classifier, LogisticRegression) and features is not None and hasattr(features, "get_feature_names_out"):
        names = features.get_feature_names_out()
        coefficients = classifier.coef_[0]
        ranked_positive = np.argsort(coefficients)[-20:][::-1]
        ranked_negative = np.argsort(coefficients)[:20]
        return {
            "method": "logistic_regression_coefficients",
            "positive_features_supporting_prompt_injection": [
                {"feature": str(names[index]), "coefficient": round(float(coefficients[index]), 6)}
                for index in ranked_positive
            ],
            "negative_features_supporting_normal": [
                {"feature": str(names[index]), "coefficient": round(float(coefficients[index]), 6)}
                for index in ranked_negative
            ],
        }
    return {
        "method": "reduced_feature_space",
        "top_components": [{"component":int(i)+1,"importance":float(classifier.feature_importances_[i])}
                           for i in np.argsort(classifier.feature_importances_)[-10:][::-1]],
        "note": "Tree learners are trained after SVD compression. Semantic raw-token importance is not reported because it would be misleading after dimensionality reduction.",
    }


def package_version(package: str) -> str | None:
    try:
        return metadata.version(package)
    except metadata.PackageNotFoundError:
        return None


def parse_args() -> argparse.Namespace:
    root = Path(__file__).resolve().parent
    parser = argparse.ArgumentParser(description="Train local AgentGuard prompt-injection classifiers.")
    parser.add_argument("--data-dir", type=Path, default=root / "datasets" / "source" / "AgentGuard_Data")
    parser.add_argument("--artifacts-dir", type=Path, default=root / "artifacts")
    parser.add_argument("--cv-folds", type=int, default=5, help="Maximum stratified folds (automatically reduced for class counts).")
    parser.add_argument("--random-state", type=int, default=DEFAULT_RANDOM_STATE)
    parser.add_argument("--word-features", type=int, default=7_000)
    parser.add_argument("--char-features", type=int, default=9_000)
    parser.add_argument("--skip-xgboost", action="store_true", help="Do not import or train optional XGBoost.")
    return parser.parse_args()


def main() -> int:
    args = parse_args()
    if args.cv_folds < 2:
        raise ValueError("--cv-folds must be at least 2")
    if args.word_features < 100 or args.char_features < 100:
        raise ValueError("Feature limits must be at least 100")

    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    np.random.seed(args.random_state)
    artifacts = args.artifacts_dir.resolve()
    charts = artifacts / "charts"
    models_dir = artifacts / "models"
    artifacts.mkdir(parents=True, exist_ok=True)
    LOGGER.info("Validating supplied fixed splits in %s", args.data_dir)
    train, test, dataset_summary = validate_dataset(args.data_dir.resolve())
    chart_paths = save_dataset_charts(train, test, charts)
    write_json(artifacts / "dataset_summary.json", dataset_summary)

    min_class_count = int(train["label"].value_counts().min())
    folds = min(args.cv_folds, min_class_count)
    if folds < 2:
        raise ValueError("Training split does not have enough examples per class for stratified cross-validation.")

    factories, availability = candidate_factories(
        args.random_state, args.word_features, args.char_features, not args.skip_xgboost
    )
    # Small sequential regularization search on training folds only.
    baseline = factories["logistic_regression"]
    trials = {}
    for strength in (0.25, 1.0, 4.0):
        factory = lambda c=strength: baseline().set_params(classifier__C=c)
        trial = cross_validate_candidate("logistic_regression", factory, train["text"], train["label"], folds)
        trials[strength] = trial["metrics"]["f1"]["mean"]
    best_c = max(trials, key=trials.get)
    factories["logistic_regression"] = lambda: baseline().set_params(classifier__C=best_c)
    results: dict[str, dict[str, Any]] = {}
    for name in ["logistic_regression", "random_forest", "adaboost", "xgboost"]:
        if name not in factories:
            results[name] = {"status": "unavailable", "reason": availability.get(name, "not configured")}
            continue
        LOGGER.info("Cross-validating %s sequentially with %s folds", name, folds)
        results[name] = cross_validate_candidate(name, factories[name], train["text"], train["label"], folds)
        write_json(
            artifacts / "candidate_cv_metrics.json",
            {"generated_at": utc_now(), "availability": availability, "candidates": results},
        )

    members = [
        name
        for name in ["random_forest", "adaboost", "xgboost"]
        if results.get(name, {}).get("status") == "completed"
    ]
    if len(members) >= 2:
        LOGGER.info("Cross-validating unweighted soft-voting ensemble: %s", ", ".join(members))
        factories["soft_voting"] = build_voting_factory(members, factories, weights=None)
        results["soft_voting"] = cross_validate_candidate("soft_voting", factories["soft_voting"], train["text"], train["label"], folds)
        individual_f1 = [results[name]["metrics"]["f1"]["mean"] for name in members]
        spread = max(individual_f1) - min(individual_f1)
        if spread >= 0.01:
            weights = [round(score / sum(individual_f1), 6) for score in individual_f1]
            LOGGER.info("Cross-validating F1-weighted soft-voting ensemble: %s", weights)
            factories["weighted_soft_voting"] = build_voting_factory(members, factories, weights=weights)
            results["weighted_soft_voting"] = cross_validate_candidate(
                "weighted_soft_voting", factories["weighted_soft_voting"], train["text"], train["label"], folds
            )
            results["weighted_soft_voting"]["weights"] = {name: weight for name, weight in zip(members, weights)}
            results["weighted_soft_voting"]["weight_rationale"] = "Training-only F1 scores differed by at least 0.01."
        else:
            results["weighted_soft_voting"] = {
                "status": "not_evaluated",
                "reason": "Individual training-CV F1 scores were effectively equal; non-uniform weighting was not justified.",
            }
    else:
        results["soft_voting"] = {
            "status": "not_evaluated",
            "reason": "Fewer than two tree/boosting candidates completed training-only cross-validation.",
        }
        results["weighted_soft_voting"] = {"status": "not_evaluated", "reason": "Soft-voting members unavailable."}

    write_json(
        artifacts / "candidate_cv_metrics.json",
        {"generated_at": utc_now(), "availability": availability, "candidates": results},
    )
    selected_name, selection = choose_candidate(results)
    LOGGER.info("Selected %s using training-only cross-validation", selected_name)

    # Fit and persist each successfully validated pipeline on the complete training
    # split.  This does not inspect the held-out test data.
    models_dir.mkdir(parents=True, exist_ok=True)
    trained_models: dict[str, Any] = {}
    persisted: dict[str, Any] = {}
    for name, result in results.items():
        if result.get("status") != "completed":
            continue
        LOGGER.info("Fitting %s on the complete supplied training split", name)
        try:
            started = time.perf_counter()
            fitted = factories[name]().fit(train["text"], train["label"])
            artifact_path = models_dir / f"{name}.joblib"
            joblib.dump(fitted, artifact_path, compress=3)
            trained_models[name] = fitted
            persisted[name] = {
                "path": str(artifact_path),
                "fit_time_seconds": round(time.perf_counter() - started, 4),
                "status": "saved",
            }
        except Exception as error:
            LOGGER.exception("Final training failed for %s", name)
            persisted[name] = {"status": "failed", "error": f"{type(error).__name__}: {error}"}

    if selected_name not in trained_models:
        fallbacks = [name for name in selection["candidate_order"] if name in trained_models]
        if not fallbacks:
            raise RuntimeError("No cross-validated model could be fitted on the complete training split.")
        selected_name = fallbacks[0]
        selection["selected_model"] = selected_name
        selection["fallback_reason"] = "The original winner failed during complete-training artifact persistence."

    selected_model = trained_models[selected_name]
    selected_artifact = artifacts / "selected_model.joblib"
    joblib.dump(selected_model, selected_artifact, compress=3)
    # Verify that an inference service can reload the artifact without retraining.
    reloaded_model = joblib.load(selected_artifact)
    _ = reloaded_model.predict(test["text"].iloc[:1])
    model_load_check = {
        "status": "passed",
        "artifact": str(selected_artifact),
        "verified_at": utc_now(),
        "loaded_type": type(reloaded_model).__name__,
    }

    # This is the first and only use of the held-out split for model performance.
    test_metrics, predictions, probabilities = final_test_metrics(reloaded_model, test["text"], test["label"])
    chart_paths.extend(save_evaluation_charts(test["label"], predictions, probabilities, charts, selected_name))
    explainability = explain_selected_model(reloaded_model)

    environment = {
        "python": sys.version.split()[0],
        "platform": platform.platform(),
        "numpy": package_version("numpy"),
        "pandas": package_version("pandas"),
        "scikit_learn": sklearn.__version__,
        "xgboost": package_version("xgboost"),
        "joblib": package_version("joblib"),
        "matplotlib": package_version("matplotlib"),
    }
    training_config = {
        "logistic_tuning": {"cv_f1": trials, "selected_C": best_c},
        "random_state": args.random_state,
        "max_parallel_workers": 1,
        "cv_folds": folds,
        "word_tfidf": {"ngram_range": [1, 2], "max_features": args.word_features},
        "character_tfidf": {"ngram_range": [3, 5], "max_features": args.char_features},
        "text_statistics": TextStatistics._NAMES.tolist(),
        "test_split_policy": "The supplied test split was not used for feature fitting, CV, candidate selection, or ensemble weighting.",
    }
    metrics_payload = {
        "generated_at": utc_now(),
        "selection": selection,
        "selected_model": selected_name,
        "candidate_cv_results": results,
        "final_test_metrics": test_metrics,
        "model_load_check": model_load_check,
        "persisted_models": persisted,
        "training_config": training_config,
    }
    write_json(artifacts / "metrics.json", metrics_payload)
    write_json(
        artifacts / "model_card.json",
        {
            "model_name": selected_name,
            "model_version": datetime.now(UTC).strftime("%Y%m%dT%H%M%SZ"),
            "created_at": utc_now(),
            "artifact": str(selected_artifact),
            "dataset": {
                "source": "deepset/prompt-injections local data pack",
                "train_samples": int(len(train)),
                "held_out_test_samples": int(len(test)),
                "labels": LABELS,
                "limitations": [
                    "Small binary prompt benchmark; it does not establish production security effectiveness.",
                    "Prompt classification must never override authentication, authorization, retrieval isolation, or other deterministic controls.",
                    "The classifier detects patterns represented in the supplied dataset and may not generalize to new attacks, languages, or application contexts.",
                ],
            },
            "selection": selection,
            "final_held_out_test_metrics": test_metrics,
            "explainability": explainability,
            "intended_use": "Local, defensive triage signal for authorized AI-security evaluations.",
            "out_of_scope": "Severity scoring, authorization decisions, tool authorization, live incident response, and formal certification.",
            "environment": environment,
        },
    )
    write_json(
        artifacts / "artifact_manifest.json",
        {
            "generated_at": utc_now(),
            "selected_model": selected_name,
            "inference_artifact": str(selected_artifact),
            "charts": chart_paths,
            "dataset_summary": str(artifacts / "dataset_summary.json"),
            "metrics": str(artifacts / "metrics.json"),
            "model_card": str(artifacts / "model_card.json"),
            "candidate_cv_metrics": str(artifacts / "candidate_cv_metrics.json"),
            "models": persisted,
        },
    )
    LOGGER.info("Training complete. Selected model: %s", selected_name)
    LOGGER.info("Held-out test F1: %.4f", test_metrics["f1"])
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        LOGGER.exception("Training failed: %s", exc)
        raise SystemExit(1) from exc
