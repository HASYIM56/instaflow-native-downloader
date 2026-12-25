#!/usr/bin/env bash
set -Eeuo pipefail

# Safe dependency checker, compatible updater, security auditor, and asset integrity validator.
# Modes:
#   check  (default) - Read-only version check, lockfile validation, security audit, and offline asset check.
#   update           - Applies only semver-compatible (non-breaking) updates, verifies lint/test/build,
#                      updates lockfiles consistently, and automatically rolls back on any failure.

MODE="${1:-check}"
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

BACKUP_DIR="$(mktemp -d)"
cleanup() {
  rm -rf "$BACKUP_DIR"
}
trap cleanup EXIT

backup_manifests() {
  cp package.json "$BACKUP_DIR/package.json"
  if [[ -f package-lock.json ]]; then
    cp package-lock.json "$BACKUP_DIR/package-lock.json"
  fi
  if [[ -f backend/go.mod ]]; then
    cp backend/go.mod "$BACKUP_DIR/go.mod"
  fi
  if [[ -f backend/go.sum ]]; then
    cp backend/go.sum "$BACKUP_DIR/go.sum"
  fi
  if [[ -f android-app/gradle/libs.versions.toml ]]; then
    cp android-app/gradle/libs.versions.toml "$BACKUP_DIR/libs.versions.toml"
  fi
}

rollback_manifests() {
  echo "[ROLLBACK] Restoring dependency manifests and lockfiles to previous verified state..."
  cp "$BACKUP_DIR/package.json" package.json
  if [[ -f "$BACKUP_DIR/package-lock.json" ]]; then
    cp "$BACKUP_DIR/package-lock.json" package-lock.json
  fi
  if [[ -f "$BACKUP_DIR/go.mod" ]]; then
    cp "$BACKUP_DIR/go.mod" backend/go.mod
  fi
  if [[ -f "$BACKUP_DIR/go.sum" ]]; then
    cp "$BACKUP_DIR/go.sum" backend/go.sum
  else
    rm -f backend/go.sum
  fi
  if [[ -f "$BACKUP_DIR/libs.versions.toml" ]]; then
    cp "$BACKUP_DIR/libs.versions.toml" android-app/gradle/libs.versions.toml
  fi
  echo "[ROLLBACK] Restore complete."
}

verify_offline_branding_assets() {
  echo "[Assets] Verifying bundled offline fonts and branding resources..."
  python3 - <<'PYEOF'
import os, sys

required_web_fonts = [
    "public/fonts/fredoka-400.ttf",
    "public/fonts/fredoka-500.ttf",
    "public/fonts/fredoka-600.ttf",
    "public/fonts/fredoka-700.ttf",
    "public/fonts/plus-jakarta-sans-400.ttf",
    "public/fonts/plus-jakarta-sans-500.ttf",
    "public/fonts/plus-jakarta-sans-600.ttf",
    "public/fonts/plus-jakarta-sans-700.ttf",
    "public/fonts/jetbrains-mono-400.ttf",
    "public/fonts/jetbrains-mono-500.ttf",
    "public/fonts/pixelify-sans-600.ttf",
    "public/fonts/pixelify-sans-700.ttf",
    "public/fonts/inter-400.ttf",
    "public/fonts/inter-500.ttf",
]

required_android_fonts = [
    "android-app/app/src/main/res/font/fredoka_semibold.ttf",
    "android-app/app/src/main/res/font/pixelify_sans_semibold.ttf",
    "android-app/app/src/main/res/font/pixelify_sans_bold.ttf",
    "android-app/app/src/main/res/font/inter_regular.ttf",
    "android-app/app/src/main/res/font/inter_medium.ttf",
]

valid_magics = (b"\x00\x01\x00\x00", b"OTTO", b"true", b"ttcf")
errors = []

for path in required_web_fonts + required_android_fonts:
    if not os.path.isfile(path):
        errors.append(f"Missing font asset: {path}")
        continue
    size = os.path.getsize(path)
    if size < 1024:
        errors.append(f"Font asset too small ({size} bytes): {path}")
        continue
    with open(path, "rb") as f:
        magic = f.read(4)
    if magic not in valid_magics:
        errors.append(f"Invalid TTF/OTF magic header ({magic.hex()}): {path}")

if errors:
    for err in errors:
        print(f"[ERROR] {err}", file=sys.stderr)
    sys.exit(1)

print(f"[Assets] Verified {len(required_web_fonts)} web fonts and {len(required_android_fonts)} Android fonts (100% offline-ready).")
PYEOF
}

check_gradle_stability() {
  echo "[Gradle] Checking version catalog stability (no alpha/beta/RC/snapshot/preview/dev/M versions)..."
  python3 - <<'PYEOF'
import re, sys

toml_path = "android-app/gradle/libs.versions.toml"
with open(toml_path, "r", encoding="utf-8") as f:
    text = f.read()

prerelease_re = re.compile(
    r"(?i)(?:^|[.\-_+])(?:alpha|beta|rc|cr|pre|preview|dev|nightly|snapshot|canary|ea|eap|milestone|m)\d*(?:$|[.\-_+])"
)
in_versions = False
unstable = []
for lineno, raw in enumerate(text.splitlines(), 1):
    line = raw.strip()
    if line.startswith("["):
        in_versions = (line == "[versions]")
        continue
    if not in_versions or not line or line.startswith("#"):
        continue
    m = re.match(r'([a-zA-Z0-9_.-]+)\s*=\s*"([^"]+)"', line)
    if m:
        key, val = m.group(1), m.group(2)
        if prerelease_re.search(val):
            unstable.append(f"line {lineno}: {key} = {val}")

if unstable:
    print("[ERROR] Unstable Gradle dependencies detected:", file=sys.stderr)
    for item in unstable:
        print(f"  - {item}", file=sys.stderr)
    sys.exit(1)

print("[Gradle] All pinned versions in libs.versions.toml are stable releases.")
PYEOF
}

run_ecosystem_compatibility_audit() {
  if [[ -f tools/dep_compatibility_audit.py ]]; then
    echo "[Audit] Running cross-ecosystem compatibility, EOL, deprecation, and checksum checks..."
    python3 tools/dep_compatibility_audit.py --repo-root "$REPO_ROOT" --fail-on-high
  else
    echo "[WARN] tools/dep_compatibility_audit.py not found; skipping extended audit."
  fi
}

check_npm_security_and_updates() {
  echo "[npm] Checking JS lockfile presence..."
  if [[ ! -f package-lock.json ]]; then
    if [[ -f bun.lock ]]; then
      echo "::warning::package-lock.json is missing (only bun.lock found). Run 'npm install --package-lock-only' for deterministic npm ci/audit."
      return 0
    fi
    echo "[ERROR] Neither package-lock.json nor bun.lock is present." >&2
    exit 1
  fi

  echo "[npm] Checking outdated packages (report only — major upgrades are skipped for stability)..."
  npm outdated || true

  echo "[npm] Running production security audit..."
  if ! npm audit --omit=dev --audit-level=high; then
    echo "::warning::npm audit reported high/critical vulnerabilities in production dependencies."
  fi
}

check_go_modules() {
  if command -v go >/dev/null 2>&1 && [[ -f backend/go.mod ]]; then
    echo "[Go] Verifying backend modules..."
    (cd backend && go mod verify)
  else
    echo "[Go] Skipping go mod verify (go toolchain not installed in this environment)."
  fi
}

verify_web_suite() {
  echo "[Verify] Running npm lint, test suite, and production build..."
  npm run lint
  npm test
  npm run build
}

run_compatible_updates() {
  backup_manifests

  echo "[Update] Applying semver-compatible (non-breaking) npm updates..."
  if ! npm update --no-audit --no-fund; then
    rollback_manifests
    npm ci --no-audit --no-fund || npm install --no-audit --no-fund
    echo "[ERROR] npm compatible update failed; rolled back." >&2
    exit 1
  fi

  if command -v go >/dev/null 2>&1 && [[ -f backend/go.mod ]]; then
    echo "[Update] Refreshing compatible Go patch/minor modules..."
    if ! (cd backend && go mod tidy && go test -race ./... && go build -trimpath -o /tmp/instaflow-server-check ./cmd/server); then
      rm -f /tmp/instaflow-server-check
      rollback_manifests
      echo "[ERROR] Go module update/verification failed; rolled back." >&2
      exit 1
    fi
    rm -f /tmp/instaflow-server-check
  fi

  echo "[Update] Re-checking offline assets, Gradle stability, compatibility audit, and full web verification suite..."
  if ! (verify_offline_branding_assets && check_gradle_stability && run_ecosystem_compatibility_audit && verify_web_suite); then
    rollback_manifests
    npm ci --no-audit --no-fund || npm install --no-audit --no-fund
    echo "[ERROR] Post-update verification failed; rolled back to previous verified lockfiles." >&2
    exit 1
  fi

  echo "[Update] All compatible dependency updates passed verification."
}

case "$MODE" in
  check)
    verify_offline_branding_assets
    check_gradle_stability
    run_ecosystem_compatibility_audit
    check_npm_security_and_updates
    check_go_modules
    echo "[SUCCESS] Dependency, stability, security, and offline asset checks completed."
    ;;
  update)
    run_compatible_updates
    ;;
  *)
    echo "Usage: $0 [check|update]" >&2
    exit 2
    ;;
esac
