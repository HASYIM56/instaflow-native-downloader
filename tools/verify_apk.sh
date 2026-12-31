#!/usr/bin/env bash
set -Eeuo pipefail

APK_PATH="${1:-}"
REQUIRE_SDK_TOOLS="${REQUIRE_SDK_TOOLS:-0}"
REQUIRE_TINYASR_SO="${REQUIRE_TINYASR_SO:-0}"
EXPECTED_ABIS="${EXPECTED_ABIS:-arm64-v8a,armeabi-v7a,x86_64}"

if [[ -z "$APK_PATH" || ! -f "$APK_PATH" || ! -s "$APK_PATH" ]]; then
    echo "[ERROR] APK file is missing or empty: ${APK_PATH:-<empty>}"
    exit 1
fi

echo "[Verify APK] Checking file: $APK_PATH"
ls -lh "$APK_PATH"

if [[ "$APK_PATH" == *unsigned* || "$APK_PATH" == *androidTest* ]]; then
    echo "[ERROR] Refusing to stage unsigned or test APK: $APK_PATH"
    exit 1
fi

# 1. ZIP archive integrity (catches truncated/corrupt downloads or packaging errors)
if command -v unzip >/dev/null 2>&1; then
    echo "[Verify APK] Testing ZIP integrity (unzip -t)..."
    unzip -tq "$APK_PATH"
else
    echo "[Verify APK] Testing ZIP integrity (python zipfile)..."
    python3 - "$APK_PATH" <<'PYEOF'
import sys, zipfile
apk = sys.argv[1]
with zipfile.ZipFile(apk, "r") as zf:
    bad = zf.testzip()
    if bad is not None:
        print(f"[ERROR] Corrupt ZIP entry in APK: {bad}", file=sys.stderr)
        sys.exit(1)
    names = set(zf.namelist())
    for required in ("AndroidManifest.xml", "classes.dex"):
        if required not in names:
            print(f"[ERROR] Missing required APK entry: {required}", file=sys.stderr)
            sys.exit(1)
print("[Verify APK] ZIP entries and required core files OK.")
PYEOF
fi

# Locate latest Android SDK build-tools binary if available
find_build_tool() {
    local tool_name="$1"
    if command -v "$tool_name" >/dev/null 2>&1; then
        command -v "$tool_name"
        return 0
    fi
    local sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
    if [[ -n "$sdk_root" && -d "$sdk_root/build-tools" ]]; then
        local found
        found="$(find "$sdk_root/build-tools" -maxdepth 2 -type f -name "$tool_name" 2>/dev/null | sort -V | tail -n 1 || true)"
        if [[ -n "$found" && -x "$found" ]]; then
            echo "$found"
            return 0
        fi
    fi
    return 1
}

APKSIGNER="$(find_build_tool apksigner || true)"
ZIPALIGN="$(find_build_tool zipalign || true)"
AAPT2="$(find_build_tool aapt2 || true)"

if [[ "$REQUIRE_SDK_TOOLS" == "1" ]]; then
    if [[ -z "$APKSIGNER" || -z "$ZIPALIGN" || -z "$AAPT2" ]]; then
        echo "[ERROR] Missing required Android SDK build-tools (apksigner/zipalign/aapt2)."
        exit 1
    fi
fi

# 2. APK signature scheme verification (v1/v2/v3)
if [[ -n "$APKSIGNER" ]]; then
    echo "[Verify APK] Verifying APK signature via $APKSIGNER..."
    "$APKSIGNER" verify --verbose --print-certs "$APK_PATH"
else
    echo "[WARN] apksigner not found; skipping cryptographic signature verification."
fi

# 3. Standard 4-byte zip alignment (hard requirement) + 16 KB page alignment diagnostic
if [[ -n "$ZIPALIGN" ]]; then
    echo "[Verify APK] Verifying 4-byte alignment via $ZIPALIGN..."
    "$ZIPALIGN" -c 4 "$APK_PATH"

    echo "[Verify APK] Checking 16 KB page-size alignment (-P 16)..."
    if ! "$ZIPALIGN" -c -P 16 4 "$APK_PATH"; then
        echo "::warning::${APK_PATH} failed 16 KB zip alignment (-P 16); verify native libraries on Android 15+/16 devices."
    fi
else
    echo "[WARN] zipalign not found; skipping zip alignment verification."
fi

# 4. Compiled AndroidManifest.xml and package metadata via aapt2
if [[ -n "$AAPT2" ]]; then
    echo "[Verify APK] Validating manifest and badging via $AAPT2..."
    BADGING="$("$AAPT2" dump badging "$APK_PATH")"
    echo "$BADGING" | grep -E "^(package:|sdkVersion:|targetSdkVersion:|native-code:|application-label:)" || true
else
    echo "[WARN] aapt2 not found; skipping manifest badging verification."
fi

# 5. Pure-Python ELF PT_LOAD alignment check for 64-bit native libraries inside APK
echo "[Verify APK] Inspecting ELF PT_LOAD alignment for bundled 64-bit native libraries..."
python3 - "$APK_PATH" <<'PYEOF'
import struct
import sys
import zipfile

apk_path = sys.argv[1]
PAGE_16K = 16384
PT_LOAD = 1
TARGET_PREFIXES = ("lib/arm64-v8a/", "lib/x86_64/")

unaligned = []
checked = 0
with zipfile.ZipFile(apk_path, "r") as zf:
    for info in zf.infolist():
        if not info.filename.endswith(".so"):
            continue
        if not info.filename.startswith(TARGET_PREFIXES):
            continue
        data = zf.read(info.filename)
        if len(data) < 64 or data[:4] != b"\x7fELF":
            continue
        ei_class = data[4]
        ei_data = data[5]
        endian = "<" if ei_data == 1 else ">"
        if ei_class != 2:
            continue  # 64-bit ELF only
        e_phoff = struct.unpack_from(endian + "Q", data, 32)[0]
        e_phentsize, e_phnum = struct.unpack_from(endian + "HH", data, 54)
        min_align = None
        for i in range(e_phnum):
            off = e_phoff + i * e_phentsize
            if off + 56 > len(data):
                break
            p_type = struct.unpack_from(endian + "I", data, off)[0]
            if p_type != PT_LOAD:
                continue
            p_align = struct.unpack_from(endian + "Q", data, off + 48)[0]
            if min_align is None or p_align < min_align:
                min_align = p_align
        checked += 1
        if min_align is None or min_align < PAGE_16K:
            unaligned.append((info.filename, min_align))

print(f"[Verify APK] Checked {checked} 64-bit .so libraries.")
if unaligned:
    for name, align in unaligned:
        print(f"::warning::64-bit library not 16 KB aligned: {name} (PT_LOAD p_align={align})")
else:
    print("[Verify APK] All checked 64-bit .so libraries are 16 KB aligned.")
PYEOF

# 6. Verify TinyASR native JNI library presence across expected ABI(s) (when required)
if [[ "$REQUIRE_TINYASR_SO" == "1" ]]; then
    echo "[Verify APK] Checking libinstaflow_tinyasr.so for expected ABI(s): $EXPECTED_ABIS..."
    python3 - "$APK_PATH" "$EXPECTED_ABIS" <<'PYEOF'
import re
import sys
import zipfile

apk_path = sys.argv[1]
raw_abis = sys.argv[2]
abis = [a.strip() for a in re.split(r"[\s,]+", raw_abis) if a.strip()]
if not abis:
    print("[ERROR] EXPECTED_ABIS resolved to an empty list.", file=sys.stderr)
    sys.exit(1)
required = [f"lib/{abi}/libinstaflow_tinyasr.so" for abi in abis]
missing_or_empty = []
with zipfile.ZipFile(apk_path, "r") as zf:
    infos = {info.filename: info.file_size for info in zf.infolist()}
    for path in required:
        size = infos.get(path, 0)
        if size <= 0:
            missing_or_empty.append((path, size))
        else:
            print(f"[Verify APK] Found {path} ({size:,} bytes)")
if missing_or_empty:
    for path, size in missing_or_empty:
        print(f"[ERROR] Missing or empty required native library: {path} (size={size})", file=sys.stderr)
    sys.exit(1)
print("[Verify APK] All required libinstaflow_tinyasr.so ABI entries are packaged and non-empty.")
PYEOF
fi

echo "[SUCCESS] APK verification completed: $APK_PATH"
