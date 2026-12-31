[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# Sistem Deteksi Pembaruan Otomatis Berbasis GitHub

Dokumen ini menjelaskan arsitektur, file yang dimodifikasi/ditambahkan, mekanisme deteksi repositori dinamis, alur pemeriksaan versi SemVer, kebijakan caching/rate-limit, serta integrasi workflow GitHub Actions pada aplikasi **InstaFlow**.

## 1. Mekanisme Deteksi Repositori Dinamis (Tanpa Hardcode)

Baik build **Android Native (Gradle)** maupun **server Express** mendeteksi metadata repositori secara otomatis mengikuti urutan prioritas berikut:

1. **Gradle property / Environment variable**
   - Android: `-PgithubRepo=owner/repo` atau env `GITHUB_REPOSITORY`
   - Web/Server: env `GITHUB_REPOSITORY` atau `APP_GITHUB_REPO`
2. **Git remote origin** (`git remote get-url origin`, mendukung format HTTPS & SSH)
3. **Konfigurasi `package.json`** (field `"repository"` berupa string atau `{ "url": "..." }`)
4. **Fallback dokumen & workflow** (menganalisis pola URL `https://github.com/<owner>/<repo>/releases` pada `README.md` dan `.github/workflows/*.yml`, memilih kandidat paling sering muncul)

Informasi yang dikelola secara terpusat:
- `owner` (`GITHUB_REPO_OWNER`)
- `repoName` (`GITHUB_REPO_NAME`)
- `fullName` (`owner/repo`)
- `repoUrl` (`GITHUB_REPO_URL`)
- `buildConfigPath` (`BUILD_CONFIG_PATH` — path relatif file build, mis. `android-app/app/build.gradle.kts`)
- `workflowDir` (`WORKFLOW_DIR` — path relatif direktori workflow, mis. `.github/workflows`)
- `currentVersionName` / `currentVersionCode` (otomatis dari `BuildConfig` / `build.gradle.kts`)
- `allowPrerelease` (`ALLOW_PRERELEASE_UPDATES`, default `true` sesuai schema HTML agar tag CI `vX.Y.Z-build.<N>` terdeteksi; dapat di-override ke `false` untuk jalur stabil murni)

## 2. Alur Pemeriksaan Versi & Perbandingan SemVer 2.0.0

1. Pemeriksaan berjalan **asynchronous di latar belakang** (setelah onboarding selesai) sehingga tidak memblokir startup, splash screen, maupun aktivitas pengguna.
2. **Caching & Penghematan Kuota API**:
   - Interval cache default **6 jam** (disimpan di `SharedPreferences` terpisah `instaflow_update_cache` pada Android, dan memori pada server).
   - Menggunakan header `If-None-Match` (ETag) agar respons **HTTP 304 Not Modified** memperbarui timestamp tanpa menghabiskan kuota GitHub API.
   - Timeout ketat (connect 8s, read 10s, call 15s pada Android; 10s pada server).
3. **Rate-Limit Backoff**:
   - Menangani HTTP `429` dan `403` dengan `X-RateLimit-Remaining: 0`, menghormati `Retry-After` / `X-RateLimit-Reset` (dibatasi maksimal 1 jam), serta fallback ke cache valid apabila tersedia.
4. **Strategi Fallback Endpoint**:
   - Utama: `GET /repos/{owner}/{repo}/releases/latest`
   - Fallback 1: Jika `404` atau rilis latest tidak memenuhi filter → memindai `GET /repos/{owner}/{repo}/releases?per_page=100` (maks 10 halaman dengan guard `visitedUrls`) dan memilih rilis SemVer non-draft tertinggi yang sesuai. Helper `fetchAllReleases()` juga tersedia untuk kebutuhan riwayat/daftar rilis lengkap.
   - Fallback 2: Jika tidak ada rilis valid → memindai `GET /repos/{owner}/{repo}/tags?per_page=30` dan membangun tautan halaman tag `{repoUrl}/releases/tag/{tag}`.
5. **Perbandingan SemVer 2.0.0 & `build.<N>` vs `versionCode`**:
   - Normalisasi tag (`v1.2.3`, `V1.2.3`, `1.2.3`, `v1.2` → `1.2.0`).
   - Perbandingan angka murni (`1.10.0 > 1.2.0`), bukan alfabet atau tanggal publikasi.
   - Ketika `allowPrerelease = true` dan tag remote memakai pola CI `-build.<N>` dengan `major.minor.patch` yang sama sementara versi lokal tidak memuat `-build.<N>`, perbandingan menggunakan `remote.buildNumber` terhadap `currentVersionCode`.
   - Metadata cache menyimpan `checkedVersionName` dan `checkedVersionCode` agar pembaruan build number pada `versionName` yang sama langsung menginvalidasi cache lama.
   - Prerelease (`1.0.0-build.42 < 1.0.0`, `1.0.0-build.10 > 1.0.0-build.2`) tetap ditangani sesuai SemVer 2.0.0 saat `allowPrerelease = false`.
   - Error diklasifikasikan secara presisi melalui `UpdateErrorKind` (`REPO_UNCONFIGURED`, `NO_INTERNET`, `TIMEOUT`, `SSL_ERROR`, `RATE_LIMITED`, `HTTP_ERROR`, `INVALID_RESPONSE`, `PARSE_ERROR`, `PRERELEASE_ONLY`, `UNKNOWN`) tanpa menelan `CancellationException`.
6. **Penyaringan Aset ABI-Aware & Ringkasan**:
   - Aset disaring berdasarkan platform aplikasi (`.apk` untuk Android) dengan helper `selectApkForAbis(Build.SUPPORTED_ABIS)` yang memprioritaskan APK sesuai CPU perangkat (`instaflow_arm64_release.apk`, `instaflow_arm32_release.apk`, `instaflow_x86_64_release.apk`) lalu fallback ke `instaflow_universal_release.apk`, `instaflow_release.apk`, `debug.apk`, dan `.apk` pertama.
   - Deskripsi rilis markdown dibersihkan dari badge, heading, komentar HTML, dan hash SHA-256 menjadi ringkasan singkat yang nyaman dibaca.

## 3. Antarmuka Notifikasi Pembaruan (Banner)

- Hanya tampil apabila **versi remote strictly lebih tinggi** dari versi lokal, metadata valid, dan tag tersebut belum pernah ditutup (`dismissedTag`).
- Teks utama: **`Versi update baru tersedia: vX.X.X`**
- Menyertakan judul rilis, nama/ukuran aset APK (jika ada), ringkasan deskripsi rilis, tanggal publikasi, tombol **`Lihat Pembaruan`** (membuka halaman rilis GitHub), dan tombol tutup (menyembunyikan notifikasi untuk tag tersebut tanpa duplikasi).
- Menyesuaikan seluruh 5 tema InstaFlow: Pitch Black, Soft Charcoal, Minimal White, Dark Silver, dan Veloris Obsidian Gold.
- Tombol **Check Version** pada layar **Settings → App Information & Check Version** kini memicu pemeriksaan nyata (`force = true`).

## 4. Integrasi GitHub Actions

Pada `.github/workflows/ci.yml`, job `android-app` meneruskan:
- `-PgithubRepo="${{ github.repository }}"`
- `-PallowPrereleaseUpdates="${{ vars.ALLOW_PRERELEASE_UPDATES || 'true' }}"`

ke langkah `testDebugUnitTest lintDebug` serta `stageReleaseApk` (4 APK ABI-split + universal fallback) agar identitas repositori selalu tertanam akurat di `BuildConfig` bahkan pada shallow/detached checkout.

## 5. Daftar File yang Ditambahkan / Dimodifikasi

### Android Native (`android-app/`)
- Ditambahkan: `app/src/main/kotlin/com/instaflow/hasyim56/core/update/SemanticVersion.kt`
- Ditambahkan: `app/src/main/kotlin/com/instaflow/hasyim56/core/update/AppRepositoryMetadata.kt`
- Ditambahkan: `app/src/main/kotlin/com/instaflow/hasyim56/core/update/UpdateModels.kt`
- Ditambahkan: `app/src/main/kotlin/com/instaflow/hasyim56/core/update/UpdateCacheStore.kt`
- Ditambahkan: `app/src/main/kotlin/com/instaflow/hasyim56/core/update/GitHubUpdateChecker.kt`
- Ditambahkan: `app/src/main/kotlin/com/instaflow/hasyim56/ui/components/UpdateBanner.kt`
- Ditambahkan: `app/src/test/kotlin/com/instaflow/hasyim56/update/SemanticVersionTest.kt`
- Ditambahkan: `app/src/test/kotlin/com/instaflow/hasyim56/update/GitHubUpdateCheckerTest.kt`
- Dimodifikasi: `app/build.gradle.kts`, `app/proguard-rules.pro`, `app/src/main/res/values/strings.xml`, `di/AppModule.kt`, `ui/state/MainViewModel.kt`, `ui/screens/SettingsScreen.kt`, `MainActivity.kt`

### Web / Server Workbench
- Ditambahkan: `src/utils/semver.ts`, `src/utils/semver.test.ts`, `server/repoMetadata.ts`, `server/githubUpdateChecker.ts`, `src/components/UpdateBanner.tsx`, `tests/updateChecker.test.ts`
- Dimodifikasi: `server.ts`, `src/App.tsx`, `src/components/SettingsView.tsx`, `package.json`

### Workflow & Dokumentasi
- Dimodifikasi: `.github/workflows/ci.yml`
- Ditambahkan: `docs/GITHUB_AUTO_UPDATE.md`
