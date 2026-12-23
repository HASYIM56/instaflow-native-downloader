"""Configuration constants and TLS setup for the isolated Instaloader engine."""

from __future__ import annotations

import os
import random
from dataclasses import dataclass
from typing import Optional

HASYIM56_INSTALOADER_PLUGIN_SIGNATURE = "hasyim56"
HASYIM56_INSTALOADER_ENGINE_ID = "hasyim56-instaloader-v1"
INSTALOADER_FOLDER_NAME = "InstaFlow_Images"
INSTALOADER_DEFAULT_TIMEOUT_SEC = 60
INSTALOADER_CONNECT_TIMEOUT_SEC = 8.0
INSTALOADER_READ_TIMEOUT_SEC = 12.0
INSTALOADER_INSPECT_TIMEOUT_SEC = 18.0
INSTALOADER_INSPECT_MAX_RETRIES = 1
INSTALOADER_DEFAULT_MAX_RETRIES = 2
INSTALOADER_DEFAULT_MAX_ITEMS = 25
INSTALOADER_DEFAULT_MAX_IMAGE_BYTES = 50 * 1024 * 1024
INSTALOADER_DEFAULT_MAX_VIDEO_BYTES = 250 * 1024 * 1024
INSTALOADER_RETRY_BACKOFF_BASE_SEC = 0.75
INSTALOADER_RETRY_BACKOFF_MAX_SEC = 8.0
INSTALOADER_RETRY_JITTER_RATIO = 0.25
INSTALOADER_MAX_RETRY_AFTER_SEC = 15.0

ALLOWED_INSTAGRAM_HOSTS = frozenset(
    {
        "instagram.com",
        "www.instagram.com",
        "m.instagram.com",
        "instagr.am",
        "www.instagr.am",
    }
)

ALLOWED_IMAGE_EXTENSIONS = frozenset({".jpg", ".jpeg", ".png", ".webp"})
ALLOWED_VIDEO_EXTENSIONS = frozenset({".mp4", ".mov", ".webm"})
CONTENT_TYPE_TO_EXT = {
    "image/jpeg": ".jpg",
    "image/jpg": ".jpg",
    "image/png": ".png",
    "image/webp": ".webp",
}
VIDEO_CONTENT_TYPE_TO_EXT = {
    "video/mp4": ".mp4",
    "video/quicktime": ".mov",
    "video/webm": ".webm",
}


@dataclass(frozen=True)
class InstaloaderRuntimeConfig:
    work_dir: str
    request_timeout_sec: int = INSTALOADER_DEFAULT_TIMEOUT_SEC
    connect_timeout_sec: float = INSTALOADER_CONNECT_TIMEOUT_SEC
    read_timeout_sec: float = INSTALOADER_READ_TIMEOUT_SEC
    inspect_timeout_sec: float = INSTALOADER_INSPECT_TIMEOUT_SEC
    max_retries: int = INSTALOADER_DEFAULT_MAX_RETRIES
    max_items: int = INSTALOADER_DEFAULT_MAX_ITEMS
    max_image_bytes: int = INSTALOADER_DEFAULT_MAX_IMAGE_BYTES
    max_video_bytes: int = INSTALOADER_DEFAULT_MAX_VIDEO_BYTES
    plugin_signature: str = HASYIM56_INSTALOADER_PLUGIN_SIGNATURE


def resolve_ca_bundle_instaloader() -> Optional[str]:
    try:
        import certifi  # type: ignore

        ca_path = certifi.where()
        if ca_path and os.path.isfile(ca_path):
            return ca_path
    except Exception:
        pass
    return None


def ensure_ssl_cert_env_instaloader() -> Optional[str]:
    """Ensure HTTPS/TLS uses certifi CA roots when installed (e.g., Android Chaquopy)."""
    ca_bundle = resolve_ca_bundle_instaloader()
    if ca_bundle:
        existing_ssl = os.environ.get("SSL_CERT_FILE", "")
        if not existing_ssl or not os.path.isfile(existing_ssl):
            os.environ["SSL_CERT_FILE"] = ca_bundle
        existing_req = os.environ.get("REQUESTS_CA_BUNDLE", "")
        if not existing_req or not os.path.isfile(existing_req):
            os.environ["REQUESTS_CA_BUNDLE"] = ca_bundle
    return ca_bundle


def parse_retry_after_sec_instaloader(raw_value: Optional[str]) -> Optional[float]:
    """Parse numeric HTTP Retry-After header safely, clamped to a polite ceiling."""
    if not raw_value:
        return None
    text = str(raw_value).strip()
    if not text:
        return None
    try:
        seconds = float(text)
    except ValueError:
        return None
    if seconds <= 0:
        return None
    return min(INSTALOADER_MAX_RETRY_AFTER_SEC, seconds)


def compute_backoff_sec_instaloader(
    attempt: int,
    jitter: bool = False,
    retry_after_sec: Optional[float] = None,
    max_delay_sec: float = INSTALOADER_RETRY_BACKOFF_MAX_SEC,
) -> float:
    """Compute bounded exponential backoff with optional jitter and Retry-After support."""
    cap = max(0.0, float(max_delay_sec))
    normalized = max(1, int(attempt))
    delay = min(
        cap,
        INSTALOADER_RETRY_BACKOFF_BASE_SEC * (2.0 ** (normalized - 1)),
    )
    if retry_after_sec is not None and retry_after_sec > 0:
        delay = min(max(cap, INSTALOADER_MAX_RETRY_AFTER_SEC), max(delay, float(retry_after_sec)))
    if jitter and delay > 0:
        spread = delay * INSTALOADER_RETRY_JITTER_RATIO
        delay = max(0.05, delay + random.uniform(-spread, spread))
    return min(max(cap, INSTALOADER_MAX_RETRY_AFTER_SEC) if retry_after_sec else cap, delay)
