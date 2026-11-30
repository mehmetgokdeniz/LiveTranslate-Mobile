# LiveTranslate Mobile — Real-Time Internal Video & Stream Subtitle Translator

<div align="center">

**[🇬🇧 English Documentation](#-english-documentation) · [🇹🇷 Türkçe Dokümantasyon](#-türkçe-dokümantasyon)**

*100% Native Android (Kotlin 2.1 + Jetpack Compose + NDK C++17 `libopus` + Silero VAD) & GPU-Accelerated Streaming Translation Backend (FastAPI + WhisperLiveKit CUDA + Hybrid LLM + Firebase Cloud)*

</div>

---

# 🇬🇧 English Documentation

## 1. Overview & Key Features

**LiveTranslate Mobile** captures internal digital audio directly from Android 10+ (`API 29–35`) media apps (**YouTube, Instagram Reels, TikTok, Twitch, Kick, Chrome, VLC, MX Player**) **without headphones or microphone bleed**, and renders low-latency translated subtitles in a floating, customizable **OLED Dark-First Jetpack Compose overlay** on top of any video.

### Core Capabilities
- **Headphone-Free Internal Digital Audio Capture:** Uses `MediaProjection` + `AudioPlaybackCaptureConfiguration` (`USAGE_MEDIA`, `USAGE_GAME`, `USAGE_UNKNOWN`) at `16 kHz` mono `PCM16` with zero ambient noise or room echo.
- **Zero-Allocation Real-Time Audio Pipeline (`20 ms` Frame Loop):**
  - **DRM Silence Detector (`DrmSilenceDetector`):** Detects `150` consecutive all-zero PCM frames (`3,000 ms`) while system audio is active and warns the user when an app blocks capture via `ALLOW_CAPTURE_BY_NONE`.
  - **On-Device Neural VAD (`SileroVadProcessor`):** Runs Silero VAD v5 via ONNX Runtime (`512 <-> 320` sample adapter) so zero bytes are transmitted during silence.
  - **Native JNI Opus Compression (`OpusBridge`):** C++17 NDK `libopus` encoder (`20 kbps` VoIP CBR, `20 ms` frames) backed by a lock-free `150`-frame (`3 s`) FIFO ring buffer for glitch-free WebSocket reconnections.
- **Dual Operating Modes:**
  1. **Direct Firebase & Cloud Speech Mode (Zero PC Required):** Works out of the box using Firebase Cloud / Google Speech & Translation APIs and on-device speech recognition with `0 ms` in-memory LRU translation caching and Cloud Firestore subtitle sync.
  2. **WhisperLiveKit CUDA GPU Backend (Cloud SaaS or Self-Hosted RTX PC):** Streams binary Opus frames over TLS 1.3 WebSocket (`/v1/stream`) to a GPU worker running `SimulStreaming` (`large-v3-turbo`) or `Qwen3-ASR-causal` with **Tier 1 NLLW (`< 80 ms` draft)** and **Tier 2 Contextual Hybrid LLM (`<= 2,500 ms` final polish)**.
- **Floating OLED Overlay (`WindowManager` + `ComposeView`):**
  - **Portrait Vertical Video Geometry:** Positioned at `65%–75%` screen height with `64 dp` right-edge clearance so Reels/TikTok/Shorts action buttons are never covered.
  - **Landscape Cinema Geometry:** Centered at `85%` screen width with `24 dp` bottom margin.
  - **Click-Through Touch Lock:** Toggles `WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE` so touches pass straight through subtitles to the underlying video player.
- **Offline Room Database & Vocabulary Library:** Saves full session transcripts, exports `.srt` subtitle files, and supports custom glossary/dictionary enforcement.

---

## 2. System Architecture & Monorepo Structure

```mermaid
flowchart LR
    subgraph Android["Android Client (Kotlin 2.1 + Compose + NDK)"]
        MP["MediaProjection\n16kHz Mono PCM16"] --> DRM["DRM Detector\n(150 frames / 3s)"]
        DRM --> VAD["Silero VAD v5\n(ONNX 512↔320)"]
        VAD --> OPUS["JNI C++17 libopus\n(20 kbps, 20ms) + 3s RingBuffer"]
        OPUS --> BRIDGE["LiveStreamSessionBridge"]
        BRIDGE --> OVERLAY["WindowManager Compose\nFloating Subtitle Overlay"]
        BRIDGE --> ROOM["Room SQLite + SRT Export"]
    end

    subgraph Cloud["Backend / Cloud Services"]
        FB["Firebase Cloud & Speech API\n(Direct Serverless Mode)"]
        GW["FastAPI Gateway :8000\nAuth, RBAC, PostgreSQL 16, Redis 7"]
        WK["WhisperLiveKit GPU Worker :8001\nSimulStreaming + NLLW + Hybrid LLM"]
    end

    BRIDGE <-->|"HTTPS / REST"| FB
    BRIDGE <-->|"WSS /v1/stream (Opus + JSON diff)"| GW
    GW <--> WK
```

### Repository Layout
```text
.
├── .env.example                 # Template for all Backend & Android BuildConfig secrets
├── .gitignore                   # Hardened rules hiding .env, keystores, google-services.json & build caches
├── android-app/                 # Native Android application (minSdk 29, targetSdk 35)
│   ├── app/
│   │   ├── google-services.json.example  # Sanitized Firebase config template
│   │   ├── src/main/cpp/        # CMake C++17 JNI libopus wrapper
│   │   ├── src/main/java/       # Kotlin source (audio, data, domain, network, service, sync, ui)
│   │   └── src/test/java/       # JUnit 5 + MockK + Turbine unit tests
│   └── build.gradle.kts
├── backend/                     # Python 3.12 Backend Monorepo (uv workspace)
│   ├── docker-compose.yml       # Full Cloud Stack (PostgreSQL 16 + Redis 7 + Gateway + CUDA Worker)
│   ├── docker-compose.selfhosted.yml # 1-Command Self-Hosted RTX PC Stack (Zero DB/Account)
│   ├── gateway/                 # FastAPI API Gateway, Auth, Billing, Quota Ledger, Alembic Migrations
│   ├── worker/                  # WhisperLiveKit CUDA GPU Worker, Opus Decoder, Hybrid LLM Adapter
│   ├── shared/                  # Shared wire protocol DTOs, enums, and integer quota math
│   └── tests/                   # Pytest unit & integration suites
├── docs/                        # Complete SpecForge PRD, TRD, AppFlow, Schema, UI/UX & Security Docs
└── scripts/                     # Unified CI/CD verification scripts (verify.ps1 / verify.sh)
```

---

## 3. Prerequisites

| Component | Requirement |
| :--- | :--- |
| **Android Development** | JDK 17, Android Studio Ladybug+ (or Android SDK CLI), Android SDK Platform `35`, NDK `28.2.13676358`, CMake `3.22.1` |
| **Backend (Local Dev)** | Python `3.12+`, [`uv`](https://github.com/astral-sh/uv) package manager |
| **Backend (Docker / GPU)** | Docker Engine `24+`, Docker Compose `v2+`, NVIDIA Driver + `nvidia-container-toolkit` (for CUDA Worker) |

---

## 4. Environment & Secrets Configuration (`.env`)

All sensitive credentials (API keys, Firebase project identifiers, JWT secrets, database passwords) are strictly isolated inside the root `.env` file and excluded from Git via `.gitignore`.

### Step 1: Create `.env` from `.env.example`

```bash
# Linux / macOS / Git Bash
cp .env.example .env

# Windows PowerShell
Copy-Item .env.example .env
```

### Step 2: Configure Your `.env` Variables

Open `.env` in your editor and fill in your credentials:

```dotenv
# --- Runtime Environment & Mode ---
APP_ENV=development
AUTH_MODE=cloud                  # cloud | self_hosted
LOG_LEVEL=INFO

# --- PostgreSQL & Redis (Cloud Mode) ---
POSTGRES_PASSWORD=your_strong_postgres_password
DATABASE_URL=postgresql+asyncpg://livetranslate:your_strong_postgres_password@postgres:5432/livetranslate
REDIS_URL=redis://redis:6379/0

# --- JWT Security (>= 64 hex characters in production) ---
JWT_SECRET_KEY=generate_with_openssl_rand_hex_32_or_python_secrets_token_hex_32

# --- Firebase & Google Speech / Translation Keys (Injected into Android BuildConfig at compile time) ---
FIREBASE_PROJECT_NUMBER=YOUR_FIREBASE_PROJECT_NUMBER
FIREBASE_PROJECT_ID=your-firebase-project-id
FIREBASE_STORAGE_BUCKET=your-firebase-project-id.firebasestorage.app
FIREBASE_MOBILESDK_APP_ID=1:000000000000:android:0000000000000000000000
FIREBASE_API_KEY=AIzaSyYourFirebaseApiKeyHere
GOOGLE_SPEECH_API_KEY=AIzaSyYourGoogleSpeechApiKeyHere

# --- WhisperLiveKit GPU Worker & Hybrid LLM ---
WLK_ASR_BACKEND=simulstreaming   # simulstreaming | qwen3_asr_causal
WLK_WHISPER_MODEL=large-v3-turbo
WLK_MAX_CONCURRENT_SESSIONS=2
HYBRID_LLM_ENABLED=true
OPENAI_COMPAT_BASE_URL=http://vllm:8001/v1
OPENAI_COMPAT_API_KEY=EMPTY
OPENAI_COMPAT_MODEL=Qwen/Qwen2.5-7B-Instruct
HYBRID_LLM_TIMEOUT_MS=2500
```

> **How Android Reads `.env` Securely:**  
> During compilation, [`android-app/app/build.gradle.kts`](./android-app/app/build.gradle.kts) automatically parses the root `.env` file and injects `FIREBASE_PROJECT_ID`, `FIREBASE_API_KEY`, and `GOOGLE_SPEECH_API_KEY` into `com.livetranslate.mobile.BuildConfig`. No API keys or project IDs are ever hardcoded in Kotlin source files.

### Step 3: Optional `google-services.json` Setup

If you use a downloaded Firebase config file, copy the template or place your file at `android-app/app/google-services.json` (and optionally `android-app/app/src/main/assets/google-services.json`). Both paths are protected by `**/google-services*.json` in `.gitignore`:

```bash
cp android-app/app/google-services.json.example android-app/app/google-services.json
```

---

## 5. Backend Setup & Execution

### Option A: One-Command Self-Hosted RTX PC Stack (Recommended for Personal Use)
Runs only the CUDA GPU Worker on port `8001` with zero PostgreSQL, zero user accounts, and zero quota limits:

```bash
cd backend
docker compose -f docker-compose.selfhosted.yml up --build -d
```

Verify the worker health endpoint:
```bash
curl http://localhost:8001/healthz
```

### Option B: Full Multi-Tenant Cloud Stack (PostgreSQL 16 + Redis 7 + Gateway + GPU Worker)

```bash
cd backend
docker compose up --build -d
```

- **API Gateway:** `http://localhost:8000` (`GET /healthz`, `GET /readyz`, `GET /metrics`)
- **GPU Worker:** `ws://localhost:8001/v1/stream`

### Option C: Local Python Development & Unit/Integration Testing

```bash
cd backend
uv sync --all-extras

# Run database migrations against local PostgreSQL
uv run alembic -c gateway/alembic.ini upgrade head

# Start the FastAPI Gateway locally
uv run uvicorn gateway.app.main:app --reload --host 0.0.0.0 --port 8000

# Run Ruff linter, Mypy strict type checker, and Pytest test suite
uv run ruff check .
uv run mypy --strict shared gateway worker
uv run pytest
```

---

## 6. Android Application Setup & Build

### Step 1: Configure Android SDK Path
Android Studio automatically generates `android-app/local.properties` (ignored by Git). If building via CLI, create `android-app/local.properties`:

```properties
# Windows example
sdk.dir=C\:\\Users\\<YOUR_USERNAME>\\AppData\\Local\\Android\\Sdk

# macOS / Linux example
sdk.dir=/Users/<YOUR_USERNAME>/Library/Android/sdk
```

### Step 2: Build Debug APK & Run Unit Tests

```bash
cd android-app

# Windows PowerShell
.\gradlew.bat ktlintCheck detekt testDebugUnitTest assembleDebug

# Linux / macOS
./gradlew ktlintCheck detekt testDebugUnitTest assembleDebug
```

The compiled APK will be generated at:
`android-app/app/build/outputs/apk/debug/app-debug.apk`

### Step 3: Install onto a Connected Android Device (USB Debugging / Wireless ADB)

```bash
cd android-app
.\gradlew.bat installDebug
```

---

## 7. Unified Quality Gate (`verify`)

Before committing any code changes, run the unified verification script from the repository root to execute all backend and Android linters, strict type checks, unit/integration tests, and APK build checks:

```powershell
# Windows PowerShell
.\scripts\verify.ps1
```

```bash
# Linux / macOS
./scripts/verify.sh
```

---
---

# 🇹🇷 Türkçe Dokümantasyon

## 1. Proje Özeti ve Öne Çıkan Özellikler

**LiveTranslate Mobile**, Android 10 ve üzeri (`API 29–35`) telefon ve tabletlerde **YouTube, Instagram Reels, TikTok, Twitch, Kick, Chrome, VLC, MX Player** gibi uygulamalarda izlenen yabancı videoların sesini **kulaklık veya mikrofon kullanmadan**, doğrudan cihaz içi dijital sistem sesi olarak yakalar ve ekranın üzerinde yüzen **OLED Koyu Tema Jetpack Compose altyazı penceresi** ile anında Türkçeye (veya seçilen hedef dile) çevirir.

### Temel Özellikler
- **Kulaklıksız Cihaz İçi Dijital Ses Yakalama:** `MediaProjection` + `AudioPlaybackCaptureConfiguration` (`USAGE_MEDIA`, `USAGE_GAME`, `USAGE_UNKNOWN`) kullanarak `16 kHz` mono `PCM16` dijital sesi dış ortam gürültüsü veya yankı olmadan yakalar.
- **Gerçek Zamanlı Sıfır Tahsisli (Zero-Allocation) Ses Hattı (`20 ms` Döngüsü):**
  - **DRM Sessizlik Algılayıcı (`DrmSilenceDetector`):** Medya oynatılırken ardışık `150` kare (`3.000 ms`) tamamen sıfır PCM verisi gelirse (Netflix/Disney+ vb. DRM engeli), kullanıcıyı altyazı penceresinde otomatik uyarır.
  - **Cihaz İçi Yapay Zeka VAD (`SileroVadProcessor`):** ONNX Runtime üzerinde çalışan Silero VAD v5 (`512 <-> 320` örnek adaptörü) sayesinde sessiz sahnelerde ağa tek bayt bile göndermez.
  - **Native JNI C++17 Opus Sıkıştırma (`OpusBridge`):** NDK üzerinde derlenen `libopus` (`20 kbps` VoIP CBR, `20 ms` çerçeve) ve `150` çerçevelik (`3 sn`) halka tampon (Ring Buffer) ile anlık ağ kopmalarında bile kelime kaybını önler.
- **Çift Çalışma Modu:**
  1. **Doğrudan Firebase Bulut & Canlı Ses Modu (PC Sunucusu Gerektirmez):** Herhangi bir bilgisayar sunucusu kurmadan doğrudan Firebase Cloud / Google Speech & Çeviri servisleri ve cihaz içi ses tanıma ile çalışır; `0 ms` bellek içi çeviri önbelleği (LRU cache) ve Cloud Firestore altyazı senkronizasyonu içerir.
  2. **WhisperLiveKit CUDA GPU Sunucu Modu (Kişisel RTX PC veya Bulut SaaS):** TLS 1.3 WebSocket (`/v1/stream`) üzerinden ikili Opus ses paketlerini GPU sunucusuna aktarır. `SimulStreaming` (`large-v3-turbo`) veya `Qwen3-ASR-causal` ile **Kademe 1 NLLW (`< 80 ms` anlık taslak)** ve **Kademe 2 Bağlamsal Hibrit LLM (`<= 2.500 ms` doğal final cümle)** çevirisi sunar.
- **Akıllı Yüzen Altyazı Katmanı (`WindowManager` + `ComposeView`):**
  - **Dikey Video Modu (`PORTRAIT_VERTICAL_VIDEO`):** Ekranın `%65–%75` yüksekliğinde ve sağ kenardan `64 dp` içeride konumlanarak Reels/TikTok beğeni/yorum butonlarını kapatmaz.
  - **Yatay Sinema Modu (`LANDSCAPE_CINEMA`):** Ekran genişliğinin `%85`'ini kapsayacak şekilde alt ortada hizalanır.
  - **Dokunma Kilidi (Click-Through Lock):** `FLAG_NOT_TOUCHABLE` bayrağı ile altyazı kutusu kilitlendiğinde parmak dokunuşları doğrudan alttaki videoya geçer.
- **Çevrimdışı Geçmiş, Kelime Defteri ve `.srt` Dışa Aktarım:** Tüm kesinleşen altyazılar yerel **Room SQLite** veritabanına kaydedilir ve tek dokunuşla `.srt` altyazı dosyası olarak paylaşılabilir.

---

## 2. Gereksinimler (Ön Koşullar)

| Bileşen | Gereksinim |
| :--- | :--- |
| **Android Geliştirme** | JDK 17, Android Studio Ladybug+ (veya Android SDK CLI), Android SDK Platform `35`, NDK `28.2.13676358`, CMake `3.22.1` |
| **Backend (Yerel Geliştirme)** | Python `3.12+`, [`uv`](https://github.com/astral-sh/uv) paket yöneticisi |
| **Backend (Docker / GPU)** | Docker Engine `24+`, Docker Compose `v2+`, NVIDIA Sürücüsü + `nvidia-container-toolkit` |

---

## 3. `.env` ve Gizli Anahtarların (API Key / Firebase) Güvenli Kurulumu

Projedeki tüm API anahtarları, Firebase proje bilgileri, veritabanı şifreleri ve JWT gizli anahtarları kaynak koddan tamamen ayrıştırılmış olup kök dizindeki `.env` dosyasında tutulur. `.gitignore` dosyası `.env`, `google-services.json`, `local.properties` ve `*.keystore` dosyalarını Git geçmişinden **tamamen gizler**.

### Adım 1: `.env.example` Şablonundan `.env` Dosyasını Oluşturun

```powershell
# Windows PowerShell
Copy-Item .env.example .env
```

```bash
# Linux / macOS / Git Bash
cp .env.example .env
```

### Adım 2: `.env` Dosyasındaki Kişisel Bilgileri ve API Anahtarlarını Doldurun

Oluşturduğunuz `.env` dosyasını açarak kendi bilgilerinizi girin:

```dotenv
# --- Çalışma Ortamı ve Modu ---
APP_ENV=development
AUTH_MODE=cloud                  # cloud | self_hosted
LOG_LEVEL=INFO

# --- PostgreSQL ve Redis Bağlantıları ---
POSTGRES_PASSWORD=guclu_yerel_veritabani_sifresi
DATABASE_URL=postgresql+asyncpg://livetranslate:guclu_yerel_veritabani_sifresi@postgres:5432/livetranslate
REDIS_URL=redis://redis:6379/0

# --- JWT Güvenlik Anahtarı (Üretim ortamında en az 64 hex karakter olmalıdır) ---
JWT_SECRET_KEY=en_az_64_karakterlik_rastgele_hex_gizli_anahtar_buraya_yazilacak

# --- Firebase & Google Speech / Çeviri Anahtarları (Android BuildConfig içine derleme anında aktarılır) ---
FIREBASE_PROJECT_NUMBER=FIREBASE_PROJE_NUMARANIZ
FIREBASE_PROJECT_ID=firebase-proje-id-degeriniz
FIREBASE_STORAGE_BUCKET=firebase-proje-id-degeriniz.firebasestorage.app
FIREBASE_MOBILESDK_APP_ID=1:000000000000:android:0000000000000000000000
FIREBASE_API_KEY=AIzaSy_Sizin_Firebase_API_Anahtariniz
GOOGLE_SPEECH_API_KEY=AIzaSy_Sizin_Google_Speech_API_Anahtariniz

# --- WhisperLiveKit GPU Worker ve Hibrit LLM Ayarları ---
WLK_ASR_BACKEND=simulstreaming   # simulstreaming | qwen3_asr_causal
WLK_WHISPER_MODEL=large-v3-turbo
WLK_MAX_CONCURRENT_SESSIONS=2
HYBRID_LLM_ENABLED=true
OPENAI_COMPAT_BASE_URL=http://vllm:8001/v1
OPENAI_COMPAT_API_KEY=EMPTY
OPENAI_COMPAT_MODEL=Qwen/Qwen2.5-7B-Instruct
HYBRID_LLM_TIMEOUT_MS=2500
```

> **Güvenlik Mimarisi Notu:**  
> [`android-app/app/build.gradle.kts`](./android-app/app/build.gradle.kts) dosyası derleme sırasında kök dizindeki `.env` dosyasını otomatik okur ve `FIREBASE_PROJECT_ID`, `FIREBASE_API_KEY` ile `GOOGLE_SPEECH_API_KEY` değerlerini `BuildConfig` içerisine güvenli şekilde gömer. Böylece Kotlin kaynak kodlarında hiçbir kişisel proje ID'si veya API anahtarı yer almaz.

### Adım 3: İsteğe Bağlı `google-services.json` Kurulumu

Firebase konsolundan indirdiğiniz `google-services.json` dosyasını `android-app/app/google-services.json` (veya `android-app/app/src/main/assets/google-services.json`) konumuna yerleştirebilirsiniz. Şablonu kopyalamak için:

```powershell
Copy-Item android-app\app\google-services.json.example android-app\app\google-services.json
```

---

## 4. Backend Kurulumu ve Çalıştırma

### Seçenek A: Tek Komutla Kişisel RTX PC (Self-Hosted) Kurulumu
Veritabanı, üyelik veya kota olmadan yalnızca kendi NVIDIA ekran kartlı bilgisayarınızda `8001` portunda çeviri motorunu ayağa kaldırır:

```bash
cd backend
docker compose -f docker-compose.selfhosted.yml up --build -d
```

Sunucu sağlık durumunu kontrol edin:
```bash
curl http://localhost:8001/healthz
```

### Seçenek B: Tam Bulut (Cloud SaaS) Kurulumu (PostgreSQL 16 + Redis 7 + Gateway + GPU Worker)

```bash
cd backend
docker compose up --build -d
```

### Seçenek C: Yerel Python Geliştirme ve Test Ortamı

```bash
cd backend
uv sync --all-extras

# Alembic veritabanı tablolarını oluşturma
uv run alembic -c gateway/alembic.ini upgrade head

# FastAPI Gateway sunucusunu başlatma
uv run uvicorn gateway.app.main:app --reload --host 0.0.0.0 --port 8000

# Kod kalitesi, tip güvenliği ve testleri çalıştırma
uv run ruff check .
uv run mypy --strict shared gateway worker
uv run pytest
```

---

## 5. Android Uygulamasını Derleme ve Cihaza Yükleme

### Adım 1: `local.properties` (Android SDK Yolu)
Android Studio projeyi açtığında `android-app/local.properties` dosyasını otomatik oluşturur (`.gitignore` tarafından gizlenir). Komut satırından derliyorsanız `android-app/local.properties` dosyasını oluşturun:

```properties
sdk.dir=C\:\\Users\\<KULLANICI_ADINIZ>\\AppData\\Local\\Android\\Sdk
```

### Adım 2: APK Derleme ve Birim Testlerini Çalıştırma

```powershell
cd android-app
.\gradlew.bat ktlintCheck detekt testDebugUnitTest assembleDebug
```

Derlenen kurulum dosyası (`APK`) şu dizinde oluşur:
`android-app/app/build/outputs/apk/debug/app-debug.apk`

### Adım 3: Bağlı Android Telefona Doğrudan Yükleme

```powershell
cd android-app
.\gradlew.bat installDebug
```

---

## 6. Tüm Projeyi Doğrulama (`verify`)

Hem Python Backend (`ruff`, `mypy --strict`, `pytest`) hem de Android (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `assembleDebug`) kalite kontrollerini tek komutla çalıştırmak için kök dizinde şu komutu yürütün:

```powershell
# Windows PowerShell
.\scripts\verify.ps1
```

```bash
# Linux / macOS
./scripts/verify.sh
```
