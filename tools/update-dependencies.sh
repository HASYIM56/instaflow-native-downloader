#!/usr/bin/env bash
# ==============================================================================
# InstaFlow Native Downloader — Dependency Audit & Safe Update Script
# ==============================================================================
# Audits and optionally applies semver-compatible, stable-only updates across:
#   - Android Gradle version catalog (android-app/gradle/libs.versions.toml)
#   - Android Gradle build config / Chaquopy Python packages (yt-dlp, instaloader)
#   - Web / Capacitor dependencies (package.json + bun.lock / package-lock.json)
#   - Go backend modules (backend/go.mod)
#
# Guardrails:
#   - Read-only by default (--audit).
#   - Rejects alpha / beta / rc / dev / nightly / snapshot / preview versions.
#   - Checks Kotlin/Compose/AGP/Chaquopy compatibility & Android ABI constraints.
#   - Never adds runtime pip self-update inside the Android production app.
#   - --apply creates timestamped backups, validates tests/lint/build, and
#     automatically rolls back on any verification failure.
#
# Usage:
#   ./tools/update-dependencies.sh                 # same as --audit
#   ./tools/update-dependencies.sh --audit
#   ./tools/update-dependencies.sh --dry-run
#   ./tools/update-dependencies.sh --apply
#   ./tools/update-dependencies.sh --audit --report docs/DEP_AUDIT_REPORT.md
# ==============================================================================

set -euo pipefail

MODE="audit"
REPORT_PATH=""
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
BACKUP_DIR=""
TIMESTAMP="$(date -u +"%Y%m%dT%H%M%SZ")"

while [[ $# -gt 0 ]]; do
    case "$1" in
        --audit)
            MODE="audit"
            shift
            ;;
        --dry-run)
            MODE="dry-run"
            shift
            ;;
        --apply)
            MODE="apply"
            shift
            ;;
        --report)
            if [[ $# -lt 2 ]]; then
                echo "Error: --report requires a file path" >&2
                exit 2
            fi
            REPORT_PATH="$2"
            shift 2
            ;;
        -h|--help)
            sed -n '2,27p' "$0"
            exit 0
            ;;
        *)
            echo "Error: Unknown argument: $1" >&2
            echo "Use --audit, --dry-run, --apply, or --report <path>." >&2
            exit 2
            ;;
    esac
done

cd "${ROOT_DIR}"

if [[ -z "${REPORT_PATH}" ]]; then
    REPORT_PATH="${ROOT_DIR}/.dep-reports/dependency-report-${TIMESTAMP}.md"
fi
mkdir -p "$(dirname "${REPORT_PATH}")"

log_info() { printf "[INFO] %s\n" "$*"; }
log_warn() { printf "[WARN] %s\n" "$*"; }
log_err()  { printf "[ERROR] %s\n" "$*" >&2; }

is_stable_version() {
    local v="${1:-}"
    [[ -n "${v}" ]] || return 1
    python3 -c '
import re, sys
v = sys.argv[1].strip().lstrip("vV")
pre = re.compile(r"(?i)(?:^|[.\-_+])(?:alpha|beta|rc|cr|pre|preview|dev|nightly|snapshot|canary|ea|eap|milestone|m)\d*(?:$|[.\-_+])")
pep = re.compile(r"(?i)^\d+(?:\.\d+)*(?:a|b|rc|c|dev|pre|preview)\d+")
sys.exit(0 if (v and not pre.search(v) and not pep.search(v)) else 1)
' "${v}"
}

detect_tool() {
    command -v "$1" >/dev/null 2>&1
}

fetch_github_latest_tag() {
    local repo="$1"
    if ! detect_tool curl; then
        echo ""
        return 0
    fi
    curl -fsSL --retry 2 --retry-delay 1 --max-time 8 \
        -H "Accept: application/vnd.github+json" \
        "https://api.github.com/repos/${repo}/releases/latest" 2>/dev/null \
        | python3 -c '
import json, re, sys
pre = re.compile(r"(?i)(?:^|[.\-_+])(?:alpha|beta|rc|cr|pre|preview|dev|nightly|snapshot|canary|ea|eap|milestone|m)\d*(?:$|[.\-_+])")
try:
    data = json.load(sys.stdin)
    tag = str(data.get("tag_name") or "").strip()
    if data.get("prerelease") or data.get("draft") or pre.search(tag.lstrip("vV")):
        print("")
    else:
        print(tag)
except Exception:
    print("")
' 2>/dev/null || echo ""
}

fetch_pypi_latest_stable() {
    local pkg="$1"
    if ! detect_tool curl; then
        echo ""
        return 0
    fi
    curl -fsSL --retry 2 --retry-delay 1 --max-time 8 "https://pypi.org/pypi/${pkg}/json" 2>/dev/null \
        | python3 -c '
import json, re, sys
pep = re.compile(r"(?i)^\d+(?:\.\d+)*(?:a|b|rc|c|dev|pre|preview)\d+")
pre = re.compile(r"(?i)(?:^|[.\-_+])(?:alpha|beta|rc|cr|pre|preview|dev|nightly|snapshot|canary)\d*(?:$|[.\-_+])")
try:
    data = json.load(sys.stdin)
    ver = str(data.get("info", {}).get("version") or "").strip()
    if not ver or pep.search(ver) or pre.search(ver):
        print("")
    else:
        print(ver)
except Exception:
    print("")
' 2>/dev/null || echo ""
}

backup_files() {
    BACKUP_DIR="${ROOT_DIR}/.dep-backups/${TIMESTAMP}"
    mkdir -p "${BACKUP_DIR}"
    local files=(
        "package.json"
        "package-lock.json"
        "bun.lock"
        "android-app/gradle/libs.versions.toml"
        "android-app/app/build.gradle.kts"
        "backend/go.mod"
        "backend/go.sum"
    )
    for f in "${files[@]}"; do
        if [[ -f "${f}" ]]; then
            mkdir -p "${BACKUP_DIR}/$(dirname "${f}")"
            cp -p "${f}" "${BACKUP_DIR}/${f}"
        fi
    done
    log_info "Backup saved to ${BACKUP_DIR}"
}

rollback_files() {
    if [[ -z "${BACKUP_DIR}" || ! -d "${BACKUP_DIR}" ]]; then
        return 0
    fi
    log_warn "Rolling back files from ${BACKUP_DIR}..."
    (
        cd "${BACKUP_DIR}"
        find . -type f | while read -r rel; do
            local target="${ROOT_DIR}/${rel#./}"
            mkdir -p "$(dirname "${target}")"
            cp -p "${rel}" "${target}"
        done
    )
    log_warn "Rollback complete."
}

append_report() {
    printf "%s\n" "$*" >> "${REPORT_PATH}"
}

# Initialize report header
cat > "${REPORT_PATH}" <<EOF
# InstaFlow Dependency Audit & Update Report

- **Timestamp (UTC):** ${TIMESTAMP}
- **Mode:** \`${MODE}\`
- **Repository Root:** \`${ROOT_DIR}\`

## Environment Toolchains

EOF

for tool in node npm bun python3 java gradle go curl git; do
    if detect_tool "${tool}"; then
        append_report "- \`${tool}\`: available (\`$(command -v "${tool}")\`)"
    else
        append_report "- \`${tool}\`: **not installed**"
    fi
done

append_report ""
append_report "## 1. Android Gradle & Compatibility Audit"
append_report ""

TOML_FILE="android-app/gradle/libs.versions.toml"
APP_GRADLE="android-app/app/build.gradle.kts"

if [[ -f "${TOML_FILE}" ]]; then
    append_report "| Key | Declared Version |"
    append_report "| :--- | :--- |"
    python3 - "${TOML_FILE}" >> "${REPORT_PATH}" <<'PYEOF'
import re, sys
path = sys.argv[1]
in_versions = False
with open(path, "r", encoding="utf-8") as fh:
    for line in fh:
        stripped = line.strip()
        if stripped.startswith("["):
            in_versions = stripped == "[versions]"
            continue
        if in_versions and "=" in stripped and not stripped.startswith("#"):
            k, v = stripped.split("=", 1)
            val = v.strip().strip('"')
            print(f"| `{k.strip()}` | `{val}` |")
PYEOF
    append_report ""

    # Static deprecation & compatibility checks
    if [[ -f "${APP_GRADLE}" ]]; then
        if grep -q "kotlinOptions" "${APP_GRADLE}"; then
            append_report "- **Deprecation Warning:** \`${APP_GRADLE}\` uses legacy \`kotlinOptions { ... }\`. Migrate to Kotlin 2.0 \`compilerOptions { jvmTarget.set(JvmTarget.JVM_21) }\` when updating AGP/Kotlin."
        else
            append_report "- **Kotlin DSL Check:** Using modern \`compilerOptions\` DSL (no legacy \`kotlinOptions\`)."
        fi
        if grep -qE 'install\("yt-dlp"\)' "${APP_GRADLE}"; then
            append_report "- **Pinning Warning:** \`yt-dlp\` is unpinned in Chaquopy \`pip { install(...) }\`."
        fi
        if grep -qE 'install\("instaloader"\)' "${APP_GRADLE}"; then
            append_report "- **Pinning Warning:** \`instaloader\` is unpinned in Chaquopy \`pip { install(...) }\`."
        fi
        if grep -q 'version\s*=\s*"3.11"' "${APP_GRADLE}"; then
            append_report "- **Chaquopy Runtime Check:** Python 3.11 configured (supported by Chaquopy 17.x across arm64-v8a / armeabi-v7a / x86_64)."
        fi
    fi

    if [[ -f "tools/dep_compatibility_audit.py" ]]; then
        append_report ""
        append_report "### Extended Ecosystem Compatibility Matrix"
        append_report ""
        python3 tools/dep_compatibility_audit.py --repo-root "${ROOT_DIR}" >> "${REPORT_PATH}" || true
    fi

    # Guardrail against independent Compose BOM bump
    append_report "- **Compatibility Guardrail:** Do NOT bump \`composeBom\` independently into 2026+ releases without upgrading Kotlin (\`>=2.2\`), KSP, and \`compileSdk\` together."
else
    append_report "- \`${TOML_FILE}\` not found."
fi

append_report ""
append_report "## 2. Python Media Extraction Engines (Official Sources)"
append_report ""

YTDLP_GH="$(fetch_github_latest_tag "yt-dlp/yt-dlp")"
YTDLP_PYPI="$(fetch_pypi_latest_stable "yt-dlp")"
INSTALOADER_GH="$(fetch_github_latest_tag "instaloader/instaloader")"
INSTALOADER_PYPI="$(fetch_pypi_latest_stable "instaloader")"

if is_stable_version "${YTDLP_GH}" || is_stable_version "${YTDLP_PYPI}"; then
    append_report "- **yt-dlp** (official \`yt-dlp/yt-dlp\`): GitHub latest stable = \`${YTDLP_GH:-unavailable}\`, PyPI stable = \`${YTDLP_PYPI:-unavailable}\`"
else
    append_report "- **yt-dlp**: offline / remote query unavailable (no runtime pip self-update performed)."
fi

if is_stable_version "${INSTALOADER_GH}" || is_stable_version "${INSTALOADER_PYPI}"; then
    append_report "- **instaloader** (official \`instaloader/instaloader\`): GitHub latest stable = \`${INSTALOADER_GH:-unavailable}\`, PyPI stable = \`${INSTALOADER_PYPI:-unavailable}\`"
else
    append_report "- **instaloader**: offline / remote query unavailable."
fi

append_report ""
append_report "## 3. Web & Capacitor Dependencies"
append_report ""

LOCKFILE_DETECTED="none"
if [[ -f "package-lock.json" ]]; then
    LOCKFILE_DETECTED="package-lock.json"
elif [[ -f "bun.lock" ]]; then
    LOCKFILE_DETECTED="bun.lock"
fi
append_report "- **Detected lockfile:** \`${LOCKFILE_DETECTED}\`"

if [[ -f "package.json" ]]; then
    python3 - "package.json" >> "${REPORT_PATH}" <<'PYEOF'
import json, sys
with open(sys.argv[1], "r", encoding="utf-8") as fh:
    pkg = json.load(fh)
deps = {**pkg.get("dependencies", {}), **pkg.get("devDependencies", {})}
cap = {k: v for k, v in deps.items() if k.startswith("@capacitor/")}
if cap:
    print("- **Capacitor packages:**")
    for k, v in sorted(cap.items()):
        print(f"  - `{k}`: `{v}`")
print(f"- **Total runtime dependencies:** {len(pkg.get('dependencies', {}))}")
print(f"- **Total dev dependencies:** {len(pkg.get('devDependencies', {}))}")
PYEOF
fi

if detect_tool npm; then
    append_report ""
    append_report "### npm Outdated Check (read-only)"
    append_report '```text'
    OUTDATED_OUT="$(npm outdated --long 2>/dev/null || true)"
    if [[ -n "${OUTDATED_OUT}" ]]; then
        printf "%s\n" "${OUTDATED_OUT}" | head -n 40 >> "${REPORT_PATH}"
    else
        echo "(all packages up to date or registry unreachable)" >> "${REPORT_PATH}"
    fi
    append_report '```'
fi

append_report ""
append_report "## 4. Go Backend Modules"
append_report ""

if [[ -f "backend/go.mod" ]]; then
    append_report "- Found \`backend/go.mod\`"
    if detect_tool go; then
        append_report '```text'
        (cd backend && go list -m -u all 2>/dev/null | head -n 30) >> "${REPORT_PATH}" || echo "(go module check skipped)" >> "${REPORT_PATH}"
        append_report '```'
    else
        append_report "- \`go\` toolchain is not installed in this environment; module version checks are skipped."
    fi
else
    append_report "- \`backend/go.mod\` not found."
fi

# Dry-run or apply actions
append_report ""
append_report "## 5. Execution Summary"
append_report ""

if [[ "${MODE}" == "audit" ]]; then
    log_info "Audit complete (read-only). Report: ${REPORT_PATH}"
    append_report "- Read-only audit completed; no files were modified."
    exit 0
fi

if [[ "${MODE}" == "dry-run" ]]; then
    log_info "Dry-run plan:"
    log_info "  - Would back up package.json, lockfiles, libs.versions.toml, build.gradle.kts, go.mod/go.sum."
    log_info "  - Would apply only semver-compatible stable npm/lockfile updates via ${LOCKFILE_DETECTED}."
    log_info "  - Would NOT blindly bump Kotlin/AGP/Compose BOM or Chaquopy versions without manual compatibility review."
    log_info "  - Would validate npm lint/test/build, Python unit tests, Go tests (if installed), and Gradle tests (if installed)."
    append_report "- Dry-run completed; no files were modified."
    append_report "- Planned update lockfile: \`${LOCKFILE_DETECTED}\`."
    append_report "- Android Gradle/Chaquopy/Kotlin/Compose major transitions require explicit human review."
    exit 0
fi

# --apply mode with backup + verification gate + automatic rollback
backup_files

trap 'log_err "Update pipeline failed."; rollback_files; exit 1' ERR

if [[ -f "package.json" ]]; then
    if [[ "${LOCKFILE_DETECTED}" == "bun.lock" ]] && detect_tool bun; then
        log_info "Applying semver-compatible npm updates via bun..."
        bun update
    elif [[ "${LOCKFILE_DETECTED}" == "package-lock.json" ]] && detect_tool npm; then
        log_info "Applying semver-compatible npm updates via npm..."
        npm update
    else
        log_warn "Skipping JS package mutation: matching package manager for lockfile '${LOCKFILE_DETECTED}' not available."
    fi
fi

if [[ -f "backend/go.mod" ]] && detect_tool go; then
    log_info "Updating patch/minor Go modules..."
    (cd backend && go get -u=patch ./... && go mod tidy)
fi

log_info "Running verification gate..."
VALIDATION_OK=true

if detect_tool npm; then
    npm run lint || VALIDATION_OK=false
    npm test || VALIDATION_OK=false
    npm run build || VALIDATION_OK=false
fi

if detect_tool python3; then
    if [[ -d "android-app/app/src/test/python" ]]; then
        python3 -m unittest discover -s android-app/app/src/test/python -p "test_*.py" || VALIDATION_OK=false
    fi
    if [[ -d "tests" ]]; then
        python3 -m unittest discover -s tests -p "test_*.py" || VALIDATION_OK=false
    fi
fi

if [[ -f "backend/go.mod" ]] && detect_tool go; then
    (cd backend && go test ./...) || VALIDATION_OK=false
fi

if [[ -x "android-app/gradlew" ]] && detect_tool java; then
    (cd android-app && ./gradlew testDebugUnitTest --no-daemon) || VALIDATION_OK=false
else
    log_warn "Skipping Gradle verification: java/Android SDK not installed."
fi

if [[ "${VALIDATION_OK}" != "true" ]]; then
    log_err "Verification gate failed — rolling back all modified files."
    rollback_files
    append_report "- **Result:** FAILED verification gate. All changes were automatically rolled back."
    exit 1
fi

trap - ERR
append_report "- **Result:** Applied compatible updates and passed all available verification checks."
append_report "- **Backup preserved at:** \`${BACKUP_DIR}\`"
log_info "Updates verified successfully. Report: ${REPORT_PATH}"
