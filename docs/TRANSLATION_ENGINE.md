[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# Translation Engine & Language Modes

InstaFlow memisahkan logika terjemahan di balik interface pluggable `TranslationEngine` (`subtitle/translation/TranslationEngine.kt`) agar mudah diganti atau diperluas di masa depan tanpa mengubah pipeline Whisper.

## Implementasi Saat Ini: `MlKitTranslationEngine`

- Dependency: `com.google.mlkit:translate:17.0.3`.
- Berjalan on-device secara lokal setelah paket bahasa (`en` / `id`) terunduh melalui `Translator.downloadModelIfNeeded(...)`.
- Setiap segmen diterjemahkan per cue dengan **retry otomatis** (`maxSegmentRetries = 2`) dan mempertahankan `index`, `startMs`, serta `endMs` asli secara persis.
- **Tanpa Terjemahan Palsu**: Bila paket bahasa gagal diunduh atau layanan gagal menerjemahkan, engine melempar `TranslationException` yang jelas kepada UI dan worker alih-alih mengembalikan teks bohong atau placeholder.

## 5 Mode Bahasa & Terjemahan

1. **Deteksi Bahasa Otomatis (`auto_detect`)**:
   - Whisper mendeteksi bahasa dari sampel audio 30 detik pertama menggunakan `whisper_pcm_to_mel` + `whisper_lang_auto_detect`.
   - Jika probabilitas `< 0.45`, sistem tetap menampilkan peringatan keyakinan rendah (*low-confidence warning*) dan menyarankan pemilihan bahasa manual.
   - Terjemahan hanya berjalan bila `translateOutputInAutoMode = true` dan bahasa terdeteksi berbeda dari bahasa target.
2. **Inggris ke Indonesia (`en_to_id`)**:
   - Whisper berjalan dengan bahasa sumber eksplisit `en` → diterjemahkan `en -> id`.
3. **Indonesia ke Inggris (`id_to_en`)**:
   - Whisper berjalan dengan bahasa sumber eksplisit `id` (membutuhkan model multilingual `tiny`/`base`/`small`) → diterjemahkan `id -> en`.
4. **Bahasa Asli / Tanpa Terjemahan (`original_only`)**:
   - Menghasilkan transkrip sesuai bahasa audio tanpa langkah terjemahan.
5. **Pengaturan Bahasa Manual (`manual`)**:
   - Pengguna menentukan `sourceLanguage` (`auto`, `id`, `en`) dan `targetLanguage` (`id`, `en`) secara bebas.
