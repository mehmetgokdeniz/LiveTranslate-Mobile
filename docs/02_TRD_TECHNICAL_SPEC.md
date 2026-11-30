# Technical Requirements Document (TRD) — LiveTranslate Mobile

## 1. System Architecture & Stack Matrix

### 1.1 Technology Matrix

| Layer | Technology | Purpose & Constraints |
| :--- | :--- | :--- |
| **Android Client** | Kotlin 2.1+, Jetpack Compose (Material 3), Hilt, Coroutines/Flow | 100% Native Android (`minSdk = 29`, `targetSdk = 35`), MVVM + Clean Architecture |
| **Android Audio & NDK** | `MediaProjection`, `AudioPlaybackCapture`, CMake/NDK `libopus`, ONNX Runtime Android (`Silero VAD Lite v5`) | `16 kHz` mono PCM16, `20 ms` Opus frames (`20 kbps` VBR), zero heap alloc on audio thread |
| **Android Storage & Auth** | Room DB (SQLite), DataStore Preferences, Android Keystore (`EncryptedSharedPreferences`), Credential Manager (Google Sign-In), Google Play Billing Library v7 | Local-first history/vocab/glossaries, encrypted JWT storage, native subscription flow |
| **Android Networking** | OkHttp 4.12+ (TLS 1.3 WSS + HTTP/2), `kotlinx.serialization` | Binary Opus streaming, JSON diff parsing, exponential backoff reconnect + `3 s` ring buffer |
| **Backend Shared** | Python 3.12+, Pydantic v2 (`extra="forbid"`, `strict=True`) | Canonical wire DTOs shared by Gateway and GPU Worker |
| **API Gateway** | FastAPI, Uvicorn, SQLAlchemy 2.0 Async (`asyncpg`), Alembic | Auth, RBAC, quota enforcement, Google Play verification, Cloud Sync REST API, WSS proxy |
| **State & Coordination** | Redis 7 | Active session routing, `resume_session_id` (`30 s` TTL), worker pool heartbeats, rate limits, frame accumulator |
| **Primary Cloud DB** | PostgreSQL 16 | Users, refresh tokens, subscriptions, immutable quota ledger, optional Pro Cloud Sync tables |
| **GPU Inference Worker** | Python 3.12, CUDA 12.x Docker, `WhisperLiveKit` (`SimulStreaming` / `Qwen3-ASR-causal`), `opuslib`, `NLLW`, `httpx` (OpenAI-compatible LLM) | Real-time Opus decoding, simultaneous ASR, Tier 1 `NLLW` draft (`< 90 ms`), Tier 2 LLM polish (`<= 2,500 ms` timeout) |

### 1.2 End-to-End Architecture Diagram

```mermaid
flowchart TB
    subgraph Android["Android Device (minSdk 29 / Kotlin + Compose + NDK)"]
        VideoApp["Video Source (YouTube / Reels / TikTok / Twitch / VLC)"]
        CaptureSvc["AudioCaptureService (ForegroundService: mediaProjection)"]
        DRM["DrmSilenceDetector (150 x 20ms zero-PCM)"]
        VAD["SileroVadProcessor (ONNX 512-sample adapter + 200ms/600ms)"]
        Opus["JNI libopus Encoder (20ms, 20kbps VBR)"]
        Ring["AudioRingBuffer (150 frames / 3s)"]
        WSClient["StreamWebSocketClient (OkHttp TLS 1.3 WSS)"]
        Overlay["FloatingSubtitleService (WindowManager + ComposeView)"]
        RoomDB[("Room SQLite DB")]
        Tile["QuickTranslateTileService"]
    end

    subgraph Cloud["Backend Monorepo (Cloud or Self-Hosted Docker)"]
        Gateway["FastAPI Gateway (Auth, Quota, Sync, WSS Proxy)"]
        Redis[("Redis 7 (Sessions, Resume TTL, Rate Limit, Workers)")]
        Postgres[("PostgreSQL 16 (Users, Ledger, Sync)")]
        Worker["WhisperLiveKit GPU Worker (CUDA)"]
        OpusDec["Opus Decoder -> 16kHz PCM"]
        ASR["SimulStreaming / Qwen3-ASR-causal (mode=diff)"]
        NLLW["Tier 1: Local NLLW Translator (<90ms)"]
        LLM["Tier 2: OpenAI-Compatible LLM (vLLM / Gemini / DeepSeek)"]
    end

    VideoApp -->|Digital Internal Audio| CaptureSvc
    Tile -.->|Toggle| CaptureSvc
    CaptureSvc --> DRM --> VAD --> Opus --> Ring --> WSClient
    WSClient <-->|WSS Binary Opus + JSON Diff| Gateway
    Gateway <--> Redis
    Gateway <--> Postgres
    Gateway <-->|Internal WS Proxy| Worker
    Worker --> OpusDec --> ASR --> NLLW
    NLLW -->|status: draft| Gateway
    NLLW -->|On utterance finalize + HYBRID| LLM
    LLM -->|status: final| Gateway
    WSClient -->|StateFlow<OverlayState>| Overlay
    WSClient -->|Final utterances| RoomDB
    RoomDB -.->|Opt-in PRO Cloud Sync| Gateway
```

---

## 2. Authentication, Session & Security Architecture

### 2.1 Authentication Flows
1. **Google Sign-In (Android Credential Manager):**
   - Client requests Google ID Token (`google_id_token`) using Credential Manager API with `WEB_CLIENT_ID`.
   - Client sends `POST /api/v1/auth/google`. Gateway verifies token signature, `aud`, `iss`, and `exp` via Google's JWKS (`google-auth`).
   - Gateway upserts `users` row (creating default `FREE` `user_quotas` + `CYCLE_GRANT` ledger entry inside one ACID transaction if new) and issues an Access + Refresh JWT pair.
2. **Email + Password:**
   - Passwords hashed with **Argon2id** (`time_cost=3`, `memory_cost=65536`, `parallelism=4`, `hash_len=32`).
   - Minimum password policy: `>= 10` characters, at least 1 letter and 1 digit; checked against common weak password list.
3. **JWT Token Lifecycle:**
   - **Access Token:** Short-lived (`15 minutes`), signed with `HS256` (or `RS256` in multi-service deployments) using `JWT_SECRET_KEY` (`>= 256-bit` entropy). Claims: `sub` (`user_id` UUID), `role` (`UserRole`), `tier` (`SubscriptionTier`), `jti`, `iat`, `exp`.
   - **Refresh Token:** Opaque `256-bit` CSPRNG token (`30 days` TTL). Only its **SHA-256 hash** is stored in `refresh_tokens` table with `family_id` for **Rotation & Reuse Detection**.
   - **Reuse Detection Invariant:** If a previously rotated (revoked) refresh token is presented again, the Gateway immediately revokes the entire `family_id` and returns `401 AUTH_TOKEN_REUSE_DETECTED`.
   - **Android Storage:** Tokens stored strictly in `EncryptedSharedPreferences` backed by Android Keystore (`AES256_GCM`). Never logged or stored in plain DataStore/Room.
4. **Self-Hosted Mode Auth:**
   - When `connection_mode == SELF_HOSTED`, no Cloud JWT is attached. If the user configures an optional `self_hosted_api_key`, it is sent in the WebSocket header `Authorization: Bearer <self_hosted_api_key>`.
   - Self-Hosted Worker validates `SELF_HOSTED_API_KEY` using constant-time comparison (`hmac.compare_digest`) when configured.

### 2.2 Transport, CORS & Rate-Limiting
- **TLS 1.3 Enforcement:** Production Android builds enforce HTTPS/WSS via `network_security_config.xml` (`cleartextTrafficPermitted="false"` for Cloud domain). Cleartext `ws://` is permitted strictly in Self-Hosted mode for private RFC1918/Tailscale CIDR ranges (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`, `100.64.0.0/10`, `127.0.0.1/8`) when explicitly confirmed by the user.
- **Redis Sliding-Window Rate Limits:**
  - `POST /api/v1/auth/login` & `/register`: `10 req / 15 min` per IP + `5 failed attempts` per email -> `15 min` lockout (`429 RATE_LIMIT_EXCEEDED`).
  - `POST /api/v1/auth/refresh`: `30 req / min` per IP.
  - `POST /api/v1/billing/google/verify`: `10 req / min` per user.
  - `GET/POST /api/v1/sync/*`: `60 req / min` per user.
  - `WSS /v1/stream`: Max `1` concurrent active WebSocket session per `USER_FREE`, max `2` concurrent sessions per `USER_PRO` (to allow seamless device handover); opening beyond cap rejects with WS close code `4009` (`CONCURRENT_SESSION_LIMIT`).

---

## 3. Complete API & WebSocket Contracts

All REST endpoints return JSON with `Content-Type: application/json`. All request bodies are validated strictly with Pydantic v2 (`extra="forbid"`). Errors conform strictly to `docs/ERROR_CATALOG.md`.

### 3.1 Authentication Endpoints

| Method & Path | Auth / Role | Request Body Schema | Success Response (`200`/`201`) | Error Codes |
| :--- | :--- | :--- | :--- | :--- |
| `POST /api/v1/auth/register` | Public | `{ "email": EmailStr, "password": str(10..128), "display_name": str(1..80) }` | `201`: `{ "access_token": str, "refresh_token": str, "expires_in": 900, "user": UserProfileDto }` | `VALIDATION_ERROR`, `AUTH_EMAIL_ALREADY_EXISTS`, `RATE_LIMIT_EXCEEDED` |
| `POST /api/v1/auth/login` | Public | `{ "email": EmailStr, "password": str(1..128) }` | `200`: `{ "access_token": str, "refresh_token": str, "expires_in": 900, "user": UserProfileDto }` | `AUTH_INVALID_CREDENTIALS`, `AUTH_ACCOUNT_LOCKED`, `RATE_LIMIT_EXCEEDED` |
| `POST /api/v1/auth/google` | Public | `{ "google_id_token": str(20..4096) }` | `200`: `{ "access_token": str, "refresh_token": str, "expires_in": 900, "user": UserProfileDto }` | `AUTH_GOOGLE_TOKEN_INVALID`, `RATE_LIMIT_EXCEEDED` |
| `POST /api/v1/auth/refresh` | Public | `{ "refresh_token": str(32..256) }` | `200`: `{ "access_token": str, "refresh_token": str, "expires_in": 900 }` | `AUTH_TOKEN_EXPIRED`, `AUTH_TOKEN_REVOKED`, `AUTH_TOKEN_REUSE_DETECTED` |
| `POST /api/v1/auth/logout` | `USER_FREE`, `USER_PRO`, `ADMIN` | `{ "refresh_token": str(32..256) }` | `204 No Content` | `AUTH_UNAUTHORIZED` |
| `DELETE /api/v1/users/me` | `USER_FREE`, `USER_PRO` | `{ "confirm_text": Literal["DELETE"] }` | `204 No Content` (cascades user data & revokes sessions for Google Play account deletion compliance) | `AUTH_UNAUTHORIZED`, `VALIDATION_ERROR` |

### 3.2 Profile, Quota & Billing Endpoints

| Method & Path | Auth / Role | Request Schema | Success Response (`200`) | Error Codes |
| :--- | :--- | :--- | :--- | :--- |
| `GET /api/v1/users/me` | `USER_FREE`, `USER_PRO`, `ADMIN` | None | `{ "id": UUID, "email": str, "display_name": str, "role": UserRole, "subscription_tier": SubscriptionTier, "cloud_sync_enabled": bool, "quota": { "remaining_seconds": int, "cycle_allowance_seconds": int, "cycle_start_at": ISO8601, "cycle_end_at": ISO8601 } }` | `AUTH_UNAUTHORIZED` |
| `PATCH /api/v1/users/me/preferences` | `USER_FREE`, `USER_PRO` | `{ "display_name"?: str(1..80), "cloud_sync_enabled"?: bool }` | `200`: `UserProfileDto` (`cloud_sync_enabled=true` requires `USER_PRO`) | `AUTH_FORBIDDEN_TIER`, `VALIDATION_ERROR` |
| `GET /api/v1/quota/ledger` | `USER_FREE`, `USER_PRO` | Query: `?limit=20&cursor=<uuid>` (`limit` 1..100) | `{ "items": QuotaLedgerEntryDto[], "next_cursor": UUID \| null }` | `AUTH_UNAUTHORIZED`, `VALIDATION_ERROR` |
| `POST /api/v1/billing/google/verify` | `USER_FREE`, `USER_PRO` | `{ "product_id": str, "purchase_token": str(10..512), "package_name": Literal["com.livetranslate.mobile"] }` | `200`: `{ "subscription_tier": "PRO", "expires_at": ISO8601, "remaining_seconds": int, "upgrade_bonus_seconds": int }` | `BILLING_PURCHASE_INVALID`, `BILLING_TOKEN_ALREADY_BOUND`, `EXTERNAL_SERVICE_UNAVAILABLE` |
| `POST /api/v1/billing/google/rtdn` | Google Cloud Pub/Sub Push JWT | Google Play Pub/Sub envelope (`message.data` base64 RTDN JSON) | `204 No Content` (idempotent processing via `message.messageId`) | `AUTH_WEBHOOK_SIGNATURE_INVALID` |

### 3.3 Custom Glossaries, History & Vocabulary Sync Endpoints (`USER_PRO` for Cloud Sync; Glossaries available on `USER_PRO` Cloud, local-only on `FREE`/`SELF_HOSTED`)

| Method & Path | Auth / Role | Request Schema | Success Response | Error Codes |
| :--- | :--- | :--- | :--- | :--- |
| `GET /api/v1/glossaries` | `USER_PRO` | Query: `?updated_after=<ISO8601>` | `200`: `{ "items": CustomGlossaryDto[] }` | `AUTH_FORBIDDEN_TIER` |
| `PUT /api/v1/glossaries/{glossary_id}` | `USER_PRO` | `{ "name": str(1..60), "source_lang": str(2..10), "target_lang": str(2..10), "terms": [{ "source_term": str(1..80), "target_term": str(1..80) }] (max 50), "updated_at": ISO8601 }` | `200`: `CustomGlossaryDto` (enforces max `20` active glossaries per user) | `AUTH_FORBIDDEN_TIER`, `GLOSSARY_LIMIT_EXCEEDED`, `VALIDATION_ERROR` |
| `DELETE /api/v1/glossaries/{glossary_id}` | `USER_PRO` | None | `204 No Content` (soft-delete tombstone for sync) | `AUTH_FORBIDDEN_TIER`, `RESOURCE_NOT_FOUND` |
| `POST /api/v1/sync/pull` | `USER_PRO` (`cloud_sync_enabled=true`) | `{ "since": ISO8601 \| null, "limit": int(1..200) }` | `200`: `{ "server_ts": ISO8601, "sessions": HistorySessionSyncDto[], "vocabulary": VocabularyEntrySyncDto[], "glossaries": CustomGlossaryDto[], "has_more": bool }` | `AUTH_FORBIDDEN_TIER`, `SYNC_DISABLED` |
| `POST /api/v1/sync/push` | `USER_PRO` (`cloud_sync_enabled=true`) | `{ "sessions": HistorySessionSyncDto[] (max 50), "vocabulary": VocabularyEntrySyncDto[] (max 100), "glossaries": CustomGlossaryDto[] (max 20) }` | `200`: `{ "server_ts": ISO8601, "accepted_ids": UUID[], "conflicts": ConflictDto[] }` | `AUTH_FORBIDDEN_TIER`, `SYNC_DISABLED`, `VALIDATION_ERROR` |

### 3.4 Health & Admin Endpoints

| Method & Path | Auth / Role | Request Schema | Success Response | Error Codes |
| :--- | :--- | :--- | :--- | :--- |
| `GET /health` | Public | None | `200`: `{ "status": "ok", "mode": "cloud" \| "self_hosted", "version": str, "asr_engine": str, "hybrid_llm_available": bool }` (used by Android Self-Hosted Connection Test!) | None |
| `GET /api/v1/admin/workers` | `ADMIN` | None | `200`: `{ "workers": [{ "worker_id": str, "active_sessions": int, "max_sessions": int, "gpu_vram_used_mb": int, "last_heartbeat_at": ISO8601 }] }` | `AUTH_FORBIDDEN_ROLE` |
| `POST /api/v1/admin/users/{user_id}/quota-adjustment` | `ADMIN` | `{ "delta_seconds": int(-36000..360000), "reason_note": str(5..200) }` | `200`: `{ "user_id": UUID, "new_balance_seconds": int, "ledger_entry_id": UUID }` | `AUTH_FORBIDDEN_ROLE`, `RESOURCE_NOT_FOUND`, `VALIDATION_ERROR` |

### 3.5 Real-Time WebSocket Streaming Protocol (`/v1/stream`)

**Handshake URL:**
```text
wss://<host>/v1/stream?source_lang=auto&target_lang=tr&mode=diff&codec=opus&quality=hybrid&resume_session_id=<optional_uuid>
```
- **Headers:** `Authorization: Bearer <access_token_or_self_hosted_key>` (omitted if Self-Hosted server has no key configured).
- **Query Parameter Constraints:**
  - `source_lang`: `"auto"` or ISO-639-1/BCP-47 code (`en`, `ja`, `ko`, `de`, `fr`, `es`, `tr`, `zh`, `ru`, `ar`, etc.).
  - `target_lang`: Required ISO-639-1 code (must not be `"auto"`).
  - `mode`: `"diff"` (mandatory in v1.0).
  - `codec`: `"opus"` (`16 kHz` mono, `20 ms` frames).
  - `quality`: `"draft_only"` | `"hybrid"` (Gateway forces `"draft_only"` and emits `quality_downgraded` warning if a `USER_FREE` requests `"hybrid"`).
  - `resume_session_id`: Optional UUID from a prior `session_ready` frame (valid `30 s` after disconnect).

**Server -> Client: Handshake Ready (`session_ready`)**
```json
{
  "type": "session_ready",
  "session_id": "8f2b9d41-6b0e-4d58-9214-4d4a1e8f9a10",
  "resume_session_id": "8f2b9d41-6b0e-4d58-9214-4d4a1e8f9a10",
  "effective_quality": "hybrid",
  "remaining_seconds": 35940,
  "resumed": false,
  "server_ts": 1732750100120
}
```
*(In `SELF_HOSTED` mode, `remaining_seconds` is `null`.)*

**Client -> Server: Optional Session Context Init (`session_config`, sent immediately after `session_ready`)**
```json
{
  "type": "session_config",
  "glossary_terms": [
    { "source_term": "sharding", "target_term": "parçalama" },
    { "source_term": "Kubernetes", "target_term": "Kubernetes" }
  ]
}
```

**Client -> Server: Active Speech Frame (`Binary WebSocket Frame`)**
- Raw encoded `20 ms` Opus packet (`1` packet = `1` binary frame, max payload `512` bytes).

**Client -> Server: VAD Silence Signal (`vad_pause`)**
```json
{
  "type": "vad_pause",
  "client_ts": 1732750105420
}
```

**Client -> Server: Application Keepalive (`ping`) / Server (`pong`)**
```json
{ "type": "ping", "client_ts": 1732750115000 }
{ "type": "pong", "client_ts": 1732750115000, "server_ts": 1732750115045 }
```
*(Protocol-level OkHttp Ping every `15 s` + JSON ping for UI latency badge measurement.)*

**Server -> Client: Incremental Subtitle Diff (`subtitle_diff`)**
Draft (Tier 1 `NLLW`, `< 90 ms`):
```json
{
  "type": "subtitle_diff",
  "utt_id": 18,
  "status": "draft",
  "src": "If you look closely at the architecture",
  "tr": "Mimariye yakından bakarsanız",
  "speaker": "S1",
  "detected_lang": "en",
  "server_ts": 1732750106210
}
```
Final (Tier 2 `LLM` refined or Tier 1 `NLLW` final):
```json
{
  "type": "subtitle_diff",
  "utt_id": 18,
  "status": "final",
  "src": "If you look closely at the architecture, you will notice a bottleneck.",
  "tr": "Mimariye yakından bakarsanız bir darboğaz fark edeceksiniz.",
  "speaker": "S1",
  "detected_lang": "en",
  "polished_by_llm": true,
  "server_ts": 1732750107150
}
```

**Server -> Client: Periodic Quota Telemetry (`quota_update`, Cloud mode only, every 30 s of speech)**
```json
{
  "type": "quota_update",
  "remaining_seconds": 35910,
  "session_debited_seconds": 30,
  "server_ts": 1732750135000
}
```

**Server -> Client: Non-Fatal Warning (`warning`)**
```json
{
  "type": "warning",
  "code": "QUALITY_DOWNGRADED_TO_DRAFT",
  "message": "Hybrid LLM polish requires Pro tier; streaming in Draft-Only NLLW mode."
}
```

---

## 4. Transactional & Concurrency Algorithms (ACID Boundaries)

Every multi-table mutation MUST execute inside an explicit SQLAlchemy `async with session.begin():` ACID transaction.

### 4.1 New User Registration & Initial Quota Grant
1. Begin PostgreSQL transaction.
2. Insert `users` row (unique constraint on `lower(email)`).
3. Insert `user_quotas` row (`remaining_seconds = 1800`, `cycle_allowance_seconds = 1800`, `cycle_start_at = now_utc`, `cycle_end_at = now_utc + 30 days`).
4. Insert immutable `quota_ledger_entries` row (`delta_seconds = +1800`, `balance_after_seconds = 1800`, `reason = 'CYCLE_GRANT'`).
5. Insert `refresh_tokens` row with fresh `family_id`.
6. Commit transaction atomically.

### 4.2 Atomic Speech-Active Quota Debit (Mid-Session Checkpoint & Close)
1. During active streaming, the Worker reports `valid_opus_frame_count` increments to the Gateway (internal WS control message every `50` valid frames $= 1\text{ s}$ of speech, or on stream close).
2. Gateway increments Redis key `session:{session_id}:unbilled_frames`.
3. Every `30` accumulated seconds (i.e., `unbilled_frames >= 1500`) OR upon WebSocket close:
   - Compute `debit_seconds` per `docs/01_PRD.md` Section 5.1 (`floor(frames/50)` mid-session, `ceil((frames*20)/1000)` at close).
   - If `debit_seconds == 0`, skip DB write.
   - Begin PostgreSQL transaction:
     - `SELECT * FROM user_quotas WHERE user_id = :uid FOR UPDATE` (pessimistic row lock preventing concurrent session races).
     - Compute `actual_debit = min(quota.remaining_seconds, debit_seconds)` and `new_balance = quota.remaining_seconds - actual_debit`.
     - Update `user_quotas.remaining_seconds = new_balance`, `updated_at = now_utc`.
     - Insert immutable `quota_ledger_entries` (`session_id`, `delta_seconds = -actual_debit`, `balance_after_seconds = new_balance`, `reason = 'SESSION_DEBIT'`).
     - Commit.
   - Decrement Redis `unbilled_frames` by billed frames.
   - If `new_balance == 0`, allow current utterance up to `5 s` flush grace, then close WS with `4002` (`QUOTA_EXHAUSTED`).

### 4.3 Google Play Purchase Verification & `FREE -> PRO` Upgrade (Idempotent)
1. Validate receipt against Google Play Developer API (`purchases.subscriptionsv2.get`).
2. Begin PostgreSQL transaction:
   - Check `subscriptions` table for `purchase_token` (`SELECT ... FOR UPDATE`). If bound to a *different* `user_id`, rollback and return `409 BILLING_TOKEN_ALREADY_BOUND`.
   - Upsert `subscriptions` (`status = ACTIVE`, `tier = PRO`, `expires_at = expiryTimeMillis`).
   - Lock `user_quotas` row (`FOR UPDATE`).
   - Compute `upgrade_bonus = max(0, 36000 - quota.remaining_seconds)`.
   - Update `users.role = 'USER_PRO'`, `users.subscription_tier = 'PRO'`.
   - Update `user_quotas` (`remaining_seconds = quota.remaining_seconds + upgrade_bonus`, `cycle_allowance_seconds = 36000`, `cycle_end_at = expiryTimeMillis`).
   - If `upgrade_bonus > 0`, insert `quota_ledger_entries` (`delta_seconds = +upgrade_bonus`, `balance_after_seconds = new_balance`, `reason = 'UPGRADE_BONUS'`, `idempotency_key = purchase_token + ':' + cycle_end_at`).
   - Commit.

### 4.4 GPU Worker Least-Loaded Selection & Session Resume
- Each CUDA Worker registers in Redis hash `workers:pool` with a `10 s` TTL heartbeat refreshed every `3 s`: `{ worker_url, active_sessions, max_sessions, asr_engine, hybrid_llm_available }`.
- On new `WSS /v1/stream`: Gateway inspects live workers, selects the worker with lowest `active_sessions / max_sessions` ratio where `active_sessions < max_sessions` (if none available, close WS `4503` `GPU_CAPACITY_UNAVAILABLE`).
- Gateway writes `session:resume:{resume_session_id} -> { worker_url, user_id, last_utt_id }` to Redis. On disconnect, TTL is set to `30 s`. If client reconnects with `resume_session_id` within `30 s` and matching `user_id`, Gateway routes directly to the pinned `worker_url` so the Worker reattaches the existing `SimulStreaming` + `4`-utterance LLM context window without resetting `utt_id`.

---

## 5. Background Jobs, Cloud Sync & External Integrations

1. **Monthly Quota Cycle Reset Job (Gateway Async Scheduler / Cron):**
   - Runs every `15 minutes`: queries `user_quotas WHERE cycle_end_at <= NOW()` in batches of `500` (`FOR UPDATE SKIP LOCKED`).
   - For `FREE` users (or `PRO` users whose Google Play subscription renewed), resets `remaining_seconds` to tier allowance (`1800` / `36000`), advances `cycle_start_at`/`cycle_end_at` by `30 days`, and appends a `CYCLE_GRANT` ledger entry.
2. **Tier 2 Hybrid LLM Adapter (`worker/hybrid_translator.py`):**
   - Uses `httpx.AsyncClient` targeting `OPENAI_COMPAT_BASE_URL` (`/v1/chat/completions`) with `OPENAI_COMPAT_API_KEY` and `OPENAI_COMPAT_MODEL` (supports local `vLLM Qwen2.5-7B-Instruct`, Gemini Flash OpenAI endpoint, or DeepSeek).
   - Strict `connect=500ms`, `read=2500ms` timeout, zero retries (real-time latency invariant). On timeout or 5xx, immediately emits Tier 1 `NLLW` text with `"status": "final"`, `"polished_by_llm": false`, and increments metric `llm_fallback_total`.
3. **Android Offline-First Cloud Sync (`WorkManager`):**
   - Runs only when `connection_mode == CLOUD`, `subscription_tier == PRO`, and `cloud_sync_enabled == true`.
   - Uses `WorkManager` (`NetworkType.CONNECTED`) with exponential backoff. Pushes `PENDING_UPLOAD` / `PENDING_DELETE` Room rows to `/api/v1/sync/push`, then pulls deltas from `/api/v1/sync/pull`. Last-Write-Wins by UTC `updated_at`.
4. **Google Play RTDN Webhook:**
   - Verified via Google Cloud Pub/Sub OIDC JWT (`audience = GOOGLE_PUBSUB_AUDIENCE`). Processed idempotently via Redis `rtdn:msg:{message_id}` (`7 day` TTL) + PostgreSQL `subscriptions` upsert.

---

## 6. Environment Variables Specification

Synced 1:1 with root `.env.example`:

| Variable | Component | Required | Description / Example |
| :--- | :--- | :---: | :--- |
| `APP_ENV` | Gateway / Worker | Yes | `development` \| `staging` \| `production` (blocks destructive seed in `production`) |
| `AUTH_MODE` | Gateway / Worker | Yes | `cloud` (full JWT/DB/Quota) \| `self_hosted` (lightweight standalone mode) |
| `DATABASE_URL` | Gateway | Cloud only | `postgresql+asyncpg://user:pass@postgres:5432/livetranslate` |
| `REDIS_URL` | Gateway / Worker | Yes | `redis://redis:6379/0` |
| `JWT_SECRET_KEY` | Gateway | Cloud only | `>= 64`-char hex secret (startup fail-fast if missing/weak in `cloud` mode) |
| `JWT_ACCESS_TTL_SECONDS` | Gateway | No | Default `900` (15 min) |
| `JWT_REFRESH_TTL_SECONDS` | Gateway | No | Default `2592000` (30 days) |
| `GOOGLE_OAUTH_CLIENT_ID` | Gateway | Cloud only | Android/Web OAuth 2.0 Client ID for verifying Credential Manager ID tokens |
| `GOOGLE_PLAY_SERVICE_ACCOUNT_JSON` | Gateway | Cloud only | Path or base64 JSON for Google Play Developer API subscription verification |
| `GOOGLE_PLAY_PACKAGE_NAME` | Gateway | Cloud only | `com.livetranslate.mobile` |
| `GOOGLE_PUBSUB_AUDIENCE` | Gateway | Cloud only | Expected OIDC audience URL for RTDN webhook verification |
| `SELF_HOSTED_API_KEY` | Worker / Gateway | No | Optional static Bearer token for personal/self-hosted mode |
| `WLK_ASR_BACKEND` | Worker | Yes | `simulstreaming` \| `qwen3_asr_causal` |
| `WLK_WHISPER_MODEL` | Worker | Yes | `large-v3-turbo` (or HuggingFace model ID) |
| `WLK_MAX_CONCURRENT_SESSIONS` | Worker | Yes | Max streams per GPU (e.g., `2` on RTX 3060/4060, `12` on L4/4090) |
| `NLLW_ENABLED` | Worker | Yes | `true` (local colocated 200-language simultaneous translator) |
| `HYBRID_LLM_ENABLED` | Worker | Yes | `true` \| `false` |
| `OPENAI_COMPAT_BASE_URL` | Worker | If Hybrid | e.g., `http://vllm:8001/v1` or `https://generativelanguage.googleapis.com/v1beta/openai` |
| `OPENAI_COMPAT_API_KEY` | Worker | If Hybrid | API key (or `EMPTY` for local vLLM) |
| `OPENAI_COMPAT_MODEL` | Worker | If Hybrid | e.g., `Qwen/Qwen2.5-7B-Instruct` or `gemini-2.5-flash` |
| `HYBRID_LLM_TIMEOUT_MS` | Worker | No | Default `2500` (hard cap before NLLW fallback) |
| `CORS_ALLOWED_ORIGINS` | Gateway | Yes | Strict comma-separated origin list (no `*` in `production`) |
| `LOG_LEVEL` | All | No | `INFO` (structured JSON logs; zero PII/audio/token logging) |
