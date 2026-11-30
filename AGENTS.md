# LiveTranslate Mobile — Project Constitution (`AGENTS.md`)

You are working on **LiveTranslate Mobile** (`android-app/` + `backend/` monorepo). Every file in [`docs/`](./docs/README.md) is the **mandatory Single Source of Truth**. Zero improvisation is permitted.

## Mandatory Reference Suite
Before modifying or creating any file, consult the relevant specification:
- [`docs/GLOSSARY.md`](./docs/GLOSSARY.md) — Canonical identifiers & enums (obey forbidden synonyms!)
- [`docs/01_PRD.md`](./docs/01_PRD.md) — Business invariants, modules & exact formulas
- [`docs/adr/0001-stack-and-architecture.md`](./docs/adr/0001-stack-and-architecture.md) — Architecture decisions
- [`docs/02_TRD_TECHNICAL_SPEC.md`](./docs/02_TRD_TECHNICAL_SPEC.md) — REST, `/v1/stream` WS contracts, ACID transactions
- [`docs/03_APPFLOW.md`](./docs/03_APPFLOW.md) — Routes, FSMs (including forbidden transitions), sequences
- [`docs/04_DATABASE_SCHEMA.md`](./docs/04_DATABASE_SCHEMA.md) — PostgreSQL 16 DDL, Room SQLite, DataStore
- [`docs/05_UI_UX_DESIGN.md`](./docs/05_UI_UX_DESIGN.md) — OLED Dark-First Design Tokens, Overlay geometry, screens
- [`docs/06_CODING_RULES.md`](./docs/06_CODING_RULES.md) — Stack guardrails & folder layout
- [`docs/07_IMPLEMENTATION_PLAN.md`](./docs/07_IMPLEMENTATION_PLAN.md) — Sequential Vertical Slices (`Slice 0..8`)
- [`docs/08_TESTING_STRATEGY.md`](./docs/08_TESTING_STRATEGY.md) — Testing pyramid & 100% coverage zones
- [`docs/09_RBAC_PERMISSIONS.md`](./docs/09_RBAC_PERMISSIONS.md) — RBAC matrix & anti-IDOR rules
- [`docs/ERROR_CATALOG.md`](./docs/ERROR_CATALOG.md) — Canonical error codes & envelopes
- [`docs/PROD_CONFIG.md`](./docs/PROD_CONFIG.md) — Pre-production security & Play Store audit matrix

---

## The 12 Inviolable Commandments

1. **Zero Weak Types:** Python MUST pass `mypy --strict` (zero untyped `Any` at boundaries). Kotlin MUST strictly avoid `!!` and use immutable `data class` / `sealed interface` with exhaustive `when`.
2. **Strict Boundary Validation:** Every Python API/WS payload and env config MUST use Pydantic v2 (`extra="forbid"`, `strict=True`). Every Android network DTO and user input MUST be strictly validated via `kotlinx.serialization` and domain policies.
3. **Zero Raw Audio Persistence (Privacy Law):** NEVER write captured PCM audio, Opus packets, or screen frames to disk, Room DB, PostgreSQL, Redis, or logs on either Android or Backend.
4. **Integer Speech-Active Metering Only:** All Cloud quotas, balances, grants, and debits MUST be computed strictly server-side as non-negative `int`/`BIGINT` `speech_active_seconds` matching `docs/01_PRD.md` Section 5.1–5.2. Zero client-side quota authority.
5. **ACID Transactions & Row Locking:** Every multi-table PostgreSQL write (registration, quota debit + ledger append, Google Play upgrade + bonus) MUST run inside `async with session.begin():` with `SELECT ... FOR UPDATE` on `user_quotas`.
6. **Real-Time Audio Thread Zero-Allocation:** Never allocate buffers, lock Compose UI, or execute DB/DataStore I/O inside the `20 ms` `AudioRecord` -> `DrmSilenceDetector` -> `SileroVadProcessor` -> JNI `libopus` loop.
7. **Strict UI Token & Overlay Fidelity:** Follow `docs/05_UI_UX_DESIGN.md` exact hex tokens, `PORTRAIT_VERTICAL_VIDEO` (`65%–75%` height, `64 dp` right clearance), `LANDSCAPE_CINEMA` (`85%` width), italic Draft -> solid white Final hierarchy, and `FLAG_NOT_TOUCHABLE` Click-Through Lock.
8. **Modularity Cap (`<= 200` Lines):** Keep every Compose screen/component, ViewModel, FastAPI router, and service file `<= 200` lines. Business logic is strictly banned from UI views and HTTP routers.
9. **Multi-Tenant Anti-IDOR Isolation:** Scope every Cloud repository query strictly by authenticated JWT `sub` (`user_id`), return `404 RESOURCE_NOT_FOUND` on cross-tenant access, and verify `resume_session_id` ownership in Redis.
10. **Mandatory 100% Coverage on Critical Zones:** Every domain formula, DRM 150-frame detector, Ring Buffer FIFO, Silero 512<->320 adapter, FSM (including forbidden transitions), RBAC guard, and LLM `2,500 ms` fallback MUST have passing unit/integration tests.
11. **Strict Sequential Vertical Slices & `verify` Gate:** Execute `docs/07_IMPLEMENTATION_PLAN.md` strictly in order (`Slice 0` -> `Slice 8`). Never start `Slice N+1` or check off a task until the unified `verify` script exits `0` (`ruff + mypy --strict + pytest` AND `ktlintCheck + detekt + testDebugUnitTest + assembleDebug`).
12. **Production Lock (`PROD_CONFIG.md`) & Structured Closing Report:** Never weaken security controls or ship dev mocks; every completed slice MUST end with a structured closing report: **Done / Remaining / Global Progress (%)**.

---

## 6-Step Vertical Slice Execution Protocol

When executing any slice (`spec-slice`):
1. **Specs Review:** Re-read the slice requirements and corresponding sections in `docs/`.
2. **Validation & Models:** Implement Pydantic v2 / `kotlinx.serialization` DTOs and schema migrations (Alembic / Room).
3. **Domain Services & ACID/FSM Logic:** Implement pure business rules, state machines, and transactional services.
4. **Tests First/Alongside:** Write unit & integration tests covering happy paths, edge cases, and forbidden transitions.
5. **Transport & UI Wiring:** Wire FastAPI routers / WebSocket handlers / Android Services / Jetpack Compose screens.
6. **Verify & Report:** Run `./scripts/verify.ps1` (or `./scripts/verify.sh`), update `[x]` checkboxes in `docs/07_IMPLEMENTATION_PLAN.md`, and emit the **Done / Remaining / Global Progress** report.
