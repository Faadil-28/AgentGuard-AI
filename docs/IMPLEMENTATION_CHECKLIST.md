# Requirements review

The pasted request governs the technology and ML task. The eight-page guide provides worked examples. Earlier time targets have been lifted.

| Requirement | Initial audit | Verification target |
| --- | --- | --- |
| 1–8, 20, 23–26 | Native stack present. Java 21 target on JDK 25. | Repeat startup, local version inventory, no external publishing |
| 9–10 | Fixed splits and six pipelines present. Missing tuning and component attribution. | Revalidate archive, tune on training data, reload, compare, inspect curves |
| 11–14, guide 1–5 | Missing independent trace checks, risk rationale and failure states | Matched before/after cases, missing evidence, masking, errors, zero-call identity gate |
| 15–16 | Missing normalized access, prediction and model records | Migration, persisted records, trace IDs, protected endpoint checks |
| 17–18, guide 6 | Limited run comparison and history, no linked escalation | Browser verification including theme and tablet, retest and review |
| 19 | Historical counts combined different runs | Matched cases, charts, evidence, rendered PDF |
| 21–22 | Missing reproducible ML tests and outdated documents | Test inventory, example outputs, updated handoff |
| Guide 7–8 | No independent urgency labels | Keep deterministic severity. Defer separate learned priority until labels exist. |

## Completion evidence

- [x] Requirements 1–8 and 20. Native Java 21, Python and PostgreSQL startup verified. Local Git initialized. Provider requests remain opt-in. No publishing.
- [x] Requirements 9–10. Byte comparison against the archive, stratified tuning, calibration diagnostic, all six candidates, persistence and voting probability tests. [Model card](../MODEL_CARD.md)
- [x] Requirements 11–14 and guide pages 1–5. Simulator separated from expected results. Capture of retrieved IDs, context, citations and counters. Five result states, explicit reasons, independent approval checks and matched reruns. [Comparison](evidence/comparison.json)
- [x] Requirements 15–16. Migration 003, model and prediction history, permission grants, review links, correlation IDs, API model comparison and authenticated exports. [ER diagram](../ARCHITECTURE.md#schema-and-control-boundaries)
- [x] Requirements 17–19 and guide page 6. Eleven Vaadin routes, dashboard history, comparison filter, charts, local theme, finding inspection, reviewer history, JSON download and rendered two-page PDF. [Matched case view](../screenshots/matched-cases.png)
- [x] Requirements 21–26. Automated suites, live and local Chrome workflows, project documentation, interview notes, screenshots, version inventory and reproducible verification scripts. [Results](../PROJECT_STATUS.md)

Design choices and exclusions follow the pasted request. REST replaces the guide's preliminary Jackson file reader. The controlled replay remains local. The separate urgency experiment on guide page 7 requires independently labelled findings. Optional DataMind, EnterpriseQuery, vector search, Docker, LangGraph, Langfuse, Ragas, Isolation Forest and Ollama remain future options. Exact linear contributions explain this model without SHAP. Remote CI was configured but never triggered.
