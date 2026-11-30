# Pre-Production Hardening & Deployment Audit Matrix (`PROD_CONFIG.md`)

Every control point below has been audited and verified during **Slice 8** (`spec-audit` + `./scripts/verify.ps1` Exit `0`).

---

## Pillar 1: Application Security & Zero Secret/Token Leaks

| ID | Control Point | Dev / Demo Risk | Mandatory Production Action | Status |
| :--- | :--- | :--- | :--- | :---: |
| `SEC-01` | Startup Secret Fail-Fast | Default or weak `JWT_SECRET_KEY` / missing OAuth keys in dev `.env`. | `GatewaySettings` refuses startup when `APP_ENV=production` & `AUTH_MODE=cloud` if `JWT_SECRET_KEY` < 64 chars or Google OAuth/PubSub credentials missing (verified in `test_prod_hardening.py`). | `PASS` |
| `SEC-02` | Zero Raw Audio & PII Logging | Debug logs printing auth headers, tokens, or decoded audio/transcripts. | `logging_utils.py` redacts `Authorization`, `refresh_token`, `purchase_token`, `password`, `pcm`/`audio`; Android `proguard-rules.pro` strips `Log.v/d/i` in release builds. | `PASS` |
| `SEC-03` | Strict CORS & TLS 1.3 | `CORS_ALLOWED_ORIGINS=*` or cleartext HTTP allowed in dev. | Explicit allowlist enforced in production (`GatewaySettings`); `network_security_config.xml` sets `cleartextTrafficPermitted="false"` globally and pins `livetranslate.app` to TLS. | `PASS` |
| `SEC-04` | Rate Limiting & Brute-Force Lockout | Unlimited auth/billing requests in local testing. | Redis sliding-window limits active (`10/15m` login, 5-fail `15m` lockout, `10/m` billing verify, `60/m` sync, `1`/`2` concurrent WS cap). | `PASS` |
| `SEC-05` | Refresh Token Reuse Detection | Stolen refresh token silently extending sessions. | SHA-256 hashed refresh tokens rotate on every use and revoke entire `family_id` on replay (`401 AUTH_TOKEN_REUSE_DETECTED`, verified in `test_auth_lifecycle.py`). | `PASS` |
| `SEC-06` | Demo / Mock Store Elimination | Fake Google Play or dev seed accounts active in production. | `FakeGooglePlayVerifier`, `FakeGoogleTokenVerifier`, `FakePubSubOidcVerifier` reside strictly under `backend/tests/`; production Docker images omit dev dependencies. | `PASS` |

---

## Pillar 2: Database Integrity, Migrations & Backups

| ID | Control Point | Dev / Demo Risk | Mandatory Production Action | Status |
| :--- | :--- | :--- | :--- | :---: |
| `DB-01` | Formal Alembic Migrations Only | `Base.metadata.create_all()` drifting schema. | Production Gateway runs strictly against versioned Alembic migrations (`alembic/versions/0001_initial_schema.py`); zero runtime `create_all()`. | `PASS` |
| `DB-02` | Production Seed Guard | Running `seed.py` wipes or injects dev accounts into prod. | `seed_development_data()` raises `RuntimeError` when `app_env == "production"` (verified in `test_prod_hardening.py` & `test_rbac_and_quota.py`). | `PASS` |
| `DB-03` | Connection Pooling & Row Locking | Exhausted Postgres connections or quota race conditions under load. | `create_db_engine()` configures `pool_size=20`, `max_overflow=10`, `pool_pre_ping=True`; `QuotaRepository` & `BillingRepository` enforce `SELECT ... FOR UPDATE`. | `PASS` |
| `DB-04` | Automated Backups & PITR | Unrecoverable user/ledger data loss. | Documented in `docs/GOOGLE_PLAY_COMPLIANCE.md` Section 4: daily encrypted PostgreSQL snapshots + `>= 14 days` WAL PITR + quarterly restore drill. | `PASS` |
| `DB-05` | Android Room Migration Safety | `fallbackToDestructiveMigration()` erasing user history/vocab on app update. | `DatabaseModule.kt` strictly omits destructive fallback; `SubtitleDatabase` sets `exportSchema = true` with KSP JSON schema output under `app/schemas/`. | `PASS` |

---

## Pillar 3: Privacy, Storage & Google Play Policy Compliance

| ID | Control Point | Dev / Demo Risk | Mandatory Production Action | Status |
| :--- | :--- | :--- | :--- | :---: |
| `PRV-01` | Zero Audio Persistence Verification | Temp WAV/Opus files written by WhisperLiveKit debug flags. | Zero audio columns in Room/PostgreSQL; `docker-compose.yml` and `docker-compose.selfhosted.yml` mount worker `/tmp` as `tmpfs:size=256m,noexec,nosuid`. | `PASS` |
| `PRV-02` | Google Play `mediaProjection` Policy | Store rejection for unjustified foreground service permission. | `docs/GOOGLE_PLAY_COMPLIANCE.md` documents Play Console declaration form, visible notification controls, and 45-second reviewer demo script. | `PASS` |
| `PRV-03` | Mandatory Account Deletion Flow | Play Store rejection for missing in-app + web deletion. | In-app `Settings -> Delete Cloud Account` (`DELETE /api/v1/users/me`) cascades all user rows & revokes sessions (verified in `test_auth_lifecycle.py`) + companion web URL documented. | `PASS` |
| `PRV-04` | Android Keystore Token Protection | Tokens stored in unencrypted DataStore/SharedPreferences. | `SecureTokenStore` uses `EncryptedSharedPreferences` (`AES256_GCM`) and `AndroidManifest.xml` enforces `android:allowBackup="false"`. | `PASS` |

---

## Pillar 4: External Integrations, GPU Workers & Observability

| ID | Control Point | Dev / Demo Risk | Mandatory Production Action | Status |
| :--- | :--- | :--- | :--- | :---: |
| `OPS-01` | Google Play RTDN OIDC Verification | Unauthenticated webhook spoofing `PRO` status. | `RtdnService` enforces Pub/Sub OIDC JWT (`401 AUTH_WEBHOOK_SIGNATURE_INVALID`) + `GOOGLE_PUBSUB_AUDIENCE` + Redis `7-day` `messageId` dedup (`test_billing_and_sync.py`). | `PASS` |
| `OPS-02` | Tier 2 LLM Circuit Breaker & Timeout | Hung external LLM freezing live subtitles. | `HybridTranslator` enforces `2,500 ms` hard read timeout, zero retries, instant fallback to Tier 1 `NLLW`, and `llm_fallback_total` metric (`test_opus_and_hybrid.py`). | `PASS` |
| `OPS-03` | GPU Autoscale-to-Zero & Readiness Probes | Cold-start timeouts or routing to dead GPU worker. | `/health` readiness probes active on Gateway & Worker; Redis `workers:pool` heartbeat TTL (`10 s`) + `WorkerRouter` least-loaded selection (`4503` when empty). | `PASS` |
| `OPS-04` | Structured Metrics & Crash Reporting | Blindness to latency regressions or JNI crashes. | Gateway exposes Prometheus `GET /metrics` (`ws_active_sessions`, `first_word_latency_ms`, `quota_debit_errors_total`, `llm_fallback_total`, verified in `test_prod_hardening.py`). | `PASS` |

---

## Pillar 5: Performance, Binary & Mobile Release Hardening

| ID | Control Point | Dev / Demo Risk | Mandatory Production Action | Status |
| :--- | :--- | :--- | :--- | :---: |
| `PRF-01` | Android App Bundle (`.aab`) ABI Splits | Oversized `~60 MB` universal APK bundling all native ABIs + ONNX. | `app/build.gradle.kts` enables `bundle { abi { enableSplit = true } }` targeting `arm64-v8a` and `armeabi-v7a`. | `PASS` |
| `PRF-02` | R8 / ProGuard Minification & JNI Keep | Broken `OpusBridge` JNI calls or `kotlinx.serialization` crashes in release. | `isMinifyEnabled = true` + `isShrinkResources = true` with complete keep rules in `proguard-rules.pro` (`OpusBridge`, ONNX, `kotlinx.serialization`, Billing v7, Room). | `PASS` |
| `PRF-03` | API Pagination & Payload Caps | Unbounded history/ledger queries causing OOM. | Strictly enforced: `limit <= 100` (ledger), `<= 200` (sync pull), `<= 512 bytes` (Opus WS frame), `<= 20` glossaries & `<= 50` terms/glossary. | `PASS` |
| `PRF-04` | End-to-End Latency Budget Validation | Exceeding `700 ms` first-word latency target. | Verified via `test_prf04_worker_first_word_draft_latency_under_700ms_budget` (`< 700 ms` draft WS roundtrip). | `PASS` |

---

## Pillar 6: Deployment & Rollback Checklist

| ID | Control Point | Dev / Demo Risk | Mandatory Production Action | Status |
| :--- | :--- | :--- | :--- | :---: |
| `DEP-01` | Immutable Container Tags | Deploying `:latest` tags prevents deterministic rollback. | Container release policy locked to Git SHA tags (`v1.0.0-<sha>`) in `docs/GOOGLE_PLAY_COMPLIANCE.md` Section 4. | `PASS` |
| `DEP-02` | Zero-Downtime Worker Drain | Hard-killing GPU worker drops active live video streams. | `initiate_graceful_drain()` marks `draining=true` in Redis & `/health`, giving active streams up to `60 s` to migrate via `resume_session_id` (`test_prod_hardening.py`). | `PASS` |
| `DEP-03` | Release Signing Key Isolation | Android release `.jks` keystore committed to Git. | `app/build.gradle.kts` reads signing credentials strictly from `System.getenv(...)` CI secrets; `.gitignore` blocks `*.jks`, `*.keystore`, `.env`, `*service_account*.json`. | `PASS` |
| `DEP-04` | Staged Play Console Rollout | Immediate 100% rollout exposes undetected device-specific quirks. | Staged rollout runbook (`Internal -> Closed Beta -> 10% -> 25% -> 50% -> 100%`, crash-free `>= 99.5%`) documented in `docs/GOOGLE_PLAY_COMPLIANCE.md`. | `PASS` |
