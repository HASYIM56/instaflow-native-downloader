[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# InstaFlow Dependency Audit & Update Report

> **Status:** Snapshot (`2026-12-24`) · Nilai di bawah adalah keluaran audit otomatis saat itu. Untuk versi aktif saat ini (`agp 8.13.2`, `kotlin 2.0.21`, `hilt 2.55`, `@capacitor/* 8.7.2`, `kotlin.compilerOptions` sudah dimigrasikan), periksa `android-app/gradle/libs.versions.toml`, `package.json`, dan [`DEVELOPMENT_GUIDE.md`](./DEVELOPMENT_GUIDE.md).

- **Timestamp (UTC):** 20261224T104711Z
- **Mode:** `audit`
- **Repository Root:** `/app/applet`

## Environment Toolchains

- `node`: available (`/usr/local/bin/node`)
- `npm`: available (`/usr/local/bin/npm`)
- `bun`: available (`/usr/local/bin/bun`)
- `python3`: available (`/usr/bin/python3`)
- `java`: **not installed**
- `gradle`: **not installed**
- `go`: **not installed**
- `curl`: available (`/usr/bin/curl`)
- `git`: available (`/usr/bin/git`)

## 1. Android Gradle & Compatibility Audit

| Key | Declared Version |
| :--- | :--- |
| `agp` | `8.13.0` |
| `kotlin` | `2.0.21` |
| `ksp` | `2.0.21-1.0.28` |
| `composeBom` | `2024.11.00` |
| `coreKtx` | `1.15.0` |
| `coreSplashscreen` | `1.0.1` |
| `lifecycle` | `2.8.7` |
| `activityCompose` | `1.9.3` |
| `navigationCompose` | `2.8.4` |
| `hilt` | `2.52` |
| `hiltWork` | `1.2.0` |
| `room` | `2.6.1` |
| `datastore` | `1.1.1` |
| `work` | `2.10.0` |
| `biometric` | `1.1.0` |
| `okhttp` | `4.12.0` |
| `retrofit` | `2.11.0` |
| `kotlinxSerialization` | `1.7.3` |
| `retrofitKotlinxSerialization` | `1.0.0` |
| `coroutines` | `1.9.0` |
| `coil` | `2.7.0` |
| `junit` | `4.13.2` |
| `mockk` | `1.13.13` |
| `androidxTestExt` | `1.2.1` |
| `espresso` | `3.6.1` |
| `chaquopy` | `17.2.0` |
| `documentfile` | `1.0.1` |
| `appcompat` | `1.7.1` |
| `mlkitTranslate` | `17.0.3` |
| `ffmpegKit16kb` | `6.1.1` |

- **Deprecation Warning:** `android-app/app/build.gradle.kts` uses legacy `kotlinOptions { ... }`. Migrate to Kotlin 2.0 `compilerOptions { jvmTarget.set(JvmTarget.JVM_21) }` when updating AGP/Kotlin.
- **Pinning Warning:** `yt-dlp` is unpinned in Chaquopy `pip { install(...) }`. Pin to a verified stable release tag for reproducible builds (never self-update via pip at Android runtime).
- **Pinning Warning:** `instaloader` is unpinned in Chaquopy `pip { install(...) }`. Pin to a verified stable release version for reproducible builds.
- **Chaquopy Runtime Check:** Python 3.11 configured (supported by Chaquopy 17.x across arm64-v8a / armeabi-v7a / x86_64).
- **Compatibility Guardrail:** Do NOT bump `composeBom` independently into 2026+ releases without upgrading Kotlin (`>=2.2`), KSP, and `compileSdk` together.

## 2. Python Media Extraction Engines (Official Sources)

- **yt-dlp** (official `yt-dlp/yt-dlp`): GitHub latest stable = `2026.12.12`, PyPI stable = `2026.12.12`
- **instaloader** (official `instaloader/instaloader`): GitHub latest stable = `v4.16.1`, PyPI stable = `4.16.1`

## 3. Web & Capacitor Dependencies

- **Detected lockfile:** `bun.lock`
- **Capacitor packages:**
  - `@capacitor/android`: `8.7.1`
  - `@capacitor/cli`: `8.7.1`
  - `@capacitor/core`: `8.7.1`
- **Total runtime dependencies:** 12
- **Total dev dependencies:** 9

### npm Outdated Check (read-only)
```text
Package             Current   Wanted   Latest  Location                         Depended by  Package Type     Homepage
@capacitor/android    8.7.1    8.7.1    9.2.1  node_modules/@capacitor/android  applet       dependencies     https://capacitorjs.com
@capacitor/cli        8.7.1    8.7.1    8.7.2  node_modules/@capacitor/cli      applet       dependencies     https://capacitorjs.com
@capacitor/core       8.7.1    8.7.1    9.2.1  node_modules/@capacitor/core     applet       dependencies     https://capacitorjs.com
@types/express      4.17.25  4.17.25    5.0.6  node_modules/@types/express      applet       devDependencies  https://github.com/DefinitelyTyped/DefinitelyTyped/tree/master/types/express
@types/node         22.20.8  22.20.8  26.6.12  node_modules/@types/node         applet       devDependencies  https://github.com/DefinitelyTyped/DefinitelyTyped/tree/master/types/node
dotenv               17.4.2   17.4.2  18.0.10  node_modules/dotenv              applet       dependencies     https://github.com/motdotla/dotenv#readme
esbuild              0.27.7   0.27.7   0.28.2  node_modules/esbuild             applet       devDependencies  https://github.com/evanw/esbuild#readme
express              4.22.3   4.22.3    5.3.0  node_modules/express             applet       dependencies     https://expressjs.com/
lucide-react        0.546.0  0.546.0   1.96.0  node_modules/lucide-react        applet       dependencies     https://lucide.dev
```

## 4. Go Backend Modules

- Found `backend/go.mod`
- `go` toolchain is not installed in this environment; module version checks are skipped.

## 5. Execution Summary

- Read-only audit completed; no files were modified.
