# LiveTranslate Mobile — Specification Suite Index

This `docs/` directory is the **Single Source of Truth** for the **LiveTranslate Mobile** hybrid monorepo (`android-app/` + `backend/`). All engineering, AI-assisted coding, code reviews, and pre-production audits strictly obey these specifications.

## Specification Documents

| # | Document | Purpose |
| :---: | :--- | :--- |
| 0 | [`.spec-state.json`](./.spec-state.json) | SpecForge lifecycle state & coding gate tracker |
| 1 | [`GLOSSARY.md`](./GLOSSARY.md) | Ubiquitous Language (DDD): canonical code/DB identifiers, forbidden synonyms, core enumerations |
| 2 | [`01_PRD.md`](./01_PRD.md) | Product Requirements: vision, hybrid Cloud + Self-Hosted model, personas, invariants, modules, exact mathematical formulas |
| 3 | [`adr/0001-stack-and-architecture.md`](./adr/0001-stack-and-architecture.md) | ADR-0001: Native Android + ONNX Silero VAD + FastAPI Gateway + WhisperLiveKit CUDA architecture decision |
| 4 | [`02_TRD_TECHNICAL_SPEC.md`](./02_TRD_TECHNICAL_SPEC.md) | Technical Spec: architecture diagram, auth/JWT/Argon2id security, REST & `/v1/stream` WebSocket contracts, ACID transactions, env matrix |
| 5 | [`03_APPFLOW.md`](./03_APPFLOW.md) | AppFlow: navigation routes, system surfaces, 4 Finite State Machines (with forbidden transitions), and end-to-end sequence diagrams |
| 6 | [`04_DATABASE_SCHEMA.md`](./04_DATABASE_SCHEMA.md) | Persistence: Cloud PostgreSQL 16 ERD & DDL, Android Room SQLite + FTS4 schema, DataStore preferences, seed guards |
| 7 | [`05_UI_UX_DESIGN.md`](./05_UI_UX_DESIGN.md) | Design System: OLED Dark-First & Light tokens, typography, vertical/landscape floating overlay geometry, Click-Through Lock, screen specs |
| 8 | [`06_CODING_RULES.md`](./06_CODING_RULES.md) | Engineering Standards: strict typing, zero-alloc audio thread rules, canonical folder tree, layer boundaries, verify gate |
| 9 | [`07_IMPLEMENTATION_PLAN.md`](./07_IMPLEMENTATION_PLAN.md) | Sequential Vertical-Slice Roadmap (`Slice 0` through `Slice 8`) with granular checkboxes |
| 10 | [`08_TESTING_STRATEGY.md`](./08_TESTING_STRATEGY.md) | Full Testing Pyramid (`pytest`, `JUnit 5`, `MockK`, `Compose UI`), 100% mandatory coverage zones, fixtures, CLI commands |
| 11 | [`09_RBAC_PERMISSIONS.md`](./09_RBAC_PERMISSIONS.md) | Role Hierarchy (`GUEST_SELF_HOSTED`, `USER_FREE`, `USER_PRO`, `ADMIN`), CRUD matrix, anti-IDOR isolation rules |
| 12 | [`ERROR_CATALOG.md`](./ERROR_CATALOG.md) | Standard REST/WS error envelopes, Android `AppError` hierarchy, categorized error registry & recovery triggers |
| 13 | [`PROD_CONFIG.md`](./PROD_CONFIG.md) | Pre-production security, database, Google Play compliance, GPU ops, binary hardening & rollback audit matrix |

## Root Governance Files
- [`../AGENTS.md`](../AGENTS.md) — Supreme Project Constitution (12 Inviolable Commandments & 6-Step Execution Protocol)
- [`../.cursorrules`](../.cursorrules) — Cursor IDE constitution mirror
- [`../CLAUDE.md`](../CLAUDE.md) — Claude Code constitution mirror
- [`../.env.example`](../.env.example) — Environment variables template (zero real secrets)
- [`../android_canl_video_eviri_mimarisi.md`](../android_canl_video_eviri_mimarisi.md) — Original Turkish technical architecture brief
