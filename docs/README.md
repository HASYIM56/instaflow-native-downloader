[← Back to Root `README.md`](../README.md)

# InstaFlow Documentation Hub

Central index for all technical documentation in `docs/`, organized by domain and role so developers and contributors can find exact architecture details, API contracts, guides, and audit snapshots quickly.

---

## Quick Reading Paths

| Role | Recommended Reading Order |
| :--- | :--- |
| **New Contributor** | [`README.md`](../README.md) → [`PROJECT_STRUCTURE.md`](./PROJECT_STRUCTURE.md) → [`ARCHITECTURE.md`](./ARCHITECTURE.md) → [`DEVELOPMENT_GUIDE.md`](./DEVELOPMENT_GUIDE.md) |
| **Android Developer** | [`PROJECT_STRUCTURE.md`](./PROJECT_STRUCTURE.md) → [`ARCHITECTURE.md`](./ARCHITECTURE.md) → [`CHAQUOPY_CAPACITOR_YTDLP_GUIDE.md`](./CHAQUOPY_CAPACITOR_YTDLP_GUIDE.md) → [`FLOATING_UI_CUSTOMIZATION_GUIDE.md`](./FLOATING_UI_CUSTOMIZATION_GUIDE.md) |
| **AI Subtitle / Native (C++/Rust)** | [`AI_SUBTITLE_OVERVIEW.md`](./AI_SUBTITLE_OVERVIEW.md) → [`SUBTITLE_PIPELINE.md`](./SUBTITLE_PIPELINE.md) → [`WHISPER_ANDROID_SETUP.md`](./WHISPER_ANDROID_SETUP.md) → [`FFMPEG_SUBTITLE_INTEGRATION.md`](./FFMPEG_SUBTITLE_INTEGRATION.md) → [`AI_SUBTITLE_TROUBLESHOOTING.md`](./AI_SUBTITLE_TROUBLESHOOTING.md) |
| **Backend / Web Developer** | [`API_REFERENCE.md`](./API_REFERENCE.md) → [`ARCHITECTURE.md`](./ARCHITECTURE.md) → [`GITHUB_AUTO_UPDATE.md`](./GITHUB_AUTO_UPDATE.md) → [`DEVELOPMENT_GUIDE.md`](./DEVELOPMENT_GUIDE.md) |
| **Maintainer / Release** | [`DEVELOPMENT_GUIDE.md`](./DEVELOPMENT_GUIDE.md) → [`THIRD_PARTY_LICENSES_TINYASR.md`](./THIRD_PARTY_LICENSES_TINYASR.md) → [`DEPENDENCY_AUDIT_REPORT.md`](./DEPENDENCY_AUDIT_REPORT.md) |

---

## Complete Document Catalog

### 1. Core Architecture & Reference

| Document | Scope | Status |
| :--- | :--- | :--- |
| [`PROJECT_STRUCTURE.md`](./PROJECT_STRUCTURE.md) | Full repository tree (paths, subdirectories, files, responsibilities, dependencies, module relationships) | Current |
| [`ARCHITECTURE.md`](./ARCHITECTURE.md) | Multi-layer architecture, Mermaid diagrams, entry points, Room v3 schema, DataStore, security model | Current |
| [`API_REFERENCE.md`](./API_REFERENCE.md) | Express (`server.ts`, `instaloaderEngine.ts`) & Go (`backend/`) REST endpoints, payloads, errors, `.env` vars | Current |
| [`DEVELOPMENT_GUIDE.md`](./DEVELOPMENT_GUIDE.md) | Prerequisites, setup, workflow, test matrix, APK verification, CI/CD, troubleshooting, contributing | Current |

### 2. AI Subtitle Engine (Whisper.cpp + TinyASR + FFmpeg + ML Kit)

| Document | Scope | Status |
| :--- | :--- | :--- |
| [`AI_SUBTITLE_OVERVIEW.md`](./AI_SUBTITLE_OVERVIEW.md) | Module isolation (`OFF` by default), dual ASR engines, component table | Current |
| [`SUBTITLE_PIPELINE.md`](./SUBTITLE_PIPELINE.md) | 10-stage background WorkManager pipeline (`SubtitleManager`, `SubtitleWorker`) | Current |
| [`TRANSLATION_ENGINE.md`](./TRANSLATION_ENGINE.md) | Pluggable `TranslationEngine`, ML Kit `EN <-> ID`, 5 language modes | Current |
| [`WHISPER_ANDROID_SETUP.md`](./WHISPER_ANDROID_SETUP.md) | CMake, NDK r27, `whisper.cpp v1.9.6`, and TinyASR native build coexistence | Current |
| [`WHISPER_MODEL_MANAGEMENT.md`](./WHISPER_MODEL_MANAGEMENT.md) | On-demand GGML model catalog, verified SHA-256 digests, atomic downloads | Current |
| [`FFMPEG_SUBTITLE_INTEGRATION.md`](./FFMPEG_SUBTITLE_INTEGRATION.md) | `ffmpeg-kit-16kb` soft (`mov_text`) & hard (`ass`) video export | Current |
| [`AI_SUBTITLE_TESTING.md`](./AI_SUBTITLE_TESTING.md) | Unit, Compose UI, TypeScript, and Rust FFI compatibility test suites | Current |
| [`AI_SUBTITLE_TROUBLESHOOTING.md`](./AI_SUBTITLE_TROUBLESHOOTING.md) | Root-cause fixes for TinyASR, Whisper, FFmpeg, JVM tests, and CI | Current |
| [`THIRD_PARTY_LICENSES_TINYASR.md`](./THIRD_PARTY_LICENSES_TINYASR.md) | Verified Apache-2.0 license attribution for TinyASR, MIT (Silero VAD), CC BY 3.0 (YODAS v3) | Current |

### 3. Platform Integrations & Features

| Document | Scope | Status |
| :--- | :--- | :--- |
| [`CHAQUOPY_CAPACITOR_YTDLP_GUIDE.md`](./CHAQUOPY_CAPACITOR_YTDLP_GUIDE.md) | Chaquopy Python 3.11 runtime + Capacitor v8 bridge (`hasyim56`) | Current |
| [`FLOATING_UI_CUSTOMIZATION_GUIDE.md`](./FLOATING_UI_CUSTOMIZATION_GUIDE.md) | Legacy XML, Media Island, and Glass Dock Compose overlays | Current |
| [`FLOATING_UI_CROSS_PLATFORM_REPORT.md`](./FLOATING_UI_CROSS_PLATFORM_REPORT.md) | Cross-platform Share (`ClipData`), Unicode URL cleanup & state isolation | Current |
| [`GITHUB_AUTO_UPDATE.md`](./GITHUB_AUTO_UPDATE.md) | Dynamic GitHub repo detection, SemVer 2.0.0 checker, caching & banner UI | Current |

### 4. Historical Audits & Snapshots

| Document | Scope | Status |
| :--- | :--- | :--- |
| [`AUDIT_AND_ARCHITECTURE.md`](./AUDIT_AND_ARCHITECTURE.md) | Initial engineering audit baseline (superseded by [`ARCHITECTURE.md`](./ARCHITECTURE.md)) | Historical |
| [`DEPENDENCY_AUDIT_REPORT.md`](./DEPENDENCY_AUDIT_REPORT.md) | Timestamped dependency audit snapshot (`2026-12-24T10:47:11Z`) | Snapshot |
| [`FLOATING_UI_AUDIT_AND_BASELINE.md`](./FLOATING_UI_AUDIT_AND_BASELINE.md) | Pre-implementation Floating UI audit & baseline | Historical |
| [`FLOATING_UI_CROSS_PLATFORM_AUDIT.md`](./FLOATING_UI_CROSS_PLATFORM_AUDIT.md) | Pre-fix cross-platform Floating UI root-cause analysis | Historical |

### 5. Visual Gallery

| Document | Scope | Management |
| :--- | :--- | :--- |
| [`screenshots/README.md`](./screenshots/README.md) | 12 verified Android device captures with relative URL-encoded previews | Auto-generated by [`screenshots/generate_gallery.py`](./screenshots/generate_gallery.py) |

---

## Documentation Conventions

- Keep navigation breadcrumbs (`[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)`) at the top of guides.
- Use relative links (`./FILE.md` or `../path/to/file`) so GitHub and local editors resolve every link reliably.
- Never duplicate version catalogs in prose without pointing to the source of truth (`android-app/gradle/libs.versions.toml`, `android-app/app/build.gradle.kts`, `package.json`, `backend/go.mod`).
- Do **not** manually edit [`screenshots/README.md`](./screenshots/README.md); update image files inside `docs/screenshots/` and let `.github/workflows/update-screenshot-gallery.yml` regenerate it.
