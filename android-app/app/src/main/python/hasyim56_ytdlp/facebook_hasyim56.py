"""Isolated Facebook URL validation, metadata mapping, format inspection, and download helpers for hasyim56 yt-dlp engine."""

from __future__ import annotations

import ipaddress
import mimetypes
import os
import re
from typing import Any, Dict, List, Optional, Tuple
from urllib.parse import parse_qs, unquote, urlparse

from .errors_hasyim56 import (
    Hasyim56EngineError,
    classify_ytdlp_exception_hasyim56,
    redact_sensitive_text_hasyim56,
)
from .tiktok_hasyim56 import (
    format_duration_human_hasyim56,
    is_temp_download_file_hasyim56,
)

FACEBOOK_FOLDER_NAME = "Facebook"

ALLOWED_FACEBOOK_HOSTS = frozenset(
    {
        "facebook.com",
        "www.facebook.com",
        "m.facebook.com",
        "mbasic.facebook.com",
        "web.facebook.com",
        "mobile.facebook.com",
        "touch.facebook.com",
        "fb.watch",
        "www.fb.watch",
        "fb.com",
        "www.fb.com",
    }
)

_FACEBOOK_SHORT_HOSTS = frozenset({"fb.watch", "www.fb.watch"})
_FB_WATCH_CODE_RE = re.compile(r"^/([A-Za-z0-9_-]{4,64})/?$")
_FB_REEL_RE = re.compile(r"^/(?:reel|reels)/([A-Za-z0-9_-]{4,64})/?$", re.IGNORECASE)
_FB_SHARE_RE = re.compile(r"^/share/(?:(v|r)/)?([A-Za-z0-9_-]{4,64})/?$", re.IGNORECASE)
_FB_VIDEOS_DIRECT_RE = re.compile(r"^/videos/(\d{4,32})/?$", re.IGNORECASE)
_FB_USER_VIDEOS_RE = re.compile(
    r"^/([A-Za-z0-9._-]{1,100})/videos/(?:[A-Za-z0-9._%-]+/)?(\d{4,32})/?$",
    re.IGNORECASE,
)
_FB_GROUP_POST_RE = re.compile(
    r"^/groups/([A-Za-z0-9._-]{1,100})/(?:posts|permalink|videos)/(\d{4,32})/?$",
    re.IGNORECASE,
)
_FB_NUMERIC_ID_RE = re.compile(r"^\d{4,32}$")
_FB_SAFE_ID_RE = re.compile(r"^[A-Za-z0-9._-]{1,64}$")
_SAFE_FORMAT_ID_RE = re.compile(r"^[A-Za-z0-9_.-]{1,64}$")
_SAFE_SLUG_RE = re.compile(r"[^a-zA-Z0-9]+")

_FACEBOOK_SECRET_PATTERNS = (
    (
        re.compile(
            r"(?i)([?&])(oh|oe|_nc_ohc|_nc_sid|_nc_ht|_nc_gid|_nc_cat|efg|signature|"
            r"token|access_token|c_user|xs|datr|fr|sb|fb_dtsg|lsd|h|hash)=([^&\s\"'#]+)"
        ),
        r"\1\2=[REDACTED]",
    ),
    (
        re.compile(
            r"(?i)\b(c_user|xs|datr|fr|sb|fb_dtsg|lsd|access_token|_nc_ohc|signature)=([^&\s;\"']+)"
        ),
        r"\1=[REDACTED]",
    ),
)

_HTML_PREFIXES = (
    b"<!doctype html",
    b"<html",
    b"<?xml",
)


def redact_facebook_sensitive_text_hasyim56(text: str) -> str:
    """Redact Facebook signed CDN parameters, tokens, and session cookies."""
    sanitized = redact_sensitive_text_hasyim56(text)
    if not sanitized:
        return ""
    for pattern, repl in _FACEBOOK_SECRET_PATTERNS:
        sanitized = pattern.sub(repl, sanitized)
    return sanitized


def is_facebook_host_hasyim56(host: Optional[str]) -> bool:
    """Return True if host is an allowed official Facebook domain."""
    return (host or "").strip().lower() in ALLOWED_FACEBOOK_HOSTS


def validate_facebook_url_hasyim56(raw_url: str, _depth: int = 0) -> Tuple[str, str, str]:
    """
    Validate and normalize public Facebook video/reel/watch/share URLs for yt-dlp's
    official FacebookIE / FacebookReelIE extractors.

    Blocks non-HTTPS schemes, embedded credentials, IP literals, non-443 ports,
    path traversal, redirect proxies, and unsupported hosts/paths.
    Returns (normalized_url, video_id_or_code, media_type).
    """
    if _depth > 2:
        raise Hasyim56EngineError(
            "INVALID_URL",
            "Nested Facebook embed URL depth exceeded.",
            retryable=False,
            stage="VALIDATING",
        )

    candidate = (raw_url or "").strip()
    if not candidate:
        raise Hasyim56EngineError("INVALID_URL", "URL Facebook tidak boleh kosong.", retryable=False, stage="VALIDATING")

    parsed = urlparse(candidate)
    if parsed.scheme.lower() != "https":
        raise Hasyim56EngineError("INVALID_URL", "Hanya URL Facebook HTTPS yang diizinkan.", retryable=False, stage="VALIDATING")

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

    if host not in ALLOWED_FACEBOOK_HOSTS:
        raise Hasyim56EngineError(
            "INVALID_URL",
            f"Host '{host}' tidak didukung. Hanya domain resmi Facebook yang diizinkan.",
            retryable=False,
            stage="VALIDATING",
        )

    if parsed.port is not None and parsed.port != 443:
        raise Hasyim56EngineError("INVALID_URL", "Hanya port HTTPS standar 443 yang diizinkan.", retryable=False, stage="VALIDATING")

    path = parsed.path or ""
    if ".." in path:
        raise Hasyim56EngineError("INVALID_URL", "Urutan path traversal tidak diizinkan.", retryable=False, stage="VALIDATING")

    query = parse_qs(parsed.query)

    # fb.watch/<code>
    if host in _FACEBOOK_SHORT_HOSTS:
        match = _FB_WATCH_CODE_RE.match(path)
        if match:
            code = match.group(1)
            return f"https://fb.watch/{code}/", code, "VIDEO"
        raise Hasyim56EngineError(
            "INVALID_URL",
            "Format tautan pendek fb.watch tidak valid.",
            retryable=False,
            stage="VALIDATING",
        )

    # /plugins/video.php?href=<encoded_facebook_url>
    if path.lower() in ("/plugins/video.php", "/plugins/video.php/"):
        href_values = query.get("href") or []
        if href_values:
            inner = unquote(href_values[0]).strip()
            return validate_facebook_url_hasyim56(inner, _depth=_depth + 1)
        raise Hasyim56EngineError(
            "INVALID_URL",
            "Parameter href pada URL embed video Facebook tidak ditemukan.",
            retryable=False,
            stage="VALIDATING",
        )

    # /watch/?v=<id> or /watch/live/?v=<id>
    lower_path = path.lower()
    if lower_path in ("/watch", "/watch/", "/watch/live", "/watch/live/"):
        vid = (query.get("v") or [""])[0].strip()
        if _FB_NUMERIC_ID_RE.match(vid):
            if "/live" in lower_path:
                return f"https://www.facebook.com/watch/live/?v={vid}", vid, "VIDEO"
            return f"https://www.facebook.com/watch/?v={vid}", vid, "VIDEO"
        raise Hasyim56EngineError(
            "INVALID_URL",
            "Parameter video ID (?v=) pada tautan Facebook Watch tidak valid.",
            retryable=False,
            stage="VALIDATING",
        )

    # /video.php?v=<id> or /video/video.php?v=<id>
    if lower_path in ("/video.php", "/video/video.php"):
        vid = (query.get("v") or [""])[0].strip()
        if _FB_NUMERIC_ID_RE.match(vid):
            return f"https://www.facebook.com/watch/?v={vid}", vid, "VIDEO"
        raise Hasyim56EngineError(
            "INVALID_URL",
            "Parameter video ID (?v=) pada tautan video.php Facebook tidak valid.",
            retryable=False,
            stage="VALIDATING",
        )

    # /story.php?story_fbid=<id>&id=<uid> or /permalink.php?story_fbid=<id>&id=<uid>
    if lower_path in ("/story.php", "/permalink.php"):
        story_id = (query.get("story_fbid") or [""])[0].strip()
        owner_id = (query.get("id") or [""])[0].strip()
        if _FB_NUMERIC_ID_RE.match(story_id):
            if _FB_SAFE_ID_RE.match(owner_id):
                return f"https://www.facebook.com{lower_path}?story_fbid={story_id}&id={owner_id}", story_id, "VIDEO"
            return f"https://www.facebook.com/watch/?v={story_id}", story_id, "VIDEO"
        raise Hasyim56EngineError(
            "INVALID_URL",
            "Parameter story_fbid pada tautan Facebook tidak valid.",
            retryable=False,
            stage="VALIDATING",
        )

    # /reel/<id> or /reels/<id>
    reel_match = _FB_REEL_RE.match(path)
    if reel_match:
        rid = reel_match.group(1)
        return f"https://www.facebook.com/reel/{rid}", rid, "REEL"

    # /share/v/<code>, /share/r/<code>, /share/<code>
    share_match = _FB_SHARE_RE.match(path)
    if share_match:
        kind = (share_match.group(1) or "").lower()
        code = share_match.group(2)
        if kind == "r":
            return f"https://www.facebook.com/share/r/{code}/", code, "REEL"
        if kind == "v":
            return f"https://www.facebook.com/share/v/{code}/", code, "VIDEO"
        return f"https://www.facebook.com/share/{code}/", code, "VIDEO"

    # /videos/<id>
    direct_videos = _FB_VIDEOS_DIRECT_RE.match(path)
    if direct_videos:
        vid = direct_videos.group(1)
        return f"https://www.facebook.com/videos/{vid}/", vid, "VIDEO"

    # /groups/<gid>/posts/<pid> | permalink | videos
    group_match = _FB_GROUP_POST_RE.match(path)
    if group_match:
        gid, pid = group_match.group(1), group_match.group(2)
        return f"https://www.facebook.com/groups/{gid}/posts/{pid}/", pid, "VIDEO"

    # /<user>/videos/<id> or /<user>/videos/<slug>/<id>
    user_videos = _FB_USER_VIDEOS_RE.match(path)
    if user_videos:
        user, vid = user_videos.group(1), user_videos.group(2)
        if user.lower() not in ("share", "watch", "reel", "reels", "plugins", "login", "groups"):
            return f"https://www.facebook.com/{user}/videos/{vid}/", vid, "VIDEO"

    raise Hasyim56EngineError(
        "INVALID_URL",
        "URL harus mengarah ke video, Watch, Reel, share, atau fb.watch Facebook publik yang didukung.",
        retryable=False,
        stage="VALIDATING",
    )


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


def _is_playable_facebook_format(fmt: Dict[str, Any]) -> bool:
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


def _detect_quality_tier(fmt: Dict[str, Any], has_v: bool, has_a: bool, short_px: int) -> Optional[str]:
    """Infer SD/HD/AUDIO tier strictly from actual yt-dlp format signals."""
    if not has_v and has_a:
        return "AUDIO"
    if not has_v:
        return None
    fid = str(fmt.get("format_id") or "").strip().lower()
    note = str(fmt.get("format_note") or "").strip().lower()
    if short_px >= 720:
        return "HD"
    if re.search(r"(^|[_\-\s])hd([_\-\s]|$)", fid) or re.search(r"\bhd\b", note) or "high definition" in note:
        return "HD"
    if short_px > 0:
        return "SD"
    if re.search(r"(^|[_\-\s])sd([_\-\s]|$)", fid) or re.search(r"\bsd\b", note) or "standard definition" in note:
        return "SD"
    return None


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


def _quality_estimate_label(
    has_v: bool,
    has_a: bool,
    short_px: int,
    quality_tier: Optional[str],
    abr: Optional[float],
) -> str:
    if not has_v and has_a:
        if abr and abr > 0:
            return f"Audio ~{int(round(abr))} kbps"
        return "Audio Only"
    if short_px > 0 and quality_tier in ("HD", "SD"):
        return f"{quality_tier} · {short_px}p"
    if short_px > 0:
        return f"{short_px}p"
    if quality_tier in ("HD", "SD"):
        return quality_tier
    return "Original"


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


def _summarize_available_tiers(detailed_formats: List[Dict[str, Any]]) -> Optional[str]:
    has_hd = any(f.get("qualityTier") == "HD" for f in detailed_formats if f.get("hasVideo"))
    has_sd = any(f.get("qualityTier") == "SD" for f in detailed_formats if f.get("hasVideo"))
    if has_hd and has_sd:
        return "HD & SD"
    if has_hd:
        return "HD"
    if has_sd:
        return "SD"
    return None


def build_facebook_inspection_metadata_hasyim56(
    info: Dict[str, Any],
    raw_info: Optional[Dict[str, Any]],
    original_url: str,
    normalized_url: str,
    fallback_video_id: str,
    detailed_formats: Optional[List[Dict[str, Any]]] = None,
) -> Dict[str, Any]:
    """
    Map genuinely available Facebook yt-dlp extract_info fields into a nullable,
    crash-safe inspection metadata dictionary without fabricating missing values.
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
    extractor = _clean_str(info.get("extractor")) or "facebook"
    extractor_key = _clean_str(info.get("extractor_key")) or "Facebook"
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

    fmts_for_tier = detailed_formats
    if fmts_for_tier is None:
        fmts_for_tier, _ = inspect_facebook_formats_hasyim56(info)
    quality_tier_summary = _summarize_available_tiers(fmts_for_tier)
    has_hd = any(f.get("qualityTier") == "HD" for f in fmts_for_tier if f.get("hasVideo"))
    has_sd = any(f.get("qualityTier") == "SD" for f in fmts_for_tier if f.get("hasVideo"))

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
        "uploader_url",
        "channel_url",
        "display_id",
        "concurrent_view_count",
        "automatic_captions",
    ):
        val = info.get(key)
        if val is not None and val != "" and val != {}:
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
        "qualityTierSummary": quality_tier_summary,
        "hasHd": has_hd,
        "hasSd": has_sd,
        "extraMetadata": extra,
    }


def _facebook_video_codec_compat_rank(fmt: Dict[str, Any]) -> int:
    """Rank video codecs by native Android playback compatibility (higher = safer)."""
    vcodec = str(fmt.get("vcodec") or "").strip().lower()
    if vcodec.startswith(("avc", "h264")):
        return 2
    if vcodec.startswith(("hevc", "h265", "hev", "hvc", "mp4v")):
        return 1
    return 0


def inspect_facebook_formats_hasyim56(
    info: Dict[str, Any],
    has_ffmpeg: bool = False,
    native_muxer_available: bool = False,
) -> Tuple[List[Dict[str, Any]], List[Dict[str, Any]]]:
    """
    Inspect all formats actually returned by yt-dlp's official Facebook extractor.
    Returns (detailed_raw_formats, selectable_quality_options).
    Never invents or assumes SD/HD resolutions not present in `info["formats"]`.
    """
    raw_list = info.get("formats") or []
    duration_sec = _clean_float(info.get("duration"))
    detailed: List[Dict[str, Any]] = []

    for idx, fmt in enumerate(raw_list):
        if not _is_playable_facebook_format(fmt):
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
        quality_tier = _detect_quality_tier(fmt, has_v, has_a, short_px)
        aspect_ratio = _compute_aspect_ratio(width, height, fmt.get("aspect_ratio"))
        quality_estimate = _quality_estimate_label(has_v, has_a, short_px, quality_tier, abr)

        detailed.append(
            {
                "formatId": raw_fid,
                "formatNote": format_note,
                "qualityTier": quality_tier,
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
            }
        )

    progressive_videos = [f for f in detailed if f["hasVideo"] and f["hasAudio"]]
    video_only = [f for f in detailed if f["hasVideo"] and not f["hasAudio"]]
    audio_only = [f for f in detailed if f["isAudioOnly"]]
    can_mux = has_ffmpeg or native_muxer_available
    usable_videos = list(progressive_videos) + (list(video_only) if (can_mux and audio_only) else [])
    if not usable_videos and video_only:
        usable_videos = list(video_only)

    def _tier_rank(tier: Optional[str]) -> int:
        return 2 if tier == "HD" else (1 if tier == "SD" else 0)

    def _codec_compat_rank(f: Dict[str, Any]) -> int:
        return _facebook_video_codec_compat_rank(f)

    def _video_sort_key(f: Dict[str, Any]) -> Tuple[int, int, int, int, float, float]:
        prog = 1 if (f["hasVideo"] and f["hasAudio"]) else 0
        tier_r = _tier_rank(f.get("qualityTier"))
        px = int(f.get("shortEdge") or 0)
        codec_r = _codec_compat_rank(f)
        tbr_v = float(f.get("tbr") or f.get("vbr") or 0.0)
        fps_v = float(f.get("fps") or 0.0)
        return (prog, tier_r, px, codec_r, tbr_v, fps_v)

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
            "qualityTier": src.get("qualityTier"),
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
            "bitrateKbps": int(round(float(bitrate))) if bitrate else 0,
            "sizeBytes": size_bytes,
            "sizeEstimated": bool(src.get("sizeEstimated", True)),
            "sizeSource": src.get("sizeSource", "unknown"),
            "hasVideo": bool(src.get("hasVideo")),
            "hasAudio": bool(src.get("hasAudio")),
            "isAudioOnly": is_audio,
            "requiresMuxing": bool(src.get("hasVideo") and not src.get("hasAudio") and audio_only),
        }

    def _desc(src: Dict[str, Any]) -> str:
        qt = src.get("qualityTier")
        px = src.get("shortEdge")
        if qt in ("HD", "SD") and px:
            return f"{qt} · {px}p"
        if px:
            return f"{px}p"
        if qt in ("HD", "SD"):
            return qt
        return src.get("resolution") or "Original"

    options: List[Dict[str, Any]] = []
    if usable_videos:
        ranked = sorted(usable_videos, key=_video_sort_key, reverse=True)
        best = ranked[0]
        options.append(_to_option("facebook_best", f"Terbaik ({_desc(best)})", "BEST", best))

        hd_candidates = [f for f in ranked if f.get("qualityTier") == "HD"]
        if hd_candidates:
            hd_pick = hd_candidates[0]
            options.append(_to_option("facebook_hd", f"HD ({_desc(hd_pick)})", "HD", hd_pick))

        sd_candidates = [f for f in ranked if f.get("qualityTier") == "SD"]
        if sd_candidates:
            sd_pick = sd_candidates[0]
            options.append(_to_option("facebook_sd", f"SD ({_desc(sd_pick)})", "SD", sd_pick))

        if len(ranked) >= 2:
            low = ranked[-1]
            if low["formatId"] != best["formatId"] and not any(o.get("rawFormatId") == low["formatId"] and o["tier"] == "SD" for o in options):
                options.append(_to_option("facebook_low", f"Rendah ({_desc(low)})", "LOW", low))

    if audio_only:
        best_audio = max(audio_only, key=lambda f: float(f.get("abr") or f.get("tbr") or 0.0))
        abr_label = f" (~{int(round(best_audio['abr']))} kbps)" if best_audio.get("abr") else ""
        options.append(_to_option("audio_m4a", f"Audio Only{abr_label}", "AUDIO", best_audio))
    elif progressive_videos:
        src_for_audio = max(progressive_videos, key=lambda f: float(f.get("abr") or f.get("tbr") or 0.0))
        audio_opt = _to_option("audio_m4a", "Audio Only (M4A)", "AUDIO", src_for_audio)
        audio_opt["isAudioOnly"] = True
        audio_opt["hasVideo"] = False
        audio_opt["container"] = "m4a"
        options.append(audio_opt)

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
        options.append(_to_option(f"fmt:{raw_fid}", manual_label, "MANUAL", fmt))

    return detailed, options


def build_facebook_format_selector_hasyim56(format_id: str, has_ffmpeg: bool = False) -> str:
    """Build policy-compliant yt-dlp format selector for Facebook presets or manual format IDs."""
    raw = (format_id or "facebook_best").strip()
    lower = raw.lower()

    if lower.startswith("fmt:"):
        manual_id = raw[4:].strip()
        if not _SAFE_FORMAT_ID_RE.match(manual_id):
            raise Hasyim56EngineError(
                "FORMAT_UNAVAILABLE",
                "ID format manual Facebook tidak valid.",
                retryable=False,
                stage="VALIDATING",
            )
        if has_ffmpeg:
            return f"{manual_id}+bestaudio/{manual_id}"
        return manual_id

    if lower in ("facebook_hd", "hd_1080p", "video_1080p"):
        if has_ffmpeg:
            return (
                "bestvideo[vcodec^=avc1][ext=mp4]+bestaudio[ext=m4a]/"
                "bestvideo[vcodec^=h264][ext=mp4]+bestaudio[ext=m4a]/"
                "bestvideo[ext=mp4]+bestaudio[ext=m4a]/"
                "hd/best[height>=720][vcodec!=none][acodec!=none][ext=mp4]/"
                "best[vcodec!=none][acodec!=none][ext=mp4]/best"
            )
        return (
            "hd/best[height>=720][vcodec!=none][acodec!=none][ext=mp4]/"
            "best[vcodec!=none][acodec!=none][ext=mp4]/"
            "best[vcodec!=none][acodec!=none]/best"
        )

    if lower in ("facebook_sd", "sd_720p", "video_480p", "video_360p"):
        if has_ffmpeg:
            return (
                "sd/best[height<720][vcodec!=none][acodec!=none][ext=mp4]/"
                "bestvideo[height<720][vcodec^=avc1][ext=mp4]+bestaudio[ext=m4a]/"
                "bestvideo[height<720][vcodec^=h264][ext=mp4]+bestaudio[ext=m4a]/"
                "bestvideo[height<720][ext=mp4]+bestaudio[ext=m4a]/"
                "worst[vcodec!=none][acodec!=none][ext=mp4]/best"
            )
        return (
            "sd/best[height<720][vcodec!=none][acodec!=none][ext=mp4]/"
            "worst[vcodec!=none][acodec!=none][ext=mp4]/"
            "best[vcodec!=none][acodec!=none]/best"
        )

    if lower in ("facebook_low", "video_lowest"):
        if has_ffmpeg:
            return (
                "worstvideo[vcodec!=none][ext=mp4]+worstaudio[ext=m4a]/"
                "sd/worst[vcodec!=none][acodec!=none][ext=mp4]/"
                "worst[vcodec!=none][acodec!=none]/worst"
            )
        return "worst[vcodec!=none][acodec!=none][ext=mp4]/sd/worst[vcodec!=none][acodec!=none]/worst"

    if lower == "audio_m4a" or lower.startswith("audio_"):
        return "bestaudio[ext=m4a]/bestaudio/best"

    if has_ffmpeg:
        return (
            "bestvideo[vcodec^=avc1][ext=mp4]+bestaudio[ext=m4a]/"
            "bestvideo[vcodec^=h264][ext=mp4]+bestaudio[ext=m4a]/"
            "bestvideo[ext=mp4]+bestaudio[ext=m4a]/"
            "bestvideo*+bestaudio/hd/best[ext=mp4]/best"
        )
    return "hd/best[vcodec!=none][acodec!=none][ext=mp4]/best[vcodec!=none][acodec!=none]/sd/best"


def select_facebook_adaptive_candidates_hasyim56(
    available_formats: List[Dict[str, Any]],
    format_id: str,
    has_ffmpeg: bool = False,
    native_muxer_available: bool = False,
) -> Tuple[List[str], Optional[str]]:
    """Resolve Facebook format candidates strictly from actually returned yt-dlp formats."""
    detailed, options = inspect_facebook_formats_hasyim56(
        {"formats": available_formats or []},
        has_ffmpeg=has_ffmpeg,
        native_muxer_available=native_muxer_available,
    )
    if not detailed:
        return [], "FORMAT_UNAVAILABLE"

    raw = (format_id or "facebook_best").strip()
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
            if has_audio_track:
                return [], "FFMPEG_UNAVAILABLE"
        return [target_id], None

    if lower in ("audio_m4a",) or lower.startswith("audio_"):
        audio_only = [f for f in detailed if f["isAudioOnly"]]
        if audio_only:
            best_audio = max(audio_only, key=lambda f: float(f.get("abr") or f.get("tbr") or 0.0))
            return [best_audio["formatId"], "bestaudio[ext=m4a]/bestaudio/best"], None
        progressive = [f for f in detailed if f["hasVideo"] and f["hasAudio"]]
        if progressive:
            return [build_facebook_format_selector_hasyim56(format_id, has_ffmpeg=has_ffmpeg)], None
        return [], "FORMAT_UNAVAILABLE"

    progressive = [f for f in detailed if f["hasVideo"] and f["hasAudio"]]
    video_only = [f for f in detailed if f["hasVideo"] and not f["hasAudio"]]
    audio_only = [f for f in detailed if f["isAudioOnly"]]

    if not progressive and video_only and audio_only and not has_ffmpeg:
        if native_muxer_available:
            return [], "NATIVE_MUX_REQUIRED"
        return [], "FFMPEG_UNAVAILABLE"

    matched_opt = next((o for o in options if o["formatId"].lower() == lower), None)
    if matched_opt and matched_opt.get("rawFormatId"):
        rid = str(matched_opt["rawFormatId"])
        if matched_opt.get("requiresMuxing"):
            if has_ffmpeg:
                return [f"{rid}+bestaudio", "bestvideo*+bestaudio/best"], None
            if native_muxer_available:
                return [], "NATIVE_MUX_REQUIRED"
            return [], "FFMPEG_UNAVAILABLE"
        return [rid, build_facebook_format_selector_hasyim56(format_id, has_ffmpeg=has_ffmpeg)], None

    if lower in ("facebook_best", "facebook_hd", "facebook_sd", "facebook_low"):
        videos = [f for f in detailed if f["hasVideo"]]
        if not videos:
            return [], "FORMAT_UNAVAILABLE"
        ranked = sorted(
            videos,
            key=lambda f: (
                1 if f["hasAudio"] else 0,
                2 if f.get("qualityTier") == "HD" else (1 if f.get("qualityTier") == "SD" else 0),
                int(f.get("shortEdge") or 0),
                _facebook_video_codec_compat_rank(f),
                float(f.get("tbr") or 0.0),
            ),
            reverse=True,
        )
        if lower == "facebook_hd":
            hd_match = next((f for f in ranked if f.get("qualityTier") == "HD"), None)
            if hd_match:
                return [hd_match["formatId"], build_facebook_format_selector_hasyim56(format_id, has_ffmpeg=has_ffmpeg)], None
            return [], "FORMAT_UNAVAILABLE"
        if lower == "facebook_sd":
            sd_match = next((f for f in ranked if f.get("qualityTier") == "SD"), None)
            if sd_match:
                return [sd_match["formatId"], build_facebook_format_selector_hasyim56(format_id, has_ffmpeg=has_ffmpeg)], None
            return [], "FORMAT_UNAVAILABLE"
        pick = ranked[0] if lower == "facebook_best" else ranked[-1]
        return [pick["formatId"], build_facebook_format_selector_hasyim56(format_id, has_ffmpeg=has_ffmpeg)], None

    return [build_facebook_format_selector_hasyim56(format_id, has_ffmpeg=has_ffmpeg)], None


def sanitize_facebook_filename_hasyim56(
    title: Optional[str],
    video_id: str,
    ext: str = "mp4",
    existing_dir: Optional[str] = None,
    max_title_len: int = 48,
) -> str:
    """
    Build a filesystem-safe Facebook filename from sanitized title + video ID,
    appending _2, _3, ... when duplicates already exist in existing_dir.
    """
    safe_ext = re.sub(r"[^a-zA-Z0-9]", "", (ext or "mp4")).lower() or "mp4"
    safe_id = re.sub(r"[^a-zA-Z0-9_-]", "", (video_id or "media")).strip("._-") or "media"
    raw_title = (title or "").strip()
    slug = _SAFE_SLUG_RE.sub("_", raw_title).strip("_").lower()
    if len(slug) > max_title_len:
        slug = slug[:max_title_len].rstrip("_")
    base = f"facebook_{slug}_{safe_id}" if slug else f"facebook_{safe_id}"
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


def _resolve_facebook_mime_type(ext: str, file_name: str) -> str:
    ext_map = {
        "mp4": "video/mp4",
        "m4a": "audio/mp4",
        "mp3": "audio/mpeg",
        "webm": "video/webm",
        "mov": "video/quicktime",
        "mkv": "video/x-matroska",
        "opus": "audio/opus",
        "ogg": "audio/ogg",
        "aac": "audio/aac",
    }
    if ext in ext_map:
        return ext_map[ext]
    guessed = mimetypes.guess_type(file_name)[0]
    return guessed or "application/octet-stream"


def build_facebook_final_file_info_hasyim56(
    file_path: str,
    info: Optional[Dict[str, Any]] = None,
    actual_ext: Optional[str] = None,
    mime_type: Optional[str] = None,
) -> Dict[str, Any]:
    """
    Inspect the finalized downloaded file separately from inspected metadata.
    Rejects temporary files (.part/.ytdl/.tmp/.aria2), empty files, and HTML error payloads.
    """
    info_dict = info if isinstance(info, dict) else {}
    resolved_path = os.path.abspath(file_path) if file_path else ""
    file_name = os.path.basename(resolved_path) if resolved_path else ""
    ext = (actual_ext or os.path.splitext(file_name)[1].lstrip(".") or "").lower()
    resolved_mime = mime_type or _resolve_facebook_mime_type(ext, file_name)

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
        message = "File final Facebook tidak ditemukan."
    elif is_temp_download_file_hasyim56(resolved_path):
        valid = False
        message = "File masih berupa file sementara (.part/.ytdl/.tmp/.aria2)."
    else:
        file_size = os.path.getsize(resolved_path)
        if file_size <= 0:
            valid = False
            message = "Ukuran file hasil download Facebook 0 byte."
        else:
            try:
                with open(resolved_path, "rb") as fh:
                    head = fh.read(64).lstrip().lower()
                if any(head.startswith(prefix) for prefix in _HTML_PREFIXES):
                    valid = False
                    message = "Server mengembalikan halaman HTML, bukan file media Facebook valid."
            except OSError as exc:
                valid = False
                message = f"Gagal membaca file final: {redact_facebook_sensitive_text_hasyim56(str(exc))}"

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


def classify_facebook_exception_hasyim56(exc: BaseException, stage: str = "PROCESSING") -> Hasyim56EngineError:
    """Classify Facebook yt-dlp exceptions with Facebook-specific redaction and safe error mapping."""
    base = classify_ytdlp_exception_hasyim56(exc, stage=stage)
    safe_msg = redact_facebook_sensitive_text_hasyim56(base.message)
    lower = safe_msg.lower()

    if base.code == "ACCESS_DENIED" and base.error_category == "AUTH_REQUIRED":
        return Hasyim56EngineError(
            "ACCESS_DENIED",
            "Video Facebook memerlukan login atau autentikasi. Konten yang dilindungi tidak dapat diunduh tanpa akses yang sah.",
            retryable=False,
            stage=stage,
            error_category="AUTH_REQUIRED",
            http_status=base.http_status,
        )
    if (
        "this video is only available for registered users" in lower
        or "log in to continue" in lower
        or "you must log in" in lower
        or "must be logged in" in lower
        or "cannot parse data" in lower and "login" in lower
    ):
        return Hasyim56EngineError(
            "ACCESS_DENIED",
            "Video Facebook memerlukan login atau autentikasi. Konten yang dilindungi tidak dapat diunduh tanpa akses yang sah.",
            retryable=False,
            stage=stage,
            error_category="AUTH_REQUIRED",
            http_status=base.http_status,
        )
    if base.code == "ACCESS_DENIED" and base.error_category == "PRIVATE_CONTENT":
        return Hasyim56EngineError(
            "ACCESS_DENIED",
            "Video Facebook bersifat privat atau terbatas dan tidak dapat diakses tanpa izin yang sah.",
            retryable=False,
            stage=stage,
            error_category="PRIVATE_CONTENT",
            http_status=base.http_status,
        )
    if base.code == "NO_VIDEO_MEDIA":
        return Hasyim56EngineError(
            "NO_VIDEO_MEDIA",
            "Postingan Facebook ini tidak memiliki stream video yang dapat diunduh.",
            retryable=False,
            stage=stage,
            error_category="NO_VIDEO_MEDIA",
        )
    if base.code == "EXTRACTION_FAILED" or "cannot parse data" in lower:
        return Hasyim56EngineError(
            "EXTRACTION_FAILED",
            "Gagal mengekstrak data video Facebook publik (kemungkinan perubahan struktur halaman Facebook atau pembatasan sementara).",
            retryable=True,
            stage=stage,
            error_category="EXTRACTOR_INCOMPATIBLE",
        )
    base.message = safe_msg
    return base
