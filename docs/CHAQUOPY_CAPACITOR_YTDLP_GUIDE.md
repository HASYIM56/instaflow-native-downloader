# InstaFlow — Embedded `yt-dlp` Integration Guide (Capacitor v8 + Kotlin + Chaquopy `hasyim56`)

## 1. Layered Architecture Overview

```text
Frontend TypeScript / React (src/plugins/hasyim56YtDlp.ts, src/hooks/useHasyim56YtDlp.ts)
        │  Capacitor v8 Bridge (registerPlugin('Hasyim56YtDlp') + notifyListeners)
        ▼
Custom Capacitor Plugin (com.instaflow.app.capacitor.hasyim56.Hasyim56YtDlpPlugin)
        │  Async Coroutines + EventSink + SAF ActivityCallback
        ▼
Native Kotlin Service (com.instaflow.app.capacitor.hasyim56.Hasyim56YtDlpService)
        │  Concurrency Guard · Timeouts · Cancellation · Hasyim56StorageManager (SAF / MediaStore)
        ▼
Chaquopy Python Runtime (Hasyim56ChaquopyRuntime -> Python.start + Python.getInstance)
        │  app/src/main/python/hasyim56_ytdlp/
        ▼
Embedded yt-dlp Engine (engine_hasyim56.py, adapter_hasyim56.py, config_hasyim56.py, errors_hasyim56.py)
```

All existing application features (`MainActivity` Jetpack Compose UI, `MediaRepositoryImpl`, `MediaDownloadWorker`, Express `server.ts`, and Golang `backend/`) remain intact and functional. `Hasyim56CapacitorBridgeActivity` hosts the Capacitor v8 WebView bridge alongside `MainActivity`.

Every plugin element carries the `hasyim56` identifier (`Hasyim56YtDlp`, `com.instaflow.app.capacitor.hasyim56`, `hasyim56_ytdlp`, `pluginSignature: "hasyim56"`, and event names `hasyim56_status`, `hasyim56_progress`, `hasyim56_stage`, `hasyim56_result`, `hasyim56_error`).

---

## 2. Folder Structure

```text
├── capacitor.config.ts
├── src/
│   ├── plugins/
│   │   ├── hasyim56YtDlp.ts
│   │   ├── hasyim56YtDlp.web.ts
│   │   └── hasyim56YtDlp.test.ts
│   └── hooks/
│       └── useHasyim56YtDlp.ts
└── android-app/
    ├── build.gradle.kts
    ├── settings.gradle.kts
    ├── gradle.properties
    ├── gradle/libs.versions.toml
    └── app/
        ├── build.gradle.kts
        ├── proguard-rules.pro
        └── src/
            ├── main/
            │   ├── AndroidManifest.xml
            │   ├── assets/capacitor.config.json
            │   ├── python/hasyim56_ytdlp/
            │   │   ├── __init__.py
            │   │   ├── config_hasyim56.py
            │   │   ├── errors_hasyim56.py
            │   │   ├── adapter_hasyim56.py
            │   │   └── engine_hasyim56.py
            │   └── kotlin/com/instaflow/app/capacitor/hasyim56/
            │       ├── Hasyim56ChaquopyRuntime.kt
            │       ├── Hasyim56StorageManager.kt
            │       ├── Hasyim56YtDlpService.kt
            │       ├── Hasyim56YtDlpPlugin.kt
            │       └── Hasyim56CapacitorBridgeActivity.kt
            └── test/
                ├── kotlin/com/instaflow/app/Hasyim56YtDlpBridgeTest.kt
                └── python/test_hasyim56_ytdlp.py
```

---

## 3. Gradle, Chaquopy & Capacitor v8 Configuration

- **Chaquopy Version**: `17.2.0` (compatible with AGP `7.3`–`9.5`, Python `3.10`–`3.15`, `minSdk >= 24`).
- **Project AGP / SDK**: AGP `8.13.0` (Gradle `8.14.3`), `minSdk = 26`, `compileSdk = 36`, `targetSdk = 35`, `JavaVersion.VERSION_21` (required by `@capacitor/android@8.7.1`).
- **Python Runtime**: `version = "3.11"` (required by `yt-dlp >= 2026.x` which specifies `requires_python >= 3.11`).
- **ABI Filters**: `arm64-v8a`, `armeabi-v7a`, `x86_64`.

---

## 4. `yt-dlp` Android Dependency Audit & Honest Constraints

| Package / Binary | Status on Android (Chaquopy 3.11) | Resolution / Constraint |
| :--- | :--- | :--- |
| `yt-dlp` | Compatible (`py3-none-any`) | Installed via `pip { install("yt-dlp") }` |
| `certifi`, `requests`, `urllib3`, `mutagen`, `websockets` | Compatible (pure Python wheels) | Installed via Chaquopy `pip` |
| `pycryptodomex`, `brotli` | Compatible via Chaquopy `pypi-13.1` `cp311` Android wheels | Prebuilt `.whl` available for `arm64-v8a`, `armeabi-v7a`, `x86_64` |
| `curl_cffi` | **Incompatible out-of-the-box** | Requires native `libcurl` + `BoringSSL` NDK cross-compilation; intentionally omitted (`404` on Chaquopy wheel index). Standard Python TLS + `certifi` is used. |
| `ffmpeg` / `ffprobe` | **External native binary (not a pip package)** | Not bundled in APK by default; `config_hasyim56.py` selects progressive/muxed MP4 or M4A streams when `ffmpeg` is absent and auto-detects `libffmpeg.so` or `filesDir/hasyim56_bin/ffmpeg` if supplied. `validateEnvironment()` reports `ffmpegAvailable: false` honestly when absent. |
| `deno` / `node` (`yt-dlp-ejs`) | **External JS runtime not bundled** | Not required for basic public Instagram extraction; JS challenge solvers remain unavailable without a bundled JS binary. |

**Compliance**: Only public/authorized HTTPS Instagram URLs (`instagram.com`, `www.instagram.com`, `m.instagram.com`, `instagr.am`, `www.instagr.am`) are accepted; authentication bypass, paywall bypass, DRM circumvention, and desktop browser cookie scraping (`cookiesfrombrowser`) are explicitly disabled.

---

## 5. Scoped Storage, SAF & Minimum Permissions

- Uses **Android Storage Access Framework (`Intent.ACTION_OPEN_DOCUMENT_TREE`)** via `pickStorageDirectory()` + `DocumentFile` persisted URI permissions when the user chooses a custom output folder.
- Falls back to **Scoped `MediaStore`** (`IS_PENDING = 1` atomic writes into `Movies/InstaFlow` or `Music/InstaFlow` on API 29+) via `MediaStoreSaver`.
- Staging work happens inside app-private `context.filesDir/hasyim56_ytdlp_work` (no `MANAGE_EXTERNAL_STORAGE` or broad storage permissions required).

---

## 6. Build APK & AAB Steps

```bash
# 1. Install web + Capacitor v8 dependencies and build web bundle
npm install
npm run build
npx cap copy android

# 2. Run Python & Web/TS test suites
python3 -m unittest discover -s android-app/app/src/test/python -p "test_*.py" -v
npm run lint
npm test

# 3. Build Android APK & Release AAB (requires JDK 21, Python 3.11, Android SDK 36)
cd android-app
./gradlew testDebugUnitTest lintDebug --no-daemon
./gradlew assembleDebug assembleRelease bundleRelease --no-daemon
```

---

## 7. Integration & Release Validation Checklist

1. **Cold Start**: `InstaFlowApp.onCreate()` calls `Hasyim56ChaquopyRuntime.ensureStarted(this)` once behind `initLock`.
2. **Python Initialization**: `Python.isStarted()` guard prevents duplicate `Python.start(...)`; `Hasyim56YtDlp.initialize()` succeeds cleanly.
3. **Module Import**: `Python.getInstance().getModule("hasyim56_ytdlp.engine_hasyim56")` resolves all exported functions.
4. **Dependency Availability**: `validateEnvironment()` verifies `yt_dlp`, `certifi`, writable sandbox storage, and accurately reports `ffmpegAvailable` and `curl_cffi` limitations.
5. **Network Failure**: `classify_ytdlp_exception_hasyim56` maps DNS/TLS/connection failures to retryable `NETWORK_ERROR` and emits `hasyim56_error`.
6. **Cancellation**: `cancelProcessing({ jobId })` cancels the Kotlin coroutine and sets `cancel_job_hasyim56(jobId)` checked by yt-dlp's `progress_hooks`.
7. **Concurrent Requests**: `Hasyim56YtDlpService` enforces `maxConcurrentJobs` (`CONCURRENCY_LIMIT`) and isolates job state in `ConcurrentHashMap`.
8. **Storage Access**: `Hasyim56StorageManager` validates SAF `DocumentFile` tree URI permissions or writes atomically to `MediaStore` (`IS_PENDING`).
9. **ABI Compatibility**: `ndk.abiFilters` packages `arm64-v8a`, `armeabi-v7a`, and `x86_64` Chaquopy Python 3.11 binaries.
10. **Release Build (R8/Minify)**: `proguard-rules.pro` keeps `com.chaquo.python.**`, `com.instaflow.app.capacitor.hasyim56.**`, and Capacitor `@CapacitorPlugin` / `@PluginMethod` annotations.
