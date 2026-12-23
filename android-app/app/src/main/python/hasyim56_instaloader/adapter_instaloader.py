"""Adapters for URL validation, shortcode extraction, path safety, cancellation, and env probing."""

from __future__ import annotations

import importlib
import ipaddress
import os
import re
import ssl
import sys
import threading
from typing import Any, Dict, Optional, Tuple
from urllib.parse import urlparse

from .config_instaloader import (
    ALLOWED_IMAGE_EXTENSIONS,
    ALLOWED_INSTAGRAM_HOSTS,
    ALLOWED_VIDEO_EXTENSIONS,
    CONTENT_TYPE_TO_EXT,
    HASYIM56_INSTALOADER_PLUGIN_SIGNATURE,
    VIDEO_CONTENT_TYPE_TO_EXT,
)
from .errors_instaloader import InstaloaderEngineError

_IG_PATH_RE = re.compile(r"^/(?:[A-Za-z0-9._]{1,30}/)?(p|reel|reels|tv)/([A-Za-z0-9_-]{4,64})/?$")
_SAFE_SEGMENT_RE = re.compile(r"[^A-Za-z0-9._-]")

_CANCEL_LOCK = threading.Lock()
_CANCELLED_JOBS: set[str] = set()


def request_cancel_instaloader(job_id: str) -> None:
    if not job_id:
        return
    with _CANCEL_LOCK:
        _CANCELLED_JOBS.add(job_id)


def clear_cancel_instaloader(job_id: str) -> None:
    if not job_id:
        return
    with _CANCEL_LOCK:
        _CANCELLED_JOBS.discard(job_id)


def is_cancelled_instaloader(job_id: str) -> bool:
    if not job_id:
        return False
    with _CANCEL_LOCK:
        return job_id in _CANCELLED_JOBS


def validate_instagram_shortcode_url(raw_url: str) -> Tuple[str, str, str]:
    """Validate an Instagram HTTPS URL and return (normalized_url, shortcode, media_type)."""
    candidate = (raw_url or "").strip()
    if not candidate:
        raise InstaloaderEngineError("INVALID_URL", "URL must not be empty.", retryable=False, stage="VALIDATING")
    if len(candidate) > 2048:
        raise InstaloaderEngineError("INVALID_URL", "URL exceeds maximum length.", retryable=False, stage="VALIDATING")

    parsed = urlparse(candidate)
    if parsed.scheme.lower() != "https":
        raise InstaloaderEngineError(
            "INVALID_URL",
            "Only HTTPS Instagram URLs are allowed.",
            retryable=False,
            stage="VALIDATING",
        )
    if parsed.username or parsed.password:
        raise InstaloaderEngineError(
            "INVALID_URL",
            "Embedded URL credentials are not permitted.",
            retryable=False,
            stage="VALIDATING",
        )

    host = (parsed.hostname or "").lower()
    if not host:
        raise InstaloaderEngineError("INVALID_URL", "Missing URL hostname.", retryable=False, stage="VALIDATING")

    try:
        ipaddress.ip_address(host)
        raise InstaloaderEngineError(
            "INVALID_URL",
            "Direct IP literal hosts are blocked.",
            retryable=False,
            stage="VALIDATING",
        )
    except ValueError:
        pass

    if host not in ALLOWED_INSTAGRAM_HOSTS:
        raise InstaloaderEngineError(
            "INVALID_URL",
            f"Unsupported host '{host}'. Only official Instagram domains are allowed.",
            retryable=False,
            stage="VALIDATING",
        )

    if parsed.port is not None and parsed.port != 443:
        raise InstaloaderEngineError(
            "INVALID_URL",
            "Non-standard ports are not permitted.",
            retryable=False,
            stage="VALIDATING",
        )

    path = parsed.path or ""
    if ".." in path:
        raise InstaloaderEngineError(
            "INVALID_URL",
            "Path traversal sequences are blocked.",
            retryable=False,
            stage="VALIDATING",
        )

    match = _IG_PATH_RE.match(path)
    if not match:
        raise InstaloaderEngineError(
            "INVALID_URL",
            "URL must point to an Instagram Post (/p/), Reel (/reel/), or Video (/tv/).",
            retryable=False,
            stage="VALIDATING",
        )

    segment = match.group(1).lower()
    shortcode = match.group(2)
    if ".." in shortcode or "/" in shortcode:
        raise InstaloaderEngineError("INVALID_URL", "Invalid Instagram shortcode.", retryable=False, stage="VALIDATING")

    canonical_seg = "reel" if segment in ("reel", "reels") else ("tv" if segment == "tv" else "p")
    media_type = "REEL" if canonical_seg == "reel" else ("VIDEO" if canonical_seg == "tv" else "POST")
    return f"https://www.instagram.com/{canonical_seg}/{shortcode}/", shortcode, media_type


def sanitize_filename_segment(raw: str, fallback: str = "item") -> str:
    cleaned = _SAFE_SEGMENT_RE.sub("_", (raw or "").strip()).strip("._-")
    return cleaned[:80] if cleaned else fallback


def safe_output_path_instaloader(base_dir: str, relative_parts: Tuple[str, ...]) -> str:
    """Confine resolved output file path strictly inside base_dir."""
    if not base_dir:
        raise InstaloaderEngineError("STORAGE_FULL", "Work directory is not configured.", retryable=False, stage="STORAGE")
    real_base = os.path.realpath(base_dir)
    os.makedirs(real_base, exist_ok=True)
    clean_parts = []
    for part in relative_parts:
        base = os.path.basename(str(part))
        if not base or base in (".", ".."):
            raise InstaloaderEngineError("INVALID_ARGUMENT", "Invalid output path segment.", retryable=False, stage="STORAGE")
        clean_parts.append(sanitize_filename_segment(base, "file"))
    resolved = os.path.realpath(os.path.join(real_base, *clean_parts))
    if not resolved.startswith(real_base + os.sep):
        raise InstaloaderEngineError("ACCESS_DENIED", "Path traversal blocked.", retryable=False, stage="STORAGE")
    return resolved


def detect_image_extension(
    url: str = "",
    content_type: str = "",
    head_bytes: bytes = b"",
) -> str:
    """Preserve original image format by checking magic bytes, Content-Type, then URL extension."""
    if head_bytes:
        if head_bytes.startswith(b"\x89PNG\r\n\x1a\n"):
            return ".png"
        if head_bytes.startswith(b"\xff\xd8\xff"):
            return ".jpg"
        if len(head_bytes) >= 12 and head_bytes[:4] == b"RIFF" and head_bytes[8:12] == b"WEBP":
            return ".webp"

    mime = (content_type or "").split(";", 1)[0].strip().lower()
    if mime in CONTENT_TYPE_TO_EXT:
        return CONTENT_TYPE_TO_EXT[mime]

    url_path = (urlparse(url).path or "").lower() if url else ""
    for ext in ALLOWED_IMAGE_EXTENSIONS:
        if url_path.endswith(ext):
            return ".jpg" if ext == ".jpeg" else ext

    return ".jpg"


def is_html_or_invalid_image(data: bytes, content_type: str = "") -> bool:
    if not data or len(data) < 12:
        return True
    mime = (content_type or "").split(";", 1)[0].strip().lower()
    if mime and not mime.startswith("image/") and mime != "application/octet-stream":
        return True
    head = data[:128].lstrip().lower()
    if (
        head.startswith(b"<!doctype html")
        or head.startswith(b"<html")
        or head.startswith(b"<?xml")
        or head.startswith(b"<error")
        or head.startswith(b"{")
    ):
        return True
    return False


def detect_video_extension(
    url: str = "",
    content_type: str = "",
    head_bytes: bytes = b"",
) -> str:
    """Detect video container extension from magic bytes, Content-Type, then URL path."""
    if head_bytes:
        if len(head_bytes) >= 8 and head_bytes[4:8] == b"ftyp":
            brand = head_bytes[8:12].lower() if len(head_bytes) >= 12 else b""
            if brand.startswith(b"qt"):
                return ".mov"
            return ".mp4"
        if head_bytes.startswith(b"\x1a\x45\xdf\xa3"):
            return ".webm"

    mime = (content_type or "").split(";", 1)[0].strip().lower()
    if mime in VIDEO_CONTENT_TYPE_TO_EXT:
        return VIDEO_CONTENT_TYPE_TO_EXT[mime]

    url_path = (urlparse(url).path or "").lower() if url else ""
    for ext in ALLOWED_VIDEO_EXTENSIONS:
        if url_path.endswith(ext):
            return ext

    return ".mp4"


def is_html_or_invalid_video(head_bytes: bytes, content_type: str = "") -> bool:
    if not head_bytes or len(head_bytes) < 12:
        return True
    mime = (content_type or "").split(";", 1)[0].strip().lower()
    if mime and not mime.startswith("video/") and mime != "application/octet-stream":
        return True
    head = head_bytes[:128].lstrip().lower()
    if (
        head.startswith(b"<!doctype html")
        or head.startswith(b"<html")
        or head.startswith(b"<?xml")
        or head.startswith(b"<error")
        or head.startswith(b"{")
    ):
        return True
    return False


def probe_instaloader_dependencies() -> Dict[str, Any]:
    """Probe actual instaloader and supporting Python packages without faking availability."""
    deps: Dict[str, Dict[str, Any]] = {}
    for pkg, optional, note in [
        ("instaloader", False, "Official Instagram image and carousel extraction engine"),
        ("requests", False, "HTTP client used by Instaloader"),
        ("certifi", True, "Mozilla CA root certificates for HTTPS/TLS"),
    ]:
        try:
            mod = importlib.import_module(pkg)
            ver = getattr(mod, "__version__", None)
            deps[pkg] = {
                "available": True,
                "version": str(ver) if ver is not None else "installed",
                "optional": optional,
                "note": note,
            }
        except Exception as exc:
            deps[pkg] = {
                "available": False,
                "version": None,
                "optional": optional,
                "error": str(exc),
                "note": note,
            }

    return {
        "pluginSignature": HASYIM56_INSTALOADER_PLUGIN_SIGNATURE,
        "pythonVersion": sys.version.split()[0],
        "opensslVersion": getattr(ssl, "OPENSSL_VERSION", "unknown"),
        "platform": sys.platform,
        "instaloaderAvailable": bool(deps.get("instaloader", {}).get("available", False)),
        "instaloaderVersion": deps.get("instaloader", {}).get("version"),
        "requestsAvailable": bool(deps.get("requests", {}).get("available", False)),
        "certifiAvailable": bool(deps.get("certifi", {}).get("available", False)),
        "dependencies": deps,
    }
