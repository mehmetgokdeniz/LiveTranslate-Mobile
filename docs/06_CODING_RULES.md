# Engineering Standards & Clean Architecture (`06_CODING_RULES.md`)

This project is a dual-stack monorepo (`android-app/` in Kotlin 2.x + Jetpack Compose + C/C++ NDK and `backend/` in Python 3.12 + FastAPI + WhisperLiveKit). Every contributor and AI agent MUST enforce these standards with zero exceptions.

---

## 1. The Golden Coding Commandments

1. **Strict Typing & Null Safety (Zero Weak Types):**
   - **Python (`backend/`):** 100% explicit type annotations on every function signature, variable where non-obvious, and return type. `mypy --strict` MUST pass with zero errors. Ban `Any` and untyped `dict[str, Any]` across module/API boundaries.
   - **Kotlin (`android-app/`):** Native null safety enforced. Strictly ban `!!` (non-null assertion operator) in production code (`detekt` rule `UnsafeCallOnNullableType` enabled). Prefer `sealed interface`, immutable `data class`, and exhaustive `when`.
2. **Strict Boundary Validation:**
   - **Python:** All incoming HTTP/WS payloads and environment variables MUST use **Pydantic v2** with `model_config = ConfigDict(extra="forbid", strict=True)` and `pydantic-settings` for fail-fast startup validation.
   - **Kotlin:** All network JSON decoded via `kotlinx.serialization` (`ignoreUnknownKeys = false` for internal contracts, explicit `@SerialName` matching `docs/GLOSSARY.md`). Validate user inputs (`custom_server_url`, glossary limits, language codes) in Domain UseCases before touching repositories or network.
3. **Ubiquitous Language Fidelity:**
   - Every table, column, JSON field, enum value, Kotlin class, and Python symbol MUST match `docs/GLOSSARY.md`. Forbidden synonyms (`caption`, `minutes_used`, `mic_capture`, `popup`, `partial`) are strictly banned.
4. **Modularity Cap (`<= 200` Lines per File/Component):**
   - No Jetpack Compose screen/component, ViewModel, FastAPI router, or service module may exceed **200 lines**. Decompose complex screens into focused sub-composables in `ui/components/` and complex services into single-responsibility collaborators.
5. **Real-Time Audio Thread Discipline (Android & NDK):**
   - The `AudioRecord` capture loop, `DrmSilenceDetector`, `SileroVadProcessor`, and JNI `libopus` encoder run on a dedicated `Process.THREAD_PRIORITY_URGENT_AUDIO` thread.
   - **ZERO heap allocations** inside the `20 ms` frame loop (pre-allocate `ShortArray(320)` / `ByteArray(512)` reusable buffers). Never perform Room DB writes, DataStore I/O, or Compose state locks directly on the audio thread—bridge asynchronously via bounded lock-free `Channel` / `AudioRingBuffer`.
6. **ACID Transactions & Integer Metering:**
   - All multi-table PostgreSQL mutations (registration + quota grant, session debit + ledger entry, Google Play upgrade + bonus) MUST run inside `async with session.begin():` with `SELECT ... FOR UPDATE` on `user_quotas`.
   - All quota math uses exact `int` (`BIGINT` / `Long`) `speech_active_seconds`. Never use `float` for quotas or billing.
7. **Zero Raw Audio Persistence & Secret Hygiene:**
   - Never write PCM/Opus bytes to files, Room, PostgreSQL, Redis, or logs.
   - Never log JWTs, refresh tokens, `password_hash`, `purchase_token`, `SELF_HOSTED_API_KEY`, or full user transcripts in production structured logs.

---

## 2. Canonical Monorepo Folder Structure

```text
Live Translate/Mobil/
├── AGENTS.md
├── CLAUDE.md
├── .cursorrules
├── .env.example
├── scripts/
│   └── verify.ps1 / verify.sh                 # Unified monorepo verify gate
├── docs/                                      # SpecForge Single Source of Truth
├── android-app/
│   ├── build.gradle.kts
│   ├── settings.gradle.kts
│   ├── gradle/libs.versions.toml              # Version catalog
│   ├── config/detekt/detekt.yml
│   └── app/
│       ├── build.gradle.kts                   # minSdk=29, targetSdk=35, ABI splits
│       └── src/
│           ├── main/
│           │   ├── AndroidManifest.xml
│           │   ├── res/xml/network_security_config.xml
│           │   ├── assets/models/silero_vad_v5.onnx
│           │   ├── cpp/
│           │   │   ├── CMakeLists.txt
│           │   │   └── opus_encoder_jni.cpp   # libopus 20ms 20kbps VBR JNI
│           │   └── java/com/livetranslate/mobile/
│           │       ├── LiveTranslateApp.kt
│           │       ├── MainActivity.kt
│           │       ├── di/                    # Hilt modules (Network, DB, Audio)
│           │       ├── domain/
│           │       │   ├── model/             # Pure Kotlin domain models & enums
│           │       │   ├── fsm/               # SessionStateMachine, UtteranceReducer
│           │       │   ├── policy/            # DrmSilenceDetector, Bandwidth/URL validators
│           │       │   └── usecase/           # StartSession, SyncCloud, ManageGlossary
│           │       ├── audio/
│           │       │   ├── OpusBridge.kt
│           │       │   ├── VadProcessor.kt    # Interface
│           │       │   ├── SileroVadProcessor.kt # ONNX 512-sample <-> 20ms adapter
│           │       │   └── AudioRingBuffer.kt # 150-frame lock-free circular buffer
│           │       ├── service/
│           │       │   ├── AudioCaptureService.kt
│           │       │   ├── FloatingSubtitleService.kt
│           │       │   ├── QuickTranslateTileService.kt
│           │       │   └── MediaProjectionConsentActivity.kt
│           │       ├── network/
│           │       │   ├── ProtocolModels.kt  # kotlinx.serialization strict DTOs
│           │       │   ├── StreamWebSocketClient.kt
│           │       │   ├── GatewayApiClient.kt
│           │       │   └── TokenAuthenticator.kt
│           │       ├── data/
│           │       │   ├── local/
│           │       │   │   ├── SubtitleDatabase.kt
│           │       │   │   ├── dao/
│           │       │   │   ├── entity/
│           │       │   │   ├── UserPrefsRepository.kt
│           │       │   │   └── SecureTokenStore.kt
│           │       │   ├── sync/CloudSyncWorker.kt
│           │       │   └── repository/
│           │       └── ui/
│           │           ├── theme/             # Tokens matching 05_UI_UX_DESIGN.md
│           │           ├── components/        # Reusable <=200 line composables
│           │           ├── overlay/           # OverlaySubtitleBox, OverlayControlPill
│           │           ├── home/
│           │           ├── history/
│           │           ├── library/
│           │           ├── settings/
│           │           └── auth/
│           ├── test/                          # JUnit 5 + MockK + Turbine unit tests
│           └── androidTest/                   # Compose UI & Room instrumented tests
└── backend/
    ├── pyproject.toml                         # Ruff + Mypy strict + Pytest config
    ├── docker-compose.yml                     # Postgres + Redis + Gateway + CUDA Worker
    ├── docker-compose.selfhosted.yml          # One-command RTX PC Self-Hosted stack
    ├── shared/
    │   └── livetranslate_shared/
    │       ├── enums.py                       # Canonical Glossary enums
    │       ├── protocol.py                    # Pydantic v2 WS & ErrorEnvelope DTOs
    │       └── quota_math.py                  # Pure speech-active integer formulas
    ├── gateway/
    │   ├── Dockerfile
    │   ├── alembic.ini
    │   ├── alembic/versions/
    │   └── app/
    │       ├── main.py
    │       ├── core/                          # Settings, Security (Argon2/JWT), Logging, Errors
    │       ├── db/                            # Async engine, SQLAlchemy 2.0 ORM models
    │       ├── repositories/                  # Scoped by authenticated user_id
    │       ├── services/                      # Auth, Quota, Billing, Sync, WorkerRouter
    │       ├── api/v1/                        # Thin FastAPI REST & WS routers
    │       └── scripts/seed.py                # Dev-only with APP_ENV=production guard
    ├── worker/
    │   ├── Dockerfile.cuda
    │   └── app/
    │       ├── main.py                        # WhisperLiveKit WS server & Redis heartbeat
    │       ├── opus_decoder.py                # libopus -> 16kHz PCM16
    │       ├── asr_pipeline.py                # SimulStreaming / Qwen3-ASR-causal + NLLW
    │       └── hybrid_translator.py           # Async OpenAI-compat LLM + 2500ms fallback
    └── tests/
        ├── unit/
        └── integration/
```

---

## 3. Layer Responsibilities & Dependency Direction

### Android (`android-app/`)
```text
UI (Compose Screens / Overlay) -> ViewModels (StateFlow) -> Domain (UseCases / FSM / Policies) -> Data (Repositories / Room / OkHttp / JNI)
```
- **Strictly Forbidden in UI Composables:** Direct Room DAO calls, OkHttp calls, `WindowManager` math without state holder, business validation rules, or `GlobalScope.launch`.
- **Android Services (`AudioCaptureService`, `FloatingSubtitleService`):** Act as thin OS lifecycle shells delegating state transitions to `SessionStateMachine` and audio processing to `AudioPipelineCoordinator`.

### Backend (`backend/gateway/` & `backend/worker/`)
```text
API Router (FastAPI) -> Domain Service (Business Logic & ACID TX) -> Repository (SQLAlchemy / Redis) -> Database / Worker
```
- **Strictly Forbidden in FastAPI Routers:** Raw SQLAlchemy queries, quota arithmetic, or `session.commit()` calls. Routers validate Pydantic inputs, extract JWT principal via Depends, call one Service method, and return a typed Pydantic DTO.
- **Never expose SQLAlchemy ORM models directly** as API responses—always map explicitly to Pydantic response DTOs so internal fields (`password_hash`, `purchase_token`, `token_hash`) can never leak.

---

## 4. Error Handling, Logging & Security Hygiene

- **Backend Global Exception Handler:** Maps every `AppDomainError` to `ERROR_CATALOG.md` JSON envelope with `request_id`. Unhandled exceptions log stack trace internally and return generic `500 INTERNAL_SERVER_ERROR` to clients.
- **Structured JSON Logging (`structlog` / Timber):** Every log line includes `timestamp_utc`, `level`, `component`, `request_id` or `session_id`. Strict PII scrubber strips `Authorization`, `refresh_token`, `password`, `purchase_token`, and raw transcript text at `INFO` level.
- **Android Strict ProGuard/R8:** Release builds enable `isMinifyEnabled = true`, `isShrinkResources = true`, with explicit `-keep` rules for `kotlinx.serialization`, JNI native entrypoints (`OpusBridge`), and ONNX Runtime.

---

## 5. Git & Verification Discipline

- **Conventional Commits:** `feat(slice-N): ...`, `fix(audio): ...`, `test(quota): ...`, `docs(adr): ...`, `chore(ci): ...`.
- **Mandatory `verify` Gate:** No vertical slice checkbox in `docs/07_IMPLEMENTATION_PLAN.md` may be checked off until the unified monorepo `verify` script exits `0`:
  - **Backend Verify:** `ruff check backend && ruff format --check backend && mypy --strict backend/shared backend/gateway/app backend/worker/app && pytest backend/tests`
  - **Android Verify:** `./gradlew :app:ktlintCheck :app:detekt :app:testDebugUnitTest :app:assembleDebug`
