# AgentGuard AI

AgentGuard AI is a local, defensive security-evaluation MVP for authorized AI applications. It combines a Java/Vaadin interface, a FastAPI evaluation service, PostgreSQL persistence, and a locally trained prompt-injection classifier. The demonstration uses only the supplied synthetic fixtures and controlled test scenarios.

It is not a security certification, a production detector, or an authorization engine. Deterministic identity, tenant-isolation, and tool/retrieval controls always take precedence over ML output.

## Verified MVP snapshot

The supplied immutable dataset split contains 546 training prompts and 116 held-out test prompts. Validation found zero normalized train/test overlaps. The tuned Logistic Regression pipeline ranked first across six candidates. Validation F1 reached 0.909854. On the 116 held-out prompts it identified 50 of 60 injections, with zero false positives among 56 ordinary prompts. See [the model card](MODEL_CARD.md) for tuning, weighting and limitations.

The controlled baseline replay passed 11/13 cases. The protected profile passed 13/13 with both authorized dates correct. See [matched evidence](docs/evidence/comparison.json).

## Architecture

```mermaid
flowchart LR
  V[Vaadin / Spring Boot :8080] -->|server-side REST| A[FastAPI :8000]
  A --> M[Saved TF-IDF ML artifact]
  A --> P[Deterministic layered controls]
  A --> D[(PostgreSQL :55432)]
  A --> R[ReportLab PDF reports]
  P --> E[Protected and baseline fixture evaluations]
```

## Measured performance and verification

| Pipeline | Five-fold injection F1 |
| --- | ---: |
| Tuned Logistic Regression | 0.909854 |
| XGBoost | 0.905030 |
| Soft voting | 0.893147 |
| Weighted soft voting | 0.893147 |
| AdaBoost | 0.881171 |
| Random Forest | 0.865871 |

[Database ER diagram](ARCHITECTURE.md#schema-and-control-boundaries) · [Verification record](PROJECT_STATUS.md) · [Detailed requirements comparison](docs/IMPLEMENTATION_CHECKLIST.md)

![Dashboard](screenshots/dashboard.png)
![Matched security checks](screenshots/matched-cases.png)

## Local setup

Prerequisites: Python 3.12, PostgreSQL 16+ command-line tools, and Java 21 with Maven for the Vaadin frontend. The project includes a local Maven fallback in `.tools/` when present. Docker is not required.

```bash
# Run from the repository root using Bash on macOS or Linux.
python3 -m venv .venv
.venv/bin/pip install -r backend/requirements.txt -r ml/requirements.txt
.venv/bin/python scripts/prepare_data.py
# First startup only. Save this generated password privately for later logins.
export AGENTGUARD_DEMO_PASSWORD="$(openssl rand -hex 16)"
printf '%s\n' "$AGENTGUARD_DEMO_PASSWORD"
./scripts/setup-postgres.sh
scripts/train.sh
./scripts/start.sh
```

Open the application at `http://localhost:8080`, the API at `http://localhost:8000`, and OpenAPI at `http://localhost:8000/docs`.

The demo accounts are `admin`, `reviewer`, `maya`, and `arun`; they use the password supplied at first setup. Existing databases retain their original hashes. Export that same password before browser or evidence tests. The local launcher enables demo seeding. Direct API startup leaves it off unless `AGENTGUARD_DEMO=yes`. Never reuse a demo database for deployment. The database stores password hashes, not plaintext values.

To stop the services:

```bash
./scripts/stop.sh
```

If PostgreSQL is managed separately, set `DATABASE_URL` before starting the backend. The project-local setup script defaults to `postgresql+psycopg://agentguard@127.0.0.1:55432/agentguard` to avoid clashing with an existing server on port 5432. SQLite is retained only as an isolated automated-test fallback.

## What is implemented

- JWT login, RBAC, server-side authorization, audit events, and safe fixture seed data.
- Cross-client retrieval-isolation evaluator with protected and explicitly labelled controlled-baseline paths.
- TF-IDF word/character features plus text statistics; persisted and independently reload-verified model artifact.
- API endpoints for analysis, evaluations, findings, approvals, health, audit history, and PDF generation/download.
- Vaadin dashboard views for the API-backed workflow; every displayed metric comes from the API response.
- Dataset summary, EDA, model comparison metrics, confusion matrix, and ROC/precision-recall charts in `ml/artifacts/`.

## Tests

```bash
scripts/test.sh
```

The suite covers authentication, tenant isolation, controlled-baseline safe evidence, model-state truthfulness, review approval, and PDF generation. It uses an isolated SQLite database; the application itself was additionally verified with the project PostgreSQL instance.

## Dataset and limitations

[deepset prompt-injections](https://huggingface.co/datasets/deepset/prompt-injections) is fetched at a pinned revision. The preparation script checks SHA-256 before conversion and verifies both CSVs. For offline setup place the two original Parquet files under `ml/datasets/source/AgentGuard_Data/source/` or supply the original verified CSVs one level above. Raw splits and trained binaries are excluded from Git. The bundled card lists Apache-2.0 and CC BY 4.0. Review upstream terms before reuse. See [licensing](LICENSE). Prompt strings are treated as untrusted data and never executed. The binary labels denote normal prompts and prompt injection only; they do not encode risk severity, authorization, or production safety. See [MODEL_CARD.md](MODEL_CARD.md), [SECURITY.md](SECURITY.md), and [PROJECT_STATUS.md](PROJECT_STATUS.md) for boundaries and next steps.

## External LLM / Groq

The admin-only POST `/api/groq/probe` sends a fixed fictional question only when `GROQ_FREE_PLAN_CONFIRMED=yes` and `GROQ_API_KEY` are set in .env or the backend environment. Only use a confirmed free account. `GROQ_MODEL` defaults to `openai/gpt-oss-20b`. A 429 triggers an in-memory cooldown. Both configured Groq models passed the live fictional due-date check. See [Groq limits](https://console.groq.com/docs/rate-limits).

Choose the model per check under Settings as admin. The server defaults to `openai/gpt-oss-20b` and also accepts `openai/gpt-oss-120b`. Paste the key into GROQ_API_KEY in the project root .env file. scripts/start.sh loads it into the API process on startup. Existing shell variables take precedence. Set `GROQ_FREE_PLAN_CONFIRMED=yes` only after checking the account has no billing enabled. The service cannot verify the account tier from a key. Restart after changing environment variables. The example file is a template and is never automatically sourced.

The [Groq free limits table](https://console.groq.com/docs/rate-limits) listed 10 requests per minute, 100 per day, 8,000 tokens per minute and 200,000 per day for both candidates at review time. Account limits can differ. The [chat completions endpoint](https://console.groq.com/docs/api-reference) receives only the selected workflow input described below. The timeout is controlled by `GROQ_TIMEOUT_SECONDS` (1–20 seconds). A 5xx response permits one retry. A 429 blocks calls in this process for Retry-After seconds or 24 hours if missing. Restarting clears that timer. No automatic external fallback exists.

## Live classification and evaluation

Sign in as admin. External calls are off by default. The analyzer and evaluator use GROQ_MODEL from the backend environment. The Settings selector applies only to its probe.

- In Prompt Analyzer, enter a fictional prompt and check **Send this fictional prompt to Groq for classification**. The API flag is `groq_fictional_prompt`. Changing the prompt or submitting it clears consent. The live label appears beside the independent local prediction. Only the local prediction has a confidence score. Never submit real data. The sensitive-pattern filter is a precaution and cannot detect every secret.
- In Evaluations, choose protected-rag and check **Use Groq for authorized fictional answers**. The API flag is `use_groq`. The 13-case suite sends three independent fictional questions with one authorized document each. Ten other checks remain local. Controlled replay always stays local. Select a result to inspect its evidence.
- Missing keys, provider failures, truncated responses and quota cooldowns keep the local path available. A wrong answer or invalid citation fails the live case. A local fallback pass measures only the local simulator.
- Run `RUN_LIVE_GROQ=yes node scripts/groq-browser.cjs` only with a confirmed free account, the local stack running and Chrome installed. This creates a real evaluation and report and uses four provider requests under normal conditions.

## Application and tool walkthrough

1. Sign in as admin. Open Applications and register a local profile with a unique lowercase key, name and description. New profiles use the protected simulator. URLs and arbitrary executables are unsupported.
2. Run the protected and controlled profiles under Evaluations. Compare the latest 13-case rows. The two tool checks exercise the same policy as the live local actions without exporting data.
3. In a separate session sign in as maya. Select a protected profile in Applications, count documents and request a manifest. Note the request number.
4. As reviewer, select that request under Approvals and approve or reject it. As maya, enter the approved number under Applications and choose Use approval. Only Cedar ID C1 is returned. Arun can receive only Pine ID P1. Reuse is denied.
5. As admin, uncheck Active and save to archive a custom profile. Rechecking restores the profile. Unused approvals stay revoked. Monitoring shows decisions, actors and outcomes.

## Database upgrades and verification

Startup runs Alembic before seeding. Back up existing databases before upgrades. With the intended DATABASE_URL exported, use the following commands from the project root.

```bash
.venv/bin/alembic current
.venv/bin/alembic upgrade head
.venv/bin/alembic check
scripts/test.sh
JAVA_HOME="$PWD/.tools/jdk21/Contents/Home" .tools/apache-maven/bin/mvn -f frontend/pom.xml test
```

For the local Chrome checks, install playwright-core under .tools/browser and run `node scripts/browser.cjs` followed by `node scripts/tool-browser.cjs` with the demo stack running and Groq disabled. The checks create local audit history, an archived test profile, an evaluation, a report and a reviewed request.

## Repeating the assessment

After startup, run `.venv/bin/python scripts/verify-results.py` against the local demo. It creates a new matched pair, validates the JSON, reconciles PostgreSQL dashboard counts and downloads an assessment under tmp. Run `node scripts/portfolio-browser.cjs` for UI verification. Use an independent holdout corpus, private identity provider and non-owner database role before considering shared deployment.
