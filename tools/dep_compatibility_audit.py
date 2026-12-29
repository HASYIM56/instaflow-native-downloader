#!/usr/bin/env python3
"""InstaFlow Native Android & Multi-Ecosystem Dependency Compatibility Auditor.

Performs read-only audits across:
  - Gradle Wrapper version & SHA-256 checksum verification
  - Android Gradle version catalog (libs.versions.toml) stability & compatibility matrix
  - Android build.gradle.kts (legacy DSL deprecations, SDK/NDK/CMake, Chaquopy pip pinning)
  - FFmpeg 16KB LGPL artifact tracking (Maven Central) & retired upstream guard
  - whisper.cpp native submodule version & pinned commit SHA check
  - Python extraction engines (yt-dlp, instaloader) & Chaquopy wheel compatibility
  - Go backend module & Dockerfile base image EOL detection
  - GitHub Actions workflow security hygiene (immutable SHA pinning, timeouts, outdated majors)
  - Web/Capacitor manifest & lockfile alignment

Strictly filters out alpha/beta/rc/dev/nightly/snapshot/preview/canary/milestone/eap versions.
Zero mutations to application source files.
"""

from __future__ import annotations

import argparse
import dataclasses
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Callable

# ---------------------------------------------------------------------------
# Stability & version parsing helpers
# ---------------------------------------------------------------------------

PRERELEASE_RE = re.compile(
    r"(?i)(?:^|[.\-_+])(?:alpha|beta|rc|cr|pre|preview|dev|nightly|snapshot|canary|ea|eap|milestone|m)\d*(?:$|[.\-_+])"
)
# Also catch PEP 440 compact prereleases like 1.2.3a1, 1.2.3b2, 1.2.3rc1, 1.2.3dev0
PEP440_PRERELEASE_RE = re.compile(r"(?i)^\d+(?:\.\d+)*(?:a|b|rc|c|dev|pre|preview)\d+")

VERSION_TUPLE_RE = re.compile(r"\d+")
SHA40_RE = re.compile(r"^[0-9a-f]{40}$")
SHA256_RE = re.compile(r"^[0-9a-f]{64}$")

KNOWN_DEPRECATED_COORDS: dict[str, tuple[str, str]] = {
    "com.jakewharton.retrofit:retrofit2-kotlinx-serialization-converter": (
        "medium",
        "Superseded by official com.squareup.retrofit2:converter-kotlinx-serialization (update 2 imports in AppModule.kt & MediaRepositoryTest.kt in a CI-verified PR).",
    ),
    "com.arthenica:ffmpeg-kit": (
        "critical",
        "Upstream arthenica/ffmpeg-kit is retired/archived. Keep com.moizhassan.ffmpeg:ffmpeg-kit-16kb for 16KB page-size LGPL support.",
    ),
    "com.arthenica:ffmpeg-kit-full": (
        "critical",
        "Upstream arthenica/ffmpeg-kit is retired/archived (and GPL variants risk license conflicts). Use com.moizhassan.ffmpeg:ffmpeg-kit-16kb.",
    ),
    "com.arthenica:ffmpeg-kit-min": (
        "critical",
        "Upstream arthenica/ffmpeg-kit is retired/archived. Use com.moizhassan.ffmpeg:ffmpeg-kit-16kb.",
    ),
}

COUPLED_ANDROID_KEYS = ("agp", "kotlin", "ksp", "composeBom")
MIN_SUPPORTED_GO = (1, 26)
MIN_SUPPORTED_ALPINE = (3, 22)
CHAQUOPY_INDEX_ONLY_PACKAGES = {"brotli", "pycryptodomex"}
MIN_UPLOAD_ARTIFACT_MAJOR = 7


def is_stable_version(version: str) -> bool:
    """Return True only if version looks like a final stable release."""
    v = version.strip().lstrip("vV")
    if not v:
        return False
    if PRERELEASE_RE.search(v):
        return False
    if PEP440_PRERELEASE_RE.search(v):
        return False
    return True


def version_key(version: str) -> tuple[int, ...]:
    """Extract numeric tuple for simple version ordering comparisons."""
    nums = [int(n) for n in VERSION_TUPLE_RE.findall(version.lstrip("vV"))]
    return tuple(nums) if nums else (0,)


def classify_release_channel(version: str) -> str:
    """Classify a version string into stable / prerelease / beta / alpha / rc / snapshot / unknown."""
    v = version.strip().lower().lstrip("v")
    if not v:
        return "unknown"
    if "snapshot" in v or "nightly" in v:
        return "snapshot"
    if re.search(r"(?:^|[.\-_])alpha\d*|^\d+(?:\.\d+)*a\d+", v):
        return "alpha"
    if re.search(r"(?:^|[.\-_])beta\d*|^\d+(?:\.\d+)*b\d+", v):
        return "beta"
    if re.search(r"(?:^|[.\-_])(?:rc|cr)\d*|^\d+(?:\.\d+)*rc\d+", v):
        return "rc"
    if is_stable_version(version):
        return "stable"
    return "prerelease"


@dataclasses.dataclass
class Finding:
    severity: str  # info | warning | medium | high | critical
    category: str
    component: str
    message: str
    recommendation: str = ""

    def to_dict(self) -> dict[str, str]:
        return dataclasses.asdict(self)


@dataclasses.dataclass
class UpstreamCheck:
    ecosystem: str
    name: str
    current: str
    latest_stable: str
    status: str  # up-to-date | patch-available | minor-available | major-held | unavailable | pinned-override
    note: str = ""

    def to_dict(self) -> dict[str, str]:
        return dataclasses.asdict(self)


# ---------------------------------------------------------------------------
# HTTP fetching with retry & exponential backoff
# ---------------------------------------------------------------------------

def http_get_text(url: str, timeout: float = 8.0, retries: int = 2, accept: str = "*/*") -> str:
    last_err: Exception | None = None
    for attempt in range(retries + 1):
        try:
            req = urllib.request.Request(
                url,
                headers={"User-Agent": "InstaFlow-DepAudit/1.0", "Accept": accept},
            )
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                return resp.read().decode("utf-8", errors="replace")
        except (urllib.error.URLError, urllib.error.HTTPError, TimeoutError, OSError) as exc:
            last_err = exc
            if isinstance(exc, urllib.error.HTTPError) and exc.code in (400, 404, 410):
                break
            if attempt < retries:
                time.sleep(0.6 * (2 ** attempt))
    raise RuntimeError(f"GET {url} failed: {last_err}")


def fetch_maven_latest_stable(base_url: str, group: str, artifact: str, fetcher: Callable[..., str] = http_get_text) -> str:
    g_path = group.replace(".", "/")
    xml_txt = fetcher(f"{base_url}/{g_path}/{artifact}/maven-metadata.xml")
    root = ET.fromstring(xml_txt)
    versions = [
        v.text.strip()
        for v in root.findall("./versioning/versions/version")
        if v.text and is_stable_version(v.text)
    ]
    if not versions:
        return ""
    versions.sort(key=version_key)
    return versions[-1]


def fetch_pypi_latest_stable(package: str, fetcher: Callable[..., str] = http_get_text) -> str:
    raw = fetcher(f"https://pypi.org/pypi/{package}/json", accept="application/json")
    data = json.loads(raw)
    info_ver = str(data.get("info", {}).get("version") or "").strip()
    if info_ver and is_stable_version(info_ver):
        return info_ver
    releases = [v for v in (data.get("releases") or {}).keys() if is_stable_version(v)]
    if not releases:
        return ""
    releases.sort(key=version_key)
    return releases[-1]


def fetch_github_latest_stable(repo: str, fetcher: Callable[..., str] = http_get_text) -> str:
    raw = fetcher(
        f"https://api.github.com/repos/{repo}/releases/latest",
        accept="application/vnd.github+json",
    )
    data = json.loads(raw)
    if data.get("prerelease") or data.get("draft"):
        return ""
    tag = str(data.get("tag_name") or "").strip()
    return tag if is_stable_version(tag) else ""


def fetch_chaquopy_latest_cp311(package: str, fetcher: Callable[..., str] = http_get_text) -> str:
    html = fetcher(f"https://chaquo.com/pypi-13.1/{package.lower()}/")
    wheels = re.findall(r">([^<]*cp311[^<]*\.whl)<", html)
    versions: list[str] = []
    for whl in wheels:
        parts = whl.split("-")
        if len(parts) >= 2 and is_stable_version(parts[1]):
            versions.append(parts[1])
    if not versions:
        return ""
    versions = sorted(set(versions), key=version_key)
    return versions[-1]


def compare_status(current: str, latest: str, *, hold_major: bool = False) -> str:
    if not latest:
        return "unavailable"
    cur_k = version_key(current)
    lat_k = version_key(latest)
    if cur_k >= lat_k:
        return "up-to-date"
    if cur_k and lat_k and lat_k[0] > cur_k[0]:
        return "major-held" if hold_major else "minor-available"
    if len(cur_k) >= 2 and len(lat_k) >= 2 and lat_k[1] > cur_k[1]:
        return "minor-available"
    return "patch-available"


# ---------------------------------------------------------------------------
# File parsers
# ---------------------------------------------------------------------------

def parse_gradle_wrapper(path: Path) -> dict[str, str]:
    result: dict[str, str] = {}
    if not path.is_file():
        return result
    for line in path.read_text(encoding="utf-8").splitlines():
        s = line.strip()
        if not s or s.startswith("#") or "=" not in s:
            continue
        k, v = s.split("=", 1)
        result[k.strip()] = v.strip().replace("\\:", ":")
    return result


def parse_version_catalog(path: Path) -> tuple[dict[str, str], list[tuple[str, str, str]]]:
    """Return (versions_map, libraries[(group, name, version_ref)])."""
    versions: dict[str, str] = {}
    libraries: list[tuple[str, str, str]] = []
    if not path.is_file():
        return versions, libraries

    section = ""
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("[") and line.endswith("]"):
            section = line[1:-1].strip()
            continue
        if section == "versions":
            m = re.match(r'^([A-Za-z0-9_.\-]+)\s*=\s*"([^"]+)"', line)
            if m:
                versions[m.group(1)] = m.group(2)
        elif section == "libraries":
            gm = re.search(r'group\s*=\s*"([^"]+)"', line)
            nm = re.search(r'name\s*=\s*"([^"]+)"', line)
            vm = re.search(r'version\.ref\s*=\s*"([^"]+)"', line)
            vlit = re.search(r'(?<!\.)version\s*=\s*"([^"]+)"', line)
            if gm and nm:
                ver_val = versions.get(vm.group(1), vm.group(1)) if vm else (vlit.group(1) if vlit else "")
                libraries.append((gm.group(1), nm.group(1), ver_val))
    return versions, libraries


def parse_chaquopy_pins(build_gradle: Path) -> list[tuple[str, str]]:
    """Return list of (package_name, pinned_version_or_empty) inside chaquopy pip { install(...) }."""
    if not build_gradle.is_file():
        return []
    text = build_gradle.read_text(encoding="utf-8")
    m = re.search(r"\bchaquopy\s*\{", text)
    if not m:
        return []
    start = m.end() - 1
    depth = 0
    end = len(text)
    for idx in range(start, len(text)):
        ch = text[idx]
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
            if depth == 0:
                end = idx
                break
    block = text[start + 1 : end]
    pins: list[tuple[str, str]] = []
    for item in re.findall(r'install\(\s*"([^"]+)"\s*\)', block):
        if "==" in item:
            pkg, ver = item.split("==", 1)
            pins.append((pkg.strip(), ver.strip()))
        else:
            pins.append((item.strip(), ""))
    return pins


def parse_android_build_meta(build_gradle: Path) -> dict[str, Any]:
    meta: dict[str, Any] = {
        "compileSdk": None,
        "minSdk": None,
        "targetSdk": None,
        "ndkVersion": None,
        "cmakeVersion": None,
        "javaCompatibility": None,
        "hasLegacyKotlinOptions": False,
        "hasCompilerOptions": False,
        "chaquopyPython": None,
        "abiFilters": [],
    }
    if not build_gradle.is_file():
        return meta
    text = build_gradle.read_text(encoding="utf-8")
    for field in ("compileSdk", "minSdk", "targetSdk"):
        m = re.search(rf"\b{field}\s*=\s*(\d+)", text)
        if m:
            meta[field] = int(m.group(1))
    m_ndk = re.search(r'ndkVersion\s*=\s*"([^"]+)"', text)
    if m_ndk:
        meta["ndkVersion"] = m_ndk.group(1)
    m_cmake = re.search(r'cmake\s*\{[^}]*version\s*=\s*"([^"]+)"', text, re.S)
    if m_cmake:
        meta["cmakeVersion"] = m_cmake.group(1)
    m_java = re.search(r"sourceCompatibility\s*=\s*JavaVersion\.VERSION_(\d+)", text)
    if m_java:
        meta["javaCompatibility"] = int(m_java.group(1))
    meta["hasLegacyKotlinOptions"] = bool(re.search(r"\bkotlinOptions\s*\{", text))
    meta["hasCompilerOptions"] = bool(re.search(r"\bcompilerOptions\s*\{", text))
    m_py = re.search(r'chaquopy\s*\{.*?defaultConfig\s*\{.*?version\s*=\s*"([^"]+)"', text, re.S)
    if m_py:
        meta["chaquopyPython"] = m_py.group(1)
    m_abi = re.search(r"abiFilters\s*\+=\s*listOf\(([^)]+)\)", text)
    if m_abi:
        meta["abiFilters"] = re.findall(r'"([^"]+)"', m_abi.group(1))
    return meta


def parse_workflow_actions(workflow_path: Path) -> list[tuple[int, str, str]]:
    """Return list of (line_no, action_name, ref) for every `uses:` directive."""
    entries: list[tuple[int, str, str]] = []
    if not workflow_path.is_file():
        return entries
    for lineno, raw in enumerate(workflow_path.read_text(encoding="utf-8").splitlines(), 1):
        m = re.match(r"^\s*(?:-\s*)?uses:\s*([A-Za-z0-9_.\-/]+)@([^\s#]+)", raw)
        if m:
            entries.append((lineno, m.group(1), m.group(2)))
    return entries


# ---------------------------------------------------------------------------
# Audit orchestration
# ---------------------------------------------------------------------------

def run_audit(repo_root: Path, *, online: bool = False, fetcher: Callable[..., str] = http_get_text) -> dict[str, Any]:
    findings: list[Finding] = []
    upstream_checks: list[UpstreamCheck] = []
    summary: dict[str, Any] = {
        "timestampUtc": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "mode": "online" if online else "offline",
        "repoRoot": str(repo_root),
    }

    # 1. Gradle Wrapper
    wrapper_path = repo_root / "android-app/gradle/wrapper/gradle-wrapper.properties"
    wrapper = parse_gradle_wrapper(wrapper_path)
    dist_url = wrapper.get("distributionUrl", "")
    dist_sha = wrapper.get("distributionSha256Sum", "")
    m_gradle = re.search(r"gradle-([0-9][0-9A-Za-z.\-]+)-(?:bin|all)\.zip", dist_url)
    gradle_ver = m_gradle.group(1) if m_gradle else ""
    summary["gradleWrapper"] = {
        "version": gradle_ver,
        "sha256Pinned": bool(SHA256_RE.match(dist_sha)),
        "validateDistributionUrl": wrapper.get("validateDistributionUrl", ""),
    }
    if not gradle_ver:
        findings.append(Finding("high", "gradle", "gradle-wrapper", "Unable to determine Gradle Wrapper version from distributionUrl."))
    elif not is_stable_version(gradle_ver):
        findings.append(Finding("critical", "gradle", "gradle-wrapper", f"Gradle Wrapper uses non-stable version: {gradle_ver} ({classify_release_channel(gradle_ver)})."))
    if not SHA256_RE.match(dist_sha):
        findings.append(Finding("high", "security", "gradle-wrapper", "Missing or invalid distributionSha256Sum in gradle-wrapper.properties.", "Pin official Gradle SHA-256 checksum from services.gradle.org."))
    if wrapper.get("validateDistributionUrl", "").lower() != "true":
        findings.append(Finding("warning", "security", "gradle-wrapper", "validateDistributionUrl is not set to true in gradle-wrapper.properties."))

    # 2. Gradle Version Catalog
    toml_path = repo_root / "android-app/gradle/libs.versions.toml"
    versions, libraries = parse_version_catalog(toml_path)
    summary["versionCatalogCount"] = len(versions)
    summary["gradleVersions"] = versions

    for key, val in versions.items():
        if not is_stable_version(val):
            findings.append(
                Finding(
                    "critical",
                    "stability",
                    f"libs.versions.toml:{key}",
                    f"Non-stable version '{val}' ({classify_release_channel(val)}) detected.",
                    "Replace with latest compatible stable release.",
                )
            )

    for group, artifact, ver in libraries:
        coord = f"{group}:{artifact}"
        if coord in KNOWN_DEPRECATED_COORDS:
            sev, rec = KNOWN_DEPRECATED_COORDS[coord]
            findings.append(Finding(sev, "deprecation", coord, f"Deprecated/archived dependency in use (version {ver}).", rec))

    # 3. Android build.gradle.kts & compatibility matrix
    app_gradle = repo_root / "android-app/app/build.gradle.kts"
    build_meta = parse_android_build_meta(app_gradle)
    summary["androidBuild"] = build_meta

    if build_meta["hasLegacyKotlinOptions"]:
        findings.append(
            Finding(
                "medium",
                "deprecation",
                "android-app/app/build.gradle.kts",
                "Legacy kotlinOptions { ... } DSL detected.",
                "Migrate to Kotlin 2.0+ kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_21) } }.",
            )
        )

    # Compatibility checks
    agp_ver = versions.get("agp", "")
    kotlin_ver = versions.get("kotlin", "")
    ksp_ver = versions.get("ksp", "")
    chaquopy_ver = versions.get("chaquopy", "")
    compose_bom = versions.get("composeBom", "")
    ffmpeg_ver = versions.get("ffmpegKit16kb", "")

    if kotlin_ver and ksp_ver:
        ksp_k = version_key(ksp_ver)
        if ksp_k < (2, 3) and not ksp_ver.startswith(f"{kotlin_ver}-"):
            findings.append(
                Finding(
                    "critical",
                    "compatibility",
                    "kotlin/ksp",
                    f"KSP '{ksp_ver}' does not match Kotlin '{kotlin_ver}' prefix (required for KSP < 2.3).",
                    "Align KSP version prefix with Kotlin version or upgrade both together to KSP >= 2.3.",
                )
            )

    if agp_ver and gradle_ver:
        agp_k = version_key(agp_ver)
        gr_k = version_key(gradle_ver)
        if agp_k < (9, 0) and gr_k >= (9, 0):
            findings.append(
                Finding(
                    "critical",
                    "compatibility",
                    "agp/gradle",
                    f"AGP {agp_ver} (8.x line) is incompatible with Gradle {gradle_ver} (9.x line).",
                    "Keep Gradle 8.13–8.14.x with AGP 8.13.x, or upgrade AGP to 9.x together with Gradle 9.x.",
                )
            )
        if agp_k >= (9, 0) and gr_k < (9, 1):
            findings.append(Finding("critical", "compatibility", "agp/gradle", f"AGP {agp_ver} requires Gradle >= 9.1.0 (found {gradle_ver})."))
        if agp_k >= (8, 13) and gr_k < (8, 13):
            findings.append(Finding("critical", "compatibility", "agp/gradle", f"AGP {agp_ver} requires Gradle >= 8.13 (found {gradle_ver})."))

    if agp_ver and kotlin_ver:
        if version_key(agp_ver) < (9, 0) and version_key(kotlin_ver) >= (2, 4):
            findings.append(
                Finding(
                    "critical",
                    "compatibility",
                    "agp/kotlin",
                    f"Kotlin {kotlin_ver} exceeds the validated range for AGP {agp_ver} (8.13.x supports up to Kotlin 2.3).",
                    "Coordinate Kotlin 2.4+/2.5+ upgrade with AGP 9.x, Gradle 9.x, KSP 2.3+, and Compose BOM.",
                )
            )

    # Verified Maven Central / Google Maven kotlin-stdlib, compileSdk, minAGP, and Hilt coupling rules
    compile_sdk = build_meta["compileSdk"]
    if kotlin_ver:
        kt_k = version_key(kotlin_ver)
        agp_k = version_key(agp_ver) if agp_ver else None

        kotlin_floor_checks: list[tuple[str, tuple[int, ...], tuple[int, ...], str]] = [
            ("kotlinxSerialization", (1, 12), (2, 4, 10), "kotlinx-serialization-json 1.12+"),
            ("kotlinxSerialization", (1, 11), (2, 3, 20), "kotlinx-serialization-json 1.11+"),
            ("kotlinxSerialization", (1, 10), (2, 3, 0), "kotlinx-serialization-json 1.10+"),
            ("kotlinxSerialization", (1, 9), (2, 2, 0), "kotlinx-serialization-json 1.9+"),
            ("kotlinxSerialization", (1, 8, 1), (2, 1, 20), "kotlinx-serialization-json 1.8.1+"),
            ("kotlinxSerialization", (1, 8), (2, 1, 0), "kotlinx-serialization-json 1.8+"),
            ("coroutines", (1, 11), (2, 2, 20), "kotlinx-coroutines-android 1.11+"),
            ("coroutines", (1, 10), (2, 1, 0), "kotlinx-coroutines-android 1.10+"),
            ("mockk", (1, 14, 9), (2, 2, 21), "io.mockk:mockk 1.14.9+"),
            ("mockk", (1, 14, 6), (2, 1, 20), "io.mockk:mockk 1.14.6+"),
            ("coreKtx", (1, 20), (2, 2, 20), "androidx.core:core-ktx 1.20+"),
            ("coreKtx", (1, 18), (2, 1, 20), "androidx.core:core-ktx 1.18+"),
            ("navigationCompose", (2, 10), (2, 1, 20), "androidx.navigation:navigation-compose 2.10+"),
            ("hiltWork", (1, 4), (2, 2, 20), "androidx.hilt:hilt-work / hilt-navigation-compose 1.4+"),
            ("hilt", (2, 60), (2, 3, 20), "com.google.dagger:hilt-android 2.60+"),
            ("hilt", (2, 59), (2, 2, 20), "com.google.dagger:hilt-android 2.59+"),
            ("hilt", (2, 56), (2, 1, 10), "com.google.dagger:hilt-android 2.56+"),
            ("work", (2, 12), (2, 1, 20), "androidx.work:work-runtime-ktx 2.12+"),
            ("appcompat", (1, 8), (2, 1, 20), "androidx.appcompat:appcompat 1.8+"),
        ]
        reported_kt: set[str] = set()
        for key, min_lib, min_kt, label in kotlin_floor_checks:
            lib_ver = versions.get(key, "")
            if not lib_ver or key in reported_kt:
                continue
            if version_key(lib_ver) >= min_lib and kt_k < min_kt:
                reported_kt.add(key)
                req_kt = ".".join(str(x) for x in min_kt)
                findings.append(
                    Finding(
                        "critical",
                        "compatibility",
                        f"kotlin/{key}",
                        f"{label} (configured {lib_ver}) requires kotlin-stdlib >= {req_kt} (project uses Kotlin {kotlin_ver}).",
                        "Pin a Kotlin-compatible release or upgrade Kotlin/KSP/AGP/Compose BOM together.",
                    )
                )

        # compileSdk & minAGP checks from Google Maven aar-metadata.properties
        aar_checks: list[tuple[str, tuple[int, ...], int, tuple[int, ...], str]] = [
            ("coreKtx", (1, 19), 37, (9, 1, 0), "androidx.core:core-ktx 1.19+"),
            ("coreKtx", (1, 17), 36, (8, 9, 1), "androidx.core:core-ktx 1.17+"),
            ("navigationCompose", (2, 10), 37, (9, 1, 0), "androidx.navigation:navigation-compose 2.10+"),
            ("hiltWork", (1, 4), 37, (9, 1, 0), "androidx.hilt:hilt-navigation-compose 1.4+"),
        ]
        reported_aar: set[str] = set()
        for key, min_lib, min_sdk_req, min_agp_req, label in aar_checks:
            lib_ver = versions.get(key, "")
            if not lib_ver or key in reported_aar:
                continue
            if version_key(lib_ver) >= min_lib:
                reasons: list[str] = []
                if compile_sdk is not None and compile_sdk < min_sdk_req:
                    reasons.append(f"compileSdk >= {min_sdk_req} (found {compile_sdk})")
                if agp_k is not None and agp_k < min_agp_req:
                    reasons.append(f"AGP >= {'.'.join(str(x) for x in min_agp_req)} (found {agp_ver})")
                if reasons:
                    reported_aar.add(key)
                    findings.append(
                        Finding(
                            "critical",
                            "compatibility",
                            f"android-sdk/{key}",
                            f"{label} (configured {lib_ver}) requires {' and '.join(reasons)}.",
                            "Hold upgrade until compileSdk and AGP are bumped together in a coordinated PR.",
                        )
                    )

        hilt_ver = versions.get("hilt", "")
        hilt_work_ver = versions.get("hiltWork", "")
        if hilt_ver and hilt_work_ver:
            hw_k = version_key(hilt_work_ver)
            h_k = version_key(hilt_ver)
            if hw_k >= (1, 4) and h_k < (2, 59):
                findings.append(
                    Finding(
                        "critical",
                        "compatibility",
                        "hilt/hiltWork",
                        f"androidx.hilt:hilt-work {hilt_work_ver} requires dagger hilt-android >= 2.59 (found {hilt_ver}).",
                    )
                )
            elif hw_k >= (1, 3) and h_k < (2, 54):
                findings.append(
                    Finding(
                        "critical",
                        "compatibility",
                        "hilt/hiltWork",
                        f"androidx.hilt:hilt-work {hilt_work_ver} requires dagger hilt-android >= 2.54 (found {hilt_ver}).",
                    )
                )

    if chaquopy_ver and build_meta["minSdk"] is not None:
        ch_k = version_key(chaquopy_ver)
        if ch_k >= (17, 0) and build_meta["minSdk"] < 24:
            findings.append(Finding("critical", "compatibility", "chaquopy/minSdk", f"Chaquopy {chaquopy_ver} requires minSdk >= 24 (found {build_meta['minSdk']})."))

    if compose_bom and kotlin_ver:
        if version_key(compose_bom) >= (2026, 1) and version_key(kotlin_ver) < (2, 2):
            findings.append(Finding("critical", "compatibility", "composeBom/kotlin", f"Compose BOM {compose_bom} requires Kotlin >= 2.2 (found {kotlin_ver})."))

    if build_meta["javaCompatibility"] is not None and build_meta["javaCompatibility"] < 17:
        findings.append(Finding("high", "compatibility", "java", f"Java compatibility {build_meta['javaCompatibility']} is below minimum JDK 17 required by AGP 8+/Chaquopy 17+."))

    # 4. Chaquopy pip pinning check
    pins = parse_chaquopy_pins(app_gradle)
    summary["chaquopyPins"] = [{"package": p, "version": v or "UNPINNED"} for p, v in pins]
    for pkg, ver in pins:
        if not ver:
            findings.append(
                Finding(
                    "high",
                    "pinning",
                    f"chaquopy:{pkg}",
                    f"Unpinned Chaquopy Python package '{pkg}' hurts build reproducibility and risks silent upstream breakage.",
                    "Pin to a verified stable version (and verify cp311 wheel availability on chaquo.com for C-extension packages).",
                )
            )
        elif not is_stable_version(ver):
            findings.append(Finding("critical", "stability", f"chaquopy:{pkg}", f"Chaquopy package '{pkg}' pinned to non-stable version '{ver}'."))

    # 5. whisper.cpp submodule & CI pin consistency
    gitmodules_path = repo_root / ".gitmodules"
    whisper_branch = ""
    if gitmodules_path.is_file():
        m_w = re.search(r'\[submodule "android-app/app/src/main/cpp/whisper\.cpp"\].*?branch\s*=\s*(\S+)', gitmodules_path.read_text(encoding="utf-8"), re.S)
        if m_w:
            whisper_branch = m_w.group(1)
    ci_path = repo_root / ".github/workflows/ci.yml"
    ci_whisper_sha = ""
    if ci_path.is_file():
        m_ws = re.search(r'PINNED_SHA="([0-9a-f]{40})"', ci_path.read_text(encoding="utf-8"))
        if m_ws:
            ci_whisper_sha = m_ws.group(1)
    summary["whisperCpp"] = {"branch": whisper_branch, "ciPinnedSha": ci_whisper_sha}
    if whisper_branch and not is_stable_version(whisper_branch):
        findings.append(Finding("high", "stability", "whisper.cpp", f"whisper.cpp submodule tracks non-stable ref '{whisper_branch}'."))
    if not ci_whisper_sha:
        findings.append(Finding("warning", "pinning", "whisper.cpp", "CI does not verify a 40-char pinned commit SHA for whisper.cpp."))

    # 6. Go Backend & Dockerfile EOL checks
    go_mod = repo_root / "backend/go.mod"
    go_mod_ver = ""
    if go_mod.is_file():
        m_go = re.search(r"^go\s+([0-9]+\.[0-9]+(?:\.[0-9]+)?)", go_mod.read_text(encoding="utf-8"), re.M)
        if m_go:
            go_mod_ver = m_go.group(1)
            gk = version_key(go_mod_ver)
            if gk[:2] < MIN_SUPPORTED_GO:
                findings.append(
                    Finding(
                        "high",
                        "eol",
                        "backend/go.mod",
                        f"Go {go_mod_ver} is End-of-Life (minimum supported: {MIN_SUPPORTED_GO[0]}.{MIN_SUPPORTED_GO[1]}).",
                        f"Upgrade Go directive and CI/Dockerfile toolchains to Go {MIN_SUPPORTED_GO[0]}.{MIN_SUPPORTED_GO[1]}+.",
                    )
                )
    dockerfile = repo_root / "backend/Dockerfile"
    docker_go_ver = ""
    docker_alpine_ver = ""
    if dockerfile.is_file():
        df_txt = dockerfile.read_text(encoding="utf-8")
        m_dg = re.search(r"FROM\s+golang:([0-9]+\.[0-9]+(?:\.[0-9]+)?)", df_txt)
        if m_dg:
            docker_go_ver = m_dg.group(1)
            if version_key(docker_go_ver)[:2] < MIN_SUPPORTED_GO:
                findings.append(Finding("high", "eol", "backend/Dockerfile", f"Builder image golang:{docker_go_ver} is End-of-Life."))
            elif go_mod_ver and version_key(docker_go_ver)[:2] > version_key(go_mod_ver)[:2]:
                findings.append(
                    Finding(
                        "warning",
                        "compatibility",
                        "backend/Dockerfile",
                        f"Builder image golang:{docker_go_ver} is ahead of backend/go.mod ({go_mod_ver}); keep Go versions aligned across Dockerfile, go.mod, and CI.",
                    )
                )
        m_da = re.search(r"FROM\s+alpine:([0-9]+\.[0-9]+(?:\.[0-9]+)?)", df_txt)
        if m_da:
            docker_alpine_ver = m_da.group(1)
            if version_key(docker_alpine_ver)[:2] < MIN_SUPPORTED_ALPINE:
                findings.append(Finding("high", "eol", "backend/Dockerfile", f"Runtime image alpine:{docker_alpine_ver} is End-of-Life or approaching EOL (minimum supported: {MIN_SUPPORTED_ALPINE[0]}.{MIN_SUPPORTED_ALPINE[1]})."))
    summary["backend"] = {"goMod": go_mod_ver, "dockerGo": docker_go_ver, "dockerAlpine": docker_alpine_ver}

    # 7. GitHub Actions workflow security & hygiene audit
    workflows_dir = repo_root / ".github/workflows"
    workflow_files = sorted(workflows_dir.glob("*.y*ml")) if workflows_dir.is_dir() else []
    summary["workflowsChecked"] = [wf.name for wf in workflow_files]
    for wf in workflow_files:
        txt = wf.read_text(encoding="utf-8")
        if "timeout-minutes:" not in txt:
            findings.append(Finding("warning", "ci-hygiene", wf.name, "Workflow has no job timeout-minutes configured.", "Add timeout-minutes to prevent hung builds from consuming runner quota."))
        if "permissions:" not in txt:
            findings.append(Finding("warning", "security", wf.name, "Workflow missing explicit least-privilege permissions block."))
        for lineno, action, ref in parse_workflow_actions(wf):
            if not SHA40_RE.match(ref):
                findings.append(
                    Finding(
                        "medium",
                        "security",
                        f"{wf.name}:{lineno}",
                        f"Action '{action}@{ref}' uses a mutable tag instead of an immutable 40-char commit SHA.",
                        f"Pin '{action}' to its verified release commit SHA with '# {ref}' comment.",
                    )
                )
            if action == "actions/upload-artifact":
                tag_hint = ref
                line_raw = txt.splitlines()[lineno - 1]
                m_c = re.search(r"#\s*(v\d+(?:\.\d+)*)", line_raw)
                if m_c:
                    tag_hint = m_c.group(1)
                if tag_hint.startswith("v") and version_key(tag_hint)[0] < MIN_UPLOAD_ARTIFACT_MAJOR:
                    findings.append(
                        Finding(
                            "medium",
                            "outdated-action",
                            f"{wf.name}:{lineno}",
                            f"{action} ({tag_hint}) is behind major v{MIN_UPLOAD_ARTIFACT_MAJOR}.",
                            f"Upgrade to actions/upload-artifact v{MIN_UPLOAD_ARTIFACT_MAJOR}.x pinned by SHA.",
                        )
                    )
        for m_gov in re.finditer(r"go-version:\s*['\"]?([0-9]+\.[0-9]+(?:\.[0-9]+)?)", txt):
            if version_key(m_gov.group(1))[:2] < MIN_SUPPORTED_GO:
                findings.append(Finding("high", "eol", wf.name, f"CI configures EOL Go toolchain '{m_gov.group(1)}'."))

    # 8. Lockfile & Node runtime/@types/node consistency check
    has_npm_lock = (repo_root / "package-lock.json").is_file()
    has_bun_lock = (repo_root / "bun.lock").is_file()
    summary["jsLockfiles"] = {"packageLockJson": has_npm_lock, "bunLock": has_bun_lock}
    if not has_npm_lock:
        findings.append(Finding("medium", "lockfile", "npm", "package-lock.json is missing; npm ci and npm audit cannot run deterministically.", "Run 'npm install --package-lock-only'."))

    pkg_json_path = repo_root / "package.json"
    if pkg_json_path.is_file() and ci_path.is_file():
        try:
            pkg_data = json.loads(pkg_json_path.read_text(encoding="utf-8"))
            types_node = str((pkg_data.get("devDependencies") or {}).get("@types/node", "")).strip()
            ci_node_m = re.search(r"node-version:\s*['\"]?(\d+)", ci_path.read_text(encoding="utf-8"))
            if types_node and ci_node_m:
                types_major = version_key(types_node)[0]
                ci_node_major = int(ci_node_m.group(1))
                if types_major > ci_node_major:
                    findings.append(
                        Finding(
                            "high",
                            "compatibility",
                            "@types/node",
                            f"@types/node ({types_node}) targets Node {types_major} while CI runs Node {ci_node_major}; newer Node APIs would pass tsc and crash at runtime.",
                            f"Keep @types/node aligned with Node {ci_node_major} until CI/runtime are upgraded.",
                        )
                    )
        except (OSError, json.JSONDecodeError, ValueError):
            pass

    # 9. Dependabot presence
    dependabot_path = repo_root / ".github/dependabot.yml"
    summary["dependabotConfigured"] = dependabot_path.is_file()
    if not dependabot_path.is_file():
        findings.append(Finding("warning", "automation", "dependabot", ".github/dependabot.yml is not configured."))

    # 10. Online upstream checks (stable releases only)
    if online:
        maven_central = "https://repo1.maven.org/maven2"
        google_maven = "https://dl.google.com/dl/android/maven2"
        targets = [
            ("google-maven", "com.android.tools.build:gradle", agp_ver, lambda: fetch_maven_latest_stable(google_maven, "com.android.tools.build", "gradle", fetcher), True),
            ("maven-central", "org.jetbrains.kotlin:kotlin-gradle-plugin", kotlin_ver, lambda: fetch_maven_latest_stable(maven_central, "org.jetbrains.kotlin", "kotlin-gradle-plugin", fetcher), True),
            ("maven-central", "com.google.devtools.ksp", ksp_ver, lambda: fetch_maven_latest_stable(maven_central, "com.google.devtools.ksp", "symbol-processing-gradle-plugin", fetcher), True),
            ("google-maven", "androidx.compose:compose-bom", compose_bom, lambda: fetch_maven_latest_stable(google_maven, "androidx.compose", "compose-bom", fetcher), True),
            ("maven-central", "com.chaquo.python:gradle", chaquopy_ver, lambda: fetch_maven_latest_stable(maven_central, "com.chaquo.python", "gradle", fetcher), True),
            ("maven-central", "com.moizhassan.ffmpeg:ffmpeg-kit-16kb", ffmpeg_ver, lambda: fetch_maven_latest_stable(maven_central, "com.moizhassan.ffmpeg", "ffmpeg-kit-16kb", fetcher), False),
            ("maven-central", "com.squareup.okhttp3:okhttp", versions.get("okhttp", ""), lambda: fetch_maven_latest_stable(maven_central, "com.squareup.okhttp3", "okhttp", fetcher), True),
            ("maven-central", "com.squareup.retrofit2:retrofit", versions.get("retrofit", ""), lambda: fetch_maven_latest_stable(maven_central, "com.squareup.retrofit2", "retrofit", fetcher), True),
            ("maven-central", "io.coil-kt:coil-compose", versions.get("coil", ""), lambda: fetch_maven_latest_stable(maven_central, "io.coil-kt", "coil-compose", fetcher), True),
            ("google-maven", "androidx.room:room-runtime", versions.get("room", ""), lambda: fetch_maven_latest_stable(google_maven, "androidx.room", "room-runtime", fetcher), True),
            ("google-maven", "androidx.biometric:biometric", versions.get("biometric", ""), lambda: fetch_maven_latest_stable(google_maven, "androidx.biometric", "biometric", fetcher), False),
            ("github", "ggml-org/whisper.cpp", whisper_branch, lambda: fetch_github_latest_stable("ggml-org/whisper.cpp", fetcher), False),
        ]
        for eco, name, cur, fn, hold_major in targets:
            if not cur:
                continue
            try:
                latest = fn()
                status = compare_status(cur, latest, hold_major=hold_major)
                upstream_checks.append(UpstreamCheck(eco, name, cur, latest or "unavailable", status))
            except Exception as exc:
                upstream_checks.append(UpstreamCheck(eco, name, cur, "unavailable", "unavailable", str(exc)[:120]))

        for pkg, ver in pins:
            try:
                if pkg.lower() in CHAQUOPY_INDEX_ONLY_PACKAGES:
                    latest = fetch_chaquopy_latest_cp311(pkg, fetcher)
                    note = "Chaquopy cp311 wheel index (chaquo.com/pypi-13.1)"
                else:
                    latest = fetch_pypi_latest_stable(pkg, fetcher)
                    note = "PyPI stable"
                status = compare_status(ver, latest, hold_major=False) if ver else "minor-available"
                upstream_checks.append(UpstreamCheck("chaquopy-pip", pkg, ver or "UNPINNED", latest or "unavailable", status, note))
            except Exception as exc:
                upstream_checks.append(UpstreamCheck("chaquopy-pip", pkg, ver or "UNPINNED", "unavailable", "unavailable", str(exc)[:120]))

    severity_counts: dict[str, int] = {"critical": 0, "high": 0, "medium": 0, "warning": 0, "info": 0}
    for f in findings:
        severity_counts[f.severity] = severity_counts.get(f.severity, 0) + 1

    return {
        "summary": summary,
        "severityCounts": severity_counts,
        "findings": [f.to_dict() for f in findings],
        "upstreamChecks": [u.to_dict() for u in upstream_checks],
    }


def render_markdown(report: dict[str, Any]) -> str:
    s = report["summary"]
    ab = s.get("androidBuild", {})
    gv = s.get("gradleVersions", {})
    sc = report["severityCounts"]
    lines = [
        "# InstaFlow Dependency & Compatibility Audit Report",
        "",
        f"- **Timestamp (UTC):** `{s['timestampUtc']}`",
        f"- **Mode:** `{s['mode']}`",
        f"- **Findings:** critical=`{sc.get('critical', 0)}`, high=`{sc.get('high', 0)}`, medium=`{sc.get('medium', 0)}`, warning=`{sc.get('warning', 0)}`",
        "",
        "## Native Android Compatibility Matrix",
        "",
        "| Component | Configured Version | Notes |",
        "| :--- | :--- | :--- |",
        f"| Gradle Wrapper | `{s['gradleWrapper']['version']}` | sha256Pinned=`{s['gradleWrapper']['sha256Pinned']}` |",
        f"| AGP | `{gv.get('agp', 'n/a')}` | Coupled with Gradle / Kotlin / KSP |",
        f"| Kotlin / KSP | `{gv.get('kotlin', 'n/a')}` / `{gv.get('ksp', 'n/a')}` | compilerOptions=`{ab.get('hasCompilerOptions')}`, legacyKotlinOptions=`{ab.get('hasLegacyKotlinOptions')}` |",
        f"| Java / JDK | `VERSION_{ab.get('javaCompatibility', 'n/a')}` | Required >= 17 for AGP 8+/Chaquopy 17+ |",
        f"| Android SDK | compile=`{ab.get('compileSdk')}` / target=`{ab.get('targetSdk')}` / min=`{ab.get('minSdk')}` | Chaquopy 17 requires minSdk >= 24 |",
        f"| NDK / CMake | `{ab.get('ndkVersion')}` / `{ab.get('cmakeVersion')}` | ABI: `{', '.join(ab.get('abiFilters', []))}` |",
        f"| FFmpeg (16KB LGPL) | `{gv.get('ffmpegKit16kb', 'n/a')}` | `com.moizhassan.ffmpeg:ffmpeg-kit-16kb` |",
        f"| Chaquopy / Python | `{gv.get('chaquopy', 'n/a')}` / `{ab.get('chaquopyPython')}` | Pins: `{len(s.get('chaquopyPins', []))}` packages |",
        f"| whisper.cpp | `{s['whisperCpp']['branch']}` | CI SHA: `{s['whisperCpp']['ciPinnedSha'][:12] or 'missing'}` |",
        f"| Go Backend / Docker | go=`{s['backend']['goMod']}` / builder=`{s['backend']['dockerGo']}` / alpine=`{s['backend']['dockerAlpine']}` | Supported floors: Go >= {MIN_SUPPORTED_GO[0]}.{MIN_SUPPORTED_GO[1]}, Alpine >= {MIN_SUPPORTED_ALPINE[0]}.{MIN_SUPPORTED_ALPINE[1]} |",
        "",
    ]

    if report["findings"]:
        lines += [
            "## Findings (Security, Deprecation, EOL, Pinning & Compatibility)",
            "",
            "| Severity | Category | Component | Message | Recommendation |",
            "| :--- | :--- | :--- | :--- | :--- |",
        ]
        for f in report["findings"]:
            lines.append(
                f"| **{f['severity'].upper()}** | `{f['category']}` | `{f['component']}` | {f['message']} | {f['recommendation']} |"
            )
        lines.append("")
    else:
        lines += ["## Findings", "", "No compatibility, deprecation, EOL, or pinning issues detected.", ""]

    if report["upstreamChecks"]:
        lines += [
            "## Upstream Stable Version Checks",
            "",
            "| Ecosystem | Artifact | Current | Latest Stable | Status | Note |",
            "| :--- | :--- | :--- | :--- | :--- | :--- |",
        ]
        for u in report["upstreamChecks"]:
            lines.append(
                f"| `{u['ecosystem']}` | `{u['name']}` | `{u['current']}` | `{u['latest_stable']}` | `{u['status']}` | {u['note']} |"
            )
        lines.append("")

    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="InstaFlow dependency & compatibility auditor")
    parser.add_argument("--repo-root", default=".", help="Path to repository root")
    parser.add_argument("--online", action="store_true", help="Query upstream registries for latest stable releases")
    parser.add_argument("--report-md", default="", help="Optional path to write Markdown report")
    parser.add_argument("--report-json", default="", help="Optional path to write JSON report")
    parser.add_argument("--fail-on-critical", action="store_true", help="Exit non-zero if any critical finding exists")
    parser.add_argument("--fail-on-high", action="store_true", help="Exit non-zero if any critical or high finding exists")
    args = parser.parse_args(argv)

    repo_root = Path(args.repo_root).resolve()
    report = run_audit(repo_root, online=args.online)
    md = render_markdown(report)

    if args.report_md:
        out_md = Path(args.report_md)
        out_md.parent.mkdir(parents=True, exist_ok=True)
        out_md.write_text(md, encoding="utf-8")
    if args.report_json:
        out_json = Path(args.report_json)
        out_json.parent.mkdir(parents=True, exist_ok=True)
        out_json.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")

    print(md)

    sc = report["severityCounts"]
    if args.fail_on_critical and sc.get("critical", 0) > 0:
        return 1
    if args.fail_on_high and (sc.get("critical", 0) > 0 or sc.get("high", 0) > 0):
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
