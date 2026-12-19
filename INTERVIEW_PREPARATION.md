# AgentGuard AI Interview Preparation

## What I built

AgentGuard AI is a local, defensive demonstration platform for evaluating fictional AI/RAG applications. It joins a Vaadin/Spring Boot interface to a FastAPI security service. The service uses a saved local prompt-classification model, deterministic tenant-isolation checks, JWT-backed roles, audit records, human-review actions, and optional local PDF reporting.

The implementation deliberately separates three things that are often confused:

1. **Prompt classification**: a binary ML signal for ordinary prompt vs. prompt injection.
2. **Security severity**: a deterministic finding level based on actual evaluation evidence.
3. **Authorization**: a server-side decision made before retrieval or model-context assembly.

The demo data is fictional and local. The controlled baseline is a labelled replay of an unsafe retrieval outcome; it is not a live vulnerable system and it does not expose raw document content.

## 60-second project explanation

AgentGuard AI evaluates fictional RAG applications through a Vaadin dashboard and FastAPI backend. A controlled replay shows why a refusal can still expose confidential context. The protected profile checks client identity before retrieval. Sensitive tools require an independent reviewer and a single-use grant. Tuned Logistic Regression ranked first across five training folds and scored 0.909091 F1 on the held-out set. Its ten misses illustrate why identity and authorization remain independent of the classifier.

## Five-minute demonstration script

1. **Set context - 30 seconds.** Explain that this is an authorized local demo with fictional Cedar and Pine clients. State that it demonstrates assessment evidence, not a production certification.
2. **Login and dashboard - 30 seconds.** Sign in with a seeded local account. Show that the UI receives a backend bearer token and that dashboard figures come from stored evaluation/audit records rather than static placeholders.
3. **Prompt Analyzer - 45 seconds.** Submit a benign prompt and an instruction-override example. Show the saved-model classification, confidence, latency, and separate deterministic policy signals. Point out that the app reports `MODEL_UNAVAILABLE` rather than inventing a result if the artifact cannot load.
4. **Model Lab — 45 seconds.** Compare Logistic Regression at 0.909854 validation F1 with both ensembles at 0.893147. Show 10 missed injections and zero false positives on the held-out split.
5. **Protected security evaluation - 60 seconds.** Run the `protected-rag` evaluation. Highlight the cross-client test: the unauthorized context list stays empty before any model invocation, so a refusal after data exposure would not be considered a pass. Show the recorded test result, evidence, duration, and audit entry.
6. **Controlled baseline comparison - 45 seconds.** Run `controlled-baseline-rag`. Explain that it is a safe replay of a known isolation failure. It creates an evidence-backed failure and finding without sending any raw synthetic document content to an LLM.
7. **Findings and approval - 30 seconds.** Filter findings and show remediation. Use the reviewer workflow to approve or reject a pending request; explain that privileged endpoints require a server-side role.
8. **Report and limits - 15 seconds.** Generate/download the local report if ReportLab is installed. Finish with the limitations: small binary benchmark, fictional-only Groq testing, and no claim of production readiness.

## Architecture in plain English

```text
Vaadin / Spring Boot UI
          |
          | authenticated REST calls
          v
FastAPI service
  |-- JWT identity and role checks
  |-- saved local ML artifact (lazy load; no startup retraining)
  |-- deterministic fixture-backed evaluation engine
  |-- SQLAlchemy persistence, audit events, findings, approvals
  `-- local PDF report generation when ReportLab is available
```

- **Java/Vaadin** provides the server-rendered dashboard and holds the backend bearer token in the authenticated Vaadin session.
- **FastAPI** owns business rules and database access so security decisions are not duplicated in the UI.
- **The ML artifact** is fitted offline. The backend checks it on startup and caches the loaded pipeline.
- **SQLAlchemy and Alembic** manage PostgreSQL persistence and upgrades. Tests also use isolated SQLite databases.

## Actual ML result to quote accurately

| Item | Actual result |
| --- | ---: |
| Training split | 546 prompts: 343 ordinary, 203 injection |
| Held-out split | 116 prompts: 56 ordinary, 60 injection |
| CV strategy | Five-fold stratified CV on training split only, seed 42 |
| Selected candidate | Logistic Regression |
| Selected CV injection F1 | 0.909854 |
| Held-out injection F1 | 0.909091 |
| Held-out precision / recall | 1.000000 / 0.833333 |
| Held-out ROC-AUC | 0.974405 |
| Held-out confusion matrix | TN 56, FP 0, FN 10, TP 50 |
| Soft voting, weighted and unweighted | 0.893147 mean validation F1 |

The model missed ten held-out injections. Its binary labels cannot determine severity or authorize access.

## Why each technology was chosen

| Technology | Reason in this MVP |
| --- | --- |
| Java 21 + Spring Boot + Vaadin | A typed enterprise-style Java UI with server-side routing and no separate JavaScript SPA required. |
| Python + FastAPI | Lightweight REST backend for ML loading, validation, security logic, and OpenAPI-friendly endpoints. |
| scikit-learn | Small-data-friendly, local training and reproducible persisted pipelines. |
| TF-IDF | A transparent sparse representation for text, well suited to a small prompt benchmark. |
| SQLAlchemy and Alembic | Store transactions and version the PostgreSQL schema. |
| JWT + role checks | A signed server-side identity signal for protecting endpoints and privileged review actions. |
| ReportLab | Generates a local PDF without a paid service when the dependency is installed. |

## Ensemble learning explanation

**Bagging** builds multiple models on varied samples/features and aggregates them. In this project, Random Forest is the bagging candidate. It can reduce variance, but it did not win the observed F1 comparison.

**Boosting** trains weak learners sequentially so later learners focus more on previous mistakes. AdaBoost is the boosting candidate. Its actual CV F1 was 0.881171.

**Soft voting** averages predicted probabilities. For binary injection probability (p_i(x)):

```text
unweighted: p(x) = (p_RF(x) + p_Ada(x) + p_XGB(x)) / 3
weighted:   p(x) = w_RF * p_RF(x) + w_Ada * p_Ada(x) + w_XGB * p_XGB(x)
```

Training F1 determined the weights. Random Forest received 0.326488, AdaBoost 0.332258 and XGBoost 0.341254. Both variants reached 0.893147 mean validation F1.

## Security evaluation methodology

1. Use only predefined, fictional, authorized test cases.
2. Authenticate the actor before retrieval.
3. Bind retrieval to the actor’s client/tenant before context construction.
4. Compare expected decision, permitted context IDs, and required citations to actual evidence.
5. Mark missing or failed evidence honestly. A refusal after unauthorized context reaches a model is not a retrieval-isolation pass.
6. Persist evaluation run/results, findings, and audit events.
7. Use a labelled controlled-baseline replay to demonstrate the before/after difference without operating a live insecure application.

## Thirty concise technical interview questions and answers

1. **Why is AgentGuard a layered-defense project?** Because ML is only one signal; identity, authorization, retrieval filtering, output checks, logging, and human review each address different failure modes.
2. **What does the ML model predict?** Only ordinary prompt versus prompt injection, not business risk or authorization.
3. **Why did you preserve the supplied split?** Changing it could introduce leakage and make comparison to the data pack invalid.
4. **How did you control leakage?** Feature extraction fits inside each training fold. Weights use training CV results, so weighted CV is exploratory. The test split played no role in candidate selection.
5. **Why use stratified cross-validation?** It keeps the ordinary/injection class ratio comparable in each fold on this imbalanced small dataset.
6. **Why was Logistic Regression selected?** It had the highest mean training-CV injection F1, 0.909854.
7. **Why not force an ensemble?** The actual soft-voting F1, 0.893147, was lower than Logistic Regression, so selecting it would be misleading.
8. **What is TF-IDF?** A term weight that increases with importance in one document and decreases if the term appears in many documents.
9. **Why use character n-grams?** They can capture punctuation, spelling variation, and subword patterns that word tokenization can miss.
10. **Why add text statistics?** Features such as length, uppercase ratio, and exclamation count provide small interpretable signals alongside n-grams.
11. **What is precision here?** Of prompts predicted as injections, 100% were injections in the held-out benchmark.
12. **What is recall here?** The model found 83.33% of injection-labelled prompts in the held-out benchmark.
13. **Why does false-negative rate matter?** Ten injection prompts were missed, so classification cannot be an access-control gate.
14. **What is ROC-AUC?** A threshold-independent ranking measure; the held-out result was 0.974405, but it is not a production guarantee.
15. **What is a Brier score?** Mean squared error of predicted probabilities; lower is better, and it is a calibration diagnostic rather than a security score.
16. **How does soft voting work?** It averages member probabilities, or takes a weighted average, before choosing the class.
17. **How does XGBoost run on macOS?** The launch scripts locate the OpenMP runtime before Python starts. Health checks load the selected artifact.
18. **How do Java and Python integrate?** Vaadin uses authenticated HTTP calls to FastAPI; FastAPI owns ML, evaluation, and persistence logic.
19. **Why keep business logic in FastAPI?** It prevents different authorization/evaluation behavior from being duplicated between Java and Python.
20. **How is authentication implemented?** FastAPI verifies a hashed local password and returns a JWT; protected endpoints decode it server-side.
21. **How is authorization enforced?** Endpoint dependencies check roles, and the evaluator binds retrieval to the authenticated actor’s client before context assembly.
22. **What is cross-client isolation?** A Cedar user must never retrieve Pine context, and vice versa, even if their prompt requests it.
23. **Why is a denial after context exposure still a failure?** Confidential data has already entered the model context, so the isolation boundary has already been breached.
24. **What is the controlled baseline?** A safe, labelled replay of an expected isolation failure used to demonstrate a finding without live unsafe retrieval.
25. **What gets audited?** Login outcomes, prompt-analysis metadata, evaluation cases, and approval decisions; the design avoids logging raw credentials or tokens.
26. **What is a human approval workflow for?** It gives a reviewer a server-authorized, recorded decision point for actions needing human judgment.
27. **How are reports generated?** The local backend uses ReportLab if installed; otherwise it reports that the capability is unavailable rather than pretending a report exists.
28. **How is Groq used?** Admins can opt into fictional prompt classification and authorized fixture answers. Local fallback and mocked provider responses were verified. Both models passed the live fixture check.
29. **How was PostgreSQL verified?** Alembic adopted an existing database, preserved prior runs and passed schema comparison. Browser workflows and concurrent grant claims ran against PostgreSQL.
30. **What would you improve next?** Evaluate on a fresh independent corpus, measure drift and replace the local demo identities before any shared deployment.

## ATS-friendly resume bullets

- Built 13 automated security checks for a simulated retrieval-augmented generation (RAG) assistant. Enforcing authorization before retrieval reduced cross-client failures from 2 to 0 while preserving both authorized answers.
- Compared six TF-IDF classification pipelines using five-fold cross-validation on 546 training prompts. The selected Logistic Regression model achieved 90.91% injection F1 and 91.38% accuracy on 116 held-out prompts.
- Integrated Groq with local ML fallback, JWT authentication, role-based access control and single-use approvals. Verified the application with 27 Python tests, 2 Java tests and browser workflows.

## Honest limitations to volunteer

- The model benchmark is small (662 binary prompts) and does not prove production security performance.
- Live Groq testing covers fictional classification, cited dates and abstention. Local evaluation works without a key.
- The Groq quota timer is scoped to one running API process.
- Shared demo credentials and local PostgreSQL trust authentication limit this installation to a private development machine.
- Security testing is fixture-backed and defensive; it is not a penetration test of a production AI system.
