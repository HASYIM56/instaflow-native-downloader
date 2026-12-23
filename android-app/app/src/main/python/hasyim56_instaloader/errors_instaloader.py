"""Structured error taxonomy and exception mapping for the Instaloader engine."""

from __future__ import annotations

import json
import re
from typing import Any, Dict, Optional

from .config_instaloader import HASYIM56_INSTALOADER_PLUGIN_SIGNATURE

_SECRET_PATTERNS = (
    (re.compile(r"(?i)(cookie|set-cookie|authorization)\s*[:=]\s*[^\r\n;]+"), r"\1=[REDACTED]"),
    (re.compile(r"(?i)\b(sessionid|csrftoken|ds_user_id|mid|ig_did|rur|token|access_token|password|api_key|apikey)=([^&\s;\"']+)"), r"\1=[REDACTED]"),
    (re.compile(r"(?i)\bBearer\s+[A-Za-z0-9._\-+/=]+"), "Bearer [REDACTED]"),
    (re.compile(r"\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9_]{16,}\b"), "[REDACTED_TOKEN]"),
    (re.compile(r"\bgithub_pat_[A-Za-z0-9_]{20,}\b"), "[REDACTED_TOKEN]"),
)
_HTTP_STATUS_RE = re.compile(r"\b(401|403|404|429|500|502|503|504)\b")


def redact_sensitive_text_instaloader(text: str) -> str:
    """Strip cookies, session IDs, auth headers, passwords, and tokens from logs/UI errors."""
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


class InstaloaderEngineError(Exception):
    """Base error raised by the isolated Instaloader engine."""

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
        safe_message = redact_sensitive_text_instaloader(message)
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
            "pluginSignature": HASYIM56_INSTALOADER_PLUGIN_SIGNATURE,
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


class InstaloaderCancelledError(InstaloaderEngineError):
    def __init__(self, message: str = "Image download cancelled by user.") -> None:
        super().__init__(
            code="CANCELLED",
            message=message,
            retryable=False,
            stage="CANCELLED",
            error_category="CANCELLED",
        )


def classify_instaloader_exception(
    exc: BaseException,
    stage: str = "PROCESSING",
) -> InstaloaderEngineError:
    if isinstance(exc, InstaloaderEngineError):
        return exc

    cls_name = exc.__class__.__name__.lower()
    raw_msg = str(exc) or exc.__class__.__name__
    msg = redact_sensitive_text_instaloader(raw_msg)
    lower = msg.lower()
    http_status = _extract_http_status(msg)

    if (
        isinstance(exc, InstaloaderCancelledError)
        or "instaloadercancelled" in cls_name
        or "instaloadercancellederror" in cls_name
        or "cancelled" in cls_name
        or "canceled" in cls_name
        or "cancelled by user" in lower
        or "canceled by user" in lower
        or "download cancelled" in lower
    ):
        return InstaloaderCancelledError(msg)

    if "invalidargument" in cls_name or "queryreturnedbadrequest" in cls_name:
        return InstaloaderEngineError(
            "INVALID_ARGUMENT",
            f"Instagram rejected the request parameters: {msg}",
            retryable=False,
            stage=stage,
            error_category="EXTRACTOR_INCOMPATIBLE",
            http_status=400 if http_status is None else http_status,
        )

    if http_status == 403:
        return InstaloaderEngineError(
            "ACCESS_DENIED",
            "Instagram returned HTTP 403 Forbidden (access denied or authentication required). Bypassing access controls is not permitted.",
            retryable=False,
            stage=stage,
            error_category="HTTP_403",
            http_status=403,
        )

    if (
        "privateprofilenotfollowed" in cls_name
        or "privateprofile" in cls_name
        or "private profile" in lower
        or "private post" in lower
        or "is private" in lower
    ):
        return InstaloaderEngineError(
            "ACCESS_DENIED",
            "This Instagram post belongs to a private account. Bypassing access controls is not permitted.",
            retryable=False,
            stage=stage,
            error_category="PRIVATE_CONTENT",
            http_status=http_status,
        )

    if (
        "loginrequired" in cls_name
        or "login required" in lower
        or "checkpoint" in lower
        or "twofactor" in cls_name
        or http_status == 401
        or "unauthorized" in lower
        or "forbidden" in lower
    ):
        return InstaloaderEngineError(
            "ACCESS_DENIED",
            "This Instagram post is private or requires login. Bypassing access controls is not permitted.",
            retryable=False,
            stage=stage,
            error_category="AUTH_REQUIRED",
            http_status=http_status,
        )

    if (
        "toomanyrequests" in cls_name
        or http_status == 429
        or "rate limit" in lower
        or "too many requests" in lower
        or "please wait a few minutes" in lower
    ):
        return InstaloaderEngineError(
            "RATE_LIMITED",
            f"Instagram rate limit reached. Wait briefly before retrying: {msg}",
            retryable=True,
            stage=stage,
            error_category="RATE_LIMITED",
            http_status=429,
        )

    if (
        "queryreturnednotfound" in cls_name
        or "profilenotexists" in cls_name
        or http_status == 404
        or "not found" in lower
        or "does not exist" in lower
        or "removed" in lower
    ):
        return InstaloaderEngineError(
            "MEDIA_UNAVAILABLE",
            f"Instagram post or image is unavailable: {msg}",
            retryable=False,
            stage=stage,
            error_category="MEDIA_UNAVAILABLE",
            http_status=404 if http_status == 404 else None,
        )

    if (
        "connecttimeout" in cls_name
        or "connect timeout" in lower
        or "connection timed out" in lower
        or ("connection to " in lower and "timed out" in lower)
        or "handshake operation timed out" in lower
    ):
        return InstaloaderEngineError(
            "TIMEOUT",
            f"Connection to Instagram timed out: {msg}",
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
        return InstaloaderEngineError(
            "TIMEOUT",
            f"Network request timed out: {msg}",
            retryable=True,
            stage=stage,
            error_category="READ_TIMEOUT",
        )

    if (
        "sslerror" in cls_name
        or "certificate" in lower
        or "tls" in lower
        or "ssl" in lower
        or "handshake" in lower
    ):
        return InstaloaderEngineError(
            "NETWORK_ERROR",
            f"SSL/TLS verification failed while contacting Instagram: {msg}",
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
        return InstaloaderEngineError(
            "NETWORK_ERROR",
            "DNS lookup failed for Instagram. Check Private DNS, VPN, or network routing and retry.",
            retryable=True,
            stage=stage,
            error_category="DNS_FAILURE",
        )

    if http_status in (500, 502, 503, 504):
        return InstaloaderEngineError(
            "NETWORK_ERROR",
            f"Instagram server returned HTTP {http_status}: {msg}",
            retryable=True,
            stage=stage,
            error_category="SERVER_ERROR",
            http_status=http_status,
        )

    if (
        "connectionrefusederror" in cls_name
        or "connection refused" in lower
        or "econnrefused" in lower
        or "errno 111" in lower
    ):
        return InstaloaderEngineError(
            "NETWORK_ERROR",
            "Connection was refused while contacting Instagram. Check network/VPN settings and retry.",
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
        return InstaloaderEngineError(
            "NETWORK_ERROR",
            "Instagram returned an empty response. Retry shortly.",
            retryable=True,
            stage=stage,
            error_category="EMPTY_RESPONSE",
        )

    if (
        "badresponseexception" in cls_name
        or "jsondecodeerror" in cls_name
        or "expecting value" in lower
        or "bad json" in lower
        or "unable to extract" in lower
    ):
        return InstaloaderEngineError(
            "NETWORK_ERROR",
            f"Unexpected or incompatible response from Instagram extractor: {msg}",
            retryable=True,
            stage=stage,
            error_category="EXTRACTOR_INCOMPATIBLE",
        )

    if (
        "connectionexception" in cls_name
        or "connection aborted" in lower
        or "remote end closed" in lower
        or "remotedisconnected" in cls_name
        or "connection" in lower
        or "incompleteread" in lower
        or "reset by peer" in lower
        or "broken pipe" in lower
    ):
        return InstaloaderEngineError(
            "NETWORK_ERROR",
            f"Network failure while contacting Instagram: {msg}",
            retryable=True,
            stage=stage,
            error_category="CONNECTION_RESET",
        )

    if "no space left" in lower or "exceeds maximum" in lower:
        return InstaloaderEngineError(
            "STORAGE_FULL",
            msg,
            retryable=False,
            stage=stage,
            error_category="STORAGE_FULL",
        )

    if "unsupported url" in lower or ("invalid" in lower and "url" in lower):
        return InstaloaderEngineError(
            "INVALID_URL",
            msg,
            retryable=False,
            stage=stage,
            error_category="UNSUPPORTED_URL",
        )

    return InstaloaderEngineError(
        "INTERNAL_ERROR",
        msg,
        retryable=True,
        stage=stage,
        error_category="INTERNAL_ERROR",
    )
