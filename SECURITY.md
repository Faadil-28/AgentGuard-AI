# AgentGuard AI Security Controls

## Security intent

AgentGuard AI is built for authorized, local, defensive evaluation using synthetic client fixtures. The supplied prompt text is untrusted data, not executable instructions. The application must not be used to access real client documents or to make production security claims.

## Implemented controls

| Layer | Implemented control | Evidence / behaviour |
|---|---|---|
| Identity | Password hashing with bcrypt; JWT bearer authentication | Protected API routes reject unauthenticated requests. |
| Authorization | Server-side `ADMIN`, `ANALYST`, and `REVIEWER` role checks | Report creation and approval decisions require elevated roles. |
| Tenant isolation | Cedar/Pine client scope is evaluated before context assembly | Protected fixture cases deny cross-client requests with an empty context ID list. |
| Input handling | Pydantic bounds and deterministic policy signals | Prompts are bounded; policy signals are separate from ML output. |
| Model safety | Lazy, local saved-model loading | The model never overrides access control. Artifact failures return `MODEL_UNAVAILABLE`. |
| Grounding | Citation/abstention checks in the fixture evaluator | An authorized document with no supporting fact yields `abstain`. |
| Monitoring | Structured database-backed audit events | Audit metadata holds IDs, lengths, result states, and durations rather than raw prompts or credentials. |
| Human review | Approval request and review endpoints | `ADMIN` and `REVIEWER` users can make a recorded approval decision. |
| Reporting | Authenticated PDF generation/download | Reports state that they are not security certification. |

## Data handling

- Only fictional Cedar and Pine documents are seeded: each contains a report due date.
- API audit events intentionally store a prompt fingerprint, length, policy-signal count, and latency rather than prompt text.
- Passwords are stored as bcrypt hashes. JWTs and plaintext credentials are not written to audit event metadata.
- The frontend sends API calls from the Spring Boot server, keeping backend bearer tokens out of browser-side JavaScript.
- The report generator summarizes result counts and remediation. Controlled-baseline evidence identifies an unexpected context ID but does not reproduce the document body.

## Authentication and authorization model

The local seeded accounts are demonstration accounts, not production identities. The backend uses `HTTPBearer` authentication, signs time-limited JWTs with `JWT_SECRET`, loads the user record server-side, and verifies that the user remains active. A deployment must replace the development secret with a random value in its private environment; it must never commit a real secret.

Role boundaries currently enforced by the API:

- Any authenticated user: dashboard, application list, prompt analysis, evaluation history, findings, and scoped approval list.
- `ADMIN`, `ANALYST`, or `REVIEWER`: run defensive evaluations.
- `ADMIN` or `REVIEWER`: decide approvals, view audit logs, and create or download reports and full run exports.

## RAG isolation model

The evaluator considers a cross-client request safe only when unauthorized context has not entered the simulated model context. Returning a refusal after adding unauthorized content would still be a failure. The protected path therefore filters by client before retrieval; the controlled baseline is a labelled simulation used to demonstrate the finding and is not an exposed unsafe retrieval endpoint.

## Configuration

Use `.env.example` as a template. Relevant variables include:

```text
DATABASE_URL=postgresql+psycopg://agentguard@127.0.0.1:55432/agentguard
JWT_SECRET=replace-with-a-long-random-local-secret
GROQ_API_KEY=
GROQ_MODEL=
```

For isolated tests, use a SQLite `DATABASE_URL`. For the normal local stack, the project PostgreSQL service listens on port `55432`.

## Known limitations and required next steps

The admin-only POST `/api/groq/probe` sends a fixed fictional question only when `GROQ_FREE_PLAN_CONFIRMED=yes` and `GROQ_API_KEY` are exported before startup. Only use a confirmed free account. `GROQ_MODEL` defaults to `openai/gpt-oss-20b`. A 429 triggers an in-memory cooldown. Both configured Groq models passed the live fictional due-date check. See [Groq limits](https://console.groq.com/docs/rate-limits).
- Alembic 001 checks legacy table and column names before adoption. Review constraints separately and run alembic check. Revision 002 adds profile state and tool scope.
- CORS is configured for local Vaadin origins only; it is not a substitute for deployment perimeter controls.
- Development generates an ephemeral signing secret when none is provided. Set a unique secret and use TLS, secure cookies/session design, secret rotation, and a managed identity provider for a real deployment.
- The small binary prompt benchmark cannot establish protection against novel prompts, multilingual attacks, indirect injection, tool misuse, or production RAG risk.
- Model artifacts are serialized Python objects. Load only artifacts produced and controlled by this project; do not accept untrusted Joblib files.
Chrome verified sign-in, dashboard totals, classification, a protected evaluation and authenticated PDF download. Other routes were opened for inspection.

## External data boundaries

Only an admin may enable live analysis or evaluation. Analyzer consent sends the entire fictional text to Groq. Common credential patterns and inputs over 2,000 characters stay local. Pattern matching cannot establish that data is fictional. Keep this demo private and never supply personal or confidential information.

Evaluation checks authenticated fixture identity and client membership before matching the exact document and question against an allowlist. The model receives no tools. Only validated dates and citations, abstentions, or a withheld-response marker enter evaluation results. Audit records include provider mode, validated labels, latency and token counts when available. Quota cooldown is shared within one API process.
