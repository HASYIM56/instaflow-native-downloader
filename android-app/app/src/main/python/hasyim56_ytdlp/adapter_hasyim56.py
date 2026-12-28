"""Adapters for URL validation, yt-dlp hooks, and Android environment inspection."""

from __future__ import annotations

import importlib
import ipaddress
import os
import re
import ssl
import sys
import threading
from typing import Any, Callable, Dict, List, Optional, Tuple
from urllib.parse import parse_qs, urlparse

from .config_hasyim56 import (
    ALLOWED_FACEBOOK_HOSTS,
    ALLOWED_INSTAGRAM_HOSTS,
    ALLOWED_TIKTOK_HOSTS,
    ALLOWED_YOUTUBE_HOSTS,
    HASYIM56_PLUGIN_SIGNATURE,
)
from .errors_hasyim56 import (
    Hasyim56CancelledError,
    Hasyim56EngineError,
    redact_sensitive_text_hasyim56,
)
from .facebook_hasyim56 import (
    redact_facebook_sensitive_text_hasyim56,
    validate_facebook_url_hasyim56,
)
from .tiktok_hasyim56 import (
    redact_tiktok_sensitive_text_hasyim56,
    validate_tiktok_url_hasyim56,
)

_POST_ID_RE = re.compile(r"^/(p|reel|reels|tv)/([A-Za-z0-9_-]{3,64})/?")
_YT_VIDEO_ID_RE = re.compile(r"^[A-Za-z0-9_-]{11}$")
_YT_PATH_RE = re.compile(r"^/(shorts|live|embed|v)/([A-Za-z0-9_-]{11})/?$")
_YT_SHORT_HOST_RE = re.compile(r"^/([A-Za-z0-9_-]{11})/?$")

_CANCEL_LOCK = threading.Lock()
_CANCELLED_JOBS: set[str] = set()


def request_cancel_hasyim56(job_id: str) -> None:
    with _CANCEL_LOCK:
        _CANCELLED_JOBS.add(job_id)


def clear_cancel_hasyim56(job_id: str) -> None:
    with _CANCEL_LOCK:
        _CANCELLED_JOBS.discard(job_id)


def is_cancelled_hasyim56(job_id: str) -> bool:
    with _CANCEL_LOCK:
        return job_id in _CANCELLED_JOBS


def detect_platform_from_url_hasyim56(raw_url: str) -> str:
    """Detect whether a URL belongs to Instagram, YouTube, TikTok, or Facebook without raising."""
    candidate = (raw_url or "").strip()
    if not candidate:
        return "instagram"
    try:
        host = (urlparse(candidate).hostname or "").lower()
    except Exception:
        return "instagram"
    if host in ALLOWED_YOUTUBE_HOSTS:
        return "youtube"
    if host in ALLOWED_TIKTOK_HOSTS:
        return "tiktok"
    if host in ALLOWED_FACEBOOK_HOSTS:
        return "facebook"
    return "instagram"


def validate_instagram_url_hasyim56(raw_url: str) -> Tuple[str, str, str]:
    """Validate and normalize public Instagram URLs, blocking SSRF and unsafe schemes."""
    candidate = (raw_url or "").strip()
    if not candidate:
        raise Hasyim56EngineError("INVALID_URL", "URL must not be empty.", retryable=False, stage="VALIDATING")

    parsed = urlparse(candidate)
    if parsed.scheme.lower() != "https":
        raise Hasyim56EngineError("INVALID_URL", "Only HTTPS URLs are permitted.", retryable=False, stage="VALIDATING")

    if parsed.username or parsed.password:
        raise Hasyim56EngineError("INVALID_URL", "Embedded URL credentials are not permitted.", retryable=False, stage="VALIDATING")

    host = (parsed.hostname or "").lower()
    if not host:
        raise Hasyim56EngineError("INVALID_URL", "Missing URL hostname.", retryable=False, stage="VALIDATING")

    # Block IP literals / loopback / link-local SSRF attempts
    try:
        ipaddress.ip_address(host)
        raise Hasyim56EngineError("INVALID_URL", "Direct IP literal hosts are blocked.", retryable=False, stage="VALIDATING")
    except ValueError:
        pass

    if host not in ALLOWED_INSTAGRAM_HOSTS:
        raise Hasyim56EngineError(
            "INVALID_URL",
            f"Unsupported host '{host}'. Only official Instagram domains are allowed.",
            retryable=False,
            stage="VALIDATING",
        )

    if parsed.port is not None and parsed.port != 443:
        raise Hasyim56EngineError("INVALID_URL", "Only standard HTTPS port 443 is permitted.", retryable=False, stage="VALIDATING")

    if ".." in parsed.path:
        raise Hasyim56EngineError("INVALID_URL", "Path traversal sequences are blocked.", retryable=False, stage="VALIDATING")

    match = _POST_ID_RE.match(parsed.path or "")
    if not match:
        raise Hasyim56EngineError(
            "INVALID_URL",
            "URL must point to a public Instagram /reel/, /p/, or /tv/ item.",
            retryable=False,
            stage="VALIDATING",
        )

    kind_segment = match.group(1).lower()
    post_id = match.group(2)
    media_type = "REEL" if kind_segment in ("reel", "reels") else ("VIDEO" if kind_segment == "tv" else "POST")
    canon_segment = "reel" if media_type == "REEL" else ("tv" if media_type == "VIDEO" else "p")
    normalized_url = f"https://www.instagram.com/{canon_segment}/{post_id}/"
    return normalized_url, post_id, media_type


def validate_youtube_url_hasyim56(raw_url: str) -> Tuple[str, str, str]:
    """Validate and normalize public YouTube URLs, blocking SSRF and unsafe schemes."""
    candidate = (raw_url or "").strip()
    if not candidate:
        raise Hasyim56EngineError("INVALID_URL", "URL must not be empty.", retryable=False, stage="VALIDATING")

    parsed = urlparse(candidate)
    if parsed.scheme.lower() != "https":
        raise Hasyim56EngineError("INVALID_URL", "Only HTTPS YouTube URLs are permitted.", retryable=False, stage="VALIDATING")

    if parsed.username or parsed.password:
        raise Hasyim56EngineError("INVALID_URL", "Embedded URL credentials are not permitted.", retryable=False, stage="VALIDATING")

    host = (parsed.hostname or "").lower()
    if not host:
        raise Hasyim56EngineError("INVALID_URL", "Missing URL hostname.", retryable=False, stage="VALIDATING")

    # Block IP literals / loopback / link-local SSRF attempts
    try:
        ipaddress.ip_address(host)
        raise Hasyim56EngineError("INVALID_URL", "Direct IP literal hosts are blocked.", retryable=False, stage="VALIDATING")
    except ValueError:
        pass

    if host not in ALLOWED_YOUTUBE_HOSTS:
        raise Hasyim56EngineError(
            "INVALID_URL",
            f"Unsupported host '{host}'. Only official YouTube domains are allowed.",
            retryable=False,
            stage="VALIDATING",
        )

    if parsed.port is not None and parsed.port != 443:
        raise Hasyim56EngineError("INVALID_URL", "Only standard HTTPS port 443 is permitted.", retryable=False, stage="VALIDATING")

    path = parsed.path or ""
    if ".." in path:
        raise Hasyim56EngineError("INVALID_URL", "Path traversal sequences are blocked.", retryable=False, stage="VALIDATING")

    video_id: Optional[str] = None
    is_shorts = False
    if host in ("youtu.be", "www.youtu.be"):
        short_match = _YT_SHORT_HOST_RE.match(path)
        if short_match:
            video_id = short_match.group(1)
    else:
        if path in ("/watch", "/watch/"):
            query_v = (parse_qs(parsed.query).get("v") or [""])[0].strip()
            if _YT_VIDEO_ID_RE.match(query_v):
                video_id = query_v
        else:
            path_match = _YT_PATH_RE.match(path)
            if path_match:
                is_shorts = path_match.group(1).lower() == "shorts"
                video_id = path_match.group(2)

    if not video_id or not _YT_VIDEO_ID_RE.match(video_id):
        raise Hasyim56EngineError(
            "INVALID_URL",
            "URL must point to a public YouTube watch, Shorts, live, embed, or youtu.be video.",
            retryable=False,
            stage="VALIDATING",
        )

    if is_shorts:
        return f"https://www.youtube.com/shorts/{video_id}", video_id, "REEL"
    normalized_url = f"https://www.youtube.com/watch?v={video_id}"
    return normalized_url, video_id, "VIDEO"


def validate_media_url_hasyim56(raw_url: str) -> Tuple[str, str, str, str]:
    """Validate public Instagram, YouTube, TikTok, or Facebook URL and return (platform, normalized_url, post_id, media_type)."""
    platform = detect_platform_from_url_hasyim56(raw_url)
    if platform == "youtube":
        normalized_url, video_id, media_type = validate_youtube_url_hasyim56(raw_url)
        return "youtube", normalized_url, video_id, media_type
    if platform == "tiktok":
        normalized_url, video_id, media_type = validate_tiktok_url_hasyim56(raw_url)
        return "tiktok", normalized_url, video_id, media_type
    if platform == "facebook":
        normalized_url, video_id, media_type = validate_facebook_url_hasyim56(raw_url)
        return "facebook", normalized_url, video_id, media_type
    normalized_url, post_id, media_type = validate_instagram_url_hasyim56(raw_url)
    return "instagram", normalized_url, post_id, media_type


def safe_output_path_hasyim56(base_dir: str, filename: str) -> str:
    """Confine resolved output file path strictly inside base_dir."""
    if not base_dir:
        raise Hasyim56EngineError("STORAGE_FULL", "Work directory is not configured.", retryable=False, stage="STORAGE")
    clean_name = os.path.basename(filename)
    if not clean_name or clean_name in (".", ".."):
        raise Hasyim56EngineError("INVALID_ARGUMENT", "Invalid output filename.", retryable=False, stage="STORAGE")
    real_base = os.path.realpath(base_dir)
    try:
        os.makedirs(real_base, exist_ok=True)
    except OSError as exc:
        raise Hasyim56EngineError(
            "STORAGE_FULL",
            f"Cannot create work directory: {exc}",
            retryable=False,
            stage="STORAGE",
        ) from exc
    if not os.path.isdir(real_base) or not os.access(real_base, os.W_OK | os.X_OK):
        raise Hasyim56EngineError(
            "ACCESS_DENIED",
            "Work directory is not writable.",
            retryable=False,
            stage="STORAGE",
        )
    resolved = os.path.realpath(os.path.join(real_base, clean_name))
    try:
        common = os.path.commonpath([real_base, resolved])
    except ValueError as exc:
        raise Hasyim56EngineError("ACCESS_DENIED", "Path traversal blocked.", retryable=False, stage="STORAGE") from exc
    if common != real_base or resolved == real_base:
        raise Hasyim56EngineError("ACCESS_DENIED", "Path traversal blocked.", retryable=False, stage="STORAGE")
    return resolved


def probe_python_dependencies_hasyim56(
    ffmpeg_location: Optional[str] = None,
    native_muxer_available: bool = False,
) -> Dict[str, Any]:
    """Probe actual module availability and Android runtime constraints without faking success."""
    modules: Dict[str, Dict[str, Any]] = {}
    for pkg, optional, note in [
        ("yt_dlp", False, "Core media extraction & downloader engine"),
        ("certifi", False, "Mozilla CA root certificates for HTTPS/TLS"),
        ("requests", True, "HTTP client fallback"),
        ("urllib3", True, "HTTP connection pool"),
        ("mutagen", True, "Audio container metadata tagging"),
        ("websockets", True, "WebSocket transport support"),
        ("Cryptodome", True, "pycryptodomex AES-128 HLS decryption (Chaquopy wheel)"),
        ("brotli", True, "Brotli HTTP decompression (Chaquopy wheel)"),
        ("curl_cffi", True, "Browser TLS impersonation (requires NDK libcurl+BoringSSL; intentionally omitted)"),
    ]:
        try:
            mod = importlib.import_module(pkg)
            ver = getattr(mod, "__version__", None)
            if ver is None and pkg == "yt_dlp":
                try:
                    from yt_dlp import version as ytdlp_ver  # type: ignore

                    ver = getattr(ytdlp_ver, "__version__", "unknown")
                except Exception:
                    ver = "unknown"
            modules[pkg] = {
                "available": True,
                "version": str(ver) if ver is not None else "installed",
                "optional": optional,
                "note": note,
            }
        except Exception as exc:
            modules[pkg] = {
                "available": False,
                "version": None,
                "optional": optional,
                "error": str(exc),
                "note": note,
            }

    ffmpeg_ok = bool(ffmpeg_location and os.path.isfile(ffmpeg_location) and os.access(ffmpeg_location, os.X_OK))
    limitations: List[str] = []
    if not ffmpeg_ok and not native_muxer_available:
        limitations.append(
            "FFmpeg binary is not bundled inside the APK by default; DASH muxing/transcoding is disabled and progressive MP4/M4A formats are selected."
        )
    elif not ffmpeg_ok and native_muxer_available:
        limitations.append(
            "FFmpeg CLI binary is not invoked by yt-dlp directly; separate DASH video/audio streams are merged in-process via Android FFmpegKit/MediaMuxer."
        )
    if not modules.get("curl_cffi", {}).get("available", False):
        limitations.append(
            "curl_cffi is excluded on Android because libcurl+BoringSSL requires custom NDK cross-compilation; standard TLS with certifi is used."
        )
    limitations.append(
        "External JS runtimes (Deno/Node/Bun) are not embedded on Android; public metadata/progressive extraction operates via pure Python."
    )

    return {
        "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
        "pythonVersion": sys.version.split()[0],
        "opensslVersion": getattr(ssl, "OPENSSL_VERSION", "unknown"),
        "platform": sys.platform,
        "ytDlpAvailable": bool(modules.get("yt_dlp", {}).get("available", False)),
        "ytDlpVersion": modules.get("yt_dlp", {}).get("version"),
        "certifiAvailable": bool(modules.get("certifi", {}).get("available", False)),
        "ffmpegAvailable": ffmpeg_ok,
        "ffmpegLocation": ffmpeg_location if ffmpeg_ok else None,
        "nativeMuxerAvailable": bool(native_muxer_available),
        "dependencies": modules,
        "limitations": limitations,
    }


class Hasyim56YdlLogger:
    """Adapter that routes yt-dlp log messages to a Kotlin callback safely."""

    def __init__(self, on_log: Optional[Callable[[str, str], None]] = None) -> None:
        self._on_log = on_log

    def _redact(self, msg: str) -> str:
        return redact_facebook_sensitive_text_hasyim56(redact_tiktok_sensitive_text_hasyim56(msg))

    def debug(self, msg: str) -> None:
        if self._on_log and msg and not msg.startswith("[debug] "):
            self._on_log("DEBUG", self._redact(msg))

    def info(self, msg: str) -> None:
        if self._on_log and msg:
            self._on_log("INFO", self._redact(msg))

    def warning(self, msg: str) -> None:
        if self._on_log and msg:
            self._on_log("WARN", self._redact(msg))

    def error(self, msg: str) -> None:
        if self._on_log and msg:
            self._on_log("ERROR", self._redact(msg))


def make_progress_hook_hasyim56(
    job_id: str,
    on_progress: Optional[Callable[[Dict[str, Any]], None]] = None,
    fallback_total_bytes: int = 0,
) -> Callable[[Dict[str, Any]], None]:
    """Build a yt-dlp progress hook with cooperative cancellation checks."""

    def _hook(status_dict: Dict[str, Any]) -> None:
        if is_cancelled_hasyim56(job_id):
            raise Hasyim56CancelledError(f"Job {job_id} cancelled by user.")

        if not on_progress:
            return

        dl = int(status_dict.get("downloaded_bytes") or 0)
        total = int(
            status_dict.get("total_bytes")
            or status_dict.get("total_bytes_estimate")
            or fallback_total_bytes
            or 0
        )
        frag_idx = int(status_dict.get("fragment_index") or 0)
        frag_cnt = int(status_dict.get("fragment_count") or 0)
        raw_status = str(status_dict.get("status") or "downloading")
        if raw_status == "finished":
            pct = 95
            if total <= 0 and dl > 0:
                total = dl
        elif total > 0:
            pct = max(1, min(94, int((dl * 100) / total))) if dl > 0 else 0
        elif frag_cnt > 0 and frag_idx > 0:
            pct = max(1, min(94, int((frag_idx * 100) / frag_cnt)))
        elif dl > 0:
            # Chunked transfer without Content-Length: report smooth monotonic progress from actual bytes
            pct = min(90, max(12, 12 + (dl // (128 * 1024))))
        else:
            pct = 0

        on_progress(
            {
                "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
                "jobId": job_id,
                "stage": "FINISHED_DOWNLOAD" if raw_status == "finished" else "DOWNLOADING",
                "progress": pct,
                "bytesDownloaded": dl,
                "totalBytes": total,
                "fragmentIndex": frag_idx,
                "fragmentCount": frag_cnt,
                "speedBytesPerSec": float(status_dict.get("speed") or 0.0),
                "etaSeconds": int(status_dict.get("eta") or 0),
                "filename": str(status_dict.get("filename") or ""),
            }
        )

    return _hook
