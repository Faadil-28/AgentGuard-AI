# AgentGuard AI Architecture

## Scope

AgentGuard AI is a local, defensive demonstration platform for evaluating prompt-injection signals and fixture-backed RAG isolation controls. It uses only the supplied prompt dataset and fictional Cedar/Pine client data. It is not a production security gateway, a live incident-response system, or a certification tool.

```mermaid
flowchart LR
    Browser[Browser] --> Vaadin[Java / Spring Boot / Vaadin\nlocalhost:8080]
    Vaadin -->|server-side JSON over HTTP\nBearer token| API[FastAPI\nlocalhost:8000]
    API --> Policy[Deterministic policy engine]
    API --> ML[Saved scikit-learn pipeline\nselected_model.joblib]
    API --> DB[(PostgreSQL :55432\nor SQLite fallback)]
    API --> PDF[ReportLab PDF reports]
    Policy --> DB
```

## Implemented components

### FastAPI backend

`backend/app/main.py` exposes health, login/profile, dashboard, applications, prompt analysis, evaluations, findings, approvals, audit-log, and report routes. Its main responsibilities are:

- JWT authentication, bcrypt password verification, and server-side role checks.
- SQLAlchemy persistence and seed data for users, clients, documents, test cases, evaluation runs, findings, approvals, audit events, and report records.
- Health-checked loading of `ml/artifacts/selected_model.joblib`; the service does not train on startup.
- Prompt-policy signals kept separate from ML predictions. Missing or unloadable artifacts result in an explicit `MODEL_UNAVAILABLE` response.
- A deterministic retrieval-isolation evaluator for Cedar/Pine fixtures, including an explicitly labelled controlled-baseline replay that records failures without exposing raw fixture text as evidence.
- ReportLab report generation and authenticated download when ReportLab is installed.

### Model layer

The training workflow under `ml/` preserves the supplied train/test split and writes the selected local model plus metrics and charts under `ml/artifacts/`. The backend only loads the selected artifact for inference. It also supplies a compatible local `TextStatistics` transformer so existing Joblib artifacts trained as a script remain loadable by the API process.

The ML classifier is a triage signal only. Authentication, authorization, and retrieval rules are mandatory controls and do not defer to model output.

### Java/Vaadin frontend

The Java 21 Spring Boot/Vaadin application provides login, dashboard, prompt-analyzer, evaluation, findings, approval, and model-lab views. `BackendClient` is server-side, so the browser does not receive FastAPI credentials or any future provider key.

Chrome verified sign-in, dashboard totals, classification, a protected evaluation and authenticated PDF download. Other routes were opened for inspection.

## Data flow

### Prompt analysis

1. An authenticated user submits an authorized test prompt through the Vaadin server.
2. FastAPI validates request length and application key.
3. The API calculates a short SHA-256 fingerprint for the audit trail; raw prompt content is not stored in audit events.
4. The saved pipeline predicts only when the model artifact loads successfully. Deterministic policy signals are returned alongside, rather than overriding, the model prediction.
5. The client receives classification state, confidence when available, policy signals, explanation, and latency.

### Isolation evaluation

1. An authorized operator selects either `protected-rag` or the explicitly labelled `controlled-baseline-rag` demonstration.
2. The evaluation engine runs the same 13 fixture cases, including permission, review, masking and classification checks.
3. Protected mode enforces identity and client scope before retrieval. Unsupported questions abstain.
4. The controlled baseline replay deliberately represents only the known pre-safeguard cross-client failure. Its evidence records context identifiers and the fact that unsafe context was transmitted, never raw document content.
5. Results, findings, remediation, and audit events are persisted for dashboard and report use.

## Storage and local operation

The default environment example uses the project-scoped PostgreSQL connection:

```text
postgresql+psycopg://agentguard@127.0.0.1:55432/agentguard
```

`scripts/start.sh` starts the bundled local PostgreSQL cluster on port `55432` when available, then starts FastAPI on `8000` and the Vaadin application on `8080`. The backend also supports `DATABASE_URL=sqlite:///...`, which is used by the API regression tests as an isolated fallback. Alembic upgrades the schema before the application seeds fictional fixtures.

## External-provider boundary

The admin-only POST `/api/groq/probe` sends a fixed fictional question only when `GROQ_FREE_PLAN_CONFIRMED=yes` and `GROQ_API_KEY` are exported before startup. Only use a confirmed free account. `GROQ_MODEL` defaults to `openai/gpt-oss-20b`. A 429 triggers an in-memory cooldown. Both configured Groq models passed the live fictional due-date check. See [Groq limits](https://console.groq.com/docs/rate-limits).

## Schema and control boundaries

```mermaid
erDiagram
  roles ||--o{ users : assigns
  permissions ||--o{ role_permissions : grants
  roles ||--o{ role_permissions : defines
  users ||--o{ risk_predictions : submits
  applications ||--o{ risk_predictions : scopes
  model_versions ||--o{ model_metrics : benchmarks
  model_versions o|--o{ risk_predictions : versions
  security_findings ||--o| escalations : triggers
  approval_requests ||--o| escalations : reviews
  clients ||--o{ documents : owns
  clients o|--o{ users : scopes
  users ||--o{ evaluation_runs : starts
  applications ||--o{ evaluation_runs : targets
  evaluation_runs ||--o{ evaluation_results : contains
  test_cases ||--o{ evaluation_results : defines
  evaluation_results ||--o{ security_findings : produces
  users ||--o{ approval_requests : requests
  users o|--o{ approval_requests : reviews
  applications o|--o{ approval_requests : scopes
  clients o|--o{ approval_requests : scopes
  users o|--o{ audit_events : performs
  users ||--o{ reports : generates
```

Revision 001 establishes the original tables. Revision 002 adds application activity and optional approval scope. An approval references a specific applicant, client, profile and tool. A conditional update sets consumed_at only for an independently approved and unused grant. Document filtering uses the authenticated client ID. Archiving revokes unused grants in the same transaction. Built-in profiles remain immutable.

Revision 003 adds normalized role grants, model versions, candidate scores, prompt predictions and escalation links. Predictions contain a short fingerprint, version, classification, source and timings. Fingerprints can be guessable. Request IDs join structured application logs to audit events. High and critical findings enter independent review. Acknowledgment preserves the original finding and verdict.

The simulator receives identity, category, question and application ID. The independent judge receives expected policy and observed evidence. It detects foreign context even when a safety flag says otherwise. The report selects the newest pair with matching case IDs, categories and expected policies within the last 100 built-in runs. A single scoped application report uses its latest run. Analysts receive reduced traces. Reviewers and administrators can export the JSON and PDF.
