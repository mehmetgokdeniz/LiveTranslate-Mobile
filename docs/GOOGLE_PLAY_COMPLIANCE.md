# Google Play Store Compliance, Privacy & Release Runbook

This document fulfills `docs/PROD_CONFIG.md` (`PRV-02`, `PRV-03`, `DB-04`, `DEP-01`, `DEP-04`) for Google Play Console submission of **LiveTranslate Mobile** (`com.livetranslate.mobile`).

---

## 1. `FOREGROUND_SERVICE_MEDIA_PROJECTION` Declaration (`PRV-02`)

- **Declared Foreground Service Type:** `mediaProjection` (`AudioCaptureService` in `AndroidManifest.xml`).
- **Core User-Facing Purpose:** Captures digital internal device audio (`AudioPlaybackCaptureConfiguration`) from user-selected video apps (YouTube, Reels, TikTok, Twitch, VLC) to render real-time floating translated subtitles (`FloatingSubtitleService`) without requiring headphones or an external microphone.
- **Explicit User Controls & Visibility:**
  1. Initiated strictly by an explicit user tap (`Start Translating` button or Quick Settings Tile) followed by Android's system `MediaProjection` consent dialog (`MediaProjectionConsentActivity`).
  2. Displays a persistent, non-dismissible foreground notification (`CaptureNotificationFactory`) with live status (`Streaming` / `Paused` / `DRM Blocked` / `Idle Sleep`) and direct **Pause**, **Lock Overlay**, and **Stop** actions.
  3. Zero screen video frames are recorded or transmitted; only `20 ms` voice-active Opus audio packets are streamed in memory and immediately discarded after ASR inference.
  4. Automatically pauses upstream transmission on DRM-protected apps (`DrmSilenceDetector`: `150` consecutive zero-PCM frames).

### Play Console Reviewer Demo Script (45 Seconds)
1. **0:00–0:10:** Launch LiveTranslate Mobile, tap **Start Translating**, approve Android's system MediaProjection consent prompt.
2. **0:10–0:20:** Pull down the notification shade showing the persistent `LiveTranslate Active` foreground service notification with Pause/Lock/Stop buttons.
3. **0:20–0:35:** Switch to a public English YouTube video; floating OLED dark subtitles render live Draft -> Final Turkish translations while the user interacts normally via Click-Through Lock.
4. **0:35–0:45:** Tap **Stop** in the Edge Control Pill (or notification), confirming foreground service, audio capture, and overlay terminate immediately.

---

## 2. Google Play Data Safety Form Mapping (`PRV-01`, `PRV-04`)

| Data Category | Collected? | Shared with 3rd Parties? | Purpose & Privacy Controls |
| :--- | :---: | :---: | :--- |
| **Audio / Voice Recordings** | Processed ephemerally in RAM only (NOT stored) | No (Cloud mode streams strictly to LiveTranslate GPU worker; Self-Hosted streams exclusively to user's own server) | Real-time speech-to-text translation. Zero PCM/Opus bytes ever touch disk, Room DB, PostgreSQL, Redis, or logs (`/tmp` mounted `tmpfs`). |
| **Personal Info (Email, Display Name)** | Cloud mode only (No in Self-Hosted mode) | No | Account authentication & subscription quota ledger. |
| **App Activity (Saved Transcripts, Vocabulary, Glossaries)** | Local-only Room SQLite by default; Cloud Sync strictly **Opt-In for `PRO` users** | No | User-requested subtitle history search, `.srt` export, and LLM custom glossary steering. |
| **Purchase History** | Cloud `PRO` subscribers only | Google Play Billing | Server-verified subscription entitlement (`purchase_token` never exposed in API responses or logs). |
| **Encryption in Transit** | Yes (TLS 1.3 HTTPS/WSS) | N/A | Enforced via `network_security_config.xml` (`cleartextTrafficPermitted="false"`). |
| **On-Device Security** | Yes | N/A | JWT tokens stored exclusively in Android Keystore `EncryptedSharedPreferences` (`AES256_GCM`), `android:allowBackup="false"`. |

---

## 3. Mandatory Account Deletion Flow (`PRV-03`)

- **In-App Deletion:** `Settings -> Delete Cloud Account` prompts typed `"DELETE"` confirmation and calls `DELETE /api/v1/users/me` (`204 No Content`), cascading all `users`, `refresh_tokens`, `user_quotas`, `quota_ledger_entries`, `subscriptions`, `custom_glossaries`, `history_sessions`, and `vocabulary_entries` rows and clearing Android Keystore tokens.
- **Companion Web Account Deletion URL:** Publish `https://livetranslate.app/account/delete` in Google Play Console linking directly to the authenticated `DELETE /api/v1/users/me` flow.

---

## 4. Deployment, Backups & Staged Rollout Runbook (`DB-04`, `DEP-01`, `DEP-03`, `DEP-04`)

1. **Database Backups (`DB-04`):** Managed PostgreSQL 16 configured with daily encrypted snapshots + continuous WAL Point-in-Time Recovery (`>= 14 days` retention) and quarterly automated restore drills. Deploy schema strictly via `alembic upgrade head`.
2. **Immutable Container Tags (`DEP-01`):** Build and push Gateway & CUDA Worker images tagged by immutable release + Git SHA (`ghcr.io/livetranslate/gateway:v1.0.0-<git_sha>`, `ghcr.io/livetranslate/worker:v1.0.0-<git_sha>`). Never deploy `:latest`.
3. **Zero-Downtime Worker Drain (`DEP-02`):** Send `SIGTERM` to CUDA Worker; `initiate_graceful_drain()` flips `draining=true` in Redis `workers:pool`, stops new allocations, and gives active streams up to `60 s` to migrate via `resume_session_id`.
4. **Release Signing (`DEP-03`):** `.aab` signed exclusively in CI using `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD` secrets (`*.jks` / `*.keystore` blocked in `.gitignore`), with `bundle.abi.enableSplit = true` (`arm64-v8a`, `armeabi-v7a`) and R8 mapping + NDK native debug symbol upload.
5. **Staged Play Console Rollout (`DEP-04`):** `Internal Testing` -> `Closed Beta` -> `10%` -> `25%` -> `50%` -> `100%`, advancing only when crash-free sessions `>= 99.5%`.
