[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# AI Subtitle Testing Guide

Dokumen ini merangkum suite pengujian untuk fitur AI Subtitle (Whisper.cpp, TinyASR Lightweight, FFmpeg) dan pengecekan regresi downloader utama InstaFlow.

## Daftar Pengujian Otomatis

### 1. Android JVM Unit & Integration Tests (`android-app/app/src/test/kotlin/com/instaflow/hasyim56/subtitle/`)
- `SubtitleModelManagerTest`:
  - Unduhan streaming via `MockWebServer` + verifikasi SHA-256 + atomic move `.part -> .bin`.
  - Reuse file model valid tanpa HTTP request ulang.
  - Penolakan file corrupt / SHA-256 tidak cocok + pembersihan `.part`.
  - Deteksi file model termodifikasi di disk (`ModelState.CORRUPTED`).
  - Kegagalan awal bila storage kurang (`STORAGE_FULL`).
  - Pembatalan unduhan di tengah transfer dan penghapusan model.
  - Rekomendasi model berbasis RAM (`tiny` vs `base`).
- `PcmResamplerTest`:
  - Normalisasi PCM16LE ke Float32 `[-1.0, 1.0]`.
  - Downmix stereo ke mono dan resampling 48 kHz -> 16 kHz.
  - Edge cases buffer kosong / parameter tidak valid.
- `WhisperEngineAndManagerTest`:
  - Penolakan pipeline saat AI Subtitle `OFF`.
  - Penanganan model belum diunduh (`MODEL_NOT_READY`).
  - Alur `EN_TO_ID` lengkap (transkripsi + terjemahan + file `.srt`).
  - Alur `AUTO_DETECT` dengan low-confidence warning & `ORIGINAL_ONLY` `.vtt`.
  - Propagasi error `NO_AUDIO_TRACK` dan pembatalan kooperatif.
  - Upgrade otomatis model English-only ke multilingual saat mode butuh Indonesia/Auto.
- `TranslationEngineTest`:
  - Terjemahan segmen dengan timestamp & index persis sama.
  - Retry saat kegagalan sementara dan pelemparan `TranslationException` tanpa teks palsu.
- `SubtitleExporterTest`:
  - Format SRT (`HH:MM:SS,mmm`), WebVTT (`WEBVTT`, `HH:MM:SS.mmm`), UTF-8 karakter Indonesia/simbol, sanitasi timestamp terbalik/kosong, dan penamaan file aman.

- `FFmpegProcessorTest`:
  - Perintah Soft Subtitle (`mov_text`) & Hard Subtitle (`ass`), fallback `h264_mediacodec` → `libopenh264`, dan preflight storage.
- `SubtitleJobManagerTest`:
  - Pencegahan duplikasi job, kebijakan retry `ExistingWorkPolicy.REPLACE`, dan pembersihan state `activeSourceUris`.
- `TinyAsrBundleManagerTest`:
  - Manajemen manifest bundle TinyASR, integritas file, serta dukungan opsional `tinylid.bin`.
- `TinyAsrEngineAndParserTest`:
  - Parsing output segmen/timestamp TinyASR dan resolusi bahasa `id`/`en`/auto.
- `TinyAsrRegressionTest`:
  - Guarded error UX saat native library tidak tersedia serta kompatibilitas mundur terhadap Whisper.cpp.

### 2. Android Compose UI Tests (`android-app/app/src/androidTest/kotlin/com/instaflow/hasyim56/InstaFlowUiTest.kt`)
- Verifikasi switch AI Subtitle di `SettingsScreen` dan pergantian mode `EN_TO_ID` / `ID_TO_EN`.
- Verifikasi `DetailScreen` menyembunyikan card AI Subtitle saat fitur bernilai `OFF`.

### 3. TypeScript & Web Tests (`npm test` & `npm run lint`)
- `src/plugins/hasyim56Subtitle.test.ts`: default `enabled = false`, status model awal `NOT_DOWNLOADED`, penolakan `startTranscription` saat `OFF`, dan persistensi pengaturan.
- `src/plugins/tinyAsr.test.ts`: verifikasi kontrak model TinyASR, lisensi `Apache-2.0`, dan atribusi commit upstream pada [`THIRD_PARTY_LICENSES_TINYASR.md`](./THIRD_PARTY_LICENSES_TINYASR.md).
- Regresi `src/plugins/hasyim56YtDlp.test.ts`, `src/utils/instagramUrl.test.ts`, `tests/api.test.ts`, serta Python `test_hasyim56_ytdlp.py`.

### 4. TinyASR Rust Compatibility Tests
- `android-app/app/src/main/cpp/tinyasr/rust_compat_tests`: memverifikasi simbol C-API dan wrapper compatibility.

## Perintah Pengujian

```bash
# Web / Capacitor TypeScript lint, unit tests, & production build
npm run lint
npm test
npm run build

# Python embedded downloader unit tests
python3 -m unittest discover -s android-app/app/src/test/python -p "test_*.py" -v

# Android Kotlin + C++/JNI compile + unit tests + Android Lint (wajib TinyASR seperti CI)
cd android-app
./gradlew testDebugUnitTest lintDebug -PrequireTinyAsr=true --no-daemon

# Verifikasi APK termasuk libinstaflow_tinyasr.so & alignment 16 KB
cd ..
REQUIRE_SDK_TOOLS=1 REQUIRE_TINYASR_SO=1 \
  bash tools/verify_apk.sh android-app/app/build/outputs/apk/debug/app-debug.apk

# Opsional: uji crate kompatibilitas Rust TinyASR
cd android-app/app/src/main/cpp/tinyasr/rust_compat_tests && cargo test
```
