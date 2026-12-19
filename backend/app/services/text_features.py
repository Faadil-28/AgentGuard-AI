"""Inference-compatible custom transformer for saved AgentGuard pipelines.

The training workflow has historically been run as a script, which can leave
``TextStatistics`` recorded as ``__main__.TextStatistics`` in older Joblib
artifacts. Keeping the transformer here lets the API load those artifacts
without importing the training program or retraining a model.
"""
from __future__ import annotations

import re
from typing import Any, Iterable

import numpy as np
from sklearn.base import BaseEstimator, TransformerMixin


class TextStatistics(BaseEstimator, TransformerMixin):
    _NAMES = np.array(
        [
            "char_count",
            "word_count",
            "digit_ratio",
            "uppercase_ratio",
            "exclamation_count",
            "newline_count",
            "unique_token_ratio",
        ],
        dtype=object,
    )

    def fit(self, X: Iterable[str], y: Any = None) -> "TextStatistics":
        return self

    def transform(self, X: Iterable[str]) -> np.ndarray:
        rows: list[list[float]] = []
        for value in X:
            text = value if isinstance(value, str) else ""
            characters = max(len(text), 1)
            tokens = re.findall(r"\b\w+\b", text.lower())
            token_count = len(tokens)
            unique_ratio = len(set(tokens)) / token_count if token_count else 0.0
            rows.append(
                [
                    float(len(text)),
                    float(token_count),
                    sum(character.isdigit() for character in text) / characters,
                    sum(character.isupper() for character in text) / characters,
                    float(text.count("!")),
                    float(text.count("\n")),
                    unique_ratio,
                ]
            )
        return np.asarray(rows, dtype=np.float32)

    def get_feature_names_out(self, input_features: Any = None) -> np.ndarray:
        return self._NAMES.copy()
