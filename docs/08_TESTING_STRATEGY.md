# Testing Strategy & Quality Verification (`08_TESTING_STRATEGY.md`)

LiveTranslate Mobile enforces a **Full Testing Pyramid** across both the Python backend (`shared`, `gateway`, `worker`) and the Native Android client (`domain`, `audio`, `network`, `data`, `ui`).

---

## 1. Testing Pyramid & Tooling Matrix

| Layer | Backend (`backend/`) | Android (`android-app/`) | Scope & Execution Speed |
| :--- | :--- | :--- | :--- |
| **Unit Tests (70%)** | `pytest` + `pytest-asyncio` + `freezegun` | `JUnit 5` + `MockK` + `kotlinx-coroutines-test` + `Turbine` | Pure domain formulas, FSM transitions, Ring Buffer, DRM detector, Silero 512<->320 adapter, Utterance reducer, Pydantic/Kotlinx DTO parsing (`< 10 s`). |
| **Integration Tests (20%)** | `pytest` + `httpx.AsyncClient` (`ASGITransport`) + PostgreSQL (`testcontainers` / ephemeral test DB) + `fakeredis` / Redis | Room In-Memory DB (`Room.inMemoryDatabaseBuilder`) + OkHttp `MockWebServer` (WSS diff & reconnect simulation) | Full REST/WS auth, ACID quota debits, Google Play verify idempotency, RBAC anti-IDOR isolation, Room FTS4 search & sync queue (`< 45 s`). |
| **UI / E2E Tests (10%)** | Docker Compose smoke test (Opus binary fixture -> Worker -> `subtitle_diff` draft + final) | Jetpack Compose UI Test (`createComposeRule`) + Robolectric / Android Emulator | Permission Wizard, Home cockpit mode switch, Paywall trigger, Overlay Draft->Final rendering, Click-Through Lock flag verification. |

---

## 2. Mandatory 100% Coverage Zones (Zero-Tolerance Business Invariants)

The following components MUST achieve **100% branch coverage** via deterministic unit/integration tests before their respective vertical slice can be marked complete:

1. **Speech-Active Quota Formulas (`backend/shared/livetranslate_shared/quota_math.py`):**
   - `0` frames -> `0 s` debited.
   - Exact `500` frames -> `10 s` debited, `0` remainder.
   - `501` frames -> `10 s` mid-session + `1 s` final close flush (`11 s` total, zero double-rounding).
   - `117,000` frames (60 min @ 65% speech) -> `2,340 s` billed.
   - `FREE -> PRO` upgrade bonus (`600 s` current -> `+35,400 s` bonus -> `36,000 s` exact).
   - Balance floor invariant: balance NEVER drops below `0`.
2. **Real-Time Audio Policies (`android-app/.../domain/` & `audio/`):**
   - `DrmSilenceDetector`: `149` all-zero frames + `isMusicActive=true` -> NOT blocked; `150`th frame -> `DRM_BLOCKED`; `150` all-zero frames + `isMusicActive=false` -> NOT blocked (normal paused video); first non-zero sample -> immediate recovery.
   - `AudioRingBuffer`: FIFO ordering across wrap-around; capacity cap at `150` frames (`3,000 ms`) overwrites oldest without exception; drain empties cleanly.
   - `SileroVadProcessor` Frame Adapter: Feeds `320`-sample (`20 ms`) PCM frames into `512`-sample (`32 ms`) ONNX window accurately; preserves exact `10`-frame (`200 ms`) pre-speech lookback and `30`-frame (`600 ms`) hang-over tail; triggers `IDLE_SLEEP` at exact `2,250` consecutive silent frames (`45 s`).
   - `CustomServerUrlValidator`: Accepts `wss://public.example/v1/stream`; rejects public `ws://public.example`; allows RFC1918/Tailscale `ws://100.64.1.5:8000` only when user acknowledgment flag is `true`.
3. **Finite State Machines (`SessionStateMachine` & `OverlaySubtitleReducer`):**
   - Every valid transition in `docs/03_APPFLOW.md` Section 2 succeeds.
   - Every **forbidden transition** (`IDLE -> STREAMING`, `QUOTA_EXHAUSTED -> RECONNECTING`, `DRM_BLOCKED -> RECONNECTING`, `PAUSED_BY_USER -> STREAMING` via VAD, `FINAL -> DRAFT` for same `utt_id`) is explicitly rejected and asserted by negative tests.
4. **RBAC & Multi-Tenant Anti-IDOR Guards (`backend/tests/integration/test_rbac_isolation.py`):**
   - `USER_FREE` attempting `quality=hybrid` receives `effective_quality="draft_only"` + `QUALITY_DOWNGRADED_TO_DRAFT` warning.
   - `USER_FREE` accessing `/api/v1/sync/*` or `/api/v1/glossaries/*` receives `403 AUTH_FORBIDDEN_TIER`.
   - `USER_PRO` A attempting to read/update/delete `USER_PRO` B's glossary or resume B's `resume_session_id` receives `404 RESOURCE_NOT_FOUND` / WS `4001 AUTH_UNAUTHORIZED`.
   - Non-`ADMIN` accessing `/api/v1/admin/*` receives `403 AUTH_FORBIDDEN_ROLE`.
   - Refresh token reuse triggers immediate revocation of entire `family_id` (`401 AUTH_TOKEN_REUSE_DETECTED`).
5. **Tier 2 Hybrid LLM Fallback (`backend/worker/app/hybrid_translator.py`):**
   - Mock LLM responding in `300 ms` -> emits `status="final"`, `polished_by_llm=True` with glossary terms respected.
   - Mock LLM stalling `> 2,500 ms` or returning HTTP `503` -> falls back within budget to Tier 1 `NLLW` text with `status="final"`, `polished_by_llm=False`.

---

## 3. Reusable Test Factories & Fixtures Blueprint

- **Backend (`backend/tests/factories.py`):**
  - `make_user(role=UserRole.USER_FREE, remaining_seconds=1800, cloud_sync_enabled=False)`
  - `make_jwt_headers(user)`
  - `make_opus_silence_frame()` / `make_opus_speech_frame()`
  - `FakeGooglePlayClient` (configurable active/grace/expired/revoked subscription responses)
  - `FakeOpenAICompatServer` (configurable latency, polished output, or timeout)
- **Android (`android-app/app/src/test/java/com/livetranslate/mobile/fixtures/`):**
  - `FakeVadEngine` (deterministic per-frame speech probability script)
  - `FakeOpusBridge` (pass-through deterministic frame stub for JVM unit tests without native `.so`)
  - `SubtitleDiffFactory` (`draft(uttId, src, tr)`, `final(uttId, src, tr, polished)`)
  - `TestDispatcherRule` (`StandardTestDispatcher` for deterministic coroutine & timeout testing)

---

## 4. Exact CLI Verification Commands

### Backend Commands
```bash
# Run full backend quality & test suite
ruff check backend && ruff format --check backend && mypy --strict backend/shared backend/gateway/app backend/worker/app && pytest backend/tests -v

# Run a single test file
pytest backend/tests/unit/test_quota_math.py -v

# Coverage report (minimum 85% overall, 100% on quota_math & rbac)
pytest backend/tests --cov=backend/shared --cov=backend/gateway/app --cov=backend/worker/app --cov-report=term-missing
```

### Android Commands
```bash
# Run full Android static analysis, JVM unit tests & debug build
cd android-app && ./gradlew ktlintCheck detekt testDebugUnitTest assembleDebug

# Run a single JUnit 5 test class
cd android-app && ./gradlew :app:testDebugUnitTest --tests "com.livetranslate.mobile.domain.policy.DrmSilenceDetectorTest"

# Run Compose UI instrumented tests (emulator/device)
cd android-app && ./gradlew :app:connectedDebugAndroidTest
```

### Unified Monorepo `verify` Gate
Executed via `./scripts/verify.ps1` (Windows) or `./scripts/verify.sh` (Linux/macOS/CI):
- Runs all Backend checks (`ruff`, `mypy --strict`, `pytest`) AND all Android checks (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `assembleDebug`) sequentially with fail-fast exit codes.
