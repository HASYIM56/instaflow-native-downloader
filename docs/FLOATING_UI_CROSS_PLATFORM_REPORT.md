[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# Laporan Perbaikan & Verifikasi Integrasi Lintas Platform — Floating Download UI

Laporan ini melengkapi dokumen audit awal [`FLOATING_UI_CROSS_PLATFORM_AUDIT.md`](./FLOATING_UI_CROSS_PLATFORM_AUDIT.md) yang disusun sebelum perubahan kode.

---

## 1. Ringkasan Akar Masalah

1. **`ShareIntentReceiver.extractSharedText()` tidak membaca `ClipData`**  
   Share intent dari TikTok/TikTok Lite, Facebook, atau browser Android yang menaruh URL di `intent.clipData` tanpa mengisi `EXTRA_TEXT` / `EXTRA_SUBJECT` menghasilkan `null`, sehingga floating overlay tidak terpicu.
2. **`SocialLinkDetector` rentan terhadap karakter Unicode tak terlihat & tanda baca non-ASCII**  
   Pemisah seperti `\u00A0` (NBSP), `\u200B`–`\u200F`, `\u202A`–`\u202E`, `\u2060`, `\uFEFF`, serta tanda baca `…`, `”`, `’`, `»`, `。`, `，`, `！`, `？`, `；`, `：`, `）`, `】`, `」`, `』`, `،`, `؛`, `؟` pada share text TikTok/Facebook dapat menyatu dengan URL kandidat dan ditolak sebagai sintaks invalid.
3. **Kebocoran state lintas platform (`DownloadStateManager` & `FloatingPopupMediaController`)**  
   Saat berpindah dari record Instagram/YouTube ke link TikTok/Facebook yang gagal (error/cancel/inspect gagal), `markDownloading()`, `markSuccess()`, dan `markError()` sebelumnya tetap mewarisi `activeRecordId`, `metadata`, dan `selectedFormatId` dari link lama. Demikian pula `cancelActiveDownload()`, `retryLastAction()`, dan `resumeTrackingIfActive()` tidak memvalidasi kesamaan `normalizedUrl`, sehingga tombol **Retry** dapat memanggil ulang download platform sebelumnya.
4. **Konteks `platformFallback` & penanganan URL pada `FloatingPopupManager.showControlCenter()`**  
   Overlay Compose (`ISLAND` / `GLASS_DOCK`) saat state `Hidden` selalu memakai fallback `MediaPlatform.INSTAGRAM` walaupun dibuka dari tab TikTok/Facebook. Selain itu, URL non-kosong yang `Invalid` belum memunculkan umpan balik inline, `renderState(Downloading)` Legacy belum meneruskan `chosenFormat` ke `destinationLabelFor()`, dan `cancelThumbnailLoad()` belum mereset `loadedThumbnailUrl`.
5. **Copy/hint UI masih hardcoded untuk Instagram & YouTube**  
   Ditemukan pada `FloatingPopupManager.kt`, `SocialLinkDetector.kt`, `res/values/strings.xml`, dan `SettingsScreen.kt`.
6. **Cakupan pengujian lintas platform belum lengkap**  
   Belum ada integration test & Compose UI test khusus yang memverifikasi share intent (`ClipData`), sanitasi Unicode, isolasi state lintas 4 platform, dan regresi IG/YT bersama TT/FB.
7. **Catatan layer Web/React (`src/`)**  
   `src/types/media.ts`, `src/components/PlatformSwitcher.tsx`, `src/components/HomeView.tsx`, dan `src/App.tsx` masih terbatas pada `INSTAGRAM` & `YOUTUBE` dan tidak memiliki Floating Overlay (`SYSTEM_ALERT_WINDOW` bersifat Android-native). Dibiarkan tidak berubah agar sesuai batasan cakupan.

---

## 2. Daftar File yang Dimodifikasi & Ditambahkan

### File Produksi Dimodifikasi (Terbatas pada Integrasi Floating)
1. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/floating/SocialLinkDetector.kt`
2. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/floating/ShareIntentReceiver.kt`
3. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/floating/DownloadStateManager.kt`
4. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/floating/FloatingPopupMediaController.kt`
5. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/floating/FloatingPopupManager.kt`
6. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/MainActivity.kt`
7. `android-app/app/src/main/res/values/strings.xml`
8. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/ui/screens/SettingsScreen.kt`

### File Test & Dokumentasi Ditambahkan
1. `android-app/app/src/test/kotlin/com/instaflow/hasyim56/floating/FloatingCrossPlatformIntegrationTest.kt`
2. `android-app/app/src/androidTest/kotlin/com/instaflow/hasyim56/FloatingCrossPlatformUiTest.kt`
3. `docs/FLOATING_UI_CROSS_PLATFORM_AUDIT.md`
4. `docs/FLOATING_UI_CROSS_PLATFORM_REPORT.md`

### Tidak Diubah (Utuh 100%)
- Desain visual & animasi floating (`LEGACY`, `ISLAND`, `GLASS_DOCK`) dan `FloatingUiRenderers.kt`
- Download engine, `MediaRepositoryImpl`, `MediaDownloadWorker`, `Hasyim56LocalMediaEngine`, `Hasyim56YtDlpPlugin`/`Service`, `Hasyim56InstaloaderBridge`, `Hasyim56StreamMuxer`, Python scripts (`tiktok_hasyim56.py`, `facebook_hasyim56.py`), API, storage path, metadata schema, notifikasi, permission, `AndroidManifest.xml`, dan kode Web/React (`src/`).

---

## 3. Solusi Teknis Utama

- **Deteksi tautan dinamis berbasis `MediaPlatform.entries`**  
  `SocialLinkDetector.SUPPORTED_PLATFORMS_LABEL` & `SUPPORTED_PLATFORMS_SUMMARY` menggantikan seluruh string hardcoded IG/YT agar otomatis mengikuti seluruh platform yang didukung enum `MediaPlatform`.
- **Sanitasi Unicode share text**  
  `extractCandidateUrls()` mengganti pemisah tak terlihat/format Unicode dengan spasi dan memutus token pada tanda baca smart/CJK/RTL; `validateSingleUrl()` turut memangkas karakter Unicode tak terlihat di tepi URL.
- **Fallback `ClipData` aman pada `ShareIntentReceiver`**  
  `extractSharedText()` tetap memprioritaskan `EXTRA_TEXT` dan `EXTRA_SUBJECT`, lalu memeriksa item `intent.clipData` (teks atau URI dengan skema `http://` / `https://` saja; URI `content://` ditolak).
- **Isolasi state lintas platform berbasis URL ternormalisasi**  
  `DownloadStateManager` (`markDownloading`, `markSuccess`, `markError`) dan `FloatingPopupMediaController` (`cancelActiveDownload`, `retryLastAction`, `resumeTrackingIfActive`) menjaga agar `activeRecordId`, `metadata`, dan `selectedFormatId` hanya diteruskan bila `normalizedUrl` sama.
- **Konteks platform konsisten pada `FloatingPopupManager`**  
  `showControlCenter(initialUrl = null, platformFallback = null)` bersifat backward-compatible, meneruskan `homeState.selectedPlatform` dari `MainActivity`, menangani kasus `Duplicate` & menampilkan pesan inline untuk input `Invalid`, meneruskan `currentPlatformFallback` ke seluruh titik `FloatingUiStateProjector.project(...)`, meneruskan `chosenFormat` pada Legacy `Downloading`, dan mereset `loadedThumbnailUrl` di `cancelThumbnailLoad()`.

---

## 4. Cakupan Pengujian per Platform

| Area Pengujian | Instagram | YouTube | TikTok | Facebook | Lokasi Test |
| :--- | :---: | :---: | :---: | :---: | :--- |
| Deteksi & normalisasi URL (termasuk short link, share, photo, embed, live) | ✅ | ✅ | ✅ | ✅ | `FloatingCrossPlatformIntegrationTest` |
| Sanitasi Unicode tak terlihat & smart/CJK punctuation | — | — | ✅ | ✅ | `FloatingCrossPlatformIntegrationTest` |
| Penolakan URL tidak aman (http, spoof host, kredensial, IP, non-443, traversal) | Regresi existing | Regresi existing | ✅ | ✅ | `FloatingCrossPlatformIntegrationTest` |
| `ShareIntentReceiver.extractSharedText()` fallback `ClipData` & penolakan `content://` | — | — | ✅ | ✅ | `FloatingCrossPlatformIntegrationTest` |
| `ClipboardLinkHandler` deteksi berurutan, dedup, dan recheck manual | ✅ | ✅ | ✅ | ✅ | `FloatingCrossPlatformIntegrationTest` |
| Isolasi `DownloadStateManager` & retry guard lintas platform | ✅ | — | ✅ | ✅ | `FloatingCrossPlatformIntegrationTest` |
| Lifecycle `FloatingPopupMediaController` (inspect → ready → download → detach → resume → success) | ✅ | ✅ | ✅ | ✅ | `FloatingCrossPlatformIntegrationTest` |
| Subfolder `MediaDownloadHandler` & `FloatingUiStateProjector` fallback | ✅ | ✅ | ✅ | ✅ | `FloatingCrossPlatformIntegrationTest` |
| Compose UI: subtitle Settings, `ISLAND` (TikTok), `GLASS_DOCK` (Facebook), `Hidden` fallback | — | — | ✅ | ✅ | `FloatingCrossPlatformUiTest` |

> **Perbaikan saat review test sebelum selesai:**
> 1. `FloatingCrossPlatformUiTest.kt` dipecah agar setiap metode `@Test` memanggil `composeRule.setContent` tepat **1 kali** (mencegah `IllegalStateException` saat dijalankan Compose test runner).
> 2. `FloatingCrossPlatformIntegrationTest.kt` disesuaikan dengan konstruktor aktual `DownloadRecord` (menghapus parameter non-konstruktor `maxAttempts`, `platform`, dan `subFolder`), serta ditambah asersi langsung untuk skenario `updateFromDownloadRecord(staleIgFailed)` → `markError(ttLink)` → `retryLastAction()`.

---

## 5. Hasil Verifikasi Aktual

### Berhasil Dijalankan di Lingkungan Ini
- `compile_applet` (build Web/Vite): **SUKSES**
- `lint_applet` (`tsc --noEmit`): **SUKSES**
- `npm test`: **18/18 lulus** (0 gagal)
- `python3 -m unittest discover -s android-app/app/src/test/python -p "test_*.py"`: **75/75 lulus** (`OK`, termasuk validasi TikTok/Facebook/YouTube/Instagram Python)
- `python3 -m unittest discover -s tests -p "test_*.py"`: **22/22 lulus** (`OK`)
- `bash -n tools/update-dependencies.sh && bash tools/update-dependencies.sh --audit`: **SUKSES** (exit 0, laporan read-only di `.dep-reports/dependency-report-20261224T135023Z.md`)
- Pemeriksaan statis Python pada seluruh 9 file Kotlin yang diubah/dibuat & `strings.xml`: **semua seimbang** (brace/paren/bracket/string), XML valid, `FloatingCrossPlatformUiTest.kt` terverifikasi memiliki 1 `setContent` per `@Test`.
- `grep` terhadap seluruh `android-app/app/src/main/`: **0** string hardcoded `"Instagram or YouTube"` / `"Instagram & YouTube"` / `"IG or YT"` / `"Instagram/YouTube"` tersisa.

### Tidak Dapat Dijalankan di Lingkungan Ini (Keterbatasan Toolchain)
- **Android Gradle** (`./gradlew testDebugUnitTest`, `connectedDebugAndroidTest`, `lintDebug`, `assembleDebug`): tidak dapat dijalankan karena `java`, `javac`, `gradle`, `kotlinc`, dan `adb`/Android SDK tidak terpasang di container ini.
- **Test Go**: tidak dapat dijalankan karena `go` tidak terpasang.
- **`git diff`**: tidak dapat dijalankan karena direktori `/app/applet` tidak memiliki repository `.git`.

### Perintah Verifikasi Lokal Android (untuk dijalankan pada mesin dengan JDK/Android SDK)
```bash
cd android-app
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
./gradlew connectedDebugAndroidTest
```
