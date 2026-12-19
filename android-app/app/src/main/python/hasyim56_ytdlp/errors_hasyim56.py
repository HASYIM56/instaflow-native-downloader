"""Structured error taxonomy and exception mapping for hasyim56 yt-dlp engine."""

from __future__ import annotations

import json
from typing import Any, Dict

from .config_hasyim56 import HASYIM56_PLUGIN_SIGNATURE


class Hasyim56EngineError(Exception):
    """Base error raised by the hasyim56 embedded Python engine."""

    def __init__(
        self,
        code: str,
        message: str,
        retryable: bool = False,
        stage: str = "ERROR",
    ) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.retryable = retryable
        self.stage = stage

    def to_dict(self) -> Dict[str, Any]:
        return {
            "ok": False,
            "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
            "errorCode": self.code,
            "message": self.message,
            "retryable": self.retryable,
            "stage": self.stage,
        }

    def to_json(self) -> str:
        return json.dumps(self.to_dict(), ensure_ascii=False)


class Hasyim56CancelledError(Hasyim56EngineError):
    def __init__(self, message: str = "Processing cancelled by user.") -> None:
        super().__init__(
            code="CANCELLED",
            message=message,
            retryable=False,
            stage="CANCELLED",
        )


def classify_ytdlp_exception_hasyim56(exc: BaseException, stage: str = "PROCESSING") -> Hasyim56EngineError:
    if isinstance(exc, Hasyim56EngineError):
        return exc

    msg = str(exc) or exc.__class__.__name__
    lower = msg.lower()

    if "cancel" in lower or "aborted" in lower:
        return Hasyim56CancelledError(msg)
    if "unsupported url" in lower or "invalid url" in lower:
        return Hasyim56EngineError("INVALID_URL", msg, retryable=False, stage=stage)
    if (
        "login required" in lower
        or "sign in" in lower
        or "checkpoint" in lower
        or "private" in lower
        or "age-restricted" in lower
        or "confirm your age" in lower
        or "members-only" in lower
        or "join this channel" in lower
        or "403" in lower
        or "401" in lower
        or "cookies" in lower
        or "drm" in lower
    ):
        return Hasyim56EngineError(
            "ACCESS_DENIED",
            "Media requires authentication, is private, or is protected. Bypassing access controls is not permitted.",
            retryable=False,
            stage=stage,
        )
    if "ffmpeg" in lower or "postprocess" in lower:
        return Hasyim56EngineError(
            "FFMPEG_UNAVAILABLE",
            f"Format requires FFmpeg post-processing, which is not bundled in this APK: {msg}",
            retryable=False,
            stage=stage,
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
        )
    if "429" in lower or "rate limit" in lower or "rate-limit" in lower or "too many requests" in lower:
        return Hasyim56EngineError("RATE_LIMITED", msg, retryable=True, stage=stage)
    if (
        "timed out" in lower
        or "timeout" in lower
        or "read timed out" in lower
        or "connect timeout" in lower
        or "handshake operation timed out" in lower
    ):
        return Hasyim56EngineError("TIMEOUT", msg, retryable=True, stage=stage)
    if (
        "http error 500" in lower
        or "http error 502" in lower
        or "http error 503" in lower
        or "http error 504" in lower
        or "bad gateway" in lower
        or "service unavailable" in lower
        or "gateway timeout" in lower
        or "incomplete read" in lower
        or "incompleteread" in lower
        or "broken pipe" in lower
        or "connection reset" in lower
        or "reset by peer" in lower
        or "remote end closed" in lower
        or "remotedisconnected" in lower
        or "eof occurred" in lower
        or "unexpected eof" in lower
        or "chunkedencodingerror" in lower
        or "unable to download video data" in lower
        or "giving up after" in lower
        or "fragment" in lower
        or "socket error" in lower
        or "ssl" in lower
        or "certificate" in lower
        or "name resolution" in lower
        or "connection" in lower
        or "urlopen error" in lower
        or "network is unreachable" in lower
        or "temporary failure in name resolution" in lower
    ):
        return Hasyim56EngineError("NETWORK_ERROR", msg, retryable=True, stage=stage)
    if "404" in lower or "not found" in lower or "unavailable" in lower or "removed" in lower:
        return Hasyim56EngineError("MEDIA_UNAVAILABLE", msg, retryable=False, stage=stage)
    if "no space left" in lower or "file is larger than max-filesize" in lower:
        return Hasyim56EngineError("STORAGE_FULL", msg, retryable=False, stage=stage)
    if "unable to extract" in lower or "empty media response" in lower:
        return Hasyim56EngineError("EXTRACTION_FAILED", msg, retryable=True, stage=stage)

    return Hasyim56EngineError("INTERNAL_ERROR", msg, retryable=True, stage=stage)
