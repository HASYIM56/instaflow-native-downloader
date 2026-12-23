"""Core isolated Instaloader execution engine using the official Instaloader Python API.

Supports single image posts, selective multi-image downloads, and full Instagram carousels
while preserving original image quality/format, captions (.txt), metadata (.json),
duplicate detection, progress reporting, and cooperative cancellation.
"""

from __future__ import annotations

import hashlib
import json
import os
import tempfile
import threading
import time
from datetime import datetime, timezone
from typing import Any, Callable, Dict, List, Optional, Tuple
from urllib.parse import urlparse

from .adapter_instaloader import (
    clear_cancel_instaloader,
    detect_image_extension,
    detect_video_extension,
    is_cancelled_instaloader,
    is_html_or_invalid_image,
    is_html_or_invalid_video,
    probe_instaloader_dependencies,
    request_cancel_instaloader,
    safe_output_path_instaloader,
    sanitize_filename_segment,
    validate_instagram_shortcode_url,
)
from .config_instaloader import (
    HASYIM56_INSTALOADER_ENGINE_ID,
    HASYIM56_INSTALOADER_PLUGIN_SIGNATURE,
    INSTALOADER_CONNECT_TIMEOUT_SEC,
    INSTALOADER_FOLDER_NAME,
    INSTALOADER_INSPECT_MAX_RETRIES,
    INSTALOADER_INSPECT_TIMEOUT_SEC,
    INSTALOADER_READ_TIMEOUT_SEC,
    InstaloaderRuntimeConfig,
    compute_backoff_sec_instaloader,
    ensure_ssl_cert_env_instaloader,
    parse_retry_after_sec_instaloader,
)
from .errors_instaloader import (
    InstaloaderCancelledError,
    InstaloaderEngineError,
    classify_instaloader_exception,
    redact_sensitive_text_instaloader,
)

_INITIALIZED = False
_SESSION_LOCK = threading.Lock()
_SHARED_REAL_SESSION: Optional[Any] = None
_SHARED_REAL_SESSION_META: Tuple[str, float, str] = ("", 0.0, "")
_SHARED_REAL_SESSION_IN_USE: int = 0
_DETACHED_SESSIONS_TO_CLOSE: Dict[int, Any] = {}


def _is_real_requests_session(session: Any) -> bool:
    return (
        session is not None
        and hasattr(session, "mount")
        and hasattr(session, "adapters")
        and hasattr(session, "cookies")
    )


def _should_reset_session_for_error(category: str) -> bool:
    return category in ("SSL_ERROR", "CONNECTION_TIMEOUT", "READ_TIMEOUT", "CONNECTION_RESET")


def _safe_close_obj(obj: Any) -> None:
    close_fn = getattr(obj, "close", None)
    if callable(close_fn):
        try:
            close_fn()
        except Exception:
            pass


def reset_instaloader_session_hasyim56() -> None:
    """Close and discard the cached reusable Instaloader HTTP session safely."""
    global _SHARED_REAL_SESSION, _SHARED_REAL_SESSION_META
    to_close: Optional[Any] = None
    with _SESSION_LOCK:
        old = _SHARED_REAL_SESSION
        _SHARED_REAL_SESSION = None
        _SHARED_REAL_SESSION_META = ("", 0.0, "")
        if old is not None:
            if _SHARED_REAL_SESSION_IN_USE <= 0:
                to_close = old
            else:
                # Defer closing until the active thread exits _close_loader_session so
                # we never tear down a requests.Session mid-socket-call from another thread.
                _DETACHED_SESSIONS_TO_CLOSE[id(old)] = old
    if to_close is not None:
        _safe_close_obj(to_close)


def cancel_instaloader_job_hasyim56(job_id: str) -> str:
    """Signal cooperative cancellation for an active Instaloader job."""
    request_cancel_instaloader(job_id)
    return json.dumps(
        {
            "ok": True,
            "pluginSignature": HASYIM56_INSTALOADER_PLUGIN_SIGNATURE,
            "jobId": job_id,
            "cancelled": True,
        },
        ensure_ascii=False,
    )


def initialize_instaloader_hasyim56(work_dir: str = "") -> str:
    """Validate Instaloader availability and prepare isolated working directory."""
    global _INITIALIZED
    resolved_dir = (
        os.path.realpath(work_dir)
        if work_dir
        else os.path.join(tempfile.gettempdir(), "hasyim56_instaloader")
    )
    os.makedirs(resolved_dir, exist_ok=True)
    ensure_ssl_cert_env_instaloader()
    probe = probe_instaloader_dependencies()
    _INITIALIZED = bool(probe["instaloaderAvailable"])
    return json.dumps(
        {
            "ok": _INITIALIZED,
            "initialized": _INITIALIZED,
            "engineId": HASYIM56_INSTALOADER_ENGINE_ID,
            "pluginSignature": HASYIM56_INSTALOADER_PLUGIN_SIGNATURE,
            "workDir": resolved_dir,
            "pythonVersion": probe["pythonVersion"],
            "instaloaderAvailable": probe["instaloaderAvailable"],
            "instaloaderVersion": probe["instaloaderVersion"],
        },
        ensure_ascii=False,
    )


def get_instaloader_info_hasyim56(work_dir: str = "") -> str:
    """Return identity, version, and capabilities for the isolated Instaloader engine."""
    probe = probe_instaloader_dependencies()
    return json.dumps(
        {
            "ok": True,
            "initialized": _INITIALIZED,
            "engineId": HASYIM56_INSTALOADER_ENGINE_ID,
            "pluginSignature": HASYIM56_INSTALOADER_PLUGIN_SIGNATURE,
            "executionMode": "isolated_instaloader_python_api",
            "targetFolder": INSTALOADER_FOLDER_NAME,
            "workDir": os.path.realpath(work_dir) if work_dir else "",
            **probe,
        },
        ensure_ascii=False,
    )


def validate_instaloader_env_hasyim56(work_dir: str = "") -> str:
    """Verify Instaloader import, SSL setup, and directory write permissions."""
    ensure_ssl_cert_env_instaloader()
    probe = probe_instaloader_dependencies()
    writable = False
    resolved_dir = ""
    if work_dir:
        try:
            resolved_dir = os.path.realpath(work_dir)
            os.makedirs(resolved_dir, exist_ok=True)
            probe_file = safe_output_path_instaloader(resolved_dir, (".instaloader_probe.tmp",))
            with open(probe_file, "w", encoding="utf-8") as fh:
                fh.write("hasyim56")
            os.remove(probe_file)
            writable = True
        except Exception:
            writable = False

    ready = bool(probe["instaloaderAvailable"] and writable)
    return json.dumps(
        {
            "ok": ready,
            "ready": ready,
            "engineId": HASYIM56_INSTALOADER_ENGINE_ID,
            "pluginSignature": HASYIM56_INSTALOADER_PLUGIN_SIGNATURE,
            "workDir": resolved_dir,
            "storageWritable": writable,
            **probe,
        },
        ensure_ascii=False,
    )


def _close_loader_session(loader: Any) -> None:
    global _SHARED_REAL_SESSION_IN_USE
    session = getattr(getattr(loader, "context", None), "_session", None)
    if session is None:
        return
    uses_shared = bool(getattr(loader, "_h56_uses_shared_session", False))
    to_close: Optional[Any] = None
    with _SESSION_LOCK:
        if uses_shared:
            _SHARED_REAL_SESSION_IN_USE = max(0, _SHARED_REAL_SESSION_IN_USE - 1)
            if session is _SHARED_REAL_SESSION:
                # Keep the shared real HTTP session alive across floating lifecycle transitions
                # for TLS resumption, HTTP keep-alive, and cookie persistence.
                return
            detached = _DETACHED_SESSIONS_TO_CLOSE.pop(id(session), None)
            if detached is not None and _SHARED_REAL_SESSION_IN_USE == 0:
                to_close = detached
            else:
                return
        elif session is _SHARED_REAL_SESSION:
            return
        else:
            to_close = session
    if to_close is not None:
        _safe_close_obj(to_close)


def _close_response_safe(resp: Any) -> None:
    close_fn = getattr(resp, "close", None)
    if callable(close_fn):
        try:
            close_fn()
        except Exception:
            pass


def _configure_session_tls_and_timeout(loader: Any, ca_bundle: Optional[str]) -> None:
    """Apply certifi verification and conservative connection pooling on real requests sessions."""
    session = getattr(getattr(loader, "context", None), "_session", None)
    if session is None:
        return
    if ca_bundle and hasattr(session, "verify"):
        try:
            session.verify = ca_bundle
        except Exception:
            pass
    # Only touch adapters when this looks like a real requests.Session (leave fakes untouched).
    if hasattr(session, "mount") and hasattr(session, "adapters"):
        try:
            from requests.adapters import HTTPAdapter  # type: ignore

            # Disable hidden urllib3 retries so our cancellable jittered retry loop owns all attempts.
            adapter = HTTPAdapter(max_retries=0, pool_connections=2, pool_maxsize=4)
            session.mount("https://", adapter)
        except Exception:
            pass


def _make_cancellable_rate_controller_factory(instaloader_mod: Any, job_id: str) -> Optional[Callable[[Any], Any]]:
    base_cls = getattr(instaloader_mod, "RateController", None)
    if not isinstance(base_cls, type):
        return None

    class _Hasyim56RateController(base_cls):  # type: ignore[misc,valid-type]
        def sleep(self, secs: float) -> None:
            # Cap internal Instaloader waits and allow cooperative cancellation so floating
            # overlay inspection never blocks silently for minutes inside RateController.
            capped = max(0.0, min(float(secs or 0.0), 15.0))
            if capped <= 0.0:
                if is_cancelled_instaloader(job_id):
                    raise InstaloaderCancelledError()
                return
            _sleep_cancellable(job_id, capped)

    return lambda ctx: _Hasyim56RateController(ctx)


def _create_loader(
    config: InstaloaderRuntimeConfig,
    *,
    extract_only: bool = False,
    ca_bundle: Optional[str] = None,
    job_id: str = "",
) -> Any:
    try:
        import instaloader  # type: ignore
    except Exception as exc:
        raise InstaloaderEngineError(
            "INSTALOADER_UNAVAILABLE",
            f"Instaloader Python module is not installed: {exc}. Run tools/install_instaloader.sh to install it in an isolated virtualenv.",
            retryable=False,
            stage="INITIALIZING",
        ) from exc

    effective_timeout = (
        float(min(config.request_timeout_sec, max(config.connect_timeout_sec, config.read_timeout_sec)))
        if extract_only
        else float(config.request_timeout_sec)
    )
    # Keep Instaloader's internal attempts to 1 so our outer cancellable loop owns
    # cancellation, jittered backoff, Retry-After headers, and wall-clock deadlines.
    effective_attempts = 1

    loader_kwargs: Dict[str, Any] = {
        "download_pictures": True,
        "download_videos": False,
        "download_video_thumbnails": False,
        "download_geotags": False,
        "download_comments": False,
        "save_metadata": False,
        "compress_json": False,
        "quiet": True,
        "max_connection_attempts": effective_attempts,
        "request_timeout": effective_timeout,
        "fatal_status_codes": [401, 403, 404, 429],
    }
    rate_ctrl_factory = _make_cancellable_rate_controller_factory(instaloader, job_id)
    if rate_ctrl_factory is not None:
        loader_kwargs["rate_controller"] = rate_ctrl_factory

    loader = instaloader.Instaloader(**loader_kwargs)
    _configure_session_tls_and_timeout(loader, ca_bundle)
    session_user = (os.environ.get("INSTALOADER_SESSION_USER") or "").strip()
    session_file = (os.environ.get("INSTALOADER_SESSION_FILE") or "").strip()
    session_mtime = 0.0
    if session_file and os.path.isfile(session_file):
        try:
            session_mtime = os.path.getmtime(session_file)
        except OSError:
            session_mtime = 0.0
    meta_key = (session_file, session_mtime, session_user)

    global _SHARED_REAL_SESSION, _SHARED_REAL_SESSION_META, _SHARED_REAL_SESSION_IN_USE
    raw_session = getattr(getattr(loader, "context", None), "_session", None)
    loader._h56_uses_shared_session = False

    def _try_load_session() -> None:
        if (
            session_user
            and session_file
            and os.path.isfile(session_file)
            and hasattr(loader, "load_session_from_file")
        ):
            try:
                loader.load_session_from_file(session_user, session_file)
            except Exception:
                # Continue anonymously for public posts if an optional session file is unreadable or stale.
                pass

    if _is_real_requests_session(raw_session):
        can_reuse = False
        with _SESSION_LOCK:
            if (
                _SHARED_REAL_SESSION is not None
                and _SHARED_REAL_SESSION_META == meta_key
                and _SHARED_REAL_SESSION_IN_USE == 0
            ):
                loader.context._session = _SHARED_REAL_SESSION
                _SHARED_REAL_SESSION_IN_USE += 1
                loader._h56_uses_shared_session = True
                can_reuse = True
        if not can_reuse:
            # Load optional session cookies BEFORE publishing the session globally so concurrent
            # callers never observe a half-initialized requests.Session.
            _try_load_session()
            session_to_share = getattr(getattr(loader, "context", None), "_session", None)
            old_to_close: Optional[Any] = None
            with _SESSION_LOCK:
                if _is_real_requests_session(session_to_share) and _SHARED_REAL_SESSION_IN_USE == 0:
                    old_to_close = _SHARED_REAL_SESSION
                    _SHARED_REAL_SESSION = session_to_share
                    _SHARED_REAL_SESSION_META = meta_key
                    _SHARED_REAL_SESSION_IN_USE += 1
                    loader._h56_uses_shared_session = True
                    if old_to_close is session_to_share:
                        old_to_close = None
            if old_to_close is not None:
                _safe_close_obj(old_to_close)
    else:
        _try_load_session()
    return instaloader, loader


def _extract_post_items(post: Any, max_items: int) -> Tuple[bool, List[Dict[str, Any]]]:
    """Extract normalized image/video slide descriptors from an Instaloader Post."""
    typename = str(getattr(post, "typename", "") or "")
    is_sidecar = typename == "GraphSidecar"
    items: List[Dict[str, Any]] = []

    if is_sidecar and hasattr(post, "get_sidecar_nodes"):
        for idx, node in enumerate(post.get_sidecar_nodes(), start=1):
            if idx > max_items:
                break
            is_video = bool(getattr(node, "is_video", False))
            display_url = str(getattr(node, "display_url", "") or "").strip()
            video_url = str(getattr(node, "video_url", "") or "").strip() if is_video else ""
            if not display_url:
                continue
            ext = detect_image_extension(url=display_url)
            items.append(
                {
                    "index": idx,
                    "isVideo": is_video,
                    "displayUrl": display_url,
                    "videoUrl": video_url or None,
                    "extension": ext.lstrip("."),
                    "mimeType": f"image/{'jpeg' if ext == '.jpg' else ext.lstrip('.')}",
                }
            )
    else:
        is_video = bool(getattr(post, "is_video", False))
        display_url = str(getattr(post, "url", "") or getattr(post, "display_url", "") or "").strip()
        if display_url:
            ext = detect_image_extension(url=display_url)
            items.append(
                {
                    "index": 1,
                    "isVideo": is_video,
                    "displayUrl": display_url,
                    "videoUrl": str(getattr(post, "video_url", "") or "").strip() or None if is_video else None,
                    "extension": ext.lstrip("."),
                    "mimeType": f"image/{'jpeg' if ext == '.jpg' else ext.lstrip('.')}",
                }
            )

    return is_sidecar or len(items) > 1, items


def _format_published_at(post: Any) -> str:
    dt = getattr(post, "date_utc", None)
    if isinstance(dt, datetime):
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=timezone.utc)
        return dt.astimezone(timezone.utc).isoformat().replace("+00:00", "Z")
    return datetime.now(timezone.utc).isoformat().replace("+00:00", "Z")


def _build_post_metadata(
    post: Any,
    normalized_url: str,
    shortcode: str,
    is_carousel: bool,
    items: List[Dict[str, Any]],
) -> Dict[str, Any]:
    owner_username = sanitize_filename_segment(str(getattr(post, "owner_username", "") or "instagram_creator"), "instagram_creator")
    owner_profile = getattr(post, "owner_profile", None)
    full_name = str(getattr(owner_profile, "full_name", "") or owner_username) if owner_profile else owner_username
    caption = str(getattr(post, "caption", "") or "")
    image_count = sum(1 for item in items if not item["isVideo"])
    video_count = sum(1 for item in items if item["isVideo"])
    is_mixed_media = image_count > 0 and video_count > 0
    is_video_only = bool(items) and video_count == len(items)
    raw_typename = str(getattr(post, "typename", "") or "").strip()
    if raw_typename:
        typename = raw_typename
    elif is_carousel:
        typename = "GraphSidecar"
    elif is_video_only or bool(getattr(post, "is_video", False)):
        typename = "GraphVideo"
    else:
        typename = "GraphImage"

    if is_carousel:
        media_type = "CAROUSEL"
    elif is_video_only or typename == "GraphVideo":
        media_type = "VIDEO"
    else:
        media_type = "POST"

    if is_mixed_media:
        recommended_engine = "instaloader_hybrid"
    elif is_video_only or typename == "GraphVideo":
        recommended_engine = "ytdlp"
    else:
        recommended_engine = "instaloader"

    thumbnail_url = str(items[0].get("displayUrl") or "") if items else ""
    embed_url = f"{normalized_url}embed/captioned/" if normalized_url else ""

    return {
        "shortcode": shortcode,
        "postId": shortcode,
        "normalizedUrl": normalized_url,
        "mediaType": media_type,
        "typename": typename,
        "isVideo": bool(getattr(post, "is_video", False)) or is_video_only,
        "isCarousel": is_carousel,
        "isMixedMedia": is_mixed_media,
        "isVideoOnly": is_video_only,
        "recommendedEngine": recommended_engine,
        "thumbnailUrl": thumbnail_url or None,
        "embedUrl": embed_url or None,
        "authorHandle": f"@{owner_username}",
        "ownerUsername": owner_username,
        "authorName": full_name,
        "caption": caption,
        "likes": int(getattr(post, "likes", 0) or 0),
        "comments": int(getattr(post, "comments", 0) or 0),
        "publishedAt": _format_published_at(post),
        "totalItems": len(items),
        "imageCount": image_count,
        "videoCount": video_count,
        "targetFolder": INSTALOADER_FOLDER_NAME,
        "sourceMode": "instaloader_hybrid" if is_mixed_media else "instaloader_python_api",
        "items": items,
    }


def _emit_progress(
    progress_callback: Optional[Callable[[str], None]],
    payload: Dict[str, Any],
) -> None:
    if not progress_callback:
        return
    serialized = json.dumps(payload, ensure_ascii=False)
    if hasattr(progress_callback, "onProgress"):
        progress_callback.onProgress(serialized)
    elif callable(progress_callback):
        progress_callback(serialized)


def _sleep_cancellable(job_id: str, delay_sec: float) -> None:
    deadline = time.monotonic() + max(0.0, float(delay_sec))
    while True:
        if is_cancelled_instaloader(job_id):
            raise InstaloaderCancelledError()
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            return
        time.sleep(min(0.05, remaining))


def _sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def _sha256_file(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        while True:
            chunk = fh.read(65536)
            if not chunk:
                break
            h.update(chunk)
    return h.hexdigest()


def _fetch_image_bytes(
    loader: Any,
    image_url: str,
    timeout_sec: float,
    max_bytes: int,
    max_retries: int,
    job_id: str,
) -> Tuple[bytes, str]:
    parsed = urlparse(image_url)
    if parsed.scheme.lower() != "https":
        raise InstaloaderEngineError("INVALID_URL", "Refusing non-HTTPS image download URL.", retryable=False, stage="DOWNLOADING")

    session = getattr(getattr(loader, "context", None), "_session", None)
    if session is None:
        import requests  # type: ignore

        session = requests.Session()

    last_exc: Optional[BaseException] = None
    retry_after_sec: Optional[float] = None
    owns_session = getattr(getattr(loader, "context", None), "_session", None) is None
    try:
        for attempt in range(max(1, max_retries + 1)):
            if is_cancelled_instaloader(job_id):
                raise InstaloaderCancelledError()
            resp = None
            retry_after_sec = None
            try:
                resp = session.get(image_url, timeout=timeout_sec, stream=False)
                headers = getattr(resp, "headers", {}) or {}
                status_code = int(getattr(resp, "status_code", 200))
                if status_code == 429:
                    retry_after_sec = parse_retry_after_sec_instaloader(
                        headers.get("Retry-After") or headers.get("retry-after")
                    )
                    raise InstaloaderEngineError(
                        "RATE_LIMITED",
                        "Instagram CDN returned HTTP 429 Too Many Requests.",
                        retryable=True,
                        stage="DOWNLOADING",
                        error_category="RATE_LIMITED",
                        http_status=429,
                        retry_after_sec=retry_after_sec,
                    )
                if status_code in (401, 403):
                    raise InstaloaderEngineError(
                        "ACCESS_DENIED",
                        f"Instagram CDN denied access (HTTP {status_code}).",
                        retryable=False,
                        stage="DOWNLOADING",
                        error_category="AUTH_REQUIRED",
                        http_status=status_code,
                    )
                if status_code == 404:
                    raise InstaloaderEngineError(
                        "MEDIA_UNAVAILABLE",
                        "Image file was removed or is unavailable (HTTP 404).",
                        retryable=False,
                        stage="DOWNLOADING",
                        error_category="MEDIA_UNAVAILABLE",
                        http_status=404,
                    )
                if status_code >= 500:
                    raise InstaloaderEngineError(
                        "NETWORK_ERROR",
                        f"Instagram CDN returned HTTP {status_code}.",
                        retryable=True,
                        stage="DOWNLOADING",
                        error_category="SERVER_ERROR",
                        http_status=status_code,
                    )
                if status_code >= 400:
                    raise InstaloaderEngineError(
                        "MEDIA_UNAVAILABLE",
                        f"Image download failed with HTTP {status_code}.",
                        retryable=False,
                        stage="DOWNLOADING",
                        error_category="MEDIA_UNAVAILABLE",
                        http_status=status_code,
                    )
                raw = bytes(getattr(resp, "content", b""))
                if len(raw) > max_bytes:
                    raise InstaloaderEngineError(
                        "STORAGE_FULL",
                        f"Image exceeds maximum allowed size ({max_bytes} bytes).",
                        retryable=False,
                        stage="DOWNLOADING",
                    )
                content_type = str(headers.get("Content-Type") or headers.get("content-type") or "")
                if is_html_or_invalid_image(raw, content_type=content_type):
                    raise InstaloaderEngineError(
                        "OUTPUT_INVALID",
                        "Instagram returned an empty or non-image response instead of original image bytes.",
                        retryable=True,
                        stage="DOWNLOADING",
                    )
                return raw, content_type
            except InstaloaderEngineError as err:
                if not err.retryable or attempt >= max_retries:
                    raise
                last_exc = err
            except BaseException as exc:
                classified = classify_instaloader_exception(exc, stage="DOWNLOADING")
                if not classified.retryable or attempt >= max_retries:
                    raise classified from exc
                last_exc = classified
            finally:
                _close_response_safe(resp)

            _sleep_cancellable(
                job_id,
                compute_backoff_sec_instaloader(attempt + 1, jitter=True, retry_after_sec=retry_after_sec),
            )
    finally:
        if owns_session:
            _close_response_safe(session)
    raise last_exc or InstaloaderEngineError("NETWORK_ERROR", "Image download failed.", retryable=True, stage="DOWNLOADING")


def _fetch_video_to_file(
    loader: Any,
    video_url: str,
    post_dir: str,
    stem: str,
    timeout_sec: float,
    max_bytes: int,
    max_retries: int,
    job_id: str,
    temp_files: List[str],
) -> Tuple[str, str, int, str]:
    """Download a carousel video slide safely via HTTPS with atomic rename and validation."""
    parsed = urlparse(video_url)
    if parsed.scheme.lower() != "https":
        raise InstaloaderEngineError("INVALID_URL", "Refusing non-HTTPS video download URL.", retryable=False, stage="DOWNLOADING")

    session = getattr(getattr(loader, "context", None), "_session", None)
    if session is None:
        import requests  # type: ignore

        session = requests.Session()

    last_exc: Optional[BaseException] = None
    retry_after_sec: Optional[float] = None
    owns_session = getattr(getattr(loader, "context", None), "_session", None) is None
    try:
        for attempt in range(max(1, max_retries + 1)):
            if is_cancelled_instaloader(job_id):
                raise InstaloaderCancelledError()
            part_path = ""
            resp = None
            retry_after_sec = None
            try:
                resp = session.get(video_url, timeout=timeout_sec, stream=True)
                headers = getattr(resp, "headers", {}) or {}
                status_code = int(getattr(resp, "status_code", 200))
                if status_code == 429:
                    retry_after_sec = parse_retry_after_sec_instaloader(
                        headers.get("Retry-After") or headers.get("retry-after")
                    )
                    raise InstaloaderEngineError(
                        "RATE_LIMITED",
                        "Instagram CDN returned HTTP 429 Too Many Requests.",
                        retryable=True,
                        stage="DOWNLOADING",
                        error_category="RATE_LIMITED",
                        http_status=429,
                        retry_after_sec=retry_after_sec,
                    )
                if status_code in (401, 403):
                    raise InstaloaderEngineError(
                        "ACCESS_DENIED",
                        f"Instagram CDN denied access (HTTP {status_code}).",
                        retryable=False,
                        stage="DOWNLOADING",
                        error_category="AUTH_REQUIRED",
                        http_status=status_code,
                    )
                if status_code == 404:
                    raise InstaloaderEngineError(
                        "MEDIA_UNAVAILABLE",
                        "Video slide was removed or is unavailable (HTTP 404).",
                        retryable=False,
                        stage="DOWNLOADING",
                        error_category="MEDIA_UNAVAILABLE",
                        http_status=404,
                    )
                if status_code >= 500:
                    raise InstaloaderEngineError(
                        "NETWORK_ERROR",
                        f"Instagram CDN returned HTTP {status_code}.",
                        retryable=True,
                        stage="DOWNLOADING",
                        error_category="SERVER_ERROR",
                        http_status=status_code,
                    )
                if status_code >= 400:
                    raise InstaloaderEngineError(
                        "MEDIA_UNAVAILABLE",
                        f"Video download failed with HTTP {status_code}.",
                        retryable=False,
                        stage="DOWNLOADING",
                        error_category="MEDIA_UNAVAILABLE",
                        http_status=status_code,
                    )

                content_type = str(headers.get("Content-Type") or headers.get("content-type") or "")

                provisional_ext = detect_video_extension(url=video_url, content_type=content_type)
                part_path = safe_output_path_instaloader(post_dir, (f"{stem}{provisional_ext}.part",))
                temp_files.append(part_path)

                head_bytes = b""
                written = 0
                hasher = hashlib.sha256()

                with open(part_path, "wb") as fh:
                    if hasattr(resp, "iter_content"):
                        for chunk in resp.iter_content(chunk_size=65536):
                            if is_cancelled_instaloader(job_id):
                                raise InstaloaderCancelledError()
                            if not chunk:
                                continue
                            if len(head_bytes) < 128:
                                head_bytes += chunk[: 128 - len(head_bytes)]
                            written += len(chunk)
                            if written > max_bytes:
                                raise InstaloaderEngineError("STORAGE_FULL", f"Video exceeds maximum allowed size ({max_bytes} bytes).", retryable=False, stage="DOWNLOADING")
                            hasher.update(chunk)
                            fh.write(chunk)
                    else:
                        raw = bytes(getattr(resp, "content", b""))
                        head_bytes = raw[:128]
                        written = len(raw)
                        if written > max_bytes:
                            raise InstaloaderEngineError("STORAGE_FULL", f"Video exceeds maximum allowed size ({max_bytes} bytes).", retryable=False, stage="DOWNLOADING")
                        hasher.update(raw)
                        fh.write(raw)

                if is_html_or_invalid_video(head_bytes, content_type=content_type):
                    raise InstaloaderEngineError(
                        "OUTPUT_INVALID",
                        "Instagram returned an empty or non-video response for carousel video slide.",
                        retryable=True,
                        stage="DOWNLOADING",
                    )

                ext = detect_video_extension(url=video_url, content_type=content_type, head_bytes=head_bytes[:16])
                file_name = f"{stem}{ext}"
                target_path = safe_output_path_instaloader(post_dir, (file_name,))
                os.replace(part_path, target_path)
                if part_path in temp_files:
                    temp_files.remove(part_path)

                if not os.path.isfile(target_path) or os.path.getsize(target_path) <= 0:
                    raise InstaloaderEngineError("OUTPUT_INVALID", f"Downloaded video could not be verified on disk: {file_name}", retryable=True, stage="STORAGE")

                return target_path, file_name, os.path.getsize(target_path), hasher.hexdigest()
            except InstaloaderEngineError as err:
                if part_path and os.path.isfile(part_path):
                    try:
                        os.remove(part_path)
                    except OSError:
                        pass
                    if part_path in temp_files:
                        temp_files.remove(part_path)
                if not err.retryable or attempt >= max_retries:
                    raise
                last_exc = err
            except BaseException as exc:
                if part_path and os.path.isfile(part_path):
                    try:
                        os.remove(part_path)
                    except OSError:
                        pass
                    if part_path in temp_files:
                        temp_files.remove(part_path)
                classified = classify_instaloader_exception(exc, stage="DOWNLOADING")
                if not classified.retryable or attempt >= max_retries:
                    raise classified from exc
                last_exc = classified
            finally:
                _close_response_safe(resp)

            _sleep_cancellable(
                job_id,
                compute_backoff_sec_instaloader(attempt + 1, jitter=True, retry_after_sec=retry_after_sec),
            )
    finally:
        if owns_session:
            _close_response_safe(session)

    raise last_exc or InstaloaderEngineError("NETWORK_ERROR", "Video slide download failed.", retryable=True, stage="DOWNLOADING")


def detect_instagram_media_type_hasyim56(
    url: str,
    work_dir: str = "",
    max_items: int = 25,
    job_id: str = "",
    timeout_sec: Optional[float] = None,
    max_retries: Optional[int] = None,
) -> str:
    """Detect Instagram post media type (GraphImage, GraphSidecar, GraphVideo) and routing engine."""
    return inspect_images_hasyim56(
        url=url,
        work_dir=work_dir,
        max_items=max_items,
        job_id=job_id,
        timeout_sec=timeout_sec,
        max_retries=max_retries,
    )


def inspect_images_hasyim56(
    url: str,
    work_dir: str = "",
    max_items: int = 25,
    job_id: str = "",
    timeout_sec: Optional[float] = None,
    connect_timeout_sec: Optional[float] = None,
    read_timeout_sec: Optional[float] = None,
    max_retries: Optional[int] = None,
) -> str:
    """Inspect an Instagram single image, video, or carousel post via official Instaloader Python API."""
    loader = None
    started_at = time.monotonic()
    try:
        normalized_url, shortcode, _ = validate_instagram_shortcode_url(url)
        ca_bundle = ensure_ssl_cert_env_instaloader()
        resolved_work = os.path.realpath(work_dir) if work_dir else tempfile.gettempdir()
        budget_sec = max(
            3.0,
            float(INSTALOADER_INSPECT_TIMEOUT_SEC if timeout_sec is None else timeout_sec),
        )
        eff_connect = max(
            1.0,
            min(budget_sec, float(INSTALOADER_CONNECT_TIMEOUT_SEC if connect_timeout_sec is None else connect_timeout_sec)),
        )
        eff_read = max(
            1.0,
            min(budget_sec, float(INSTALOADER_READ_TIMEOUT_SEC if read_timeout_sec is None else read_timeout_sec)),
        )
        eff_retries = max(
            0,
            min(2, INSTALOADER_INSPECT_MAX_RETRIES if max_retries is None else int(max_retries)),
        )
        deadline = started_at + budget_sec
        cfg = InstaloaderRuntimeConfig(
            work_dir=resolved_work,
            request_timeout_sec=int(max(1, round(eff_read))),
            connect_timeout_sec=eff_connect,
            read_timeout_sec=eff_read,
            inspect_timeout_sec=budget_sec,
            max_retries=eff_retries,
            max_items=max(1, min(100, int(max_items))),
        )
        instaloader, loader = _create_loader(cfg, extract_only=True, ca_bundle=ca_bundle, job_id=job_id)

        last_err: Optional[InstaloaderEngineError] = None
        post = None
        network_attempts: List[Dict[str, Any]] = []
        safe_host = (urlparse(normalized_url).hostname or "").strip().lower()
        for attempt in range(eff_retries + 1):
            if is_cancelled_instaloader(job_id):
                raise InstaloaderCancelledError("Media inspection cancelled by user.")
            remaining_sec = deadline - time.monotonic()
            if remaining_sec <= 0.25:
                raise InstaloaderEngineError(
                    "TIMEOUT",
                    f"Instagram inspection timed out after {int(round(budget_sec))}s.",
                    retryable=True,
                    stage="INSPECTING",
                    error_category="CONNECTION_TIMEOUT",
                )
            attempt_started_at = time.monotonic()
            attempt_started_iso = datetime.now(timezone.utc).isoformat().replace("+00:00", "Z")
            try:
                post = instaloader.Post.from_shortcode(loader.context, shortcode)
                network_attempts.append(
                    {
                        "startedAt": attempt_started_iso,
                        "host": safe_host,
                        "retryCount": attempt,
                        "ok": True,
                        "elapsedMs": int(round((time.monotonic() - attempt_started_at) * 1000)),
                    }
                )
                break
            except BaseException as exc:
                classified = classify_instaloader_exception(exc, stage="INSPECTING")
                network_attempts.append(
                    {
                        "startedAt": attempt_started_iso,
                        "host": safe_host,
                        "retryCount": attempt,
                        "ok": False,
                        "exceptionType": exc.__class__.__name__,
                        "errorCategory": classified.error_category,
                        "httpStatus": classified.http_status,
                        "elapsedMs": int(round((time.monotonic() - attempt_started_at) * 1000)),
                    }
                )
                # Never retry non-transient errors, SSL errors, or rate limits during quick popup inspection.
                if (
                    not classified.retryable
                    or classified.error_category in ("RATE_LIMITED", "SSL_ERROR", "AUTH_REQUIRED", "MEDIA_UNAVAILABLE")
                    or attempt >= eff_retries
                ):
                    raise classified from exc
                last_err = classified
                delay = compute_backoff_sec_instaloader(
                    attempt + 1,
                    jitter=True,
                    retry_after_sec=classified.retry_after_sec,
                    max_delay_sec=2.0,
                )
                if time.monotonic() + delay >= deadline - 1.5:
                    raise classified from exc
                if _should_reset_session_for_error(classified.error_category) and _is_real_requests_session(
                    getattr(getattr(loader, "context", None), "_session", None)
                ):
                    reset_instaloader_session_hasyim56()
                    _close_loader_session(loader)
                    instaloader, loader = _create_loader(cfg, extract_only=True, ca_bundle=ca_bundle, job_id=job_id)
                _sleep_cancellable(job_id, delay)

        if post is None:
            raise last_err or InstaloaderEngineError(
                "TIMEOUT",
                f"Instagram inspection timed out after {int(round(budget_sec))}s.",
                retryable=True,
                stage="INSPECTING",
                error_category="CONNECTION_TIMEOUT",
            )

        is_carousel, items = _extract_post_items(post, cfg.max_items)
        if not items:
            raise InstaloaderEngineError(
                "MEDIA_UNAVAILABLE",
                "No downloadable image or carousel items were found for this Instagram post.",
                retryable=False,
                stage="INSPECTING",
                error_category="MEDIA_UNAVAILABLE",
            )
        meta = _build_post_metadata(post, normalized_url, shortcode, is_carousel, items)
        elapsed_ms = int(round((time.monotonic() - started_at) * 1000))
        return json.dumps(
            {
                "ok": True,
                "pluginSignature": HASYIM56_INSTALOADER_PLUGIN_SIGNATURE,
                "engineId": HASYIM56_INSTALOADER_ENGINE_ID,
                "elapsedMs": elapsed_ms,
                "networkAttempts": network_attempts,
                **meta,
            },
            ensure_ascii=False,
        )
    except BaseException as exc:
        classified = classify_instaloader_exception(exc, stage="INSPECTING")
        classified.message = redact_sensitive_text_instaloader(classified.message)
        if _should_reset_session_for_error(classified.error_category):
            reset_instaloader_session_hasyim56()
        err_payload = classified.to_dict()
        err_payload["elapsedMs"] = int(round((time.monotonic() - started_at) * 1000))
        if "network_attempts" in locals() and network_attempts:
            err_payload["networkAttempts"] = network_attempts
        return json.dumps(err_payload, ensure_ascii=False)
    finally:
        _close_loader_session(loader)
        if job_id:
            clear_cancel_instaloader(job_id)


def _parse_options(options_json: str) -> Dict[str, Any]:
    defaults: Dict[str, Any] = {
        "indices": None,
        "saveCaption": True,
        "saveMetadata": True,
        "skipDuplicates": True,
        "skipVideos": True,
        "maxItems": 25,
    }
    if not options_json:
        return defaults
    try:
        parsed = json.loads(options_json)
        if isinstance(parsed, dict):
            defaults.update(parsed)
    except Exception:
        pass
    return defaults


def _find_existing_media(post_dir: str, stem: str, is_video: bool = False) -> Optional[str]:
    exts = (".mp4", ".mov", ".webm") if is_video else (".jpg", ".jpeg", ".png", ".webp")
    for ext in exts:
        candidate = os.path.join(post_dir, f"{stem}{ext}")
        if os.path.isfile(candidate) and os.path.getsize(candidate) > 0:
            return candidate
    return None


def _find_existing_image(post_dir: str, stem: str) -> Optional[str]:
    return _find_existing_media(post_dir, stem, is_video=False)


def download_images_hasyim56(
    job_id: str,
    url: str,
    work_dir: str,
    options_json: str = "",
    progress_callback: Optional[Callable[[str], None]] = None,
) -> str:
    """Download single image, selected multiple images, or full carousel via Instaloader."""
    temp_files: List[str] = []
    loader = None

    try:
        if not job_id or not job_id.strip():
            raise InstaloaderEngineError("INVALID_ARGUMENT", "jobId is required.", retryable=False, stage="VALIDATING")
        if is_cancelled_instaloader(job_id):
            raise InstaloaderCancelledError()

        _emit_progress(
            progress_callback,
            {
                "pluginSignature": HASYIM56_INSTALOADER_PLUGIN_SIGNATURE,
                "jobId": job_id,
                "stage": "INITIALIZING",
                "progress": 2,
                "message": "Initializing isolated Instaloader engine",
            },
        )

        normalized_url, shortcode, _ = validate_instagram_shortcode_url(url)
        options = _parse_options(options_json)
        save_caption = bool(options.get("saveCaption", True))
        save_metadata = bool(options.get("saveMetadata", True))
        skip_duplicates = bool(options.get("skipDuplicates", True))
        skip_videos = bool(options.get("skipVideos", True))
        max_items = max(1, min(100, int(options.get("maxItems") or 25)))
        raw_indices = options.get("indices")
        selected_indices = (
            {int(i) for i in raw_indices if isinstance(i, (int, float)) or (isinstance(i, str) and i.isdigit())}
            if isinstance(raw_indices, list) and len(raw_indices) > 0
            else None
        )

        ca_bundle = ensure_ssl_cert_env_instaloader()
        cfg = InstaloaderRuntimeConfig(work_dir=work_dir, max_items=max_items)
        instaloader, loader = _create_loader(cfg, ca_bundle=ca_bundle)

        if is_cancelled_instaloader(job_id):
            raise InstaloaderCancelledError()

        _emit_progress(
            progress_callback,
            {
                "pluginSignature": HASYIM56_INSTALOADER_PLUGIN_SIGNATURE,
                "jobId": job_id,
                "stage": "FETCHING",
                "progress": 10,
                "message": f"Fetching post metadata for {shortcode}",
            },
        )

        post = None
        for attempt in range(max(1, cfg.max_retries + 1)):
            if is_cancelled_instaloader(job_id):
                raise InstaloaderCancelledError()
            try:
                post = instaloader.Post.from_shortcode(loader.context, shortcode)
                break
            except BaseException as exc:
                classified = classify_instaloader_exception(exc, stage="FETCHING")
                if classified.error_category == "SSL_ERROR":
                    reset_instaloader_session_hasyim56()
                if (
                    not classified.retryable
                    or classified.error_category in ("SSL_ERROR", "AUTH_REQUIRED", "MEDIA_UNAVAILABLE")
                    or attempt >= cfg.max_retries
                ):
                    raise classified from exc
                delay = compute_backoff_sec_instaloader(
                    attempt + 1,
                    jitter=True,
                    retry_after_sec=classified.retry_after_sec,
                )
                _sleep_cancellable(job_id, delay)
        if post is None:
            raise InstaloaderEngineError(
                "NETWORK_ERROR",
                "Failed to fetch Instagram post metadata after retries.",
                retryable=True,
                stage="FETCHING",
            )
        is_carousel, all_items = _extract_post_items(post, cfg.max_items)
        meta = _build_post_metadata(post, normalized_url, shortcode, is_carousel, all_items)

        targets = [
            item
            for item in all_items
            if (selected_indices is None or item["index"] in selected_indices)
            and (not skip_videos or not item["isVideo"])
        ]
        if not targets:
            raise InstaloaderEngineError(
                "MEDIA_UNAVAILABLE",
                "No downloadable image slides matched the requested selection.",
                retryable=False,
                stage="FETCHING",
            )

        owner_dir_name = sanitize_filename_segment(meta["ownerUsername"], "instagram")
        post_folder_name = sanitize_filename_segment(f"{shortcode}", "post")
        post_dir = os.path.realpath(os.path.join(os.path.realpath(work_dir), owner_dir_name, post_folder_name))
        real_work = os.path.realpath(work_dir)
        if not post_dir.startswith(real_work + os.sep):
            raise InstaloaderEngineError("ACCESS_DENIED", "Path traversal blocked.", retryable=False, stage="STORAGE")
        os.makedirs(post_dir, exist_ok=True)

        downloaded_files: List[Dict[str, Any]] = []
        skipped_duplicates = 0
        skipped_videos = 0
        total_bytes = 0
        total_targets = len(targets)

        for pos, item in enumerate(targets, start=1):
            if is_cancelled_instaloader(job_id):
                raise InstaloaderCancelledError()

            idx = int(item["index"])
            is_video_slide = bool(item.get("isVideo", False))
            stem = f"{shortcode}_{idx:02d}" if is_carousel or total_targets > 1 else shortcode
            existing = _find_existing_media(post_dir, stem, is_video=is_video_slide)

            if skip_duplicates and existing:
                file_size = os.path.getsize(existing)
                ext = os.path.splitext(existing)[1].lower() or (".mp4" if is_video_slide else ".jpg")
                skipped_duplicates += 1
                total_bytes += file_size
                mime_type = (
                    "video/quicktime" if ext == ".mov" else ("video/webm" if ext == ".webm" else "video/mp4")
                ) if is_video_slide else f"image/{'jpeg' if ext == '.jpg' else ext.lstrip('.')}"
                downloaded_files.append(
                    {
                        "index": idx,
                        "fileName": os.path.basename(existing),
                        "filePath": existing,
                        "kind": "video" if is_video_slide else "image",
                        "mimeType": mime_type,
                        "sizeBytes": file_size,
                        "sha256": _sha256_file(existing),
                        "skippedDuplicate": True,
                    }
                )
            elif is_video_slide:
                video_url = str(item.get("videoUrl") or "").strip()
                if not video_url:
                    skipped_videos += 1
                    continue
                target_path, file_name, file_size, digest = _fetch_video_to_file(
                    loader=loader,
                    video_url=video_url,
                    post_dir=post_dir,
                    stem=stem,
                    timeout_sec=cfg.request_timeout_sec,
                    max_bytes=cfg.max_video_bytes,
                    max_retries=cfg.max_retries,
                    job_id=job_id,
                    temp_files=temp_files,
                )
                ext = os.path.splitext(file_name)[1].lower() or ".mp4"
                mime_type = "video/quicktime" if ext == ".mov" else ("video/webm" if ext == ".webm" else "video/mp4")
                total_bytes += file_size
                downloaded_files.append(
                    {
                        "index": idx,
                        "fileName": file_name,
                        "filePath": target_path,
                        "kind": "video",
                        "mimeType": mime_type,
                        "sizeBytes": file_size,
                        "sha256": digest,
                        "skippedDuplicate": False,
                    }
                )
            else:
                raw_bytes, content_type = _fetch_image_bytes(
                    loader=loader,
                    image_url=item["displayUrl"],
                    timeout_sec=cfg.request_timeout_sec,
                    max_bytes=cfg.max_image_bytes,
                    max_retries=cfg.max_retries,
                    job_id=job_id,
                )
                ext = detect_image_extension(
                    url=item["displayUrl"],
                    content_type=content_type,
                    head_bytes=raw_bytes[:16],
                )
                file_name = f"{stem}{ext}"
                target_path = safe_output_path_instaloader(post_dir, (file_name,))
                part_path = f"{target_path}.part"
                temp_files.append(part_path)

                with open(part_path, "wb") as fh:
                    fh.write(raw_bytes)
                os.replace(part_path, target_path)
                temp_files.remove(part_path)

                if not os.path.isfile(target_path):
                    raise InstaloaderEngineError(
                        "OUTPUT_INVALID",
                        f"Downloaded image could not be verified on disk: {file_name}",
                        retryable=True,
                        stage="STORAGE",
                    )
                file_size = os.path.getsize(target_path)
                if file_size <= 0 or file_size != len(raw_bytes):
                    raise InstaloaderEngineError(
                        "OUTPUT_INVALID",
                        f"Downloaded image size mismatch for {file_name} (expected {len(raw_bytes)}, got {file_size}).",
                        retryable=True,
                        stage="STORAGE",
                    )
                total_bytes += file_size
                downloaded_files.append(
                    {
                        "index": idx,
                        "fileName": file_name,
                        "filePath": target_path,
                        "kind": "image",
                        "mimeType": f"image/{'jpeg' if ext == '.jpg' else ext.lstrip('.')}",
                        "sizeBytes": file_size,
                        "sha256": _sha256_bytes(raw_bytes),
                        "skippedDuplicate": False,
                    }
                )

            pct = 15 + int((pos * 75) / total_targets)
            item_label = "video" if is_video_slide else "image"
            _emit_progress(
                progress_callback,
                {
                    "pluginSignature": HASYIM56_INSTALOADER_PLUGIN_SIGNATURE,
                    "jobId": job_id,
                    "stage": "DOWNLOADING",
                    "progress": min(90, pct),
                    "completedItems": pos,
                    "totalItems": total_targets,
                    "bytesDownloaded": total_bytes,
                    "message": f"Saved {item_label} {pos}/{total_targets}",
                },
            )

        verified_media = [
            f
            for f in downloaded_files
            if f.get("kind") in ("image", "video")
            and f.get("filePath")
            and os.path.isfile(str(f["filePath"]))
            and int(f.get("sizeBytes") or 0) > 0
        ]
        if not verified_media:
            raise InstaloaderEngineError(
                "OUTPUT_INVALID",
                "No valid media files were saved to disk.",
                retryable=True,
                stage="STORAGE",
            )
        saved_image_count = sum(1 for f in verified_media if f.get("kind") == "image")
        saved_video_count = sum(1 for f in verified_media if f.get("kind") == "video")

        caption_file: Optional[Dict[str, Any]] = None
        if save_caption and meta["caption"].strip():
            cap_name = f"{shortcode}_caption.txt"
            cap_path = safe_output_path_instaloader(post_dir, (cap_name,))
            with open(cap_path, "w", encoding="utf-8") as fh:
                fh.write(meta["caption"])
            cap_size = os.path.getsize(cap_path)
            caption_file = {
                "fileName": cap_name,
                "filePath": cap_path,
                "kind": "caption",
                "mimeType": "text/plain; charset=utf-8",
                "sizeBytes": cap_size,
            }
            downloaded_files.append(caption_file)

        metadata_file: Optional[Dict[str, Any]] = None
        if save_metadata:
            meta_name = f"{shortcode}_metadata.json"
            meta_path = safe_output_path_instaloader(post_dir, (meta_name,))
            with open(meta_path, "w", encoding="utf-8") as fh:
                json.dump(
                    {
                        **meta,
                        "downloadedAt": datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"),
                        "engineId": HASYIM56_INSTALOADER_ENGINE_ID,
                        "files": [f["fileName"] for f in downloaded_files],
                    },
                    fh,
                    ensure_ascii=False,
                    indent=2,
                )
            meta_size = os.path.getsize(meta_path)
            metadata_file = {
                "fileName": meta_name,
                "filePath": meta_path,
                "kind": "metadata",
                "mimeType": "application/json; charset=utf-8",
                "sizeBytes": meta_size,
            }
            downloaded_files.append(metadata_file)

        _emit_progress(
            progress_callback,
            {
                "pluginSignature": HASYIM56_INSTALOADER_PLUGIN_SIGNATURE,
                "jobId": job_id,
                "stage": "COMPLETED",
                "progress": 100,
                "completedItems": len(verified_media),
                "totalItems": total_targets,
                "bytesDownloaded": total_bytes,
                "message": f"Completed {len(verified_media)} media item(s)",
            },
        )

        return json.dumps(
            {
                "ok": True,
                "pluginSignature": HASYIM56_INSTALOADER_PLUGIN_SIGNATURE,
                "engineId": HASYIM56_INSTALOADER_ENGINE_ID,
                "jobId": job_id,
                "shortcode": shortcode,
                "normalizedUrl": normalized_url,
                "mediaType": meta["mediaType"],
                "typename": meta["typename"],
                "isCarousel": is_carousel,
                "isMixedMedia": meta["isMixedMedia"],
                "recommendedEngine": meta["recommendedEngine"],
                "authorHandle": meta["authorHandle"],
                "ownerUsername": meta["ownerUsername"],
                "caption": meta["caption"],
                "targetFolder": INSTALOADER_FOLDER_NAME,
                "outputDir": post_dir,
                "totalBytes": total_bytes,
                "imageCount": saved_image_count,
                "videoCount": saved_video_count,
                "mediaCount": len(verified_media),
                "skippedDuplicates": skipped_duplicates,
                "skippedVideos": skipped_videos,
                "files": downloaded_files,
                "captionFile": caption_file,
                "metadataFile": metadata_file,
            },
            ensure_ascii=False,
        )
    except BaseException as exc:
        for tmp in temp_files:
            try:
                if os.path.isfile(tmp):
                    os.remove(tmp)
            except OSError:
                pass
        classified = classify_instaloader_exception(exc, stage="DOWNLOADING")
        if _should_reset_session_for_error(classified.error_category):
            reset_instaloader_session_hasyim56()
        return classified.to_json()
    finally:
        _close_loader_session(loader)
        clear_cancel_instaloader(job_id)
