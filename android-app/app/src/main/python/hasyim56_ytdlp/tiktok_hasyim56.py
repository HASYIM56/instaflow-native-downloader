"""Isolated TikTok URL validation, metadata mapping, format inspection, and download helpers for hasyim56 yt-dlp engine."""

from __future__ import annotations

import ipaddress
import mimetypes
import os
import re
from typing import Any, Dict, List, Optional, Tuple
from urllib.parse import urlparse

from .errors_hasyim56 import (
    Hasyim56EngineError,
    classify_ytdlp_exception_hasyim56,
    redact_sensitive_text_hasyim56,
)

TIKTOK_FOLDER_NAME = "TikTok"

ALLOWED_TIKTOK_HOSTS = frozenset(
    {
        "tiktok.com",
        "www.tiktok.com",
        "m.tiktok.com",
        "vm.tiktok.com",
        "vt.tiktok.com",
        "v.tiktok.com",
    }
)

_TIKTOK_SHORT_HOSTS = frozenset({"vm.tiktok.com", "vt.tiktok.com", "v.tiktok.com"})
_TIKTOK_USER_VIDEO_RE = re.compile(r"^/@([A-Za-z0-9._-]{1,64})/video/(\d{5,25})/?$")
_TIKTOK_USER_PHOTO_RE = re.compile(r"^/@([A-Za-z0-9._-]{1,64})/photo/(\d{5,25})/?$")
_TIKTOK_LEGACY_V_RE = re.compile(r"^/v/(\d{5,25})(?:\.html)?/?$")
_TIKTOK_DIRECT_VIDEO_RE = re.compile(r"^/video/(\d{5,25})/?$")
_TIKTOK_EMBED_RE = re.compile(r"^/embed/(?:v2/)?(\d{5,25})/?$")
_TIKTOK_SHARE_T_RE = re.compile(r"^/t/([A-Za-z0-9_-]{4,32})/?$")
_TIKTOK_SHORT_CODE_RE = re.compile(r"^/([A-Za-z0-9_-]{4,32})/?$")
_SAFE_FORMAT_ID_RE = re.compile(r"^[A-Za-z0-9_.-]{1,64}$")
_SAFE_SLUG_RE = re.compile(r"[^a-zA-Z0-9]+")
_TEMP_FILE_SUFFIXES = (".part", ".ytdl", ".tmp", ".aria2")

_TIKTOK_SECRET_PATTERNS = (
    (
        re.compile(
            r"(?i)([?&])(signature|x-signature|x-expires|sign|mstoken|tt_chain_token|odin_tt|"
            r"sessionid_ss|sid_tt|sid_guard|uid_tt|verifyfp|a_bogus|_signature|x-bogus|tk|"
            r"policy|key-pair-id)=([^&\s\"'#]+)"
        ),
        r"\1\2=[REDACTED]",
    ),
    (
        re.compile(
            r"(?i)\b(mstoken|tt_chain_token|odin_tt|sessionid_ss|sid_tt|sid_guard|uid_tt|"
            r"verifyfp|a_bogus|_signature|x-bogus)=([^&\s;\"']+)"
        ),
        r"\1=[REDACTED]",
    ),
)

_HTML_PREFIXES = (
    b"<!doctype html",
    b"<html",
    b"<?xml",
)


def redact_tiktok_sensitive_text_hasyim56(text: str) -> str:
    """Redact TikTok signed URL parameters, session tokens, and cookies in addition to base secrets."""
    sanitized = redact_sensitive_text_hasyim56(text)
    if not sanitized:
        return ""
    for pattern, repl in _TIKTOK_SECRET_PATTERNS:
        sanitized = pattern.sub(repl, sanitized)
    return sanitized


def is_tiktok_host_hasyim56(host: Optional[str]) -> bool:
    """Return True if host is an allowed official TikTok domain."""
    return (host or "").strip().lower() in ALLOWED_TIKTOK_HOSTS


def is_temp_download_file_hasyim56(path: Optional[str]) -> bool:
    """Return True if path points to an incomplete temporary download artifact."""
    if not path:
        return False
    lower = os.path.basename(path).lower()
    return lower.endswith(_TEMP_FILE_SUFFIXES)


def validate_tiktok_url_hasyim56(raw_url: str) -> Tuple[str, str, str]:
    """
    Validate and normalize public TikTok URLs.
    Blocks non-HTTPS schemes, embedded credentials, IP literals, non-443 ports,
    path traversal, and unsupported hosts/paths.
    Returns (normalized_url, video_id_or_code, media_type).
    """
    candidate = (raw_url or "").strip()
    if not candidate:
        raise Hasyim56EngineError("INVALID_URL", "URL TikTok tidak boleh kosong.", retryable=False, stage="VALIDATING")

    parsed = urlparse(candidate)
    if parsed.scheme.lower() != "https":
        raise Hasyim56EngineError("INVALID_URL", "Hanya URL TikTok HTTPS yang diizinkan.", retryable=False, stage="VALIDATING")

    if parsed.username or parsed.password:
        raise Hasyim56EngineError("INVALID_URL", "Kredensial tertanam dalam URL tidak diizinkan.", retryable=False, stage="VALIDATING")

    host = (parsed.hostname or "").lower()
    if not host:
        raise Hasyim56EngineError("INVALID_URL", "Hostname URL tidak ditemukan.", retryable=False, stage="VALIDATING")

    try:
        ipaddress.ip_address(host)
        raise Hasyim56EngineError("INVALID_URL", "Alamat IP langsung tidak diizinkan.", retryable=False, stage="VALIDATING")
    except ValueError:
        pass

    if host not in ALLOWED_TIKTOK_HOSTS:
        raise Hasyim56EngineError(
            "INVALID_URL",
            f"Host '{host}' tidak didukung. Hanya domain resmi TikTok yang diizinkan.",
            retryable=False,
            stage="VALIDATING",
        )

    if parsed.port is not None and parsed.port != 443:
        raise Hasyim56EngineError("INVALID_URL", "Hanya port HTTPS standar 443 yang diizinkan.", retryable=False, stage="VALIDATING")

    path = parsed.path or ""
    if ".." in path:
        raise Hasyim56EngineError("INVALID_URL", "Urutan path traversal tidak diizinkan.", retryable=False, stage="VALIDATING")

    if host in _TIKTOK_SHORT_HOSTS:
        short_match = _TIKTOK_SHORT_CODE_RE.match(path)
        if short_match:
            code = short_match.group(1)
            return f"https://{host}/{code}/", code, "VIDEO"
        raise Hasyim56EngineError(
            "INVALID_URL",
            "Format tautan pendek TikTok tidak valid.",
            retryable=False,
            stage="VALIDATING",
        )

    user_video = _TIKTOK_USER_VIDEO_RE.match(path)
    if user_video:
        user, vid = user_video.group(1), user_video.group(2)
        return f"https://www.tiktok.com/@{user}/video/{vid}", vid, "VIDEO"

    user_photo = _TIKTOK_USER_PHOTO_RE.match(path)
    if user_photo:
        user, pid = user_photo.group(1), user_photo.group(2)
        return f"https://www.tiktok.com/@{user}/photo/{pid}", pid, "IMAGE"

    legacy_v = _TIKTOK_LEGACY_V_RE.match(path)
    if legacy_v:
        vid = legacy_v.group(1)
        return f"https://www.tiktok.com/video/{vid}", vid, "VIDEO"

    direct_video = _TIKTOK_DIRECT_VIDEO_RE.match(path)
    if direct_video:
        vid = direct_video.group(1)
        return f"https://www.tiktok.com/video/{vid}", vid, "VIDEO"

    embed_match = _TIKTOK_EMBED_RE.match(path)
    if embed_match:
        vid = embed_match.group(1)
        return f"https://www.tiktok.com/embed/v2/{vid}", vid, "VIDEO"

    share_t = _TIKTOK_SHARE_T_RE.match(path)
    if share_t:
        code = share_t.group(1)
        return f"https://www.tiktok.com/t/{code}/", code, "VIDEO"

    raise Hasyim56EngineError(
        "INVALID_URL",
        "URL harus mengarah ke video, photo, embed, atau tautan pendek TikTok publik yang didukung.",
        retryable=False,
        stage="VALIDATING",
    )


def format_duration_human_hasyim56(duration_sec: Optional[Any]) -> Optional[str]:
    """Convert raw duration seconds to human-readable M:SS or H:MM:SS."""
    if duration_sec is None:
        return None
    try:
        total = int(round(float(duration_sec)))
    except (TypeError, ValueError):
        return None
    if total < 0:
        return None
    hours, rem = divmod(total, 3600)
    minutes, seconds = divmod(rem, 60)
    if hours > 0:
        return f"{hours}:{minutes:02d}:{seconds:02d}"
    return f"{minutes}:{seconds:02d}"


def _clean_str(value: Any) -> Optional[str]:
    if value is None:
        return None
    s = str(value).strip()
    return s if s else None


def _clean_int(value: Any) -> Optional[int]:
    if value is None or isinstance(value, bool):
        return None
    try:
        num = int(float(value))
        return num if num >= 0 else None
    except (TypeError, ValueError):
        return None


def _clean_float(value: Any) -> Optional[float]:
    if value is None or isinstance(value, bool):
        return None
    try:
        num = float(value)
        return num if num >= 0.0 else None
    except (TypeError, ValueError):
        return None


def _clean_str_list(value: Any) -> List[str]:
    if not isinstance(value, (list, tuple)):
        return []
    out: List[str] = []
    for item in value:
        cleaned = _clean_str(item)
        if cleaned and cleaned not in out:
            out.append(cleaned)
    return out


def _pick_thumbnail_with_dims(
    info: Dict[str, Any],
    raw_info: Optional[Dict[str, Any]] = None,
) -> Tuple[Optional[str], Optional[int], Optional[int]]:
    candidates: List[Dict[str, Any]] = []
    for src in (info, raw_info or {}):
        thumbs = src.get("thumbnails")
        if isinstance(thumbs, list):
            for t in thumbs:
                if isinstance(t, dict) and _clean_str(t.get("url")):
                    candidates.append(t)
    if candidates:
        def _thumb_rank(t: Dict[str, Any]) -> Tuple[int, int, int]:
            w = _clean_int(t.get("width")) or 0
            h = _clean_int(t.get("height")) or 0
            pref = _clean_int(t.get("preference")) or 0
            return (pref, w * h, max(w, h))

        best = max(candidates, key=_thumb_rank)
        return (
            _clean_str(best.get("url")),
            _clean_int(best.get("width")),
            _clean_int(best.get("height")),
        )
    fallback_url = _clean_str(info.get("thumbnail")) or (_clean_str(raw_info.get("thumbnail")) if raw_info else None)
    return fallback_url, _clean_int(info.get("thumbnail_width")), _clean_int(info.get("thumbnail_height"))


def build_tiktok_inspection_metadata_hasyim56(
    info: Dict[str, Any],
    raw_info: Optional[Dict[str, Any]],
    original_url: str,
    normalized_url: str,
    fallback_video_id: str,
) -> Dict[str, Any]:
    """
    Map every genuinely available TikTok yt-dlp extract_info field into a nullable,
    crash-safe inspection metadata dictionary (kept separate from downloadable formats
    and final downloaded file info).
    """
    video_id = _clean_str(info.get("id")) or _clean_str(fallback_video_id)
    title = _clean_str(info.get("title"))
    description = _clean_str(info.get("description"))
    uploader = _clean_str(info.get("uploader"))
    uploader_id = _clean_str(info.get("uploader_id"))
    creator = _clean_str(info.get("creator")) or uploader
    channel = _clean_str(info.get("channel"))
    channel_id = _clean_str(info.get("channel_id"))
    webpage_url = _clean_str(info.get("webpage_url")) or normalized_url
    extractor = _clean_str(info.get("extractor")) or "TikTok"
    extractor_key = _clean_str(info.get("extractor_key")) or "TikTok"
    thumb_url, thumb_w, thumb_h = _pick_thumbnail_with_dims(info, raw_info)
    upload_date = _clean_str(info.get("upload_date"))
    timestamp = _clean_int(info.get("timestamp"))
    duration_sec = _clean_float(info.get("duration"))
    duration_formatted = format_duration_human_hasyim56(duration_sec)
    categories = _clean_str_list(info.get("categories"))
    tags = _clean_str_list(info.get("tags"))
    view_count = _clean_int(info.get("view_count"))
    like_count = _clean_int(info.get("like_count"))
    comment_count = _clean_int(info.get("comment_count"))
    repost_count = _clean_int(info.get("repost_count"))
    availability = _clean_str(info.get("availability"))
    track = _clean_str(info.get("track"))
    artist = _clean_str(info.get("artist"))

    extra: Dict[str, Any] = {}
    for key in (
        "age_limit",
        "live_status",
        "is_live",
        "aspect_ratio",
        "width",
        "height",
        "dynamic_range",
        "fps",
        "release_timestamp",
        "media_type",
        "album",
        "series",
        "uploader_url",
        "channel_url",
        "webpage_url_basename",
        "display_id",
        "save_count",
        "bookmark_count",
    ):
        val = info.get(key)
        if val is not None and val != "":
            extra[key] = val

    return {
        "videoId": video_id,
        "title": title,
        "description": description,
        "uploader": uploader,
        "uploaderId": uploader_id,
        "creator": creator,
        "channel": channel,
        "channelId": channel_id,
        "webpageUrl": webpage_url,
        "originalUrl": _clean_str(original_url) or normalized_url,
        "extractor": extractor,
        "extractorKey": extractor_key,
        "thumbnailUrl": thumb_url,
        "thumbnailWidth": thumb_w,
        "thumbnailHeight": thumb_h,
        "uploadDate": upload_date,
        "timestamp": timestamp,
        "durationSec": duration_sec,
        "durationFormatted": duration_formatted,
        "categories": categories,
        "tags": tags,
        "viewCount": view_count,
        "likeCount": like_count,
        "commentCount": comment_count,
        "repostCount": repost_count,
        "availability": availability,
        "track": track,
        "artist": artist,
        "extraMetadata": extra,
    }


def _short_edge(fmt: Dict[str, Any]) -> int:
    w = _clean_int(fmt.get("width")) or 0
    h = _clean_int(fmt.get("height")) or 0
    if w > 0 and h > 0:
        return min(w, h)
    return max(w, h)


def _format_has_video(fmt: Dict[str, Any]) -> bool:
    vcodec = fmt.get("vcodec")
    if vcodec == "none":
        return False
    if vcodec is not None:
        return True
    ext = str(fmt.get("ext") or "").strip().lower()
    return ext not in ("m4a", "mp3", "aac", "ogg", "opus", "wav", "flac")


def _format_has_audio(fmt: Dict[str, Any]) -> bool:
    return fmt.get("acodec") != "none"


def _is_watermarked(fmt: Dict[str, Any]) -> bool:
    note = str(fmt.get("format_note") or "").strip().lower()
    fid = str(fmt.get("format_id") or "").strip().lower()
    if "no watermark" in note or "nowatermark" in note or "no_watermark" in fid:
        return False
    return "watermark" in note or ("wm" in fid and "nowm" not in fid)


def _is_playable_tiktok_format(fmt: Dict[str, Any]) -> bool:
    if not isinstance(fmt, dict):
        return False
    ext = str(fmt.get("ext") or "").strip().lower()
    protocol = str(fmt.get("protocol") or "").strip().lower()
    note = str(fmt.get("format_note") or "").strip().lower()
    if ext == "mhtml" or protocol == "mhtml" or "storyboard" in note:
        return False
    if fmt.get("has_drm") or fmt.get("drm"):
        return False
    if fmt.get("vcodec") == "none" and fmt.get("acodec") == "none":
        return False
    return True


def _estimate_size_bytes(fmt: Dict[str, Any], duration_sec: Optional[float]) -> Tuple[int, bool, str]:
    exact = _clean_int(fmt.get("filesize"))
    if exact and exact > 0:
        return exact, False, "exact"
    approx = _clean_int(fmt.get("filesize_approx"))
    if approx and approx > 0:
        return approx, True, "approx"
    tbr = _clean_float(fmt.get("tbr"))
    if tbr is None:
        vbr = _clean_float(fmt.get("vbr")) or 0.0
        abr = _clean_float(fmt.get("abr")) or 0.0
        tbr = (vbr + abr) if (vbr + abr) > 0 else None
    if tbr and tbr > 0 and duration_sec and duration_sec > 0:
        estimated = int(round((tbr * 1000.0 / 8.0) * duration_sec))
        if estimated > 0:
            return estimated, True, "bitrate_estimate"
    return 0, False, "unknown"


def _quality_estimate_label(has_v: bool, has_a: bool, short_px: int, watermarked: bool, abr: Optional[float]) -> str:
    if not has_v and has_a:
        if abr and abr > 0:
            return f"Audio ~{int(round(abr))} kbps"
        return "Audio Only"
    base = f"{short_px}p" if short_px > 0 else "Original"
    if watermarked:
        return f"{base} (Watermark)"
    return f"{base} (Tanpa Watermark)" if short_px > 0 else base


def _compute_aspect_ratio(width: Optional[int], height: Optional[int], raw_ratio: Any) -> Optional[str]:
    if raw_ratio is not None:
        ratio_float = _clean_float(raw_ratio)
        if ratio_float and ratio_float > 0:
            if abs(ratio_float - (9.0 / 16.0)) < 0.05:
                return "9:16"
            if abs(ratio_float - (16.0 / 9.0)) < 0.05:
                return "16:9"
            if abs(ratio_float - 1.0) < 0.05:
                return "1:1"
            return f"{ratio_float:.2f}"
    if width and height and width > 0 and height > 0:
        r = width / height
        if abs(r - (9.0 / 16.0)) < 0.05:
            return "9:16"
        if abs(r - (16.0 / 9.0)) < 0.05:
            return "16:9"
        if abs(r - 1.0) < 0.05:
            return "1:1"
        return f"{width}:{height}"
    return None


def inspect_tiktok_formats_hasyim56(
    info: Dict[str, Any],
    has_ffmpeg: bool = False,
    native_muxer_available: bool = False,
) -> Tuple[List[Dict[str, Any]], List[Dict[str, Any]]]:
    """
    Inspect all formats actually returned by yt-dlp for TikTok.
    Returns (detailed_raw_formats, selectable_quality_options).
    Never invents or assumes resolutions not present in `info["formats"]`.
    """
    raw_list = info.get("formats") or []
    duration_sec = _clean_float(info.get("duration"))
    detailed: List[Dict[str, Any]] = []

    for idx, fmt in enumerate(raw_list):
        if not _is_playable_tiktok_format(fmt):
            continue
        raw_fid = _clean_str(fmt.get("format_id")) or f"fmt_{idx}"
        width = _clean_int(fmt.get("width"))
        height = _clean_int(fmt.get("height"))
        short_px = _short_edge(fmt)
        resolution = _clean_str(fmt.get("resolution"))
        if not resolution:
            if width and height:
                resolution = f"{width}x{height}"
            elif not _format_has_video(fmt):
                resolution = "audio only"
        fps = _clean_float(fmt.get("fps"))
        vcodec = _clean_str(fmt.get("vcodec"))
        acodec = _clean_str(fmt.get("acodec"))
        has_v = _format_has_video(fmt)
        has_a = _format_has_audio(fmt)
        is_audio_only = (not has_v) and has_a
        audio_sample_rate = _clean_int(fmt.get("asr"))
        audio_channels = _clean_int(fmt.get("audio_channels"))
        vbr = _clean_float(fmt.get("vbr"))
        abr = _clean_float(fmt.get("abr"))
        tbr = _clean_float(fmt.get("tbr"))
        if tbr is None and (vbr or abr):
            tbr = round((vbr or 0.0) + (abr or 0.0), 2)
        filesize = _clean_int(fmt.get("filesize"))
        filesize_approx = _clean_int(fmt.get("filesize_approx"))
        size_bytes, size_estimated, size_source = _estimate_size_bytes(fmt, duration_sec)
        ext = (_clean_str(fmt.get("ext")) or ("m4a" if is_audio_only else "mp4")).lower()
        protocol = _clean_str(fmt.get("protocol"))
        dynamic_range = _clean_str(fmt.get("dynamic_range"))
        format_note = _clean_str(fmt.get("format_note"))
        watermarked = _is_watermarked(fmt)
        aspect_ratio = _compute_aspect_ratio(width, height, fmt.get("aspect_ratio"))
        quality_estimate = _quality_estimate_label(has_v, has_a, short_px, watermarked, abr)

        detailed.append(
            {
                "formatId": raw_fid,
                "formatNote": format_note,
                "resolution": resolution,
                "width": width,
                "height": height,
                "shortEdge": short_px if short_px > 0 else None,
                "aspectRatio": aspect_ratio,
                "fps": fps,
                "vcodec": vcodec,
                "acodec": acodec,
                "audioSampleRate": audio_sample_rate,
                "audioChannels": audio_channels,
                "vbr": vbr,
                "abr": abr,
                "tbr": tbr,
                "filesize": filesize,
                "filesizeApprox": filesize_approx,
                "sizeBytes": size_bytes,
                "sizeEstimated": size_estimated,
                "sizeSource": size_source,
                "ext": ext,
                "protocol": protocol,
                "dynamicRange": dynamic_range,
                "qualityEstimate": quality_estimate,
                "hasVideo": has_v,
                "hasAudio": has_a,
                "isAudioOnly": is_audio_only,
                "watermarked": watermarked,
            }
        )

    progressive_videos = [f for f in detailed if f["hasVideo"] and f["hasAudio"]]
    video_only = [f for f in detailed if f["hasVideo"] and not f["hasAudio"]]
    audio_only = [f for f in detailed if f["isAudioOnly"]]
    can_mux = has_ffmpeg or native_muxer_available
    usable_videos = list(progressive_videos) + (list(video_only) if (can_mux and audio_only) else [])
    if not usable_videos and video_only:
        # Source genuinely only has silent video tracks
        usable_videos = list(video_only)

    def _video_sort_key(f: Dict[str, Any]) -> Tuple[int, int, int, float, float]:
        prog = 1 if (f["hasVideo"] and f["hasAudio"]) else 0
        no_wm = 0 if f["watermarked"] else 1
        px = int(f.get("shortEdge") or 0)
        tbr_v = float(f.get("tbr") or f.get("vbr") or 0.0)
        fps_v = float(f.get("fps") or 0.0)
        return (no_wm, prog, px, tbr_v, fps_v)

    def _to_option(
        option_id: str,
        label: str,
        tier: str,
        src: Dict[str, Any],
    ) -> Dict[str, Any]:
        is_audio = bool(src.get("isAudioOnly"))
        size_bytes = int(src.get("sizeBytes") or 0)
        bitrate = src.get("abr") if is_audio else (src.get("tbr") or src.get("vbr"))
        return {
            "formatId": option_id,
            "rawFormatId": src["formatId"],
            "tier": tier,
            "label": label,
            "container": src["ext"],
            "width": src.get("width") or 0,
            "height": src.get("height") or 0,
            "resolution": src.get("resolution"),
            "aspectRatio": src.get("aspectRatio"),
            "fps": src.get("fps"),
            "vcodec": src.get("vcodec"),
            "acodec": src.get("acodec"),
            "audioSampleRate": src.get("audioSampleRate"),
            "audioChannels": src.get("audioChannels"),
            "protocol": src.get("protocol"),
            "dynamicRange": src.get("dynamicRange"),
            "formatNote": src.get("formatNote"),
            "watermarked": bool(src.get("watermarked")),
            "bitrateKbps": int(round(float(bitrate))) if bitrate else 0,
            "sizeBytes": size_bytes,
            "sizeEstimated": bool(src.get("sizeEstimated", True)),
            "sizeSource": src.get("sizeSource", "unknown"),
            "hasVideo": bool(src.get("hasVideo")),
            "hasAudio": bool(src.get("hasAudio")),
            "isAudioOnly": is_audio,
            "requiresMuxing": bool(src.get("hasVideo") and not src.get("hasAudio") and audio_only),
        }

    options: List[Dict[str, Any]] = []
    if usable_videos:
        ranked = sorted(usable_videos, key=_video_sort_key, reverse=True)
        best = ranked[0]
        best_res = f"{best['shortEdge']}p" if best.get("shortEdge") else (best.get("resolution") or "Original")
        wm_tag = " · WM" if best.get("watermarked") else ""
        options.append(
            _to_option("tiktok_best", f"Terbaik ({best_res}{wm_tag})", "BEST", best)
        )

        if len(ranked) >= 3:
            mid = ranked[len(ranked) // 2]
            if mid["formatId"] != best["formatId"]:
                mid_res = f"{mid['shortEdge']}p" if mid.get("shortEdge") else (mid.get("resolution") or "Mid")
                mid_wm = " · WM" if mid.get("watermarked") else ""
                options.append(
                    _to_option("tiktok_medium", f"Menengah ({mid_res}{mid_wm})", "MEDIUM", mid)
                )

        if len(ranked) >= 2:
            low = ranked[-1]
            if low["formatId"] != best["formatId"]:
                low_res = f"{low['shortEdge']}p" if low.get("shortEdge") else (low.get("resolution") or "Low")
                low_wm = " · WM" if low.get("watermarked") else ""
                options.append(
                    _to_option("tiktok_low", f"Rendah ({low_res}{low_wm})", "LOW", low)
                )

    if audio_only:
        best_audio = max(audio_only, key=lambda f: float(f.get("abr") or f.get("tbr") or 0.0))
        abr_label = f" (~{int(round(best_audio['abr']))} kbps)" if best_audio.get("abr") else ""
        options.append(
            _to_option("audio_m4a", f"Audio Only{abr_label}", "AUDIO", best_audio)
        )
    elif progressive_videos:
        src_for_audio = max(progressive_videos, key=lambda f: float(f.get("abr") or f.get("tbr") or 0.0))
        audio_opt = _to_option("audio_m4a", "Audio Only (M4A)", "AUDIO", src_for_audio)
        audio_opt["isAudioOnly"] = True
        audio_opt["hasVideo"] = False
        audio_opt["container"] = "m4a"
        options.append(audio_opt)

    # Expose manual selection options strictly for formats actually returned
    seen_manual = set()
    for fmt in detailed:
        raw_fid = fmt["formatId"]
        if not _SAFE_FORMAT_ID_RE.match(raw_fid) or raw_fid in seen_manual:
            continue
        seen_manual.add(raw_fid)
        parts = []
        if fmt.get("qualityEstimate"):
            parts.append(str(fmt["qualityEstimate"]))
        if fmt.get("fps"):
            fps_val = fmt["fps"]
            parts.append(f"{int(round(fps_val))} fps" if abs(fps_val - round(fps_val)) < 0.05 else f"{fps_val:.1f} fps")
        ext_val = fmt.get("ext") or fmt.get("container")
        if ext_val:
            parts.append(str(ext_val).upper())
        if fmt.get("hasVideo") and fmt.get("hasAudio"):
            parts.append("Video + Audio")
        elif fmt.get("hasVideo"):
            parts.append("Video Only")
        elif fmt.get("isAudioOnly"):
            parts.append("Audio Only")
        manual_label = " · ".join(parts) if parts else str(fmt.get("qualityEstimate") or "Media")
        options.append(
            _to_option(f"fmt:{raw_fid}", manual_label, "MANUAL", fmt)
        )

    return detailed, options


def build_tiktok_format_selector_hasyim56(format_id: str, has_ffmpeg: bool = False) -> str:
    """Build policy-compliant yt-dlp format selector for TikTok presets or manual format IDs."""
    raw = (format_id or "tiktok_best").strip()
    lower = raw.lower()

    if lower.startswith("fmt:"):
        manual_id = raw[4:].strip()
        if not _SAFE_FORMAT_ID_RE.match(manual_id):
            raise Hasyim56EngineError(
                "FORMAT_UNAVAILABLE",
                "ID format manual TikTok tidak valid.",
                retryable=False,
                stage="VALIDATING",
            )
        if has_ffmpeg:
            return f"{manual_id}+bestaudio/{manual_id}"
        return manual_id

    if lower == "tiktok_best" or lower == "hd_1080p":
        if has_ffmpeg:
            return "bestvideo[ext=mp4]+bestaudio[ext=m4a]/bestvideo*+bestaudio/best[ext=mp4]/best"
        return "best[vcodec!=none][acodec!=none][ext=mp4]/best[vcodec!=none][acodec!=none]/best"

    if lower == "tiktok_medium" or lower == "sd_720p":
        if has_ffmpeg:
            return (
                "bestvideo[height<=720][ext=mp4]+bestaudio[ext=m4a]/"
                "best[height<=720][vcodec!=none][acodec!=none][ext=mp4]/"
                "best[width<=720][vcodec!=none][acodec!=none][ext=mp4]/"
                "best[vcodec!=none][acodec!=none]/best"
            )
        return (
            "best[height<=720][vcodec!=none][acodec!=none][ext=mp4]/"
            "best[width<=720][vcodec!=none][acodec!=none][ext=mp4]/"
            "best[vcodec!=none][acodec!=none]/best"
        )

    if lower == "tiktok_low" or lower == "video_lowest":
        if has_ffmpeg:
            return (
                "worstvideo[vcodec!=none][ext=mp4]+worstaudio[ext=m4a]/"
                "worst[vcodec!=none][acodec!=none][ext=mp4]/"
                "worst[vcodec!=none][acodec!=none]/worst"
            )
        return "worst[vcodec!=none][acodec!=none][ext=mp4]/worst[vcodec!=none][acodec!=none]/worst"

    if lower == "audio_m4a" or lower.startswith("audio_"):
        return "bestaudio[ext=m4a]/bestaudio/best"

    return "best[vcodec!=none][acodec!=none][ext=mp4]/best[vcodec!=none][acodec!=none]/best"


def select_tiktok_adaptive_candidates_hasyim56(
    available_formats: List[Dict[str, Any]],
    format_id: str,
    has_ffmpeg: bool = False,
    native_muxer_available: bool = False,
) -> Tuple[List[str], Optional[str]]:
    """Resolve TikTok format candidates strictly from actually returned formats."""
    detailed, options = inspect_tiktok_formats_hasyim56(
        {"formats": available_formats or []},
        has_ffmpeg=has_ffmpeg,
        native_muxer_available=native_muxer_available,
    )
    if not detailed:
        return [], "FORMAT_UNAVAILABLE"

    raw = (format_id or "tiktok_best").strip()
    lower = raw.lower()

    if lower.startswith("fmt:"):
        target_id = raw[4:].strip()
        match = next((f for f in detailed if f["formatId"] == target_id), None)
        if not match:
            return [], "FORMAT_UNAVAILABLE"
        if match["hasVideo"] and not match["hasAudio"]:
            has_audio_track = any(f["isAudioOnly"] for f in detailed)
            if has_audio_track and has_ffmpeg:
                return [f"{target_id}+bestaudio", target_id], None
            if has_audio_track and native_muxer_available:
                return [], "NATIVE_MUX_REQUIRED"
        return [target_id], None

    matched_opt = next((o for o in options if o["formatId"].lower() == lower), None)
    if matched_opt and matched_opt.get("rawFormatId"):
        rid = str(matched_opt["rawFormatId"])
        if matched_opt.get("requiresMuxing"):
            if has_ffmpeg:
                return [f"{rid}+bestaudio", "bestvideo*+bestaudio/best"], None
            if native_muxer_available:
                return [], "NATIVE_MUX_REQUIRED"
            return [], "FFMPEG_UNAVAILABLE"
        return [rid, build_tiktok_format_selector_hasyim56(format_id, has_ffmpeg=has_ffmpeg)], None

    if lower in ("tiktok_best", "tiktok_medium", "tiktok_low"):
        videos = [f for f in detailed if f["hasVideo"]]
        if not videos:
            return [], "FORMAT_UNAVAILABLE"
        ranked = sorted(
            videos,
            key=lambda f: (0 if f["watermarked"] else 1, 1 if f["hasAudio"] else 0, int(f.get("shortEdge") or 0), float(f.get("tbr") or 0.0)),
            reverse=True,
        )
        pick = ranked[0] if lower == "tiktok_best" else (ranked[len(ranked) // 2] if lower == "tiktok_medium" else ranked[-1])
        return [pick["formatId"], build_tiktok_format_selector_hasyim56(format_id, has_ffmpeg=has_ffmpeg)], None

    return [build_tiktok_format_selector_hasyim56(format_id, has_ffmpeg=has_ffmpeg)], None


def sanitize_tiktok_filename_hasyim56(
    title: Optional[str],
    video_id: str,
    ext: str = "mp4",
    existing_dir: Optional[str] = None,
    max_title_len: int = 48,
) -> str:
    """
    Build a filesystem-safe TikTok filename from sanitized title + video ID,
    appending _2, _3, ... when duplicates already exist in existing_dir.
    """
    safe_ext = re.sub(r"[^a-zA-Z0-9]", "", (ext or "mp4")).lower() or "mp4"
    safe_id = re.sub(r"[^a-zA-Z0-9_-]", "", (video_id or "media")).strip("._-") or "media"
    raw_title = (title or "").strip()
    slug = _SAFE_SLUG_RE.sub("_", raw_title).strip("_").lower()
    if len(slug) > max_title_len:
        slug = slug[:max_title_len].rstrip("_")
    base = f"tiktok_{slug}_{safe_id}" if slug else f"tiktok_{safe_id}"
    candidate = f"{base}.{safe_ext}"
    if not existing_dir or not os.path.isdir(existing_dir):
        return candidate

    counter = 2
    while os.path.exists(os.path.join(existing_dir, candidate)):
        candidate = f"{base}_{counter}.{safe_ext}"
        counter += 1
        if counter > 999:
            break
    return candidate


def build_tiktok_final_file_info_hasyim56(
    file_path: str,
    info: Optional[Dict[str, Any]] = None,
    actual_ext: Optional[str] = None,
    mime_type: Optional[str] = None,
) -> Dict[str, Any]:
    """
    Inspect the finalized downloaded file separately from inspected metadata.
    Rejects temporary files (.part/.ytdl/.tmp), empty files, and HTML error payloads.
    """
    info_dict = info if isinstance(info, dict) else {}
    resolved_path = os.path.abspath(file_path) if file_path else ""
    file_name = os.path.basename(resolved_path) if resolved_path else ""
    ext = (actual_ext or os.path.splitext(file_name)[1].lstrip(".") or "").lower()
    resolved_mime = mime_type or mimetypes.guess_type(file_name)[0] or (
        "audio/mp4" if ext == "m4a" else ("video/mp4" if ext == "mp4" else "application/octet-stream")
    )

    width = _clean_int(info_dict.get("width"))
    height = _clean_int(info_dict.get("height"))
    resolution = f"{width}x{height}" if (width and height) else _clean_str(info_dict.get("resolution"))
    vcodec = _clean_str(info_dict.get("vcodec"))
    acodec = _clean_str(info_dict.get("acodec"))
    duration_sec = _clean_float(info_dict.get("duration"))
    duration_formatted = format_duration_human_hasyim56(duration_sec)

    valid = True
    message = "File valid"
    file_size = 0

    if not resolved_path or not os.path.isfile(resolved_path):
        valid = False
        message = "File final tidak ditemukan."
    elif is_temp_download_file_hasyim56(resolved_path):
        valid = False
        message = "File masih berupa file sementara (.part/.ytdl/.tmp)."
    else:
        file_size = os.path.getsize(resolved_path)
        if file_size <= 0:
            valid = False
            message = "Ukuran file hasil download 0 byte."
        else:
            try:
                with open(resolved_path, "rb") as fh:
                    head = fh.read(64).lstrip().lower()
                if any(head.startswith(prefix) for prefix in _HTML_PREFIXES):
                    valid = False
                    message = "Server mengembalikan halaman HTML, bukan file media valid."
            except OSError as exc:
                valid = False
                message = f"Gagal membaca file final: {redact_tiktok_sensitive_text_hasyim56(str(exc))}"

    return {
        "filePath": resolved_path,
        "fileName": file_name,
        "sizeBytes": file_size,
        "extension": ext,
        "mimeType": resolved_mime,
        "resolution": resolution,
        "width": width,
        "height": height,
        "videoCodec": vcodec,
        "audioCodec": acodec,
        "durationSec": duration_sec,
        "durationFormatted": duration_formatted,
        "valid": valid,
        "validationMessage": message,
    }


def classify_tiktok_exception_hasyim56(exc: BaseException, stage: str = "PROCESSING") -> Hasyim56EngineError:
    """Classify TikTok yt-dlp exceptions with TikTok-specific redaction and safe error mapping."""
    base = classify_ytdlp_exception_hasyim56(exc, stage=stage)
    safe_msg = redact_tiktok_sensitive_text_hasyim56(base.message)
    lower = safe_msg.lower()

    if base.code == "EXTRACTION_FAILED" and ("status code 0" in lower or "unable to extract webpage video data" in lower):
        return Hasyim56EngineError(
            "EXTRACTION_FAILED",
            "Gagal mengekstrak data video TikTok publik (kemungkinan perubahan struktur halaman atau pembatasan sementara).",
            retryable=True,
            stage=stage,
            error_category="EXTRACTOR_INCOMPATIBLE",
        )
    if base.code == "NO_VIDEO_MEDIA":
        return Hasyim56EngineError(
            "NO_VIDEO_MEDIA",
            "Postingan TikTok ini tidak memiliki stream video yang dapat diunduh (mis. postingan foto/slideshow).",
            retryable=False,
            stage=stage,
            error_category="NO_VIDEO_MEDIA",
        )
    base.message = safe_msg
    return base
