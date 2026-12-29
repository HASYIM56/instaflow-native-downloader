[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# InstaFlow — Engineering Audit, Architecture & Operations Guide

> **Status:** Historical (Awal Proyek) · Untuk arsitektur, versi dependensi (`Go 1.26.0`, `AGP 8.13.2`, `Hilt 2.55`, `@capacitor/* 8.7.2`, dual ASR engine, dan 5 tema sinkron), serta struktur direktori terkini, gunakan [`ARCHITECTURE.md`](./ARCHITECTURE.md) dan [`PROJECT_STRUCTURE.md`](./PROJECT_STRUCTURE.md).

## 1. Repository & Attached Documentation Audit

### 1.1 Source Documents Audited
   - Specifies Android biometric authentication (`BiometricPrompt`, `AndroidKeystore`), Android local storage (`Room`, `SQLiteDatabase`), and optional Golang integration (`gomobile`, `database/sql`, `modernc.org/sqlite`, `mattn/go-sqlite3`).
   - Explicitly states: hardware fingerprint scanning is performed by Android `BiometricPrompt`, not by Golang directly.
   - Defines interactive user journeys: Home (URL input, Paste, Get Media Information, Metadata Preview card, Download Media), History (Recent Activity, Clear all), and Settings (Dark/Light toggle, Auto Preview, Haptic Feedback, About).
   - Contains explicit note: client-side URL parsing is UI demo mode; real metadata & download extraction must be served by a backend API.
   - Documents Capacitor 9, `yt-dlp` (Python), Android `WorkManager`, GitHub Actions CI/CD, and `FFmpeg`.
   - Defines the visual design system: **OBSIDIAN SAGE — Midnight Dark Green Edition** (`#080A09`, `#0C100D`, `#121713`, `#191F1A`, `#829B80`, `#A5B99A`, `#536B55`, `#253B2B`, `#E8EDE8`, `#9AA39B`, `#68716A`, `#29372C`), Screen Architecture (Splash/Onboarding, Home, Detail, Settings), Material 3 & Jetpack Compose `ObsidianSage` color object.

### 1.2 Conflicts & Environment Constraints (Transparent Disclosure)
| Conflict / Constraint | Resolution Implemented | Impact |
| :--- | :--- | :--- |
| **`tools_and_architecture_bc7a3801.md` mentions Capacitor 9 + Python `yt-dlp`**, while the system requirements mandate **Native Android Kotlin + Golang (Go) Backend**. | **Native Android Kotlin (`android-app/`) + Golang Backend (`backend/`)** is implemented as the primary production architecture (Jetpack Compose, Material 3, Room, DataStore, WorkManager, MediaStore, BiometricPrompt, Go `net/http` + FFmpeg). Capacitor 9 WebView bridge is omitted to avoid redundant hybrid overhead. | Pure native performance, lower memory footprint, direct `MediaStore` / `WorkManager` / `BiometricPrompt` integration. |
| **Prototype HTML uses `#c3a6ff` lavender accents**, while `ui_ux_design_theme_98995936.md` specifies **Obsidian Sage (`#080A09` / `#829B80`)**. | All UI layers (Native Android Compose & Web Preview) adopt **Obsidian Sage** tokens with Light/Dark theme toggle parity. | Unified, production-grade visual identity across Android and Web. |
| **Instagram Platform Access & `yt-dlp` Availability**: `yt-dlp` is not installed in the container, and private Instagram media requires authorized Meta Graph/oEmbed tokens. | Backend supports **official Meta Instagram oEmbed Graph API** (`INSTAGRAM_OEMBED_TOKEN`) over TLS 1.2+, plus a documented `public_url_preview` + real **FFmpeg** media pipeline for public/verification workflows without bypassing auth or scraping private accounts. | Full compliance with platform rules; live author/thumbnail hydration activates automatically when `INSTAGRAM_OEMBED_TOKEN` is configured. |
| **Container Toolchain Scope**: Container has Node.js 22, FFmpeg 4.4.2, Python 3.11, and Playwright Chromium; **`go`, Java/Android SDK, and `gradle` are not installed in this runtime**. | Express + Vite full-stack server (`server.ts` + `src/`) implements the exact 1:1 Go API contract with real FFmpeg binary execution so the entire stack is live and verified on port 3000; Go & Android projects are complete and wired in `.github/workflows/ci.yml` for Go 1.23 & Android Gradle runners. | Web API, FFmpeg export, security, and UI tests are executed locally; Go/Android compilation requires a Go 1.23+ & JDK 17 / Android SDK host or GitHub Actions runner. |

---

## 2. Architecture & Directory Map

```text
├── android-app/                     # Native Android Kotlin (Jetpack Compose + Material 3)
│   ├── gradle/libs.versions.toml    # Version catalog (AGP 8.7.3, Kotlin 2.0.21, Hilt 2.52, Room 2.6.1, Work 2.10.0)
│   └── app/src/
│       ├── main/kotlin/com/instaflow/hasyim56/
│       │   ├── domain/              # MediaModels, InstagramUrlValidator, MediaRepository
│       │   ├── core/network/        # Retrofit + OkHttp + Kotlinx Serialization (InstaFlowApi)
│       │   ├── core/database/       # Room (InstaFlowDatabase, DownloadHistoryDao)
│       │   ├── core/datastore/      # Jetpack DataStore (UserPreferencesStore)
│       │   ├── core/security/       # BiometricPrompt + AndroidKeystore (BiometricAuthManager)
│       │   ├── core/media/          # Scoped Storage MediaStoreSaver (IS_PENDING atomic writes)
│       │   ├── core/worker/         # WorkManager CoroutineWorker + ForegroundInfo notifications
│       │   ├── data/repository/     # MediaRepositoryImpl
│       │   ├── di/                  # Hilt modules
│       │   └── ui/                  # Obsidian Sage Theme, MainViewModel, Compose Screens
│       ├── test/                    # JUnit4 + MockWebServer + MockK unit tests
│       └── androidTest/             # Room DAO & Compose UI instrumentation tests
├── backend/                         # Golang 1.23 Production Backend
│   ├── go.mod                       # Zero third-party dependencies (Go stdlib only)
│   ├── Dockerfile                   # Multi-stage Alpine + FFmpeg container
│   ├── cmd/server/main.go           # TLS 1.2+, graceful SIGINT/SIGTERM shutdown
│   └── internal/
│       ├── config/                  # Validated env config
│       ├── domain/                  # Typed DTOs & standardized ErrorCode enum
│       ├── validator/               # Strict Instagram URL & SSRF guard (+ unit tests)
│       ├── media/                   # FFmpeg / FFprobe exec.CommandContext wrapper
│       ├── store/                   # Thread-safe JobStore + cancellation registry
│       ├── service/                 # InstagramResolver + DownloadManager (semaphore, retry, cancel)
│       ├── middleware/              # slog structured logging, RPM rate limiter, CORS, panic recovery
│       └── handler/                 # HTTP REST handlers (+ API/security integration tests)
├── server.ts                        # Express + Vite runtime server (port 3000) mirroring Go API contract + FFmpeg
├── src/                             # Obsidian Sage Web App (React 19 + Tailwind CSS v4)
├── tests/api.test.ts                # API, FFmpeg, cancellation/retry, & security tests
└── .github/workflows/ci.yml         # Automated Go + Android CI/CD pipeline
```

---

## 3. Typed API Contract (Android ↔ Go Backend)

| Endpoint | Method | Request Body | Success Response | Error Codes |
| :--- | :--- | :--- | :--- | :--- |
| `/api/v1/health` | `GET` | — | `200` `HealthResponse` | `429 RATE_LIMITED` |
| `/api/v1/media/inspect` | `POST` | `{"url": "..."}` | `200` `MediaMetadata` | `400 INVALID_URL`, `403 ACCESS_DENIED`, `404 MEDIA_UNAVAILABLE`, `504 TIMEOUT` |
| `/api/v1/downloads` | `POST` | `{"url": "...", "formatId": "hd_1080p"}` | `202` `DownloadJob` | `400 INVALID_URL`, `503 CONCURRENCY_LIMIT` |
| `/api/v1/downloads/{id}` | `GET` | — | `200` `DownloadJob` | `404 NOT_FOUND` |
| `/api/v1/downloads/{id}/cancel` | `POST` | — | `200` `DownloadJob` (`CANCELLED`) | `404 NOT_FOUND` |
| `/api/v1/downloads/{id}/retry` | `POST` | — | `202` `DownloadJob` (`attempt + 1`) | `404 NOT_FOUND`, `409 UNSUPPORTED_CONTENT` |
| `/api/v1/downloads/{id}/file` | `GET` | — | `200` binary stream (`video/mp4` / `audio/mp4`) | `403 ACCESS_DENIED`, `409 MEDIA_UNAVAILABLE` |
| `/api/v1/history` | `GET` / `DELETE` | — | `200` `{items, total}` / `{cleared: true}` | `429 RATE_LIMITED` |
| `/api/v1/history/{id}` | `DELETE` | — | `200` `{deleted: id}` | `404 NOT_FOUND` |

---

## 4. Security Controls & Verification

1. **URL & SSRF Validation**: Enforces `https://` scheme, allowlisted Instagram hosts (`instagram.com`, `www.instagram.com`, `m.instagram.com`, `instagr.am`, `www.instagr.am`), blocks embedded credentials, non-443 ports, IP literals (`127.0.0.1`, `10.0.0.0/8`, `169.254.169.254`, `192.168.0.0/16`), and `..` path traversal.
2. **File Path Confinement**: Media artifacts in `TEMP_DIR` are validated with `filepath.Clean` / `path.resolve` + trailing separator prefix checks (`resolved.startsWith(tempDir + path.sep)`).
3. **Command Execution Safety**: `ffmpeg` / `ffprobe` run via `exec.CommandContext` / `execFile` with explicit argument arrays and strict timeouts (never shell string interpolation).
4. **Rate Limiting & Concurrency Bounds**: Token-bucket RPM limiter (`RATE_LIMIT_RPM`) and bounded download worker semaphore (`MAX_CONCURRENT_DOWNLOADS`).
5. **Android Device Security**: `network_security_config.xml` disables cleartext traffic in release builds; `BiometricPrompt` + `AndroidKeyStore` AES-GCM vault key protects optional app lock; `MediaStore` uses `IS_PENDING=1` scoped storage writes.

---

## 5. Run, Deployment & Rollback Guide

### 5.1 Running Locally
- **Web App & API Server (Port 3000)**:
  ```bash
  npm install
  npm run dev        # starts Express + Vite on http://localhost:3000
  npm test           # runs unit, API, FFmpeg, and security test suite
  npm run build      # builds dist/
  npm run start      # runs production Node server
  ```
- **Golang Backend (Go 1.23+ & FFmpeg required)**:
  ```bash
  cd backend
  go test -race -v ./...
  go run ./cmd/server
  ```
- **Native Android Kotlin (JDK 17 & Android SDK 35 required)**:
  ```bash
  cd android-app
  ./gradlew testDebugUnitTest lintDebug assembleDebug
  ```

### 5.2 Deployment & Rollback
- **Backend**: Build immutable Docker image via `backend/Dockerfile` tagged by Git SHA (`instaflow-backend:<sha>`). Rollback by redeploying the previous known-good image tag and draining active jobs via `SIGTERM` graceful shutdown (15s drain window).
- **Android**: Release AAB/APK signed via CI secrets (`assembleRelease` with R8/ProGuard enabled). Rollback via Google Play staged rollout halt or previous version code promotion.
