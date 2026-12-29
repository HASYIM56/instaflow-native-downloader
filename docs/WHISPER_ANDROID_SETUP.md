[← Back to Root README.md](../README.md) · [Documentation Hub](./README.md)

# Whisper.cpp Android Setup (CMake + NDK + JNI)

InstaFlow mengintegrasikan `ggml-org/whisper.cpp` melalui native CMake & JNI di modul `android-app/app`.

## Versi & Pinning Source Code

- Repository upstream: `https://github.com/ggml-org/whisper.cpp.git`
- Tag / Commit pinned: **`v1.9.6`** (`96ec4d9823e9d0211944172da35f9f29134af990`)
- Lokasi submodule: `android-app/app/src/main/cpp/whisper.cpp` (tercatat di `.gitmodules`).
- Di GitHub Actions (`ci.yml`), workflow melakukan checkout tanpa `submodules: recursive` (menghindari kegagalan bila sinkronisasi flat commit tidak membawa gitlink `160000`) lalu memverifikasi atau melakukan `git clone --depth 1 --branch v1.9.6` dengan validasi hash commit `96ec4d9823e9d0211944172da35f9f29134af990`.

## Konfigurasi CMake & Gradle

- `android-app/app/build.gradle.kts`:
  - `ndkVersion = "27.2.12479018"`, `compileSdk = 36`, `targetSdk = 35`.
  - ABI didukung: `arm64-v8a`, `armeabi-v7a`, `x86_64` (konfigurasi Chaquopy tetap utuh).
  - CMake `3.22.1` dengan `-std=c++17 -fexceptions -frtti`, `-DANDROID_STL=c++_shared`, `-DANDROID_ARM_NEON=FALSE`, dan `-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON`.
  - `testOptions.unitTests.isReturnDefaultValues = true` untuk kompatibilitas unit test JVM.
  - `packaging.jniLibs.pickFirsts` untuk `lib/*/libc++_shared.so`.
  - Menggunakan DSL Kotlin 2.0: `kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_21) } }`.
  - Mendukung flag `-PrequireTinyAsr=true` untuk meneruskan `-DREQUIRE_TINYASR=ON` ke CMake sehingga build gagal keras bila `libtinyasr.a` hilang.
- `android-app/app/src/main/cpp/CMakeLists.txt`:
  - Membaca `WHISPER_VERSION_MAJOR/MINOR/PATCH` langsung dari `whisper.cpp/CMakeLists.txt` (`1.9.6`).
  - Memaksa `BUILD_SHARED_LIBS OFF`, `GGML_NATIVE OFF`, `GGML_CCACHE OFF`, `GGML_LLAMAFILE OFF`, `GGML_OPENMP OFF`, `GGML_BLAS OFF`, serta `-Wl,--exclude-libs,ALL` (non-Debug) agar library GGML ter-link secara statis tanpa bentrok simbol dengan Chaquopy.
  - Untuk `armeabi-v7a`, menetapkan `GGML_CPU_ARM_ARCH=armv7-a+fp` dan `-mfpu=vfpv3-d16` pada `ggml`, `ggml-base`, `ggml-cpu`, dan `instaflow_whisper` agar `ggml-cpu/arch/arm/quants.c` (yang memakai intrinsik khusus AArch64 saat `__ARM_NEON` aktif) tidak gagal dikompilasi di NDK 27 32-bit ARM.
  - Membangun `libinstaflow_whisper.so` untuk semua ABI, plus `libinstaflow_whisper_v8fp16.so` (`-march=armv8.2-a+fp16`) khusus `arm64-v8a`.
  - Secara paralel menautkan wrapper `tinyasr_jni.cpp` dengan prebuilt `libtinyasr.a` menjadi `libinstaflow_tinyasr.so` (`-Wl,-z,max-page-size=16384`). Lihat [`DEVELOPMENT_GUIDE.md`](./DEVELOPMENT_GUIDE.md) dan [`THIRD_PARTY_LICENSES_TINYASR.md`](./THIRD_PARTY_LICENSES_TINYASR.md).

## Runtime Loading & Lifecycle

- `WhisperNativeBridge` memeriksa `/proc/cpuinfo` (`fphp` / `asimdhp`) pada `arm64-v8a` untuk memilih `instaflow_whisper_v8fp16`, dengan fallback otomatis ke `instaflow_whisper`.
- `WhisperEngine` menjalankan seluruh panggilan native di `singleThreadExecutor` (`InstaFlow-Whisper-Native`) agar context `whisper_context*` tidak diakses bersamaan oleh lebih dari satu thread.
- Pembatalan kooperatif menggunakan struct `WhisperCancelToken` (`std::atomic<bool>`) yang disambungkan ke `whisper_full_params.abort_callback`.
- Proguard (`proguard-rules.pro`) mempertahankan `WhisperProgressListener` beserta implementasinya serta seluruh metode `native` agar R8 release build tidak merusak `GetMethodID(..., "onProgress", "(I)V")`.
