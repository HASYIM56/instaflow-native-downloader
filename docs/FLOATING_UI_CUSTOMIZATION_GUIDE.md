[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# Floating UI Customization — Implementation Guide

## Overview

InstaFlow Native Downloader now includes a modular **Floating UI Customization** system inside **Settings -> Floating Popup & Link Detection**. Users can switch between the original **Legacy** floating overlay (preserved completely untouched as the default) and two minimalist monochrome liquid-glass floating designs derived faithfully from the attached design references:

| Variant ID | Label | Reference | Overlay Host |
| :--- | :--- | :--- | :--- |
| `legacy` | **Legacy** *(default)* | Original `res/layout/view_floating_popup.xml` | Existing native XML `WindowManager` view (100% preserved) |
| `island` | **Media Island** | `instaflow_floating_ui1_de48f75e.html` | Shared Compose `FloatingIslandRenderer` via `ComposeView` |
| `glass_dock` | **Glass Dock** | `instaflow_ui_floating2_efe11a14.html` | Shared Compose `FloatingGlassDockRenderer` via `ComposeView` |

---

## Architecture & Separation of Concerns

```text
android-app/app/src/main/kotlin/com/instaflow/hasyim56/floating/ui/
├── FloatingUiConfig.kt          # Config enums, clamped defaults, RenderModel & FloatingUiStateProjector
├── FloatingUiSyncPrefs.kt       # Synchronous SharedPreferences mirror ("instaflow_floating_ui_sync")
├── FloatingUiTokens.kt          # Minimalist monochrome dark/white liquid-glass tokens & palette resolver
├── OverlayLifecycleOwner.kt     # Lightweight Lifecycle/ViewModelStore/SavedStateRegistry host for ComposeView
├── FloatingUiRenderers.kt       # FloatingUiOverlayRenderer, Island, Glass Dock & Legacy preview renderers
└── FloatingUiSettingsSection.kt # Settings controls + interactive live preview using real renderers
```

### Persistence
- **DataStore (`UserPreferencesStore.kt`)** keys:
  - `floating_ui_variant` (`"legacy"` | `"island"` | `"glass_dock"`)
  - `floating_ui_opacity` (`0.45f` .. `0.98f`, default `0.86f`)
  - `floating_ui_blur_dp` (`0` .. `48`, default `32`)
  - `floating_ui_surface_style` (`"auto"` | `"dark"` | `"light"`)
- **Synchronous Mirror (`FloatingUiSyncPrefs.kt`)**: matches the existing `ThemeSyncPrefs` pattern so `WindowManager` overlays attach with the user's chosen design on frame 0 without blocking or changing `FloatingPopupManager`'s Hilt constructor signature.
- **Model (`MediaModels.kt`)**: added `val floatingUiConfig: FloatingUiConfig = FloatingUiConfig()` default property to `UserPreferences`.
- **ViewModel (`MainViewModel.kt`)**: exposes `updateFloatingUiConfig`, `setFloatingUiVariant`, `setFloatingUiOpacity`, `setFloatingUiBlur`, and `setFloatingUiSurfaceStyle`.

### Interactive Live Preview Parity
`FloatingUiSettingsSection` renders the **exact same `FloatingUiOverlayRenderer`** composable used by `FloatingPopupManager` for `ComposeView` overlays — never static images. Users can:
- Switch between **Legacy**, **Island**, and **Glass Dock**.
- Preview realistic sample states (**Downloading**, **Ready**, **Saved**, **Idle**).
- Test the **Glass Dock** animated collapse into the top-edge **mini pill** and expand back directly inside the preview.
- Adjust **Surface Style** (`Auto`, `Dark`, `Light`), **Surface Opacity** (`45%–98%`), and **Glass Blur Intensity** (`0–48 dp`).

### Platform Blur Behavior
- On **Android 12+ (API 31+)**, `FloatingPopupManager` enables `WindowManager.LayoutParams.FLAG_BLUR_BEHIND` and sets `blurBehindRadius` (in pixels) only when `windowManager.isCrossWindowBlurEnabled == true`.
- On **Android 11 and below** (or when system cross-window blur is disabled), the renderer gracefully falls back to clean translucent frosted glass without crashing or wasting resources.

---

## Backwards Compatibility Guarantees

- Default variant is **`LEGACY`**, preserving existing upgrade behavior.
- `res/layout/view_floating_popup.xml` and all `h56_popup_*` IDs are completely unchanged.
- Existing `FloatingPopupSettingsUiTest` testTags (`floating_popup_switch`, `grant_overlay_permission_button`, `launch_floating_popup_button`, `clipboard_detection_switch`, `check_clipboard_now_button`) are completely preserved.
- Download pipelines for **Instagram**, **Instaloader**, **YouTube**, **TikTok**, and **Facebook**, background WorkManager workers, notifications, storage paths, FFmpeg, Python bridge, and API signatures were **not modified**.
- Zero new Gradle dependencies were added (`ComposeView`, `LifecycleRegistry`, `ViewModelStore`, and `SavedStateRegistryController` are already bundled).

---

## Automated Dependency Audit & Update Script

Script location: `tools/update-dependencies.sh` (executable).

```bash
# Read-only audit (default)
./tools/update-dependencies.sh --audit --report docs/DEPENDENCY_AUDIT_REPORT.md

# Preview planned changes without modifying files
./tools/update-dependencies.sh --dry-run

# Apply semver-compatible stable updates with backup, validation gate & auto-rollback
./tools/update-dependencies.sh --apply
```

### Guardrails
- Rejects `alpha`, `beta`, `rc`, `dev`, `nightly`, `snapshot`, `preview`, and `canary` versions.
- Detects both `bun.lock` and `package-lock.json`.
- Checks Android Kotlin/Compose/AGP/Chaquopy coupling and flags deprecations (`kotlinOptions` in `build.gradle.kts`) and unpinned Python packages (`yt-dlp`, `instaloader`).
- Queries official GitHub Releases and PyPI JSON APIs for `yt-dlp` and `instaloader` — never injects runtime `pip` self-updates into the Android app.
- Creates timestamped backups under `.dep-backups/<timestamp>/` and automatically rolls back if any validation command fails.

See `docs/DEPENDENCY_AUDIT_REPORT.md` for the live audit snapshot generated during this task.

---

## Test Suites Added

1. **JVM Unit & Integration Tests:** `android-app/app/src/test/kotlin/com/instaflow/hasyim56/floating/FloatingUiCustomizationTest.kt`
   - Default `UserPreferences` legacy safety
   - `FloatingUiVariant.fromId` and `FloatingUiSurfaceStyle.fromId` parsing & fallback
   - Opacity/blur clamping and `NaN` / `Infinity` sanitization
   - `Auto` / `Dark` / `Light` surface resolution & API 31 cross-window blur boundary
   - `FloatingGlassPalette` dark/light contrast & opacity fidelity
   - `FloatingUiStateProjector` coverage for all 8 `FloatingPopupUiState` states across IG, YT, TT, and FB
   - Sample preview model alignment with HTML references
   - `DownloadStateManager` format selection & transition regression check
2. **Compose UI Tests:** `android-app/app/src/androidTest/kotlin/com/instaflow/hasyim56/FloatingUiCustomizationUiTest.kt`
   - Variant switching live preview sync & callback dispatch
   - Sample preview state switcher
   - Glass Dock hide button -> mini pill -> expand animation
   - Compact `320dp` width layout & dark/light theme rendering
   - Coexistence of legacy Settings controls and testTags alongside customization

---

## Verification Results & Environment Limitations

| Check | Status |
| :--- | :--- |
| `npm test` | **PASS** (18/18 passed) |
| `npm run lint` (`tsc --noEmit`) | **PASS** |
| `compile_applet` (`npm run build`) | **PASS** |
| Android Python unit tests (`android-app/app/src/test/python`) | **PASS** (75/75 passed) |
| Root Python unit tests (`tests/`) | **PASS** (22/22 passed) |
| `bash -n tools/update-dependencies.sh` | **PASS** |
| `./tools/update-dependencies.sh --audit` & `--dry-run` | **PASS** |
| Kotlin delimiter/balance static check (14 files) | **PASS** |
| Android Gradle build / JUnit / Compose instrumentation tests | **SKIPPED** (`java`, `gradle`, and Android SDK are not installed in this container) |
| Go backend tests (`backend/go.mod`) | **SKIPPED** (`go` toolchain is not installed in this container) |
| `git diff` review | **UNAVAILABLE** (workspace does not contain a `.git` repository) |

Run Android verification locally on a machine with JDK 21 and Android SDK:

```bash
cd android-app
./gradlew testDebugUnitTest connectedDebugAndroidTest assembleDebug
```
