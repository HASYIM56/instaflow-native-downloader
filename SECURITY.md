# Security Policy

## Supported Versions

Only the latest release on the default branch receives security fixes and supply-chain dependency updates.

| Version | Supported |
| ------- | --------- |
| Latest release (`main`) | Yes |
| Older releases | No |

## Reporting a Vulnerability

Please **do not** disclose security vulnerabilities, malware reports, or exploit details in public issues or pull requests.

1. Use GitHub **Private Vulnerability Reporting** (**Security → Advisories → Report a vulnerability**) if enabled for this repository.
2. Include the affected component (Web/Capacitor, Android native, Go backend, or embedded Python/Chaquopy), version/commit SHA, reproduction steps, and potential impact.
3. Maintainers aim to acknowledge valid reports within 72 hours and coordinate a fix before public disclosure.

## Supply-Chain & Malware Protection

Because Dependabot's official `dependabot.yml` v2 schema does not include `permissions`, malware-scanner directives, or `SECURITY.md` update keys, protection is split cleanly across two GitHub-native mechanisms:

1. **Dependabot v2 (`.github/dependabot.yml`)**:
   - Applies a release `cooldown` window (5–14 days depending on ecosystem/semver) on routine version updates so compromised or malicious releases can be detected and yanked before adoption. Security updates are **never** delayed by cooldown.
   - Uses dedicated `applies-to: security-updates` groups across all ecosystems (`github-actions`, `gradle`, `npm`, `gomod`, `docker`).
   - Pins GitHub Actions to full commit SHAs and scopes `ignore` rules strictly to `version-update:*` so security/malware advisories are never suppressed.
2. **Automated Security & Malware Audit (`.github/workflows/security-audit.yml`)**:
   - Runs weekly (and on pushes affecting manifests/lockfiles/workflows) with least-privilege permissions (`contents: read` at top level; `contents: write` and `pull-requests: write` scoped strictly to the audit PR job).
   - Queries the official [OSV.dev](https://osv.dev/) batch API for both CVEs and **`MAL-*` malicious package advisories** across `npm` (`package-lock.json`), `Go` (`backend/go.mod`), and Chaquopy `PyPI` pins (`android-app/app/build.gradle.kts`), plus `npm audit --omit=dev --audit-level=high` when a lockfile is present.
   - Updates only the bounded automated status block below via Pull Request when audit status changes.

## Automated Dependency Security Status

<!-- SECURITY-AUDIT:START -->
- **Last Audit Date (UTC):** `2027-01-01`
- **Overall Status:** Action Recommended (Vulnerabilities Found)
- **Packages Scanned (OSV.dev):** 319 (`npm`, `Go`, Chaquopy `PyPI`)
- **Malware Advisories (`MAL-*`):** 0
- **Vulnerability Advisories (OSV):** 7
- **npm Production Audit (high/critical):** checked (high=0, critical=0)

| Type | Ecosystem | Package | Version | Advisory ID |
| --- | --- | --- | --- | --- |
| Advisory | `npm` | `tar` | `8.2.1` | `GHSA-h4px-73qx-fmc4` |
| Advisory | `PyPI` | `brotli` | `1.0.7` | `GHSA-2qfp-q593-8484` |
| Advisory | `PyPI` | `brotli` | `1.0.7` | `GHSA-5v8v-66v8-mwm7` |
| Advisory | `PyPI` | `brotli` | `1.0.7` | `GHSA-9v8h-qqgm-4m35` |
| Advisory | `PyPI` | `brotli` | `1.0.7` | `PYSEC-2020-29` |
| Advisory | `PyPI` | `brotli` | `1.0.7` | `PYSEC-2026-2401` |
| Advisory | `PyPI` | `brotli` | `1.0.7` | `PYSEC-2026-4322` |
<!-- SECURITY-AUDIT:END -->
