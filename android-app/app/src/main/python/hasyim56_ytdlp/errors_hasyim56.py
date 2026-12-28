"""Structured error taxonomy and exception mapping for hasyim56 yt-dlp engine."""

from __future__ import annotations

import json
import re
from typing import Any, Dict, Optional

from .config_hasyim56 import HASYIM56_PLUGIN_SIGNATURE

_SECRET_PATTERNS = (
    (re.compile(r"(?i)(cookie|set-cookie|authorization)\s*[:=]\s*[^\r\n;]+"), r"\1=[REDACTED]"),
    (re.compile(r"(?i)\b(sessionid|csrftoken|ds_user_id|mid|ig_did|rur|token|access_token|password|api_key|apikey|sig|lsig|signature|sparams|x-goog-signature|x-amz-signature)=([^&\s;\"']+)"), r"\1=[REDACTED]"),
    (re.compile(r"(?i)\bBearer\s+[A-Za-z0-9._\-+/=]+"), "Bearer [REDACTED]"),
    (re.compile(r"\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9_]{16,}\b"), "[REDACTED_TOKEN]"),
    (re.compile(r"\bgithub_pat_[A-Za-z0-9_]{20,}\b"), "[REDACTED_TOKEN]"),
)
_HTTP_STATUS_RE = re.compile(r"\b(401|403|404|429|500|502|503|504)\b")


def redact_sensitive_text_hasyim56(text: str) -> str:
    """Strip cookies, session tokens, auth headers, and secrets from logs/error output."""
    if not text:
        return ""
    sanitized = str(text)
    for pattern, repl in _SECRET_PATTERNS:
        sanitized = pattern.sub(repl, sanitized)
    return sanitized


def _extract_http_status(text: str) -> Optional[int]:
    match = _HTTP_STATUS_RE.search(text or "")
    if not match:
        return None
    try:
        return int(match.group(1))
    except ValueError:
        return None


class Hasyim56EngineError(Exception):
    """Base error raised by the hasyim56 embedded Python engine."""

    def __init__(
        self,
        code: str,
        message: str,
        retryable: bool = False,
        stage: str = "ERROR",
        error_category: Optional[str] = None,
        http_status: Optional[int] = None,
        retry_after_sec: Optional[float] = None,
    ) -> None:
        safe_message = redact_sensitive_text_hasyim56(message)
        super().__init__(safe_message)
        self.code = code
        self.message = safe_message
        self.retryable = retryable
        self.stage = stage
        self.error_category = error_category or code
        self.http_status = http_status
        self.retry_after_sec = retry_after_sec

    def to_dict(self) -> Dict[str, Any]:
        payload: Dict[str, Any] = {
            "ok": False,
            "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
            "errorCode": self.code,
            "errorCategory": self.error_category,
            "message": self.message,
            "retryable": self.retryable,
            "stage": self.stage,
        }
        if self.http_status is not None:
            payload["httpStatus"] = self.http_status
        if self.retry_after_sec is not None:
            payload["retryAfterSec"] = round(float(self.retry_after_sec), 2)
        return payload

    def to_json(self) -> str:
        return json.dumps(self.to_dict(), ensure_ascii=False)


class Hasyim56CancelledError(Hasyim56EngineError):
    def __init__(self, message: str = "Processing cancelled by user.") -> None:
        super().__init__(
            code="CANCELLED",
            message=message,
            retryable=False,
            stage="CANCELLED",
            error_category="CANCELLED",
        )


def classify_ytdlp_exception_hasyim56(exc: BaseException, stage: str = "PROCESSING") -> Hasyim56EngineError:
    if isinstance(exc, Hasyim56EngineError):
        return exc

    cls_name = exc.__class__.__name__.lower()
    raw_msg = str(exc) or exc.__class__.__name__
    msg = redact_sensitive_text_hasyim56(raw_msg)
    lower = msg.lower()
    http_status = _extract_http_status(msg)

    if (
        isinstance(exc, Hasyim56CancelledError)
        or "cancelled" in cls_name
        or "canceled" in cls_name
        or "cancelled by user" in lower
        or "canceled by user" in lower
        or "download cancelled" in lower
        or "inspection cancelled" in lower
        or "processing cancelled" in lower
    ):
        return Hasyim56CancelledError(msg)
    if "unsupported url" in lower or "invalid url" in lower:
        return Hasyim56EngineError(
            "INVALID_URL",
            msg,
            retryable=False,
            stage=stage,
            error_category="UNSUPPORTED_URL",
        )
    has_private_media = bool(
        re.search(r"\bprivate\b", lower)
        and "private dns" not in lower
        and "private ip" not in lower
        and "private network" not in lower
        and "private address" not in lower
    )
    has_auth_error = (
        "login required" in lower
        or "sign in" in lower
        or "checkpoint" in lower
        or "authentication" in lower
        or "use --cookies" in lower
        or "cookies are required" in lower
        or http_status == 401
    )
    has_protected_error = (
        "age-restricted" in lower
        or "confirm your age" in lower
        or "members-only" in lower
        or "join this channel" in lower
        or "drm" in lower
    )
    if http_status == 403:
        return Hasyim56EngineError(
            "ACCESS_DENIED",
            "Server returned HTTP 403 Forbidden (access denied or authentication required). Bypassing access controls is not permitted.",
            retryable=False,
            stage=stage,
            error_category="HTTP_403",
            http_status=403,
        )
    if has_private_media:
        return Hasyim56EngineError(
            "ACCESS_DENIED",
            "Media is private and cannot be accessed without authorized ownership/session. Bypassing access controls is not permitted.",
            retryable=False,
            stage=stage,
            error_category="PRIVATE_CONTENT",
            http_status=http_status,
        )
    if has_auth_error or has_protected_error:
        return Hasyim56EngineError(
            "ACCESS_DENIED",
            "Media requires authentication, is private, or is protected. Bypassing access controls is not permitted.",
            retryable=False,
            stage=stage,
            error_category="AUTH_REQUIRED",
            http_status=http_status,
        )
    if "ffmpeg" in lower or "postprocess" in lower:
        return Hasyim56EngineError(
            "FFMPEG_UNAVAILABLE",
            f"Format requires FFmpeg post-processing, which is not bundled in this APK: {msg}",
            retryable=False,
            stage=stage,
            error_category="FFMPEG_UNAVAILABLE",
        )
    if (
        "there is no video in this post" in lower
        or "no video in this post" in lower
        or "doesn't contain any video" in lower
        or "does not contain any video" in lower
        or "post contains no video" in lower
    ):
        return Hasyim56EngineError(
            "NO_VIDEO_MEDIA",
            f"This Instagram post does not contain a video stream (image or carousel): {msg}",
            retryable=False,
            stage=stage,
            error_category="NO_VIDEO_MEDIA",
        )
    if (
        "requested format is not available" in lower
        or "no suitable formats" in lower
        or "no video formats found" in lower
    ):
        return Hasyim56EngineError(
            "FORMAT_UNAVAILABLE",
            f"Requested format is not available for this media: {msg}",
            retryable=False,
            stage=stage,
            error_category="FORMAT_UNAVAILABLE",
        )
    if http_status == 429 or "rate limit" in lower or "rate-limit" in lower or "too many requests" in lower:
        return Hasyim56EngineError(
            "RATE_LIMITED",
            msg,
            retryable=True,
            stage=stage,
            error_category="RATE_LIMITED",
            http_status=429,
        )
    if (
        "connecttimeout" in cls_name
        or "connect timeout" in lower
        or "connection timed out" in lower
        or ("connection to " in lower and "timed out" in lower)
        or "handshake operation timed out" in lower
    ):
        return Hasyim56EngineError(
            "TIMEOUT",
            msg,
            retryable=True,
            stage=stage,
            error_category="CONNECTION_TIMEOUT",
        )
    if (
        "readtimeout" in cls_name
        or "read timed out" in lower
        or "read timeout" in lower
        or "timed out" in lower
        or "timeout" in lower
    ):
        return Hasyim56EngineError(
            "TIMEOUT",
            msg,
            retryable=True,
            stage=stage,
            error_category="READ_TIMEOUT",
        )
    if (
        "sslerror" in cls_name
        or "certificate" in lower
        or "ssl" in lower
        or "tls" in lower
    ):
        return Hasyim56EngineError(
            "NETWORK_ERROR",
            msg,
            retryable=False,
            stage=stage,
            error_category="SSL_ERROR",
        )
    if (
        "gaierror" in cls_name
        or "failed to resolve" in lower
        or "no address associated with hostname" in lower
        or "name or service not known" in lower
        or "temporary failure in name resolution" in lower
        or "name resolution" in lower
        or "nodename nor servname" in lower
        or "getaddrinfo failed" in lower
        or "errno 7" in lower
        or "eai_nodata" in lower
        or "eai_again" in lower
        or "eai_noname" in lower
        or "dns" in lower
    ):
        return Hasyim56EngineError(
            "NETWORK_ERROR",
            "DNS lookup failed while resolving the media host. Check Private DNS, VPN, or network routing and retry.",
            retryable=True,
            stage=stage,
            error_category="DNS_FAILURE",
        )
    if (
        http_status in (500, 502, 503, 504)
        or "bad gateway" in lower
        or "service unavailable" in lower
        or "gateway timeout" in lower
    ):
        status_label = f"HTTP {http_status}" if http_status else "5xx"
        return Hasyim56EngineError(
            "NETWORK_ERROR",
            f"Media server returned a temporary error ({status_label}). Please retry shortly.",
            retryable=True,
            stage=stage,
            error_category="SERVER_ERROR",
            http_status=http_status,
        )
    if http_status == 404:
        return Hasyim56EngineError(
            "MEDIA_UNAVAILABLE",
            msg,
            retryable=False,
            stage=stage,
            error_category="MEDIA_UNAVAILABLE",
            http_status=404,
        )
    if (
        "connectionrefusederror" in cls_name
        or "connection refused" in lower
        or "econnrefused" in lower
        or "errno 111" in lower
    ):
        return Hasyim56EngineError(
            "NETWORK_ERROR",
            "Connection was refused by the target host or proxy. Check network/VPN settings and retry.",
            retryable=True,
            stage=stage,
            error_category="CONNECTION_REFUSED",
        )
    if (
        "empty reply" in lower
        or "empty response" in lower
        or "received no data" in lower
        or "returned empty" in lower
    ):
        return Hasyim56EngineError(
            "NETWORK_ERROR",
            "Target server returned an empty response. Retry shortly.",
            retryable=True,
            stage=stage,
            error_category="EMPTY_RESPONSE",
        )
    if (
        "incomplete read" in lower
        or "incompleteread" in lower
        or "broken pipe" in lower
        or "connection aborted" in lower
        or "connection reset" in lower
        or "reset by peer" in lower
        or "remote end closed" in lower
        or "remotedisconnected" in cls_name
        or "remotedisconnected" in lower
        or "eof occurred" in lower
        or "unexpected eof" in lower
        or "chunkedencodingerror" in lower
        or "unable to download video data" in lower
        or "unable to download webpage" in lower
        or "giving up after" in lower
        or "socket error" in lower
        or "connection" in lower
        or "urlopen error" in lower
        or "network is unreachable" in lower
    ):
        return Hasyim56EngineError(
            "NETWORK_ERROR",
            msg,
            retryable=True,
            stage=stage,
            error_category="CONNECTION_RESET",
        )
    if "not found" in lower or "unavailable" in lower or "removed" in lower:
        return Hasyim56EngineError(
            "MEDIA_UNAVAILABLE",
            msg,
            retryable=False,
            stage=stage,
            error_category="MEDIA_UNAVAILABLE",
            http_status=None,
        )
    if "no space left" in lower or "file is larger than max-filesize" in lower:
        return Hasyim56EngineError(
            "STORAGE_FULL",
            msg,
            retryable=False,
            stage=stage,
            error_category="STORAGE_FULL",
        )
    if (
        "unable to extract" in lower
        or "empty media response" in lower
        or "extractor" in lower
        or "jsondecodeerror" in cls_name
    ):
        return Hasyim56EngineError(
            "EXTRACTION_FAILED",
            msg,
            retryable=True,
            stage=stage,
            error_category="EXTRACTOR_INCOMPATIBLE",
        )

    return Hasyim56EngineError(
        "INTERNAL_ERROR",
        msg,
        retryable=True,
        stage=stage,
        error_category="INTERNAL_ERROR",
    )
