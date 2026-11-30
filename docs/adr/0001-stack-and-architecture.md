# ADR-0001: Technology Stack & Hybrid Monorepo Architecture

- **Status:** Accepted
- **Date:** 2026-11-28
- **Decision Makers:** Principal Architect & Product Owner

---

## 1. Context & Constraints

LiveTranslate Mobile must capture clean digital internal video audio on Android (`minSdk = 29`, `targetSdk = 35`) without requiring headphones or microphone access, stream ultra-low-bandwidth (`~6 MB/hour`) speech-only audio over mobile networks, and render low-latency (`360–700 ms` first-word) translated subtitles over third-party video apps (YouTube, Reels, TikTok, Twitch, Kick, Udemy, Chrome, VLC).

Key constraints:
- **Zero cross-platform penalty:** Android-only product; audio capture (`MediaProjection` + `AudioPlaybackCapture`), `ForegroundService`, and floating `WindowManager` overlays require direct, zero-copy access to Android system APIs and C/C++ NDK codecs.
- **Noisy/Music-heavy video sources:** Short-form videos (TikTok, Reels, Anime) contain loud background music; local Voice Activity Detection must distinguish human speech from music to prevent wasting mobile data and user speech-active quota.
- **Hybrid deployment:** Must support both a commercial multi-tenant Cloud SaaS (`FREE`/`PRO` Google Play subscriptions, fair integer speech-active quota metering, optional Cloud Sync) AND a zero-cost, zero-account Self-Hosted mode targeting a user's personal NVIDIA GPU PC via LAN/Tailscale/Cloudflare Tunnel.
- **Zero raw audio persistence:** Privacy law prohibits storing raw PCM or Opus frames anywhere on disk or database.

---

## 2. Considered Options & Trade-Offs

### 2.1 Mobile Client Architecture
| Option | Pros | Cons | Verdict |
| :--- | :--- | :--- | :--- |
| **Native Android (Kotlin 2.x + Jetpack Compose + NDK/JNI)** | Zero Platform Channel overhead; direct `AudioPlaybackCapture`, `WindowManager` `ComposeView`, `TileService`, and JNI `libopus`; best battery/latency profile. | Android-only (matches explicit requirement). | **Selected** |
| Flutter / React Native | Single codebase for iOS/Android. | iOS is out of scope; `AudioPlaybackCapture`, `ForegroundService`, and `WindowManager` overlay would still require heavy Kotlin native modules + bridge serialization latency. | Rejected |

### 2.2 Local On-Device VAD Engine
| Option | Pros | Cons | Verdict |
| :--- | :--- | :--- | :--- |
| **Silero VAD Lite (ONNX Runtime Android)** | Superior neural speech-vs-music discrimination on TikTok/Reels/Anime; eliminates false quota debits during music intros. | Adds `~12 MB` to APK (mitigated via Android App Bundle ABI splits); operates on `512`-sample (`32 ms`) windows requiring a lightweight ring adapter to `20 ms` Opus frames. | **Selected** |
| WebRTC VAD (C/C++ NDK) | `< 150 KB` footprint, `< 0.5 ms` CPU. | Energy/GMM-based detector frequently misfires on background music and game sound effects. | Rejected (kept swappable behind `VadProcessor` interface) |

### 2.3 Backend API Gateway Stack
| Option | Pros | Cons | Verdict |
| :--- | :--- | :--- | :--- |
| **FastAPI (Python 3.12 + SQLAlchemy 2.0 Async + Alembic + Pydantic v2 + Redis)** | Unified Python monorepo with `WhisperLiveKit` GPU Worker; shared Pydantic v2 wire schemas; mature async WebSocket proxying and Google Play API SDKs. | Higher per-process RAM than Go (~60–90 MB per worker vs ~15 MB). | **Selected** |
| Go (Chi/Fiber + sqlc + Redis) | Minimal memory footprint, single static binary. | Splits backend into two languages, duplicating WebSocket/protocol DTOs and slowing monorepo iteration. | Rejected |

### 2.4 Simultaneous ASR & Translation Engine
| Option | Pros | Cons | Verdict |
| :--- | :--- | :--- | :--- |
| **`WhisperLiveKit` (`SimulStreaming` / `Qwen3-ASR-causal`) + Local `NLLW` + OpenAI-Compatible Tier 2 LLM** | True simultaneous streaming (`?mode=diff`), zero external API cost for Tier 1 `NLLW` (200 languages), configurable Tier 2 LLM (local `vLLM Qwen2.5-7B` or Gemini Flash/DeepSeek). | Requires CUDA GPU (`>= 12 GB` VRAM for personal PC, `24 GB` L4/4090 for 8–15 concurrent streams). | **Selected** |
| Commercial Cloud ASR APIs (Deepgram/Google STT + GPT) | Zero GPU ops. | Prohibitive per-minute COGS for long streams/videos; cannot run in free Self-Hosted mode. | Rejected |

---

## 3. Final Decision

Adopt a **Hybrid Monorepo Architecture** split into two top-level deployable units:

1. **`android-app/` (100% Native Android — Offline-First MVVM + Clean Architecture)**
   - **Language & Async:** Kotlin 2.x, Coroutines, `StateFlow` / `SharedFlow`.
   - **UI:** Jetpack Compose + Material 3 (Main App + hardware-accelerated `ComposeView` inside `FloatingSubtitleService`).
   - **DI:** Hilt (`dagger-hilt`).
   - **Audio & NDK Pipeline:** `AudioPlaybackCapture` (`16 kHz` mono PCM16, `20 ms` frames) -> `DrmSilenceDetector` -> `SileroVadProcessor` (ONNX Runtime Android with `32 ms` / `512`-sample rolling adapter + `200 ms` lookback + `600 ms` hang-over) -> JNI `libopus` (`20 kbps` VBR `20 ms` frames) -> `AudioRingBuffer` (`150` frames / `3 s`).
   - **Networking:** OkHttp 4/5 TLS 1.3 WebSocket + REST client, `kotlinx.serialization` strict DTOs.
   - **Persistence & Security:** Room SQLite DB (history, vocabulary, glossaries), Jetpack DataStore (preferences), Android Keystore / EncryptedSharedPreferences (JWT tokens), Credential Manager (Google Sign-In).

2. **`backend/` (Python 3.12 Async Monorepo)**
   - **`shared/`**: Shared Pydantic v2 wire schemas (`SubtitleDiffMessage`, `VadPauseMessage`, `SessionInitMessage`, `ErrorEnvelope`).
   - **`gateway/`**: FastAPI + Uvicorn, SQLAlchemy 2.0 Async + Alembic (PostgreSQL 16), Redis 7 (active WebSocket sessions, `resume_session_id` routing, unbilled frame accumulators, rate limiting), Argon2id password hashing, JWT (RS256/HS256, 15m access / 30d rotating refresh), Google Play Developer API + RTDN webhook verification.
   - **`worker/`**: CUDA Docker container running `WhisperLiveKit` (`SimulStreaming` / `Qwen3-ASR-causal`), `opuslib` (`libopus`) binary Opus-to-PCM decoder, colocated `NLLW` Tier 1 translator, and `HybridTranslator` async OpenAI-compatible Tier 2 LLM client (with `4`-utterance sliding window, up to `50` custom glossary terms, and strict `2,500 ms` timeout fallback).
   - **Self-Hosted Compatibility:** Running the `worker` container standalone (or with `AUTH_MODE=self_hosted` on Gateway) exposes the exact same `/v1/stream` WebSocket contract without requiring PostgreSQL or Google Play credentials.

---

## 4. Consequences & Enforced Invariants

- **Frame-Size Bridging Law:** Because `libopus` operates on `20 ms` (`320`-sample) frames while `Silero VAD v5` requires `32 ms` (`512`-sample) chunks at `16 kHz`, `SileroVadProcessor` MUST maintain an internal zero-allocation circular sample buffer that feeds `512`-sample windows into ONNX Runtime and maps speech probabilities back onto each `20 ms` PCM frame before Opus encoding.
- **Strict Protocol Single Source of Truth:** All WebSocket messages and REST payloads MUST adhere to `docs/02_TRD_TECHNICAL_SPEC.md` and `docs/ERROR_CATALOG.md`.
- **Dual-Build Verification:** CI and local `verify` MUST validate both `android-app/` (`./gradlew ktlintCheck detekt testDebugUnitTest assembleDebug`) and `backend/` (`ruff check`, `ruff format --check`, `mypy --strict`, `pytest`).
- **ABI Splitting:** Android release builds MUST be packaged as Android App Bundles (`.aab`) with ABI splits (`arm64-v8a`, `armeabi-v7a`) so users only download the native `libopus.so` and `libonnxruntime.so` matching their device architecture.
