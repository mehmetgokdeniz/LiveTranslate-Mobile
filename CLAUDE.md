# CLAUDE.md — LiveTranslate Mobile Constitution

Always read [`AGENTS.md`](./AGENTS.md) and [`docs/README.md`](./docs/README.md) before modifying code.

## Non-Negotiable Rules
- **Single Source of Truth:** All domain terms (`docs/GLOSSARY.md`), business formulas (`docs/01_PRD.md`), API/WS contracts (`docs/02_TRD_TECHNICAL_SPEC.md`), FSMs (`docs/03_APPFLOW.md`), schemas (`docs/04_DATABASE_SCHEMA.md`), UI tokens (`docs/05_UI_UX_DESIGN.md`), RBAC (`docs/09_RBAC_PERMISSIONS.md`), and errors (`docs/ERROR_CATALOG.md`) are strictly binding.
- **Zero Code Without Ready Gate:** Respect `docs/.spec-state.json`. If `"status": "IN_PROGRESS"`, do not edit application source files.
- **Dual-Stack Discipline:** Follow `docs/06_CODING_RULES.md` (`Python 3.12 + mypy --strict + Pydantic v2 + SQLAlchemy 2.0 Async` AND `Kotlin 2.x + Compose + Hilt + Room + NDK libopus + ONNX Silero VAD`, `<= 200` lines per file, zero `!!`, zero `Any`, zero raw audio persistence).
- **Sequential Vertical Slices:** Implement `docs/07_IMPLEMENTATION_PLAN.md` strictly slice-by-slice (`Slice 0..8`).
- **Mandatory Verification:** Run `./scripts/verify.ps1` (Windows) or `./scripts/verify.sh` (Unix) and ensure exit code `0` before marking any checkbox `[x]`.
- **Closing Report:** Report **Done / Remaining / Global Progress (%)** at the end of every slice.
