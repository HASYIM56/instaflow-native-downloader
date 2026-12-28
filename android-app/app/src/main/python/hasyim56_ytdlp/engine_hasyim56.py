"""Core embedded yt-dlp execution engine for Chaquopy + Kotlin bridge (hasyim56)."""

from __future__ import annotations

import copy
from datetime import datetime, timezone
import glob
import json
import os
import tempfile
import threading
import time
from typing import Any, Callable, Dict, List, Optional, Tuple
from urllib.parse import urlparse

from .adapter_hasyim56 import (
    Hasyim56YdlLogger,
    clear_cancel_hasyim56,
    is_cancelled_hasyim56,
    make_progress_hook_hasyim56,
    probe_python_dependencies_hasyim56,
    request_cancel_hasyim56,
    safe_output_path_hasyim56,
    validate_instagram_url_hasyim56,
    validate_media_url_hasyim56,
)
from .config_hasyim56 import (
    AUDIO_QUALITY_TIERS_KBPS,
    HASYIM56_ENGINE_ID,
    HASYIM56_ENGINE_RESUME_RETRIES,
    HASYIM56_INSPECT_MAX_RETRIES,
    HASYIM56_INSPECT_PROBE_DEADLINE_SEC,
    HASYIM56_INSPECT_PROBE_MAX_URLS,
    HASYIM56_INSPECT_TOTAL_DEADLINE_SEC,
    HASYIM56_PLUGIN_SIGNATURE,
    Hasyim56RuntimeConfig,
    YOUTUBE_FOLDER_NAME,
    _audio_track_sort_key,
    build_ydl_options_hasyim56,
    classify_available_formats_hasyim56,
    compute_retry_backoff_sec_hasyim56,
    ensure_ssl_cert_env,
    extract_audio_tracks_hasyim56,
    find_audio_track_by_id_hasyim56,
    is_audio_format_id,
    is_playable_format_hasyim56,
    pick_separate_stream_pair_hasyim56,
    sanitize_audio_format_id_hasyim56,
    select_adaptive_format_candidates_hasyim56,
    summarize_available_formats_hasyim56,
    verify_selected_audio_track_hasyim56,
)
from .errors_hasyim56 import (
    Hasyim56CancelledError,
    Hasyim56EngineError,
    classify_ytdlp_exception_hasyim56,
    redact_sensitive_text_hasyim56,
)
from .facebook_hasyim56 import (
    FACEBOOK_FOLDER_NAME,
    build_facebook_final_file_info_hasyim56,
    build_facebook_inspection_metadata_hasyim56,
    classify_facebook_exception_hasyim56,
    inspect_facebook_formats_hasyim56,
    redact_facebook_sensitive_text_hasyim56,
    sanitize_facebook_filename_hasyim56,
)
from .tiktok_hasyim56 import (
    TIKTOK_FOLDER_NAME,
    build_tiktok_final_file_info_hasyim56,
    build_tiktok_inspection_metadata_hasyim56,
    classify_tiktok_exception_hasyim56,
    inspect_tiktok_formats_hasyim56,
    is_temp_download_file_hasyim56,
    redact_tiktok_sensitive_text_hasyim56,
    sanitize_tiktok_filename_hasyim56,
)

_INITIALIZED = False
_INSPECT_CACHE_LOCK = threading.Lock()
_INSPECT_CACHE_TTL_SEC = 120.0
_INSPECT_CACHE_MAX_ENTRIES = 16
_INSPECT_INFO_CACHE: Dict[str, Tuple[float, Dict[str, Any]]] = {}


def clear_inspect_cache_hasyim56() -> None:
    """Clear the short-lived inspect metadata cache."""
    with _INSPECT_CACHE_LOCK:
        _INSPECT_INFO_CACHE.clear()


def _cache_extracted_info(normalized_url: str, raw_info: Dict[str, Any]) -> None:
    if not isinstance(raw_info, dict):
        return
    if not (raw_info.get("formats") or raw_info.get("entries") or raw_info.get("url")):
        return
    try:
        snapshot = copy.deepcopy(raw_info)
    except Exception:
        return
    now = time.monotonic()
    with _INSPECT_CACHE_LOCK:
        _INSPECT_INFO_CACHE[normalized_url] = (now, snapshot)
        if len(_INSPECT_INFO_CACHE) > _INSPECT_CACHE_MAX_ENTRIES:
            oldest_key = min(_INSPECT_INFO_CACHE.keys(), key=lambda k: _INSPECT_INFO_CACHE[k][0])
            _INSPECT_INFO_CACHE.pop(oldest_key, None)


def _get_cached_extracted_info(normalized_url: str) -> Optional[Dict[str, Any]]:
    now = time.monotonic()
    with _INSPECT_CACHE_LOCK:
        entry = _INSPECT_INFO_CACHE.get(normalized_url)
        if not entry:
            return None
        cached_at, payload = entry
        if now - cached_at > _INSPECT_CACHE_TTL_SEC:
            _INSPECT_INFO_CACHE.pop(normalized_url, None)
            return None
        try:
            return copy.deepcopy(payload)
        except Exception:
            return None


def _invalidate_cached_info(normalized_url: str) -> None:
    with _INSPECT_CACHE_LOCK:
        _INSPECT_INFO_CACHE.pop(normalized_url, None)


def initialize_engine_hasyim56(
    work_dir: str = "",
    ffmpeg_location: Optional[str] = None,
    native_muxer_available: bool = False,
) -> str:
    """Initialize Python environment and validate core yt-dlp import once."""
    global _INITIALIZED
    resolved_dir = os.path.realpath(work_dir) if work_dir else os.path.join(tempfile.gettempdir(), "hasyim56_ytdlp")
    os.makedirs(resolved_dir, exist_ok=True)
    ensure_ssl_cert_env()
    probe = probe_python_dependencies_hasyim56(
        ffmpeg_location=ffmpeg_location,
        native_muxer_available=bool(native_muxer_available),
    )
    _INITIALIZED = bool(probe["ytDlpAvailable"])
    return json.dumps(
        {
            "ok": _INITIALIZED,
            "initialized": _INITIALIZED,
            "engineId": HASYIM56_ENGINE_ID,
            "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
            "workDir": resolved_dir,
            "pythonVersion": probe["pythonVersion"],
            "ytDlpVersion": probe["ytDlpVersion"],
            "ffmpegAvailable": probe["ffmpegAvailable"],
            "nativeMuxerAvailable": probe["nativeMuxerAvailable"],
        },
        ensure_ascii=False,
    )


def get_engine_info_hasyim56(
    work_dir: str = "",
    ffmpeg_location: Optional[str] = None,
    native_muxer_available: bool = False,
) -> str:
    """Return engine identity, version, and signature metadata."""
    probe = probe_python_dependencies_hasyim56(
        ffmpeg_location=ffmpeg_location,
        native_muxer_available=bool(native_muxer_available),
    )
    return json.dumps(
        {
            "ok": True,
            "initialized": _INITIALIZED,
            "engineId": HASYIM56_ENGINE_ID,
            "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
            "executionMode": "embedded_chaquopy_local",
            "workDir": os.path.realpath(work_dir) if work_dir else "",
            "pythonVersion": probe["pythonVersion"],
            "opensslVersion": probe["opensslVersion"],
            "ytDlpAvailable": probe["ytDlpAvailable"],
            "ytDlpVersion": probe["ytDlpVersion"],
            "ffmpegAvailable": probe["ffmpegAvailable"],
            "nativeMuxerAvailable": probe["nativeMuxerAvailable"],
        },
        ensure_ascii=False,
    )


def validate_environment_hasyim56(
    work_dir: str = "",
    ffmpeg_location: Optional[str] = None,
    native_muxer_available: bool = False,
) -> str:
    """Run deep runtime check for Python packages, SSL/certifi, filesystem, and FFmpeg."""
    probe = probe_python_dependencies_hasyim56(
        ffmpeg_location=ffmpeg_location,
        native_muxer_available=bool(native_muxer_available),
    )
    writable = False
    resolved_dir = ""
    if work_dir:
        try:
            resolved_dir = os.path.realpath(work_dir)
            os.makedirs(resolved_dir, exist_ok=True)
            test_file = safe_output_path_hasyim56(resolved_dir, ".hasyim56_probe.tmp")
            with open(test_file, "w", encoding="utf-8") as fh:
                fh.write("hasyim56")
            os.remove(test_file)
            writable = True
        except Exception:
            writable = False

    ready = bool(probe["ytDlpAvailable"] and probe["certifiAvailable"] and writable)
    return json.dumps(
        {
            "ok": ready,
            "ready": ready,
            "engineId": HASYIM56_ENGINE_ID,
            "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
            "workDir": resolved_dir,
            "storageWritable": writable,
            **probe,
        },
        ensure_ascii=False,
    )


def _is_video_present(fmt: Dict[str, Any]) -> bool:
    vcodec = fmt.get("vcodec")
    if vcodec == "none":
        return False
    if vcodec is not None:
        return True
    # Instagram progressive video_versions omit vcodec/acodec; classify by container/extension
    ext = str(fmt.get("ext") or "").lower()
    return ext not in ("m4a", "mp3", "aac", "ogg", "opus", "wav", "flac")


def _is_audio_present(fmt: Dict[str, Any]) -> bool:
    acodec = fmt.get("acodec")
    return acodec != "none"


def _safe_int(val: Any, default: int = 0) -> int:
    try:
        if val is None or isinstance(val, bool):
            return default
        return int(float(val))
    except (TypeError, ValueError):
        return default


def _safe_float(val: Any) -> Optional[float]:
    try:
        if val is None or isinstance(val, bool):
            return None
        parsed = float(val)
        return parsed if parsed == parsed else None  # guard NaN
    except (TypeError, ValueError):
        return None


def _probe_format_size_bytes(
    fmt: Dict[str, Any],
    info: Dict[str, Any],
    ydl: Any = None,
    size_cache: Optional[Dict[str, Tuple[int, bool, str]]] = None,
    probe_budget: Optional[Dict[str, Any]] = None,
) -> Tuple[int, bool, str]:
    """Resolve exact filesize, bounded HTTP Content-Length via HEAD/Range, or bitrate*duration estimate."""
    explicit = _safe_int(fmt.get("filesize"))
    if explicit > 0:
        return explicit, False, "exact"

    approx = _safe_int(fmt.get("filesize_approx"))
    if approx > 0:
        return approx, True, "estimated"

    url = str(fmt.get("url") or "")
    if size_cache is not None and url and url in size_cache:
        return size_cache[url]

    can_probe = ydl is not None and hasattr(ydl, "urlopen") and url.startswith("https://")
    if can_probe and probe_budget is not None:
        if probe_budget.get("used", 0) >= probe_budget.get("max_probes", HASYIM56_INSPECT_PROBE_MAX_URLS):
            can_probe = False
        elif time.monotonic() >= probe_budget.get("deadline", 0.0):
            can_probe = False
        else:
            probe_budget["used"] = probe_budget.get("used", 0) + 1

    if can_probe:
        try:
            from yt_dlp.networking import Request  # type: ignore

            headers = dict(info.get("http_headers") or {})
            headers.update(fmt.get("http_headers") or {})
            try:
                resp = ydl.urlopen(Request(url, headers=headers, method="HEAD"))
                try:
                    cl = resp.headers.get("Content-Length")
                    if cl and str(cl).strip().isdigit() and int(str(cl).strip()) > 0:
                        val = (int(str(cl).strip()), False, "exact")
                        if size_cache is not None:
                            size_cache[url] = val
                        return val
                finally:
                    resp.close()
            except Exception:
                pass

            # Fallback to 1-byte Range GET when CDN rejects HEAD
            range_headers = dict(headers)
            range_headers["Range"] = "bytes=0-0"
            resp = ydl.urlopen(Request(url, headers=range_headers))
            try:
                cr = str(resp.headers.get("Content-Range") or "")
                if "/" in cr:
                    total_part = cr.rsplit("/", 1)[-1].strip()
                    if total_part.isdigit() and int(total_part) > 0:
                        val = (int(total_part), False, "exact")
                        if size_cache is not None:
                            size_cache[url] = val
                        return val
                cl = resp.headers.get("Content-Length")
                if cl and str(cl).strip().isdigit() and int(str(cl).strip()) > 1:
                    val = (int(str(cl).strip()), False, "exact")
                    if size_cache is not None:
                        size_cache[url] = val
                    return val
            finally:
                resp.close()
        except Exception:
            pass

    tbr = fmt.get("tbr") or ((fmt.get("vbr") or 0) + (fmt.get("abr") or 0))
    duration = info.get("duration") or fmt.get("duration") or 0
    if isinstance(tbr, (int, float)) and tbr > 0 and isinstance(duration, (int, float)) and duration > 0:
        est = int((float(tbr) * 1000.0 / 8.0) * float(duration))
        if est > 0:
            val = (est, True, "estimated")
            if size_cache is not None and url:
                size_cache[url] = val
            return val

    return 0, False, "unknown"


def _extract_best_thumbnail_hasyim56(info: Dict[str, Any], raw_info: Optional[Dict[str, Any]] = None) -> Optional[str]:
    """Select the highest-resolution valid HTTPS thumbnail URL from yt-dlp metadata."""
    candidates: List[Tuple[int, int, str]] = []

    def _collect_from(obj: Optional[Dict[str, Any]], base_prio: int) -> None:
        if not isinstance(obj, dict):
            return
        thumbs = obj.get("thumbnails")
        if isinstance(thumbs, list):
            for idx, item in enumerate(thumbs):
                if not isinstance(item, dict):
                    continue
                url = str(item.get("url") or "").strip()
                if not url.startswith("https://"):
                    continue
                w = int(item.get("width") or 0)
                h = int(item.get("height") or 0)
                pref = int(item.get("preference") or 0)
                area = w * h
                candidates.append((pref + base_prio, area + idx, url))
        for key in ("thumbnail", "display_url"):
            val = obj.get(key)
            if isinstance(val, str) and val.strip().startswith("https://"):
                candidates.append((base_prio, 1, val.strip()))

    _collect_from(info, 10)
    if raw_info is not None and raw_info is not info:
        _collect_from(raw_info, 5)
        entries = raw_info.get("entries")
        if isinstance(entries, list):
            for entry in entries[:3]:
                if isinstance(entry, dict):
                    _collect_from(entry, 1)

    if not candidates:
        return None
    candidates.sort(key=lambda t: (t[0], t[1]), reverse=True)
    return candidates[0][2]


def _effective_video_px(fmt: Dict[str, Any]) -> int:
    w = int(fmt.get("width") or 0)
    h = int(fmt.get("height") or 0)
    if w > 0 and h > 0:
        return min(w, h)
    return max(w, h)


def _classify_height_bucket(short_edge: int) -> Tuple[str, str, str]:
    if short_edge >= 1000:
        return "hd_1080p", "1080p Full HD MP4", "1080p"
    if short_edge >= 680:
        return "sd_720p", "720p HD MP4", "720p"
    if short_edge >= 440:
        return "video_480p", "480p SD MP4", "480p"
    if short_edge >= 320:
        return "video_360p", "360p Compact MP4", "360p"
    return "video_240p", "240p Data Saver MP4", "240p"


def _normalize_formats(
    info: Dict[str, Any],
    media_type: str,
    ydl: Any = None,
    has_ffmpeg: bool = False,
    native_muxer_available: bool = False,
    probe_deadline_sec: Optional[float] = None,
) -> List[Dict[str, Any]]:
    raw_formats = [f for f in (info.get("formats") or []) if isinstance(f, dict)]
    video_results: List[Dict[str, Any]] = []
    audio_results: List[Dict[str, Any]] = []
    seen_ids = set()
    size_cache: Dict[str, Tuple[int, bool, str]] = {}
    effective_probe_window = (
        max(0.0, min(HASYIM56_INSPECT_PROBE_DEADLINE_SEC, float(probe_deadline_sec)))
        if probe_deadline_sec is not None
        else HASYIM56_INSPECT_PROBE_DEADLINE_SEC
    )
    probe_budget: Dict[str, Any] = {
        "used": 0,
        "max_probes": HASYIM56_INSPECT_PROBE_MAX_URLS if effective_probe_window >= 0.5 else 0,
        "deadline": time.monotonic() + effective_probe_window,
    }

    audio_candidates: List[Dict[str, Any]] = []
    progressive_candidates: List[Dict[str, Any]] = []
    dash_video_candidates: List[Dict[str, Any]] = []

    for fmt in raw_formats:
        if not is_playable_format_hasyim56(fmt):
            continue
        vcodec = fmt.get("vcodec")
        acodec = fmt.get("acodec")
        if vcodec == "none" and acodec != "none":
            audio_candidates.append(fmt)
        elif _is_video_present(fmt):
            if _is_audio_present(fmt):
                progressive_candidates.append(fmt)
            else:
                dash_video_candidates.append(fmt)

    # Infer highest known video dimensions from DASH metadata when progressive formats omit width/height
    max_dash_w = 0
    max_dash_h = 0
    for df in dash_video_candidates:
        dh = int(df.get("height") or 0)
        dw = int(df.get("width") or 0)
        if dh > max_dash_h:
            max_dash_h = dh
            max_dash_w = dw

    best_audio = max(audio_candidates, key=_audio_track_sort_key) if audio_candidates else None
    best_audio_size = 0
    best_audio_est = False
    best_audio_src = "unknown"
    best_audio_abr = 0
    if best_audio is not None:
        best_audio_size, best_audio_est, best_audio_src = _probe_format_size_bytes(
            best_audio, info, ydl, size_cache, probe_budget
        )
        raw_abr = best_audio.get("abr") or best_audio.get("tbr") or 0
        best_audio_abr = int(round(float(raw_abr))) if isinstance(raw_abr, (int, float)) and raw_abr > 0 else 0

    def _add_video_option(
        opt_id: str,
        label: str,
        quality_tag: str,
        fmt: Dict[str, Any],
        include_audio_track_size: bool = False,
    ) -> None:
        if opt_id in seen_ids:
            return
        seen_ids.add(opt_id)
        v_size, v_est, v_src = _probe_format_size_bytes(fmt, info, ydl, size_cache, probe_budget)
        if include_audio_track_size and v_size > 0 and best_audio_size > 0:
            total_size = v_size + best_audio_size
            est = v_est or best_audio_est
            src = "estimated" if est else v_src
        elif v_size > 0:
            total_size = v_size
            est = v_est
            src = v_src
        else:
            total_size = 0
            est = False
            src = "unknown"
        w = _safe_int(fmt.get("width"))
        h = _safe_int(fmt.get("height"))
        if not w and not h and max_dash_h > 0 and _is_audio_present(fmt):
            w, h = max_dash_w, max_dash_h
        res_str = f"{w}x{h}" if (w and h) else (f"{h}p" if h else "")
        raw_vcodec = fmt.get("vcodec")
        raw_acodec = fmt.get("acodec")
        vcodec_str = str(raw_vcodec).strip() if raw_vcodec and str(raw_vcodec).lower() != "none" else ""
        acodec_str = str(raw_acodec).strip() if raw_acodec and str(raw_acodec).lower() != "none" else ""
        has_audio_flag = _is_audio_present(fmt) or include_audio_track_size
        actual_ext = str(fmt.get("ext") or "mp4").lower()
        fps_val = _safe_float(fmt.get("fps"))
        if fps_val is not None and fps_val <= 0:
            fps_val = None
        codec_parts = [c for c in (vcodec_str, acodec_str if has_audio_flag else "") if c]
        codec_display = " + ".join(codec_parts) if codec_parts else ""
        bitrate_raw = _safe_float(fmt.get("tbr")) or _safe_float(fmt.get("vbr"))
        bitrate_kbps = int(round(bitrate_raw)) if bitrate_raw and bitrate_raw > 0 else 0
        # Build clear human-readable label while retaining raw format_id internally
        human_parts = []
        if res_str:
            short_edge = min(w, h) if (w and h) else h
            human_parts.append(f"{short_edge}p" if short_edge > 0 else res_str)
        elif label:
            human_parts.append(label)
        if fps_val is not None:
            human_parts.append(f"{int(round(fps_val))} fps" if abs(fps_val - round(fps_val)) < 0.05 else f"{fps_val:.1f} fps")
        if actual_ext:
            human_parts.append(actual_ext.upper())
        human_parts.append("Video + Audio" if has_audio_flag else "Video Only")
        display_label = " · ".join(human_parts) if human_parts else label
        video_results.append(
            {
                "id": opt_id,
                "label": display_label,
                "container": actual_ext,
                "resolution": res_str,
                "codec": codec_display,
                "sizeBytes": total_size,
                "sizeEstimated": est,
                "sizeSource": src,
                "hasVideo": True,
                "hasAudio": has_audio_flag,
                "isAudioOnly": False,
                "requiresMuxing": bool(include_audio_track_size),
                "bitrateKbps": bitrate_kbps,
                "verifiedBitrate": bitrate_kbps > 0,
                "qualityTag": quality_tag,
                "fps": fps_val,
                "dynamicRange": str(fmt.get("dynamic_range") or "").strip() or None,
                "aspectRatio": f"{w}:{h}" if (w and h) else None,
                "rawFormatId": str(fmt.get("format_id") or "").strip() or None,
                "formatNote": str(fmt.get("format_note") or "").strip() or None,
                "protocol": str(fmt.get("protocol") or "").strip() or None,
            }
        )

    # Prefer explicit-resolution matching first; support 1080p -> 720p -> 480p -> 360p -> 240p + Lowest Available
    video_pool = (
        sorted(dash_video_candidates, key=_effective_video_px, reverse=True) + list(reversed(progressive_candidates))
        if has_ffmpeg and dash_video_candidates
        else list(reversed(progressive_candidates)) + sorted(dash_video_candidates, key=_effective_video_px, reverse=True)
    )

    if not has_ffmpeg and progressive_candidates:
        prog_with_height = sorted(
            [f for f in progressive_candidates if _effective_video_px(f) > 0],
            key=_effective_video_px,
            reverse=True,
        )
        if prog_with_height:
            for fmt in prog_with_height:
                px = _effective_video_px(fmt)
                opt_id, label, q_tag = _classify_height_bucket(px)
                _add_video_option(opt_id, label, q_tag, fmt)
            if "hd_1080p" not in seen_ids:
                best_prog = prog_with_height[0]
                _add_video_option("hd_1080p", "1080p Full HD MP4", "Best", best_prog)
            lowest_prog = prog_with_height[-1]
            if len(prog_with_height) > 1:
                _add_video_option("video_lowest", "Lowest Available Video", "Lowest", lowest_prog)
        else:
            # Instagram video_versions progressive MP4s without height metadata
            best_prog = progressive_candidates[-1]
            _add_video_option("hd_1080p", "1080p Full HD MP4", "Best", best_prog)
            if len(progressive_candidates) > 1:
                lowest_prog = progressive_candidates[0]
                low_size, _, _ = _probe_format_size_bytes(lowest_prog, info, ydl, size_cache, probe_budget)
                hd_size = next((r["sizeBytes"] for r in video_results if r["id"] == "hd_1080p"), 0)
                if low_size > 0 and low_size != hd_size:
                    _add_video_option("sd_720p", "720p Data Saver MP4", "720p", lowest_prog)
                    _add_video_option("video_lowest", "Lowest Available Video", "Lowest", lowest_prog)
    else:
        can_mux_separate = has_ffmpeg or native_muxer_available
        for fmt in video_pool:
            px = _effective_video_px(fmt)
            include_audio = can_mux_separate and not _is_audio_present(fmt) and best_audio is not None
            if px > 0:
                opt_id, label, q_tag = _classify_height_bucket(px)
                _add_video_option(opt_id, label, q_tag, fmt, include_audio_track_size=include_audio)
        if "hd_1080p" not in seen_ids and video_pool:
            best_fmt = video_pool[0]
            include_audio = can_mux_separate and not _is_audio_present(best_fmt) and best_audio is not None
            _add_video_option("hd_1080p", "1080p Full HD MP4", "Best", best_fmt, include_audio_track_size=include_audio)
        if len(video_pool) > 1:
            lowest_fmt = min(
                video_pool,
                key=lambda f: (_effective_video_px(f) or 999999, float(f.get("tbr") or 999999.0)),
            )
            include_audio = can_mux_separate and not _is_audio_present(lowest_fmt) and best_audio is not None
            _add_video_option("video_lowest", "Lowest Available Video", "Lowest", lowest_fmt, include_audio_track_size=include_audio)

    if not video_results and (info.get("url") or info.get("ext")):
        fallback_size, fallback_est, fallback_src = _probe_format_size_bytes(info, info, ydl, size_cache, probe_budget)
        fb_w = _safe_int(info.get("width"))
        fb_h = _safe_int(info.get("height"))
        fb_res = f"{fb_w}x{fb_h}" if (fb_w and fb_h) else (f"{fb_h}p" if fb_h else "")
        fb_vcodec = str(info.get("vcodec") or "").strip()
        fb_acodec = str(info.get("acodec") or "").strip()
        fb_has_audio = _is_audio_present(info) if "acodec" in info else False
        fb_ext = str(info.get("ext") or "").lower()
        fb_codec_parts = [c for c in (fb_vcodec if fb_vcodec.lower() != "none" else "", fb_acodec if fb_acodec.lower() != "none" else "") if c]
        fb_label_parts = [p for p in (f"{min(fb_w, fb_h)}p" if (fb_w and fb_h) else "", fb_ext.upper(), "Video + Audio" if fb_has_audio else "") if p]
        video_results.append(
            {
                "id": "hd_1080p",
                "label": " · ".join(fb_label_parts) if fb_label_parts else "Sumber Media",
                "container": fb_ext or "mp4",
                "resolution": fb_res,
                "codec": " + ".join(fb_codec_parts),
                "sizeBytes": fallback_size,
                "sizeEstimated": fallback_est,
                "sizeSource": fallback_src,
                "hasVideo": _is_video_present(info),
                "hasAudio": fb_has_audio,
                "isAudioOnly": False,
                "bitrateKbps": int(round(_safe_float(info.get("tbr")) or 0.0)),
                "verifiedBitrate": bool(_safe_float(info.get("tbr"))),
                "qualityTag": "Source",
            }
        )

    # Audio formats: strictly validate against actual source bitrate & FFmpeg capability.
    # Never claim 320 kbps if the extracted source stream is lower or unverified!
    if best_audio is not None:
        acodec_str = str(best_audio.get("acodec") or "aac").upper()
        # 1. Always expose native source audio stream (`audio_m4a`) with truthful bitrate
        src_label = (
            f"Audio Only ({best_audio_abr} kbps · Native)"
            if best_audio_abr > 0
            else "Audio Only (AAC · Source)"
        )
        src_res = f"Audio {best_audio_abr}kbps" if best_audio_abr > 0 else "Native Source Audio"
        audio_results.append(
            {
                "id": "audio_m4a",
                "label": src_label,
                "container": "m4a",
                "resolution": src_res,
                "codec": acodec_str,
                "sizeBytes": best_audio_size,
                "sizeEstimated": best_audio_est,
                "sizeSource": best_audio_src,
                "hasAudio": True,
                "isAudioOnly": True,
                "bitrateKbps": best_audio_abr,
                "verifiedBitrate": best_audio_abr > 0,
                "qualityTag": f"{best_audio_abr} kbps" if best_audio_abr > 0 else "Native",
            }
        )
        seen_ids.add("audio_m4a")

        # 2. Expose discrete audio bitrate tiers (up to 320 kbps) ONLY for bitrates genuinely
        #    available in source streams OR legitimately downsampleable via FFmpeg (<= source_abr).
        sorted_audio = sorted(
            audio_candidates,
            key=lambda f: float(f.get("abr") or f.get("tbr") or 0),
            reverse=True,
        )
        max_verified_abr = max(
            [int(round(float(f.get("abr") or f.get("tbr") or 0))) for f in sorted_audio] or [0]
        )
        duration_sec = float(info.get("duration") or 0)

        for tier_kbps in AUDIO_QUALITY_TIERS_KBPS:
            tier_id = f"audio_{tier_kbps}k"
            if tier_id in seen_ids:
                continue

            # Check if a native stream matches this bitrate tier closely (within 10%)
            matching_native = next(
                (
                    f for f in sorted_audio
                    if int(round(float(f.get("abr") or f.get("tbr") or 0))) > 0
                    and abs(int(round(float(f.get("abr") or f.get("tbr") or 0))) - tier_kbps) <= max(12, int(tier_kbps * 0.1))
                ),
                None,
            )

            if matching_native is not None:
                m_size, m_est, m_src = _probe_format_size_bytes(matching_native, info, ydl, size_cache, probe_budget)
                m_codec = str(matching_native.get("acodec") or acodec_str).upper()
                actual_abr = int(round(float(matching_native.get("abr") or matching_native.get("tbr") or tier_kbps)))
                seen_ids.add(tier_id)
                audio_results.append(
                    {
                        "id": tier_id,
                        "label": f"Audio {actual_abr} kbps (M4A)",
                        "container": "m4a",
                        "resolution": f"Audio {actual_abr}kbps",
                        "codec": m_codec,
                        "sizeBytes": m_size,
                        "sizeEstimated": m_est,
                        "sizeSource": m_src,
                        "hasAudio": True,
                        "isAudioOnly": True,
                        "bitrateKbps": actual_abr,
                        "verifiedBitrate": True,
                        "qualityTag": f"{actual_abr} kbps",
                    }
                )
            elif has_ffmpeg and max_verified_abr >= tier_kbps and tier_kbps < max_verified_abr:
                # Only allow FFmpeg re-encode at bitrates strictly <= verified source bitrate
                est_bytes = int((tier_kbps * 1000.0 / 8.0) * duration_sec) if duration_sec > 0 else 0
                seen_ids.add(tier_id)
                audio_results.append(
                    {
                        "id": tier_id,
                        "label": f"Audio {tier_kbps} kbps (M4A · FFmpeg)",
                        "container": "m4a",
                        "resolution": f"Audio {tier_kbps}kbps",
                        "codec": "AAC",
                        "sizeBytes": est_bytes,
                        "sizeEstimated": est_bytes > 0,
                        "sizeSource": "estimated" if est_bytes > 0 else "unknown",
                        "hasAudio": True,
                        "isAudioOnly": True,
                        "bitrateKbps": tier_kbps,
                        "verifiedBitrate": True,
                        "qualityTag": f"{tier_kbps} kbps",
                    }
                )

    return video_results + audio_results


def _unwrap_primary_entry(info: Dict[str, Any]) -> Dict[str, Any]:
    """Unwrap Instagram carousel/playlist containers while preserving outer uploader/caption."""
    entries = info.get("entries")
    if isinstance(entries, list):
        chosen = None
        for item in entries:
            if isinstance(item, dict) and item.get("formats"):
                chosen = item
                break
        if chosen is None:
            for item in entries:
                if isinstance(item, dict):
                    chosen = item
                    break
        if chosen is not None:
            merged = dict(chosen)
            for key in (
                "channel",
                "uploader_id",
                "uploader",
                "description",
                "title",
                "thumbnail",
                "thumbnails",
                "display_url",
                "timestamp",
                "duration",
                "http_headers",
            ):
                if not merged.get(key) and info.get(key) is not None:
                    merged[key] = info.get(key)
            return merged
    return info


def _extract_safe_host(url: str) -> str:
    try:
        return (urlparse(url).hostname or "").strip().lower()
    except Exception:
        return ""


def _is_ipv4_unavailable_error(exc: BaseException) -> bool:
    msg = (str(exc) or "").lower()
    return (
        "no remote ipv4 addresses available" in msg
        or "eafnosupport" in msg
        or "address family not supported" in msg
        or "enetunreach" in msg
        or "network is unreachable" in msg
    )


def _should_fallback_from_ipv4(exc: BaseException) -> bool:
    """Fallback to dual-stack/IPv6 when IPv4 is unavailable, DNS fails, or connect stalls."""
    if _is_ipv4_unavailable_error(exc):
        return True
    classified = classify_ytdlp_exception_hasyim56(exc, stage="INSPECTING")
    return classified.error_category in ("CONNECTION_TIMEOUT", "DNS_FAILURE")


def _is_format_not_available_error(exc: BaseException) -> bool:
    msg = (str(exc) or "").lower()
    return (
        "requested format is not available" in msg
        or "no suitable formats" in msg
        or "no video formats found" in msg
    )


def _is_ffmpeg_merge_error(exc: BaseException) -> bool:
    msg = (str(exc) or "").lower()
    return "ffmpeg" in msg and (
        "not found" in msg or "not installed" in msg or "merge" in msg or "postprocess" in msg
    )


def _is_retryable_download_error(exc: BaseException) -> bool:
    if isinstance(exc, Hasyim56CancelledError):
        return False
    classified = classify_ytdlp_exception_hasyim56(exc, stage="DOWNLOADING")
    return classified.code in ("TIMEOUT", "NETWORK_ERROR", "RATE_LIMITED")


def _sleep_cancellable(job_id: str, delay_sec: float) -> bool:
    """Sleep in short slices so cancellation interrupts retry backoff promptly."""
    deadline = time.monotonic() + max(0.0, float(delay_sec))
    while True:
        if is_cancelled_hasyim56(job_id):
            return False
        remaining = deadline - time.monotonic()
        if remaining <= 0.0:
            return True
        time.sleep(min(0.1, remaining))


def _cleanup_files_safe(*paths: Optional[str]) -> None:
    for p in paths:
        if not p:
            continue
        try:
            if os.path.isfile(p):
                os.remove(p)
        except OSError:
            pass


def _matches_job_prefix(candidate_path: str, base_prefix: str) -> bool:
    return (
        candidate_path == base_prefix
        or candidate_path.startswith(base_prefix + ".")
        or candidate_path.startswith(base_prefix + "_")
    )


def _cleanup_prefix_temp_files(base_prefix: str) -> None:
    if not base_prefix:
        return
    for candidate in glob.glob(base_prefix + "*"):
        if os.path.isfile(candidate) and _matches_job_prefix(candidate, base_prefix):
            try:
                os.remove(candidate)
            except OSError:
                pass
    try:
        parent_dir = os.path.dirname(base_prefix)
        tmp_dir = os.path.join(parent_dir, ".tmp")
        if os.path.isdir(tmp_dir) and not os.listdir(tmp_dir):
            os.rmdir(tmp_dir)
    except OSError:
        pass


def _validate_downloaded_file(file_path: str) -> int:
    if not file_path or not os.path.isfile(file_path):
        raise Hasyim56EngineError(
            "OUTPUT_MISSING",
            "Download completed without producing a readable output file.",
            retryable=True,
            stage="FINALIZING",
        )
    file_size = os.path.getsize(file_path)
    if file_size <= 0:
        try:
            os.remove(file_path)
        except OSError:
            pass
        raise Hasyim56EngineError(
            "OUTPUT_INVALID",
            "Downloaded media file is empty (0 bytes).",
            retryable=True,
            stage="FINALIZING",
        )
    with open(file_path, "rb") as fh:
        head = fh.read(64).lstrip().lower()
    if head.startswith(b"<!doctype html") or head.startswith(b"<html"):
        try:
            os.remove(file_path)
        except OSError:
            pass
        raise Hasyim56EngineError(
            "OUTPUT_INVALID",
            "Media CDN returned an HTML response instead of a valid media file.",
            retryable=True,
            stage="FINALIZING",
        )
    return file_size


def inspect_media_hasyim56(
    url: str,
    work_dir: str = "",
    ffmpeg_location: Optional[str] = None,
    native_muxer_available: bool = False,
    job_id: str = "",
    timeout_sec: Optional[float] = None,
    prefer_ipv4: Optional[bool] = None,
) -> str:
    """Extract metadata only (no download, no auth/DRM bypass) via embedded yt-dlp."""
    started_at = time.monotonic()
    try:
        platform, normalized_url, post_id, media_type = validate_media_url_hasyim56(url)
        is_youtube = platform == "youtube"
        is_tiktok = platform == "tiktok"
        is_facebook = platform == "facebook"
        ensure_ssl_cert_env()
        try:
            import yt_dlp  # type: ignore
        except Exception as exc:
            raise Hasyim56EngineError(
                "YTDLP_UNAVAILABLE",
                f"yt-dlp Python module is not available: {exc}",
                retryable=False,
                stage="INSPECTING",
            ) from exc

        resolved_work = os.path.realpath(work_dir) if work_dir else tempfile.gettempdir()
        os.makedirs(resolved_work, exist_ok=True)
        budget_sec = max(
            5.0,
            float(HASYIM56_INSPECT_TOTAL_DEADLINE_SEC if timeout_sec is None else timeout_sec),
        )
        deadline = started_at + budget_sec
        per_socket_timeout = max(4, min(12, int(round(budget_sec * 0.45))))
        cfg = Hasyim56RuntimeConfig(
            work_dir=resolved_work,
            ffmpeg_location=ffmpeg_location,
            socket_timeout_sec=per_socket_timeout,
        )
        has_ffmpeg = bool(ffmpeg_location and os.path.isfile(ffmpeg_location))

        raw_info = None
        used_ydl = None
        attempts_plan: List[bool] = [False, True] if prefer_ipv4 is False else [True, False]
        last_exc: Optional[BaseException] = None
        max_transient_retries = HASYIM56_INSPECT_MAX_RETRIES
        used_force_ipv4: bool = attempts_plan[0]
        network_attempts: List[Dict[str, Any]] = []

        def _extract_with_opts(opts: Dict[str, Any]) -> Tuple[Dict[str, Any], Any, List[Dict[str, Any]]]:
            with yt_dlp.YoutubeDL(opts) as ydl:
                extracted = ydl.extract_info(normalized_url, download=False)
                if not isinstance(extracted, dict):
                    raise Hasyim56EngineError(
                        "MEDIA_UNAVAILABLE",
                        "No extractable media metadata returned.",
                        retryable=False,
                        stage="INSPECTING",
                        error_category="MEDIA_UNAVAILABLE",
                    )
                _cache_extracted_info(normalized_url, extracted)
                unwrapped = _unwrap_primary_entry(extracted)
                remaining_for_probe = max(0.0, deadline - time.monotonic() - 1.5)
                if is_tiktok:
                    _, fmts = inspect_tiktok_formats_hasyim56(
                        unwrapped,
                        has_ffmpeg=has_ffmpeg,
                        native_muxer_available=bool(native_muxer_available),
                    )
                elif is_facebook:
                    _, fmts = inspect_facebook_formats_hasyim56(
                        unwrapped,
                        has_ffmpeg=has_ffmpeg,
                        native_muxer_available=bool(native_muxer_available),
                    )
                else:
                    fmts = _normalize_formats(
                        unwrapped,
                        media_type,
                        ydl=ydl,
                        has_ffmpeg=has_ffmpeg,
                        native_muxer_available=bool(native_muxer_available),
                        probe_deadline_sec=remaining_for_probe,
                    )
                return extracted, ydl, fmts

        idx = 0
        transient_retries_used = 0
        while idx < len(attempts_plan):
            if is_cancelled_hasyim56(job_id):
                raise Hasyim56CancelledError("Media inspection cancelled by user.")
            remaining_sec = deadline - time.monotonic()
            if remaining_sec <= 0.5:
                raise Hasyim56EngineError(
                    "TIMEOUT",
                    f"Embedded media inspection timed out after {int(round(budget_sec))}s.",
                    retryable=True,
                    stage="INSPECTING",
                    error_category="CONNECTION_TIMEOUT",
                )

            force_ipv4 = attempts_plan[idx]
            used_force_ipv4 = force_ipv4
            attempt_started_at = time.monotonic()
            attempt_started_iso = datetime.now(timezone.utc).isoformat().replace("+00:00", "Z")
            safe_host = _extract_safe_host(normalized_url)
            opts = build_ydl_options_hasyim56(
                config=cfg,
                extract_only=True,
                force_ipv4=force_ipv4,
                platform=platform,
            )
            # Keep yt-dlp's internal retries minimal during inspection so outer deadline + jitter owns retries.
            # When an alternate address-family attempt remains, reserve time so a stalled primary route cannot
            # consume the entire inspection deadline before dual-stack/IPv6 fallback runs.
            base_socket_to = int(opts.get("socket_timeout") or 12)
            has_fallback_attempt = (idx + 1) < len(attempts_plan)
            if has_fallback_attempt and remaining_sec > 8.0:
                bounded_socket_to = min(base_socket_to, 8, max(4, int(remaining_sec * 0.35)))
            else:
                bounded_socket_to = min(base_socket_to, int(remaining_sec * 0.85) if remaining_sec > 5.0 else int(remaining_sec))
            opts["socket_timeout"] = max(4, bounded_socket_to)
            opts["retries"] = 0
            opts["extractor_retries"] = 0
            opts["fragment_retries"] = 0
            opts["logger"] = Hasyim56YdlLogger()
            try:
                raw_info, used_ydl, formats = _extract_with_opts(opts)
                network_attempts.append(
                    {
                        "startedAt": attempt_started_iso,
                        "host": safe_host,
                        "forceIpv4": force_ipv4,
                        "retryCount": transient_retries_used,
                        "ok": True,
                        "elapsedMs": int(round((time.monotonic() - attempt_started_at) * 1000)),
                    }
                )
                break
            except Exception as exc:
                last_exc = exc
                attempt_elapsed_ms = int(round((time.monotonic() - attempt_started_at) * 1000))
                attempt_classified = classify_ytdlp_exception_hasyim56(exc, stage="INSPECTING")
                network_attempts.append(
                    {
                        "startedAt": attempt_started_iso,
                        "host": safe_host,
                        "forceIpv4": force_ipv4,
                        "retryCount": transient_retries_used,
                        "ok": False,
                        "exceptionType": exc.__class__.__name__,
                        "errorCategory": attempt_classified.error_category,
                        "httpStatus": attempt_classified.http_status,
                        "elapsedMs": attempt_elapsed_ms,
                    }
                )
                if is_cancelled_hasyim56(job_id):
                    raise Hasyim56CancelledError("Media inspection cancelled by user.") from exc
                if force_ipv4 and _should_fallback_from_ipv4(exc):
                    # Try dual-stack/IPv6 immediately if IPv4 is unavailable or timed out on connect.
                    if _is_ipv4_unavailable_error(exc):
                        idx += 1
                        continue
                    remaining_after = deadline - time.monotonic()
                    if remaining_after >= 3.0:
                        idx += 1
                        continue
                if _is_format_not_available_error(exc):
                    probe_opts = dict(opts)
                    probe_opts.pop("format", None)
                    probe_opts["ignore_no_formats_error"] = True
                    with yt_dlp.YoutubeDL(probe_opts) as probe_ydl:
                        raw_info = probe_ydl.extract_info(normalized_url, download=False)
                        used_ydl = probe_ydl
                        if not isinstance(raw_info, dict):
                            raise Hasyim56EngineError(
                                "FORMAT_UNAVAILABLE",
                                f"Requested format is not available and no metadata was returned: {exc}",
                                retryable=False,
                                stage="INSPECTING",
                            ) from exc
                        info = _unwrap_primary_entry(raw_info)
                        available_raw = [f for f in (info.get("formats") or []) if isinstance(f, dict)]
                        prog, v_only, a_only = classify_available_formats_hasyim56(available_raw)
                        if not prog and not v_only and not a_only:
                            raise Hasyim56EngineError(
                                "FORMAT_UNAVAILABLE",
                                f"No playable formats are available for this media. {exc}",
                                retryable=False,
                                stage="INSPECTING",
                            ) from exc
                        _cache_extracted_info(normalized_url, raw_info)
                        remaining_for_probe = max(0.0, deadline - time.monotonic() - 1.5)
                        if is_tiktok:
                            _, formats = inspect_tiktok_formats_hasyim56(
                                info,
                                has_ffmpeg=has_ffmpeg,
                                native_muxer_available=bool(native_muxer_available),
                            )
                        elif is_facebook:
                            _, formats = inspect_facebook_formats_hasyim56(
                                info,
                                has_ffmpeg=has_ffmpeg,
                                native_muxer_available=bool(native_muxer_available),
                            )
                        else:
                            formats = _normalize_formats(
                                info,
                                media_type,
                                ydl=used_ydl,
                                has_ffmpeg=has_ffmpeg,
                                native_muxer_available=bool(native_muxer_available),
                                probe_deadline_sec=remaining_for_probe,
                            )
                    break

                classified = classify_ytdlp_exception_hasyim56(exc, stage="INSPECTING")
                can_retry = (
                    classified.retryable
                    and classified.error_category not in ("RATE_LIMITED", "SSL_ERROR", "AUTH_REQUIRED", "MEDIA_UNAVAILABLE", "NO_VIDEO_MEDIA", "FORMAT_UNAVAILABLE")
                    and transient_retries_used < max_transient_retries
                )
                if can_retry:
                    delay = compute_retry_backoff_sec_hasyim56(
                        transient_retries_used + 1,
                        jitter=True,
                        retry_after_sec=classified.retry_after_sec,
                        max_delay_sec=2.0,
                    )
                    if time.monotonic() + delay < deadline - 4.0:
                        transient_retries_used += 1
                        if not _sleep_cancellable(job_id, delay):
                            raise Hasyim56CancelledError("Media inspection cancelled by user.") from exc
                        idx += 1 if idx + 1 < len(attempts_plan) else 0
                        continue
                raise

        if not isinstance(raw_info, dict):
            raise last_exc or Hasyim56EngineError(
                "TIMEOUT",
                f"Embedded media inspection timed out after {int(round(budget_sec))}s.",
                retryable=True,
                stage="INSPECTING",
                error_category="CONNECTION_TIMEOUT",
            )
        info = _unwrap_primary_entry(raw_info)
        resolved_post_id = str(info.get("id") or post_id) if (is_tiktok or is_facebook) else post_id
        default_handle = (
            "tiktok_creator"
            if is_tiktok
            else (
                "facebook_creator"
                if is_facebook
                else ("youtube_creator" if is_youtube else "instagram_creator")
            )
        )
        default_name = (
            "TikTok Creator"
            if is_tiktok
            else (
                "Facebook Creator"
                if is_facebook
                else ("YouTube Creator" if is_youtube else "Instagram Creator")
            )
        )
        author_handle = str(
            (info.get("uploader_id") or info.get("uploader") or info.get("channel") or default_handle)
            if (is_tiktok or is_facebook)
            else (info.get("channel") or info.get("uploader_id") or default_handle)
        )
        if not author_handle.startswith("@"):
            author_handle = "@" + author_handle.lstrip("@")
        author_name = str(info.get("uploader") or info.get("creator") or info.get("channel") or default_name)
        tik_tok_meta: Optional[Dict[str, Any]] = None
        tik_tok_raw_formats: Optional[List[Dict[str, Any]]] = None
        facebook_meta: Optional[Dict[str, Any]] = None
        facebook_raw_formats: Optional[List[Dict[str, Any]]] = None
        if is_tiktok:
            caption = str(info.get("description") or info.get("title") or f"TikTok video ({resolved_post_id})")
            embed_url = f"https://www.tiktok.com/embed/v2/{resolved_post_id}"
            target_folder: Optional[str] = TIKTOK_FOLDER_NAME
            tik_tok_meta = build_tiktok_inspection_metadata_hasyim56(
                info=info,
                raw_info=raw_info,
                original_url=url,
                normalized_url=normalized_url,
                fallback_video_id=resolved_post_id,
            )
            tik_tok_raw_formats, _ = inspect_tiktok_formats_hasyim56(
                info=info,
                has_ffmpeg=has_ffmpeg,
                native_muxer_available=bool(native_muxer_available),
            )
        elif is_facebook:
            caption = str(info.get("title") or info.get("description") or f"Facebook video ({resolved_post_id})")
            embed_url = f"https://www.facebook.com/plugins/video.php?href={normalized_url}"
            target_folder = FACEBOOK_FOLDER_NAME
            facebook_raw_formats, _ = inspect_facebook_formats_hasyim56(
                info=info,
                has_ffmpeg=has_ffmpeg,
                native_muxer_available=bool(native_muxer_available),
            )
            facebook_meta = build_facebook_inspection_metadata_hasyim56(
                info=info,
                raw_info=raw_info,
                original_url=url,
                normalized_url=normalized_url,
                fallback_video_id=resolved_post_id,
                detailed_formats=facebook_raw_formats,
            )
        elif is_youtube:
            caption = str(info.get("title") or info.get("description") or f"YouTube video ({post_id})")
            embed_url = f"https://www.youtube.com/embed/{post_id}"
            target_folder = YOUTUBE_FOLDER_NAME
        else:
            caption = str(info.get("description") or info.get("title") or f"Instagram {media_type.lower()} ({post_id})")
            canon_segment = "reel" if media_type == "REEL" else ("tv" if media_type == "VIDEO" else "p")
            embed_url = f"https://www.instagram.com/{canon_segment}/{post_id}/embed/"
            target_folder = None
        best_thumb = _extract_best_thumbnail_hasyim56(info, raw_info)
        max_audio_kbps = max(
            [int(f.get("bitrateKbps") or 0) for f in formats if f.get("isAudioOnly")] or [0]
        )

        ts = info.get("timestamp")
        if isinstance(ts, (int, float)) and ts > 0:
            published_at = datetime.fromtimestamp(float(ts), tz=timezone.utc).isoformat().replace("+00:00", "Z")
        else:
            published_at = ""

        available_raw_for_tracks = [f for f in (info.get("formats") or []) if isinstance(f, dict)]
        audio_tracks = extract_audio_tracks_hasyim56(available_raw_for_tracks)

        elapsed_ms = int(round((time.monotonic() - started_at) * 1000))
        response_payload: Dict[str, Any] = {
            "ok": True,
            "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
            "engineId": HASYIM56_ENGINE_ID,
            "platform": platform.upper(),
            "targetFolder": target_folder,
            "postId": resolved_post_id,
            "normalizedUrl": normalized_url,
            "embedUrl": embed_url,
            "mediaType": media_type,
            "authorHandle": author_handle,
            "authorName": author_name,
            "caption": caption,
            "thumbnailUrl": best_thumb,
            "durationSec": _safe_float(info.get("duration")) if (_safe_float(info.get("duration")) or -1) >= 0 else None,
            "publishedAt": published_at,
            "sourceMode": "embedded_ytdlp_chaquopy",
            "requiresAuth": False,
            "availableMaxAudioKbps": max_audio_kbps,
            "elapsedMs": elapsed_ms,
            "forceIpv4": used_force_ipv4,
            "networkAttempts": network_attempts,
            "formats": formats,
            "audioTracks": audio_tracks,
        }
        if is_tiktok and tik_tok_meta is not None:
            response_payload["tikTokMetadata"] = tik_tok_meta
            response_payload["rawFormats"] = tik_tok_raw_formats or []
            response_payload["qualityOptions"] = formats
        if is_facebook and facebook_meta is not None:
            response_payload["facebookMetadata"] = facebook_meta
            response_payload["rawFormats"] = facebook_raw_formats or []
            response_payload["qualityOptions"] = formats
        return json.dumps(response_payload, ensure_ascii=False)
    except BaseException as exc:
        if "platform" in locals() and platform == "tiktok":
            classified = classify_tiktok_exception_hasyim56(exc, stage="INSPECTING")
            classified.message = redact_tiktok_sensitive_text_hasyim56(classified.message)
        elif "platform" in locals() and platform == "facebook":
            classified = classify_facebook_exception_hasyim56(exc, stage="INSPECTING")
            classified.message = redact_facebook_sensitive_text_hasyim56(classified.message)
        else:
            classified = classify_ytdlp_exception_hasyim56(exc, stage="INSPECTING")
            classified.message = redact_sensitive_text_hasyim56(classified.message)
        err_payload = classified.to_dict()
        err_payload["elapsedMs"] = int(round((time.monotonic() - started_at) * 1000))
        if "used_force_ipv4" in locals():
            err_payload["forceIpv4"] = used_force_ipv4
        if "network_attempts" in locals() and network_attempts:
            err_payload["networkAttempts"] = network_attempts
        return json.dumps(err_payload, ensure_ascii=False)
    finally:
        if job_id:
            clear_cancel_hasyim56(job_id)


def start_download_hasyim56(
    job_id: str,
    url: str,
    work_dir: str,
    format_id: str = "hd_1080p",
    ffmpeg_location: Optional[str] = None,
    progress_callback: Optional[Callable[[str], None]] = None,
    native_muxer_available: bool = False,
    audio_format_id: Optional[str] = None,
) -> str:
    """Execute embedded yt-dlp download in local app sandbox with progress & cancellation."""
    clear_cancel_hasyim56(job_id)

    def emit(payload: Dict[str, Any]) -> None:
        if not progress_callback:
            return
        serialized = json.dumps(payload, ensure_ascii=False)
        if hasattr(progress_callback, "onProgress"):
            progress_callback.onProgress(serialized)
        elif callable(progress_callback):
            progress_callback(serialized)

    try:
        if not job_id or not job_id.strip():
            raise Hasyim56EngineError("INVALID_ARGUMENT", "jobId is required.", retryable=False, stage="VALIDATING")

        emit(
            {
                "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
                "jobId": job_id,
                "stage": "INITIALIZING",
                "progress": 2,
                "message": "Initializing yt-dlp execution environment",
            }
        )

        platform, normalized_url, post_id, media_type = validate_media_url_hasyim56(url)
        is_youtube = platform == "youtube"
        is_tiktok = platform == "tiktok"
        is_facebook = platform == "facebook"
        emit(
            {
                "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
                "jobId": job_id,
                "stage": "VALIDATING",
                "progress": 5,
                "message": "Validating URL and storage path",
            }
        )
        ensure_ssl_cert_env()
        if is_cancelled_hasyim56(job_id):
            raise Hasyim56CancelledError()

        try:
            import yt_dlp  # type: ignore
        except Exception as exc:
            raise Hasyim56EngineError(
                "YTDLP_UNAVAILABLE",
                f"yt-dlp Python module is not available: {exc}",
                retryable=False,
                stage="INITIALIZING",
            ) from exc

        ext = "m4a" if is_audio_format_id(format_id) else "mp4"
        file_prefix = (
            "hasyim56_tiktok"
            if is_tiktok
            else (
                "hasyim56_facebook"
                if is_facebook
                else ("hasyim56_youtube" if is_youtube else "hasyim56_instaflow")
            )
        )
        target_folder: Optional[str] = (
            TIKTOK_FOLDER_NAME
            if is_tiktok
            else (
                FACEBOOK_FOLDER_NAME
                if is_facebook
                else (YOUTUBE_FOLDER_NAME if is_youtube else None)
            )
        )
        target_name = f"{file_prefix}_{post_id}_{job_id}.{ext}"
        output_path = safe_output_path_hasyim56(work_dir, target_name)

        cfg = Hasyim56RuntimeConfig(
            work_dir=work_dir,
            ffmpeg_location=ffmpeg_location,
        )

        emit(
            {
                "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
                "jobId": job_id,
                "stage": "EXTRACTING",
                "progress": 12,
                "message": "Resolving public media stream metadata with yt-dlp",
            }
        )

        selected_audio_id: Optional[str] = None
        if audio_format_id is not None and str(audio_format_id).strip():
            selected_audio_id = sanitize_audio_format_id_hasyim56(audio_format_id)
            if not selected_audio_id:
                raise Hasyim56EngineError(
                    "INVALID_AUDIO_TRACK",
                    f"Invalid audio track identifier: '{audio_format_id}'.",
                    retryable=False,
                    stage="VALIDATING",
                )

        raw_info = None
        prepared = ""
        resolved_format_selector: Optional[str] = None
        cached_info = _get_cached_extracted_info(normalized_url)
        has_ffmpeg = bool(ffmpeg_location and os.path.isfile(ffmpeg_location))

        can_native_mux = bool(native_muxer_available) and not has_ffmpeg and not is_audio_format_id(format_id)
        separate_pair_result: Optional[Dict[str, Any]] = None

        if selected_audio_id:
            if isinstance(cached_info, dict) and cached_info.get("formats"):
                unwrapped_for_check = _unwrap_primary_entry(cached_info)
                check_raw = [f for f in (unwrapped_for_check.get("formats") or []) if isinstance(f, dict)]
                if check_raw and find_audio_track_by_id_hasyim56(check_raw, selected_audio_id) is None:
                    raise Hasyim56EngineError(
                        "AUDIO_TRACK_UNAVAILABLE",
                        f"Selected audio track '{selected_audio_id}' is not available for this media.",
                        retryable=False,
                        stage="VALIDATING",
                    )
                if not is_youtube and not is_audio_format_id(format_id) and check_raw:
                    c_prog_chk, _, c_aud_chk = classify_available_formats_hasyim56(check_raw)
                    manual_raw_id = format_id[4:].strip() if format_id.lower().startswith("fmt:") else ""
                    manual_fmt = next(
                        (f for f in check_raw if str(f.get("format_id") or "").strip() == manual_raw_id),
                        None,
                    ) if manual_raw_id else None
                    manual_has_audio = bool(
                        manual_fmt is not None
                        and str(manual_fmt.get("acodec") or "").strip().lower() not in ("", "none")
                    )
                    if manual_has_audio or (c_prog_chk and len(c_aud_chk) <= 1):
                        selected_audio_id = None
            if selected_audio_id and not is_audio_format_id(format_id) and not has_ffmpeg and not can_native_mux:
                raise Hasyim56EngineError(
                    "FFMPEG_UNAVAILABLE",
                    "Merging a manually selected audio track with video requires FFmpeg or the native stream muxer.",
                    retryable=False,
                    stage="VALIDATING",
                )

        def _resolve_stream_output_file(prepared_path: str, stream_prefix: str) -> str:
            if prepared_path and os.path.isfile(prepared_path) and not prepared_path.endswith((".part", ".ytdl", ".tmp", ".aria2")):
                return prepared_path
            matches = [
                p for p in glob.glob(stream_prefix + "*")
                if os.path.isfile(p)
                and _matches_job_prefix(p, stream_prefix)
                and not p.endswith((".part", ".ytdl", ".tmp", ".aria2"))
            ]
            if matches:
                matches.sort(key=lambda p: os.path.getsize(p), reverse=True)
                return matches[0]
            return prepared_path

        def _download_single_stream(
            stream_kind: str,
            selectors: List[str],
            base_opts: Dict[str, Any],
            probe_info: Optional[Dict[str, Any]],
            pct_start: int,
            pct_end: int,
        ) -> Tuple[Dict[str, Any], str, str]:
            stream_stem = f"{file_prefix}_{post_id}_{job_id}_{stream_kind}"
            stream_prefix = safe_output_path_hasyim56(work_dir, stream_stem)
            stream_outtmpl = f"{stream_prefix}.%(ext)s"
            last_exc: Optional[BaseException] = None
            high_water_pct = pct_start

            def _map_progress(data: Dict[str, Any]) -> None:
                nonlocal high_water_pct
                raw_pct = int(data.get("progress") or 0)
                mapped = pct_start + int((max(0, min(95, raw_pct)) * (pct_end - pct_start)) / 95)
                clamped = min(pct_end, max(pct_start, mapped))
                if clamped >= high_water_pct:
                    high_water_pct = clamped
                else:
                    clamped = high_water_pct
                forwarded = dict(data)
                forwarded["stage"] = "DOWNLOADING"
                forwarded["progress"] = clamped
                forwarded["message"] = (
                    "Downloading video stream" if stream_kind == "video" else "Downloading audio stream"
                )
                emit(forwarded)

            for selector in selectors:
                if is_cancelled_hasyim56(job_id):
                    _cleanup_prefix_temp_files(stream_prefix)
                    raise Hasyim56CancelledError()
                stream_opts = dict(base_opts)
                stream_opts["format"] = selector
                stream_opts["outtmpl"] = stream_outtmpl
                stream_opts.pop("merge_output_format", None)
                stream_opts.pop("postprocessors", None)
                stream_opts["progress_hooks"] = [
                    make_progress_hook_hasyim56(job_id=job_id, on_progress=_map_progress)
                ]
                format_missing = False
                for attempt in range(HASYIM56_ENGINE_RESUME_RETRIES + 1):
                    if is_cancelled_hasyim56(job_id):
                        _cleanup_prefix_temp_files(stream_prefix)
                        raise Hasyim56CancelledError()
                    if attempt > 0:
                        emit(
                            {
                                "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
                                "jobId": job_id,
                                "stage": "DOWNLOADING",
                                "progress": high_water_pct,
                                "message": (
                                    f"Resuming {stream_kind} stream download "
                                    f"(attempt {attempt + 1}/{HASYIM56_ENGINE_RESUME_RETRIES + 1})"
                                ),
                            }
                        )
                    try:
                        with yt_dlp.YoutubeDL(stream_opts) as s_ydl:
                            s_info = None
                            use_cached = (
                                attempt == 0
                                and isinstance(probe_info, dict)
                                and probe_info.get("formats")
                                and hasattr(s_ydl, "process_ie_result")
                            )
                            if use_cached:
                                try:
                                    s_info = s_ydl.process_ie_result(copy.deepcopy(probe_info), download=True)
                                except BaseException as s_cache_exc:
                                    if is_cancelled_hasyim56(job_id) or isinstance(s_cache_exc, Hasyim56CancelledError):
                                        raise
                                    if _is_format_not_available_error(s_cache_exc):
                                        last_exc = s_cache_exc
                                        format_missing = True
                                        break
                                    s_info = s_ydl.extract_info(normalized_url, download=True)
                            else:
                                s_info = s_ydl.extract_info(normalized_url, download=True)
                            if is_cancelled_hasyim56(job_id):
                                raise Hasyim56CancelledError()
                            if isinstance(s_info, dict):
                                s_unwrapped = _unwrap_primary_entry(s_info)
                                s_prepared = s_ydl.prepare_filename(s_unwrapped)
                                s_path = _resolve_stream_output_file(s_prepared, stream_prefix)
                                _validate_downloaded_file(s_path)
                                return s_info, s_path, selector
                            break
                    except BaseException as s_exc:
                        if is_cancelled_hasyim56(job_id) or isinstance(s_exc, Hasyim56CancelledError):
                            _cleanup_prefix_temp_files(stream_prefix)
                            raise
                        if _is_format_not_available_error(s_exc):
                            _cleanup_prefix_temp_files(stream_prefix)
                            last_exc = s_exc
                            format_missing = True
                            break
                        if attempt < HASYIM56_ENGINE_RESUME_RETRIES and _is_retryable_download_error(s_exc):
                            last_exc = s_exc
                            s_classified = classify_ytdlp_exception_hasyim56(s_exc, stage="DOWNLOADING")
                            delay_sec = compute_retry_backoff_sec_hasyim56(
                                attempt + 1,
                                jitter=True,
                                retry_after_sec=s_classified.retry_after_sec,
                            )
                            emit(
                                {
                                    "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
                                    "jobId": job_id,
                                    "stage": "DOWNLOADING",
                                    "progress": high_water_pct,
                                    "message": (
                                        f"Connection interrupted on {stream_kind} stream; "
                                        f"retrying in {delay_sec:.1f}s"
                                    ),
                                }
                            )
                            if not _sleep_cancellable(job_id, delay_sec):
                                _cleanup_prefix_temp_files(stream_prefix)
                                raise Hasyim56CancelledError()
                            continue
                        _cleanup_prefix_temp_files(stream_prefix)
                        raise
                if format_missing:
                    continue

            _cleanup_prefix_temp_files(stream_prefix)
            raise Hasyim56EngineError(
                "FORMAT_UNAVAILABLE",
                f"Unable to download {stream_kind} stream for native muxing. {last_exc or ''}".strip(),
                retryable=False,
                stage="EXTRACTING",
            ) from last_exc

        def _download_separate_streams_for_native_mux(
            base_opts: Dict[str, Any],
            probe_info: Optional[Dict[str, Any]],
            available_raw: List[Dict[str, Any]],
            existing_video_info: Optional[Dict[str, Any]] = None,
            existing_video_path: Optional[str] = None,
        ) -> Dict[str, Any]:
            pair = pick_separate_stream_pair_hasyim56(
                available_raw,
                format_id=format_id,
                platform=platform,
                audio_format_id=selected_audio_id,
            )
            if not pair:
                if selected_audio_id:
                    raise Hasyim56EngineError(
                        "AUDIO_TRACK_UNAVAILABLE",
                        f"Selected audio track '{selected_audio_id}' is not available for native muxing.",
                        retryable=False,
                        stage="EXTRACTING",
                    )
                summary = summarize_available_formats_hasyim56(available_raw)
                raise Hasyim56EngineError(
                    "FORMAT_UNAVAILABLE",
                    f"Separate video and audio streams could not be resolved for muxing ({summary}).",
                    retryable=False,
                    stage="EXTRACTING",
                )
            picked_v, picked_a = pair
            video_selectors: List[str] = []
            if picked_v.get("format_id"):
                video_selectors.append(str(picked_v["format_id"]))
            video_selectors.append(
                "bestvideo[vcodec^=avc1][ext=mp4]/bestvideo[vcodec^=h264][ext=mp4]/bestvideo[ext=mp4]/bestvideo"
            )
            audio_selectors: List[str] = []
            if selected_audio_id:
                # Strictly download ONLY the user-selected audio track; never fall back to another track.
                audio_selectors.append(selected_audio_id)
            else:
                if picked_a.get("format_id"):
                    audio_selectors.append(str(picked_a["format_id"]))
                audio_selectors.append("bestaudio[ext=m4a]/bestaudio")

            video_path: Optional[str] = existing_video_path
            audio_path: Optional[str] = None
            try:
                if existing_video_info is not None and existing_video_path and os.path.isfile(existing_video_path):
                    v_info = existing_video_info
                    v_path = existing_video_path
                    v_sel = str(picked_v.get("format_id") or "video")
                else:
                    emit(
                        {
                            "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
                            "jobId": job_id,
                            "stage": "DOWNLOADING",
                            "progress": 18,
                            "message": "Downloading separate video stream for native merge",
                        }
                    )
                    v_info, v_path, v_sel = _download_single_stream(
                        "video", video_selectors, base_opts, probe_info, 18, 55
                    )
                    video_path = v_path

                emit(
                    {
                        "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
                        "jobId": job_id,
                        "stage": "DOWNLOADING",
                        "progress": 56,
                        "message": "Downloading separate audio stream for native merge",
                    }
                )
                _, a_path, a_sel = _download_single_stream(
                    "audio", audio_selectors, base_opts, probe_info, 56, 88
                )
                audio_path = a_path

                v_size = os.path.getsize(v_path)
                a_size = os.path.getsize(a_path)
                info_unwrapped = _unwrap_primary_entry(v_info)
                fallback_handle = (
                    "@tiktok_creator"
                    if is_tiktok
                    else (
                        "@facebook_creator"
                        if is_facebook
                        else ("@youtube_creator" if is_youtube else "@instagram_creator")
                    )
                )
                raw_handle = str(
                    (info_unwrapped.get("uploader_id") or info_unwrapped.get("uploader") or info_unwrapped.get("channel") or fallback_handle)
                    if (is_tiktok or is_facebook)
                    else (info_unwrapped.get("channel") or info_unwrapped.get("uploader_id") or fallback_handle)
                )
                if not raw_handle.startswith("@"):
                    raw_handle = "@" + raw_handle.lstrip("@")

                emit(
                    {
                        "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
                        "jobId": job_id,
                        "stage": "MERGING",
                        "progress": 89,
                        "bytesDownloaded": v_size + a_size,
                        "totalBytes": v_size + a_size,
                        "message": "Preparing to merge separate video and audio streams",
                    }
                )

                merged_target_path = safe_output_path_hasyim56(work_dir, f"{file_prefix}_{post_id}_{job_id}.mp4")
                real_merged = os.path.realpath(merged_target_path)
                if os.path.realpath(v_path) == real_merged or os.path.realpath(a_path) == real_merged:
                    merged_target_path = safe_output_path_hasyim56(work_dir, f"{file_prefix}_{post_id}_{job_id}_merged.mp4")
                ok_track, verified_track, mismatch_reason = verify_selected_audio_track_hasyim56(
                    selected_audio_id,
                    probe_info or {"formats": available_raw},
                    actual_audio_format_id=a_sel,
                )
                if not ok_track:
                    raise Hasyim56EngineError(
                        "AUDIO_TRACK_MISMATCH",
                        mismatch_reason or "Downloaded audio track did not match the selected track.",
                        retryable=False,
                        stage="FINALIZING",
                    )

                mux_result: Dict[str, Any] = {
                    "ok": True,
                    "requiresMux": True,
                    "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
                    "engineId": HASYIM56_ENGINE_ID,
                    "platform": platform.upper(),
                    "targetFolder": target_folder,
                    "jobId": job_id,
                    "postId": post_id,
                    "mediaType": media_type,
                    "formatId": format_id,
                    "container": "mp4",
                    "filePath": merged_target_path,
                    "fileName": os.path.basename(merged_target_path),
                    "videoFilePath": v_path,
                    "audioFilePath": a_path,
                    "videoFormatId": v_sel,
                    "audioFormatId": a_sel,
                    "videoCodec": str(picked_v.get("vcodec") or ""),
                    "audioCodec": str(picked_a.get("acodec") or ""),
                    "sizeBytes": v_size + a_size,
                    "title": str(info_unwrapped.get("title") or post_id),
                    "authorHandle": raw_handle,
                    "resolvedFormatSelector": f"{v_sel}+{a_sel}",
                }
                if selected_audio_id:
                    mux_result["selectedAudioTrackId"] = selected_audio_id
                    if verified_track is not None:
                        mux_result["verifiedAudioTrack"] = verified_track
                return mux_result
            except BaseException:
                _cleanup_files_safe(video_path, audio_path)
                _cleanup_prefix_temp_files(safe_output_path_hasyim56(work_dir, f"{file_prefix}_{post_id}_{job_id}_video"))
                _cleanup_prefix_temp_files(safe_output_path_hasyim56(work_dir, f"{file_prefix}_{post_id}_{job_id}_audio"))
                raise

        def _attempt_adaptive_format_fallback(
            base_opts: Dict[str, Any],
            seed_info: Optional[Dict[str, Any]],
            original_exc: BaseException,
        ) -> Tuple[Optional[Dict[str, Any]], str, str, Optional[Dict[str, Any]]]:
            def _fetch_fresh_probe() -> Optional[Dict[str, Any]]:
                probe_opts = build_ydl_options_hasyim56(
                    config=cfg,
                    format_id=format_id,
                    extract_only=True,
                    force_ipv4=bool(base_opts.get("source_address")),
                    platform=platform,
                )
                probe_opts.pop("format", None)
                probe_opts["ignore_no_formats_error"] = True
                probe_opts["logger"] = Hasyim56YdlLogger()
                with yt_dlp.YoutubeDL(probe_opts) as probe_ydl:
                    fetched = probe_ydl.extract_info(normalized_url, download=False)
                    return fetched if isinstance(fetched, dict) else None

            probe_info = seed_info
            used_fresh_probe = False
            if not isinstance(probe_info, dict) or not probe_info.get("formats"):
                probe_info = _fetch_fresh_probe()
                used_fresh_probe = True

            unwrapped_probe = _unwrap_primary_entry(probe_info) if isinstance(probe_info, dict) else {}
            available_raw = [f for f in (unwrapped_probe.get("formats") or []) if isinstance(f, dict)]
            candidates, blocking_code = select_adaptive_format_candidates_hasyim56(
                available_raw,
                format_id=format_id,
                has_ffmpeg=has_ffmpeg,
                platform=platform,
                native_muxer_available=can_native_mux,
                audio_format_id=selected_audio_id,
            )

            # Avoid failing based on a potentially stale cached format snapshot.
            if (blocking_code in ("FFMPEG_UNAVAILABLE", "FORMAT_UNAVAILABLE", "AUDIO_TRACK_UNAVAILABLE") or (not candidates and blocking_code != "NATIVE_MUX_REQUIRED")) and not used_fresh_probe:
                fresh = _fetch_fresh_probe()
                if isinstance(fresh, dict):
                    probe_info = fresh
                    unwrapped_probe = _unwrap_primary_entry(probe_info)
                    available_raw = [f for f in (unwrapped_probe.get("formats") or []) if isinstance(f, dict)]
                    candidates, blocking_code = select_adaptive_format_candidates_hasyim56(
                        available_raw,
                        format_id=format_id,
                        has_ffmpeg=has_ffmpeg,
                        platform=platform,
                        native_muxer_available=can_native_mux,
                        audio_format_id=selected_audio_id,
                    )

            summary = summarize_available_formats_hasyim56(available_raw)

            if blocking_code == "AUDIO_TRACK_UNAVAILABLE":
                raise Hasyim56EngineError(
                    "AUDIO_TRACK_UNAVAILABLE",
                    f"Selected audio track '{selected_audio_id}' is not available for this media ({summary}).",
                    retryable=False,
                    stage="EXTRACTING",
                ) from original_exc

            if blocking_code == "NATIVE_MUX_REQUIRED":
                mux_payload = _download_separate_streams_for_native_mux(
                    base_opts=base_opts,
                    probe_info=probe_info,
                    available_raw=available_raw,
                )
                return None, "", mux_payload["resolvedFormatSelector"], mux_payload

            if blocking_code == "FFMPEG_UNAVAILABLE":
                raise Hasyim56EngineError(
                    "FFMPEG_UNAVAILABLE",
                    "Only separate video and audio streams are available for this media, and FFmpeg is not "
                    f"available on this device to merge them ({summary}).",
                    retryable=False,
                    stage="EXTRACTING",
                ) from original_exc

            if not candidates:
                stale_note = (
                    "The previously selected format is no longer available after re-inspecting; please inspect again and choose an available format. "
                    if str(format_id or "").lower().startswith("fmt:")
                    else ""
                )
                raise Hasyim56EngineError(
                    "FORMAT_UNAVAILABLE",
                    f"{stale_note}Requested format is not available for this media ({summary}). {original_exc}",
                    retryable=False,
                    stage="EXTRACTING",
                ) from original_exc

            last_fmt_exc: BaseException = original_exc
            for candidate_selector in candidates:
                if is_cancelled_hasyim56(job_id):
                    raise Hasyim56CancelledError()
                fallback_opts = dict(base_opts)
                fallback_opts["format"] = candidate_selector
                emit(
                    {
                        "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
                        "jobId": job_id,
                        "stage": "PROCESSING",
                        "progress": 18,
                        "message": "Requested format unavailable; trying compatible fallback stream",
                    }
                )
                try:
                    with yt_dlp.YoutubeDL(fallback_opts) as fb_ydl:
                        fb_info = None
                        if isinstance(probe_info, dict) and probe_info.get("formats") and hasattr(fb_ydl, "process_ie_result"):
                            try:
                                fb_info = fb_ydl.process_ie_result(copy.deepcopy(probe_info), download=True)
                            except BaseException as fb_cache_exc:
                                if is_cancelled_hasyim56(job_id) or isinstance(fb_cache_exc, Hasyim56CancelledError):
                                    raise
                                if _is_format_not_available_error(fb_cache_exc):
                                    last_fmt_exc = fb_cache_exc
                                    continue
                                fb_info = fb_ydl.extract_info(normalized_url, download=True)
                        else:
                            fb_info = fb_ydl.extract_info(normalized_url, download=True)
                        if is_cancelled_hasyim56(job_id):
                            raise Hasyim56CancelledError()
                        if isinstance(fb_info, dict):
                            return fb_info, fb_ydl.prepare_filename(_unwrap_primary_entry(fb_info)), candidate_selector, None
                except BaseException as fb_exc:
                    if is_cancelled_hasyim56(job_id) or isinstance(fb_exc, Hasyim56CancelledError):
                        raise
                    if _is_format_not_available_error(fb_exc):
                        last_fmt_exc = fb_exc
                        continue
                    raise

            raise Hasyim56EngineError(
                "FORMAT_UNAVAILABLE",
                f"No compatible format could be downloaded ({summary}). {last_fmt_exc}",
                retryable=False,
                stage="EXTRACTING",
            ) from last_fmt_exc

        # Fast-path: if cached inspect snapshot already proves separate streams exist and native muxer is ready,
        # avoid a guaranteed failing progressive selector attempt (or a progressive stream with wrong audio track).
        if can_native_mux and isinstance(cached_info, dict) and cached_info.get("formats"):
            unwrapped_cached = _unwrap_primary_entry(cached_info)
            cached_raw_formats = [f for f in (unwrapped_cached.get("formats") or []) if isinstance(f, dict)]
            c_prog, c_vid, c_aud = classify_available_formats_hasyim56(cached_raw_formats)
            if c_vid and c_aud and (not c_prog or selected_audio_id is not None):
                for fast_ipv4 in (True, False):
                    direct_opts = build_ydl_options_hasyim56(
                        config=cfg,
                        format_id=format_id,
                        output_template=output_path,
                        extract_only=False,
                        force_ipv4=fast_ipv4,
                        platform=platform,
                        audio_format_id=selected_audio_id,
                    )
                    direct_opts["logger"] = Hasyim56YdlLogger()
                    try:
                        separate_pair_result = _download_separate_streams_for_native_mux(
                            base_opts=direct_opts,
                            probe_info=copy.deepcopy(cached_info),
                            available_raw=cached_raw_formats,
                        )
                        return json.dumps(separate_pair_result, ensure_ascii=False)
                    except Exception as fast_exc:
                        if fast_ipv4 and _should_fallback_from_ipv4(fast_exc) and not is_cancelled_hasyim56(job_id):
                            continue
                        raise

        main_high_water_pct = 0
        main_prefix = safe_output_path_hasyim56(work_dir, f"{file_prefix}_{post_id}_{job_id}")

        def _emit_main_progress(data: Dict[str, Any]) -> None:
            nonlocal main_high_water_pct
            if data.get("stage") in ("DOWNLOADING", "FINISHED_DOWNLOAD"):
                raw_p = int(data.get("progress") or 0)
                if raw_p >= main_high_water_pct:
                    main_high_water_pct = raw_p
                else:
                    data = dict(data)
                    data["progress"] = main_high_water_pct
            emit(data)

        download_completed = False
        successful_force_ipv4 = True
        for force_ipv4 in (True, False):
            successful_force_ipv4 = force_ipv4
            opts = build_ydl_options_hasyim56(
                config=cfg,
                format_id=format_id,
                output_template=output_path,
                extract_only=False,
                force_ipv4=force_ipv4,
                platform=platform,
                audio_format_id=selected_audio_id,
            )
            if (
                not selected_audio_id
                and str(format_id or "").lower().startswith("fmt:")
                and isinstance(cached_info, dict)
                and cached_info.get("formats")
            ):
                manual_raw_id = format_id[4:].strip()
                manual_fmt = next(
                    (
                        f for f in (_unwrap_primary_entry(cached_info).get("formats") or [])
                        if isinstance(f, dict) and str(f.get("format_id") or "").strip() == manual_raw_id
                    ),
                    None,
                )
                if manual_fmt is not None:
                    m_acodec = str(manual_fmt.get("acodec") or "").strip().lower()
                    if m_acodec not in ("", "none"):
                        opts["format"] = manual_raw_id
            opts["logger"] = Hasyim56YdlLogger()
            opts["progress_hooks"] = [
                make_progress_hook_hasyim56(
                    job_id=job_id,
                    on_progress=_emit_main_progress,
                )
            ]
            seed_info_snapshot = copy.deepcopy(cached_info) if isinstance(cached_info, dict) else None
            ipv4_unavailable = False
            for resume_attempt in range(HASYIM56_ENGINE_RESUME_RETRIES + 1):
                if is_cancelled_hasyim56(job_id):
                    _cleanup_prefix_temp_files(main_prefix)
                    raise Hasyim56CancelledError()
                try:
                    with yt_dlp.YoutubeDL(opts) as ydl:
                        use_cached = (
                            resume_attempt == 0
                            and cached_info is not None
                            and hasattr(ydl, "process_ie_result")
                        )
                        if use_cached:
                            emit(
                                {
                                    "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
                                    "jobId": job_id,
                                    "stage": "PROCESSING",
                                    "progress": max(16, main_high_water_pct),
                                    "message": "Preparing cached stream selection for download",
                                }
                            )
                            try:
                                raw_info = ydl.process_ie_result(copy.deepcopy(cached_info), download=True)
                            except BaseException as cache_exc:
                                if is_cancelled_hasyim56(job_id) or isinstance(cache_exc, Hasyim56CancelledError):
                                    raise
                                _invalidate_cached_info(normalized_url)
                                cached_info = None
                                if _is_format_not_available_error(cache_exc) or (can_native_mux and _is_ffmpeg_merge_error(cache_exc)):
                                    raw_info, prepared, resolved_format_selector, separate_pair_result = _attempt_adaptive_format_fallback(
                                        opts, seed_info_snapshot, cache_exc
                                    )
                                    download_completed = True
                                    break
                                raw_info = ydl.extract_info(normalized_url, download=True)
                        else:
                            if resume_attempt > 0:
                                emit(
                                    {
                                        "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
                                        "jobId": job_id,
                                        "stage": "DOWNLOADING",
                                        "progress": max(16, main_high_water_pct),
                                        "message": (
                                            f"Resuming media download "
                                            f"(attempt {resume_attempt + 1}/{HASYIM56_ENGINE_RESUME_RETRIES + 1})"
                                        ),
                                    }
                                )
                            else:
                                emit(
                                    {
                                        "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
                                        "jobId": job_id,
                                        "stage": "PROCESSING",
                                        "progress": 16,
                                        "message": "Preparing media stream for download",
                                    }
                                )
                            raw_info = ydl.extract_info(normalized_url, download=True)
                        if is_cancelled_hasyim56(job_id):
                            raise Hasyim56CancelledError()
                        if not isinstance(raw_info, dict):
                            raise Hasyim56EngineError(
                                "MEDIA_UNAVAILABLE",
                                "yt-dlp did not return media information.",
                                retryable=False,
                                stage="EXTRACTING",
                            )
                        info = _unwrap_primary_entry(raw_info)
                        prepared = ydl.prepare_filename(info)
                    download_completed = True
                    break
                except Exception as exc:
                    if is_cancelled_hasyim56(job_id) or isinstance(exc, Hasyim56CancelledError):
                        _cleanup_prefix_temp_files(main_prefix)
                        raise
                    if force_ipv4 and _should_fallback_from_ipv4(exc):
                        ipv4_unavailable = True
                        break
                    if _is_format_not_available_error(exc) or (can_native_mux and _is_ffmpeg_merge_error(exc)):
                        raw_info, prepared, resolved_format_selector, separate_pair_result = _attempt_adaptive_format_fallback(
                            opts, seed_info_snapshot, exc
                        )
                        download_completed = True
                        break
                    if resume_attempt < HASYIM56_ENGINE_RESUME_RETRIES and _is_retryable_download_error(exc):
                        _invalidate_cached_info(normalized_url)
                        cached_info = None
                        dl_classified = classify_ytdlp_exception_hasyim56(exc, stage="DOWNLOADING")
                        delay_sec = compute_retry_backoff_sec_hasyim56(
                            resume_attempt + 1,
                            jitter=True,
                            retry_after_sec=dl_classified.retry_after_sec,
                        )
                        emit(
                            {
                                "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
                                "jobId": job_id,
                                "stage": "DOWNLOADING",
                                "progress": max(16, main_high_water_pct),
                                "message": f"Connection interrupted; retrying download in {delay_sec:.1f}s",
                            }
                        )
                        if not _sleep_cancellable(job_id, delay_sec):
                            _cleanup_prefix_temp_files(main_prefix)
                            raise Hasyim56CancelledError()
                        continue
                    _cleanup_prefix_temp_files(main_prefix)
                    raise
            if download_completed:
                break
            if ipv4_unavailable:
                continue

        if separate_pair_result is not None:
            return json.dumps(separate_pair_result, ensure_ascii=False)

        assert isinstance(raw_info, dict)
        info = _unwrap_primary_entry(raw_info)

        final_path = output_path if os.path.isfile(output_path) else prepared
        if (not final_path or not os.path.isfile(final_path)) and work_dir:
            prefix = os.path.join(os.path.realpath(work_dir), f"{file_prefix}_{post_id}_{job_id}")
            matches = [
                p for p in glob.glob(prefix + "*")
                if os.path.isfile(p)
                and _matches_job_prefix(p, prefix)
                and not p.endswith((".part", ".ytdl", ".tmp", ".aria2"))
            ]
            if matches:
                final_path = matches[0]

        file_size = _validate_downloaded_file(final_path)

        # Safety net: if yt-dlp returned a video-only stream while audio-only streams exist and native muxer is ready,
        # fetch the matching audio track and request native muxing so audio is never silently lost.
        if can_native_mux and not is_audio_format_id(format_id) and str(info.get("acodec") or "").lower() == "none":
            avail_after = [f for f in (info.get("formats") or raw_info.get("formats") or []) if isinstance(f, dict)]
            _, _, a_only_after = classify_available_formats_hasyim56(avail_after)
            if a_only_after:
                fallback_mux_opts = build_ydl_options_hasyim56(
                    config=cfg,
                    format_id=format_id,
                    output_template=output_path,
                    extract_only=False,
                    force_ipv4=successful_force_ipv4,
                    platform=platform,
                    audio_format_id=selected_audio_id,
                )
                fallback_mux_opts["logger"] = Hasyim56YdlLogger()
                mux_payload = _download_separate_streams_for_native_mux(
                    base_opts=fallback_mux_opts,
                    probe_info=raw_info,
                    available_raw=avail_after,
                    existing_video_info=raw_info,
                    existing_video_path=final_path,
                )
                return json.dumps(mux_payload, ensure_ascii=False)

        verified_audio_track_meta: Optional[Dict[str, Any]] = None
        if selected_audio_id:
            avail_verify = [f for f in (info.get("formats") or raw_info.get("formats") or []) if isinstance(f, dict)]
            _, _, a_only_verify = classify_available_formats_hasyim56(avail_verify)
            acodec_now = str(info.get("acodec") or "").strip().lower()
            vcodec_now = str(info.get("vcodec") or "").strip().lower()
            is_single_track_progressive = (
                not is_youtube
                and not is_audio_format_id(format_id)
                and len(a_only_verify) <= 1
                and vcodec_now not in ("", "none")
                and acodec_now not in ("", "none")
            )
            if not is_single_track_progressive:
                ok_track, verified_audio_track_meta, mismatch_reason = verify_selected_audio_track_hasyim56(
                    selected_audio_id,
                    info,
                )
                if not ok_track:
                    _cleanup_files_safe(final_path)
                    raise Hasyim56EngineError(
                        "AUDIO_TRACK_MISMATCH",
                        mismatch_reason or "Downloaded audio track did not match the selected track.",
                        retryable=False,
                        stage="FINALIZING",
                    )

        actual_ext = os.path.splitext(final_path)[1].lstrip(".").lower() or ext
        fallback_handle = (
            "@tiktok_creator"
            if is_tiktok
            else (
                "@facebook_creator"
                if is_facebook
                else ("@youtube_creator" if is_youtube else "@instagram_creator")
            )
        )
        raw_handle = str(
            (info.get("uploader_id") or info.get("uploader") or info.get("channel") or fallback_handle)
            if (is_tiktok or is_facebook)
            else (info.get("channel") or info.get("uploader_id") or fallback_handle)
        )
        if not raw_handle.startswith("@"):
            raw_handle = "@" + raw_handle.lstrip("@")
        resolved_post_id = str(info.get("id") or post_id) if (is_tiktok or is_facebook) else post_id
        if is_tiktok:
            suggested_file_name = sanitize_tiktok_filename_hasyim56(info.get("title"), resolved_post_id, actual_ext)
        elif is_facebook:
            suggested_file_name = sanitize_facebook_filename_hasyim56(info.get("title"), resolved_post_id, actual_ext)
        else:
            suggested_file_name = os.path.basename(final_path)

        payload: Dict[str, Any] = {
            "ok": True,
            "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
            "engineId": HASYIM56_ENGINE_ID,
            "platform": platform.upper(),
            "targetFolder": target_folder,
            "jobId": job_id,
            "postId": resolved_post_id,
            "mediaType": media_type,
            "formatId": format_id,
            "container": actual_ext,
            "filePath": final_path,
            "fileName": suggested_file_name if (is_tiktok or is_facebook) else os.path.basename(final_path),
            "sizeBytes": file_size,
            "title": str(info.get("title") or resolved_post_id),
            "authorHandle": raw_handle,
        }
        if is_tiktok:
            if is_temp_download_file_hasyim56(final_path):
                raise Hasyim56EngineError(
                    "EXTRACTION_FAILED",
                    "File unduhan TikTok belum selesai (.part/.ytdl/.tmp).",
                    retryable=True,
                    stage="FINALIZING",
                )
            payload["finalFileInfo"] = build_tiktok_final_file_info_hasyim56(
                file_path=final_path,
                info=info,
                actual_ext=actual_ext,
            )
            payload["tikTokMetadata"] = build_tiktok_inspection_metadata_hasyim56(
                info=info,
                raw_info=raw_info,
                original_url=url,
                normalized_url=normalized_url,
                fallback_video_id=resolved_post_id,
            )
        elif is_facebook:
            if is_temp_download_file_hasyim56(final_path):
                raise Hasyim56EngineError(
                    "EXTRACTION_FAILED",
                    "File unduhan Facebook belum selesai (.part/.ytdl/.tmp/.aria2).",
                    retryable=True,
                    stage="FINALIZING",
                )
            fb_detailed, _ = inspect_facebook_formats_hasyim56(
                info=info,
                has_ffmpeg=bool(ffmpeg_location and os.path.isfile(ffmpeg_location)),
                native_muxer_available=bool(native_muxer_available),
            )
            payload["finalFileInfo"] = build_facebook_final_file_info_hasyim56(
                file_path=final_path,
                info=info,
                actual_ext=actual_ext,
            )
            payload["facebookMetadata"] = build_facebook_inspection_metadata_hasyim56(
                info=info,
                raw_info=raw_info,
                original_url=url,
                normalized_url=normalized_url,
                fallback_video_id=resolved_post_id,
                detailed_formats=fb_detailed,
            )
        if resolved_format_selector:
            payload["resolvedFormatSelector"] = resolved_format_selector
        if selected_audio_id:
            payload["selectedAudioTrackId"] = selected_audio_id
            if verified_audio_track_meta is not None:
                payload["verifiedAudioTrack"] = verified_audio_track_meta
        return json.dumps(payload, ensure_ascii=False)
    except BaseException as exc:
        if "platform" in locals() and platform == "tiktok":
            err = classify_tiktok_exception_hasyim56(exc, stage="PROCESSING")
        elif "platform" in locals() and platform == "facebook":
            err = classify_facebook_exception_hasyim56(exc, stage="PROCESSING")
        else:
            err = classify_ytdlp_exception_hasyim56(exc, stage="PROCESSING")
        return err.to_json()
    finally:
        clear_cancel_hasyim56(job_id)


def cancel_job_hasyim56(job_id: str) -> str:
    """Signal cooperative cancellation for an active yt-dlp job."""
    if not job_id:
        return json.dumps(
            {
                "ok": False,
                "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
                "errorCode": "INVALID_ARGUMENT",
                "message": "jobId is required",
            }
        )
    request_cancel_hasyim56(job_id)
    return json.dumps(
        {
            "ok": True,
            "pluginSignature": HASYIM56_PLUGIN_SIGNATURE,
            "jobId": job_id,
            "cancelled": True,
        }
    )
