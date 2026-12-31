[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# System Architecture

Dokumen ini menjelaskan arsitektur teknis aktual **InstaFlow (`HASYIM56/instaflow-native-downloader`)** lintas seluruh lapisan: **Android Native (Kotlin + Jetpack Compose + Chaquopy + JNI/NDK)**, **Hybrid Capacitor Shell**, **Web/Express API Bridge (`server.ts`)**, dan **Go Companion Backend (`backend/`)**.

> **Status:** Current · Menggantikan bagian arsitektur yang sudah usang pada [`AUDIT_AND_ARCHITECTURE.md`](./AUDIT_AND_ARCHITECTURE.md).  
> **Struktur Direktori Lengkap:** Lihat [`PROJECT_STRUCTURE.md`](./PROJECT_STRUCTURE.md).

---

## 1. Gambaran Besar & Prinsip Desain

InstaFlow dirancang sebagai sistem **offline-first multi-runtime**:

- **Android Native (`android-app/`)** adalah runtime utama. Seluruh ekstraksi media (Instagram, YouTube, TikTok, Facebook), pengunduhan, pemrosesan audio/video (FFmpeg), transkripsi AI Subtitle (`whisper.cpp` & `TinyASR Lightweight`), serta terjemahan opsional berjalan lokal di perangkat tanpa memerlukan server eksternal.
- **Web Preview + Express Bridge (`src/`, `server.ts`, `server/`)** menyediakan antarmuka React 19 (juga dibundel sebagai aset offline Capacitor ke `android-app/app/src/main/assets/public/`), endpoint API lokal di port `3000`, jembatan opsional ke CLI Python `instaloader`, dan pemeriksa rilis GitHub.
- **Go Companion Backend (`backend/`)** menyediakan REST API mandiri (Go `1.26.0`, default `:8080`) dengan FFmpeg/FFprobe, rate limiting, header keamanan ketat, dan endpoint autentikasi biometrik challenge-response ECDSA/HMAC.

```mermaid
flowchart TB
    subgraph Client["UI & Entry Points"]
        UI_AND["Android Compose M3<br/>MainActivity · ShareIntentReceiver<br/>FloatingOverlayService"]
        UI_WEB["React 19 + Tailwind v4<br/>(Browser / Capacitor WebView)"]
    end

    subgraph Bridges["Bridges & Plugins"]
        CAP_YTDLP["Hasyim56YtDlpPlugin<br/>(+ Hasyim56YtDlpBridge)"]
        CAP_IG["Hasyim56InstaloaderPlugin<br/>(+ Hasyim56InstaloaderBridge)"]
        CAP_SUB["Hasyim56SubtitlePlugin"]
        CAP_UPD["Hasyim56AppUpdaterPlugin"]
    end

    subgraph Native["Android Local Engines (Offline)"]
        PY["Chaquopy 17.2.0 (Python)<br/>yt-dlp · instaloader · custom extractors"]
        FFMPEG["ffmpeg-kit-16kb 6.1.1<br/>(FFmpeg / FFprobe)"]
        WHISPER["libinstaflow_whisper*.so<br/>(whisper.cpp v1.9.6 JNI)"]
        TINYASR["libinstaflow_tinyasr.so<br/>(Rust libtinyasr.a + tinyasr_jni.cpp)"]
        MLKIT["ML Kit Translate 17.0.3<br/>(Offline On-Device)"]
    end

    subgraph Storage["Local Persistence"]
        ROOM["Room DB v3<br/>download_history"]
        DS["DataStore Preferences<br/>+ ThemeSyncPrefs"]
        FS["MediaStore / SAF / app filesDir"]
    end

    subgraph Servers["Optional Backend Runtimes"]
        EXPRESS["Express Bridge (server.ts :3000)<br/>/api/v1/* · /api/v1/instaloader/*<br/>/api/v1/updates/check"]
        GO["Go 1.26.0 Backend (backend/ :8080)<br/>/api/v1/* · /api/v1/auth/biometric/*"]
    end

    UI_AND --> Native
    UI_AND --> Storage
    UI_WEB --> Bridges
    Bridges --> Native
    UI_WEB -.->|HTTP| EXPRESS
    UI_WEB -.->|HTTP| GO
    EXPRESS --> FFMPEG
    GO --> FFMPEG
```

---

## 2. Entry Points

| Runtime | Entry Point | Tanggung Jawab Utama |
| --- | --- | --- |
| Android Application | `android-app/app/src/main/kotlin/com/instaflow/hasyim56/InstaFlowApp.kt` | Inisialisasi Hilt (`@HiltAndroidApp`), penerapan awal mode malam (`ThemeSyncPrefs`), bootstrapping runtime Python `Hasyim56ChaquopyRuntime.ensureStarted`, pembuatan kanal notifikasi (`DownloadNotificationHelper`), konfigurasi `WorkManager` dengan `HiltWorkerFactory`, dan Coil `ImageLoader` kustom (header `User-Agent`/`Referer`). |
| Android Main UI | `MainActivity.kt` | Host Jetpack Compose Material 3, penanganan deep link & share intent, layar splash adaptif (`androidx.core:core-splashscreen`), autentikasi biometrik saat dibuka bila aktif. |
| Android Capacitor Bridge | `capacitor/hasyim56/Hasyim56CapacitorBridgeActivity.kt` | Aktivitas bridge Capacitor yang mendaftarkan plugin lokal (`Hasyim56YtDlpPlugin`, `Hasyim56InstaloaderPlugin`, `Hasyim56SubtitlePlugin`, `Hasyim56AppUpdaterPlugin`). |
| Android Share Receiver | `ShareIntentReceiver` / handler intent | Menerima `ACTION_SEND` teks tautan Instagram, YouTube, TikTok, dan Facebook dari aplikasi lain lalu meneruskannya ke antrean/popup download. |
| Floating Overlay | `FloatingOverlayService` | Layanan latar depan (`WindowManager`) untuk tombol/kartu mengambang lintas aplikasi dengan deteksi clipboard opsional dan kustomisasi penuh (tema, transparansi, ukuran, orientasi). |
| Web / Express Bridge | `server.ts` | Memuat `.env` via `dotenv`, memasang middleware keamanan/rate-limit `/api`, router `/api/v1/*`, `/api/v1/updates/check`, `/api/v1/instaloader`, serta `vite.middlewares` (dev) atau static `dist/` (prod). |
| Go Companion Server | `backend/cmd/server/main.go` | Memuat `config.Load()`, menginisialisasi `media.Processor`, `store.JobStore(200)`, `service.InstagramResolver`, `service.DownloadManager`, `auth.BiometricService`, middleware chain, server TLS 1.2+ opsional, dan graceful shutdown (`SIGINT`/`SIGTERM`). |

---

## 3. Alur Eksekusi Utama

### 3.1 Alur Inspeksi & Pengunduhan Media (Android Native)

```mermaid
sequenceDiagram
    participant U as User / Share Intent / Floating Popup
    participant VM as ViewModel / Repository
    participant V as Platform URL Validator
    participant WM as WorkManager (MediaDownloadWorker)
    participant ENG as Chaquopy Engine (yt-dlp / instaloader)
    participant MUX as Hasyim56StreamMuxer / FFmpeg
    participant DB as Room (download_history)
    participant ST as MediaStore / SAF

    U->>VM: Paste / share URL
    VM->>V: Normalize & validate (IG / YT / TT / FB)
    V-->>VM: Normalized URL + platform + mediaType
    VM->>ENG: inspect(url)
    ENG-->>VM: Metadata + available formats
    U->>VM: Choose format & Start Download
    VM->>DB: Upsert row (QUEUED)
    VM->>WM: Enqueue unique WorkRequest
    WM->>ENG: Download video/audio/carousel items
    ENG-->>WM: Temp local file(s) + progress callbacks
    opt Stream Terpisah (DASH / Adaptive)
        WM->>MUX: Merge video + audio via FFmpeg
        MUX-->>WM: Merged MP4/M4A
    end
    WM->>ST: Save to MediaStore / SAF folder per platform
    WM->>DB: markCompletedWithDetails + SHA-256 contentChecksum
    WM-->>U: Notification + Media Detail ready
```

**Konvensi Routing Platform:**
- **Instagram** (`instagram.com`): `POST`/`REEL`/`CAROUSEL`/`STORY` via `hasyim56_instaloader` (gambar/carousel) dan `hasyim56_ytdlp` (video/reel).
- **YouTube** (`youtube.com`, `youtu.be`): video reguler & Shorts via `hasyim56_ytdlp` (disimpan ke folder YouTube khusus).
- **TikTok** (`tiktok.com`, `vt.tiktok.com`): video & audio via modul `TikTokDownloader` + `hasyim56_ytdlp`.
- **Facebook** (`facebook.com`, `fb.watch`): video/reel via modul `FacebookDownloader` + `hasyim56_ytdlp`.

### 3.2 Alur Floating Overlay Lintas Platform

1. `FloatingOverlayService` dijalankan sebagai foreground service saat pengguna mengaktifkan fitur Floating UI.
2. `SocialLinkDetector` memantau clipboard (ketika izin/toggle aktif) atau tautan yang dibagikan untuk mengenali URL IG/YT/TT/FB.
3. `FloatingPopupMediaController` memanggil validator & bridge inspeksi tanpa membuka layar utama secara penuh.
4. Preferensi tampilan (posisi, ukuran, opasitas, radius sudut, warna/tema) disimpan via `DataStore` dan disinkronkan melalui controller kustomisasi.
5. Seluruh status download dipancarkan ulang ke Room DB sehingga langsung terlihat di layar **History** dan **Media Detail**.

### 3.3 Pipeline AI Subtitle 10-Tahap (Dual ASR Engine)

Enum `SubtitlePipelineStage` (`android-app/app/src/main/kotlin/com/instaflow/hasyim56/subtitle/model/SubtitleModels.kt`) mendefinisikan **10 tahap aktif** (ditambah status terminal `IDLE`, `COMPLETED`, `FAILED`, `CANCELLED`):

```mermaid
flowchart LR
    S1["1. PREPARING_VIDEO"] --> S2["2. EXTRACTING_AUDIO<br/>(FFmpeg PCM 16 kHz mono)"]
    S2 --> S3["3. LOADING_MODEL<br/>(whisper.cpp / TinyASR)"]
    S3 --> S4["4. DETECTING_LANGUAGE<br/>(Whisper / tinylid.bin opsional)"]
    S4 --> S5["5. TRANSCRIBING<br/>(Off-main native JNI)"]
    S5 --> S6["6. TRANSLATING<br/>(ML Kit 17.0.3 opsional)"]
    S6 --> S7["7. GENERATING_SUBTITLE<br/>(.srt / .vtt)"]
    S7 --> S8["8. PROCESSING_VIDEO<br/>(Hard burn-in / Soft mov_text)"]
    S8 --> S9["9. VALIDATING_OUTPUT<br/>(FFprobe / sanity check)"]
    S9 --> S10["10. SAVING_RESULT<br/>(MediaStore / SAF)"]
```

**Dua Engine ASR Lokal yang Koeksisten:**

| Engine (`AsrEngine`) | Native Library | Model (`WhisperModelId`) | Bahasa & Lisensi |
| --- | --- | --- | --- |
| `WHISPER_CPP` (`whisper.cpp v1.9.6`) | `libinstaflow_whisper.so` + `libinstaflow_whisper_v8fp16.so` (ARM64) | `tiny.en`, `base.en`, `tiny`, `base`, `small` | En-only / Multilingual · **MIT** |
| `TINY_ASR` (`TinyASR Lightweight`) | `libinstaflow_tinyasr.so` (wrapper `tinyasr_jni.cpp` + static `libtinyasr.a`) | `TINYASR_LIGHTWEIGHT` (+ `tinylid.bin` opsional untuk auto-detect) | `id` & `en` · **Apache-2.0** (upstream `c2e03f26…`) |

Detail lengkap: [`AI_SUBTITLE_OVERVIEW.md`](./AI_SUBTITLE_OVERVIEW.md), [`SUBTITLE_PIPELINE.md`](./SUBTITLE_PIPELINE.md), [`WHISPER_ANDROID_SETUP.md`](./WHISPER_ANDROID_SETUP.md), [`THIRD_PARTY_LICENSES_TINYASR.md`](./THIRD_PARTY_LICENSES_TINYASR.md).

### 3.4 Alur Auto-Update Berbasis GitHub Releases

- Android (`update/`) dan Express (`server/githubUpdateChecker.ts`) mendeteksi metadata repositori secara dinamis (`BuildConfig`/config/README fallback) sehingga tidak hardcode jika fork dibuat.
- Memanggil GitHub Releases API dengan dukungan ETag caching, fallback tag semver, dan penghormatan rate-limit (`retryAfterEpochMs`).
- Pada rilis `HASYIM56/instaflow-native-downloader`, aset kanonis yang dipublikasikan CI adalah **`instaflow_arm64_release.apk`**, **`instaflow_arm32_release.apk`**, **`instaflow_x86_64_release.apk`**, dan **`instaflow_universal_release.apk`**.
- Detail lengkap: [`GITHUB_AUTO_UPDATE.md`](./GITHUB_AUTO_UPDATE.md).

---

## 4. Persistensi Data & Skema Room Database

### 4.1 Tabel `download_history` (`InstaFlowDatabase`, versi `3`)

Sumber: `android-app/app/src/main/kotlin/com/instaflow/hasyim56/core/database/InstaFlowDatabase.kt` (`exportSchema = false`).

| Kolom | Tipe Kotlin/SQL | Keterangan |
| --- | --- | --- |
| `id` | `String` (`@PrimaryKey`) | ID unik job download |
| `postId` | `String` | ID media/shortcode/video ID platform |
| `normalizedUrl` | `String` | URL kanonis yang sudah dinormalisasi & divalidasi |
| `mediaType` | `String` | `POST`, `REEL`, `VIDEO`, `CAROUSEL` |
| `formatId` | `String` | ID format (`hd_1080p`, `sd_720p`, `audio_m4a`, dll.) |
| `formatLabel` | `String` | Label human-readable format |
| `container` | `String` | `mp4`, `m4a`, dll. |
| `authorHandle` | `String` | Handle pembuat konten |
| `caption` | `String` | Teks caption / deskripsi media |
| `status` | `String` | `QUEUED`, `FETCHING`, `PROCESSING`, `COMPLETED`, `FAILED`, `CANCELLED` |
| `progress` | `Int` | `0..100` |
| `bytesDownloaded` | `Long` | Byte terunduh |
| `totalBytes` | `Long` | Estimasi/ukuran aktual total byte |
| `attempt` | `Int` | Nomor percobaan retry |
| `localUri` | `String?` | URI `content://` atau file path lokal |
| `fileName` | `String?` | Nama file tersimpan |
| `errorCode` | `String?` | Kode error terstruktur bila gagal |
| `errorMessage` | `String?` | Pesan error ramah pengguna |
| `createdAtEpochMs` | `Long` | Timestamp pembuatan (epoch ms) |
| `updatedAtEpochMs` | `Long` | Timestamp pembaruan terakhir (epoch ms) |
| `thumbnailUrl` | `String?` | Ditambahkan di **`MIGRATION_1_2`** |
| `storageMode` | `String?` | Mode penyimpanan (`MediaStore`/SAF) — **`MIGRATION_1_2`** |
| `contentChecksum` | `String?` | Checksum integritas konten — **`MIGRATION_2_3`** |

**Query DAO Utama (`DownloadHistoryDao`):** `observeAll()`, `getById(id)`, `upsert(entity)`, `updateProgress(...)`, `markCompleted(...)`, `markCompletedWithSize(...)`, `markCompletedWithDetails(...)`, `updateContentChecksum(id, checksum)`, `markFailedOrCancelled(...)`, `getUnfinished()`, `updateRecoveryState(...)`, `deleteById(id)`, `clearAll()`.

### 4.2 Preferensi & Tema Tersinkronisasi

- **`DataStore<Preferences>`** menyimpan preferensi pengguna (tema, folder tujuan, kunci biometrik, default subtitle, kustomisasi Floating UI, dan cache status update).
- **`ThemeSyncPrefs`** menyediakan cerminan sinkronisasi ringan (`SharedPreferences`) agar `InstaFlowApp.onCreate()` dapat menerapkan mode malam sebelum frame Compose pertama dirender.
- **5 Tema Sinkron** antara Android Compose (`ui/theme/Theme.kt`) dan Web (`src/`): `pitch`, `charcoal`, `light`, `dark_silver`, **`veloris`**.

### 4.3 Persistensi Server Companion (`backend/` & `server.ts`)

- Baik `server.ts` (in-memory `Map`) maupun Go `store.JobStore(200)` menyimpan state job secara sementara (ephemeral) selama proses berjalan; file media hasil proses ditulis hanya di dalam `TEMP_DIR` terisolasi dan dibersihkan saat riwayat dihapus atau server berhenti.

---

## 5. Middleware & Model Keamanan

| Lapisan | Mekanisme Pengamanan |
| --- | --- |
| **Validasi URL (SSRF Guard)** | Validator di Android, Web (`src/utils/instagramUrl.ts`, `src/utils/youtubeUrl.ts`), dan Go (`backend/internal/validator`) menolak skema selain `https`, kredensial inline (`user:pass@`), host di luar allowlist, serta alamat jaringan privat/loopback. |
| **Path Traversal Protection** | `safeTempPath()` (`server.ts`) dan `processor.SafeTempPath()` (Go) selalu membatasi akses file dengan `basename` + verifikasi prefix `TEMP_DIR`. |
| **HTTP Security Headers** | `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, `Cache-Control: no-store`, `X-Request-Id` unik per permintaan, CORS berbasis allowlist (`ALLOWED_ORIGINS`, tanpa wildcard). |
| **Rate Limiting & Body Cap** | Token-bucket rate limiter per IP (`RATE_LIMIT_RPM`), batas ukuran JSON body `64 KB`, `DisallowUnknownFields()` di Go decoder, serta batas ukuran file `MAX_MEDIA_SIZE_MB` (1–2048 MB). |
| **Biometrik Perangkat** | Android `BiometricPrompt` + `Keystore` di perangkat; Go backend mendukung alur challenge-response `register` → `challenge` (TTL + anti-replay) → `verify` dengan token bertanda tangan (`AUTH_TOKEN_SECRET`). |
| **TLS & 16 KB Page Size** | Server Go memberlakukan `tls.VersionTLS12` minimum saat `TLS_CERT_FILE`/`TLS_KEY_FILE` diisi. Seluruh native `.so` Android (Whisper, TinyASR, FFmpegKit 16KB) ditautkan dengan `-Wl,-z,max-page-size=16384`. |
| **Supply Chain CI** | GitHub Actions dipin ke commit SHA penuh (`actions/checkout`, `setup-node`, `setup-go`, `setup-python`, `setup-java`, `setup-android`), serta dependensi Python/Android/Capacitor dipin pada versi teruji. |

---

## 6. Navigasi Dokumen Terkait

- [`PROJECT_STRUCTURE.md`](./PROJECT_STRUCTURE.md) — Pohon direktori dan tanggung jawab file.
- [`API_REFERENCE.md`](./API_REFERENCE.md) — Kontrak endpoint Express, Instaloader, Update Checker, dan Go Backend.
- [`DEVELOPMENT_GUIDE.md`](./DEVELOPMENT_GUIDE.md) — Setup lokal, build APK native, pengujian, dan alur CI/CD.
- [`AI_SUBTITLE_OVERVIEW.md`](./AI_SUBTITLE_OVERVIEW.md) — Ringkasan modul AI Subtitle & dual engine ASR.
- [`FLOATING_UI_CUSTOMIZATION_GUIDE.md`](./FLOATING_UI_CUSTOMIZATION_GUIDE.md) — Panduan konfigurasi Floating UI.
- [`GITHUB_AUTO_UPDATE.md`](./GITHUB_AUTO_UPDATE.md) — Arsitektur auto-update GitHub Releases.
