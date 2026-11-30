# Application Flows, Routing & Finite State Machines

This document defines every navigation route, system surface, entity state machine (including strictly **forbidden transitions**), and end-to-end runtime sequence for **LiveTranslate Mobile**.

---

## 1. Complete Route & System Surface Map

### 1.1 Main App Compose Navigation Graph (`MainActivity`)

| Route / Screen ID | Access Level | Purpose | Entry Triggers | Exit / Next Transitions |
| :--- | :--- | :--- | :--- | :--- |
| `onboarding/permissions` | All | 3-step guided Permission Wizard (`POST_NOTIFICATIONS`, `SYSTEM_ALERT_WINDOW`, `MediaProjection` explanation). | First launch or missing mandatory permission on Start. | `home` (once required permissions granted or skipped to configure Self-Hosted). |
| `auth/login` | Unauthenticated (`CLOUD` mode) | Google Sign-In (Credential Manager) + Email/Password sign-in, plus "Use Self-Hosted Without Account" escape link. | User selects `CLOUD` mode without valid JWT; token refresh failure (`AUTH_TOKEN_EXPIRED`). | `home` (on auth success), `auth/register`, `settings/self-hosted` (on Self-Hosted switch). |
| `auth/register` | Unauthenticated (`CLOUD` mode) | Email + Password + Display Name registration. | Tap "Create Account" on `auth/login`. | `home` (auto-signed in with `FREE` 1,800s grant), `auth/login`. |
| `home` *(Tab 1)* | All (`GUEST_SELF_HOSTED`, `USER_FREE`, `USER_PRO`) | Primary cockpit: Connection Mode chip (`Cloud`/`Self-Hosted`), Quota Meter (Cloud) or Server Latency Badge (Self-Hosted), Source/Target Language selector, Quality toggle (`Draft`/`Hybrid`), Active Glossary selector, Giant **Start / Stop Live Translation** CTA. | App launch (default tab), Notification tap. | Launches `MediaProjection` system consent -> starts `AudioCaptureService` + `FloatingSubtitleService`; opens `paywall` sheet; navigates to Tabs 2–4. |
| `history` *(Tab 2)* | All | Local-first list of past `HistorySession` records with FTS4 full-text search bar, language filter, sync status badge, and swipe-to-delete. | Bottom nav Tab 2. | `history/detail/{sessionId}`. |
| `history/detail/{sessionId}` | All | Chronological finalized `Utterance` transcript, one-tap word/phrase save to Vocabulary, session rename, and export (`.srt` / `.txt`). | Tap session row in `history`. | Back to `history`; opens `SaveVocabSheet`. |
| `library` *(Tab 3)* | All | Segmented two-view hub: **Vocabulary Notebook** (saved words + context sentences) and **Custom Glossaries** (list of up to 20 glossaries). | Bottom nav Tab 3. | `library/glossary/{glossaryId}` (create/edit glossary), `VocabDetailSheet`. |
| `library/glossary/{glossaryId}` | All | Edit glossary name, language pair, and up to 50 `source_term -> target_term` rows. | Tap glossary or "+ New Glossary" in `library`. | Back to `library` (auto-saves to Room + queues sync if `PRO` & sync enabled). |
| `settings` *(Tab 4)* | All | Connection Mode & Self-Hosted URL config, Overlay Style Customizer, Account & Subscription management, Opt-in Cloud Sync toggle (`PRO`), Quota Ledger viewer, Privacy & Account Deletion. | Bottom nav Tab 4. | `settings/self-hosted`, `settings/overlay-style`, `settings/quota-ledger`, `paywall`, `auth/login`. |
| `settings/self-hosted` | All | Custom WSS URL input, optional Bearer API Key input (stored encrypted), private-LAN `ws://` acknowledgment toggle, one-tap `GET /health` Latency & Capabilities Test. | From `settings` or `home` server badge. | Back to `settings` / `home`. |
| `settings/overlay-style` | All | Live interactive preview of floating subtitle box (`Draft` + `Final` sample): font size (`14–28 sp`), background opacity (`0–90%`), max lines (`2–4`), text color preset, dual-language toggle, reset portrait/landscape positions. | From `settings` or `OverlayControlPill` quick-settings. | Back to `settings`. |
| `settings/quota-ledger` | `USER_FREE`, `USER_PRO` | Read-only chronological ledger of `CYCLE_GRANT`, `SESSION_DEBIT`, `UPGRADE_BONUS`, and `ADMIN_ADJUSTMENT` entries. | From `settings` or `home` quota meter tap. | Back to `settings`. |
| `paywall` *(Modal Bottom Sheet)* | `USER_FREE` | `FREE` vs `PRO` comparison, localized Google Play Billing subscription price, "Upgrade to Pro" button, "Restore Purchases", and "Or use Self-Hosted for free" note. | Tap Upgrade CTA, tap locked `HYBRID`/Sync feature, or `QUOTA_EXHAUSTED`. | Triggers Google Play Billing flow -> verifies via `POST /api/v1/billing/google/verify` -> dismisses on success. |

### 1.2 Android System Surfaces (Outside Main Activity)

| Surface | Android Component | Trigger | Primary Interactions |
| :--- | :--- | :--- | :--- |
| **Floating Subtitle Overlay** | `FloatingSubtitleService` (`WindowManager` + `ComposeView`) | Active `translation_session` (`CONNECTING`, `STREAMING`, `DRM_BLOCKED`, `RECONNECTING`, `PAUSED_BY_USER`) | Drag vertically (when unlocked), auto-adapt Portrait/Landscape, display Draft/Final subtitles, show DRM/Reconnecting status banners. |
| **Edge Control Pill** | Secondary `WindowManager` view attached to screen edge | Always visible while `FloatingSubtitleService` is running (remains touchable even during Click-Through Lock) | Single tap: Pause/Resume; Long press or expand chevron: Mini-toolbar (`Lock/Unlock`, `Dual-Lang`, `Quick Save Last Utterance`, `Swap/Change Lang`, `Stop`). |
| **Persistent Foreground Notification** | `AudioCaptureService` (`foregroundServiceType="mediaProjection"`) | Active capture lifecycle | Shows live status (`Streaming` / `Paused` / `Idle Sleep`) + 3 action buttons: **Pause/Resume**, **Lock/Unlock Overlay**, **Stop**. |
| **Quick Settings Tile** | `QuickTranslateTileService` (`TileService`) | User pulls down Android Quick Settings shade while inside YouTube/Reels/TikTok | If `IDLE`: launches transparent `MediaProjectionConsentActivity` to request OS consent and start overlay immediately. If active: stops session cleanly. |

---

## 2. Finite State Machines (FSM)

### 2.1 Live Translation Session FSM (`SessionState`)

```mermaid
stateDiagram-v2
    [*] --> IDLE
    IDLE --> PERMISSIONS_REQUIRED : "Start tapped (missing overlay/notif perm)"
    PERMISSIONS_REQUIRED --> IDLE : "User cancels wizard"
    PERMISSIONS_REQUIRED --> CONNECTING : "All perms + MediaProjection granted"
    IDLE --> CONNECTING : "Start tapped + MediaProjection granted"

    CONNECTING --> STREAMING : "session_ready received"
    CONNECTING --> QUOTA_EXHAUSTED : "WS close 4002"
    CONNECTING --> ERROR : "Invalid URL / Auth failed / Native codec error"
    CONNECTING --> IDLE : "User cancels"

    STREAMING --> PAUSED_BY_USER : "User taps Pause (Pill/Notification)"
    PAUSED_BY_USER --> STREAMING : "User taps Resume"
    PAUSED_BY_USER --> IDLE : "User taps Stop / MediaProjection revoked"

    STREAMING --> IDLE_SLEEP : "45s continuous VAD silence"
    IDLE_SLEEP --> CONNECTING : "Local VAD detects speech (instant wake)"
    IDLE_SLEEP --> IDLE : "User taps Stop / MediaProjection revoked"

    STREAMING --> DRM_BLOCKED : "150 consecutive zero-PCM frames + isMusicActive"
    DRM_BLOCKED --> STREAMING : "Non-zero PCM audio resumes"
    DRM_BLOCKED --> IDLE : "User taps Stop"

    STREAMING --> RECONNECTING : "Network drop / Wi-Fi to 5G / WS 1011 or 4503"
    RECONNECTING --> STREAMING : "Reconnect + resume_session_id succeeded + ring flushed"
    RECONNECTING --> QUOTA_EXHAUSTED : "WS close 4002 on reconnect"
    RECONNECTING --> ERROR : "6 retries exhausted (>30s)"
    RECONNECTING --> IDLE : "User taps Stop"

    STREAMING --> QUOTA_EXHAUSTED : "WS close 4002 mid-session"
    STREAMING --> IDLE : "User taps Stop / MediaProjection.onStop()"
    STREAMING --> ERROR : "Fatal codec or protocol error (4000/4009)"

    QUOTA_EXHAUSTED --> IDLE : "User dismisses / switches to Self-Hosted"
    ERROR --> IDLE : "User dismisses or retries from Home"
```

**Explicitly Forbidden Transitions (`SessionState`):**
- `IDLE -> STREAMING` directly (MUST obtain `MediaProjection` + complete `CONNECTING` handshake first).
- `QUOTA_EXHAUSTED -> RECONNECTING` (auto-reconnect loop MUST terminate immediately on WS `4002` to prevent request storms).
- `DRM_BLOCKED -> RECONNECTING` (client MUST NOT stream zero-PCM frames or burn reconnect attempts while DRM is blocking audio).
- `PAUSED_BY_USER -> STREAMING` via VAD trigger (only an explicit user Resume action may exit `PAUSED_BY_USER`).

### 2.2 Utterance Lifecycle FSM (`SubtitleStatus`)

```mermaid
stateDiagram-v2
    [*] --> DRAFT : "First subtitle_diff(utt_id=N, status=draft)"
    DRAFT --> DRAFT : "Incremental subtitle_diff(utt_id=N, status=draft)"
    DRAFT --> FINAL : "subtitle_diff(utt_id=N, status=final) [NLLW or LLM]"
    [*] --> FINAL : "Short utterance emitted directly as final"
    FINAL --> [*] : "Persisted to Room history_utterances"
```

**Explicitly Forbidden Transitions (`SubtitleStatus`):**
- `FINAL -> DRAFT` for the same `utt_id` (MUST be silently dropped by `OverlaySubtitleReducer` to prevent jitter or stale out-of-order overwrites).
- `FINAL -> FINAL` mutation after persistence unless `polished_by_llm` upgrades `false -> true` within the `2,500 ms` Tier 2 window.

### 2.3 Subscription Entitlement FSM (`SubscriptionTier` / `SubscriptionStatus`)

```mermaid
stateDiagram-v2
    [*] --> FREE : "User registers (1,800s grant)"
    FREE --> PRO_ACTIVE : "Google Play verify OK (UPGRADE_BONUS -> 36,000s)"
    PRO_ACTIVE --> PRO_ACTIVE : "Monthly renewal RTDN (CYCLE_GRANT -> 36,000s)"
    PRO_ACTIVE --> PRO_GRACE_PERIOD : "Payment retry RTDN (SUBSCRIPTION_IN_GRACE_PERIOD)"
    PRO_GRACE_PERIOD --> PRO_ACTIVE : "Payment recovered RTDN"
    PRO_GRACE_PERIOD --> FREE : "Grace expired RTDN (downgrade to FREE)"
    PRO_ACTIVE --> PRO_CANCELED : "User cancels (keeps PRO until expires_at)"
    PRO_CANCELED --> FREE : "expires_at reached (downgrade to FREE)"
    PRO_ACTIVE --> FREE : "Admin/Play Refund Revocation (SUBSCRIPTION_REVOKED)"
```

**Explicitly Forbidden Transitions:**
- `FREE -> PRO_ACTIVE` triggered solely by client flag without backend Google Play Developer API receipt verification.

### 2.4 Local-First Sync Record FSM (`SyncStatus`)

```mermaid
stateDiagram-v2
    [*] --> LOCAL_ONLY : "Created in SELF_HOSTED / FREE / Sync OFF"
    [*] --> PENDING_UPLOAD : "Created in PRO with Cloud Sync ON"
    LOCAL_ONLY --> PENDING_UPLOAD : "PRO user enables Cloud Sync"
    PENDING_UPLOAD --> SYNCED : "POST /api/v1/sync/push accepted"
    SYNCED --> PENDING_UPLOAD : "Record edited locally (updated_at bumped)"
    SYNCED --> PENDING_DELETE : "User deletes locally (tombstone)"
    PENDING_DELETE --> [*] : "Push accepted -> hard-pruned after 30 days"
```

---

## 3. Critical End-to-End Sequence Diagrams

### 3.1 Live Streaming, Hybrid Translation & Speech-Active Quota Debit

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant Android as Android AudioCaptureService + Overlay
    participant Gateway as FastAPI Gateway + Redis
    participant Worker as WhisperLiveKit GPU Worker
    participant LLM as OpenAI-Compat LLM (Tier 2)
    participant DB as PostgreSQL

    User->>Android: Tap Start (source=auto, target=tr, quality=hybrid)
    Android->>Gateway: WSS /v1/stream?source_lang=auto&target_lang=tr&mode=diff&codec=opus&quality=hybrid (Bearer JWT)
    Gateway->>DB: Check user_quotas.remaining_seconds > 0 & tier == PRO
    Gateway->>Worker: Open internal WS to least-loaded GPU worker
    Gateway-->>Android: {"type":"session_ready","session_id":"...","effective_quality":"hybrid","remaining_seconds":36000}
    Android->>Gateway: {"type":"session_config","glossary_terms":[...]}
    Gateway->>Worker: Forward glossary_terms

    loop Every 20ms active speech frame (Silero VAD == SPEECH)
        Android->>Gateway: Binary Opus Frame (20ms, ~50 bytes)
        Gateway->>Worker: Forward Binary Opus Frame
        Worker->>Worker: Opus Decode -> SimulStreaming ASR -> NLLW Draft (<90ms)
        Worker-->>Gateway: {"type":"subtitle_diff","utt_id":1,"status":"draft","src":"...","tr":"..."}
        Gateway-->>Android: Forward draft diff (renders italic/72% opacity)
    end

    Note over Android: 600ms VAD hang-over finishes -> Silence
    Android->>Gateway: {"type":"vad_pause","client_ts":...}
    Gateway->>Worker: Forward vad_pause
    Worker->>LLM: Async polish (utt_1 + last 4 finalized + glossary, timeout 2500ms)
    alt LLM responds <= 2500ms
        LLM-->>Worker: Polished idiomatic Turkish
        Worker-->>Gateway: {"type":"subtitle_diff","utt_id":1,"status":"final","polished_by_llm":true,...}
    else LLM times out > 2500ms
        Worker-->>Gateway: {"type":"subtitle_diff","utt_id":1,"status":"final","polished_by_llm":false,...}
    end
    Gateway-->>Android: Forward final diff (renders crisp white + saves to Room DB)

    Note over Gateway,DB: Every 30s of accumulated speech frames (1500 frames)
    Gateway->>DB: ACID TX: Lock user_quotas -> debit 30s -> append SESSION_DEBIT ledger
    Gateway-->>Android: {"type":"quota_update","remaining_seconds":35970,"session_debited_seconds":30}
```

### 3.2 Wi-Fi to 5G Network Handover with 3-Second Ring Buffer

```mermaid
sequenceDiagram
    autonumber
    participant Audio as AudioCapture + JNI Opus
    participant Ring as AudioRingBuffer (150 frames / 3s)
    participant WS as StreamWebSocketClient
    participant Gateway as FastAPI Gateway + Redis
    participant Worker as Pinned GPU Worker

    Note over WS,Gateway: Wi-Fi drops during video playback -> Switching to 5G
    WS->>WS: State = RECONNECTING; Keep resume_session_id
    Gateway->>Gateway: Set Redis session:resume:{id} TTL = 30s; hold Worker context

    loop While offline (up to 3,000 ms)
        Audio->>Ring: Push 20ms active Opus frames (FIFO, max 150)
    end

    WS->>Gateway: WSS /v1/stream?...&resume_session_id={id} (backoff 500ms)
    Gateway->>Gateway: Verify JWT sub == redis.user_id -> Lookup pinned Worker
    Gateway->>Worker: Reattach session {id}
    Gateway-->>WS: {"type":"session_ready","resumed":true,...}
    WS->>Ring: Drain buffered Opus frames in FIFO order
    Ring-->>WS: Burst send buffered frames
    WS->>Gateway: Forward burst + resume live Opus frames
    WS->>WS: State = STREAMING (zero dropped words, continuous utt_id)
```

### 3.3 DRM Silence Detection & 45-Second Idle Sleep Recovery

```mermaid
sequenceDiagram
    autonumber
    participant OS as Android AudioManager & AudioRecord
    participant DRM as DrmSilenceDetector
    participant VAD as SileroVadProcessor
    participant WS as StreamWebSocketClient
    participant UI as FloatingSubtitleService

    Note over OS,UI: Case A: User opens Netflix (DRM ALLOW_CAPTURE_BY_NONE)
    OS->>DRM: 150 consecutive 20ms all-zero PCM frames (3s) + isMusicActive == true
    DRM->>WS: Suppress audio upload; send vad_pause
    DRM->>UI: State = DRM_BLOCKED ("This app blocks internal audio due to DRM")
    Note over OS,UI: User switches back to YouTube (non-zero PCM arrives)
    OS->>DRM: Non-zero PCM frame received
    DRM->>UI: State = STREAMING (banner clears automatically)

    Note over OS,UI: Case B: User pauses YouTube video for 45 seconds
    OS->>VAD: 2,250 consecutive silent 20ms frames (45s)
    VAD->>WS: Close WS cleanly (code 1000, reason="idle_sleep") to free GPU
    VAD->>UI: State = IDLE_SLEEP (overlay dims to minimal dot; 0 quota used)
    Note over OS,UI: User presses Play on YouTube
    OS->>VAD: Speech detected!
    VAD->>WS: Reconnect WSS + prepend 200ms (10 frames) lookback buffer
    WS->>UI: State = STREAMING (< 400ms wake-up)
```
