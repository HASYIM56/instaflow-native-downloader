[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# Integrasi FFmpeg Android untuk AI Subtitle (Soft & Hard Subtitle)

Dokumen ini menjelaskan arsitektur, dependensi, konfigurasi ABI, lisensi, perintah pemrosesan, penanganan error, dan verifikasi integrasi **FFmpeg** setelah transkripsi `Whisper.cpp` dan terjemahan `TranslationEngine` selesai.

## 1. Sumber Library FFmpeg, Lisensi, ABI, dan Kompatibilitas

| Atribut | Nilai Terverifikasi |
| --- | --- |
| **Koordinat Maven** | `com.moizhassan.ffmpeg:ffmpeg-kit-16kb:6.1.1` (Maven Central) |
| **Dependensi Transitive** | `com.arthenica:smart-exception-java:0.2.1` |
| **Repositori Sumber** | `github.com/moizhassankh/ffmpeg-kit-android-16KB` (fork dari `arthenica/ffmpeg-kit`) |
| **Lisensi** | **LGPL-3.0** (`libopenh264` + `h264_mediacodec` + `aac` native; tanpa komponen GPL seperti `libx264`) |
| **ABI yang Didukung** | `arm64-v8a`, `armeabi-v7a`, `x86_64` (disaring via `ndk.abiFilters` pada `app/build.gradle.kts`) |
| **Android 15/16 16KB Page Size** | Seluruh `.so` terkompilasi dengan segment alignment `LOAD 0x4000` (16 KB) |
| **Filter & Codec Terverifikasi** | `subtitles`, `ass`, `libass`, `libfreetype`, `libfontconfig`, `libfribidi`, `mov_text`, `subrip`, `h264_mediacodec`, `libopenh264`, `aac` |

## 2. Arsitektur Pipeline End-to-End (Extend, Don't Replace)

Downloader Instagram, `Hasyim56YtDlpPlugin`, Chaquopy/yt-dlp, `ModelManager`, `WhisperEngine`, `TranslationEngine`, dan navigasi lama tetap dipertahankan tanpa perubahan perilaku saat AI Subtitle nonaktif. Modul **`FFmpegProcessor`** (`com.instaflow.hasyim56.subtitle.ffmpeg.FFmpegProcessor`) disuntikkan via Hilt (`AppModule`) ke `SubtitleManager`.

```
Source Video (file:// atau content:// read-only)
   ├── [1] PREPARING_VIDEO       : Verifikasi model Whisper & ruang penyimpanan
   ├── [2] EXTRACTING_AUDIO      : Ekstraksi audio PCM 16 kHz mono (MediaExtractor + MediaCodec)
   ├── [3] LOADING_MODEL         : Muat GGML via JNI
   ├── [4] DETECTING_LANGUAGE    : Auto-detect bahasa bila mode AUTO
   ├── [5] TRANSCRIBING          : Whisper.cpp native (dijalankan SEKALI per job)
   ├── [6] TRANSLATING           : ML Kit Offline EN ↔ ID sesuai mode bahasa
   ├── [7] GENERATING_SUBTITLE   : Format SRT/VTT + simpan sidecar subtitle, lalu buat burn.ass (HARD) / track.srt (SOFT)
   ├── [8] PROCESSING_VIDEO      : FFmpeg Soft Subtitle muxing atau Hard Subtitle burn-in
   ├── [9] VALIDATING_OUTPUT     : FFprobe validasi ukuran, stream video, durasi, & preservasi audio
   ├── [10] SAVING_RESULT        : Simpan MP4 baru via Hasyim56StorageManager / MediaStore dengan nama file unik
   └── COMPLETED / CANCELLED / FAILED (+ cleanup cacheDir/instaflow_sub_work/<jobId>)
```

## 3. Mode Output Subtitle (`SubtitleOutputType`)

Pengguna dapat memilih output melalui **Settings → AI Subtitle** atau langsung di kartu **AI Subtitle** pada **DetailScreen**:

1. **Hard Subtitle (`hard_subtitle`)** — Default
   - Membuat file sementara UTF-8 `.ass` (`SubtitleFormatter.toAss`) dengan `PlayResX`/`PlayResY` yang disesuaikan otomatis terhadap dimensi tampilan video (`VideoProbeInfo.displayWidth` × `displayHeight`), margin aman untuk Reels portrait (`9:16`) maupun video landscape (`16:9`), serta font bundling **`Plus Jakarta Sans`** (`res/font/plus_jakarta_sans_semibold.ttf`) via `FFmpegKitConfig.setFontconfigConfigurationPath` & `setFontDirectoryList`.
   - Menjaga karakter UTF-8 Bahasa Indonesia & Bahasa Inggris (tanda kutip, em-dash, diakritik, emoji) dengan escaping aman untuk libavfilter (`\`, `:`, `'`, `,`, `[`, `]`, `;`).
   - Strategi encoder berurutan:
     1. **Utama (Hardware)**: `h264_mediacodec` + `yuv420p` + `-c:a copy` (atau `-c:a aac -b:a 128k` jika audio bukan AAC; atau `-an` jika video tanpa audio) + `-movflags +faststart`.
     2. **Fallback Otomatis (Software LGPL)**: `libopenh264` jika perangkat/emulator menolak `h264_mediacodec`.
2. **Soft Subtitle (`soft_subtitle`)**
   - Melakukan remux lossless tanpa re-encode video (`-c:v copy`) dengan trek subtitle UTF-8 `-sub_charenc UTF-8 -f srt` yang dikodekan ke `-c:s mov_text` bertanda bahasa ISO 639-2 (`ind` atau `eng`) dan `-disposition:s:0 default`.
   - Bila kontainer/codec sumber tidak kompatibel dengan stream copy, otomatis melakukan fallback dengan `libopenh264` + `aac` + `mov_text`.
3. **File Subtitle Saja (`subtitle_only`)**
   - Mengekspor file `.srt` / `.vtt` terpisah tanpa memproses ulang video.

## 4. Perintah FFmpeg yang Dijalankan

Seluruh eksekusi menggunakan `FFmpegKit.executeWithArgumentsAsync(argsArray, ...)` (tanpa pemecahan string shell):

- **Soft Subtitle (dengan trek audio AAC)**:
  ```text
  -y -i <input_ro.mp4> -sub_charenc UTF-8 -f srt -i <track.srt> \
  -map 0:v:0 -map 0:a:0 -map 1:0 -c:v copy -c:a copy -c:s mov_text \
  -metadata:s:s:0 language=ind -disposition:s:0 default -movflags +faststart <out.mp4>
  ```
- **Hard Subtitle (dengan trek audio AAC)**:
  ```text
  -y -i <input_ro.mp4> -vf ass=<escaped_burn.ass> -map 0:v:0 -map 0:a:0 \
  -c:v h264_mediacodec -b:v <bitrate> -pix_fmt yuv420p -c:a copy -movflags +faststart <out.mp4>
  ```
- **Video Tanpa Trek Audio (`!probeInfo.hasAudio`)**:
  `-map 0:a:0` dihapus dan diganti `-an` agar pemrosesan FFmpeg tidak gagal pada stream map yang kosong.

## 5. Proteksi Integritas, Error Handling & Perbaikan Akar Masalah Macet/Berulang

1. **Perbaikan Job Berulang / Macet (`SubtitleJobManager` + `SubtitleWorker` + `WhisperEngine`)**:
   - Mengganti `ExistingWorkPolicy.KEEP` menjadi `ExistingWorkPolicy.REPLACE` di `SubtitleJobManager.startSubtitleJob` agar job baru untuk URI yang sama setelah kegagalan/pembatalan tidak tertolak diam-diam sementara UI tetap menunggu selamanya.
   - Menghilangkan panggilan `kotlinx.coroutines.runBlocking` di dalam JNI callback `WhisperProgressListener.onProgress`; diganti `Channel<Int>(Channel.CONFLATED)` non-blocking sehingga thread native `whisper_full` tidak pernah deadlock menunggu Binder/Room `WorkManager`.
   - Menambahkan throttling (`>= 350ms` atau delta `>= 3%` atau pergantian tahap) pada `SubtitleWorker.setProgress`/`setForeground`.
   - Menambahkan `cancelLock` pada `WhisperEngine.activeCancelTokenPtr` untuk mencegah race condition *use-after-free* pada `CancelToken*` saat pembatalan.
   - Memastikan `activeSourceUris` dibersihkan melalui `releaseSourceUri(...)` meskipun `SubtitleWorker.doWork()` berhenti dini sebelum `executeFromWorker`.
2. **Keamanan File Asli**:
   - `sourceUri` tidak pernah ditimpa. URI `file://` dibaca read-only sementara URI `content://` disalin sementara ke `cacheDir/instaflow_sub_work/<jobId>/input_source.mp4`.
   - Hasil akhir selalu disimpan dengan nama file baru unik (`<judul>_sub_<lang>_<hard|soft>_<stamp>.mp4`).
3. **Penyimpanan Penuh & Cleanup**:
   - Preflight `StatFs` sebelum FFmpeg (`STORAGE_FULL` bila ruang kosong < batas aman `max(24 MB, inputSize * multiplier)`), serta deteksi log `ENOSPC` / `No space left on device`.
   - Blok `finally` selalu menghapus folder kerja sementara `instaflow_sub_work/<jobId>` beserta file parsial jika dibatalkan atau gagal, dan memangkas folder sisa > 24 jam.
