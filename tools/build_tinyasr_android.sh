#!/usr/bin/env bash
set -Eeuo pipefail

# Cross-compiles upstream dkaraush/tinyasr (Rust, zero dependencies, Apache-2.0)
# into static libraries libtinyasr.a for Android ABIs using Android NDK clang/llvm-ar.
#
# Output paths consumed by android-app/app/src/main/cpp/CMakeLists.txt:
#   android-app/app/src/main/cpp/tinyasr/prebuilt/${ABI}/libtinyasr.a
#
# Note: libtinyasr.a is a Rust staticlib (--features c-api). CMake links it with
# tinyasr_jni.cpp into the shared JNI library libinstaflow_tinyasr.so packaged in the APK.

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TINYASR_REPO_URL="${TINYASR_REPO_URL:-https://github.com/dkaraush/tinyasr.git}"
TINYASR_PINNED_SHA="${TINYASR_PINNED_SHA:-c2e03f26442ab2e4b9e14c3919a85eede2f86d84}"
TINYASR_SRC_DIR="${TINYASR_SRC_DIR:-${REPO_ROOT}/.tinyasr-src}"
PREBUILT_OUT_ROOT="${PREBUILT_OUT_ROOT:-${REPO_ROOT}/android-app/app/src/main/cpp/tinyasr/prebuilt}"
MIN_API="${ANDROID_MIN_API:-26}"
ABIS="${TINYASR_ABIS:-arm64-v8a armeabi-v7a x86_64}"

require_cmd() {
    if ! command -v "$1" >/dev/null 2>&1; then
        echo "[ERROR] Required tool not found: $1" >&2
        exit 1
    fi
}

require_cmd git
require_cmd rustc
require_cmd cargo

RUST_VER="$(rustc --version)"
echo "[TinyASR] Using ${RUST_VER}"

# Locate Android NDK r27+ matching Gradle ndkVersion (27.2.12479018) when installed.
# Runner images may export ANDROID_NDK_HOME pointing at a different preinstalled NDK patch.
TINYASR_NDK_VERSION="${TINYASR_NDK_VERSION:-27.2.12479018}"
find_ndk() {
    if [[ -n "${TINYASR_NDK_DIR:-}" && -d "${TINYASR_NDK_DIR}/toolchains/llvm/prebuilt" ]]; then
        echo "${TINYASR_NDK_DIR}"
        return 0
    fi
    local sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
    if [[ -n "$sdk" && -d "$sdk/ndk/${TINYASR_NDK_VERSION}/toolchains/llvm/prebuilt" ]]; then
        echo "$sdk/ndk/${TINYASR_NDK_VERSION}"
        return 0
    fi
    for var in "${ANDROID_NDK_HOME:-}" "${ANDROID_NDK_ROOT:-}" "${NDK_HOME:-}"; do
        if [[ -n "$var" && -d "$var/toolchains/llvm/prebuilt" ]]; then
            echo "$var"
            return 0
        fi
    done
    if [[ -n "$sdk" && -d "$sdk/ndk" ]]; then
        local latest
        latest="$(find "$sdk/ndk" -maxdepth 1 -mindepth 1 -type d | sort -V | tail -n 1 || true)"
        if [[ -n "$latest" && -d "$latest/toolchains/llvm/prebuilt" ]]; then
            echo "$latest"
            return 0
        fi
    fi
    return 1
}

NDK_DIR="$(find_ndk || true)"
if [[ -z "$NDK_DIR" ]]; then
    echo "[ERROR] Android NDK not found. Set TINYASR_NDK_DIR/ANDROID_NDK_HOME or install ndk;${TINYASR_NDK_VERSION}." >&2
    exit 1
fi

HOST_OS="$(uname -s)"
case "$HOST_OS" in
    Linux*)  HOST_TAG="linux-x86_64" ;;
    Darwin*)
        if [[ -d "$NDK_DIR/toolchains/llvm/prebuilt/darwin-arm64" ]]; then
            HOST_TAG="darwin-arm64"
        else
            HOST_TAG="darwin-x86_64"
        fi
        ;;
    MINGW*|MSYS*|CYGWIN*) HOST_TAG="windows-x86_64" ;;
    *)
        echo "[ERROR] Unsupported host OS for NDK prebuilt toolchain: $HOST_OS" >&2
        exit 1
        ;;
esac

TOOLCHAIN_BIN="${NDK_DIR}/toolchains/llvm/prebuilt/${HOST_TAG}/bin"
if [[ ! -d "$TOOLCHAIN_BIN" ]]; then
    echo "[ERROR] NDK LLVM toolchain bin not found: $TOOLCHAIN_BIN" >&2
    exit 1
fi
AR_BIN="${TOOLCHAIN_BIN}/llvm-ar"
NM_BIN="${TOOLCHAIN_BIN}/llvm-nm"
if [[ ! -x "$AR_BIN" ]]; then
    AR_BIN="$(command -v ar || true)"
fi
echo "[TinyASR] Using NDK: ${NDK_DIR} (${HOST_TAG}), min API=${MIN_API}"

# Clone pinned upstream dkaraush/tinyasr commit with retry
ensure_source() {
    if [[ -d "${TINYASR_SRC_DIR}/.git" ]]; then
        local cur_sha
        cur_sha="$(git -C "${TINYASR_SRC_DIR}" rev-parse HEAD 2>/dev/null || true)"
        if [[ "$cur_sha" == "$TINYASR_PINNED_SHA" && -f "${TINYASR_SRC_DIR}/include/tinyasr.h" ]]; then
            echo "[TinyASR] Reusing pinned source at ${TINYASR_SRC_DIR} (${cur_sha})"
            return 0
        fi
        rm -rf "${TINYASR_SRC_DIR}"
    fi
    for attempt in 1 2 3; do
        rm -rf "${TINYASR_SRC_DIR}"
        if git clone --filter=blob:none --no-checkout "${TINYASR_REPO_URL}" "${TINYASR_SRC_DIR}" && \
           git -C "${TINYASR_SRC_DIR}" checkout --detach "${TINYASR_PINNED_SHA}"; then
            break
        fi
        echo "[TinyASR] Clone attempt ${attempt} failed; retrying..." >&2
        sleep $((attempt * 5))
    done
    local actual_sha
    actual_sha="$(git -C "${TINYASR_SRC_DIR}" rev-parse HEAD)"
    if [[ "$actual_sha" != "$TINYASR_PINNED_SHA" ]]; then
        echo "[ERROR] TinyASR SHA mismatch: got ${actual_sha}, expected ${TINYASR_PINNED_SHA}" >&2
        exit 1
    fi
}

ensure_source

# Verify required rustup targets if rustup is available
if command -v rustup >/dev/null 2>&1; then
    INSTALLED_TARGETS="$(rustup target list --installed)"
else
    INSTALLED_TARGETS=""
fi

REQUIRED_SYMBOLS=(
    tinyasr_version
    tinyasr_load_file
    tinyasr_set_threads
    tinyasr_free
    tinyasr_lang_count
    tinyasr_lang
    tinyasr_file_new
    tinyasr_file_push
    tinyasr_file_finish
    tinyasr_file_next
    tinyasr_file_progress
    tinyasr_file_free
    tinylid_load
    tinylid_set_vad
    tinylid_detect
    tinylid_free
)

for ABI in $ABIS; do
    case "$ABI" in
        arm64-v8a)
            RUST_TARGET="aarch64-linux-android"
            CLANG_PREFIX="aarch64-linux-android${MIN_API}"
            ENV_KEY="AARCH64_LINUX_ANDROID"
            CC_KEY="aarch64_linux_android"
            ;;
        armeabi-v7a)
            # Upstream dkaraush/tinyasr emits unconditional ARMv7 NEON/VFPv3-D32 inline asm
            # (d16-d27 / q0-q15) in src/kernels.rs and src/lid/gemm.rs.
            # Standard armv7-linux-androideabi enables +vfp3d16 without +neon; use the official
            # Tier 2 thumbv7neon-linux-androideabi target (+vfp3,+neon, same softfp Android EABI)
            # matching Android NDK r21+ default NEON behavior for API 26+.
            RUST_TARGET="thumbv7neon-linux-androideabi"
            CLANG_PREFIX="armv7a-linux-androideabi${MIN_API}"
            ENV_KEY="THUMBV7NEON_LINUX_ANDROIDEABI"
            CC_KEY="thumbv7neon_linux_androideabi"
            ;;
        x86_64)
            RUST_TARGET="x86_64-linux-android"
            CLANG_PREFIX="x86_64-linux-android${MIN_API}"
            ENV_KEY="X86_64_LINUX_ANDROID"
            CC_KEY="x86_64_linux_android"
            ;;
        *)
            echo "[ERROR] Unsupported Android ABI: ${ABI}" >&2
            exit 1
            ;;
    esac

    if [[ -n "$INSTALLED_TARGETS" ]] && ! grep -qx "$RUST_TARGET" <<<"$INSTALLED_TARGETS"; then
        echo "[TinyASR] Installing Rust target ${RUST_TARGET}..."
        rustup target add "$RUST_TARGET"
    fi

    LINKER_BIN="${TOOLCHAIN_BIN}/${CLANG_PREFIX}-clang"
    if [[ ! -x "$LINKER_BIN" ]]; then
        echo "[ERROR] NDK clang linker not found for ${ABI}: ${LINKER_BIN}" >&2
        exit 1
    fi

    echo "[TinyASR] Building staticlib libtinyasr.a for ABI=${ABI} (target=${RUST_TARGET})..."
    env \
        "CARGO_TARGET_${ENV_KEY}_LINKER=${LINKER_BIN}" \
        "CARGO_TARGET_${ENV_KEY}_AR=${AR_BIN}" \
        "CC_${CC_KEY}=${LINKER_BIN}" \
        "AR_${CC_KEY}=${AR_BIN}" \
        cargo build \
            --manifest-path "${TINYASR_SRC_DIR}/Cargo.toml" \
            --release \
            --features c-api \
            --target "${RUST_TARGET}"

    BUILT_LIB="${TINYASR_SRC_DIR}/target/${RUST_TARGET}/release/libtinyasr.a"
    if [[ ! -s "$BUILT_LIB" ]]; then
        echo "[ERROR] Expected static library missing or empty: ${BUILT_LIB}" >&2
        exit 1
    fi

    DEST_DIR="${PREBUILT_OUT_ROOT}/${ABI}"
    mkdir -p "$DEST_DIR"
    cp -f "$BUILT_LIB" "${DEST_DIR}/libtinyasr.a"

    if [[ -x "$NM_BIN" ]]; then
        DEFINED_SYMS="$("$NM_BIN" -g --defined-only "${DEST_DIR}/libtinyasr.a" 2>/dev/null || true)"
        for sym in "${REQUIRED_SYMBOLS[@]}"; do
            if ! grep -qw "$sym" <<<"$DEFINED_SYMS"; then
                echo "[ERROR] Missing required exported symbol '${sym}' in ${DEST_DIR}/libtinyasr.a" >&2
                exit 1
            fi
        done
        echo "[TinyASR] Verified all ${#REQUIRED_SYMBOLS[@]} required C API symbols in ${DEST_DIR}/libtinyasr.a"
    fi

    ls -lh "${DEST_DIR}/libtinyasr.a"
done

# Keep checked-in headers aligned with pinned upstream commit metadata
echo "[TinyASR] Done. Static libraries ready under ${PREBUILT_OUT_ROOT}"
