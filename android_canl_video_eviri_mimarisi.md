# Android Canlı Video Çeviri Uygulaması (Kulaklıksız, Video Odaklı) — Teknik Mimari ve Geliştirme Planı

Bu doküman; Android telefon ve tabletlerde YouTube, Instagram Reels, TikTok, Twitch, Kick, Udemy, Chrome veya yerel video oynatıcılarda (VLC, MX Player vb.) izlenen yabancı videoları **kulaklık veya mikrofon kullanmadan**, doğrudan cihaz içi sistem sesini yakalayıp ekranın üzerinde anlık çevrilmiş altyazı olarak gösteren **%100 Native Android** uygulamasının teknik mimarisini tanımlar.

---

## 1. Repo Seçim Stratejisi: Neden Ana Motor `WhisperLiveKit`?

Android cihazlarda yüksek kaliteli çok dilli ASR + bağlamsal çeviriyi pil tüketmeden ve telefonu ısıtmadan anlık çalıştırmanın en verimli yolu, ağır çıkarımı sunucu/GPU tarafına almak ve telefondan yalnızca sıkıştırılmış konuşma akışı göndermektir.

| Repo | Android Projede Rolü | Teknik Gerekçe |
| :--- | :--- | :--- |
| **QuentinFuxa/WhisperLiveKit** | **Ana Backend & Çekirdek Motor (Zorunlu)** | Çok kullanıcılı FastAPI WebSocket mimarisi, `SimulStreaming` / `Qwen3-ASR-causal` ile cümle sonunu beklemeden akışkan çeviri, düşük bant genişlikli `mode=diff` protokolü ve yerel `NLLW` (200 dil) desteği mobil istemcileri beslemek için birebirdir. |
| **TheDeathDragon/LiveTranslate** | **Sadece Çeviri Prompt & Bağlam Fikri Ödünç Alınır** | Windows WASAPI ve PyQt6 bağımlı olduğu için doğrudan kullanılmaz. Ancak video/anime/yayın bağlamında LLM'e kayan pencere (context history) ve terim sözlüğü gönderme stratejisini `WhisperLiveKit` sunucusunun final çeviri katmanına ekleriz. |
| **SakiRinn/LiveCaptions-Translator** | **Kullanılmaz** | Tamamen Windows 11 yerleşik LiveCaptions motoruna bağımlıdır; Android tarafında kullanılmaz. |

---

## 2. Neden %100 Native Android (Kotlin + Jetpack Compose)?

iOS desteğini kaldırdığımız anda çapraz platform (Flutter / React Native) kullanmanın hiçbir avantajı kalmaz; aksine ses akışı ve sistem katmanı izinlerinde gereksiz köprü (Platform Channel) gecikmesi ve bellek kopyalaması yaratır.

*   **Sıfır Köprü Maliyeti:** `MediaProjection`, `AudioPlaybackCapture`, `AudioRecord`, `ForegroundService` ve `WindowManager` yüzen altyazı katmanı doğrudan **Kotlin** içinde, aynı bellek alanında çalışır.
*   **Modern ve Hızlı UI:** Hem ana uygulama hem de ekranın üstünde yüzen altyazı penceresi (`ComposeView` + `WindowManager`) **Jetpack Compose** ile tek dilde yazılır.
*   **Doğrudan C/C++ (NDK/JNI) Performansı:** `libopus` ses kodlama ve hafif yerel **Silero VAD / WebRTC VAD** doğrudan Android NDK üzerinden çalıştırılarak pil tüketimi minimumda tutulur.

---

## 3. Android Sistem Katmanı, İzinler ve Kısıt Yönetimi

Uygulama **Android 10 (API 29) ve üzeri** cihazları hedefler (`minSdk = 29`, `targetSdk = 35/36`).

### 3.1. Kulaklıksız Dahili Video Sesi Yakalama
*   **API:** `MediaProjectionManager` + `AudioPlaybackCaptureConfiguration` + `AudioRecord`.
*   **Ses Filtreleme (`addMatchingUsage`):**
    *   `AudioAttributes.USAGE_MEDIA` (YouTube, Reels, TikTok, Twitch, VLC, tarayıcı videoları)
    *   `AudioAttributes.USAGE_GAME` (Oyun ara sahneleri ve diyalogları)
    *   `AudioAttributes.USAGE_UNKNOWN` (Bazı üçüncü parti medya oynatıcılar)
*   **Avantaj:** Telefonun hoparlöründen çıkan ses mikrofonla kaydedilmediği için oda yankısı, dış gürültü ve ses bozulması sıfırdır; hatta telefonun sesi çok kısık olsa bile temiz dijital ses yakalanır.

### 3.2. Android 14 / 15+ Arka Plan ve Güvenlik Kuralları
*   **Ön Plan Servisi (`ForegroundService`):** Manifest dosyasında `android:foregroundServiceType="mediaProjection"` ve `FOREGROUND_SERVICE_MEDIA_PROJECTION` izni zorunludur.
*   **Kalıcı Bildirim Kontrolleri:** Bildirim çubuğunda *"Canlı Çeviri Aktif"* bildirimiyle birlikte tek dokunuşla **Duraklat / Devam Et / Kapat** aksiyon butonları yer alır.
*   **Quick Settings Tile (Hızlı Ayarlar Kutucuğu):** Kullanıcı YouTube veya Reels izlerken uygulamadan çıkmadan bildirim panelini aşağı çekip tek dokunuşla canlı çeviriyi açıp kapatabilir.

### 3.3. DRM Korumalı Uygulama Sınırı ve Akıllı Algılama
Netflix, Disney+, Amazon Prime Video gibi DRM korumalı uygulamalar `ALLOW_CAPTURE_BY_NONE` bayrağıyla Android'in dahili ses yakalamasını engeller (sistem sıfır dolu sessiz PCM döner).
*   **Çözüm:** `AudioRecord` katmanında ardışık $3$ saniye boyunca mutlak sıfır (`all-zero PCM`) tespit edilip cihazda medya çaldığı görülürse (`AudioManager.isMusicActive == true`), overlay üzerinde kullanıcıya zarif bir uyarı gösterilir: *"Bu uygulama DRM nedeniyle dahili ses yakalamaya izin vermiyor."*

---

## 4. Teknoloji Yığını (Android İstemci + Backend)

### A. Android İstemci (Client)
*   **Dil:** **Kotlin 2.x** (Coroutines + `StateFlow` / `SharedFlow`)
*   **Arayüz:** **Jetpack Compose** + Material 3 (Ana ekran + `WindowManager` üzerinde yüzen `ComposeView` altyazı)
*   **Bağımlılık Yönetimi (DI):** **Hilt**
*   **Ağ & WebSocket:** **OkHttp 4/5** (veya **Ktor Client**) — TLS 1.3 WSS, otomatik yeniden bağlanma, Ping/Pong canlılık kontrolü.
*   **Ses Ön İşleme (NDK / JNI):**
    *   **Opus Encoder (`libopus`):** $16\text{ kHz}$ mono sesi $20\text{ ms}$'lik çerçevelerle $16 - 24\text{ kbps}$ sıkıştırma.
    *   **Yerel VAD (`ONNX Runtime Android` ile Silero VAD Lite veya `WebRTC VAD`):** Sessiz sahnelerde sunucuya tek bayt bile göndermez.
*   **Yerel Depolama:** **Room Database** (çeviri geçmişi, video bazlı kayıtlı cümleler, kelime defteri) + **DataStore** (overlay stili, dil tercihleri).

### B. Sunucu / Backend Altyapısı (Cloud veya Kişisel GPU PC)
*   **API Gateway & Oturum Yöneticisi:** **FastAPI (Python)** veya **Go (Chi/Fiber)** + **Redis**
    *   JWT kimlik doğrulama, aktif WebSocket oturumu, dakika/kota takibi ve en boş GPU worker'a yönlendirme.
*   **Çekirdek AI Worker:** **Python 3.12 + `WhisperLiveKit` (CUDA Docker)**
    *   **Simultane ASR:** Yüksek doğruluk için **`SimulStreaming` (Whisper `large-v3-turbo`)**; aynı GPU'da çok kullanıcı taşımak için **`Qwen3-ASR-causal`** (her ses bloğunu tek sefer kodlayan sabit maliyetli mimari).
    *   **İki Kademeli Hibrit Çeviri:**
        *   *Kademe 1 — Anlık Taslak ($< 80\text{ ms}$):* `WhisperLiveKit` içinde yerleşik **NLLW** (yerel, 200 dil, harici API maliyeti yok) ile konuşma devam ederken anlık taslak altyazı üretilir.
        *   *Kademe 2 — Bağlamsal Final (Opsiyonel Pro Mod):* Cümle bittiğinde hızlı bir LLM (`vLLM` üzerinde yerel `Qwen2.5-7B` veya DeepSeek/Gemini Flash API) son $4$ cümle geçmişiyle çeviriyi doğal Türkçeye parlatır.
*   **Veritabanı:** **PostgreSQL** (kullanıcı hesapları, bulut senkronizasyonu) + **Redis** (oturum durumu, rate limit).

---

## 5. Uçtan Uca Sistem Mimarisi

```text
================================== ANDROID CIHAZ ==================================
  [Video Kaynagi: YouTube / Reels / TikTok / Twitch / Chrome / VLC]
                                  |
                                  v (Dijital Dahili Ses - Mikrofonsuz)
  +-------------------------------------------------------------------------------+
  | FOREGROUND SERVICE (Kotlin - foregroundServiceType="mediaProjection")         |
  |                                                                               |
  |  [AudioPlaybackCapture + AudioRecord (16 kHz Mono PCM16)]                     |
  |                       |                                                       |
  |                       v                                                       |
  |  [DRM/Sessizlik Denetleyici + JNI Yerel VAD (Silero Lite / WebRTC VAD)]       |
  |                       | (Sadece konusma varken)                               |
  |                       v                                                       |
  |  [JNI Opus Encoder (20 kbps, 20 ms frame) + 3 sn Ring Buffer]                 |
  +---------------------------------------+---------------------------------------+
                                          |
                          WSS (TLS 1.3 - Binary Opus Stream)
                                          |
================================== SUNUCU / GPU ===================================
                                          v
  +-------------------------------------------------------------------------------+
  | API GATEWAY + REDIS (Auth, Kota, GPU Worker Load Balancing)                   |
  +---------------------------------------+---------------------------------------+
                                          |
                                          v
  +-------------------------------------------------------------------------------+
  | WHISPERLIVEKIT GPU WORKER (Python 3.12 + CUDA)                                |
  |                                                                               |
  |  [Opus Decoder] -> [Simultane ASR: SimulStreaming / Qwen3-ASR-causal]         |
  |                                 |                                             |
  |                                 v (Artirimli Metin - Diff Modu)               |
  |  +-------------------------------------------------------------------------+  |
  |  | HIBRIT CEVIRI KATMANI                                                   |  |
  |  | - Anlik Taslak : Yerel NLLW (Cok dusuk gecikme, sifir API ucreti)       |  |
  |  | - Final Parlatma: Baglamli LLM (Deyim, argo, teknik video terimleri)    |  |
  |  +------------------------------------+------------------------------------+  |
  +---------------------------------------|---------------------------------------+
                                          |
                          WSS (Minimal JSON Diff Paketi)
                                          |
================================== ANDROID CIHAZ ==================================
                                          v
  +-------------------------------------------------------------------------------+
  | FLOATING SUBTITLE SERVICE (WindowManager + Jetpack ComposeView)               |
  | - Dikey Video (Reels/TikTok/Shorts) & Yatay Tam Ekran (YouTube/Twitch) uyumu  |
  | - Dokunma Gecirme (Click-Through Kilit) | Cift Dil | Anlik Taslak -> Final    |
  +-------------------------------------------------------------------------------+
```

---

## 6. Bant Genişliği, Pil ve Ağ Dayanıklılığı Mühendisliği

Android cihazlarda mobil veri (4G/5G) kotasını korumak, pili tüketmemek ve ağ geçişlerinde altyazıyı koparmamak için dört temel kural uygulanır:

### 6.1. Opus Sıkıştırma ve Veri Tüketimi
*   Ham $16\text{ kHz}$ 16-bit mono PCM ses $256\text{ kbps}$ ($\approx 115\text{ MB/saat}$) harcar.
*   Cihaz içi **Opus ($20\text{ kbps}$, $20\text{ ms}$ frame, VBR)** + **yerel VAD** ile sessiz sahneler elendiğinde:
    $$20\text{ kbps} \times 3600\text{ s} \div 8 \approx 9\text{ MB/saat}$$
*   Videolardaki ortalama $\%35$ sessizlik/müzik payı düşüldüğünde gerçek saatlik tüketim yalnızca $\approx 6\text{ MB/saat}$ olur.

### 6.2. Ağ Geçişi (Wi-Fi $\leftrightarrow$ 5G) ve Yeniden Bağlanma
*   **$3$ Saniyelik Ring Buffer:** Kullanıcı evden çıkarken veya tünelden geçerken WebSocket koptuğunda son $3$ saniyelik Opus çerçeveleri RAM'de tutulur.
*   **Oturum Devamlılığı (`resume_session_id`):** Bağlantı otomatik yenilendiğinde `WhisperLiveKit` aynı bağlam kimliğiyle akışı sıfırlamadan sürdürür.

### 6.3. Akıllı Pil Koruması (Idle Sleep)
*   Video duraklatıldığında veya ekran kilitlendiğinde ardışık $45$ saniye konuşma gelmezse istemci **Bekleme (Idle) Moduna** geçer, sunucu tarafındaki GPU oturumunu serbest bırakır; video tekrar oynatıldığı anda VAD bunu algılayıp bağlantıyı milisaniyeler içinde yeniden açar.

---

## 7. Android Yüzen Altyazı (Overlay) UX/UI Tasarımı

*   **Dikey Video Modu (Reels, TikTok, YouTube Shorts):**
    *   Sağdaki beğeni/yorum ikonlarını ve alttaki açıklama metnini kapatmamak için altyazı kutusu varsayılan olarak ekranın **alt-orta üstü (%65–%75 yükseklik bandı)** bölgesine yerleşir; kullanıcı tek parmakla yukarı/aşağı sürükleyebilir.
*   **Yatay Tam Ekran Modu (YouTube, Twitch, Film, Ders):**
    *   Ekran yönü (`Configuration.ORIENTATION_LANDSCAPE`) değiştiğinde overlay otomatik genişler, kenarlara yayılır ve alt kenara sinematik ince şerit olarak hizalanır.
*   **Dokunma Geçirme Kilidi (`FLAG_NOT_TOUCHABLE`):**
    *   Kilit modu açıldığında overlay penceresi dokunmaları arkadaki video oynatıcıya geçirir; kullanıcı altyazı üzerindeyken bile videoyu ileri/geri sarabilir veya duraklatabilir.
*   **Kenar Kontrol Baloncuğu (Floating Pill):**
    *   Ekran kenarına yapışan yarı şeffaf küçük kontrol çubuğu: Tek dokunuşla *Duraklat/Devam Et*, uzun basmayla *Kilit Aç/Kapat*, *Kaynak/Hedef Dil Değiştir* veya *Orijinal Metni Göster/Gizle*.
*   **Görsel Hiyerarşi (Taslak $\to$ Final):**
    *   Konuşma sürerken gelen taslak çeviri hafif soluk/italik akar; cümle tamamlanıp kesinleştiğinde net beyaza döner ve okuma ritmini bozmaz.

---

## 8. Gecikme Bütçesi (Android + Ağ + GPU Sunucu)

$$T_{\text{toplam}} = T_{\text{capture}} + T_{\text{opus\_vad}} + \frac{T_{\text{RTT}}}{2} + T_{\text{WLK\_ASR}} + T_{\text{cevir}} + \frac{T_{\text{RTT}}}{2} + T_{\text{UI}}$$

| Aşama | Hedef Süre | Optimizasyon Tekniği |
| :--- | :--- | :--- |
| **Android `AudioPlaybackCapture`** | $20 - 40\text{ ms}$ | Minimum donanım tampon boyutu (`getMinBufferSize`) |
| **JNI VAD + Opus Paketleme** | $20\text{ ms}$ | Tek $20\text{ ms}$ Opus çerçevesi, sıfır GC tahsisi |
| **Ağ Gidiş + Dönüş ($T_{\text{RTT}}$)** | $60 - 140\text{ ms}$ | Bölgesel sunucu (İstanbul / Frankfurt) |
| **`WhisperLiveKit` Simultane ASR** | $200 - 400\text{ ms}$ | `SimulStreaming` veya `Qwen3-ASR-causal` |
| **Anlık Çeviri (NLLW Taslak)** | $40 - 90\text{ ms}$ | Aynı GPU belleğinde yerel çıkarım |
| **Android Overlay Çizimi** | $< 16\text{ ms}$ | `WindowManager` donanım hızlandırmalı ComposeView |
| **Toplam İlk Kelime Gecikmesi** | **$\approx 360 - 700\text{ ms}$** | **Canlı videoda akıcı takip bandı** |

---

## 9. WebSocket Protokolü (Android $\leftrightarrow$ `WhisperLiveKit` Backend)

**Bağlantı Başlatma (Handshake):**
`wss://api.ornekdomain.com/v1/stream?source_lang=auto&target_lang=tr&mode=diff&codec=opus&quality=hybrid`

**Android $\to$ Sunucu:**
*   Konuşma varken: Ham Opus paketleri (`Binary Frame`).
*   Sessizlik başladığında: `{"type": "vad_pause", "client_ts": 1732750100000}`

**Sunucu $\to$ Android (`diff` Modu — Minimal JSON):**
```json
{
  "type": "subtitle_diff",
  "utt_id": 18,
  "status": "draft",
  "src": "If you look closely at the architecture",
  "tr": "Mimariye yakından bakarsanız",
  "speaker": "S1"
}
```
Cümle tamamlandığında ve bağlamsal iyileştirme yapıldığında:
```json
{
  "type": "subtitle_diff",
  "utt_id": 18,
  "status": "final",
  "src": "If you look closely at the architecture, you will notice a bottleneck.",
  "tr": "Mimariye yakından bakarsanız bir darboğaz fark edeceksiniz.",
  "speaker": "S1"
}
```

---

## 10. Proje Klasör Yapısı

```text
android-live-video-translator/
├── android-app/                                  # %100 Native Android (Kotlin + Compose)
│   ├── app/src/main/
│   │   ├── cpp/                                  # Android NDK (C/C++)
│   │   │   ├── CMakeLists.txt
│   │   │   ├── opus_encoder_jni.cpp              # libopus 20ms düşük gecikmeli kodlayıcı
│   │   │   └── vad_processor_jni.cpp             # Hafif yerel VAD filtresi
│   │   ├── java/com/livetranslate/mobile/
│   │   │   ├── MainActivity.kt                   # İzin sihirbazı, ayarlar, geçmiş UI
│   │   │   ├── service/
│   │   │   │   ├── AudioCaptureService.kt        # MediaProjection + AudioPlaybackCapture
│   │   │   │   ├── FloatingSubtitleService.kt    # WindowManager + Jetpack ComposeView
│   │   │   │   └── QuickTranslateTileService.kt  # Android Quick Settings Tile
│   │   │   ├── audio/
│   │   │   │   ├── OpusBridge.kt                 # JNI Opus & VAD köprüsü
│   │   │   │   └── AudioRingBuffer.kt            # Kopmalara karşı 3 sn halka tampon
│   │   │   ├── network/
│   │   │   │   ├── StreamWebSocketClient.kt      # OkHttp WSS + Auto-Reconnect + Diff Parser
│   │   │   │   └── ProtocolModels.kt             # Kotlinx Serialization modelleri
│   │   │   ├── data/
│   │   │   │   ├── SubtitleDatabase.kt           # Room DB (geçmiş & kelime defteri)
│   │   │   │   └── UserPrefsRepository.kt        # DataStore (overlay stili, sunucu URL)
│   │   │   └── ui/
│   │   │       ├── HomeScreen.kt                 # Başlat/Durdur, dil & sunucu seçimi
│   │   │       ├── OverlayBubble.kt              # Yüzen altyazı & kontrol baloncuğu
│   │   │       └── HistoryScreen.kt              # İzlenen videoların çeviri arşivi
│   │   └── AndroidManifest.xml                   # SYSTEM_ALERT_WINDOW & mediaProjection
│   └── build.gradle.kts
└── backend/                                      # WhisperLiveKit Tabanlı Ölçeklenebilir Sunucu
    ├── gateway/                                  # Auth, Kota, Redis, WebSocket Yönlendirici
    │   ├── main.py
    │   └── session_manager.py
    ├── worker/                                   # GPU Inference Worker (Docker + CUDA)
    │   ├── wlk_server.py                         # Özelleştirilmiş WhisperLiveKit sunucusu
    │   ├── opus_decoder.py                       # Android Opus -> 16kHz PCM çözücü
    │   ├── hybrid_translator.py                  # NLLW (taslak) + Bağlamlı LLM (final)
    │   └── Dockerfile.cuda
    └── docker-compose.yml                        # Gateway + Redis + Postgres + GPU Worker
```

---

## 11. GPU Ölçekleme, Maliyet ve Gelecek (Tamamen Offline Android Modu)

*   **Kişisel Kullanım (Sıfır Bulut Maliyeti):** Kendi NVIDIA RTX 3060/4060+ bilgisayarında `WhisperLiveKit` Docker konteynerini çalıştırıp **Tailscale** veya **Cloudflare Tunnel** üzerinden Android telefonunu doğrudan evdeki PC'ye bağlayabilirsin (uygulama ayarlarına *"Özel Sunucu URL'si"* kutusu koymak yeterli).
*   **Ticari / Çok Kullanıcılı Senaryo:**
    *   Tek bir **NVIDIA L4 ($24\text{ GB}$ VRAM)** veya **RTX 4090**, `Qwen3-ASR-causal` + `NLLW` kombinasyonuyla eşzamanlı $8 - 15$ canlı Android video akışını rahatlıkla karşılar.
    *   RunPod / Modal / AWS G5 üzerinde *autoscale-to-zero* ile kullanılmayan saatlerde GPU maliyeti sıfırlanır.
*   **Faz 5 (Gelecek Yükseltmesi — İnternetsiz Offline Mod):** İlerleyen sürümlerde Snapdragon 8 Gen 2/3/Elite gibi güçlü Android cihazlar için **Sherpa-ONNX (SenseVoice / Moonshine)** + cihaz içi küçük çeviri modeli (ML Kit Translate / Gemma 3n) eklenerek uçak modunda yerel MP4 videoları çevirme özelliği açılabilir.

---

## 12. Adım Adım Geliştirme Yol Haritası

*   **Faz 1 — `WhisperLiveKit` Backend MVP (1-2 Hafta):**
    *   `WhisperLiveKit` Docker kurulumu, Opus binary giriş adaptörü ve `mode=diff` + `NLLW` akış testi.
*   **Faz 2 — Android Ses Yakalama & Overlay Çekirdeği (2 Hafta):**
    *   Kotlin ile `MediaProjection` + `AudioPlaybackCapture` + `ForegroundService` (`mediaProjection` tipi).
    *   `WindowManager` + `ComposeView` ile YouTube ve Reels üzerinde çalışan sürüklenebilir, kilitlenebilir altyazı katmanı.
    *   DRM sessizlik tespiti ve Quick Settings Tile eklenmesi.
*   **Faz 3 — NDK Optimizasyonu & Hibrit Çeviri (2 Hafta):**
    *   JNI `libopus` kodlayıcı + yerel VAD (sessizlikte veri kesme) + $3$ saniyelik Ring Buffer yeniden bağlanma.
    *   Sunucu tarafında `NLLW` (anlık taslak) + Bağlamsal LLM (kesin final çeviri) geçişi.
    *   Özel/Ev Sunucusu (Self-Hosted URL) bağlama desteği.
*   **Faz 4 — Cilalama ve Google Play Yayını (1-2 Hafta):**
    *   Room DB ile çeviri geçmişi, kelime kaydetme, yatay/dikey ekran geçiş testleri.
    *   Google Play `FOREGROUND_SERVICE_MEDIA_PROJECTION` izin beyanı videosu ve gizlilik politikası hazırlığı.