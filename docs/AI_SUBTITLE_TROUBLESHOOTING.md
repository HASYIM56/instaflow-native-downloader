[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# AI Subtitle Troubleshooting

## 1. Library Native Whisper Tidak Ditemukan (`NATIVE_UNAVAILABLE`)
- **Penyebab**: `whisper.cpp` submodule belum ter-checkout atau NDK/CMake tidak terpasang saat build APK.
- **Solusi**: Pastikan `git submodule update --init --recursive` dijalankan dan `android-app/app/src/main/cpp/whisper.cpp/include/whisper.h` ada (tag `v1.9.6`). Pastikan CMake `3.22.1` dan NDK terpasang.

## 2. Error `MODEL_NOT_READY` atau SHA-256 Mismatch
- **Penyebab**: Model belum diunduh, unduhan terputus, atau file di `filesDir/models/whisper/` corrupt.
- **Solusi**: Buka **Settings → AI Subtitle → Model Whisper Lokal**, tekan **Hapus Model** bila berstatus rusak, lalu tekan **Unduh** kembali lewat koneksi internet stabil.

## 3. Ruang Penyimpanan Tidak Cukup (`STORAGE_FULL`)
- **Penyebab**: `ModelManager` mensyaratkan sisa ruang minimal `ukuran model + 64 MB`.
- **Solusi**: Hapus model Whisper yang tidak terpakai atau kosongkan ruang penyimpanan perangkat sebelum mengunduh model `base` (~141 MB) atau `small` (~465 MB).

## 4. Video Tanpa Audio (`NO_AUDIO_TRACK`) atau Codec Tidak Didukung
- **Penyebab**: Video Instagram (misalnya animasi GIF/video silent) tidak memiliki trek audio, atau codec tidak didukung decoder perangkat.
- **Solusi**: AI Subtitle hanya dapat memproses media yang memiliki trek audio valid. Periksa pemutaran media asli melalui tombol **Open Media**.

## 5. Bahasa Hasil Auto-Detect Kurang Tepat
- **Penyebab**: Audio pendek, bising, atau campuran bahasa (skor probabilitas `< 0.45`).
- **Solusi**: Ubah mode di Settings ke **Inggris ke Indonesia (`en_to_id`)**, **Indonesia ke Inggris (`id_to_en`)**, atau **Pengaturan Bahasa Manual (`manual`)**.

## 6. Terjemahan Gagal (`TRANSLATION_MODEL_DOWNLOAD_FAILED`)
- **Penyebab**: Paket bahasa offline ML Kit (`en` / `id`) belum terunduh dan perangkat sedang offline.
- **Solusi**: Sambungkan perangkat ke internet untuk mengunduh paket bahasa ML Kit pertama kali, atau gunakan mode **Bahasa Asli / Tanpa Terjemahan** saat sepenuhnya offline.

## 7. Analisis & Perbaikan Error Build Native & CI Workflow
1. **Error Kompilasi Kotlin (`DetailScreen.kt`)**:
   - **Sumber**: `DownloadRecord.fileName` bertipe `String?`, sehingga pemanggilan `.ifBlank` memicu error kompilasi Kotlin.
   - **Perbaikan**: Menggunakan `record.fileName?.takeIf { it.isNotBlank() } ?: ...` serta mengikat `localUri` sebelum smart-cast.
2. **Error Kompilasi C++/NDK `armeabi-v7a` pada `ggml v1.9.6`**:
   - **Sumber**: Android NDK 27 mengaktifkan `__ARM_NEON` secara default pada `armeabi-v7a`, sementara `ggml-cpu/arch/arm/quants.c` dan `simd-mappings.h` pada `whisper.cpp v1.9.6` memakai intrinsik khusus AArch64 (`vmaxvq_f32`, `vcvtnq_s32_f32`, `vaddvq_s32`, `vaddvq_f32`) di bawah `#if defined(__ARM_NEON)`.
   - **Perbaikan**: Menetapkan `-DANDROID_ARM_NEON=FALSE` pada konfigurasi CMake di `app/build.gradle.kts` serta `GGML_CPU_ARM_ARCH=armv7-a+fp` dan `-mfpu=vfpv3-d16` khusus `armeabi-v7a` di `CMakeLists.txt`, disertai `GGML_NATIVE OFF`, `GGML_CCACHE OFF`, `GGML_LLAMAFILE OFF`, dan `-Wl,--exclude-libs,ALL`.
3. **Crash Unit Test JVM (`WhisperEngineAndManagerTest`, `SubtitleExporter`, `SubtitleModelManagerTest`)**:
   - **Sumber**: Pemanggilan `android.net.Uri.parse` dan `Uri.fromFile` di JVM unit test tanpa Robolectric melempar `Method ... not mocked`, dan `delay(120)` di `runTest` berpacu dengan `Dispatchers.IO`.
   - **Perbaikan**: Fallback `File.toURI().toString()` di `SubtitleExporter.kt`, MockK URI di `WhisperEngineAndManagerTest.kt`, sinkronisasi `CountDownLatch` + `AtomicBoolean` per-unduhan di `ModelManager.kt` / `SubtitleModelManagerTest.kt`, serta `unitTests.isReturnDefaultValues = true`.
4. **Kegagalan Workflow GitHub Actions (`.github/workflows/ci.yml`)**:
   - **Sumber**: Checkout memakai `submodules: recursive` yang berisiko gagal saat commit flat tanpa gitlink `160000`, `sdkmanager` tanpa `yes | sdkmanager --licenses` serta paket `platforms;android-36`/`build-tools;35.0.0`, dan `ndkVersion` belum di-pin di Gradle.
   - **Perbaikan**: Pin `ndkVersion = "27.2.12479018"`, terima lisensi Android SDK otomatis, install SDK/build-tools/NDK/CMake lengkap, naikkan heap Gradle ke `-Xmx3072m`, dan tambahkan upload laporan diagnostik saat gagal.

## 8. Troubleshooting Pemrosesan Video FFmpeg & Pipeline Macet
- **Kegagalan FFmpeg Hardware Encoder (`FFMPEG_FAILED` saat Hard Subtitle)**:
  - **Penyebab**: Beberapa perangkat/emulator tidak mendukung encoding `h264_mediacodec` untuk resolusi non-kelipatan-16 tertentu.
  - **Solusi**: `FFmpegProcessor` secara otomatis membersihkan output parsial dan mengulang menggunakan encoder software LGPL `libopenh264` sebelum melaporkan gagal.
- **Ruang Penyimpanan Penuh Saat Muxing/Encoding (`STORAGE_FULL`)**:
  - **Penyebab**: Sisa penyimpanan cache/internal kurang dari estimasi `2.2x` ukuran video sumber (Hard Subtitle) atau `1.5x` (Soft Subtitle).
  - **Solusi**: Preflight `StatFs` menolak sebelum proses FFmpeg dimulai, atau error `ENOSPC` ditangkap dan seluruh direktori sementara `cacheDir/instaflow_sub_work/<jobId>` dihapus otomatis.
- **Proses Berulang / Macet di Status Awal atau Selama Transkripsi**:
  - **Akar Masalah yang Sudah Diperbaiki**:
    1. `ExistingWorkPolicy.KEEP` di `SubtitleJobManager` menyebabkan pengajuan ulang pada URI yang sama diabaikan diam-diam oleh WorkManager. Diperbaiki menjadi `ExistingWorkPolicy.REPLACE`.
    2. `runBlocking` di callback progres JNI `WhisperEngine` berisiko memblokir thread native C++ saat `WorkManager` IPC padat. Diganti dengan `Channel(CONFLATED)` non-blocking dan throttling IPC `SubtitleWorker`.
    3. Early-exit di `SubtitleWorker` sebelumnya meninggalkan `activeSourceUris` terkunci; kini selalu dilepas di `releaseSourceUri` & `finally`.
- **Karakter Indonesia / Emoji Tidak Muncul pada Hard Subtitle**:
  - **Penyebab**: `libass`/`libfreetype` pada Android membutuhkan direktori font & `fonts.conf` terdaftar di `FFmpegKitConfig`.
  - **Solusi**: `FFmpegKitBackend.ensureFontConfig` menyalin `PlusJakartaSans-SemiBold.ttf` ke `filesDir/ffmpeg_fonts/`, menuliskan `fonts.conf` dengan fallback `/system/fonts`, dan mendaftarkannya lewat `FFmpegKitConfig.setFontconfigConfigurationPath` + `setFontDirectoryList`.

## 9. `dlopen failed: library "libinstaflow_tinyasr.so" not found`
- **Akar Masalah**: Build resmi TinyASR (`cargo build --release --features c-api`) menghasilkan **static archive** (`libtinyasr.a`), bukan shared library Android `libinstaflow_tinyasr.so`. Bila APK dikompilasi tanpa menjalankan `tools/build_tinyasr_android.sh` atau tanpa flag `-PrequireTinyAsr=true`, CMake sebelumnya melewati target JNI `instaflow_tinyasr` secara diam-diam sehingga `.so` tidak terpaket dalam APK (atau ABI perangkat tidak tersedia).
- **Perbaikan & Verifikasi**:
  1. Bangun `libtinyasr.a` untuk semua ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`) menggunakan:
     ```bash
     bash tools/build_tinyasr_android.sh
     ```
  2. Kompilasi APK dengan `-PrequireTinyAsr=true` (otomatis meneruskan `-DREQUIRE_TINYASR=ON` ke CMake sehingga build gagal keras jika `libtinyasr.a` atau header `tinyasr.h`/`tinylid.h` hilang).
  3. Verifikasi isi APK dengan:
     ```bash
     REQUIRE_SDK_TOOLS=1 REQUIRE_TINYASR_SO=1 \
       bash tools/verify_apk.sh android-app/app/build/outputs/apk/debug/app-debug.apk
     ```
  4. **UX Runtime**: Jika pengguna tetap memasang build lama tanpa `libinstaflow_tinyasr.so`, `TinyAsrEngine` dan `AiSubtitleSection` menampilkan pesan error terarah tanpa memblokir penggunaan engine **Whisper.cpp**.
  5. **Error Build `armeabi-v7a` (`instruction requires: NEON` / `register expected` untuk `d16–d27`)**: Target Rust standar `armv7-linux-androideabi` hanya mengaktifkan `+vfp3d16` tanpa NEON, padahal `dkaraush/tinyasr` (`src/kernels.rs` & `src/lid/gemm.rs`) memuat inline assembly NEON/VFPv3-D32 tanpa syarat. Perbaikannya adalah memakai target resmi Tier 2 **`thumbv7neon-linux-androideabi`** (`+vfp3,+neon`, ABI `softfp` identik) pada `tools/build_tinyasr_android.sh` dan `.github/workflows/ci.yml`, sambil membiarkan flag `whisper.cpp` (`-DANDROID_ARM_NEON=FALSE`) tetap utuh.
