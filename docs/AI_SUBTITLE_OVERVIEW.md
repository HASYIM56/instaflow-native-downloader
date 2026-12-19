# AI Subtitle Overview (InstaFlow)

AI Subtitle adalah modul opsional dan terisolasi di InstaFlow untuk menghasilkan subtitle otomatis (`.srt` / `.vtt`) dari video/audio Instagram yang sudah diunduh menggunakan **whisper.cpp native (C++/JNI)** serta mesin terjemahan pluggable (**ML Kit On-Device Translation**).

## Prinsip Desain & Isolasi

- **Default OFF**: `SubtitleSettings.enabled` bernilai `false` secara default di DataStore (`UserPreferencesStore`), Compose UI, dan Capacitor Web fallback.
- **Zero Impact saat OFF**:
  - `MediaRepositoryImpl`, `MediaDownloadWorker`, `Hasyim56YtDlpPlugin`, `Hasyim56LocalMediaEngine`, `hasyim56_ytdlp/*`, `MediaStoreSaver`, dan skema Room `download_history` tidak diubah atau disentuh.
  - Saat `enabled = false`, card AI Subtitle di `DetailScreen` disembunyikan, model Whisper tidak dimuat, dan tidak ada unduhan model otomatis.
- **Tidak Mengubah Video Asli**: Hasil `.srt` / `.vtt` disimpan sebagai file terpisah di folder SAF pilihan user, `MediaStore.Downloads/InstaFlow/Subtitles`, atau direktori dokumen aplikasi.

## Komponen Utama

| Lapisan | File Utama | Tanggung Jawab |
| :--- | :--- | :--- |
| Native C++ / JNI | `android-app/app/src/main/cpp/CMakeLists.txt`, `whisper_jni.cpp` | Kompilasi statis `ggml-org/whisper.cpp` (`v1.9.6`) + bridge JNI thread-safe dengan cancel token |
| Kotlin JNI Wrapper | `subtitle/whisper/WhisperNativeBridge.kt`, `WhisperEngine.kt` | Pemuatan `.so` aman (`instaflow_whisper_v8fp16` → fallback `instaflow_whisper`), deteksi bahasa, segmentasi |
| Model On-Demand | `subtitle/model/ModelManager.kt`, `SubtitleModels.kt` | Unduhan HTTPS, validasi ukuran & SHA-256, atomic `.part -> .bin`, pengecekan storage, hapus model |
| Audio PCM | `subtitle/audio/AudioExtractor.kt`, `PcmResampler.kt` | Decode audio via `MediaExtractor` + `MediaCodec` ke 16 kHz Mono Float32 PCM |
| Terjemahan | `subtitle/translation/TranslationEngine.kt` | Interface pluggable `TranslationEngine` & implementasi `MlKitTranslationEngine` (`EN <-> ID`) |
| Ekspor Subtitle | `subtitle/export/SubtitleExporter.kt` | Formatter `.srt` / `.vtt` UTF-8 + penyimpanan SAF / MediaStore Downloads |
| Background Worker | `subtitle/SubtitleManager.kt`, `SubtitleWorker.kt`, `SubtitleJobManager.kt` | Orkestrasi 8 tahap, WorkManager `ExistingWorkPolicy.KEEP`, pencegahan duplikasi & pembatalan |
| Capacitor & UI | `Hasyim56SubtitlePlugin.kt`, `AiSubtitleSection.kt`, `src/plugins/hasyim56Subtitle.ts` | Sinkronisasi pengaturan, progres model & job, serta kontrol UI di Android & Web/Capacitor |
