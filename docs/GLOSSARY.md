# Ubiquitous Language & Domain Glossary

> **Mandatory Rule:** Every Kotlin class, Python module, Pydantic schema, Room entity, PostgreSQL table/column, WebSocket JSON key, REST field, and UI string key **MUST** use the exact **Canonical Code / DB Identifier** defined in this document. Forbidden synonyms are strictly banned across the entire monorepo (`android-app/` and `backend/`).

---

## 1. Core Domain Vocabulary

| Domain Term | Canonical Code / DB Identifier | Forbidden Synonyms | Strict Business Definition |
| :--- | :--- | :--- | :--- |
| **Live Translation Session** | `translation_session` / `TranslationSession` | `stream_job`, `call`, `recording` | A single continuous period during which the Android client captures internal playback audio and receives live translated subtitles (either Cloud or Self-Hosted). |
| **Utterance** | `utterance` / `Utterance` | `caption`, `line`, `sentence`, `transcript_item` | A discrete speech segment identified by a monotonically increasing server-assigned `utt_id` within a `translation_session`. Transitions from `DRAFT` to `FINAL`. |
| **Source Transcript** | `source_text` (DB/API) / `src` (WS diff) | `original`, `raw_text`, `asr_output` | The transcribed speech text in the detected or selected source language produced by the simultaneous ASR engine (`SimulStreaming` / `Qwen3-ASR-causal`). |
| **Translated Text** | `translated_text` (DB/API) / `tr` (WS diff) | `target_text`, `subtitle_body`, `translation` | The translated text in the user's selected `target_lang`, initially populated by Tier 1 (`NLLW`) and optionally refined by Tier 2 (`LLM`). |
| **Draft Translation** | `DRAFT` (`SubtitleStatus.DRAFT`) | `partial`, `interim`, `preview`, `pending` | Low-latency (`< 90 ms`) Tier 1 `NLLW` translation emitted while the speaker is still talking. Rendered visually distinct (muted/italic) on the overlay. |
| **Final Translation** | `FINAL` (`SubtitleStatus.FINAL`) | `confirmed`, `committed`, `polished`, `done` | Stable, committed translation emitted once an utterance boundary closes—either finalized by `NLLW` (`DRAFT_ONLY` quality) or contextually refined by Tier 2 `LLM` (`HYBRID` quality). Rendered in crisp solid white. |
| **Connection Mode** | `connection_mode` / `ConnectionMode` | `server_type`, `deployment_mode`, `env_mode` | Determines whether the Android client connects to the managed commercial Cloud Gateway (`CLOUD`) or a user-configured custom server URL (`SELF_HOSTED`). |
| **Translation Quality** | `translation_quality` / `TranslationQuality` | `tier_mode`, `ai_mode`, `engine_level` | Controls the translation pipeline: `DRAFT_ONLY` (Tier 1 `NLLW` only) or `HYBRID` (Tier 1 `NLLW` draft + Tier 2 contextual `LLM` final polish). |
| **Speech-Active Second** | `speech_active_seconds` | `minutes_used`, `billable_time`, `audio_duration` | Integer count of seconds during which valid VAD-gated Opus speech frames were received and processed by the server. Silence, `vad_pause`, and `IDLE_SLEEP` strictly accrue `0` seconds. |
| **Quota Ledger Entry** | `quota_ledger_entry` / `QuotaLedgerEntry` | `usage_log`, `billing_record`, `credit_tx` | An immutable, append-only PostgreSQL record capturing a server-computed quota grant, cycle reset, or session debit in integer `speech_active_seconds`. |
| **Subscription Tier** | `subscription_tier` / `SubscriptionTier` | `plan`, `membership`, `account_level` | Commercial Cloud entitlement tier (`FREE` or `PRO`) synchronized with Google Play Billing purchase verification. |
| **Internal Audio Capture** | `audio_capture` / `AudioPlaybackCapture` | `mic_capture`, `recorder`, `screen_recorder` | Headphone-free digital system playback audio capture using Android `MediaProjection` and `AudioPlaybackCaptureConfiguration` (`16 kHz`, 16-bit mono PCM). |
| **DRM Silence Event** | `drm_silence_detected` / `DrmSilenceDetector` | `mute_error`, `no_sound`, `protected_stream` | Deterministic detection of `150` consecutive `20 ms` all-zero PCM frames (`3,000 ms`) while `AudioManager.isMusicActive == true`, indicating a DRM-protected app (`ALLOW_CAPTURE_BY_NONE`). |
| **Local VAD** | `vad_processor` / `VadProcessor` | `noise_gate`, `silence_filter` | On-device JNI Voice Activity Detection (`WebRTC VAD` or `Silero VAD Lite` via ONNX Runtime) that gates Opus transmission so zero audio bytes are sent during silence. |
| **Audio Ring Buffer** | `audio_ring_buffer` / `AudioRingBuffer` | `retry_queue`, `audio_cache`, `offline_buffer` | Fixed-size lock-free circular buffer holding up to `150` encoded `20 ms` Opus frames (`3,000 ms` of speech) in RAM to replay seamlessly across Wi-Fi/5G handovers. |
| **Idle Sleep** | `IDLE_SLEEP` (`SessionState.IDLE_SLEEP`) | `standby`, `hibernated`, `auto_paused` | Battery-saving state entered after `45` consecutive seconds of VAD silence; releases the remote GPU worker WebSocket while keeping local capture & VAD alive for instant wake-up. |
| **Floating Overlay** | `floating_overlay` / `FloatingSubtitleService` | `popup`, `widget`, `hud`, `caption_box` | System-level `WindowManager` overlay hosting a hardware-accelerated Jetpack `ComposeView` rendered over any third-party video application. |
| **Click-Through Lock** | `click_through_locked` | `ghost_mode`, `pass_through`, `overlay_frozen` | Overlay window mode applying `WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE` so all taps and gestures pass through to the underlying video player. |
| **Edge Control Pill** | `control_pill` / `OverlayControlPill` | `fab`, `bubble_button`, `dock_handle` | Semi-transparent edge-snapping control handle providing quick actions (Pause/Resume, Unlock Click-Through, Language Switch, Toggle Source Text, Stop). |
| **Custom Glossary** | `custom_glossary` / `CustomGlossary` | `dictionary`, `word_bank`, `prompt_terms` | A named user-defined collection of `glossary_term` entries (`source_term` -> `target_term`) injected into Tier 2 LLM prompts and ASR context conditioning for domain accuracy (anime, gaming, tech). |
| **Vocabulary Entry** | `vocabulary_entry` / `VocabularyEntry` | `saved_word`, `flashcard`, `bookmark` | A word or phrase saved by the user from a live subtitle or history screen into their personal study notebook (`Room DB` + optional Pro Cloud Sync). |
| **Subtitle History** | `history_session` / `HistorySession` | `archive`, `watch_log`, `past_subtitles` | Persisted record of finalized utterances grouped by `translation_session`, stored local-first in Room DB and optionally synced to PostgreSQL for `PRO` Cloud users. |
| **Resume Session ID** | `resume_session_id` | `reconnect_token`, `stream_key` | Opaque UUID issued by the Gateway/Worker on handshake, passed on WebSocket reconnect within the grace window (`30 s`) to preserve ASR/LLM context without resetting `utt_id`. |

---

## 2. Canonical Domain Enumerations

All enumerations MUST serialize over REST/WebSocket using exact uppercase `SCREAMING_SNAKE_CASE` string literals (except protocol wire keys explicitly lowercase in Section 9 of the Architecture Brief, such as `"draft"` / `"final"` inside `subtitle_diff.status`, which map strictly to `SubtitleStatus`).

### `ConnectionMode`
- `CLOUD`: Connects to the managed multi-tenant LiveTranslate Cloud API Gateway with JWT auth and server-side quota enforcement.
- `SELF_HOSTED`: Connects directly to a user-provided custom WSS endpoint (`custom_server_url`) with zero cloud auth or quota enforcement.

### `SubscriptionTier`
- `FREE`: Default Cloud account tier (`1,800` speech-active seconds / 30-day cycle, `DRAFT_ONLY` quality, local-only history).
- `PRO`: Paid Google Play subscription tier (`36,000` speech-active seconds / 30-day cycle, `HYBRID` quality, custom glossaries in Cloud LLM, optional Cloud Sync).

### `UserRole`
- `GUEST_SELF_HOSTED`: Unauthenticated device user operating strictly in `SELF_HOSTED` mode (no Cloud JWT).
- `USER_FREE`: Authenticated Cloud user with active `FREE` entitlement.
- `USER_PRO`: Authenticated Cloud user with verified active `PRO` Google Play subscription.
- `ADMIN`: Internal operations role for system telemetry, GPU worker pool inspection, and manual quota adjustment (non-consumer).

### `TranslationQuality`
- `DRAFT_ONLY`: Runs Tier 1 local `NLLW` translation only (lowest cost, lowest compute).
- `HYBRID`: Runs Tier 1 `NLLW` instant draft followed by Tier 2 contextual OpenAI-compatible LLM refinement upon utterance completion.

### `SubtitleStatus` (Wire value in parentheses)
- `DRAFT` (`"draft"`): In-progress simultaneous ASR + `NLLW` hypothesis.
- `FINAL` (`"final"`): Committed utterance (either final `NLLW` or Tier 2 `LLM` refined).

### `SessionState`
- `IDLE`: Capture service stopped; no MediaProjection active.
- `PERMISSIONS_REQUIRED`: Missing `SYSTEM_ALERT_WINDOW`, `POST_NOTIFICATIONS`, or `MediaProjection` consent.
- `CONNECTING`: `MediaProjection` granted; establishing WSS handshake and allocating GPU worker.
- `STREAMING`: Capturing internal audio, running JNI VAD + Opus, streaming speech frames, rendering subtitles.
- `PAUSED_BY_USER`: User tapped Pause in notification or `OverlayControlPill`; capture muted and WebSocket paused.
- `IDLE_SLEEP`: Automatic battery-saving sleep after `45 s` continuous VAD silence; GPU worker released, local VAD listening for speech wake-up.
- `DRM_BLOCKED`: `150` consecutive all-zero PCM frames detected while `AudioManager.isMusicActive == true`; warning shown on overlay.
- `RECONNECTING`: Network loss or Wi-Fi/5G handover; buffering up to `3 s` (`150` Opus frames) in `AudioRingBuffer` and attempting exponential backoff reconnect with `resume_session_id`.
- `QUOTA_EXHAUSTED`: Server closed stream with `4002` (`QUOTA_EXHAUSTED`); upgrade prompt displayed.
- `ERROR`: Unrecoverable capture, codec, or server failure requiring user action.

### `OverlayOrientationMode`
- `PORTRAIT_VERTICAL_VIDEO`: Optimized for vertical video platforms (Reels, TikTok, Shorts); default vertical band `65%–75%` screen height, horizontal margins avoiding right-hand action icons.
- `LANDSCAPE_CINEMA`: Optimized for full-screen landscape playback (YouTube, Twitch, Udemy, VLC); wide cinematic bottom bar (`85%` screen width, pinned near bottom safe inset).

### `QuotaLedgerReason`
- `CYCLE_GRANT`: Monthly entitlement reset/grant (`+1800` for `FREE`, `+36000` for `PRO`).
- `SESSION_DEBIT`: Atomic deduction of speech-active seconds consumed during a Cloud `translation_session`.
- `UPGRADE_BONUS`: Immediate delta credit when upgrading from `FREE` to `PRO` mid-cycle.
- `ADMIN_ADJUSTMENT`: Audited manual adjustment performed by `ADMIN`.

### `SyncStatus`
- `LOCAL_ONLY`: Exists exclusively in Android Room DB (Self-Hosted mode, `FREE` tier, or Cloud Sync disabled).
- `PENDING_UPLOAD`: Created/modified locally and awaiting background sync to PostgreSQL (`PRO` users with Cloud Sync enabled).
- `SYNCED`: Reconciled with PostgreSQL cloud storage.
- `PENDING_DELETE`: Soft-deleted locally; tombstone awaiting cloud propagation.
