# Product Requirements Document (PRD) — LiveTranslate Mobile

## 1. Executive Vision & Problem Statement

### 1.1 Problem Statement
Millions of Android users consume foreign-language video content daily across YouTube, Instagram Reels, TikTok, Twitch, Kick, Udemy, mobile web browsers, and local video players (VLC, MX Player). Most short-form clips, live streams, and niche tutorials lack native subtitles or only provide delayed, low-quality auto-captions in a single language. Existing mobile translation apps rely on microphone capture—which fails completely when wearing headphones, picks up room echo/background noise, and breaks when phone volume is lowered—or attempt to run heavy AI models directly on-device, causing rapid battery drain and thermal throttling.

### 1.2 Product Vision
**LiveTranslate Mobile** is a **100% Native Android** live video subtitle translation system paired with a scalable **WhisperLiveKit GPU Backend**. Without requiring headphones or microphone access, it captures clean digital internal playback audio (`AudioPlaybackCapture`), eliminates silence on-device via JNI Voice Activity Detection (`VAD`), compresses speech to ultra-low-bandwidth `20 kbps` Opus streams, and renders fluent, low-latency (`360–700 ms`) dual-stage subtitles directly over any non-DRM video application via a floating `WindowManager` Jetpack Compose overlay.

The product supports a **Hybrid Deployment & Business Model**:
1. **Managed Cloud Mode (`CLOUD`)**: Multi-tenant SaaS backed by FastAPI Gateway, Redis, PostgreSQL, and CUDA `WhisperLiveKit` GPU workers with Google Play Billing (`FREE` and `PRO` tiers) and fair **speech-active second** quota metering.
2. **Self-Hosted Mode (`SELF_HOSTED`)**: Free, unlimited, zero-account mode enabling power users and developers to point the Android app directly to their own GPU PC or private server (via LAN, Tailscale, or Cloudflare Tunnel) running the same open backend container.

### 1.3 Target Platform & Technical Envelope
- **Mobile Client:** 100% Native Android (`minSdk = 29` / Android 10+, `targetSdk = 35`), Kotlin 2.x, Jetpack Compose, Material 3, Android NDK (C/C++ `libopus` + local VAD).
- **Backend Monorepo:** Python 3.12 FastAPI Gateway + Redis + PostgreSQL + CUDA Docker `WhisperLiveKit` GPU Inference Worker (`SimulStreaming` / `Qwen3-ASR-causal` + local `NLLW` + OpenAI-compatible Tier 2 LLM adapter).

### 1.4 Explicit Non-Goals (Out of Scope for v1.0)
- **No iOS / Cross-Platform (Flutter / React Native) client:** Android-only native architecture to eliminate platform-channel overhead for real-time audio and system overlays.
- **No DRM Bypass:** Apps enforcing `ALLOW_CAPTURE_BY_NONE` (Netflix, Disney+, Amazon Prime Video) cannot legally or technically have their audio captured via `AudioPlaybackCapture`. LiveTranslate detects and informs the user gracefully—it never attempts root hooks or DRM circumvention.
- **No Fully Offline On-Device ASR/LLM in v1.0:** On-device offline translation (Sherpa-ONNX / Gemma 3n) is explicitly deferred to v2.0 (Future Phase 5).
- **No Raw Audio Persistence or Video Recording:** LiveTranslate never records screen video frames and never saves PCM or Opus audio to disk or cloud storage.
- **No Pay-As-You-Go Top-Up Packs in v1.0:** Commercial monetization uses `FREE` and `PRO` recurring Google Play subscriptions only.

---

## 2. Personas & User Roles Summary

| Persona | Canonical Role | Primary Use Case | Mode & Entitlement |
| :--- | :--- | :--- | :--- |
| **Casual Mobile Viewer** | `USER_FREE` | Watches English/Japanese Reels, TikToks, and YouTube Shorts; wants quick real-time Turkish (or native language) subtitles without paying upfront. | `CLOUD` mode, `FREE` tier (`1,800 s` / 30 min per cycle, `DRAFT_ONLY` NLLW, local history). |
| **Power Learner / Stream Fan** | `USER_PRO` | Watches long Twitch/Kick streams, Udemy lectures, anime, or podcasts; needs natural idiomatic translations (slang/technical terms), custom glossaries, vocabulary notebook, and cloud history sync. | `CLOUD` mode, `PRO` tier (`36,000 s` / 600 min per cycle, `HYBRID` NLLW + LLM polish, custom glossaries, optional Cloud Sync). |
| **GPU Hobbyist / Privacy Self-Hoster** | `GUEST_SELF_HOSTED` | Owns an NVIDIA RTX 3060/4060+ PC; runs the Dockerized `WhisperLiveKit` backend locally over Tailscale/Cloudflare Tunnel for unlimited, zero-cost private translation. | `SELF_HOSTED` mode, no Cloud account required, zero quota enforcement, local-only Room DB. |
| **Platform Operator** | `ADMIN` | Monitors GPU worker utilization, inspects Redis session metrics, handles support escalations and audited quota adjustments. | Backend Admin API only (not exposed in consumer Android UI). |

---

## 3. Global Business Invariants (Non-Negotiable Laws)

1. **Zero Raw Audio Persistence (Privacy Law):** Neither the Android client nor the Backend (Gateway or Worker) may ever write captured PCM audio, encoded Opus packets, or screen pixels to persistent storage (filesystem, Room DB, PostgreSQL, Redis, or log files). Audio exists strictly in volatile RAM and is overwritten/freed immediately after inference.
2. **Integer Speech-Active Second Metering (Billing Law):** All Cloud quotas, balances, debits, and grants MUST be represented strictly as non-negative **64-bit integers** in units of `speech_active_seconds` (never floating-point minutes). Silent frames, `vad_pause` intervals, `PAUSED_BY_USER`, `DRM_BLOCKED`, and `IDLE_SLEEP` MUST deduct exactly `0` seconds.
3. **Server-Side Authority for Entitlements & Quotas:** The Android client MUST never authoritatively compute remaining quota or self-grant `PRO` status. All quota debits, Google Play purchase receipt verifications, and `HYBRID` quality gates are enforced strictly server-side by the Gateway + PostgreSQL/Redis.
4. **Zero-Leak Self-Hosted Isolation:** When `connection_mode == SELF_HOSTED`, the Android app MUST send zero requests to the managed Cloud Gateway, MUST NOT require login, MUST NOT trigger Cloud Sync, and MUST allow unlimited streaming bounded only by the user's own server.
5. **Immutable Append-Only Quota Ledger:** Every quota balance change in PostgreSQL MUST be recorded as an immutable `QuotaLedgerEntry` inside an ACID transaction alongside the cached balance update on `user_quotas`. Ledger entries are never updated or deleted.
6. **UTC Timestamps Everywhere:** All server timestamps, billing cycle boundaries, WebSocket `client_ts` / `server_ts`, and Room DB sync watermarks MUST be stored in UTC (`ISO-8601` strings or Unix epoch milliseconds `int64`).
7. **Deterministic DRM Transparency:** When internal playback capture returns `150` consecutive `20 ms` all-zero PCM frames (`3,000 ms`) while `AudioManager.isMusicActive == true`, the client MUST transition to `DRM_BLOCKED`, halt server audio transmission (saving quota and bandwidth), and display a clear user-facing notice on the overlay.
8. **Strict Monotonic `utt_id` Ordering:** Within a single `translation_session` (including across `resume_session_id` reconnects), utterance IDs (`utt_id`) are strictly positive integers (`1, 2, 3, ...`) assigned by the server. A `FINAL` utterance for a given `utt_id` MUST NEVER be overwritten by a subsequent `DRAFT` message for the same `utt_id`.

---

## 4. Functional Modules Breakdown

### Module 1: Connection Mode, Authentication & Subscription Entitlements
- **User Stories:**
  - As a user, I can switch between **Cloud Mode** and **Self-Hosted Mode** from the Home/Settings screen at any time when no session is active.
  - As a Cloud user, I can sign in with **Google Sign-In (OAuth 2.0 ID Token)** or **Email + Password**, view my remaining speech-active minutes for the current 30-day cycle, and upgrade to **Pro** via Google Play Billing.
  - As a Self-Hosted user, I can enter my custom WSS URL (e.g., `wss://my-gpu.ts.net/v1/stream`) plus an optional Bearer access token, run a one-tap **Connection & Latency Test**, and start translating immediately without signing into Cloud.
- **Business Rules:**
  - `FREE` Cloud accounts automatically receive a `CYCLE_GRANT` of `1,800` `speech_active_seconds` upon registration and every `30` days thereafter (non-rollover: unused balance resets to exact tier allowance at cycle boundary).
  - Upgrading `FREE -> PRO` verifies the Google Play `purchase_token` via Google Play Developer API on the backend, sets `subscription_tier = PRO`, resets `cycle_end_at` to Google Play's `expiryTimeMillis`, and credits an `UPGRADE_BONUS` so remaining balance reaches at least `36,000` seconds (capped at `36,000` seconds per active cycle).
  - If a `PRO` subscription expires or is revoked (via Google Play Real-Time Developer Notifications / RTDN or periodic verification), the user downgrades to `FREE` at period end; `HYBRID` requests degrade gracefully to `DRAFT_ONLY` with an informational notice.
  - Self-Hosted custom URLs MUST validate scheme (`wss://` required in production builds; `ws://` allowed only for RFC1918 local LAN/Tailscale IPs `10.x.x.x`, `192.168.x.x`, `172.16-31.x.x`, `100.64-127.x.x`, or `127.0.0.1` with explicit user acknowledgment).
- **Edge Cases:**
  - Switching `connection_mode` while a `translation_session` is `STREAMING` is blocked in UI until the user stops the active session.
  - Cloud user reaches `0` remaining seconds mid-session: Gateway allows the currently active utterance to flush (up to `5 s` grace), then closes the WebSocket cleanly with code `4002` (`QUOTA_EXHAUSTED`).

### Module 2: Internal Audio Capture, JNI VAD, Opus Codec & DRM Detection
- **User Stories:**
  - As a user, I grant Android `MediaProjection`, `SYSTEM_ALERT_WINDOW`, and `POST_NOTIFICATIONS` permissions via a guided step-by-step Permission Wizard and start live translation from either the Home screen or the Android **Quick Settings Tile**.
  - As a user watching a foreign video without headphones (even at 5% volume), the app captures crystal-clear internal playback audio without picking up room noise.
- **Business Rules:**
  - Capture uses `AudioPlaybackCaptureConfiguration` matching `USAGE_MEDIA`, `USAGE_GAME`, and `USAGE_UNKNOWN` at `16,000 Hz`, `CHANNEL_IN_MONO`, `ENCODING_PCM_16BIT` (`320` samples / `640` bytes per `20 ms` frame).
  - Runs strictly inside an Android `ForegroundService` declared with `android:foregroundServiceType="mediaProjection"` and a persistent notification displaying **Pause / Resume / Stop** controls.
  - Every `20 ms` PCM frame passes sequentially through:
    1. **DRM Silence Detector (`DrmSilenceDetector`)**: Checks if all `320` PCM samples equal `0` while `AudioManager.isMusicActive == true`. Reaching `150` consecutive all-zero frames (`3,000 ms`) transitions state to `DRM_BLOCKED` and stops VAD/Opus streaming until non-zero audio resumes.
    2. **JNI Local VAD (`VadProcessor`)**: Evaluates speech probability. Includes a **`200 ms` pre-speech lookback (`10` frames)** and **`600 ms` hang-over tail (`30` frames)** so initial consonants and trailing syllables are never clipped.
    3. **JNI Opus Encoder (`libopus`)**: Encodes active speech `20 ms` frames at `20 kbps` VBR (`OPUS_APPLICATION_VOIP`, complexity `5`, DTX off because VAD already gates frames).
  - When VAD transitions from `SPEECH -> SILENCE` (after the `600 ms` hang-over), the client sends a JSON control frame `{"type": "vad_pause", "client_ts": <epoch_ms>}` and stops sending binary Opus frames.
  - If VAD remains in `SILENCE` for `45,000 ms` (`45` consecutive seconds), the client enters `IDLE_SLEEP`, closes the remote WebSocket gracefully (`1000` normal closure with `reason="idle_sleep"`) to free GPU worker capacity, and keeps local capture + VAD running. The instant VAD detects speech again, the client reconnects and replays the `200 ms` lookback frames.

### Module 3: Resilient Streaming, Ring Buffer & Two-Tier Hybrid Translation
- **User Stories:**
  - As a user switching from home Wi-Fi to 5G mobile data while watching a video, subtitles recover seamlessly without losing the sentence currently being spoken.
  - As a Pro (or Self-Hosted Hybrid) user, I see instant translated text while the speaker talks (`< 700 ms`), and the moment a sentence finishes, it smoothly refines into natural, idiomatic phrasing respecting video context and my custom glossary.
- **Business Rules:**
  - **Ring Buffer (`AudioRingBuffer`)**: Fixed circular buffer of `150` encoded Opus frames (`3,000 ms`). During `RECONNECTING` state, VAD-active Opus frames are pushed into the ring buffer (oldest overwritten if disconnect exceeds `3 s`). Upon successful reconnect using `resume_session_id` (valid for `30 s` in Redis), buffered frames are flushed in FIFO order before resuming live frames.
  - **Simultaneous ASR (`WhisperLiveKit` Worker)**: Decodes Opus frames (`16 kHz` mono PCM16) and streams into `SimulStreaming` (`whisper-large-v3-turbo`) or `Qwen3-ASR-causal` (configurable per worker pool) with `?mode=diff` incremental tracking.
  - **Tier 1 Instant Draft (`NLLW`)**: Runs locally on the GPU worker (`< 90 ms`), emitting `subtitle_diff` frames with `"status": "draft"` containing `utt_id`, `src`, `tr`, and optional `speaker`.
  - **Tier 2 Contextual Final Polish (OpenAI-Compatible LLM)**: Triggered asynchronously when an utterance finalizes AND `translation_quality == HYBRID`. Sends:
    - Current finalized `source_text` and Tier 1 `NLLW` draft `translated_text`.
    - Sliding window of the **last `4` finalized utterances** (`source_text` + `translated_text`) from the current session.
    - Up to **`50` active `glossary_term` pairs** from the user's selected `CustomGlossary`.
    - Strict `2,500 ms` timeout: if the LLM fails or times out, the worker falls back immediately to the Tier 1 `NLLW` result and emits `"status": "final"` so subtitles never stall.

### Module 4: Floating Subtitle Overlay & Adaptive Video UX
- **User Stories:**
  - As a user watching vertical TikTok/Reels videos, the subtitle overlay does not block the right-hand like/comment icons or bottom video description, and I can drag it vertically with one finger.
  - As a user rotating my phone to full-screen landscape YouTube/Twitch, the overlay automatically transforms into a wide cinematic bottom bar.
  - As a user who wants to scrub or pause the video underneath, I toggle **Click-Through Lock** so all touches pass directly to the video player.
- **Business Rules:**
  - Rendered via `WindowManager` (`TYPE_APPLICATION_OVERLAY`) hosting a lifecycle-aware Jetpack `ComposeView`.
  - **Adaptive Layout:**
    - `PORTRAIT_VERTICAL_VIDEO`: Default Y-position at `70%` screen height (band `65%–75%`), width `78%` left-aligned with `16 dp` left margin and `64 dp` right clearance (avoiding vertical social UI buttons).
    - `LANDSCAPE_CINEMA`: Automatically switches on `Configuration.ORIENTATION_LANDSCAPE` to `85%` width, centered horizontally, `24 dp` above bottom navigation safe inset.
  - **Visual Hierarchy:**
    - `FINAL` utterances render at `100%` opacity, `FontWeight.Medium`, crisp white `#FFFFFF`.
    - Active `DRAFT` utterance renders below/inline at `72%` opacity, `FontStyle.Italic`, soft ice-white `#D6E4FF`, smoothly animating to solid white when `FINAL` arrives.
    - Optional Dual-Language display (toggled by user): smaller `source_text` line above `translated_text`.
  - **Click-Through Lock (`FLAG_NOT_TOUCHABLE`) & Edge Control Pill:**
    - When `click_through_locked == true`, the main subtitle box applies `FLAG_NOT_TOUCHABLE`, while the small edge-snapping `OverlayControlPill` remains touchable (`36 dp x 56 dp` translucent handle on screen edge).
    - Pill single-tap toggles **Pause / Resume**; long-press (or expand tap) opens a compact mini-toolbar (**Unlock/Lock**, **Switch Languages**, **Toggle Source Text**, **Save Last Utterance to Vocab**, **Stop**).
  - **Customizable Style (DataStore):** Font size (`14 sp–28 sp`), background opacity (`0%–90%`), text color preset, max visible lines (`2–4`), dual-language toggle, and portrait/landscape saved Y offsets.

### Module 5: Custom Terminology Glossaries, History & Vocabulary Notebook
- **User Stories:**
  - As a user watching anime, gaming streams, or coding tutorials, I create a custom glossary (e.g., `"Tech Talk"`: `"Kubernetes" -> "Kubernetes"`, `"sharding" -> "parçalama"`) and attach it to my live session so the LLM translates terms consistently.
  - As a language learner, I tap any word or finalized utterance in the History screen (or quick-save from the overlay mini-toolbar) to store it in my Vocabulary Notebook with its original context sentence.
- **Business Rules:**
  - **Custom Glossaries:** Up to `20` glossaries per user, max `50` term pairs per glossary (`source_term` 1–80 chars, `target_term` 1–80 chars). Active glossary ID can be selected before starting a session; terms are sent during WebSocket handshake (`glossary_terms` init frame) and applied in `HYBRID` mode (and ASR context hints).
  - **Subtitle History (Local-First):** Every `FINAL` utterance is batch-inserted into local Android **Room DB** grouped under its `HistorySession` (timestamp, source/target language, detected app label if known or user-editable title, utterance count). Users can search history full-text, export a session as `.srt` or `.txt`, or delete sessions.
  - **Vocabulary Notebook:** Stores `term`, `translation`, `source_lang`, `target_lang`, `context_source_sentence`, `context_translated_sentence`, and `created_at`.
  - **Optional Cloud Sync (`PRO` Cloud Users Only):** Disabled by default until toggled ON in Settings (opt-in privacy). Syncs `HistorySession`, finalized `Utterance`, `VocabularyEntry`, and `CustomGlossary` delta changes to PostgreSQL via incremental cursor (`updated_after`) with Last-Write-Wins (`updated_at` UTC) conflict resolution.

---

## 5. Exact Mathematical & Domain Formulas

All formulas below MUST be implemented deterministically and covered by 100% unit test assertions.

### 5.1 Speech-Active Quota Metering Formula (Server-Side)
Each incoming binary WebSocket frame from the Android client represents exactly **one `20 ms` Opus frame** (`FRAME_DURATION_MS = 20`).

Let $N_{\text{valid}}$ be the number of valid non-empty Opus audio frames decoded by the Worker during a Cloud `translation_session` (or checkpoint flush interval of $30\text{ s}$).

$$\text{active\_ms} = N_{\text{valid}} \times 20$$

$$\text{debited\_seconds} = \left\lceil \frac{\text{active\_ms}}{1000} \right\rceil = \begin{cases} 0 & \text{if } N_{\text{valid}} = 0 \\ \lfloor (N_{\text{valid}} \times 20 + 999) / 1000 \rfloor & \text{if } N_{\text{valid}} > 0 \end{cases}$$

For periodic mid-session checkpoint debits (every $50$ valid frames $= 1,000\text{ ms}$), the server accumulates exact frame count in Redis (`session:{id}:unbilled_frames`) and debits exact integer chunks:
- Mid-session flush: $\text{chunk\_seconds} = \lfloor \text{unbilled\_frames} / 50 \rfloor$, leaving remainder $\text{unbilled\_frames} \bmod 50$ carried forward (zero double-rounding!).
- Session close final flush: if remaining $\text{unbilled\_frames} > 0$, debit $\lceil (\text{unbilled\_frames} \times 20) / 1000 \rceil = 1\text{ second}$.

**Worked Numerical Examples (Unit Test Vectors):**
1. **Zero speech session (silence / DRM blocked):** $N_{\text{valid}} = 0 \implies \text{debited\_seconds} = 0$.
2. **Exact 10-second speech clip:** $N_{\text{valid}} = 500$ frames $\implies \text{active\_ms} = 10,000 \implies \text{debited\_seconds} = 10$.
3. **10.02-second speech clip (fractional tail):** $N_{\text{valid}} = 501$ frames $\implies$ mid-session debits $10\text{ s}$ ($500$ frames), remainder $1$ frame at close $\implies +1\text{ s} \implies \text{total debited} = 11\text{ s}$.
4. **60-minute video with 35% silence/music:** Total video $= 3,600\text{ s}$, speech ratio $= 0.65 \implies$ active speech $= 2,340\text{ s}$ ($N_{\text{valid}} = 117,000$ frames) $\implies \text{debited\_seconds} = 2,340\text{ s}$ ($39\text{ min}$ billed, saving $21\text{ min}$ of quota).

### 5.2 Quota Balance & Upgrade Delta Formula
- `FREE` monthly grant: $Q_{\text{FREE}} = 1,800\text{ s}$ ($30\text{ min}$).
- `PRO` monthly grant: $Q_{\text{PRO}} = 36,000\text{ s}$ ($600\text{ min}$).
- Remaining balance invariant: $B_{\text{remaining}} = \max(0, B_{\text{previous}} - \text{debited\_seconds})$.
- Mid-cycle `FREE -> PRO` upgrade bonus:
  $$\text{upgrade\_bonus} = \max\left(0,\ Q_{\text{PRO}} - B_{\text{current}}\right)$$
  *Worked Example:* User is on `FREE` with $B_{\text{current}} = 600\text{ s}$ remaining and upgrades to `PRO`. $\text{upgrade\_bonus} = 36,000 - 600 = +35,400\text{ s}$, resulting in exact new balance $B_{\text{new}} = 36,000\text{ s}$.

### 5.3 Opus Bandwidth & Data Consumption Formula
- Raw PCM16 mono ($16\text{ kHz}$):
  $$R_{\text{PCM}} = 16,000\text{ samples/s} \times 16\text{ bits/sample} = 256,000\text{ bps} = 256\text{ kbps}$$
  $$\text{Data}_{\text{PCM/hr}} = \frac{256,000 \times 3,600}{8 \times 1,000,000} = 115.2\text{ MB/hour}$$
- Opus VBR target ($20\text{ kbps}$) with speech activity ratio $\alpha \in [0, 1]$ (typical video $\alpha = 0.65$):
  $$\text{Data}_{\text{Opus/hr}}(\alpha) = \frac{20,000 \times 3,600}{8 \times 1,000,000} \times \alpha = 9.0 \times \alpha\text{ MB/hour}$$
  *Worked Example:* At $\alpha = 0.65$ (35% silence/music), $\text{Data}_{\text{Opus/hr}}(0.65) = 9.0 \times 0.65 = 5.85\text{ MB/hour}$ (a **94.92%** bandwidth reduction compared to raw PCM).

### 5.4 Audio Frame, Ring Buffer & Timeout Constants
- **PCM Frame Size:** $16,000\text{ Hz} \times 0.020\text{ s} = 320\text{ Int16 samples} = 640\text{ bytes}$.
- **VAD Pre-Speech Lookback:** $200\text{ ms} \div 20\text{ ms} = 10\text{ frames}$.
- **VAD Hang-Over Tail:** $600\text{ ms} \div 20\text{ ms} = 30\text{ frames}$.
- **DRM Silence Threshold:** $3,000\text{ ms} \div 20\text{ ms} = 150\text{ consecutive all-zero PCM frames}$ (with `AudioManager.isMusicActive == true`).
- **Reconnect Ring Buffer Capacity:** $3,000\text{ ms} \div 20\text{ ms} = 150\text{ encoded Opus frames}$.
- **Idle Sleep Threshold:** $45,000\text{ ms} \div 20\text{ ms} = 2,250\text{ consecutive silent VAD frames}$ (`45` seconds).
- **Reconnect Exponential Backoff:** $\text{delay}_k = \min(16,000\text{ ms},\ 500\text{ ms} \times 2^{k}) + \text{jitter}(0..250\text{ ms})$ for attempt $k \in \{0, 1, 2, 3, 4, 5\}$ (`~0.5s, 1s, 2s, 4s, 8s, 16s`; max `6` retries within `30 s` resume grace window before falling back to fresh session or `ERROR`).

### 5.5 End-to-End First-Word Latency Budget
$$T_{\text{total}} = T_{\text{capture}} + T_{\text{opus\_vad}} + \frac{T_{\text{RTT}}}{2} + T_{\text{wlk\_asr}} + T_{\text{translate}} + \frac{T_{\text{RTT}}}{2} + T_{\text{ui}}$$

| Stage | Min Target (ms) | Max Target (ms) | Notes |
| :--- | :---: | :---: | :--- |
| $T_{\text{capture}}$ (`AudioPlaybackCapture`) | `20` | `40` | Hardware `getMinBufferSize` |
| $T_{\text{opus\_vad}}$ (JNI VAD + Opus 20 ms) | `20` | `20` | Single frame, zero heap alloc |
| $T_{\text{RTT}}$ (WSS Round-Trip Network) | `60` | `140` | Regional edge (Frankfurt / Istanbul) |
| $T_{\text{wlk\_asr}}$ (`SimulStreaming` / `Qwen3-ASR-causal`) | `200` | `400` | CUDA FP16/BF16 incremental decode |
| $T_{\text{translate}}$ (Tier 1 Local `NLLW` Draft) | `40` | `90` | Colocated on same GPU worker |
| $T_{\text{ui}}$ (Android `ComposeView` Overlay) | `8` | `16` | Hardware-accelerated 60/120 Hz frame |
| **Total First-Word Latency ($T_{\text{total}}$)** | **`348 ms`** | **`706 ms`** | **Target operating band: `360–700 ms`** |
