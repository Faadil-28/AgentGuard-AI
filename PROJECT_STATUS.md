# AgentGuard AI | Verification record

Verified locally on 20 December 2026. The report uses archived runs 12 and 13. The dashboard includes earlier experiments and later browser checks, so its overall pass rate differs.

## Results suitable for a portfolio

| Area | Observed result |
| --- | --- |
| Input integrity | All ten extracted files matched the supplied ZIP byte for byte. The fixed split has 546 training and 116 test prompts with no normalized overlap. |
| Prompt classifier | Six candidate pipelines, five folds. Logistic Regression at C = 4 led with 0.909854 training CV F1. Test accuracy 0.913793, injection F1 0.909091, precision 1.000000, recall 0.833333 and ROC-AUC 0.974405. |
| Security checks | The baseline passed 11/13. The protected simulation passed 13/13. Both answered 2/2 authorized dates. Cross-client failures fell from 2/2 to 0/2. Neither run had missing or error cases. |
| Storage | Alembic 003 preserved all nine prior PostgreSQL runs at upgrade. Schema comparison passed. The dashboard reconciled with 110 passes from 118 results after run 13. |
| Live integration | Chrome verified local prediction, protected fallback, live GPT-OSS 20B classification, 3 authorized Groq answers including abstention, 10 local checks and PDF download. The separate Settings probe also previously verified GPT-OSS 120B. |
| Human review | Separate analyst and reviewer sessions exercised a single-use client-scoped grant. Reuse returned HTTP 403. Automated tests covered rejection, archival, concurrent consumption, redaction and escalation. |
| Local tests | 27 Python tests and 2 JUnit tests passed. The current FastAPI TestClient emitted an HTTPX deprecation warning. |
| Browser | Visited all 11 routes. Verified dashboard, filtered comparison, JSON download, remediation, ROC and precision-recall image, tablet width, dark theme and protected PDF downloads. |

## Local stack and operation

The tested stack used Temurin 21.0.13.1, Maven 3.9.11, Spring Boot 4.2.0, Vaadin 25.4.0, Python 3.12.10, FastAPI 0.168.3, SQLAlchemy 2.1.10, Alembic 1.20.1, PostgreSQL 16.14, scikit-learn 1.10.0, XGBoost 3.4.1 and ReportLab 5.1.3.

Use `scripts/start.sh` and `scripts/stop.sh` from the repository root. The local UI listens on 8080, FastAPI on 8000 and PostgreSQL on 55432. See [setup and Groq opt-in](README.md) and [the audit checklist](docs/IMPLEMENTATION_CHECKLIST.md).

## Limitations and pending work

This is a local portfolio demonstration. The two clients and 13 synthetic cases provide limited coverage. The classifier missed 10 of 60 injections. The same held-out data has been reported across iterations. The optional review-priority learner needs independent labels. No production app, hosted identity system, production database isolation, external deployment, GitHub push or hosted CI run is claimed. The free-plan confirmation relies on the operator. The provider cooldown resets on backend restart. Never use real data or share the local demo credentials.

## Local release verification

The pinned data download reproduced both CSV checksums. Retraining without cached models reproduced the selected classifier and 0.9091 held-out F1. A separate PostgreSQL database migrated on startup with fresh fictional credentials and no Groq key. Its first two runs reproduced 11/13 and 13/13. Chrome verified evidence, JSON export, remediation, model curves, dark tablet layout and approval replay denial. The API generated and downloaded the assessment PDF. The two-page archived case study records the earlier 23-test backend suite. Four release checks now cover configuration, disabled seeding and dataset corruption. The local checks used installed Python packages and Maven dependencies. Hosted CI remains unverified.
