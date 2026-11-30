# Vertical-Slice Implementation Plan (`07_IMPLEMENTATION_PLAN.md`)

> **STRICT SEQUENTIAL EXECUTION RULE:** Slice `N+1` **CANNOT** begin until **100%** of Slice `N`'s checkboxes, unit/integration tests, unified `verify` script, and acceptance criteria pass completely. Every slice must strictly adhere to `docs/GLOSSARY.md`, `docs/02_TRD_TECHNICAL_SPEC.md`, `docs/04_DATABASE_SCHEMA.md`, `docs/05_UI_UX_DESIGN.md`, and `docs/06_CODING_RULES.md`.

---

## Slice 0: Monorepo Foundation, Tooling & Unified Verify Gate
**Goal:** Establish clean, empty compiling skeletons for `backend/` and `android-app/`, shared enums/math, CI linting/typecheck tooling, and the unified `verify` script.
- [x] Initialize `backend/` Python 3.12 project (`pyproject.toml` with `ruff`, `mypy --strict`, `pytest`, `pytest-asyncio`) and `backend/shared/livetranslate_shared/` (`enums.py`, `protocol.py`, `quota_math.py`).
- [x] Unit tests for `quota_math.py` asserting all worked numerical vectors from `docs/01_PRD.md` Section 5.1–5.2 (100% branch coverage).
- [x] Initialize `android-app/` Gradle Kotlin DSL project (`minSdk = 29`, `targetSdk = 35`, Kotlin 2.x, Jetpack Compose BOM, Material 3, Hilt, Room, DataStore, OkHttp, `kotlinx.serialization`, `ktlint`, `detekt`, JUnit 5, MockK, Turbine).
- [x] Define Android `ui/theme/` deterministic OLED Dark-First & Light Design Tokens matching `docs/05_UI_UX_DESIGN.md` and `domain/model/` canonical enums matching `docs/GLOSSARY.md`.
- [x] Create `scripts/verify.ps1` and `scripts/verify.sh` running backend (`ruff` + `mypy --strict` + `pytest`) and Android (`ktlintCheck` + `detekt` + `testDebugUnitTest` + `assembleDebug`).
- [x] **Acceptance:** Unified `verify` command exits `0` with zero warnings or errors.

---

## Slice 1: Backend Auth, PostgreSQL Schema, RBAC & Quota Ledger (Cloud Core)
**Goal:** Stand up FastAPI Gateway, PostgreSQL 16 + Alembic migrations, Argon2id + Google Sign-In + Rotating Refresh JWT auth, and atomic integer quota ledger.
- [x] Validation DTOs: Pydantic v2 strict auth, user profile, quota ledger, and `ErrorEnvelope` models (`extra="forbid"`).
- [x] Database Model & Migration: SQLAlchemy 2.0 Async models + initial Alembic migration matching `docs/04_DATABASE_SCHEMA.md` DDL + dev-only `seed.py` with `APP_ENV=production` fail-fast guard.
- [x] Domain Services & ACID TX: `AuthService` (register + `1,800 s` `CYCLE_GRANT`, email login + 5-fail lockout, Google ID Token verify, rotating refresh token with `family_id` reuse detection, account deletion), `QuotaService` (`SELECT ... FOR UPDATE` atomic debit & monthly reset job), RBAC dependencies.
- [x] Unit & Integration Tests: Auth lifecycle, refresh reuse revocation, RBAC anti-IDOR matrix (`401`/`403`/`404` masking), atomic concurrent quota debit tests.
- [x] API Endpoints: `/health`, `/api/v1/auth/*`, `/api/v1/users/me`, `/api/v1/quota/ledger`, `/api/v1/admin/*`, global `ERROR_CATALOG.md` exception handler, Redis sliding-window rate limiter.
- [x] **Acceptance:** All Gateway integration tests pass; `verify` green.

---

## Slice 2: WhisperLiveKit CUDA Worker, Opus Decoder & Two-Tier Hybrid Translator
**Goal:** Build the real-time streaming GPU Worker (`Opus -> PCM -> SimulStreaming/Qwen3-ASR-causal -> NLLW Draft -> OpenAI-Compat LLM Final`) and Gateway WebSocket proxy with worker load balancing and `resume_session_id`.
- [x] Validation DTOs: Shared `session_ready`, `session_config` (glossary terms), `vad_pause`, `subtitle_diff`, `quota_update`, `ping`/`pong`, and WS `error` Pydantic schemas.
- [x] Worker Core: `opus_decoder.py` (`libopus` `20 ms` frame decoder with max `512`-byte guard), `asr_pipeline.py` wrapping `WhisperLiveKit` (`?mode=diff` + colocated `NLLW`), `hybrid_translator.py` (sliding `4`-utterance window + up to `50` glossary terms + hard `2,500 ms` timeout fallback to NLLW).
- [x] Gateway WS Proxy (`/v1/stream`): JWT or `SELF_HOSTED_API_KEY` validation, concurrent session cap (`1` Free / `2` Pro), least-loaded Redis worker selection, `30 s` `resume_session_id` ownership-verified routing, `FREE -> DRAFT_ONLY` auto-downgrade warning, periodic `30 s` speech-active frame checkpoint + close flush ACID debit, `4002 QUOTA_EXHAUSTED` close.
- [x] Docker Packaging: `backend/worker/Dockerfile.cuda`, `backend/gateway/Dockerfile`, `docker-compose.yml` (Cloud), and `docker-compose.selfhosted.yml` (zero-DB RTX PC one-command stack).
- [x] Unit & Integration Tests: Opus decode tests, LLM timeout fallback tests, WS handshake/diff/resume/quota-exhausted integration tests with mock ASR worker.
- [x] **Acceptance:** End-to-end WS stream produces `draft` -> `final` diffs and debits exact integer speech-active seconds; Self-Hosted mode works without Postgres; `verify` green.

---

## Slice 3: Android Audio Capture Core, DRM Detector, NDK Opus & ONNX Silero VAD
**Goal:** Implement the headphone-free Android `AudioPlaybackCapture` pipeline with `ForegroundService`, `DrmSilenceDetector`, `SileroVadProcessor` (`512`-sample <-> `20 ms` adapter), JNI `libopus` encoder, and `3 s` `AudioRingBuffer`.
- [x] NDK / Native Layer: `CMakeLists.txt` + `opus_encoder_jni.cpp` (`libopus` `16 kHz` mono `20 ms` `20 kbps` VBR) + `OpusBridge.kt`.
- [x] Local VAD & Policies: `SileroVadProcessor.kt` (ONNX Runtime Android with `512`-sample rolling window, `200 ms` lookback, `600 ms` hang-over, `45 s` Idle Sleep timer), `DrmSilenceDetector.kt` (`150` consecutive all-zero frames + `isMusicActive`), `AudioRingBuffer.kt` (`150`-frame lock-free FIFO).
- [x] FSM & Capture Service: `SessionStateMachine.kt` (enforcing all allowed & forbidden transitions from `03_APPFLOW.md`), `AudioCaptureService.kt` (`foregroundServiceType="mediaProjection"`, persistent notification with Pause/Lock/Stop), `MediaProjectionConsentActivity.kt`, `QuickTranslateTileService.kt`.
- [x] Unit Tests (100% branch coverage): `DrmSilenceDetectorTest`, `AudioRingBufferTest`, `SileroVadAdapterTest`, `SessionStateMachineTest` (including all forbidden transitions).
- [x] **Acceptance:** Captures internal video audio cleanly on Android 10–15 without headphones; detects DRM silence in `3 s`; sends zero bytes during silence; `verify` green.

---

## Slice 4: Android Resilient WSS Client & Floating Subtitle Overlay (`WindowManager` + Compose)
**Goal:** Wire OkHttp TLS 1.3 WebSocket streaming with Wi-Fi/5G handover recovery and build the adaptive floating subtitle overlay + Edge Control Pill.
- [x] Network Layer: `ProtocolModels.kt`, `StreamWebSocketClient.kt` (binary Opus frames, `vad_pause`, `subtitle_diff`, exponential backoff reconnect `500 ms..16 s` with `resume_session_id` + `AudioRingBuffer` FIFO drain, `4002` stop-reconnect guard), `CustomServerUrlValidator.kt`.
- [x] Subtitle State Reducer: `OverlaySubtitleReducer.kt` (strict monotonic `utt_id`, bans `FINAL -> DRAFT` overwrite, maintains configurable `2–4` visible lines).
- [x] Overlay Services & UI: `FloatingSubtitleService.kt` (`WindowManager` + lifecycle-aware `ComposeView`), `OverlaySubtitleBox.kt` (`PORTRAIT_VERTICAL_VIDEO` `65%–75%` height + `64 dp` right clearance; `LANDSCAPE_CINEMA` `85%` bottom bar; italic draft -> crisp white final crossfade; DRM/Reconnecting/Idle banners), `OverlayControlPill.kt` (edge-snapping touch handle, Click-Through Lock `FLAG_NOT_TOUCHABLE`, 5-action mini-toolbar).
- [x] Unit & Integration Tests: `OverlaySubtitleReducerTest`, `StreamWebSocketClientTest` (using OkHttp `MockWebServer` verifying reconnect + ring drain + `4002` termination), `CustomServerUrlValidatorTest`.
- [x] **Acceptance:** Live YouTube/Reels/TikTok video displays responsive Draft -> Final subtitles in both portrait and landscape with working Click-Through Lock; `verify` green.

---

## Slice 5: Android Main App UI — Onboarding, Auth, Home Cockpit & Self-Hosted Settings
**Goal:** Build the main Jetpack Compose navigation shell, Permission Wizard, Cloud Auth screens, Home Cockpit, Self-Hosted Config/Health Test, and Overlay Style Customizer.
- [x] Persistence & Security: `UserPrefsRepository.kt` (DataStore), `SecureTokenStore.kt` (Android Keystore `EncryptedSharedPreferences`), `GatewayApiClient.kt` + `TokenAuthenticator.kt` (silent refresh + logout on reuse/expiry).
- [x] Auth & Onboarding UI: `PermissionWizardScreen.kt` (3-step wizard), `LoginScreen.kt` (Google Credential Manager + Email/Password + Self-Hosted escape link), `RegisterScreen.kt`.
- [x] Main Cockpit & Settings UI: `HomeScreen.kt` (Mode switcher, `QuotaStatusCard`, `ServerHealthBadge`, `LanguagePairCard`, Quality toggle, Glossary picker, `PrimarySessionButton`), `SettingsScreen.kt`, `SelfHostedConfigScreen.kt` (`GET /health` latency & capability probe), `OverlayStyleScreen.kt` (live interactive preview), `QuotaLedgerScreen.kt`.
- [x] Unit & Compose UI Tests: ViewModel state tests (`Turbine`), URL validation tests, Compose UI tests for mode switching and permission wizard progression.
- [x] **Acceptance:** Users can run complete Self-Hosted flow without account OR sign in to Cloud, test server health, customize overlay, and launch live translation; `verify` green.

---

## Slice 6: Local-First History, FTS4 Search, Vocabulary Notebook & Custom Glossaries
**Goal:** Implement Android Room SQLite database for local subtitle history, `.srt`/`.txt` export, vocabulary notebook, and custom glossaries wired into live sessions.
- [x] Database Model & DAOs: `SubtitleDatabase.kt` (Room v1: `history_sessions`, `history_utterances`, `history_utterances_fts` FTS4, `vocabulary_entries`, `custom_glossaries`, `glossary_terms`), repositories with `SyncStatus` tracking.
- [x] Live Wiring: Auto-persist finalized utterances from `StreamWebSocketClient` into active `HistorySession`; send active `CustomGlossary` terms in `session_config` WS frame; wire Overlay Quick-Save button to `VocabularyRepository`.
- [x] Export & Domain UseCases: `SrtExporter.kt` (exact SubRip `HH:MM:SS,mmm` formatting), glossary limit validator (max `20` glossaries, `50` terms each).
- [x] UI Screens: `HistoryScreen.kt` (FTS4 search + swipe delete), `HistoryDetailScreen.kt` (transcript + `.srt`/`.txt` Share Sheet + `SaveVocabSheet`), `LibraryScreen.kt` (segmented Vocab + Glossaries), `GlossaryEditorScreen.kt`.
- [x] Unit & Room Integration Tests: `SrtExporterTest`, Room in-memory DAO & FTS4 query tests, glossary constraint tests.
- [x] **Acceptance:** Finalized subtitles appear immediately in History, search matches source & translated text, `.srt` exports cleanly, and active glossary terms influence live Hybrid translations; `verify` green.

---

## Slice 7: Google Play Billing (`PRO` Subscription), RTDN Webhook & Opt-In Cloud Sync
**Goal:** Complete commercial monetization and `PRO`-only PostgreSQL Cloud Sync.
- [x] Backend Billing & Sync: `BillingService` (Google Play Developer API receipt verification + idempotent `UPGRADE_BONUS` ACID TX + Pub/Sub OIDC RTDN webhook handler), `SyncService` (`/api/v1/glossaries/*`, `/api/v1/sync/pull`, `/api/v1/sync/push` with Last-Write-Wins UTC conflict resolution).
- [x] Android Billing & Sync: Google Play Billing Library v7 client (`BillingManager.kt`), `PaywallBottomSheet.kt` (upgrade & restore purchases), `CloudSyncWorker.kt` (`WorkManager` delta push/pull strictly gated on `CLOUD` + `PRO` + `cloud_sync_enabled == true`).
- [x] Unit & Integration Tests: Fake Google Play API verify/renewal/grace/revoke tests, duplicate `purchase_token` `409` test, `FREE` tier `403` sync block test, LWW conflict resolution tests.
- [x] **Acceptance:** Simulated Google Play purchase upgrades user to `PRO` (`36,000 s`) and enables Cloud Sync; revoking downgrades cleanly; `verify` green.

---

## Slice 8: Production Hardening, Security Audit & Google Play Readiness (`PROD_CONFIG.md`)
**Goal:** Execute every item in `docs/PROD_CONFIG.md`, harden builds, and verify deployment readiness.
- [x] Audit & check off all 6 pillars in `docs/PROD_CONFIG.md` (secrets fail-fast, strict CORS, rate limits, zero audio/PII log audit, DB backups, Alembic production migration check, GPU autoscale health probes).
- [x] Android Release Hardening: Configure `network_security_config.xml`, R8/ProGuard keep rules (`OpusBridge`, ONNX, `kotlinx.serialization`), `.aab` ABI split config, release signing via CI env secrets (zero keystore in Git).
- [x] Google Play Compliance Artifacts: Prepare `FOREGROUND_SERVICE_MEDIA_PROJECTION` justification notes & demo script, Data Safety form mapping (zero audio stored), and verified in-app `DELETE /api/v1/users/me` flow.
- [x] Full Regression & `spec-audit`: Run unified `verify` script + backend load/latency smoke check (`< 700 ms` target).
- [x] **Acceptance:** 100% of `PROD_CONFIG.md` items marked `PASS`; `verify` green; ready for internal track & production release.
