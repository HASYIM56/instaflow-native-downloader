[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# Development, Testing & CI/CD Guide

Panduan lengkap untuk menyiapkan lingkungan lokal, membangun APK Android dengan seluruh engine native (`whisper.cpp`, `TinyASR`, Chaquopy, FFmpeg), menjalankan matriks pengujian lintas stack, memahami pipeline CI/CD GitHub Actions, serta aturan kontribusi.

---

## 1. Prasyarat Lingkungan

| Komponen | Versi Minimum / CI | Diperlukan Untuk |
| --- | --- | --- |
| **Node.js** | `22.x` | Web UI, Express bridge, Capacitor CLI, test TypeScript |
| **npm** | bawaan Node 22 | Manajemen paket (`npm ci` / `npm install`) |
| **Python** | `3.11+` | Unit test Python, tooling CI, Chaquopy/Instaloader bridge |
| **Go** | `1.26.0` | Companion backend (`backend/`) |
| **JDK** | Temurin `21` | Build Gradle Android (`JvmTarget.JVM_21`) |
| **Android SDK / NDK** | `compileSdk 36`, `build-tools 36.0.0`, `ndk 27.2.12479018`, `cmake 3.22.1` | Kompilasi Kotlin + C++/JNI (`whisper.cpp` & `tinyasr_jni.cpp`) |
| **Rust Toolchain** | `stable` + targets `aarch64-linux-android`, `thumbv7neon-linux-androideabi`, `x86_64-linux-android` | Kompilasi `libtinyasr.a` via `tools/build_tinyasr_android.sh` |
| **FFmpeg & FFprobe** | Sistem terbaru | Media processing Express/Go & pengujian FFmpeg |

---

## 2. Setup Lokal

### 2.1 Clone & Konfigurasi Environment
```bash
git clone https://github.com/HASYIM56/instaflow-native-downloader.git
cd instaflow-native-downloader
cp .env.example .env
```

Lihat daftar lengkap 20 variabel beserta default-nya di [`API_REFERENCE.md`](./API_REFERENCE.md#5-referensi-variabel-lingkungan-envexample).

### 2.2 Web UI + Express Bridge
```bash
npm ci                 # atau npm install bila lockfile belum ada
npm run dev            # menjalankan server.ts + vite.middlewares di http://localhost:3000
```

Opsional — menyiapkan virtualenv Python untuk `/api/v1/instaloader`:
```bash
bash tools/install_instaloader.sh
```

### 2.3 Go Companion Backend
```bash
cd backend
go mod verify
go run ./cmd/server    # default listen di :8080
```

Atau jalankan via Docker (`backend/Dockerfile`):
```bash
docker build -t instaflow-backend ./backend
docker run --rm -p 8080:8080 --env-file .env instaflow-backend
```

### 2.4 Android Native + Capacitor Offline Assets + Native Engines

1. **Sinkronkan aset Web ke Android:**
   ```bash
   npm run build
   npx cap copy android
   ```

2. **Pastikan source `whisper.cpp` v1.9.6 tersedia (pin commit `96ec4d9823e9d0211944172da35f9f29134af990`):**
   ```bash
   git clone --depth 1 --branch v1.9.6 https://github.com/ggml-org/whisper.cpp.git \
     android-app/app/src/main/cpp/whisper.cpp
   ```

3. **Bangun static library TinyASR (`libtinyasr.a`) untuk semua ABI target:**
   ```bash
   rustup target add aarch64-linux-android thumbv7neon-linux-androideabi x86_64-linux-android
   bash tools/build_tinyasr_android.sh
   ```
   > **Catatan ARMv7:** `armeabi-v7a` menggunakan target resmi Rust **`thumbv7neon-linux-androideabi`** (`+vfp3,+neon`), bukan `armv7-linux-androideabi` (`+vfp3d16`), karena source upstream `dkaraush/tinyasr` memuat inline assembly NEON/VFPv3-D32 (`d16–d27` / `q0–q15`). Target `whisper.cpp` tetap terpisah dengan `vfpv3-d16`.
   Skrip ini menghasilkan:
   - `android-app/app/src/main/cpp/tinyasr/prebuilt/arm64-v8a/libtinyasr.a`
   - `android-app/app/src/main/cpp/tinyasr/prebuilt/armeabi-v7a/libtinyasr.a`
   - `android-app/app/src/main/cpp/tinyasr/prebuilt/x86_64/libtinyasr.a`

   > **Penting:** Secara default CMake memperlakukan `libtinyasr.a` sebagai opsional agar developer tanpa Rust tetap bisa mengompilasi proyek. Gunakan `-PrequireTinyAsr=true` (seperti di CI) agar build gagal keras bila `libinstaflow_tinyasr.so` tidak ikut dikemas!

4. **Kompilasi & Uji Android:**
   ```bash
   cd android-app
   ./gradlew testDebugUnitTest lintDebug -PrequireTinyAsr=true --no-daemon --stacktrace
   ./gradlew assembleDebug -PrequireTinyAsr=true --no-daemon --stacktrace
   ```

5. **Verifikasi integritas APK hasil build (termasuk native `.so`, 16 KB alignment, dan Chaquopy):**
   ```bash
   cd ..
   # Untuk APK universal (semua ABI):
   REQUIRE_SDK_TOOLS=1 REQUIRE_TINYASR_SO=1 \
     bash tools/verify_apk.sh android-app/release-assets/instaflow_universal_release.apk

   # Untuk APK single-ABI (contoh arm64-v8a; x86 tidak didukung Chaquopy 17 / TinyASR):
   REQUIRE_SDK_TOOLS=1 REQUIRE_TINYASR_SO=1 EXPECTED_ABIS=arm64-v8a \
     bash tools/verify_apk.sh android-app/release-assets/instaflow_arm64_release.apk
   ```

---

## 3. Matriks Pengujian Lengkap

| Lapisan | Perintah | Cakupan Pengujian |
| --- | --- | --- |
| **TypeScript Typecheck** | `npm run lint` | `tsc --noEmit` seluruh file Web/Server/Test |
| **Node / TS Unit & API** | `npm test` | `instagramUrl`, `youtubeUrl`, `semver`, `hasyim56YtDlp`, `hasyim56Subtitle`, `tinyAsr`, `api`, `instaloader`, `updateChecker` (29 test) |
| **Web Production Build** | `npm run build` | Bundle Vite ke `dist/` |
| **Go Backend** | `cd backend && go vet ./... && go test -race -v ./...` | Validator SSRF, auth biometrik, media processor, HTTP handlers, race detector |
| **Python Android Bridge** | `python3 -m unittest discover -s android-app/app/src/test/python -p "test_*.py" -v` | `test_audit_regressions`, `test_hasyim56_facebook`, `test_hasyim56_instaloader`, `test_hasyim56_tiktok`, `test_hasyim56_ytdlp` |
| **Python Automation & Tools** | `python3 -m unittest discover -s tests -p "test_*.py" -v` | `test_ai_clear_export`, `test_dep_compatibility_audit`, `test_generate_gallery`, `test_update_download_badge` |
| **Shell Syntax & Dep Audit** | `bash -n tools/*.sh && bash tools/check_and_update_deps.sh check` | Validasi skrip shell, branding asset offline, & stabilitas version catalog |
| **Android JVM Unit & Lint** | `cd android-app && ./gradlew testDebugUnitTest lintDebug -PrequireTinyAsr=true` | Downloader IG/YT/TT/FB, Room, Biometric, Floating UI (6 test), AI Subtitle & TinyASR (10 test), Auto-Update (2 test), Compose Lint |
| **Android Instrumented UI** | `cd android-app && ./gradlew connectedDebugAndroidTest` | `DownloadHistoryDaoTest`, `FloatingCrossPlatformUiTest`, `FloatingPopupSettingsUiTest`, `FloatingUiCustomizationUiTest`, `InstaFlowUiTest` (butuh emulator/device) |
| **TinyASR Rust Compat** | `cd android-app/app/src/main/cpp/tinyasr/rust_compat_tests && cargo test` | Memverifikasi simbol dan API kompatibilitas C-wrapper TinyASR |

---

## 4. Aturan Toolchain & Upgrade Dependensi (`libs.versions.toml`)

Dependensi inti Android sengaja di-pin sebagai **satu jalur terkoordinasi** pada `android-app/gradle/libs.versions.toml`:

- `agp = "8.13.2"`, `kotlin = "2.0.21"`, `ksp = "2.0.21-1.0.28"`, `composeBom = "2024.11.00"`, `hilt = "2.55"`, `retrofit = "2.12.0"`, `room = "2.6.1"`, `okhttp = "4.12.1"`, `mockk = "1.13.17"`, `chaquopy = "17.2.0"`, `ffmpegKit16kb = "6.1.1"`, `mlkitTranslate = "17.0.3"`.
- **Jangan** menaikkan `agp` ke `9.x`, `hilt` ke `2.61+`, atau `composeBom` ke `2026+` secara terpisah — semuanya wajib dinaikkan bersamaan dalam PR khusus yang lolos CI penuh.
- `android-app/app/build.gradle.kts` memakai DSL Kotlin 2.0: `kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_21) } }` (bukan `kotlinOptions` lama).
- Audit kompatibilitas otomatis dijalankan oleh `tools/dep_compatibility_audit.py` dan `.github/workflows/deps-update.yml`.

---

## 5. Pipeline CI/CD (`.github/workflows/`)

| Workflow | Trigger | Fungsi Utama |
| --- | --- | --- |
| **`ci.yml`** (*InstaFlow CI/CD*) | `push` (`main`, tag `v*`), `pull_request` (`main`), `workflow_dispatch` | 3 job berurutan: `web-api` (Node 22 + FFmpeg + lint/test/build) & `go-backend` (Go 1.26 + race test + build) → `android-app` (JDK 21, SDK 36, NDK 27.2.12479018, Rust stable, cache `whisper.cpp` v1.9.6 & `libtinyasr.a`, Chaquopy/Python tests, `stageReleaseApk` untuk `arm64-v8a`, `armeabi-v7a`, `x86_64`, dan universal fallback, `verify_apk.sh` dengan `EXPECTED_ABIS`, `analyze_apk_size.py --compare`, publikasi 4 APK di GitHub Release, dan update `.github/badges/release-debug-apk.svg`). |
| **`deps-update.yml`** (*Automated Dependency Maintenance*) | Cron mingguan `0 3 * * 1`, `workflow_dispatch` | Audit ekosistem & EOL (`dep_compatibility_audit.py`), penerapan update kompatibel dengan gerbang test & rollback otomatis, PR otomatis via `peter-evans/create-pull-request`, serta verifikasi Android opsional. |
| **`update-download-badge.yml`** | Cron `0 */6 * * *`, `workflow_dispatch` | Menghitung total unduhan kumulatif APK ABI-split + legacy di seluruh rilis dan memperbarui `.github/badges/total-downloads.svg`. |
| **`update-screenshot-gallery.yml`** | `workflow_dispatch` | Memindai `docs/screenshots/` dan membangun ulang `docs/screenshots/README.md` via `docs/screenshots/generate_gallery.py`. |
| **`ai-cleared.yml`** | `workflow_dispatch` (opsional) | Menjalankan `tools/ai_clear_export.py` untuk mengemas ekspor bersih repositori ZIP (`instaflow-native-downloader-clean.zip`) dengan opsi `dry_run` dan `strict_verify`. |

---

## 6. Pemecahan Masalah Umum (Troubleshooting)

| Gejala | Penyebab Umum | Solusi |
| --- | --- | --- |
| `dlopen failed: library "libinstaflow_tinyasr.so" not found` | APK dibangun tanpa `libtinyasr.a` / tanpa `-PrequireTinyAsr=true`, atau ABI tidak cocok | Jalankan `bash tools/build_tinyasr_android.sh`, rebuild dengan `-PrequireTinyAsr=true`, dan verifikasi dengan `REQUIRE_TINYASR_SO=1 bash tools/verify_apk.sh <apk>`. Lihat [`AI_SUBTITLE_TROUBLESHOOTING.md`](./AI_SUBTITLE_TROUBLESHOOTING.md). |
| CMake gagal mencari `whisper.h` | Folder `android-app/app/src/main/cpp/whisper.cpp` belum di-clone | Clone tag `v1.9.6` (SHA `96ec4d9823e9d0211944172da35f9f29134af990`). |
| Error `kotlinOptions` saat sync Gradle | Plugin/snippet lama tidak kompatibel dengan Kotlin `2.0.21` | Gunakan blok `kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_21) } }`. |
| `/api/v1/instaloader/status` belum siap | Virtualenv `.venv-instaloader` belum dibuat | Jalankan `bash tools/install_instaloader.sh` lalu restart server Express. |
| Galeri `docs/screenshots/README.md` tidak berubah setelah tambah gambar | File di-generate otomatis oleh skrip Python | Jalankan `python3 docs/screenshots/generate_gallery.py` atau trigger workflow `update-screenshot-gallery.yml`. |
| Build gagal karena `verify_apk.sh` tidak menemukan SDK tools | `ANDROID_HOME` / `build-tools` belum terpasang di PATH | Ekspor `ANDROID_HOME` dan `build-tools/36.0.0` atau jalankan tanpa `REQUIRE_SDK_TOOLS=1` untuk cek dasar zip/SO. |

---

## 7. Panduan Kontribusi

1. **Branching:** Buat branch dari `main` (`feat/...`, `fix/...`, `docs/...`).
2. **Minimal Invasive Changes:** Hindari refactor besar di luar ruang lingkup tugas; jaga kompatibilitas mundur plugin Capacitor, skema Room, dan format URL.
3. **Verifikasi Lokal:** Jalankan test relevan dari matriks Bagian 3 sebelum membuka Pull Request (`npm run lint && npm test`, `go test -race`, Python `unittest`, dan Gradle bila menyentuh `android-app/`).
4. **Dokumentasi:** Perbarui `docs/` dan `README.md` bila menambah fitur, endpoint, variabel `.env`, atau test suite. Jangan mengedit `docs/screenshots/README.md` secara manual.
5. **Keamanan:** Jangan pernah meng-commit `.env`, file sesi Instaloader, keystore pribadi, atau token API.
