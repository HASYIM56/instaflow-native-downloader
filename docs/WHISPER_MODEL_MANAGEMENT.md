[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# Whisper Model Management (On-Demand)

Model Whisper **tidak pernah** dimasukkan ke Git atau dibundel di dalam APK/AAB InstaFlow. Model diunduh secara on-demand ke penyimpanan internal aplikasi (`filesDir/models/whisper/`) hanya setelah konfirmasi pengguna.

## Katalog Model & Checksum Terverifikasi

Sumber resmi: HuggingFace `ggerganov/whisper.cpp` (`https://huggingface.co/ggerganov/whisper.cpp/resolve/main/<fileName>`).

| ID Model | Nama File | Ukuran (Byte) | Dukungan Bahasa | SHA-256 |
| :--- | :--- | :--- | :--- | :--- |
| `tiny.en` | `ggml-tiny.en.bin` | `77,704,715` | English-only | `921e4cf8686fdd993dcd081a5da5b6c365bfde1162e72b08d75ac75289920b1f` |
| `base.en` | `ggml-base.en.bin` | `147,964,211` | English-only | `a03779c86df3323075f5e796cb2ce5029f00ec8869eee3fdfb897afe36c6d002` |
| `tiny` | `ggml-tiny.bin` | `77,691,713` | Multilingual | `be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21` |
| `base` | `ggml-base.bin` | `147,951,465` | Multilingual | `60ed5bc3dd14eea856493d334349b405782ddcaf0028d4b5df4088345fba2efe` |
| `small` | `ggml-small.bin` | `487,601,967` | Multilingual | `1be3a9b2063867b937e64e2ec7483364a79917e157fa98c5d94b5c1fffea987b` |

## Alur Unduhan & Keamanan (`ModelManager`)

1. **Reuse Check**: Jika file `.bin` sudah ada dengan ukuran dan SHA-256 yang valid, `ModelManager` langsung memakai ulang tanpa mengunduh ulang.
2. **Preflight Storage**: Memeriksa ruang kosong melalui `StatFs` (`ukuran model + 64 MB headroom`). Bila tidak cukup, gagal cepat dengan kode `STORAGE_FULL`.
3. **HTTPS Only & Atomic Write**: Unduhan ditulis ke `<file>.part` sembari menghitung SHA-256 streaming. Setelah selesai dan lolos verifikasi SHA-256 + byte length, file dipindahkan secara atomik ke `<file>.bin`.
4. **Penanganan Rusak / Batal**: Jika checksum gagal atau dibatalkan, `.part` dihapus bersih dan status diperbarui menjadi `ERROR` atau `NOT_DOWNLOADED` agar pengguna dapat mengunduh ulang atau menghapus model dari Settings.
5. **Kompatibilitas Mode Bahasa**: Jika pengguna memilih `ID_TO_EN` atau `AUTO_DETECT` sementara model yang dipilih adalah `.en` (English-only), `SubtitleSettings.effectiveModel()` otomatis memilih padanan multilingual (`tiny.en -> tiny`, `base.en -> base`).

## Model Engine Alternatif: TinyASR Lightweight

Untuk perangkat dengan RAM terbatas yang hanya membutuhkan bahasa Indonesia (`id`) atau Inggris (`en`), InstaFlow juga mendukung bundle on-demand **TinyASR Lightweight** (termasuk deteksi bahasa opsional via `tinylid.bin`) yang dikelola oleh `TinyAsrBundleManager` secara terpisah dari model Whisper. Detail atribusi lisensi (`Apache-2.0`) dan sumber upstream tersedia di [`THIRD_PARTY_LICENSES_TINYASR.md`](./THIRD_PARTY_LICENSES_TINYASR.md).
