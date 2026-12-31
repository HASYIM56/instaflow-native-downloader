[← Back to Root `README.md`](../README.md) · [Documentation Hub](./README.md)

# Project Structure & Module Reference

Complete, verified mapping of the **InstaFlow** (`HASYIM56/instaflow-native-downloader`) repository down to subdirectories, source files, responsibilities, entry points, and inter-module dependencies.

> Generated/cache folders (`node_modules/`, `dist/`, `.git/`, `android-app/app/build/`, `android-app/.gradle/`, `android-app/app/src/main/assets/public/`, `.dep-reports/`, `__pycache__/`) are omitted from the tree for readability.

---

## 1. Top-Level Directory Tree

```text
.
├── .env.example                 # Environment variable template (20 keys, no secrets)
├── .gitmodules                  # Git submodule entry for android-app/app/src/main/cpp/whisper.cpp
├── .gitignore                   # Git exclusion rules
├── LICENSE                      # GNU General Public License v3.0 (GPL-3.0)
├── README.md                    # Primary repository entry point & navigation hub
├── capacitor.config.ts          # Capacitor v8 config (appId: com.instaflow.hasyim56, webDir: dist)
├── index.html                   # Vite HTML entry point for web workbench
├── metadata.json                # App identity metadata
├── package.json                 # Node scripts & Web/Capacitor/Express dependencies
├── bun.lock                     # Bun dependency lockfile
├── tsconfig.json                # TypeScript compiler configuration
├── vite.config.ts               # Vite bundler configuration + Tailwind v4 plugin
├── server.ts                    # Express + Vite runtime server (port 3000)
│
├── .github/                     # GitHub Actions workflows, badges & Dependabot
├── android-app/                 # Native Android app (Kotlin, Compose M3, Chaquopy, C++/JNI)
├── assets/                      # Root branding SVG banner (instaflow-banner.svg)
├── backend/                     # Standalone Go 1.26 REST backend & Dockerfile
├── docs/                        # Modular technical documentation & screenshot gallery
├── public/                      # Static branding assets & offline fonts bundled by Vite
├── server/                      # Express modular engines (Instaloader, GitHub update checker)
├── src/                         # React 19 + Tailwind v4 web workbench & Capacitor plugin wrappers
├── tests/                       # Node/Express API & Python automation unit tests
└── tools/                       # Build, APK verification, dependency audit & automation scripts
```

---

## 2. Android Native App (`android-app/`)

### 2.1 Gradle & Build Configuration

| Path | Role & Key Details |
| :--- | :--- |
| `android-app/settings.gradle.kts` | Declares root project, repositories, `:app`, and `:capacitor-android` module linkage |
| `android-app/build.gradle.kts` | Top-level Gradle plugin declarations |
| `android-app/gradle.properties` | JVM heap, AndroidX flags, and Gradle build tuning |
| `android-app/gradle/libs.versions.toml` | Coupled version catalog (`agp 8.13.2`, `kotlin 2.0.21`, `ksp 2.0.21-1.0.28`, `composeBom 2024.11.00`, `hilt 2.55`, `room 2.6.1`, `chaquopy 17.2.0`, `ffmpegKit16kb 6.1.1`) |
| `android-app/gradlew` / `gradlew.bat` | Gradle wrapper executables |
| `android-app/app/build.gradle.kts` | App module config (`compileSdk 36`, `targetSdk 35`, `minSdk 26`, `ndk 27.2.12479018`, `versionName 1.2.0`, ABIs `arm64-v8a`/`armeabi-v7a`/`x86_64`, Chaquopy Python 3.11 pinned `pip` packages, dynamic GitHub repo `BuildConfig`, `-PrequireTinyAsr`) |
| `android-app/app/proguard-rules.pro` | R8 keep rules for Chaquopy, Capacitor plugins, JNI callbacks (`WhisperProgressListener`, `TinyAsrProgressListener`), and serialization models |

### 2.2 Kotlin Source (`android-app/app/src/main/kotlin/com/instaflow/hasyim56/`)

```text
com/instaflow/hasyim56/
├── InstaFlowApp.kt                         # Application entry: Hilt, ThemeSyncPrefs, Chaquopy bootstrap, Coil ImageLoader, WorkManager factory
├── MainActivity.kt                         # Main Compose host, navigation, share/overlay hooks, update banner integration
│
├── di/
│   └── AppModule.kt                        # Hilt singleton providers (Room, DataStore, OkHttp, Retrofit, SubtitleManager, FFmpegProcessor, TinyAsrEngine, UpdateChecker)
│
├── domain/
│   ├── duplicate/
│   │   └── DuplicateContentDetector.kt     # SHA-256 / metadata duplicate media detection across download history
│   ├── model/
│   │   ├── MediaModels.kt                  # Core models: MediaPlatform, DownloadRecord, MediaMetadata, UserPreferences, floatingUiConfig
│   │   ├── FacebookModels.kt               # Facebook-specific DTOs & media models
│   │   └── TikTokModels.kt                 # TikTok-specific DTOs & media models
│   ├── repository/
│   │   └── MediaRepository.kt              # Repository interface abstracting inspect, download, cancel, retry, history
│   └── validator/
│       ├── InstagramUrlValidator.kt        # Strict HTTPS Instagram host/path & SSRF validator
│       ├── YouTubeUrlValidator.kt          # YouTube Watch/Shorts/Live/Embed/Music/youtu.be validator
│       ├── TikTokUrlValidator.kt           # TikTok & vm/vt short-link validator
│       └── FacebookUrlValidator.kt         # Facebook/fb.watch/share URL validator
│
├── data/repository/
│   └── MediaRepositoryImpl.kt              # Production MediaRepository implementation coordinating local Python engine, Room, WorkManager & optional HTTP API
│
├── core/
│   ├── database/
│   │   └── InstaFlowDatabase.kt            # Room v3 DB (`download_history` table, DownloadHistoryDao, MIGRATION_1_2, MIGRATION_2_3)
│   ├── datastore/
│   │   └── UserPreferencesStore.kt         # Async Preferences DataStore (`instaflow_prefs`) for theme, subtitle, floating UI & app settings
│   ├── logging/
│   │   └── InstaFlowLog.kt                 # Centralized structured Android logging helper
│   ├── media/
│   │   ├── AndroidLocalFileInspector.kt    # Inspects local downloaded media files (size, mime, readability)
│   │   └── MediaStoreSaver.kt              # Scoped Storage writer using atomic `IS_PENDING = 1` writes
│   ├── network/
│   │   └── InstaFlowApi.kt                 # Retrofit interface matching Go/Express `/api/v1/*` contract
│   ├── notification/
│   │   └── DownloadNotificationHelper.kt   # Download/status notification channels & custom RemoteViews layouts
│   ├── security/
│   │   └── BiometricAuthManager.kt         # AndroidX BiometricPrompt + AndroidKeyStore AES-GCM app lock
│   ├── update/
│   │   ├── AppRepositoryMetadata.kt        # Reads BuildConfig GitHub repo owner/name/URL/channel
│   │   ├── GitHubUpdateChecker.kt          # OkHttp async checker (releases/latest → releases → tags, ETag 304, rate-limit backoff)
│   │   ├── SemanticVersion.kt              # SemVer 2.0.0 parser & numeric comparator
│   │   ├── UpdateCacheStore.kt             # SharedPreferences cache (`instaflow_update_cache`, 6h TTL + dismissed tags)
│   │   └── UpdateModels.kt                 # Typed update check results & release metadata DTOs
│   └── worker/
│       └── MediaDownloadWorker.kt          # HiltWorker WorkManager background download executor with foreground progress & cancellation
│
├── capacitor/hasyim56/
│   ├── Hasyim56CapacitorBridgeActivity.kt  # Capacitor v8 BridgeActivity hosting web workbench + custom plugins
│   ├── Hasyim56ChaquopyRuntime.kt          # Thread-safe singleton Python.start() bootstrap guard
│   ├── Hasyim56StorageManager.kt           # Unified SAF DocumentFile & MediaStore file output manager
│   ├── Hasyim56StreamMuxer.kt              # Android MediaExtractor/MediaMuxer A/V stream merger
│   ├── Hasyim56LocalMediaEngine.kt         # Native-side media inspect/download orchestrator over Chaquopy Python
│   ├── Hasyim56YtDlpService.kt             # Concurrency-bounded yt-dlp job runner with cancellation & timeouts
│   ├── Hasyim56YtDlpPlugin.kt              # Capacitor plugin `Hasyim56YtDlp` + event emitter
│   ├── Hasyim56InstaloaderBridge.kt        # Kotlin bridge to `hasyim56_instaloader` Python module
│   ├── Hasyim56InstaloaderPlugin.kt        # Capacitor plugin `Hasyim56Instaloader`
│   ├── Hasyim56SubtitlePlugin.kt           # Capacitor plugin `Hasyim56Subtitle`
│   ├── Hasyim56FacebookMediaHelper.kt      # Facebook-specific extraction/format helper
│   └── Hasyim56TikTokMediaHelper.kt        # TikTok-specific extraction/format helper
│
├── floating/
│   ├── ShareIntentReceiver.kt              # Transparent ACTION_SEND trampoline (EXTRA_TEXT, EXTRA_SUBJECT, ClipData HTTPS fallback)
│   ├── OverlayPermissionManager.kt         # Wraps Settings.canDrawOverlays() & permission settings intent
│   ├── ClipboardLinkHandler.kt             # Foreground-only single clipboard read with dedup
│   ├── SocialLinkDetector.kt               # Multi-platform URL extractor with Unicode invisible-char & CJK/smart punctuation cleanup
│   ├── DownloadStateManager.kt             # Thread-safe StateFlow state machine isolated by normalizedUrl
│   ├── MediaDownloadHandler.kt             # Android DownloadManager gateway & platform subfolder routing
│   ├── FloatingPopupMediaController.kt     # Bridges floating overlay actions to MediaRepository & MediaDownloadHandler
│   ├── FloatingPopupManager.kt             # WindowManager overlay host (Legacy XML & ComposeView + API 31 blur-behind)
│   └── ui/
│       ├── FloatingUiConfig.kt             # FloatingUiVariant (LEGACY/ISLAND/GLASS_DOCK), surface styles, clamping & StateProjector
│       ├── FloatingUiSyncPrefs.kt          # Synchronous SharedPreferences mirror for frame-0 overlay render
│       ├── FloatingUiTokens.kt             # Minimalist monochrome dark/white liquid-glass color & border tokens
│       ├── OverlayLifecycleOwner.kt        # LifecycleOwner + ViewModelStoreOwner + SavedStateRegistryOwner for ComposeView overlays
│       ├── FloatingUiRenderers.kt          # Shared Compose renderers (Island, Glass Dock, Legacy preview)
│       └── FloatingUiSettingsSection.kt    # Settings customization panel with live interactive preview
│
├── subtitle/
│   ├── SubtitleManager.kt                  # 10-stage end-to-end AI Subtitle orchestrator (Whisper + TinyASR + Translate + FFmpeg)
│   ├── SubtitleJobManager.kt               # WorkManager enqueue (`ExistingWorkPolicy.REPLACE`), active URI tracking & state flow
│   ├── SubtitleWorker.kt                   # HiltWorker background runner with IPC throttling & ForegroundInfo
│   ├── audio/
│   │   ├── AudioExtractor.kt               # MediaExtractor + MediaCodec decoder (mono 16 kHz Float32 PCM)
│   │   └── PcmResampler.kt                 # Stereo→mono downmix, PCM16LE→Float32 normalization, resampling
│   ├── export/
│   │   └── SubtitleExporter.kt             # SubtitleFormatter (SRT/VTT/ASS) & UTF-8 sidecar file export
│   ├── ffmpeg/
│   │   └── FFmpegProcessor.kt              # FFmpegKit/FFprobeKit soft (`mov_text`) & hard (`ass`) processor with `h264_mediacodec` → `libopenh264` fallback
│   ├── model/
│   │   ├── SubtitleModels.kt               # WhisperModelId (5 Whisper + TINYASR_LIGHTWEIGHT), SubtitleSettings, SubtitlePipelineStage
│   │   └── ModelManager.kt                 # On-demand Whisper GGML HTTPS downloader (SHA-256, atomic `.part → .bin`, StatFs preflight)
│   ├── tinyasr/
│   │   ├── TinyAsrSpec.kt                  # Verified upstream commit, Apache-2.0 metadata, LFS sizes & SHA-256, ABIs, friendly error message
│   │   ├── TinyAsrNativeBridge.kt          # Safe `libinstaflow_tinyasr.so` loader, ABI diagnostics, JNI externals (incl. `tinylid`)
│   │   ├── TinyAsrBundleManager.kt         # Resumable HTTP Range/If-Range downloader, exponential backoff, GZIP validation
│   │   ├── TinyAsrEngine.kt                # Offline inference adapter, optional `tinylid` auto-detect, PCM sanitization, friendly errors
│   │   └── TinyAsrSegmentParser.kt         # JSON chunk parser with monotonic timestamp clamping to media duration
│   ├── translation/
│   │   └── TranslationEngine.kt            # Pluggable `TranslationEngine` interface + `MlKitTranslationEngine` (`EN <-> ID`)
│   └── whisper/
│       ├── WhisperNativeBridge.kt          # CPU feature check (`fphp`/`asimdhp`), loads `instaflow_whisper_v8fp16` → fallback `instaflow_whisper`
│       └── WhisperEngine.kt                # Single-threaded native executor, non-blocking `Channel(CONFLATED)` progress, `CancelToken`
│
└── ui/
    ├── components/
    │   ├── BrandHeading.kt                 # Branded InstaFlow header component
    │   ├── PlatformSwitcher.kt             # Platform selector (Instagram, YouTube, TikTok, Facebook)
    │   └── UpdateBanner.kt                 # Theme-adaptive GitHub update notification banner
    ├── navigation/
    │   ├── InstaFlowChrome.kt              # Bottom navigation bar & chrome shell
    │   └── InstaFlowNavigation.kt          # Navigation graph & routes
    ├── screens/
    │   ├── NativeSplashScreen.kt           # Frame-0 theme-matched splash screen
    │   ├── OnboardingScreen.kt             # First-run onboarding flow
    │   ├── HomeScreen.kt                   # URL input, paste, inspect preview, format selection, download trigger
    │   ├── DetailScreen.kt                 # Media details, playback/share, embedded `DetailAiSubtitleCard`
    │   ├── HistoryScreen.kt                # Download history list, filtering, retry/open/delete actions
    │   ├── SettingsScreen.kt               # Themes, biometric lock, Floating UI, AI Subtitle, storage, update check
    │   └── AiSubtitleSection.kt            # `AiSubtitleSettingsCard` & `DetailAiSubtitleCard` (guarded retry when native TinyASR unavailable)
    ├── state/
    │   └── MainViewModel.kt                # Central UI StateFlow hub coordinating repository, prefs, subtitles, updates
    └── theme/
        ├── Theme.kt                        # 5 Material 3 palettes (`PITCH_BLACK`, `SOFT_CHARCOAL`, `MINIMAL_WHITE`, `DARK_SILVER`, `VELORIS`)
        ├── ThemeSyncPrefs.kt               # Synchronous SharedPreferences mirror for frame-0 splash & overlay theme parity
        └── MochiComponents.kt              # Reusable themed surface/card/pill components
```

### 2.3 Native C++ & Rust Compatibility (`android-app/app/src/main/cpp/`)

| Path | Responsibility |
| :--- | :--- |
| `CMakeLists.txt` | Builds static `whisper.cpp v1.9.6` → `libinstaflow_whisper.so` (+ `libinstaflow_whisper_v8fp16.so` on `arm64-v8a`), and links prebuilt `tinyasr/prebuilt/${ABI}/libtinyasr.a` + `tinyasr_jni.cpp` → `libinstaflow_tinyasr.so` (16 KB ELF aligned; fails loudly if `REQUIRE_TINYASR=ON` and staticlib missing) |
| `whisper_jni.cpp` | Thread-safe JNI wrapper around `whisper.cpp` with `WhisperCancelToken` (`abort_callback`) and progress listener |
| `tinyasr_jni.cpp` | JNI wrapper matching exact upstream `tinyasr.h` & `tinylid.h`, Android big-core pinning (`sched_setaffinity`), chunked streaming decode, cancellation |
| `tinyasr/include/tinyasr.h` | Exact pinned upstream C API header (`c2e03f26442ab2e4b9e14c3919a85eede2f86d84`) |
| `tinyasr/include/tinylid.h` | Exact pinned upstream spoken language ID header (78 languages) |
| `tinyasr/rust_compat_tests/` | Standalone Rust crate (`Cargo.toml`, `src/lib.rs`, `tests/ffi_compat_test.rs`) verifying exact C ABI signatures, PCM normalization, GZIP magic, timestamp clamping, and Apache-2.0 metadata |

### 2.4 Embedded Python Modules (`android-app/app/src/main/python/`)

| Package | Files | Purpose |
| :--- | :--- | :--- |
| `hasyim56_ytdlp/` | `__init__.py`, `config_hasyim56.py`, `errors_hasyim56.py`, `adapter_hasyim56.py`, `engine_hasyim56.py`, `tiktok_hasyim56.py`, `facebook_hasyim56.py` | Chaquopy Python 3.11 wrapper over `yt-dlp==2026.12.12` supporting Instagram, YouTube, TikTok, and Facebook with typed error mapping and cooperative cancellation |
| `hasyim56_instaloader/` | `__init__.py`, `config_instaloader.py`, `errors_instaloader.py`, `adapter_instaloader.py`, `engine_instaloader.py` | Chaquopy Python 3.11 wrapper over `instaloader==4.16.1` for Instagram photo & carousel extraction |

### 2.5 Android Resources & Assets (`android-app/app/src/main/`)

- `AndroidManifest.xml` — Activities (`MainActivity`, `Hasyim56CapacitorBridgeActivity`, `ShareIntentReceiver`), permissions (`INTERNET`, `SYSTEM_ALERT_WINDOW`, notifications), `network_security_config.xml`.
- `assets/capacitor.config.json` — Bundled Capacitor runtime config copied for Android host.
- `assets/licenses/TINYASR_LICENSE_ATTRIBUTION.txt` — Bundled Apache-2.0 + Silero VAD MIT + YODAS v3 CC BY 3.0 attribution notice.
- `res/layout/` — `view_floating_popup.xml` (Legacy overlay), `notification_h56_download.xml`, `notification_h56_download_expanded.xml`, `notification_h56_status.xml`.
- `res/font/` — Bundled fonts (`bricolage_grotesque`, `dm_sans`, `fredoka`, `ibm_plex_mono`, `inter`, `jetbrains_mono`, `manrope`, `nunito`, `outfit`, `pixelify_sans`, `plus_jakarta_sans`, `sora`).
- `res/values/` & `res/values-night/` — `colors.xml`, `strings.xml`, `themes.xml`.
- `res/xml/` — `config.xml` (Capacitor), `network_security_config.xml` (cleartext blocked in release).

### 2.6 Android Tests (`android-app/app/src/test/` & `androidTest/`)

- **JVM Unit Tests (`test/kotlin/com/instaflow/hasyim56/`)** — 30 test files covering validators (IG/YT/TT/FB), `MediaRepository`, `MediaDownloadWorker`, `BiometricAuthManager`, `DuplicateContentDetector`, `Hasyim56YtDlpBridge`, `Hasyim56InstaloaderBridge`, `Hasyim56StreamMuxer`, Floating UI (clipboard, state, customization, cross-platform integration), GitHub update checker (`SemanticVersion`, `GitHubUpdateChecker`), and AI Subtitle (`SubtitleModelManager`, `PcmResampler`, `WhisperEngineAndManager`, `TinyAsrBundleManager`, `TinyAsrEngineAndParser`, `TinyAsrRegression`, `TranslationEngine`, `SubtitleExporter`, `SubtitleJobManager`, `FFmpegProcessor`).
- **Python Unit Tests (`test/python/`)** — `test_hasyim56_ytdlp.py`, `test_hasyim56_instaloader.py`, `test_hasyim56_tiktok.py`, `test_hasyim56_facebook.py`, `test_audit_regressions.py`.
- **Android Instrumentation Tests (`androidTest/kotlin/com/instaflow/hasyim56/`)** — `DownloadHistoryDaoTest.kt`, `InstaFlowUiTest.kt`, `FloatingPopupSettingsUiTest.kt`, `FloatingUiCustomizationUiTest.kt`, `FloatingCrossPlatformUiTest.kt`.

---

## 3. Web Workbench & Express API Server (`src/`, `server.ts`, `server/`)

```text
server.ts                              # Express entry point (port 3000): CORS, rate limit, /api/v1/*, Vite dev middleware / static dist/
server/
├── githubUpdateChecker.ts             # GitHub releases/tags checker with ETag cache & SemVer comparison
├── instaloaderEngine.ts               # Express router mounted at /api/v1/instaloader bridging tools/instaloader_bridge.py
└── repoMetadata.ts                    # Dynamic GitHub owner/repo detection (env → git remote → package.json → docs/workflows)

src/
├── main.tsx                           # React 19 DOM entry point
├── App.tsx                            # Workbench shell, 5-theme resolver, tabs, update banner
├── index.css                          # Tailwind v4 global styles & theme CSS custom properties
├── components/
│   ├── BrandHeading.tsx               # Branded heading matching Android theme tokens
│   ├── HomeView.tsx                   # URL input, inspection card, format chooser, download progress
│   ├── HistoryView.tsx                # Download history management
│   ├── InstaloaderSection.tsx         # Instagram photo/carousel extraction panel
│   ├── OnboardingView.tsx             # First-run onboarding view
│   ├── PlatformSwitcher.tsx           # Platform selector (Web preview: Instagram & YouTube)
│   ├── SettingsView.tsx               # Theme selector, subtitle preferences, update check
│   └── UpdateBanner.tsx               # Dismissible update alert banner
├── hooks/
│   └── useHasyim56YtDlp.ts            # React hook wrapping Capacitor Hasyim56YtDlp plugin events
├── plugins/
│   ├── hasyim56YtDlp.ts / .web.ts / .test.ts         # Capacitor plugin interface, web fallback, unit test
│   ├── hasyim56Instaloader.ts / .web.ts              # Instaloader Capacitor plugin interface & web fallback
│   ├── hasyim56Subtitle.ts / .web.ts / .test.ts      # AI Subtitle Capacitor plugin interface, web fallback, unit test
│   └── tinyAsr.test.ts                               # TinyASR catalog, C API header, Apache-2.0 & helper tests
├── types/
│   └── media.ts                       # Shared TypeScript interfaces for API, jobs, errors & media metadata
└── utils/
    ├── instagramUrl.ts / .test.ts     # Instagram HTTPS URL validation & tests
    ├── youtubeUrl.ts / .test.ts       # YouTube HTTPS URL validation & tests
    ├── semver.ts / .test.ts           # SemVer 2.0.0 parsing & comparison & tests
    └── tinyAsrCompat.ts               # Pure TS TinyASR spec, LFS sizes/hashes, URL/GZIP/timestamp helpers
```

> **Note:** `public/` contains static branding images (`public/assets/branding/`) and offline TTF fonts (`public/fonts/`). `public/assets/branding/` stores design reference snapshots.

---

## 4. Go Backend Service (`backend/`)

```text
backend/
├── go.mod                             # Module `github.com/instaflow/backend` (Go 1.26.0, zero external deps)
├── Dockerfile                         # Multi-stage build (golang:1.26-alpine → alpine:3.25 + ffmpeg, non-root user)
├── cmd/server/
│   └── main.go                        # Entry point: config load, TLS 1.2+ option, graceful SIGINT/SIGTERM shutdown
└── internal/
    ├── auth/
    │   └── biometric.go / _test.go    # Biometric device registration, challenge issuance, signed token verification
    ├── config/
    │   └── config.go                  # Strict validated environment configuration loader
    ├── domain/
    │   └── models.go                  # Typed DTOs & standardized ErrorCode constants
    ├── handler/
    │   └── handlers.go / _test.go     # HTTP net/http mux handlers + API integration/security tests
    ├── media/
    │   └── ffmpeg.go                  # exec.CommandContext FFmpeg/FFprobe wrapper (no shell interpolation)
    ├── middleware/
    │   └── middleware.go              # slog structured logging, CORS allowlist, RPM rate limiter, panic recovery
    ├── service/
    │   ├── download_manager.go        # Bounded worker semaphore, retry, cancellation, file confinement
    │   └── instagram_resolver.go      # Meta Graph oEmbed resolver + public preview fallback
    ├── store/
    │   └── job_store.go               # Thread-safe in-memory job & history store with cancel registry
    └── validator/
        └── instagram_url.go / _test.go # Strict Instagram HTTPS URL & SSRF guard + tests
```

---

## 5. Automation Scripts (`tools/`), Root Tests (`tests/`) & CI/CD (`.github/`)

| Path | Responsibility |
| :--- | :--- |
| `tools/build_tinyasr_android.sh` | Clones pinned `dkaraush/tinyasr`, cross-compiles `libtinyasr.a` via Rust + NDK r27 for `arm64-v8a`, `armeabi-v7a`, `x86_64`, and verifies all 16 exported C API symbols |
| `tools/verify_apk.sh` | Verifies APK ZIP integrity, `apksigner` signature, 4-byte & 16 KB `zipalign`, `aapt2` badging, ELF `PT_LOAD` 16 KB alignment, and optional `REQUIRE_TINYASR_SO=1` ABI checks |
| `tools/install_instaloader.sh` | Installs isolated Python virtualenv for web/Express Instaloader engine |
| `tools/instaloader_bridge.py` | Python CLI bridge called by `server/instaloaderEngine.ts` |
| `tools/check_and_update_deps.sh` | Validates offline branding assets, Gradle version catalog stability & security audit |
| `tools/update-dependencies.sh` | Multi-ecosystem dependency audit/dry-run/apply script with timestamped backup & rollback |
| `tools/dep_compatibility_audit.py` | Ecosystem compatibility, EOL & security auditor used by `.github/workflows/deps-update.yml` |
| `tools/update_download_badge.py` | Aggregates GitHub Release `debug.apk` download counts into `.github/badges/total-downloads.svg` |
| `tools/ai_clear_export.py` | Optional clean-export ZIP builder invoked by `.github/workflows/ai-cleared.yml` |
| `tests/api.test.ts` | Express API, FFmpeg, cancellation/retry, and security integration tests |
| `tests/instaloader.test.ts` | Instaloader Express router & failure-safety tests |
| `tests/updateChecker.test.ts` | GitHub update checker cache, ETag 304, fallback & rate-limit tests |
| `tests/test_*.py` | Unit tests for `ai_clear_export`, `dep_compatibility_audit`, `generate_gallery`, `update_download_badge` |
| `.github/workflows/ci.yml` | Full CI/CD pipeline (`web-api`, `go-backend`, `android-app`, Rust TinyASR, `debug.apk` release & badge) |
| `.github/workflows/deps-update.yml` | Scheduled weekly dependency maintenance & compatibility audit |
| `.github/workflows/update-download-badge.yml` | Periodic cumulative download counter SVG updater |
| `.github/workflows/update-screenshot-gallery.yml` | Auto-regenerates `docs/screenshots/README.md` on image changes |
| `.github/workflows/ai-cleared.yml` | Manual clean-export workflow |
| `.github/badges/` | Local SVG badges rendered in root `README.md` (`release-debug-apk.svg`, `total-downloads.svg`) |
