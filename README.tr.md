# LiveTranslate Mobile — Gerçek Zamanlı Video ve Yayın Altyazı Çevirmeni

<div align="center">

**[English](./README.md)** · **[Türkçe](./README.tr.md)**

*%100 Native Android (Kotlin 2.1 + Jetpack Compose + NDK C++17 `libopus` + Silero VAD) ve GPU Hızlandırmalı Canlı Çeviri Altyapısı (FastAPI + WhisperLiveKit CUDA + Hibrit LLM + Firebase Bulut)*

</div>

---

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
