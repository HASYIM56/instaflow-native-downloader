[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# Subtitle Pipeline & Video Export

Pipeline AI Subtitle dijalankan di background oleh `SubtitleWorker` (`HiltWorker` WorkManager) melalui `SubtitleJobManager` dan `SubtitleManager`, terintegrasi dengan dual ASR engine (**`WhisperEngine`** dan **`TinyAsrEngine`**), `TranslationEngine`, dan `FFmpegProcessor`.

## 10 Tahap Pipeline (`SubtitlePipelineStage`)

1. `PREPARING_VIDEO`: Validasi status toggle `enabled`, resolusi `SubtitleSettings.effectiveModel()`, dan verifikasi kesiapan + SHA-256 model / bundle TinyASR di disk.
2. `EXTRACTING_AUDIO`: `AudioExtractor` membaca sumber (`content://` atau `file://`), mengekstrak trek audio via `MediaExtractor` + `MediaCodec` (atau FFmpeg resampling untuk TinyASR), lalu `PcmResampler` mengonversi menjadi Float32 PCM mono 16 kHz (batas aman 30 menit / 1.800 detik).
3. `LOADING_MODEL`: Memuat model GGML (`whisper_init_from_file_with_params`) atau bundle model TinyASR (`libinstaflow_tinyasr.so`) ke memori (progres indeterminate: `progressPercent = null`).
4. `DETECTING_LANGUAGE`: Khusus mode `auto`, mengekstrak probabilitas bahasa dengan `whisper_lang_auto_detect` atau model opsional `tinylid.bin` pada TinyASR.
5. `TRANSCRIBING`: Menjalankan inferensi (`whisper_full` atau TinyASR C-API) **satu kali per job** dengan `Channel(CONFLATED)` non-blocking untuk progres 0–100% serta `CancelToken` sinkron untuk pembatalan instan.
6. `TRANSLATING`: Jika mode membutuhkan terjemahan dan bahasa sumber != target, menerjemahkan segmen melalui `TranslationEngine` sembari mengirim event `translationProgress`.
7. `GENERATING_SUBTITLE`: `SubtitleFormatter` menormalkan timestamp (non-negatif, terurut, minimal durasi cue 100 ms), membersihkan spasi berlebih, membuat file sidecar UTF-8 `.srt` atau `.vtt`, serta menyiapkan file sementara `track.srt` / `burn.ass`.
8. `PROCESSING_VIDEO`: Jika `outputType` bukan `SUBTITLE_ONLY`, `FFmpegProcessor` memprobe stream via `FFprobeKit` lalu mengeksekusi **Soft Subtitle** (`mov_text` stream mux) atau **Hard Subtitle** (`ass` burn-in dengan `h264_mediacodec` dan fallback `libopenh264`).
9. `VALIDATING_OUTPUT`: Memverifikasi file MP4 hasil FFmpeg dengan `FFprobeKit` (ukuran > 0, stream video valid, durasi valid, dan trek audio terjaga jika video asli memiliki audio).
10. `SAVING_RESULT` → `COMPLETED`: Menyimpan file video MP4 baru dengan nama unik (`<judul>_sub_<lang>_<soft|hard>_<stamp>.mp4`) via `Hasyim56StorageManager` (`SAF` / `MediaStore`) tanpa pernah menimpa file asli, lalu membersihkan seluruh direktori sementara `cacheDir/instaflow_sub_work/<jobId>`.

## Pencegahan Duplikasi, Deadlock & Notifikasi

- `SubtitleJobManager.startSubtitleJob` menolak job ganda untuk `sourceUri` yang sama saat masih berjalan dan menjadwalkan WorkManager dengan `ExistingWorkPolicy.REPLACE` agar retry setelah gagal/batal selalu berjalan.
- `SubtitleWorker` melakukan throttling update Binder IPC (`setProgress` & `ForegroundInfo`) dan selalu melepas `activeSourceUris` pada blok `finally` / early-exit.
- `SubtitleWorker` menggunakan `ForegroundInfo` terpisah dari downloader utama agar progres tidak pernah tertukar.

