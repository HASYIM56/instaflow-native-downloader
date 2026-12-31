<div align="center">

<img src="./assets/instaflow-banner.svg" alt="InstaFlow — Multi-Platform Native Media Downloader & Local AI Subtitle Engine" width="100%" />

<h3>Multi-platform media downloader with native Android Jetpack Compose, embedded Chaquopy Python engines, local Whisper.cpp &amp; TinyASR AI subtitles, Go backend, and Capacitor web workbench.</h3>

<!-- Release & Distribution -->
<p>
  <a href="https://github.com/HASYIM56/instaflow-native-downloader/releases/latest/download/instaflow_universal_release.apk">
    <img src=".github/badges/release-debug-apk.svg" alt="Latest Release APKs" height="24" />
  </a>
  <a href="https://github.com/HASYIM56/instaflow-native-downloader/releases">
    <img src="https://img.shields.io/badge/Download-ABI%20Split%20APKs-a8e6cf?style=flat-square&logo=android&logoColor=0d0d10" alt="Download InstaFlow Release APKs" height="24" />
  </a>
  <a href="https://github.com/HASYIM56/instaflow-native-downloader/actions/workflows/ci.yml">
    <img src="https://github.com/HASYIM56/instaflow-native-downloader/actions/workflows/ci.yml/badge.svg" alt="InstaFlow CI/CD" height="24" />
  </a>
  <a href="#license">
    <img src="https://img.shields.io/badge/License-GPL--3.0-blue?style=flat-square&logo=gnu&logoColor=white" alt="License GPL-3.0" height="24" />
  </a>
</p>

<!-- Core Stack & Versions -->
<p>
  <a href="android-app/app/build.gradle.kts">
    <img src="https://img.shields.io/badge/Android-API%2026--35%20%7C%20v1.2.1.h56-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android API 26-35 v1.2.1.h56" />
  </a>
  <a href="android-app/gradle/libs.versions.toml">
    <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.0.21" />
  </a>
  <a href="android-app/gradle/libs.versions.toml">
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose Material 3" />
  </a>
  <a href="android-app/app/build.gradle.kts">
    <img src="https://img.shields.io/badge/Chaquopy-Python%203.11-3776AB?style=flat-square&logo=python&logoColor=white" alt="Chaquopy Python 3.11" />
  </a>
  <a href="backend/go.mod">
    <img src="https://img.shields.io/badge/Go-1.26.0-00ADD8?style=flat-square&logo=go&logoColor=white" alt="Go 1.26.0" />
  </a>
  <a href="package.json">
    <img src="https://img.shields.io/badge/React%2019-Capacitor%208.7-119EFF?style=flat-square&logo=react&logoColor=white" alt="React 19 and Capacitor 8.7" />
  </a>
</p>

<!-- Media, Native & AI Engines -->
<p>
  <a href="docs/CHAQUOPY_CAPACITOR_YTDLP_GUIDE.md">
    <img src="https://img.shields.io/badge/yt--dlp-2026.12.12-222222?style=flat-square&logo=youtube&logoColor=FF0033" alt="yt-dlp 2026.12.12" />
  </a>
  <a href="docs/CHAQUOPY_CAPACITOR_YTDLP_GUIDE.md">
    <img src="https://img.shields.io/badge/Instaloader-4.16.1-E1306C?style=flat-square&logo=instagram&logoColor=white" alt="Instaloader 4.16.1" />
  </a>
  <a href="docs/FFMPEG_SUBTITLE_INTEGRATION.md">
    <img src="https://img.shields.io/badge/FFmpegKit%2016KB-6.1.1-007808?style=flat-square&logo=ffmpeg&logoColor=white" alt="FFmpegKit 16KB 6.1.1" />
  </a>
  <a href="docs/WHISPER_ANDROID_SETUP.md">
    <img src="https://img.shields.io/badge/whisper.cpp-v1.9.6%20(JNI)-9B59B6?style=flat-square&logo=cplusplus&logoColor=white" alt="whisper.cpp v1.9.6" />
  </a>
  <a href="docs/THIRD_PARTY_LICENSES_TINYASR.md">
    <img src="https://img.shields.io/badge/TinyASR-Apache--2.0%20(ID%2FEN)-F59E0B?style=flat-square&logo=rust&logoColor=white" alt="TinyASR Apache-2.0" />
  </a>
</p>

<p>
  <a href="https://github.com/HASYIM56/instaflow-native-downloader/releases">
    <img src=".github/badges/total-downloads.svg" alt="Total App Downloads" height="58" />
  </a>
</p>

<p>
  <a href="#download-latest-apk">Download APK</a> ·
  <a href="docs/README.md">Documentation Hub</a> ·
  <a href="docs/PROJECT_STRUCTURE.md">Project Structure</a> ·
  <a href="docs/ARCHITECTURE.md">Architecture</a> ·
  <a href="docs/API_REFERENCE.md">API Reference</a> ·
  <a href="docs/screenshots/README.md">Screenshots</a>
</p>

</div>

---

## Table of Contents

- [Project Overview](#project-overview)
- [Download Latest APK](#download-latest-apk)
- [Key Features](#key-features)
- [Technology Stack](#technology-stack)
- [System Architecture](#system-architecture)
- [Documentation Hub](#documentation-hub)
- [Prerequisites](#prerequisites)
- [Installation Guide](#installation-guide)
- [Environment Configuration](#environment-configuration)
- [Usage](#usage)
- [Development Workflow](#development-workflow)
- [Testing](#testing)
- [Deployment & CI/CD](#deployment--cicd)
- [Troubleshooting](#troubleshooting)
- [Contribution Guidelines](#contribution-guidelines)
- [License](#license)

---

## Project Overview

**InstaFlow** (`com.instaflow.hasyim56`) is a native Android media downloader and local media-processing suite paired with a Go REST backend and a React/Capacitor web workbench. It is built for fast, privacy-respecting downloads from **Instagram**, **YouTube**, **TikTok**, and **Facebook**, backed by **offline on-device AI subtitle generation** using `whisper.cpp`, **TinyASR Lightweight**, **ML Kit Translation**, and **FFmpegKit (16 KB page-size aligned)**.

| Pillar | Directory | Purpose |
| :--- | :--- | :--- |
| **Native Android App** | `android-app/` | Primary production app (Kotlin, Jetpack Compose Material 3, Room, WorkManager, Hilt, Chaquopy Python 3.11, C++/JNI) |
| **Web Workbench & API** | `src/`, `server.ts`, `server/` | Interactive React 19 + Capacitor 8 web layer and Express API server on port `3000` with live FFmpeg & Instaloader support |
| **Go Backend Service** | `backend/` | Zero-dependency Go `1.26.0` REST service (`net/http` + FFmpeg) with TLS 1.2+, CORS, rate limiting, and biometric challenge APIs |
| **Tooling & Automation** | `tools/`, `.github/workflows/` | Cross-compilation scripts (`libtinyasr.a`), APK verification (16 KB ELF alignment), dependency auditing, gallery & badge automation |

---

## Download Latest APK

| Channel | Link | Notes |
| :--- | :--- | :--- |
| **`arm64-v8a` (Recommended)** | [`instaflow_arm64_release.apk`](https://github.com/HASYIM56/instaflow-native-downloader/releases/latest/download/instaflow_arm64_release.apk) | Modern 64-bit ARM devices (smallest download) |
| **`armeabi-v7a`** | [`instaflow_arm32_release.apk`](https://github.com/HASYIM56/instaflow-native-downloader/releases/latest/download/instaflow_arm32_release.apk) | Legacy 32-bit ARM devices |
| **`x86_64`** | [`instaflow_x86_64_release.apk`](https://github.com/HASYIM56/instaflow-native-downloader/releases/latest/download/instaflow_x86_64_release.apk) | 64-bit emulators & ChromeOS/x86_64 |
| **Universal Fallback** | [`instaflow_universal_release.apk`](https://github.com/HASYIM56/instaflow-native-downloader/releases/latest/download/instaflow_universal_release.apk) | Bundles all supported ABIs (`arm64-v8a`, `armeabi-v7a`, `x86_64`) |
| **All Releases** | [GitHub Releases](https://github.com/HASYIM56/instaflow-native-downloader/releases) | Changelogs, SHA-256 digests, and historical builds |
| **Screenshot Gallery** | [`docs/screenshots/README.md`](docs/screenshots/README.md) | Auto-generated gallery from verified device captures |

> **Note:** 32-bit `x86` (`instaflow_x86_release.apk`) is intentionally excluded because Chaquopy 17 and TinyASR (`tools/build_tinyasr_android.sh`) do not support 32-bit `x86`.

---

## Key Features

- **Multi-Platform Media Downloading (Android Native)** — Supports **Instagram** (Reels, Posts, TV, Photos/Carousels via `yt-dlp` and `Instaloader`), **YouTube** (Watch, Shorts, Live, Embed, Music), **TikTok**, and **Facebook** with strict HTTPS URL & SSRF validation.
- **Inspect Media Auto-Scroll** — After metadata inspection finishes and layout expansion settles, the Native Downloader smoothly scrolls once until the **Download Media** button is visible. It does **not** auto-download, skips scrolling when already visible, never fires on failed/cancelled inspections or recompositions, and immediately yields if the user scrolls manually.
- **Floating Download Overlay (3 Variants)** — System-level `SYSTEM_ALERT_WINDOW` popup triggered by Android Share (`ACTION_SEND`, including `ClipData` fallback) or foreground clipboard detection, customizable across **Legacy** (XML default), **Media Island**, and **Glass Dock** (Compose liquid glass with Android 12+ blur).
- **Local Offline AI Subtitle Suite (Default `OFF`)** — Dual ASR engines (**`whisper.cpp` v1.9.6** and optional **TinyASR Lightweight** for Indonesian `id` & English `en` with optional `tinylid` auto-detection), on-device **ML Kit Translation** (`EN <-> ID`), and **FFmpegKit** export for **Hard Subtitle** (burned `.ass`), **Soft Subtitle** (`mov_text` mux), or **Subtitle Only** (`.srt` / `.vtt`).
- **5 Synchronized Visual Themes** — Switchable in **Settings → Appearance & Theme** across Android Compose and Web Workbench:
  - **Pitch Black** (`pitch`) — Ultra-deep obsidian canvas with crisp high-contrast accents
  - **Soft Charcoal** (`charcoal`) — Layered matte charcoal surfaces with balanced contrast
  - **Minimal White** (`light`) — Clean porcelain surfaces with deep ink highlights
  - **Dark Silver** (`dark_silver`) — Dark silver surfaces with pastel mint, lavender, peach, and sky accents
  - **Veloris Obsidian Gold** (`veloris`) — Pure obsidian base (`#070709`) with metallic gold accents (`#E5BE5C` / `#C99A34`)
- **Reliability & Security** — Scoped Storage (`MediaStore` `IS_PENDING` atomic writes & SAF tree URIs), Room history persistence with duplicate checksum detection, WorkManager background execution, optional `BiometricPrompt` + `AndroidKeyStore` lock, and non-blocking GitHub SemVer update checking.

---

## Technology Stack

| Category | Technology | Exact Version / Pin | Source of Truth |
| :--- | :--- | :--- | :--- |
| **Android SDK / NDK** | `compileSdk` / `targetSdk` / `minSdk` / NDK | `36` / `35` / `26` / `27.2.12479018` | [`android-app/app/build.gradle.kts`](android-app/app/build.gradle.kts) |
| **Android Core** | AGP / Kotlin / KSP / Hilt / Room | `8.13.2` / `2.0.21` / `2.0.21-1.0.28` / `2.55` / `2.6.1` | [`android-app/gradle/libs.versions.toml`](android-app/gradle/libs.versions.toml) |
| **Android UI** | Jetpack Compose BOM / Material 3 / Coil | `2024.11.00` / M3 / `2.7.0` | [`android-app/gradle/libs.versions.toml`](android-app/gradle/libs.versions.toml) |
| **Android Storage & Async** | DataStore / WorkManager / Biometric | `1.1.1` / `2.10.0` / `1.1.0` | [`android-app/gradle/libs.versions.toml`](android-app/gradle/libs.versions.toml) |
| **Android Networking** | OkHttp / Retrofit / Kotlinx Serialization | `4.12.1` / `2.12.0` / `1.7.3` | [`android-app/gradle/libs.versions.toml`](android-app/gradle/libs.versions.toml) |
| **Embedded Python** | Chaquopy / Python / `yt-dlp` / `instaloader` | `17.2.0` / `3.11` / `2026.12.12` / `4.16.1` | [`android-app/app/build.gradle.kts`](android-app/app/build.gradle.kts) |
| **Native Media & AI** | `ffmpeg-kit-16kb` / ML Kit Translate | `6.1.1` / `17.0.3` | [`android-app/gradle/libs.versions.toml`](android-app/gradle/libs.versions.toml) |
| **Native ASR (C++/Rust)** | `whisper.cpp` / `dkaraush/tinyasr` | `v1.9.6` / `c2e03f2644` (Apache-2.0) | [`.github/workflows/ci.yml`](.github/workflows/ci.yml), [`tools/build_tinyasr_android.sh`](tools/build_tinyasr_android.sh) |
| **Web & Capacitor** | React / Vite / Tailwind CSS / TypeScript / Capacitor | `19.0.1` / `8.3.0` / `4.3.3` / `7.0.2` / `8.7.2` | [`package.json`](package.json) |
| **Node API Server** | Express / `tsx` / `dotenv` | `4.21.2` / `4.21.0` / `17.2.3` | [`package.json`](package.json) |
| **Go Backend** | Go (stdlib `net/http` only) + FFmpeg container | `1.26.0` / `alpine:3.25` | [`backend/go.mod`](backend/go.mod), [`backend/Dockerfile`](backend/Dockerfile) |

---

## System Architecture

```mermaid
flowchart TB
    subgraph Android["Native Android App (com.instaflow.hasyim56)"]
        UI["Jetpack Compose UI\n(5 Themes · Screens · Floating Overlays)"]
        Repo["MediaRepository & WorkManager\n(Room v3 · DataStore · MediaStore / SAF)"]
        Cap["Capacitor v8 Plugins\n(Hasyim56YtDlp · Instaloader · Subtitle)"]
        Py["Chaquopy Python 3.11\n(yt-dlp · instaloader · tiktok · facebook)"]
        Sub["AI Subtitle Pipeline (10 Stages)\n(ModelManager · AudioExtractor · Translation)"]
        JNI["Native C++ / JNI & FFmpegKit\n(whisper.cpp v1.9.6 · TinyASR · libopenh264)"]
    end

    subgraph Web["Web Workbench & Node Server (Port 3000)"]
        React["React 19 + Tailwind CSS v4\n(src/)"]
        Express["Express API Server\n(server.ts · server/)"]
    end

    subgraph Go["Go Backend Service (Port 8080)"]
        GoAPI["Go 1.26 net/http REST API\n(backend/cmd/server · internal/*)"]
    end

    UI --> Repo
    UI --> Sub
    UI --> Cap
    Repo --> Py
    Cap --> Py
    Sub --> JNI
    React <--> Express
    React -. "Capacitor Bridge" .-> Cap
    Repo -. "HTTP REST (Optional)" .-> GoAPI
```

For full sequence diagrams, database schema, security controls, and module responsibilities, see [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) and [`docs/PROJECT_STRUCTURE.md`](docs/PROJECT_STRUCTURE.md).

---

## Documentation Hub

Start at [`docs/README.md`](docs/README.md) for guided reading paths, or jump directly to a topic:

| Category | Document | Focus |
| :--- | :--- | :--- |
| **Index & Structure** | [`docs/README.md`](docs/README.md) | Master documentation index & role-based reading paths |
| | [`docs/PROJECT_STRUCTURE.md`](docs/PROJECT_STRUCTURE.md) | Exact repository tree, module roles, dependencies, and cross-references |
| | [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) | System architecture, data flows, Room v3 schema, security controls |
| | [`docs/API_REFERENCE.md`](docs/API_REFERENCE.md) | Express & Go REST endpoints, payloads, error codes, env vars |
| | [`docs/DEVELOPMENT_GUIDE.md`](docs/DEVELOPMENT_GUIDE.md) | Setup, build, test matrix, CI/CD, troubleshooting & contributing |
| **AI Subtitle Suite** | [`docs/AI_SUBTITLE_OVERVIEW.md`](docs/AI_SUBTITLE_OVERVIEW.md) | Design principles, isolation (`OFF` by default), component map |
| | [`docs/SUBTITLE_PIPELINE.md`](docs/SUBTITLE_PIPELINE.md) | 10-stage background pipeline (Whisper.cpp & TinyASR + FFmpeg) |
| | [`docs/TRANSLATION_ENGINE.md`](docs/TRANSLATION_ENGINE.md) | Pluggable `TranslationEngine`, ML Kit on-device `EN <-> ID`, 5 language modes |
| | [`docs/WHISPER_ANDROID_SETUP.md`](docs/WHISPER_ANDROID_SETUP.md) | Native CMake/NDK/JNI setup for `whisper.cpp` & TinyASR coexistence |
| | [`docs/WHISPER_MODEL_MANAGEMENT.md`](docs/WHISPER_MODEL_MANAGEMENT.md) | On-demand model catalog, verified SHA-256 digests, atomic downloads |
| | [`docs/FFMPEG_SUBTITLE_INTEGRATION.md`](docs/FFMPEG_SUBTITLE_INTEGRATION.md) | `ffmpeg-kit-16kb` soft (`mov_text`) & hard (`ass`) video export |
| | [`docs/AI_SUBTITLE_TESTING.md`](docs/AI_SUBTITLE_TESTING.md) | Unit, UI, TS, and Rust compat tests for AI Subtitle |
| | [`docs/AI_SUBTITLE_TROUBLESHOOTING.md`](docs/AI_SUBTITLE_TROUBLESHOOTING.md) | Diagnosis & fixes for native, TinyASR, FFmpeg, and CI issues |
| | [`docs/THIRD_PARTY_LICENSES_TINYASR.md`](docs/THIRD_PARTY_LICENSES_TINYASR.md) | Apache-2.0 attribution for TinyASR, MIT for Silero VAD, CC BY 3.0 YODAS v3 |
| **Platform Integrations** | [`docs/CHAQUOPY_CAPACITOR_YTDLP_GUIDE.md`](docs/CHAQUOPY_CAPACITOR_YTDLP_GUIDE.md) | Chaquopy Python 3.11 + Capacitor v8 plugin bridge (`hasyim56`) |
| | [`docs/FLOATING_UI_CUSTOMIZATION_GUIDE.md`](docs/FLOATING_UI_CUSTOMIZATION_GUIDE.md) | Legacy, Media Island & Glass Dock overlay customization |
| | [`docs/FLOATING_UI_CROSS_PLATFORM_REPORT.md`](docs/FLOATING_UI_CROSS_PLATFORM_REPORT.md) | Cross-platform share (`ClipData`), Unicode sanitization & state isolation |
| | [`docs/GITHUB_AUTO_UPDATE.md`](docs/GITHUB_AUTO_UPDATE.md) | Dynamic GitHub repo detection, SemVer 2.0.0 checker & caching |
| **Audits & Visuals** | [`docs/AUDIT_AND_ARCHITECTURE.md`](docs/AUDIT_AND_ARCHITECTURE.md) | Historical engineering baseline audit |
| | [`docs/DEPENDENCY_AUDIT_REPORT.md`](docs/DEPENDENCY_AUDIT_REPORT.md) | Timestamped dependency audit snapshot (`2026-12-24`) |
| | [`docs/FLOATING_UI_AUDIT_AND_BASELINE.md`](docs/FLOATING_UI_AUDIT_AND_BASELINE.md) | Pre-implementation Floating UI baseline audit |
| | [`docs/FLOATING_UI_CROSS_PLATFORM_AUDIT.md`](docs/FLOATING_UI_CROSS_PLATFORM_AUDIT.md) | Cross-platform Floating UI root-cause audit |
| | [`docs/screenshots/README.md`](docs/screenshots/README.md) | Auto-generated device screenshot gallery |

---

## Prerequisites

| Target | Required Tools |
| :--- | :--- |
| **Web Workbench & Node API** | Node.js `22+` (npm or Bun), `ffmpeg` & `ffprobe` (optional for local media export), Python `3.11+` (optional for Instaloader bridge) |
| **Go Backend** | Go `1.26+`, `ffmpeg` & `ffprobe` (or Docker for containerized build) |
| **Android Native APK** | JDK `21`, Android SDK (`platforms;android-36`, `build-tools;36.0.0`), NDK `27.2.12479018`, CMake `3.22.1`, Python `3.11` (for Chaquopy), Rust `1.85+` + Android targets (only if compiling `libtinyasr.a` locally) |

---

## Installation Guide

### 1. Clone Repository

```bash
git clone https://github.com/HASYIM56/instaflow-native-downloader.git
cd instaflow-native-downloader
```

### 2. Web Workbench & Express API Server

```bash
npm ci              # or npm install
cp .env.example .env
```

### 3. Android Native App (`android-app/`)

```bash
# Ensure pinned whisper.cpp v1.9.6 source is present
git clone --depth 1 --branch v1.9.6 https://github.com/ggml-org/whisper.cpp.git \
  android-app/app/src/main/cpp/whisper.cpp

# Build TinyASR static libraries for arm64-v8a, armeabi-v7a, x86_64 (requires Rust 1.85+ & NDK r27)
bash tools/build_tinyasr_android.sh

# Build web bundle and copy assets into Capacitor Android host
npm run build
npx cap copy android
```

### 4. Go Backend Service (Optional)

```bash
cd backend
go mod verify
go build -trimpath -o bin/instaflow-server ./cmd/server
```

---

## Environment Configuration

Copy `.env.example` to `.env` for local Node/Express or Go backend configuration. All variables default safely for local development:

| Variable | Component | Default | Purpose |
| :--- | :--- | :--- | :--- |
| `PORT` / `GO_SERVER_ADDR` | Express / Go | `3000` / `:8080` | Server bind port / address |
| `ALLOWED_ORIGINS` | Express / Go | `http://localhost:3000` | Comma-separated CORS allowlist |
| `TEMP_DIR` | Express / Go | `/tmp/instaflow-media` | Confined temporary media workspace |
| `FFMPEG_BIN` / `FFPROBE_BIN` | Express / Go | `ffmpeg` / `ffprobe` | Paths to FFmpeg / FFprobe binaries |
| `MAX_CONCURRENT_DOWNLOADS` | Express / Go | `4` | Bounded concurrent download workers (`1..32`) |
| `RATE_LIMIT_RPM` | Express / Go | `120` (Node) / `60` (Go) | Per-client token-bucket rate limit |
| `REQUEST_TIMEOUT_SEC` / `DOWNLOAD_TIMEOUT_SEC` | Express / Go | `30` / `180` | HTTP request & download timeouts |
| `MAX_MEDIA_SIZE_MB` | Express / Go | `250` | Maximum allowed media size (`1..2048` for Go) |
| `INSTAGRAM_OEMBED_TOKEN` | Express / Go | *(empty)* | Optional Meta Graph oEmbed token |
| `TLS_CERT_FILE` / `TLS_KEY_FILE` | Go | *(empty)* | Optional TLS 1.2+ certificate & key paths |
| `AUTH_TOKEN_SECRET` | Go | *(empty)* | Optional secret for biometric auth token signing |
| `INSTALOADER_*` | Express | *(see API Reference)* | Python venv, session user/file, max items, work dir |

See [`docs/API_REFERENCE.md`](docs/API_REFERENCE.md#5-referensi-variabel-lingkungan-envexample) for the complete list of all 20 variables from `.env.example`.

---

## Usage

### Run Web Workbench & API Server (Port `3000`)

```bash
npm run dev
# Open http://localhost:3000
```

### Run Go Backend (Port `8080`)

```bash
cd backend
go run ./cmd/server
```

### Build & Verify Android ABI-Split Release APKs (`v1.2.1.h56`)

Because Chaquopy 17 does not support Gradle `splits.abi`, split APKs are built per architecture via `-PtargetAbis` and staged non-destructively with `stageReleaseApk`:

```bash
cd android-app
# Single-ABI release builds (arm64-v8a, armeabi-v7a, x86_64)
./gradlew stageReleaseApk -PrequireTinyAsr=true -PtargetAbis=arm64-v8a -PapkOutputName=instaflow_arm64_release.apk --no-daemon
./gradlew stageReleaseApk -PrequireTinyAsr=true -PtargetAbis=armeabi-v7a -PapkOutputName=instaflow_arm32_release.apk --no-daemon
./gradlew stageReleaseApk -PrequireTinyAsr=true -PtargetAbis=x86_64 -PapkOutputName=instaflow_x86_64_release.apk --no-daemon

# Universal fallback APK (arm64-v8a, armeabi-v7a, x86_64)
./gradlew stageReleaseApk -PrequireTinyAsr=true -PapkOutputName=instaflow_universal_release.apk --no-daemon

# Verify integrity, signature, 16 KB ELF alignment, and TinyASR .so for each ABI
REQUIRE_SDK_TOOLS=1 REQUIRE_TINYASR_SO=1 EXPECTED_ABIS=arm64-v8a \
  bash ../tools/verify_apk.sh release-assets/instaflow_arm64_release.apk
```

> **Release Signing Setup:** `android-app/app/build.gradle.kts` enables V1/V2/V3 signing on `buildTypes.release` automatically when `RELEASE_KEYSTORE_PATH`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, and `RELEASE_KEY_PASSWORD` are provided (via environment variables or `-PreleaseKeystorePath`, `-PreleaseKeystorePassword`, `-PreleaseKeyAlias`, `-PreleaseKeyPassword`). In GitHub Actions:
> - **Persistent signing (recommended for seamless in-place updates):** Add `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, and `RELEASE_KEY_PASSWORD` under **Settings → Secrets and variables → Actions**.
> - **Automatic CI fallback (no computer required):** If those secrets are missing or fail keystore verification on release runs, `.github/workflows/ci.yml` automatically generates a temporary PKCS12 RSA-2048 keystore with a masked random password (`openssl rand -hex 24`) to sign and verify `instaflow_release.apk`, then deletes it immediately after the build. Because each fallback run uses a new certificate, updating between two auto-signed builds may require uninstalling the previous APK first.
>
> Never commit keystores or passwords to the repository. Pull requests without secrets continue to run an unsigned `assembleRelease` compile check.

### Quick API Health Check

```bash
curl http://localhost:3000/api/v1/health
```

---

## Development Workflow

```bash
# Type-check Web & Server TypeScript
npm run lint

# Build production web assets into dist/ and copy to Capacitor Android
npm run build && npx cap copy android

# Run read-only multi-ecosystem dependency audit
bash tools/update-dependencies.sh --audit

# Verify offline branding assets & Gradle catalog guardrails
bash tools/check_and_update_deps.sh check
```

See [`docs/DEVELOPMENT_GUIDE.md`](docs/DEVELOPMENT_GUIDE.md) for branching, Kotlin/Compose conventions, Gradle coupled-version rules, and dependency update guardrails.

---

## Testing

| Suite | Command | Scope |
| :--- | :--- | :--- |
| **Web / TS / API** | `npm test` | URL validators, SemVer, Capacitor web plugins, TinyASR compat, Express API, Instaloader, Update Checker |
| **TypeScript Lint** | `npm run lint` | `tsc --noEmit` across `src/`, `server/`, `server.ts`, `tests/` |
| **Android Python** | `python3 -m unittest discover -s android-app/app/src/test/python -p "test_*.py" -v` | `yt-dlp`, `instaloader`, TikTok, Facebook, audit regressions |
| **Repo Automation Python** | `python3 -m unittest discover -s tests -p "test_*.py" -v` | Gallery generator, badge updater, dependency auditor, AI-cleared export |
| **Go Backend** | `cd backend && go test -race -v ./...` | URL/SSRF validator, biometric auth, REST handlers |
| **Android JVM & Lint** | `cd android-app && ./gradlew testDebugUnitTest lintDebug -PrequireTinyAsr=true --no-daemon` | ViewModel/Repo/Worker, `HomeInspectAutoScrollTest`, SemVer (`1.2.1.h56`), Floating UI, Whisper/TinyASR, FFmpeg, Translation, Exporter |
| **Android UI** | `cd android-app && ./gradlew connectedDebugAndroidTest` | Room DAO, `InstaFlowUiTest` (including Inspect Media auto-scroll regressions), Floating customization & cross-platform tests |

---

## Deployment & CI/CD

Automated workflows live in [`.github/workflows/`](.github/workflows/):

| Workflow | Trigger | Purpose |
| :--- | :--- | :--- |
| [`ci.yml`](.github/workflows/ci.yml) | Push (`main`, `v*`), PR, Manual | Builds & tests `web-api`, `go-backend`, and `android-app` (Rust TinyASR + `whisper.cpp` + sequential ABI-split `stageReleaseApk` + `verify_apk.sh` + `analyze_apk_size.py --compare`), publishes 4 APKs (`arm64`, `arm32`, `x86_64`, `universal`) with SHA-256 checksums, updates release badge SVG |
| [`deps-update.yml`](.github/workflows/deps-update.yml) | Weekly cron (Mon 03:00 UTC), Manual | Runs compatibility/EOL/security audit via `tools/dep_compatibility_audit.py` |
| [`update-download-badge.yml`](.github/workflows/update-download-badge.yml) | Release events, every 6h cron, Manual | Aggregates cumulative ABI-split + legacy APK download counts into `.github/badges/total-downloads.svg` |
| [`update-screenshot-gallery.yml`](.github/workflows/update-screenshot-gallery.yml) | Push to `docs/screenshots/**`, Manual | Rebuilds `docs/screenshots/README.md` via `docs/screenshots/generate_gallery.py` |

**Go Backend Container (`backend/Dockerfile`):**

```bash
docker build -t instaflow-backend:local ./backend
docker run --rm -p 8080:8080 --env-file .env instaflow-backend:local
```

---

## Troubleshooting

| Symptom | Likely Cause | Fix |
| :--- | :--- | :--- |
| `Mesin AI Subtitle tidak tersedia...` (`libinstaflow_tinyasr.so` not found) | APK built without prebuilt `libtinyasr.a` in `cpp/tinyasr/prebuilt/${ABI}/` | Run `bash tools/build_tinyasr_android.sh` and rebuild with `-PrequireTinyAsr=true`; verify with `REQUIRE_TINYASR_SO=1 bash tools/verify_apk.sh` |
| Whisper `NATIVE_UNAVAILABLE` | Missing `whisper.cpp` checkout at `android-app/app/src/main/cpp/whisper.cpp` | Clone pinned tag `v1.9.6` (`96ec4d9823e9d0211944172da35f9f29134af990`) |
| `STORAGE_FULL` during model download / FFmpeg | Insufficient free space on device | Whisper requires `modelSize + 64 MB`; FFmpeg requires ~`2.2x` video size (hard) or `1.5x` (soft) |
| Go/Android tests skipped locally | Host lacks Go `1.26` / JDK `21` / Android SDK / Rust `1.85+` | Run on configured dev host or rely on `.github/workflows/ci.yml` runners |
| Share from TikTok / Facebook not triggering popup | Overlay permission disabled or older build without `ClipData` fallback | Enable overlay permission in **Settings → Floating Popup & Link Detection** and use latest release |

For deep-dive diagnostics, see [`docs/AI_SUBTITLE_TROUBLESHOOTING.md`](docs/AI_SUBTITLE_TROUBLESHOOTING.md) and [`docs/DEVELOPMENT_GUIDE.md`](docs/DEVELOPMENT_GUIDE.md#6-pemecahan-masalah-umum-troubleshooting).

---

## Contribution Guidelines

1. Fork the repository and create a descriptive feature or fix branch from `main`.
2. Keep changes minimal and scoped — do not alter coupled Gradle versions (`agp`, `kotlin`, `ksp`, `composeBom`, `hilt`) independently without CI verification.
3. Preserve backward compatibility for Room schema migrations (`download_history`), DataStore keys, default `OFF` states for optional features (e.g. AI Subtitle), and existing test tags.
4. Run relevant test suites (`npm run lint`, `npm test`, Python tests, and Go/Android tests when toolchains are available) before opening a pull request.
5. Update corresponding documentation under `docs/` whenever adding endpoints, config variables, models, or modules.

---

## License

- **InstaFlow Repository:** Licensed under the **GNU General Public License v3.0** — see [`LICENSE`](LICENSE).
- **Third-Party Components:**
  - **TinyASR (`dkaraush/tinyasr`) & Model Weights:** **Apache-2.0** (Silero VAD: **MIT**; YODAS v3 corpus: **CC BY 3.0**) — see [`docs/THIRD_PARTY_LICENSES_TINYASR.md`](docs/THIRD_PARTY_LICENSES_TINYASR.md).
  - **FFmpegKit 16KB (`com.moizhassan.ffmpeg:ffmpeg-kit-16kb`):** **LGPL-3.0** (`libopenh264` + `h264_mediacodec` + `aac`).
  - **whisper.cpp (`ggml-org/whisper.cpp`):** **MIT**.
