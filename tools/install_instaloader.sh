#!/usr/bin/env bash
set -Eeuo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VENV_DIR="${INSTALOADER_VENV_DIR:-${ROOT_DIR}/.venv-instaloader}"
PYTHON="${PYTHON:-python3}"
INSTALOADER_VERSION="${INSTALOADER_VERSION:-}"

echo "[Instaloader] Repository root: ${ROOT_DIR}"
echo "[Instaloader] Target virtualenv: ${VENV_DIR}"
echo "[Instaloader] Checking Python environment..."

if ! command -v "$PYTHON" >/dev/null 2>&1; then
    echo "[ERROR] Python interpreter '${PYTHON}' is not installed or not in PATH." >&2
    echo "[HINT] Install Python 3.8+ (e.g., 'sudo apt-get install -y python3 python3-venv python3-pip') and retry." >&2
    exit 1
fi

PY_VERSION="$("$PYTHON" -c 'import sys; print(f"{sys.version_info.major}.{sys.version_info.minor}.{sys.version_info.micro}")' 2>/dev/null || true)"
if ! "$PYTHON" -c 'import sys; raise SystemExit(0 if sys.version_info >= (3, 8) else 1)' 2>/dev/null; then
    echo "[ERROR] Python 3.8 or newer is required. Detected: ${PY_VERSION:-unknown}" >&2
    exit 2
fi
echo "[Instaloader] Detected Python ${PY_VERSION} ($(command -v "$PYTHON"))"

# Ensure venv module is available before creating isolated environment
if ! "$PYTHON" -c 'import venv' >/dev/null 2>&1; then
    echo "[ERROR] Python 'venv' module is unavailable." >&2
    echo "[HINT] On Debian/Ubuntu run: sudo apt-get update && sudo apt-get install -y python3-venv" >&2
    exit 3
fi

# Verify ensurepip or global pip is available so venv creation can bootstrap pip
HAS_ENSUREPIP=0
if "$PYTHON" -c 'import ensurepip' >/dev/null 2>&1; then
    HAS_ENSUREPIP=1
fi

if [[ "$HAS_ENSUREPIP" -eq 0 ]]; then
    if ! "$PYTHON" -m pip --version >/dev/null 2>&1; then
        echo "[ERROR] Neither 'ensurepip' (python3-venv) nor 'pip' is available for '${PYTHON}'." >&2
        echo "[HINT] On Debian/Ubuntu run: sudo apt-get update && sudo apt-get install -y python3-venv python3-pip" >&2
        echo "[HINT] On macOS/Homebrew run: brew install python3" >&2
        echo "[HINT] On Windows/Git Bash run Python installer with pip and venv enabled." >&2
        exit 4
    fi
fi

# Create or repair isolated virtual environment without modifying global dependencies
if [[ ! -x "${VENV_DIR}/bin/python" && ! -x "${VENV_DIR}/Scripts/python.exe" ]]; then
    echo "[Instaloader] Creating isolated virtual environment..."
    if [[ "$HAS_ENSUREPIP" -eq 1 ]]; then
        if ! "$PYTHON" -m venv "$VENV_DIR"; then
            echo "[ERROR] Failed to create virtual environment at '${VENV_DIR}'." >&2
            exit 5
        fi
    else
        echo "[WARN] 'ensurepip' missing; attempting venv creation with --without-pip failed-safe check." >&2
        if ! "$PYTHON" -m venv --system-site-packages "$VENV_DIR"; then
            echo "[ERROR] Failed to create virtual environment at '${VENV_DIR}'." >&2
            exit 5
        fi
    fi
else
    echo "[Instaloader] Reusing existing virtual environment at '${VENV_DIR}'."
fi

if [[ -x "${VENV_DIR}/bin/python" ]]; then
    VENV_PYTHON="${VENV_DIR}/bin/python"
    PIP="${VENV_DIR}/bin/pip"
elif [[ -x "${VENV_DIR}/Scripts/python.exe" ]]; then
    VENV_PYTHON="${VENV_DIR}/Scripts/python.exe"
    PIP="${VENV_DIR}/Scripts/pip.exe"
else
    echo "[ERROR] Virtual environment Python executable not found in '${VENV_DIR}'." >&2
    exit 5
fi

if [[ ! -x "$PIP" ]]; then
    if "$VENV_PYTHON" -m pip --version >/dev/null 2>&1; then
        PIP_CMD=("$VENV_PYTHON" -m pip)
    else
        echo "[ERROR] pip is not available inside virtual environment '${VENV_DIR}'." >&2
        echo "[HINT] Remove '${VENV_DIR}', install 'python3-venv'/'python3-pip', and re-run this installer." >&2
        exit 6
    fi
else
    PIP_CMD=("$PIP")
fi

if [[ -n "$INSTALOADER_VERSION" ]]; then
    PACKAGE_SPEC="instaloader==${INSTALOADER_VERSION}"
else
    PACKAGE_SPEC="instaloader"
fi

echo "[Instaloader] Upgrading pip inside isolated environment..."
if ! "${PIP_CMD[@]}" install --upgrade pip; then
    echo "[ERROR] Failed to upgrade pip inside '${VENV_DIR}'. Check network connectivity or proxy settings." >&2
    exit 7
fi

echo "[Instaloader] Installing ${PACKAGE_SPEC} from official PyPI..."
if ! "${PIP_CMD[@]}" install "$PACKAGE_SPEC"; then
    echo "[ERROR] Failed to install '${PACKAGE_SPEC}'." >&2
    echo "[HINT] Verify internet access to pypi.org and write permissions on '${VENV_DIR}'." >&2
    exit 8
fi

echo "[Instaloader] Verifying installation..."
if ! INSTALOADER_INSTALLED="$("$VENV_PYTHON" -c 'import instaloader; print("Instaloader:", instaloader.__version__)')"; then
    echo "[ERROR] Instaloader import verification failed inside '${VENV_DIR}'." >&2
    exit 9
fi
echo "$INSTALOADER_INSTALLED"

if ! "$VENV_PYTHON" -m instaloader --version >/dev/null 2>&1; then
    echo "[WARN] CLI entry check 'python -m instaloader --version' returned non-zero; Python API module import succeeded." >&2
fi

echo "[SUCCESS] Instaloader installation verified at '${VENV_DIR}'."
echo "[INFO] Python executable: ${VENV_PYTHON}"
echo "[INFO] Optional env override: INSTALOADER_PYTHON=${VENV_PYTHON}"
