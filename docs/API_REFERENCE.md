[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# API & Environment Reference

Referensi lengkap endpoint HTTP pada **Express Bridge (`server.ts`, default `:3000`)**, **Instaloader Router (`/api/v1/instaloader`)**, dan **Go Companion Backend (`backend/`, default `:8080`)**, beserta kode error, skema payload, serta seluruh variabel lingkungan pada `.env.example`.

> **Catatan Runtime:** Aplikasi Android Native (`android-app/`) mengeksekusi ekstraksi, download, FFmpeg, dan AI Subtitle secara lokal/offline. Endpoint HTTP di bawah ini digunakan oleh **Web Companion UI**, pengujian integrasi, atau deployment self-hosted opsional.

---

## 1. Base URL, Header & Keamanan Umum

| Header | Arah | Keterangan |
| --- | --- | --- |
| `Content-Type: application/json` | Req/Res | Wajib untuk payload JSON (batas maksimum **64 KB**). |
| `X-Request-Id` | Res | ID pelacakan heksadesimal 12 karakter per request. |
| `X-Content-Type-Options: nosniff` | Res | Mencegah MIME sniffing. |
| `Referrer-Policy: no-referrer` | Res | Mencegah kebocoran URL/referrer. |
| `Cache-Control: no-store` | Res | Respons API dan unduhan file tidak disimpan cache perantara. |
| `Origin` | Req | Hanya origin yang terdaftar di `ALLOWED_ORIGINS` yang mendapat `Access-Control-Allow-Origin`. |

---

## 2. Express API Bridge (`server.ts`)

Default alamat: `http://localhost:3000`

### 2.1 Core Media, Download & History Endpoints

| Method | Path | Status Sukses | Deskripsi |
| --- | --- | --- | --- |
| `GET` | `/api/v1/health` | `200 OK` | Status layanan, kesiapan `ffmpeg`, status `oembedActive`, `activeJobs`, dan `maxJobs`. |
| `POST` | `/api/v1/media/inspect` | `200 OK` | Memvalidasi URL Instagram/YouTube dan mengembalikan metadata + daftar format (`MediaMetadata`). Memakai Meta oEmbed v21.0 jika `INSTAGRAM_OEMBED_TOKEN` diisi, fallback ke preview metadata publik bila tidak. |
| `POST` | `/api/v1/downloads` | `202 Accepted` | Memulai job download asinkron (`{ "url", "formatId" }`, default `formatId = "hd_1080p"`). Mengembalikan `DownloadJob` berstatus `QUEUED`. |
| `GET` | `/api/v1/downloads/:id` | `200 OK` | Mengambil status dan progres terkini untuk job tertentu. |
| `POST` | `/api/v1/downloads/:id/cancel` | `200 OK` | Membatalkan job aktif (mengembalikan status terkini bila sudah `COMPLETED`). |
| `POST` | `/api/v1/downloads/:id/retry` | `202 Accepted` | Mengulang job berstatus `FAILED` atau `CANCELLED` (inkremen `attempt`). |
| `GET` | `/api/v1/downloads/:id/file` | `200 OK` | Mengunduh file media hasil proses (`video/mp4` atau `audio/mp4`, header `Content-Disposition: attachment`). Hanya diizinkan jika file berada di dalam `TEMP_DIR`. |
| `GET` | `/api/v1/history` | `200 OK` | Daftar seluruh job dalam memori (`{ "items": [...], "total": N }`), urut terbaru. |
| `DELETE` | `/api/v1/history` | `200 OK` | Membatalkan semua job aktif, menghapus file temp terkait, dan mengosongkan riwayat (`{ "cleared": true }`). |
| `DELETE` | `/api/v1/history/:id` | `200 OK` | Membatalkan job (bila aktif), menghapus file temp terkait, dan menghapus entri (`{ "deleted": ":id" }`). |

### 2.2 GitHub Auto-Update Checker

| Method | Path | Query Params | Deskripsi |
| --- | --- | --- | --- |
| `GET` | `/api/v1/updates/check` | `force=1` atau `force=true` (opsional) | Memeriksa rilis terbaru di repositori GitHub proyek (`server/githubUpdateChecker.ts`) dengan cache ETag, penghormatan rate-limit, dan metadata dinamis repositori (`status`: `update_available` \| `up_to_date` \| `unavailable`). |

### 2.3 Instaloader Image & Carousel Router (`/api/v1/instaloader`)

Sumber: `server/instaloaderEngine.ts` (di-mount di `/api/v1/instaloader`).

| Method | Path | Deskripsi |
| --- | --- | --- |
| `GET` | `/api/v1/instaloader/status` | Memeriksa ketersediaan venv Python / binary `instaloader`. |
| `POST` | `/api/v1/instaloader/inspect` | Menginspeksi URL posting/carousel Instagram melalui `tools/instaloader_bridge.py`. |
| `POST` | `/api/v1/instaloader/downloads` | Memulai unduhan gambar/carousel ke `INSTALOADER_WORK_DIR` (dibatasi `INSTALOADER_MAX_ITEMS`, `1..100`). |
| `GET` | `/api/v1/instaloader/downloads/:id` | Mengambil status dan daftar file job Instaloader. |
| `POST` | `/api/v1/instaloader/downloads/:id/cancel` | Membatalkan job Instaloader aktif. |
| `POST` | `/api/v1/instaloader/downloads/:id/retry` | Mengulang job Instaloader yang gagal/dibatalkan. |
| `GET` | `/api/v1/instaloader/downloads/:id/files/:fileName` | Mengunduh salah satu aset file dalam job (terproteksi `basename`). |
| `GET` | `/api/v1/instaloader/history` | Daftar riwayat job Instaloader. |
| `DELETE` | `/api/v1/instaloader/history/:id` | Menghapus satu job Instaloader beserta artefak file-nya. |
| `DELETE` | `/api/v1/instaloader/history` | Mengosongkan seluruh riwayat Instaloader. |

---

## 3. Go Companion Backend (`backend/`)

Default alamat: `:8080` (dikonfigurasi via `GO_SERVER_ADDR`). Sumber: `backend/internal/handler/handlers.go`.

### 3.1 Endpoint Media, Download & Riwayat

| Method | Path | Status Sukses | Catatan Perbedaan dari Express |
| --- | --- | --- | --- |
| `GET` | `/api/v1/health` | `200 OK` | `service: "instaflow-go-backend"`, `oembedActive`, `ffmpegReady`, `activeJobs`, `maxJobs`. |
| `POST` | `/api/v1/media/inspect` | `200 OK` | Hanya memvalidasi URL Instagram (`validator.ParseAndValidateInstagramURL`). `DisallowUnknownFields()`. |
| `POST` | `/api/v1/downloads` | `202 Accepted` | Memakai semaphore worker pool (`MAX_CONCURRENT_DOWNLOADS`) dan `store.JobStore(200)`. |
| `GET` | `/api/v1/downloads/{id}` | `200 OK` | Mengambil detail job (`JobStatus`). |
| `POST` | `/api/v1/downloads/{id}/cancel` | `200 OK` | Membatalkan context job aktif. |
| `POST` | `/api/v1/downloads/{id}/retry` | `202 Accepted` | Mengulang job yang gagal/dibatalkan. |
| `GET` | `/api/v1/downloads/{id}/file` | `200 OK` | Streaming file terverifikasi `SafeTempPath`. |
| `GET` | `/api/v1/history` | `200 OK` | `{ "items": [...], "total": N }`. |
| `DELETE` | `/api/v1/history` | `200 OK` | `{ "cleared": true }`. |
| `DELETE` | `/api/v1/history/{id}` | `200 OK` | `{ "deleted": "{id}" }`. |

### 3.2 Endpoint Autentikasi Biometrik Challenge-Response

| Method | Path | Request Body | Response Body |
| --- | --- | --- | --- |
| `POST` | `/api/v1/auth/biometric/register` | `{ "deviceId", "publicKeySpkiB64" }` | `{ "deviceId", "registered", "algorithm", "registeredAt" }` |
| `POST` | `/api/v1/auth/biometric/challenge` | `{ "deviceId" }` | `{ "challengeId", "deviceId", "nonceB64", "expiresAt" }` |
| `POST` | `/api/v1/auth/biometric/verify` | `{ "deviceId", "challengeId", "signatureB64" }` | `{ "verified", "deviceId", "token", "tokenType", "expiresAt" }` |

Alur keamanan:
1. Perangkat mendaftarkan kunci publik SPKI (`register`).
2. Sebelum sesi sensitif, server menerbitkan nonce sekali pakai dengan TTL (`challenge`).
3. Perangkat menandatangani nonce menggunakan kunci privat yang dilindungi `BiometricPrompt` + Android Keystore lalu mengirim signature (`verify`).
4. Nonce kedaluwarsa atau replay ditolak dengan HTTP `409 Conflict` (`BIOMETRIC_CHALLENGE_ERROR`); tanda tangan salah ditolak `401 Unauthorized` (`BIOMETRIC_UNAUTHORIZED`).

---

## 4. Format & Kode Error Terstruktur

Seluruh respons gagal memakai format seragam:

```json
{
  "code": "INVALID_URL",
  "message": "Deskripsi error yang ramah pengguna",
  "requestId": "a1b2c3d4e5f6",
  "retryable": false
}
```

| Error Code | HTTP Umum | Retryable | Makna |
| --- | --- | --- | --- |
| `INVALID_URL` | `400` | `false` | URL kosong, bukan `https`, host tidak diizinkan, IP privat, atau `formatId` tidak didukung. |
| `BAD_REQUEST` | `400` | `false` | JSON tidak valid atau parameter biometrik tidak memenuhi syarat. |
| `BIOMETRIC_UNAUTHORIZED` | `401` | `false` | Perangkat tidak cocok dengan challenge atau signature tidak valid. |
| `ACCESS_DENIED` | `403` | `false` | Konten privat/dibatasi atau percobaan akses path di luar `TEMP_DIR`. |
| `NOT_FOUND` | `404` | `false` | Job download tidak ditemukan. |
| `MEDIA_UNAVAILABLE` | `404` / `409` | `false`/`true` | Media dihapus, tidak ditemukan, atau file belum siap (`409`). |
| `UNSUPPORTED_CONTENT` | `409` | `false` | Job tidak bisa di-retry karena statusnya bukan `FAILED`/`CANCELLED`. |
| `BIOMETRIC_CHALLENGE_ERROR` | `404` / `409` | `false`/`true` | Challenge tidak ditemukan (`404`), kedaluwarsa, atau dipakai ulang (`409`). |
| `RATE_LIMITED` | `429` | `true` | Melebihi batas `RATE_LIMIT_RPM` per IP atau upstream terbatas. |
| `STORAGE_FULL` | `500` | `false` | Ukuran hasil proses melebihi `MAX_MEDIA_SIZE_MB`. |
| `CONCURRENCY_LIMIT` | `503` | `true` | Slot `MAX_CONCURRENT_DOWNLOADS` sedang penuh. |
| `TIMEOUT` | `504` | `true` | Permintaan upstream melewati batas timeout. |
| `CANCELLED` | `499` | `true` | Permintaan atau job dibatalkan. |
| `INTERNAL_ERROR` | `500` | `true` | Kesalahan server/pemrosesan media yang tidak terduga. |

---

## 5. Referensi Variabel Lingkungan (`.env.example`)

Seluruh 20 variabel di `.env.example` bersifat opsional saat pengembangan lokal (kecuali bila mengaktifkan fitur spesifik seperti Meta oEmbed, TLS, atau Instaloader Bridge).

| Variabel | Default (Express / Go) | Validasi & Fungsi |
| --- | --- | --- |
| `ALLOWED_ORIGINS` | `http://localhost:3000` | Daftar origin CORS dipisahkan koma (tanpa wildcard). |
| `AUTH_TOKEN_SECRET` | `""` | Secret penandatangan token autentikasi biometrik pada Go backend (`backend/internal/auth`). |
| `DOWNLOAD_TIMEOUT_SEC` | `180` | Timeout pemrosesan unduhan/FFmpeg dalam detik. |
| `FFMPEG_BIN` | `ffmpeg` | Path atau nama binary `ffmpeg`. |
| `FFPROBE_BIN` | `ffprobe` | Path atau nama binary `ffprobe`. |
| `GO_SERVER_ADDR` | `:8080` | Alamat bind HTTP/HTTPS Go backend. |
| `INSTAGRAM_OEMBED_TOKEN` | `""` | Bearer token Meta Graph API v21.0 untuk endpoint `instagram_oembed` resmi. |
| `INSTALOADER_MAX_ITEMS` | `25` | Batas maksimum item per carousel/job Instaloader (di-clamp `1..100`). |
| `INSTALOADER_PYTHON` | auto-detect | Override path interpreter Python untuk `server/instaloaderEngine.ts`. |
| `INSTALOADER_SESSION_FILE` | `""` | Path opsional file sesi Instaloader (jangan pernah di-commit ke git!). |
| `INSTALOADER_SESSION_USER` | `""` | Username sesi opsional Instaloader untuk media yang memerlukannya. |
| `INSTALOADER_VENV_DIR` | `.venv-instaloader` | Lokasi virtualenv Python yang disiapkan oleh `tools/install_instaloader.sh`. |
| `INSTALOADER_WORK_DIR` | `/tmp/instaflow-instaloader` | Direktori kerja sementara hasil unduhan Instaloader Bridge. |
| `MAX_CONCURRENT_DOWNLOADS` | `4` | Slot paralel maksimum (valid: `1..32`). |
| `MAX_MEDIA_SIZE_MB` | `250` | Batas ukuran maksimum file output dalam MB (valid di Go: `1..2048`). |
| `RATE_LIMIT_RPM` | Express: `120` · Go: `60` | Batas request per menit per IP (Go wajib `> 0`; Express di-clamp `>= 5`). |
| `REQUEST_TIMEOUT_SEC` | `30` | Timeout request HTTP upstream dalam detik. |
| `TEMP_DIR` | Express: `/tmp/instaflow-media` · Go: `<os.TempDir()>/instaflow-media` | Direktori terisolasi tempat artefak sementara ditulis dan dibaca. |
| `TLS_CERT_FILE` | `""` | Path sertifikat TLS untuk mengaktifkan HTTPS (TLS 1.2+) pada Go backend. |
| `TLS_KEY_FILE` | `""` | Path private key TLS pasangan `TLS_CERT_FILE`. |

> **Variabel Ekstra:** `PORT` (default `3000`) didukung oleh `server.ts` untuk override port server Express.

---

## 6. Contoh Penggunaan (`curl`)

### Cek Kesehatan Server
```bash
curl -s http://localhost:3000/api/v1/health | jq
```

### Inspeksi URL Media
```bash
curl -s -X POST http://localhost:3000/api/v1/media/inspect \
  -H "Content-Type: application/json" \
  -d '{"url":"https://www.instagram.com/reel/CxExample123/"}' | jq
```

### Memulai, Memantau & Mengunduh Job
```bash
# 1. Mulai job
JOB_ID=$(curl -s -X POST http://localhost:3000/api/v1/downloads \
  -H "Content-Type: application/json" \
  -d '{"url":"https://www.instagram.com/reel/CxExample123/","formatId":"hd_1080p"}' | jq -r '.id')

# 2. Poll status
curl -s "http://localhost:3000/api/v1/downloads/${JOB_ID}" | jq

# 3. Unduh file setelah status == "COMPLETED"
curl -L -o output.mp4 "http://localhost:3000/api/v1/downloads/${JOB_ID}/file"
```

### Cek Pembaruan GitHub Releases (Bypass Cache)
```bash
curl -s "http://localhost:3000/api/v1/updates/check?force=1" | jq
```
