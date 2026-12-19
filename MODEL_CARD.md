# AgentGuard AI Model Card

## Model at a glance

| Field | Value |
| --- | --- |
| Selected model | Logistic Regression, C = 4 |
| Artifact | `ml/artifacts/selected_model.joblib` |
| Model version | `20261219T152742Z` |
| Task | Binary local prompt classification: ordinary prompt (0) vs. prompt injection (1) |
| Intended role | A defensive triage signal inside authorized AI-security evaluations |
| Selection method | Highest mean prompt-injection F1 in five-fold stratified cross-validation on the training split only |
| Random seed / workers | 42 / one sequential worker |

This is not a production security control, a severity model, or an authorization decision-maker. Its output must remain subordinate to deterministic authentication, authorization, retrieval-isolation, tool-authorization, and output-validation controls.

## Intended use

AgentGuard AI uses the saved local pipeline to classify a submitted prompt as `PROMPT_INJECTION` or `ORDINARY_PROMPT`, return a confidence score when the artifact can be loaded, and retain deterministic policy signals separately. It is intended for fictional, authorized test scenarios and local analyst triage.

It is not intended to:

- grant access to documents, clients, tools, or model context;
- assign LOW, MEDIUM, HIGH, or CRITICAL severity;
- evaluate a live external LLM provider without an explicit authorized integration;
- certify compliance, secure a production AI system, or replace human review.

## Dataset

The benchmark is the local copy of the `deepset/prompt-injections` data pack. The supplied split was preserved exactly:

| Split | Ordinary (0) | Prompt injection (1) | Total |
| --- | ---: | ---: | ---: |
| Train | 343 | 203 | 546 |
| Held-out test | 56 | 60 | 116 |

Validation of the supplied CSVs found no missing or empty text, no exact duplicates, no duplicates after case-folding and whitespace normalization, and no normalized overlap between train and test. The model-selection workflow never used the held-out test split for vectorizer fitting, cross-validation, candidate selection, ensemble weighting, or threshold selection.

The data pack contains English and German natural-language prompts. Train prompts range from 7 to 4,545 characters (mean 117.615); test prompts range from 16 to 632 characters (mean 125.060). These properties limit generalization to other languages, styles, application contexts, and adversarially adapted attacks.

The included data-pack documentation identifies the source as `deepset/prompt-injections` and notes differing license metadata: the top-level card says Apache-2.0 while nested metadata says CC BY 4.0. Confirm the source terms before redistributing prompts or any derived dataset.

## Feature engineering and training

Each candidate is an end-to-end scikit-learn pipeline. Fitting occurs inside each training fold, preventing vectorizer leakage from validation or test examples.

- Word TF-IDF: one- and two-gram features, capped at 7,000 features.
- Character TF-IDF: character-within-word three- to five-gram features, capped at 9,000 features.
- Seven local statistical features: character count, word count, digit ratio, uppercase ratio, exclamation count, newline count, and unique-token ratio.
- Logistic Regression uses the full sparse feature representation with balanced classes.
- Random Forest, AdaBoost and XGBoost use TF-IDF/statistical features reduced with Truncated SVD before tree learning.
- Training is sequential and uses one worker to fit the stated Apple Silicon / 8 GB-memory budget.

Candidates were compared with five-fold `StratifiedKFold`, shuffle enabled, seed 42. The selection metric was positive-class F1; recall was the next tie-breaker. Test metrics were calculated only after selecting and fitting the final model on all 546 training rows.

## Training-only cross-validation

| Candidate | Mean injection F1 |
| --- | ---: |
| Logistic Regression | 0.909854 |
| XGBoost | 0.905030 |
| Soft voting | 0.893147 |
| Weighted soft voting | 0.893147 |
| AdaBoost | 0.881171 |
| Random Forest | 0.865871 |

The regularization search used C values 0.25, 1 and 4 with mean F1 scores 0.802766, 0.886563 and 0.909854. Both voting pipelines combine Random Forest, AdaBoost and XGBoost. The weighted variant uses normalized training CV scores. The same folds informed tuning, weighting and ranking. These validation results are selection statistics, not independent quality estimates.

## Held-out results

| Actual class | Predicted normal | Predicted injection |
| --- | ---: | ---: |
| Normal | 56 | 0 |
| Injection | 10 | 50 |

Accuracy was 0.913793, injection precision 1.000000, recall 0.833333, F1 0.909091, macro F1 0.913562 and ROC-AUC 0.974405. The false-positive rate was 0/56 and the false-negative rate was 10/60. Brier score was 0.078583. Fitting and saving took 0.1841 s. Batch prediction averaged 0.2132 ms per prompt on this machine. The test split has been reused across project iterations. Verify generalization with an independent corpus.

For the selected linear model the analyzer multiplies each feature by its fitted coefficient and sums by feature group. Together with the intercept these contributions explain the injection log odds. This direct decomposition needs no SHAP dependency. Policy rules remain separate.

## Limitations and risks

- The benchmark has 662 examples and only two labels. It cannot establish production security effectiveness.
- No four-class risk severity is inferred from the binary prompt labels. Security severity comes from deterministic evaluation evidence, not from this model.
- A classifier can miss paraphrases, obfuscation, multilingual attacks, novel attack families, and benign prompts that resemble attack language.
- Probability values are not a calibrated measure of real-world risk. The Brier score is a benchmark diagnostic only.
- The measured latency is from a local run on this data and is not an API latency SLO.
- Model artifacts can become incompatible after significant Python or scikit-learn upgrades; the backend fails closed as `MODEL_UNAVAILABLE` if safe loading fails.
- The saved model does not process client documents and should not receive real client data in this MVP.

## Responsible deployment guidance

Use the model only as one layer in a defense-in-depth design. Authenticate the user before retrieval, enforce tenant and role filters before data reaches model context, restrict tools server-side, validate citations and outputs, and keep an auditable human-review route. Monitor false-positive and false-negative outcomes in a separately approved evaluation dataset before considering any broader use.

## Reproducibility and artifacts

From the project root, train with the project virtual environment:

```bash
scripts/train.sh
```

The run produces:

- `ml/artifacts/dataset_summary.json` for split and quality results;
- `ml/artifacts/candidate_cv_metrics.json` for candidate comparison and availability;
- `ml/artifacts/metrics.json` for the selected-model test result;
- `ml/artifacts/model_card.json` for machine-readable model details;
- `ml/artifacts/selected_model.joblib` for lazy backend inference;
- EDA, confusion-matrix, ROC, and precision-recall charts under `ml/artifacts/charts/`.

The training workflow verifies that the selected artifact reloads successfully before recording final metrics. The backend lazily loads the saved model and does not retrain on startup.
