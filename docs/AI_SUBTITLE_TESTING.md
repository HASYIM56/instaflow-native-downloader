# AI Subtitle Testing Guide

Dokumen ini merangkum suite pengujian untuk fitur AI Subtitle dan pengecekan regresi downloader utama InstaFlow.

## Daftar Pengujian Otomatis

### 1. Android JVM Unit & Integration Tests (`android-app/app/src/test/kotlin/com/instaflow/app/subtitle/`)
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

### 2. Android Compose UI Tests (`android-app/app/src/androidTest/kotlin/com/instaflow/app/InstaFlowUiTest.kt`)
- Verifikasi switch AI Subtitle di `SettingsScreen` dan pergantian mode `EN_TO_ID` / `ID_TO_EN`.
- Verifikasi `DetailScreen` menyembunyikan card AI Subtitle saat fitur bernilai `OFF`.

### 3. TypeScript & Web Tests (`npm test` & `npm run lint`)
- `src/plugins/hasyim56Subtitle.test.ts`: default `enabled = false`, status model awal `NOT_DOWNLOADED`, penolakan `startTranscription` saat `OFF`, dan persistensi pengaturan.
- Regresi `src/plugins/hasyim56YtDlp.test.ts`, `src/utils/instagramUrl.test.ts`, `tests/api.test.ts`, serta Python `test_hasyim56_ytdlp.py`.

## Perintah Pengujian

```bash
# Web / Capacitor TypeScript lint, unit tests, & production build
npm run lint
npm test
npm run build

# Python embedded downloader unit tests
python3 -m unittest discover -s android-app/app/src/test/python -p "test_*.py" -v

# Android Kotlin + C++/JNI compile + unit tests + Android Lint
cd android-app
./gradlew testDebugUnitTest lintDebug --no-daemon
```
