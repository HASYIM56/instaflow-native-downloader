[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# Audit & Rencana Perbaikan Integrasi Lintas Platform — Floating Download UI

> **Status:** Historical (Pra-Perbaikan) · Hasil perbaikan dan verifikasi akhirnya tercatat di [`FLOATING_UI_CROSS_PLATFORM_REPORT.md`](./FLOATING_UI_CROSS_PLATFORM_REPORT.md).

Dokumen ini mendokumentasikan hasil audit menyeluruh sebelum implementasi perbaikan terhadap sistem **Floating Download UI** pada aplikasi **InstaFlow Native Downloader** (`HASYIM56/instaflow-native-downloader`).

---

## 1. Ringkasan Eksekutif

Sistem Floating Download UI native Android (`floating/`) secara arsitektural **sudah** dirancang menggunakan `MediaPlatform` (`INSTAGRAM`, `YOUTUBE`, `TIKTOK`, `FACEBOOK`), dan backend/engine (`MediaRepositoryImpl`, `Hasyim56LocalMediaEngine`, `MediaDownloadWorker`, `Hasyim56YtDlpService`, `tiktok_hasyim56.py`, `facebook_hasyim56.py`) sudah mendukung keempat platform tersebut.

Namun, audit end-to-end menemukan **beberapa akar masalah nyata** pada lapisan integrasi floating, parsing share text, pengelolaan state lintas platform, teks/hint UI, serta cakupan pengujian (dan perbedaan pada layer preview Web/React):

1. **`ShareIntentReceiver` tidak memiliki fallback `ClipData`** — jika aplikasi pengirim (misalnya TikTok/TikTok Lite, Facebook, atau browser Android) menaruh URL di `intent.clipData` tanpa mengisi `Intent.EXTRA_TEXT` / `Intent.EXTRA_SUBJECT`, `extractSharedText()` mengembalikan `null` dan floating popup tidak pernah muncul.
2. **`SocialLinkDetector` gagal mengekstrak URL yang berdekatan dengan karakter Unicode tak terlihat atau tanda baca non-ASCII** — regex `https?://[^\s<>"'()\[\]{}]+` dan `trailingPunctuation` ASCII tidak menangani zero-width/format chars (`\u200B`–`\u200F`, `\u202A`–`\u202E`, `\u2060`, `\uFEFF`), spasi NBSP (`\u00A0`), maupun tanda baca Unicode (`…`, `”`, `’`, `»`, `。`, `，`, `！`, `？`, `；`, `：`, `）`, `】`, `」`, `』`) yang sering muncul pada teks share dari **TikTok Lite** / **TikTok** / **Facebook**. Akibatnya `java.net.URI(candidate)` melempar `URISyntaxException` dan menolak tautan sebagai `"Invalid URL syntax."`.
3. **State leak lintas platform pada `DownloadStateManager.markError()` / `markDownloading()` / `markSuccess()`** — ketika state sebelumnya berasal dari platform berbeda (mis. `INSTAGRAM` atau `YOUTUBE`) dan pengguna beralih ke link **TikTok** atau **Facebook** yang mengalami error (timeout/jaringan/no formats/enqueue gagal), `markError()` tetap membawa `activeRecordId`, `metadata`, dan `selectedFormatId` milik link sebelumnya. Saat pengguna menekan **Retry**, `FloatingPopupMediaController.retryLastAction()` akan memicu retry record platform lama (IG/YT), bukan link TikTok/Facebook yang baru.
4. **Ketidakkonsistenan `FloatingPopupManager.showControlCenter()` & fallback platform pada Compose overlay (`ISLAND` / `GLASS_DOCK`)**:
   - Jika dipanggil dengan URL non-kosong yang tidak valid, error tidak ditampilkan sebagai umpan balik inline.
   - `showControlCenter()` belum menerima `platformFallback`, sehingga saat diluncurkan dari tab **TikTok** atau **Facebook** dalam keadaan input kosong, `FloatingUiStateProjector.project(Hidden)` selalu memakai default `MediaPlatform.INSTAGRAM` (`instagram.com`).
   - Pada `renderState(Downloading)` versi Legacy, `destinationLabelFor(state.link.platform)` tidak meneruskan `chosenFormat` (berbeda dengan `FloatingUiStateProjector` yang meneruskannya).
   - `cancelThumbnailLoad()` tidak mereset `loadedThumbnailUrl = null`, berpotensi membuat thumbnail tidak dimuat ulang jika terjadi transisi error/ulang.
5. **Teks UI dan string resource masih hardcoded hanya untuk Instagram & YouTube**:
   - `FloatingPopupManager.kt` baris 668 & 694: `"Paste an Instagram or YouTube HTTPS URL first."`
   - `FloatingPopupManager.kt` baris 941: `"Instagram & YouTube direct floating downloader"`
   - `res/values/strings.xml` baris 23: `floating_popup_url_hint` = `"Paste Instagram or YouTube HTTPS link"`
   - `SettingsScreen.kt` baris 410: `"Show an overlay card when you share an Instagram or YouTube link"`
   - `SocialLinkDetector.kt` KDoc baris 49–50 & 149 masih menyebut IG/YT saja.
6. **Cakupan pengujian floating berat ke Instagram & YouTube**:
   - `SocialLinkDetectorTest.kt`, `ClipboardAndPermissionTest.kt`, `DownloadStateAndHandlerTest.kt`, dan `FloatingPopupMediaControllerTest.kt` belum memiliki test untuk **TikTok** dan **Facebook** (hanya `FloatingUiCustomizationTest.kt` yang menyentuh keduanya di `FloatingUiStateProjector`).
   - Belum ada integration test lintas platform untuk `ShareIntentReceiver` (`ClipData` + share prose TikTok/Facebook), sanitasi Unicode, state switching antar 4 platform tanpa kebocoran `activeRecordId`/`metadata`, dan regresi IG/YT.
7. **Layer Web/React Preview (`src/`) masih 2 platform (Instagram & YouTube)**:
   - `src/types/media.ts`, `src/components/PlatformSwitcher.tsx`, `src/components/HomeView.tsx`, dan `src/App.tsx` belum memiliki `TIKTOK`/`FACEBOOK`.
   - Web preview memang **tidak** memiliki Floating Overlay UI (`SYSTEM_ALERT_WINDOW` bersifat Android-native). Sesuai batasan tugas agar tidak mengubah API/engine/fitur web existing, temuan ini didokumentasikan tanpa memodifikasi `src/`.

---

## 2. Matriks Perbandingan Integrasi per Platform

| Tahap Alur | Instagram | YouTube | TikTok | Facebook | Catatan / Akar Masalah |
| :--- | :---: | :---: | :---: | :---: | :--- |
| **Validator Kotlin** (`domain/validator/`) | ✅ | ✅ | ✅ | ✅ | Semua 4 domain & path resmi tervalidasi |
| **Paritas Python Validator** (`hasyim56_ytdlp/`) | ✅ | ✅ | ✅ | ✅ | Host & regex `tiktok_hasyim56.py` / `facebook_hasyim56.py` sinkron 1-to-1 |
| **Domain list `SocialLinkDetector.socialPageHosts`** | ✅ | ✅ | ✅ | ✅ | Semua host resmi IG/YT/TT/FB sudah terdaftar |
| **Ekstraksi Share Text + Karakter Unicode** | ⚠️ | ⚠️ | ❌ (rentan) | ❌ (rentan) | TikTok/TT Lite/FB sering menyisipkan `\u200B`, `\uFEFF`, `…`, `”`, `’`, tanda baca CJK |
| **`ShareIntentReceiver` (`EXTRA_TEXT` / `EXTRA_SUBJECT`)** | ✅ | ✅ | ✅ | ✅ | Sudah menerima `text/*` di Kotlin (`AndroidManifest.xml`: `text/plain`) |
| **`ShareIntentReceiver` (`ClipData` fallback)** | ❌ | ❌ | ❌ | ❌ | `extractSharedText()` belum memeriksa `intent.clipData` |
| **`ClipboardLinkHandler` (foreground only)** | ✅ | ✅ | ✅ | ✅ | Memakai `SocialLinkDetector`, jadi ikut terbantu oleh sanitasi Unicode |
| **`showControlCenter(url, platformFallback)`** | ✅ (default IG) | ⚠️ | ⚠️ | ⚠️ | Fallback Compose selalu `instagram.com`; URL invalid tidak memberi feedback inline |
| **Isolasi State `DownloadStateManager` saat ganti platform** | ⚠️ | ⚠️ | ❌ (bisa bocor) | ❌ (bisa bocor) | `markError()`/`markDownloading()`/`markSuccess()` mewarisi `activeRecordId`/`metadata` lintas URL berbeda |
| **Legacy `FloatingPopupManager` copy & hint** | ✅ | ✅ | ❌ | ❌ | Masih hardcoded `"Instagram or YouTube"` / `"Instagram & YouTube"` |
| **Legacy `renderState(Downloading)` destination** | ⚠️ (image) | ✅ | ✅ | ✅ | Tidak meneruskan `selectedFormat` ke `destinationLabelFor()` |
| **Thumbnail `Referer` header (Legacy & Compose)** | ✅ | ✅ | ✅ | ✅ | Sudah menangani keempat platform |
| **Folder tujuan (`destinationLabelFor` / `subFolderFor`)** | ✅ | ✅ | ✅ | ✅ | `InstaFlow` / `InstaFlow_Images`, `Youtube`, `TikTok`, `Facebook` |
| **`FloatingUiStateProjector` (Island & Glass Dock)** | ✅ | ✅ | ✅ | ✅ | Menggunakan `platform.label` & `domainFor(platform)` |
| **Pengaturan (`SettingsScreen.kt` subtitle)** | ✅ | ✅ | ❌ | ❌ | Masih menyebut `"Instagram or YouTube link"` |
| **Repository & Worker & LocalMediaEngine** | ✅ | ✅ | ✅ | ✅ | Tidak diubah (sudah mendukung semua 4 platform) |
| **Unit/Integration Test Floating** | ✅ | ✅ | ❌ (minim) | ❌ (minim) | Belum ada cakupan menyeluruh di `floating/` test suite |
| **Web/React Layer (`src/`)** | ✅ | ✅ | ❌ | ❌ | Tidak memiliki Floating Overlay (Android-only); didokumentasikan saja |

---

## 3. Rencana Perbaikan Minimal & Terisolasi

Seluruh perubahan dibatasi **hanya** pada lapisan integrasi Floating Download UI dan pengujian terkait, **tanpa** mengubah desain visual (`LEGACY`, `ISLAND`, `GLASS_DOCK`), animasi, konfigurasi, download engine, API, Python bridge, yt-dlp, Instaloader, FFmpeg, storage path, metadata schema, Worker, notifikasi, permission, maupun kontrak native:

1. **`SocialLinkDetector.kt`**
   - Tambahkan konstanta terpusat `SUPPORTED_PLATFORMS_LABEL = "Instagram, YouTube, TikTok, or Facebook"` (berbasis `MediaPlatform.entries` sehingga konsisten lintas platform).
   - Tambahkan sanitasi karakter Unicode tak terlihat/format (`\u200B`–`\u200F`, `\u202A`–`\u202E`, `\u2060`, `\uFEFF`, `\u00A0`) serta pemangkasan tanda baca trailing Unicode pada `extractCandidateUrls()` dan `validateSingleUrl()`.
   - Perbarui pesan diagnostik & KDoc agar konsisten lintas platform.
2. **`ShareIntentReceiver.kt`**
   - Tambahkan fallback pembacaan `intent.clipData` (text maupun uri) di `extractSharedText()` setelah `EXTRA_TEXT` dan `EXTRA_SUBJECT`.
   - Tidak mengubah `AndroidManifest.xml` maupun permission.
3. **`DownloadStateManager.kt`**
   - Isolasi `prevRecordId`, `prevMeta`, dan `prevFormatId` pada `markError()`, `markDownloading()`, dan `markSuccess()` agar hanya dipertahankan apabila `currentLink?.normalizedUrl == link.normalizedUrl`. Mencegah kebocoran state/retry antar platform (IG/YT ↔ TT/FB).
4. **`FloatingPopupManager.kt` & `MainActivity.kt` & `strings.xml` & `SettingsScreen.kt`**
   - Tambahkan parameter opsional `platformFallback: MediaPlatform? = null` pada `showControlCenter(initialUrl, platformFallback)` (backward-compatible) dan teruskan `homeState.selectedPlatform` dari `MainActivity.kt`.
   - Tampilkan umpan balik inline saat `showControlCenter()` dipanggil dengan URL non-kosong yang tidak valid (kecuali duplikat valid yang langsung di-inspect).
   - Teruskan format terpilih pada `renderState(Downloading)` ke `destinationLabelFor()` dan reset `loadedThumbnailUrl = null` pada `cancelThumbnailLoad()`.
   - Simpan `currentPlatformFallback` untuk proyeksi Compose overlay saat `Hidden`.
   - Ganti copy hardcoded `"Instagram or YouTube"` / `"Instagram & YouTube"` dengan teks lintas platform terstruktur (`SocialLinkDetector.SUPPORTED_PLATFORMS_LABEL` / string resource).
5. **Test Suites Baru & Ekspansi**
   - Perluas unit test & tambahkan `FloatingCrossPlatformIntegrationTest.kt` di `android-app/app/src/test/kotlin/com/instaflow/hasyim56/floating/`.
   - Tambahkan `FloatingCrossPlatformUiTest.kt` di `android-app/app/src/androidTest/kotlin/com/instaflow/hasyim56/`.
