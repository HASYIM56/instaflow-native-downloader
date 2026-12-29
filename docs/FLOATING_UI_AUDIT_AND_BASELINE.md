[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# InstaFlow — Floating UI & Dependency Audit + Baseline Report

> **Status:** Historical Baseline (`2026-12-24`) · Versi stack aktual saat ini telah diperbarui (`Go 1.26.0`, `Hilt 2.55`, `OkHttp 4.12.1`, `Retrofit 2.12.0`, `@capacitor/* 8.7.2`, DSL `kotlin.compilerOptions`). Lihat [`ARCHITECTURE.md`](./ARCHITECTURE.md) dan [`FLOATING_UI_CUSTOMIZATION_GUIDE.md`](./FLOATING_UI_CUSTOMIZATION_GUIDE.md).

Generated: 2026-12-24  
Scope: Pre-implementation full repository audit, architecture mapping, dependency health review, planned file list, risk matrix, and baseline verification results.

---

## 1. Repository Architecture Map

| Layer | Directory / Entry Point | Stack & Responsibilities |
| :--- | :--- | :--- |
| **Native Android App** | `android-app/app/src/main/kotlin/com/instaflow/hasyim56/` | Kotlin 2.0.21, Jetpack Compose (Material 3, BOM `2024.11.00`), Hilt 2.52, Room 2.6.1, DataStore 1.1.1, WorkManager 2.10.0, BiometricPrompt, Coil 2.7.0, OkHttp 4.12.0, Retrofit 2.11.0 |
| **Embedded Python Engine** | `android-app/app/src/main/python/hasyim56_ytdlp/` | Chaquopy 17.2.0 (Python 3.11) running `yt-dlp` (Instagram, YouTube, TikTok, Facebook) and `instaloader` (Instagram photos/carousels) |
| **Capacitor Bridge** | `capacitor.config.ts`, `Hasyim56CapacitorBridgeActivity.kt`, `src/plugins/` | Capacitor 8.7.1 (`Hasyim56YtDlpPlugin`, `Hasyim56InstaloaderPlugin`, `Hasyim56SubtitlePlugin`) |
| **Native C++ / JNI** | `android-app/app/src/main/cpp/` | CMake 3.22.1, NDK `27.2.12479018`, `whisper_jni.cpp` + ML Kit Translate + `ffmpeg-kit-16kb` |
| **Web Preview & API Server** | `src/`, `server.ts`, `package.json` | React 19, Vite 8.3, Tailwind CSS 4.3, Express 4.21, `tsx` (uses `bun.lock`) |
| **Go Backend** | `backend/` (`go.mod`: Go 1.23.0) | Stdlib-only HTTP backend mirroring API contract |
| **Automation / Tooling** | `tools/` | `check_and_update_deps.sh`, `verify_apk.sh`, `install_instaloader.sh`, `update_download_badge.py`, `ai_clear_export.py` |

---

## 2. Existing (Legacy) Floating UI Mapping

| Component | Path | Role & Contracts (Preserved Unchanged) |
| :--- | :--- | :--- |
| **Entry Point (Share)** | `floating/ShareIntentReceiver.kt` | Transparent `ACTION_SEND` trampoline (`text/plain`). Reads `floatingPopupEnabled`, calls `floatingPopupManager.showForLink(link, autoInspect = true)`, or forwards to `MainActivity`. |
| **Entry Point (Settings)** | `MainActivity.kt` → `SettingsScreen.kt` | Calls `floatingPopupManager.showControlCenter(homeState.urlInput)` and `overlayPermissionManager.openOverlayPermissionSettings()`. |
| **Permission Manager** | `floating/OverlayPermissionManager.kt` | Wraps `Settings.canDrawOverlays()` and `ACTION_MANAGE_OVERLAY_PERMISSION` (`SYSTEM_ALERT_WINDOW`). |
| **Clipboard Detector** | `floating/ClipboardLinkHandler.kt` | Privacy-compliant foreground-only single clipboard read. No background listeners. |
| **URL Detector** | `floating/SocialLinkDetector.kt` | Validates & deduplicates Instagram, YouTube, TikTok, and Facebook HTTPS URLs. |
| **State Machine** | `floating/DownloadStateManager.kt` | Thread-safe `StateFlow<FloatingPopupUiState>` (`Hidden`, `Detected`, `Inspecting`, `Ready`, `Loading`, `Downloading`, `Success`, `Error`). |
| **Media Controller** | `floating/FloatingPopupMediaController.kt` | Connects floating UI to `MediaRepository` (Room + WorkManager + Chaquopy/API) and `MediaDownloadHandler`. |
| **Direct Handler** | `floating/MediaDownloadHandler.kt` | `DownloadManager` gateway for direct media URLs with platform subfolder routing (`InstaFlow`, `InstaFlow/Youtube`, `InstaFlow/TikTok`, `InstaFlow/Facebook`). |
| **Legacy Overlay Renderer** | `floating/FloatingPopupManager.kt` + `res/layout/view_floating_popup.xml` | XML `LinearLayout` overlay attached to `WindowManager` (`TYPE_APPLICATION_OVERLAY`, `FLAG_NOT_FOCUSABLE` default, dynamic focus toggling for `EditText`, drag handle, inline formats `ScrollView`, minimize row, Coil thumbnails, `ThemeSyncPrefs` palette). |
| **Persistence** | `core/datastore/UserPreferencesStore.kt` + `ui/theme/ThemeSyncPrefs.kt` | DataStore (`instaflow_prefs`) for async app state + synchronous `SharedPreferences` mirror (`instaflow_theme_sync`) for frame-0 cold start/overlay rendering. |

**Key Architectural Observations:**
- `FloatingPopupManager` has a Hilt `@Inject` 6-parameter constructor; adding optional configuration injection via `FloatingUiSyncPrefs` (synchronous `SharedPreferences` mirror backed by DataStore `UserPreferencesStore`) avoids breaking any existing caller or test.
- Legacy XML renderer (`R.layout.view_floating_popup`) must remain 100% intact and selectable as `FloatingUiVariant.LEGACY`.
- New Compose overlay renderers (`ISLAND` and `GLASS_DOCK`) will attach via `ComposeView` with a dedicated `OverlayLifecycleOwner` (`LifecycleOwner`, `ViewModelStoreOwner`, `SavedStateRegistryOwner`) — no new Gradle dependencies needed.
- On Android 12+ (API 31+), `WindowManager.LayoutParams.FLAG_BLUR_BEHIND` + `blurBehindRadius` (gated by `windowManager.isCrossWindowBlurEnabled`) provides genuine hardware cross-window liquid-glass blur, with smooth translucent glass + specular hairline fallback on API 26–30.

---

## 3. Dependency Health & Compatibility Audit

| Ecosystem | Dependency | Current | Status / Official Finding | Action Recommendation |
| :--- | :--- | :--- | :--- | :--- |
| **Android Build** | AGP | `8.13.0` | Compatible with Chaquopy `17.2.0` (`7.3.x–9.5.x`) and Gradle `8.14.3` | Keep |
| **Android Build** | Kotlin / KSP | `2.0.21` / `2.0.21-1.0.28` | **Deprecated DSL warning**: `android.kotlinOptions { jvmTarget = "21" }` deprecated in Kotlin 2.0 (error in Kotlin 2.2+). | Plan migration to `kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_21) } }` when upgrading Kotlin |
| **Compose** | `compose-bom` | `2024.11.00` | Stable with Kotlin `2.0.21` & `compileSdk 36`. Newer 2026 BOMs (`2026.11.01+`) require Kotlin `2.2+` & `compileSdk 37.1`. | **Do NOT force-bump** independently |
| **Chaquopy** | `com.chaquo.python` | `17.2.0` | Latest stable release; requires `minSdk >= 24` (project uses `26`) | Keep |
| **Python (Chaquopy)** | `yt-dlp`, `instaloader`, etc. | Unpinned in `build.gradle.kts` | Unpinned `pip { install(...) }` reduces reproducibility. Official `yt-dlp` releases monthly; `instaloader` latest stable is `v4.16.1`. | Audit & optionally pin via `tools/update-dependencies.sh`; **never** self-update pip in Android runtime |
| **Jetpack** | `room` | `2.6.1` | Latest stable line is `2.7.2` (requires KSP match) | Defer to full Gradle-verified upgrade window |
| **DI** | `hilt` | `2.52` | Latest stable line is `2.56.2` | Defer to full Gradle-verified upgrade window |
| **Capacitor / Web** | `@capacitor/*` | `8.7.1` | Current v8 major (Node 22+, Java 21) | Keep |
| **Web Lockfile** | `bun.lock` vs `package-lock.json` | `bun.lock` present, no `package-lock.json` | Existing `tools/check_and_update_deps.sh` expects `package-lock.json` and exits 1 without it | New `tools/update-dependencies.sh` handles both `bun.lock` and `package-lock.json` cleanly |
| **Native Media** | `ffmpeg-kit-16kb` | `6.1.1` | Third-party 16KB-page-aligned fork (`com.moizhassan.ffmpeg`) | Verify release notes before upgrading |
| **Go Backend** | `go 1.23.0` | stdlib only | Zero third-party Go modules | Verify with `go test -race ./...` in Go host |

---

## 4. Baseline Test & Toolchain Results (Before Changes)

- **Toolchains detected**:
  - Available: `node`, `npm`, `bun`, `python3`, `git`
  - **Not installed in this container**: `java`, `gradle` (Android SDK), `go`
- **Baseline results**:
  - `npm test`: **18/18 passed** (3.98s)
  - `python3 -m unittest discover -s android-app/app/src/test/python -p "test_*.py"`: **75/75 passed** (15.70s)
  - `python3 -m unittest discover -s tests -p "test_*.py"`: **22/22 passed** (0.065s)

---

## 5. Planned File Changes & Risk Matrix

### New Files
1. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/floating/ui/FloatingUiConfig.kt` — `FloatingUiVariant` (`LEGACY`, `ISLAND`, `GLASS_DOCK`), `FloatingUiSurfaceStyle` (`AUTO`, `DARK`, `LIGHT`), `FloatingUiConfig`, clamping/validation helpers.
2. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/floating/ui/FloatingUiSyncPrefs.kt` — Synchronous `SharedPreferences` mirror matching `ThemeSyncPrefs` pattern for frame-0 overlay attach.
3. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/floating/ui/OverlayLifecycleOwner.kt` — Clean Compose lifecycle/saved-state host for `WindowManager` `ComposeView`.
4. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/floating/ui/FloatingUiTokens.kt` — Minimalist dark/white liquid glass color/border/highlight tokens driven by `transparency`, `blurRadius`, and `surfaceStyle`.
5. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/floating/ui/FloatingUiRenderers.kt` — Shared Compose renderers: `FloatingIslandRenderer` (from `instaflow_floating_ui1_de48f75e.html`), `FloatingGlassDockRenderer` (from `instaflow_ui_floating2_efe11a14.html` with bottom bulge + hide `—` button + animated top mini pill), and `FloatingLegacyPreviewCard` (interactive preview mirroring legacy XML structure), plus unified `FloatingUiOverlayRenderer` entry point.
6. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/floating/ui/FloatingUiSettingsSection.kt` — Modular Settings UI section (variant selector, live interactive preview rendered with the real Compose renderer, transparency slider, blur slider, surface style selector, interactive sample state selector & collapse/expand toggle).
7. `android-app/app/src/test/kotlin/com/instaflow/hasyim56/floating/FloatingUiCustomizationTest.kt` — Comprehensive JVM unit & integration tests (variant selection, clamping, persistence round-trip, state projection, legacy compatibility, regression).
8. `android-app/app/src/androidTest/kotlin/com/instaflow/hasyim56/FloatingUiCustomizationUiTest.kt` — Compose UI tests across screen widths & dark/light themes (preview sync, slider callbacks, collapse/expand Glass Dock interaction, legacy card preserved).
9. `tools/update-dependencies.sh` — Executable multi-ecosystem dependency audit & safe updater (`--audit`, `--dry-run`, `--apply`, backup/rollback, report generation).
10. `docs/FLOATING_UI_CUSTOMIZATION_GUIDE.md` — Final implementation, architecture, preview, config, script usage, and verification report.

### Minimally Modified Existing Files
1. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/domain/model/MediaModels.kt` — Add `floatingUiConfig: FloatingUiConfig = FloatingUiConfig()` default property on `UserPreferences` (100% backward compatible).
2. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/core/datastore/UserPreferencesStore.kt` — Persist & mirror `FloatingUiConfig` fields via DataStore + `FloatingUiSyncPrefs`.
3. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/ui/state/MainViewModel.kt` — Add `updateFloatingUiConfig`, `setFloatingUiVariant`, `setFloatingUiOpacity`, `setFloatingUiBlur`, `setFloatingUiSurfaceStyle`.
4. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/ui/screens/SettingsScreen.kt` — Embed `FloatingUiSettingsSection` inside the Floating Popup section (all existing switches/buttons/testTags preserved).
5. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/MainActivity.kt` — Pass Floating UI customization callbacks to `SettingsScreen`.
6. `android-app/app/src/main/kotlin/com/instaflow/hasyim56/floating/FloatingPopupManager.kt` — Add isolated Compose overlay host path when `config.variant != FloatingUiVariant.LEGACY`; keep **100% of legacy XML code path untouched** when `LEGACY` is selected!

### Risk Assessment & Mitigation
- **Risk 1: Breaking legacy floating UI or existing `FloatingPopupSettingsUiTest`.**  
  *Mitigation*: Default `FloatingUiVariant.LEGACY` preserves exact prior behavior; all existing testTags (`floating_popup_switch`, `grant_overlay_permission_button`, `launch_floating_popup_button`, `clipboard_detection_switch`, `check_clipboard_now_button`) and XML IDs (`h56_popup_*`) remain untouched.
- **Risk 2: Compose overlay crash/leak in `WindowManager` (`ViewTreeLifecycleOwner not found`).**  
  *Mitigation*: Dedicated `OverlayLifecycleOwner` calls `handleLifecycleEvent` (`ON_CREATE`→`ON_RESUME` on attach, `ON_PAUSE`→`ON_DESTROY` on detach), calls `viewModelStore.clear()`, and disposes `ComposeView` composition cleanly.
- **Risk 3: Cross-window blur unsupported on API < 31 or disabled in OEM battery saver.**  
  *Mitigation*: Check `Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && wm.isCrossWindowBlurEnabled`; always pair blur with calibrated translucent glass fill + hairline border + top specular highlight so visual polish holds on every Android 8–16 device.
- **Risk 4: No `java`/`gradle` in container.**  
  *Mitigation*: Audit imports, API signatures, and Compose parameters manually with utmost precision; run all available test suites (Node/npm, Python Android, Python root, shell script dry-run/tests); transparently report Android Gradle build as requiring JDK 21 + Android SDK host or CI runner.
