[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# AI Subtitle Overview (InstaFlow)

AI Subtitle adalah modul opsional dan terisolasi di InstaFlow untuk menghasilkan subtitle otomatis (`.srt` / `.vtt`) serta ekspor video Soft/Hard Subtitle dari media yang sudah diunduh menggunakan dua engine ASR lokal offline — **whisper.cpp (`v1.9.6`)** dan **TinyASR Lightweight (`Apache-2.0`)** — serta mesin terjemahan pluggable (**ML Kit On-Device Translation `17.0.3`**).

## Prinsip Desain & Isolasi

- **Default OFF**: `SubtitleSettings.enabled` bernilai `false` secara default di DataStore (`UserPreferencesStore`), Compose UI, dan Capacitor Web fallback.
- **Zero Impact saat OFF**:
  - `MediaRepositoryImpl`, `MediaDownloadWorker`, `Hasyim56YtDlpPlugin`, `Hasyim56LocalMediaEngine`, `hasyim56_ytdlp/*`, `MediaStoreSaver`, dan skema Room `download_history` tidak diubah atau disentuh.
  - Saat `enabled = false`, card AI Subtitle di `DetailScreen` disembunyikan, model Whisper tidak dimuat, dan tidak ada unduhan model otomatis.
- **Tidak Mengubah Video Asli**: Hasil `.srt` / `.vtt` disimpan sebagai file terpisah di folder SAF pilihan user, `MediaStore.Downloads/InstaFlow/Subtitles`, atau direktori dokumen aplikasi.

## Komponen Utama

| Lapisan | File Utama | Tanggung Jawab |
| :--- | :--- | :--- |
| Native C++ / JNI (Whisper) | `android-app/app/src/main/cpp/CMakeLists.txt`, `whisper_jni.cpp` | Kompilasi statis `ggml-org/whisper.cpp` (`v1.9.6`) + bridge JNI thread-safe dengan cancel token (`libinstaflow_whisper*.so`) |
| Native Rust / JNI (TinyASR) | `android-app/app/src/main/cpp/tinyasr_jni.cpp`, `tools/build_tinyasr_android.sh` | Kompilasi static `libtinyasr.a` + wrapper C++/JNI menjadi `libinstaflow_tinyasr.so` (`REQUIRE_TINYASR=ON` di CI) |
| Kotlin Engine Wrapper | `subtitle/whisper/WhisperNativeBridge.kt`, `WhisperEngine.kt`, `subtitle/tinyasr/*` | Pemuatan `.so` aman (`instaflow_whisper_v8fp16` → fallback `instaflow_whisper`; `instaflow_tinyasr`), deteksi bahasa, segmentasi |
| Model On-Demand | `subtitle/model/ModelManager.kt`, `SubtitleModels.kt` | Unduhan HTTPS, validasi ukuran & SHA-256, atomic `.part -> .bin`, bundle TinyASR (+ `tinylid.bin` opsional), hapus model |
| Audio PCM & FFmpeg | `subtitle/audio/AudioExtractor.kt`, `PcmResampler.kt`, `subtitle/ffmpeg/FFmpegProcessor.kt` | Decode audio ke 16 kHz Mono Float32 PCM serta Soft (`mov_text`) / Hard (`ass`) burn-in via `ffmpeg-kit-16kb 6.1.1` |
| Terjemahan | `subtitle/translation/TranslationEngine.kt` | Interface pluggable `TranslationEngine` & implementasi `MlKitTranslationEngine` (`EN <-> ID`) |
| Ekspor Subtitle | `subtitle/export/SubtitleExporter.kt` | Formatter `.srt` / `.vtt` UTF-8 + penyimpanan SAF / MediaStore Downloads |
| Background Worker | `subtitle/SubtitleManager.kt`, `SubtitleWorker.kt`, `SubtitleJobManager.kt` | Orkestrasi **10 tahap aktif** (`SubtitlePipelineStage`), WorkManager `ExistingWorkPolicy.REPLACE`, pencegahan duplikasi & pembatalan |
| Capacitor & UI | `Hasyim56SubtitlePlugin.kt`, `AiSubtitleSection.kt`, `src/plugins/hasyim56Subtitle.ts` | Sinkronisasi pengaturan, progres model & job, serta kontrol UI di Android & Web/Capacitor |

> **Lisensi Pihak Ketiga TinyASR:** Lihat [`THIRD_PARTY_LICENSES_TINYASR.md`](./THIRD_PARTY_LICENSES_TINYASR.md).
