"""Configuration and compliance defaults for hasyim56 embedded yt-dlp engine."""

from __future__ import annotations

import os
import random
import re
from dataclasses import dataclass
from typing import Any, Dict, List, Optional, Tuple

HASYIM56_PLUGIN_SIGNATURE = "hasyim56"
HASYIM56_ENGINE_ID = "hasyim56-chaquopy-ytdlp-v2"
HASYIM56_DEFAULT_TIMEOUT_SEC = 180
HASYIM56_MAX_RETRIES = 10
HASYIM56_FRAGMENT_RETRIES = 10
HASYIM56_EXTRACTOR_RETRIES = 4
HASYIM56_FILE_ACCESS_RETRIES = 3
HASYIM56_ENGINE_RESUME_RETRIES = 2
HASYIM56_SOCKET_TIMEOUT_SEC = 30
HASYIM56_INSPECT_SOCKET_TIMEOUT_SEC = 12
HASYIM56_INSPECT_TOTAL_DEADLINE_SEC = 28.0
HASYIM56_INSPECT_MAX_RETRIES = 1
HASYIM56_INSPECT_PROBE_MAX_URLS = 4
HASYIM56_INSPECT_PROBE_DEADLINE_SEC = 4.5
HASYIM56_HTTP_CHUNK_SIZE_BYTES = 10 * 1024 * 1024
HASYIM56_CONCURRENT_FRAGMENT_DOWNLOADS = 2
HASYIM56_STREAM_BUFFER_SIZE_BYTES = 64 * 1024
HASYIM56_RETRY_BACKOFF_BASE_SEC = 1.5
HASYIM56_RETRY_BACKOFF_MAX_SEC = 30.0
HASYIM56_RETRY_JITTER_RATIO = 0.25
HASYIM56_MAX_RETRY_AFTER_SEC = 15.0
HASYIM56_MAX_FILESIZE_BYTES = 2 * 1024 * 1024 * 1024

ALLOWED_INSTAGRAM_HOSTS = frozenset(
    {
        "instagram.com",
        "www.instagram.com",
        "m.instagram.com",
        "instagr.am",
        "www.instagr.am",
    }
)

ALLOWED_YOUTUBE_HOSTS = frozenset(
    {
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "music.youtube.com",
        "youtu.be",
        "www.youtu.be",
        "youtube-nocookie.com",
        "www.youtube-nocookie.com",
    }
)

YOUTUBE_FOLDER_NAME = "Youtube"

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

TIKTOK_FOLDER_NAME = "TikTok"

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

FACEBOOK_FOLDER_NAME = "Facebook"

VIDEO_QUALITY_HEIGHTS: Dict[str, int] = {
    "hd_1080p": 1080,
    "video_1080p": 1080,
    "sd_720p": 720,
    "video_720p": 720,
    "video_480p": 480,
    "video_360p": 360,
    "video_240p": 240,
}

AUDIO_QUALITY_TIERS_KBPS: Tuple[int, ...] = (320, 256, 192, 128, 96, 64)


def compute_retry_backoff_sec_hasyim56(
    attempt: int,
    jitter: bool = False,
    retry_after_sec: Optional[float] = None,
    max_delay_sec: float = HASYIM56_RETRY_BACKOFF_MAX_SEC,
) -> float:
    """Compute bounded exponential backoff delay in seconds for yt-dlp retries."""
    cap = max(0.0, float(max_delay_sec))
    normalized = max(1, int(attempt))
    delay = min(
        cap,
        HASYIM56_RETRY_BACKOFF_BASE_SEC * (2.0 ** (normalized - 1)),
    )
    if retry_after_sec is not None and retry_after_sec > 0:
        effective_cap = max(cap, HASYIM56_MAX_RETRY_AFTER_SEC)
        delay = min(effective_cap, max(delay, float(retry_after_sec)))
    else:
        effective_cap = cap
    if jitter and delay > 0:
        spread = delay * HASYIM56_RETRY_JITTER_RATIO
        delay = max(0.05, delay + random.uniform(-spread, spread))
    return min(effective_cap, delay)


@dataclass(frozen=True)
class Hasyim56RuntimeConfig:
    work_dir: str
    ffmpeg_location: Optional[str] = None
    socket_timeout_sec: int = HASYIM56_SOCKET_TIMEOUT_SEC
    max_filesize_bytes: int = HASYIM56_MAX_FILESIZE_BYTES
    plugin_signature: str = HASYIM56_PLUGIN_SIGNATURE


def resolve_ca_bundle() -> Optional[str]:
    try:
        import certifi  # type: ignore

        ca_path = certifi.where()
        if ca_path and os.path.isfile(ca_path):
            return ca_path
    except Exception:
        pass
    return None


def ensure_ssl_cert_env() -> Optional[str]:
    """Ensure OpenSSL/urllib on Android Chaquopy uses certifi CA roots before yt_dlp imports."""
    ca_bundle = resolve_ca_bundle()
    if ca_bundle:
        existing_ssl = os.environ.get("SSL_CERT_FILE", "")
        if not existing_ssl or not os.path.isfile(existing_ssl):
            os.environ["SSL_CERT_FILE"] = ca_bundle
        existing_req = os.environ.get("REQUESTS_CA_BUNDLE", "")
        if not existing_req or not os.path.isfile(existing_req):
            os.environ["REQUESTS_CA_BUNDLE"] = ca_bundle
    return ca_bundle


def parse_audio_bitrate_from_format_id(format_id: str) -> Optional[int]:
    if format_id == "audio_m4a":
        return None
    match = re.match(r"^audio_(\d+)k$", (format_id or "").strip().lower())
    if match:
        return int(match.group(1))
    return None


def is_audio_format_id(format_id: str) -> bool:
    fid = (format_id or "").strip().lower()
    return fid == "audio_m4a" or parse_audio_bitrate_from_format_id(fid) is not None


def is_playable_format_hasyim56(fmt: Dict[str, Any]) -> bool:
    """Return True if a yt-dlp format entry represents a playable audio/video stream."""
    if not isinstance(fmt, dict):
        return False
    ext = str(fmt.get("ext") or "").strip().lower()
    protocol = str(fmt.get("protocol") or "").strip().lower()
    note = str(fmt.get("format_note") or "").strip().lower()
    if ext == "mhtml" or protocol == "mhtml" or "storyboard" in note:
        return False
    if fmt.get("has_drm") or fmt.get("drm"):
        return False
    vcodec = fmt.get("vcodec")
    acodec = fmt.get("acodec")
    if vcodec == "none" and acodec == "none":
        return False
    return True


def _has_video_track(fmt: Dict[str, Any]) -> bool:
    vcodec = fmt.get("vcodec")
    if vcodec == "none":
        return False
    if vcodec is not None:
        return True
    ext = str(fmt.get("ext") or "").strip().lower()
    return ext not in ("m4a", "mp3", "aac", "ogg", "opus", "wav", "flac")


def _has_audio_track(fmt: Dict[str, Any]) -> bool:
    return fmt.get("acodec") != "none"


def _format_short_edge(fmt: Dict[str, Any]) -> int:
    w = int(fmt.get("width") or 0)
    h = int(fmt.get("height") or 0)
    if w > 0 and h > 0:
        return min(w, h)
    return max(w, h)


def classify_available_formats_hasyim56(
    available_formats: List[Dict[str, Any]],
) -> Tuple[List[Dict[str, Any]], List[Dict[str, Any]], List[Dict[str, Any]]]:
    """Partition playable formats into (progressive, video_only, audio_only)."""
    progressive: List[Dict[str, Any]] = []
    video_only: List[Dict[str, Any]] = []
    audio_only: List[Dict[str, Any]] = []
    for fmt in available_formats or []:
        if not is_playable_format_hasyim56(fmt):
            continue
        has_v = _has_video_track(fmt)
        has_a = _has_audio_track(fmt)
        if has_v and has_a:
            progressive.append(fmt)
        elif has_v and not has_a:
            video_only.append(fmt)
        elif not has_v and has_a:
            audio_only.append(fmt)
    return progressive, video_only, audio_only


def summarize_available_formats_hasyim56(available_formats: List[Dict[str, Any]]) -> str:
    """Return a compact diagnostic summary of actually available streams."""
    progressive, video_only, audio_only = classify_available_formats_hasyim56(available_formats)

    def _describe(items: List[Dict[str, Any]]) -> str:
        if not items:
            return "0"
        sample_tags: List[str] = []
        for fmt in sorted(items, key=_format_short_edge, reverse=True):
            px = _format_short_edge(fmt)
            ext = str(fmt.get("ext") or "unknown").lower()
            tag = f"{px}p/{ext}" if px > 0 else ext
            if tag not in sample_tags:
                sample_tags.append(tag)
            if len(sample_tags) >= 4:
                break
        return f"{len(items)} ({', '.join(sample_tags)})"

    return (
        f"progressive: {_describe(progressive)}, "
        f"video-only: {_describe(video_only)}, "
        f"audio-only: {_describe(audio_only)}"
    )


def build_inspect_format_selector_hasyim56(
    has_ffmpeg: bool,
    platform: str = "instagram",
) -> str:
    """
    Build a non-restrictive selector for metadata-only inspection (skip_download=True)
    so extract_info does not abort on Shorts, adaptive-only, or non-MP4 streams.
    """
    _ = platform
    if has_ffmpeg:
        return "bestvideo*+bestaudio/best/bestvideo/bestaudio"
    return "best/bestvideo/bestaudio"


def _video_codec_mux_rank(fmt: Dict[str, Any]) -> int:
    """Rank video codecs for MP4 container muxing compatibility (higher = better lossless copy)."""
    vcodec = str(fmt.get("vcodec") or "").strip().lower()
    ext = str(fmt.get("ext") or "").strip().lower()
    if vcodec.startswith(("avc", "h264")):
        return 5 if ext == "mp4" else 4
    if vcodec.startswith(("hvc", "hev", "hevc", "h265")):
        return 4 if ext == "mp4" else 3
    if vcodec.startswith("mp4v"):
        return 3
    if vcodec.startswith("vp9"):
        return 2
    if vcodec.startswith(("av01", "av1")):
        return 1
    return 0


def _is_mp4_compatible_audio(fmt: Dict[str, Any]) -> bool:
    ext = str(fmt.get("ext") or "").strip().lower()
    acodec = str(fmt.get("acodec") or "").strip().lower()
    return ext in ("m4a", "mp4", "aac") or acodec.startswith(("mp4a", "aac"))


def pick_separate_stream_pair_hasyim56(
    available_formats: List[Dict[str, Any]],
    format_id: str,
    platform: str = "instagram",
) -> Optional[Tuple[Dict[str, Any], Dict[str, Any]]]:
    """
    Pick the best (video_only, audio_only) stream pair for native Android muxing.
    Prefers MP4/H.264 + M4A/AAC so the muxer can perform fast lossless stream copy,
    falling back to other codecs (VP9/AV1/Opus/Vorbis) that FFmpegKit can transcode.
    """
    _ = platform
    fid = (format_id or "hd_1080p").strip().lower()
    if is_audio_format_id(fid):
        return None
    _, video_only, audio_only = classify_available_formats_hasyim56(available_formats)
    if not video_only or not audio_only:
        return None

    is_lowest = fid == "video_lowest"
    max_height = VIDEO_QUALITY_HEIGHTS.get(fid, 1080)

    def _video_score(fmt: Dict[str, Any]) -> Tuple[int, int, int, int, float]:
        px = _format_short_edge(fmt)
        ext = str(fmt.get("ext") or "").lower()
        mp4_rank = 1 if ext == "mp4" else 0
        codec_rank = _video_codec_mux_rank(fmt)
        tbr = float(fmt.get("tbr") or fmt.get("vbr") or 0.0)
        has_fid = 1 if fmt.get("format_id") else 0
        if is_lowest:
            return (has_fid, 1 if px > 0 else 0, mp4_rank, -px if px > 0 else -999999, -tbr)
        within = 1 if (px > 0 and px <= max_height) else 0
        dist = px if within else -px
        return (has_fid, within, dist, codec_rank * 2 + mp4_rank, tbr)

    def _audio_score(fmt: Dict[str, Any]) -> Tuple[int, int, float]:
        has_fid = 1 if fmt.get("format_id") else 0
        mp4_compat = 1 if _is_mp4_compatible_audio(fmt) else 0
        abr = float(fmt.get("abr") or fmt.get("tbr") or 0.0)
        if is_lowest:
            return (has_fid, mp4_compat, -abr if abr > 0 else -999999.0)
        return (has_fid, mp4_compat, abr)

    picked_v = max(video_only, key=_video_score)
    picked_a = max(audio_only, key=_audio_score)
    return picked_v, picked_a


def select_adaptive_format_candidates_hasyim56(
    available_formats: List[Dict[str, Any]],
    format_id: str,
    has_ffmpeg: bool,
    platform: str = "instagram",
    native_muxer_available: bool = False,
) -> Tuple[List[str], Optional[str]]:
    """
    Build ordered adaptive yt-dlp fallback selectors strictly from actually available formats
    without hardcoding static format IDs.

    Returns (selectors, blocking_error_code) where blocking_error_code is set only when no
    compatible output can be produced safely (e.g. NATIVE_MUX_REQUIRED, FFMPEG_UNAVAILABLE,
    or FORMAT_UNAVAILABLE).
    """
    plat_lower = (platform or "instagram").strip().lower()
    if plat_lower == "tiktok":
        from .tiktok_hasyim56 import select_tiktok_adaptive_candidates_hasyim56

        return select_tiktok_adaptive_candidates_hasyim56(
            available_formats=available_formats,
            format_id=format_id,
            has_ffmpeg=has_ffmpeg,
            native_muxer_available=native_muxer_available,
        )
    if plat_lower == "facebook":
        from .facebook_hasyim56 import select_facebook_adaptive_candidates_hasyim56

        return select_facebook_adaptive_candidates_hasyim56(
            available_formats=available_formats,
            format_id=format_id,
            has_ffmpeg=has_ffmpeg,
            native_muxer_available=native_muxer_available,
        )
    _ = platform
    fid = (format_id or "hd_1080p").strip().lower()
    progressive, video_only, audio_only = classify_available_formats_hasyim56(available_formats)

    candidates: List[str] = []

    def _push(selector: str) -> None:
        cleaned = (selector or "").strip()
        if cleaned and cleaned not in candidates:
            candidates.append(cleaned)

    if is_audio_format_id(fid):
        target_kbps = parse_audio_bitrate_from_format_id(fid)
        if audio_only:
            if target_kbps is not None:
                _push(f"bestaudio[abr<={target_kbps}][ext=m4a]/bestaudio[abr<={target_kbps}]")
            _push("bestaudio[ext=m4a]/bestaudio")
            _push("bestaudio")
        if progressive:
            _push("best[vcodec!=none][acodec!=none]/best")
        if candidates:
            return candidates, None
        return [], "FORMAT_UNAVAILABLE"

    if not progressive and not video_only:
        return [], "FORMAT_UNAVAILABLE"

    is_lowest = fid == "video_lowest"
    max_height = VIDEO_QUALITY_HEIGHTS.get(fid, 1080)

    def _pick_dynamic_format(pool: List[Dict[str, Any]], prefer_mp4: bool = True) -> Optional[Dict[str, Any]]:
        if not pool:
            return None

        def _score(fmt: Dict[str, Any]) -> Tuple[int, int, int, float]:
            px = _format_short_edge(fmt)
            ext = str(fmt.get("ext") or "").lower()
            mp4_rank = 1 if (prefer_mp4 and ext == "mp4") else 0
            if is_lowest:
                return (1 if px > 0 else 0, mp4_rank, -px if px > 0 else -999999, -float(fmt.get("tbr") or 0.0))
            within = 1 if (px > 0 and px <= max_height) else 0
            dist = px if within else -px
            return (within, mp4_rank, dist, float(fmt.get("tbr") or 0.0))

        return max(pool, key=_score)

    if progressive:
        if is_lowest:
            _push("worst[vcodec!=none][acodec!=none][ext=mp4]/worst[vcodec!=none][acodec!=none]/worst")
            _push("worst")
        else:
            _push(
                f"best[height<={max_height}][vcodec!=none][acodec!=none][ext=mp4]/"
                f"best[width<={max_height}][vcodec!=none][acodec!=none][ext=mp4]/"
                f"best[height<={max_height}][vcodec!=none][acodec!=none]/"
                f"best[width<={max_height}][vcodec!=none][acodec!=none]/"
                "best[vcodec!=none][acodec!=none][ext=mp4]/"
                "best[vcodec!=none][acodec!=none]/best"
            )
            _push("best[vcodec!=none][acodec!=none]/best")
            _push("best")
        picked_prog = _pick_dynamic_format(progressive, prefer_mp4=True)
        if picked_prog and picked_prog.get("format_id"):
            _push(str(picked_prog["format_id"]))

    if has_ffmpeg and video_only and audio_only:
        if is_lowest:
            _push("worstvideo+worstaudio/worst")
        else:
            _push(
                f"bestvideo[height<={max_height}]+bestaudio/"
                f"bestvideo[width<={max_height}]+bestaudio/"
                "bestvideo*+bestaudio/best"
            )
        picked_v = _pick_dynamic_format(video_only, prefer_mp4=True)
        picked_a = next(
            (f for f in reversed(audio_only) if str(f.get("ext") or "").lower() in ("m4a", "mp4", "aac")),
            audio_only[-1],
        )
        if picked_v and picked_a and picked_v.get("format_id") and picked_a.get("format_id"):
            _push(f"{picked_v['format_id']}+{picked_a['format_id']}")

    if not progressive and video_only and audio_only and not has_ffmpeg:
        if native_muxer_available:
            return [], "NATIVE_MUX_REQUIRED"
        # Never silently drop audio when only separate adaptive streams exist without FFmpeg.
        return [], "FFMPEG_UNAVAILABLE"

    if not progressive and video_only and not audio_only:
        # Source genuinely contains only silent video track(s).
        if is_lowest:
            _push("worstvideo/bestvideo")
        else:
            _push(f"bestvideo[height<={max_height}]/bestvideo[width<={max_height}]/bestvideo")
        picked_v = _pick_dynamic_format(video_only, prefer_mp4=True)
        if picked_v and picked_v.get("format_id"):
            _push(str(picked_v["format_id"]))

    if candidates:
        return candidates, None
    return [], "FORMAT_UNAVAILABLE"


def build_format_selector_hasyim56(
    format_id: str,
    has_ffmpeg: bool,
    platform: str = "instagram",
) -> str:
    """
    Build deterministic yt-dlp format selector strings with graceful fallback
    across 1080p, 720p, 480p, 360p, 240p, lowest video, and validated audio bitrates.
    """
    plat = (platform or "instagram").strip().lower()
    if plat == "tiktok":
        from .tiktok_hasyim56 import build_tiktok_format_selector_hasyim56

        return build_tiktok_format_selector_hasyim56(format_id, has_ffmpeg=has_ffmpeg)
    if plat == "facebook":
        from .facebook_hasyim56 import build_facebook_format_selector_hasyim56

        return build_facebook_format_selector_hasyim56(format_id, has_ffmpeg=has_ffmpeg)
    fid = (format_id or "hd_1080p").strip().lower()
    is_youtube = plat == "youtube"

    if is_audio_format_id(fid):
        target_kbps = parse_audio_bitrate_from_format_id(fid)
        if target_kbps is not None:
            return (
                f"bestaudio[abr<={target_kbps}][ext=m4a]/"
                f"bestaudio[abr<={target_kbps}]/"
                "bestaudio[ext=m4a]/bestaudio/best"
            )
        return "bestaudio[ext=m4a]/bestaudio/best"

    if fid == "video_lowest":
        if has_ffmpeg:
            if is_youtube:
                return (
                    "worstvideo[vcodec!=none][ext=mp4]+worstaudio[ext=m4a]/"
                    "worstvideo[vcodec!=none]+worstaudio/"
                    "worst[vcodec!=none][acodec!=none][ext=mp4]/"
                    "worst[vcodec!=none][acodec!=none]/"
                    "worst[ext=mp4]/worst"
                )
            return (
                "worstvideo[vcodec!=none][ext=mp4]+worstaudio[ext=m4a]/"
                "worst[vcodec!=none][acodec!=none][ext=mp4]/"
                "worst[ext=mp4]/worst"
            )
        if is_youtube:
            return (
                "worst[vcodec!=none][acodec!=none][ext=mp4]/"
                "worst[vcodec!=none][acodec!=none]/"
                "worst[ext=mp4]/worst"
            )
        return (
            "worst[vcodec!=none][acodec!=none][ext=mp4]/"
            "worst[ext=mp4]/worst"
        )

    max_height = VIDEO_QUALITY_HEIGHTS.get(fid, 1080)
    # Without an external ffmpeg binary on Android, prefer single-file progressive streams
    # (video+audio muxed) so yt-dlp does not fail post-processing.
    # For Instagram portrait 9:16 Reels, check both height<=N and width<=N.
    # For YouTube landscape 16:9 and Shorts 9:16, include mp4/webm/combined fallbacks cleanly.
    if has_ffmpeg:
        if is_youtube:
            return (
                f"bestvideo[height<={max_height}][ext=mp4]+bestaudio[ext=m4a]/"
                f"bestvideo[height<={max_height}]+bestaudio/"
                f"bestvideo[width<={max_height}][ext=mp4]+bestaudio[ext=m4a]/"
                f"bestvideo[width<={max_height}]+bestaudio/"
                f"best[height<={max_height}][ext=mp4]/best[width<={max_height}][ext=mp4]/"
                f"best[height<={max_height}]/best[width<={max_height}]/"
                "best[vcodec!=none][acodec!=none][ext=mp4]/best[ext=mp4]/best/"
                "bestvideo*+bestaudio/bestvideo/bestaudio"
            )
        return (
            f"bestvideo[height<={max_height}][ext=mp4]+bestaudio[ext=m4a]/"
            f"bestvideo[width<={max_height}][ext=mp4]+bestaudio[ext=m4a]/"
            f"best[height<={max_height}][ext=mp4]/best[width<={max_height}][ext=mp4]/"
            f"best[height<={max_height}]/best[width<={max_height}]/"
            "best[vcodec!=none][acodec!=none][ext=mp4]/best[ext=mp4]/best"
        )
    if is_youtube:
        return (
            f"best[height<={max_height}][vcodec!=none][acodec!=none][ext=mp4]/"
            f"best[width<={max_height}][vcodec!=none][acodec!=none][ext=mp4]/"
            f"best[height<={max_height}][vcodec!=none][acodec!=none]/"
            f"best[width<={max_height}][vcodec!=none][acodec!=none]/"
            f"best[height<={max_height}][ext=mp4]/best[width<={max_height}][ext=mp4]/"
            f"best[height<={max_height}]/best[width<={max_height}]/"
            "best[vcodec!=none][acodec!=none][ext=mp4]/"
            "best[vcodec!=none][acodec!=none]/"
            "best[ext=mp4]/best"
        )
    return (
        f"best[height<={max_height}][vcodec!=none][acodec!=none][ext=mp4]/"
        f"best[width<={max_height}][vcodec!=none][acodec!=none][ext=mp4]/"
        f"best[height<={max_height}][ext=mp4]/best[width<={max_height}][ext=mp4]/"
        f"best[height<={max_height}]/best[width<={max_height}]/"
        "best[vcodec!=none][acodec!=none][ext=mp4]/best[ext=mp4]/best"
    )


def build_ydl_options_hasyim56(
    *,
    config: Hasyim56RuntimeConfig,
    format_id: str = "hd_1080p",
    output_template: Optional[str] = None,
    extract_only: bool = False,
    force_ipv4: bool = True,
    platform: str = "instagram",
    extractor_args: Optional[Dict[str, Dict[str, List[str]]]] = None,
) -> Dict[str, object]:
    """Build deterministic, policy-compliant yt-dlp options for Android Chaquopy."""
    ensure_ssl_cert_env()
    has_ffmpeg = bool(config.ffmpeg_location and os.path.isfile(config.ffmpeg_location))
    fmt_selector = (
        build_inspect_format_selector_hasyim56(has_ffmpeg, platform=platform)
        if extract_only
        else build_format_selector_hasyim56(format_id, has_ffmpeg, platform=platform)
    )

    effective_socket_timeout = (
        min(config.socket_timeout_sec, HASYIM56_INSPECT_SOCKET_TIMEOUT_SEC)
        if extract_only
        else config.socket_timeout_sec
    )
    effective_retries = 1 if extract_only else HASYIM56_MAX_RETRIES
    effective_extractor_retries = 1 if extract_only else HASYIM56_EXTRACTOR_RETRIES
    effective_fragment_retries = 1 if extract_only else HASYIM56_FRAGMENT_RETRIES

    opts: Dict[str, object] = {
        "quiet": True,
        "no_warnings": False,
        "noplaylist": True,
        "nocheckcertificate": False,
        "socket_timeout": effective_socket_timeout,
        "retries": effective_retries,
        "extractor_retries": effective_extractor_retries,
        "fragment_retries": effective_fragment_retries,
        "file_access_retries": 1 if extract_only else HASYIM56_FILE_ACCESS_RETRIES,
        "retry_sleep_functions": {
            "http": compute_retry_backoff_sec_hasyim56,
            "fragment": compute_retry_backoff_sec_hasyim56,
            "file_access": compute_retry_backoff_sec_hasyim56,
            "extractor": compute_retry_backoff_sec_hasyim56,
        },
        "max_filesize": config.max_filesize_bytes,
        "format": fmt_selector,
        "restrictfilenames": True,
        "cachedir": False,
        "geo_bypass": False,
        # Strictly do not load desktop browser cookies or bypass authentication/DRM
        "cookiesfrombrowser": None,
        "allow_unplayable_formats": False,
        "skip_download": extract_only,
        "http_headers": {
            "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Accept-Language": "en-US,en;q=0.9",
        },
    }

    if force_ipv4:
        # Force IPv4 (--force-ipv4 equivalent) to avoid broken IPv6 routing stalls on Android ISPs
        opts["source_address"] = "0.0.0.0"

    if config.work_dir and not (output_template and os.path.isabs(output_template)):
        opts["paths"] = {"home": config.work_dir, "temp": config.work_dir}

    if extract_only:
        # Skip active format-URL probing during metadata inspection to avoid multi-socket hangs
        opts["check_formats"] = False
    else:
        # Ensure carousel playlists resolve to a single deterministic artifact for output_template
        opts["playlist_items"] = "1"
        # Resume partial downloads (.part/.ytdl) across retries instead of restarting from byte 0
        opts["continuedl"] = True
        opts["nopart"] = False
        opts["updatetime"] = False
        # Do not silently skip missing fragments to avoid truncated/corrupted long videos
        opts["skip_unavailable_fragments"] = False
        # Split large HTTP GETs into bounded byte-range requests to mitigate YouTube throttling/drops
        opts["http_chunk_size"] = HASYIM56_HTTP_CHUNK_SIZE_BYTES
        # Conservative fragment parallelism suitable for Android memory and socket limits
        opts["concurrent_fragment_downloads"] = HASYIM56_CONCURRENT_FRAGMENT_DOWNLOADS
        opts["buffersize"] = HASYIM56_STREAM_BUFFER_SIZE_BYTES

    if output_template:
        opts["outtmpl"] = output_template

    if has_ffmpeg and config.ffmpeg_location:
        opts["ffmpeg_location"] = config.ffmpeg_location
        if is_audio_format_id(format_id):
            target_kbps = parse_audio_bitrate_from_format_id(format_id) or 128
            opts["postprocessors"] = [
                {
                    "key": "FFmpegExtractAudio",
                    "preferredcodec": "m4a",
                    "preferredquality": str(target_kbps),
                }
            ]
        else:
            opts["merge_output_format"] = "mp4"

    if extractor_args:
        opts["extractor_args"] = extractor_args

    return opts
