"""Unit, integration (mocked), and regression tests for Facebook yt-dlp downloader module."""

import json
import os
import sys
import tempfile
import types
import unittest
from unittest.mock import patch

PYTHON_SRC = os.path.abspath(
    os.path.join(os.path.dirname(__file__), "..", "..", "main", "python")
)
if PYTHON_SRC not in sys.path:
    sys.path.insert(0, PYTHON_SRC)

from hasyim56_ytdlp import (  # noqa: E402
    FACEBOOK_FOLDER_NAME,
    TIKTOK_FOLDER_NAME,
    YOUTUBE_FOLDER_NAME,
    cancel_job_hasyim56,
    detect_platform_from_url_hasyim56,
    inspect_media_hasyim56,
    start_download_hasyim56,
    validate_facebook_url_hasyim56,
    validate_media_url_hasyim56,
)
from hasyim56_ytdlp.adapter_hasyim56 import (  # noqa: E402
    Hasyim56YdlLogger,
    clear_cancel_hasyim56,
    make_progress_hook_hasyim56,
    validate_instagram_url_hasyim56,
    validate_tiktok_url_hasyim56,
    validate_youtube_url_hasyim56,
)
from hasyim56_ytdlp.config_hasyim56 import (  # noqa: E402
    build_format_selector_hasyim56,
    select_adaptive_format_candidates_hasyim56,
)
from hasyim56_ytdlp.engine_hasyim56 import clear_inspect_cache_hasyim56  # noqa: E402
from hasyim56_ytdlp.errors_hasyim56 import Hasyim56CancelledError, Hasyim56EngineError  # noqa: E402
from hasyim56_ytdlp.facebook_hasyim56 import (  # noqa: E402
    build_facebook_final_file_info_hasyim56,
    build_facebook_format_selector_hasyim56,
    build_facebook_inspection_metadata_hasyim56,
    classify_facebook_exception_hasyim56,
    inspect_facebook_formats_hasyim56,
    is_facebook_host_hasyim56,
    redact_facebook_sensitive_text_hasyim56,
    sanitize_facebook_filename_hasyim56,
    select_facebook_adaptive_candidates_hasyim56,
)


def _sample_full_facebook_info(video_id: str = "10153231379946729") -> dict:
    return {
        "id": video_id,
        "title": "Sample Facebook Watch Video!",
        "description": "Deskripsi lengkap untuk video Facebook publik",
        "uploader": "Meta Developers",
        "uploader_id": "19292868552",
        "creator": "Meta Developers",
        "channel": "Meta Developers",
        "channel_id": "19292868552",
        "webpage_url": f"https://www.facebook.com/watch/?v={video_id}",
        "extractor": "facebook",
        "extractor_key": "Facebook",
        "thumbnails": [
            {"url": "https://scontent.xx.fbcdn.net/small.jpg", "width": 320, "height": 180, "preference": 1},
            {"url": "https://scontent.xx.fbcdn.net/large.jpg", "width": 1280, "height": 720, "preference": 2},
        ],
        "upload_date": "20260120",
        "timestamp": 1768867200,
        "duration": 95.2,
        "categories": ["Technology"],
        "tags": ["facebook", "video"],
        "view_count": 250000,
        "like_count": 8400,
        "comment_count": 410,
        "repost_count": 120,
        "availability": "public",
        "aspect_ratio": 1.7777,
        "dynamic_range": "SDR",
        "formats": [
            {
                "format_id": "sd",
                "format_note": "Standard Definition",
                "width": 640,
                "height": 360,
                "fps": 30,
                "vcodec": "h264",
                "acodec": "aac",
                "asr": 44100,
                "audio_channels": 2,
                "vbr": 600.0,
                "abr": 96.0,
                "tbr": 696.0,
                "filesize": 8200000,
                "ext": "mp4",
                "protocol": "https",
                "dynamic_range": "SDR",
            },
            {
                "format_id": "hd",
                "format_note": "High Definition",
                "width": 1280,
                "height": 720,
                "fps": 30,
                "vcodec": "h264",
                "acodec": "aac",
                "asr": 48000,
                "audio_channels": 2,
                "vbr": 1800.0,
                "abr": 128.0,
                "tbr": 1928.0,
                "filesize_approx": 22900000,
                "ext": "mp4",
                "protocol": "https",
                "dynamic_range": "SDR",
            },
            {
                "format_id": "dash_v_1080p",
                "format_note": "DASH video",
                "width": 1920,
                "height": 1080,
                "fps": 60,
                "vcodec": "av01",
                "acodec": "none",
                "vbr": 3200.0,
                "tbr": 3200.0,
                "ext": "mp4",
                "protocol": "https",
                "dynamic_range": "SDR",
            },
            {
                "format_id": "dash_a_128",
                "format_note": "DASH audio",
                "vcodec": "none",
                "acodec": "aac",
                "asr": 48000,
                "audio_channels": 2,
                "abr": 128.0,
                "tbr": 128.0,
                "filesize": 1520000,
                "ext": "m4a",
                "protocol": "https",
            },
            {
                "format_id": "storyboard_0",
                "format_note": "storyboard",
                "ext": "mhtml",
                "protocol": "mhtml",
                "vcodec": "none",
                "acodec": "none",
            },
            {
                "format_id": "drm_720p",
                "width": 1280,
                "height": 720,
                "vcodec": "h264",
                "acodec": "aac",
                "ext": "mp4",
                "has_drm": True,
            },
        ],
    }


def _make_fake_ytdlp(extract_fn=None, download_fn=None):
    fake_mod = types.ModuleType("yt_dlp")

    class FakeYoutubeDL:
        def __init__(self, opts):
            self.opts = opts
            self._last_prepared = ""

        def __enter__(self):
            return self

        def __exit__(self, exc_type, exc, tb):
            return False

        def extract_info(self, url, download=False):
            if download and download_fn is not None:
                info, prepared = download_fn(url, self.opts)
                self._last_prepared = prepared
                return info
            if extract_fn is not None:
                return extract_fn(url, download, self.opts)
            return _sample_full_facebook_info()

        def process_ie_result(self, info, download=False):
            if download and download_fn is not None:
                out_info, prepared = download_fn(info.get("webpage_url", ""), self.opts)
                self._last_prepared = prepared
                return out_info
            return info

        def prepare_filename(self, info):
            return self._last_prepared or self.opts.get("outtmpl", "")

    fake_mod.YoutubeDL = FakeYoutubeDL
    return fake_mod


class FacebookUrlValidationTests(unittest.TestCase):
    def test_valid_facebook_url_variants(self):
        cases = [
            (
                "https://www.facebook.com/watch/?v=10153231379946729&fbclid=ABC123&mibextid=XYZ",
                "https://www.facebook.com/watch/?v=10153231379946729",
                "10153231379946729",
                "VIDEO",
            ),
            (
                "https://m.facebook.com/watch/?v=10153231379946729&ref=share",
                "https://www.facebook.com/watch/?v=10153231379946729",
                "10153231379946729",
                "VIDEO",
            ),
            (
                "https://www.facebook.com/watch/live/?v=10153231379946729&ref=watch_permalink",
                "https://www.facebook.com/watch/live/?v=10153231379946729",
                "10153231379946729",
                "VIDEO",
            ),
            (
                "https://mbasic.facebook.com/video.php?v=10153231379946729",
                "https://www.facebook.com/watch/?v=10153231379946729",
                "10153231379946729",
                "VIDEO",
            ),
            (
                "https://web.facebook.com/story.php?story_fbid=10153231379946729&id=19292868552&mibextid=abc",
                "https://www.facebook.com/story.php?story_fbid=10153231379946729&id=19292868552",
                "10153231379946729",
                "VIDEO",
            ),
            (
                "https://mobile.facebook.com/permalink.php?story_fbid=10153231379946729&id=19292868552",
                "https://www.facebook.com/permalink.php?story_fbid=10153231379946729&id=19292868552",
                "10153231379946729",
                "VIDEO",
            ),
            (
                "https://touch.facebook.com/reel/987654321012345?s=single_unit",
                "https://www.facebook.com/reel/987654321012345",
                "987654321012345",
                "REEL",
            ),
            (
                "https://www.facebook.com/reels/987654321012345/",
                "https://www.facebook.com/reel/987654321012345",
                "987654321012345",
                "REEL",
            ),
            (
                "https://www.facebook.com/share/v/1AbCdEfGhI/",
                "https://www.facebook.com/share/v/1AbCdEfGhI/",
                "1AbCdEfGhI",
                "VIDEO",
            ),
            (
                "https://www.facebook.com/share/r/1ZyXwVuTsR/",
                "https://www.facebook.com/share/r/1ZyXwVuTsR/",
                "1ZyXwVuTsR",
                "REEL",
            ),
            (
                "https://www.facebook.com/share/1ShareCode/",
                "https://www.facebook.com/share/1ShareCode/",
                "1ShareCode",
                "VIDEO",
            ),
            (
                "https://www.facebook.com/MetaDevelopers/videos/10153231379946729/",
                "https://www.facebook.com/MetaDevelopers/videos/10153231379946729/",
                "10153231379946729",
                "VIDEO",
            ),
            (
                "https://www.facebook.com/MetaDevelopers/videos/vb.19292868552/10153231379946729/",
                "https://www.facebook.com/MetaDevelopers/videos/10153231379946729/",
                "10153231379946729",
                "VIDEO",
            ),
            (
                "https://www.facebook.com/videos/10153231379946729",
                "https://www.facebook.com/videos/10153231379946729/",
                "10153231379946729",
                "VIDEO",
            ),
            (
                "https://www.facebook.com/groups/kotlinid/posts/123456789012345/",
                "https://www.facebook.com/groups/kotlinid/posts/123456789012345/",
                "123456789012345",
                "VIDEO",
            ),
            (
                "https://www.facebook.com/plugins/video.php?href=https%3A%2F%2Fwww.facebook.com%2Fwatch%2F%3Fv%3D10153231379946729",
                "https://www.facebook.com/watch/?v=10153231379946729",
                "10153231379946729",
                "VIDEO",
            ),
            (
                "https://fb.watch/abc123XYZ/?mibextid=fbwatch",
                "https://fb.watch/abc123XYZ/",
                "abc123XYZ",
                "VIDEO",
            ),
        ]
        for raw, expected_norm, expected_id, expected_type in cases:
            with self.subTest(raw=raw):
                self.assertEqual(detect_platform_from_url_hasyim56(raw), "facebook")
                norm, vid, mtype = validate_facebook_url_hasyim56(raw)
                self.assertEqual(norm, expected_norm)
                self.assertEqual(vid, expected_id)
                self.assertEqual(mtype, expected_type)
                plat, m_norm, m_vid, m_type = validate_media_url_hasyim56(raw)
                self.assertEqual((plat, m_norm, m_vid, m_type), ("facebook", expected_norm, expected_id, expected_type))

    def test_host_helper_and_rejects_invalid_and_unsafe_facebook_urls(self):
        self.assertTrue(is_facebook_host_hasyim56("www.facebook.com"))
        self.assertTrue(is_facebook_host_hasyim56("fb.watch"))
        self.assertFalse(is_facebook_host_hasyim56("l.facebook.com"))
        self.assertFalse(is_facebook_host_hasyim56("facebook.com.evil.com"))

        invalid = [
            "",
            "http://www.facebook.com/watch/?v=10153231379946729",
            "https://facebook.com.evil.com/watch/?v=10153231379946729",
            "https://l.facebook.com/l.php?u=https://evil.com",
            "https://user:pass@www.facebook.com/watch/?v=10153231379946729",
            "https://127.0.0.1/watch/?v=10153231379946729",
            "https://www.facebook.com:8443/watch/?v=10153231379946729",
            "https://www.facebook.com/user/videos/../../etc/passwd",
            "https://www.facebook.com/MetaDevelopers",
            "https://www.facebook.com/watch/",
            "https://www.facebook.com/watch/?v=notanumber",
            "https://www.facebook.com/plugins/video.php?href=https%3A%2F%2Fevil.com%2Fwatch%2F%3Fv%3D123456",
            "https://fb.watch/",
            "https://www.facebook.com/",
        ]
        for bad in invalid:
            with self.subTest(bad=bad):
                with self.assertRaises(Hasyim56EngineError) as ctx:
                    validate_facebook_url_hasyim56(bad)
                self.assertEqual(ctx.exception.code, "INVALID_URL")


class FacebookMetadataAndFormatTests(unittest.TestCase):
    def test_maps_complete_metadata_and_quality_summary(self):
        info = _sample_full_facebook_info()
        meta = build_facebook_inspection_metadata_hasyim56(
            info=info,
            raw_info=info,
            original_url="https://fb.watch/abc123XYZ/",
            normalized_url="https://fb.watch/abc123XYZ/",
            fallback_video_id="abc123XYZ",
        )
        self.assertEqual(meta["videoId"], "10153231379946729")
        self.assertEqual(meta["title"], "Sample Facebook Watch Video!")
        self.assertEqual(meta["description"], "Deskripsi lengkap untuk video Facebook publik")
        self.assertEqual(meta["uploader"], "Meta Developers")
        self.assertEqual(meta["uploaderId"], "19292868552")
        self.assertEqual(meta["creator"], "Meta Developers")
        self.assertEqual(meta["channel"], "Meta Developers")
        self.assertEqual(meta["channelId"], "19292868552")
        self.assertEqual(meta["extractor"], "facebook")
        self.assertEqual(meta["extractorKey"], "Facebook")
        self.assertEqual(meta["thumbnailUrl"], "https://scontent.xx.fbcdn.net/large.jpg")
        self.assertEqual(meta["thumbnailWidth"], 1280)
        self.assertEqual(meta["thumbnailHeight"], 720)
        self.assertEqual(meta["uploadDate"], "20260120")
        self.assertEqual(meta["timestamp"], 1768867200)
        self.assertEqual(meta["durationSec"], 95.2)
        self.assertEqual(meta["durationFormatted"], "1:35")
        self.assertEqual(meta["categories"], ["Technology"])
        self.assertEqual(meta["tags"], ["facebook", "video"])
        self.assertEqual(meta["viewCount"], 250000)
        self.assertEqual(meta["likeCount"], 8400)
        self.assertEqual(meta["commentCount"], 410)
        self.assertEqual(meta["repostCount"], 120)
        self.assertEqual(meta["availability"], "public")
        self.assertEqual(meta["qualityTierSummary"], "HD & SD")
        self.assertTrue(meta["hasHd"])
        self.assertTrue(meta["hasSd"])
        self.assertEqual(meta["extraMetadata"]["dynamic_range"], "SDR")

    def test_handles_partial_and_null_metadata_safely(self):
        meta = build_facebook_inspection_metadata_hasyim56(
            info={"id": None, "title": None, "duration": None, "tags": None, "view_count": None, "formats": []},
            raw_info=None,
            original_url="https://www.facebook.com/watch/?v=123456789",
            normalized_url="https://www.facebook.com/watch/?v=123456789",
            fallback_video_id="123456789",
        )
        self.assertEqual(meta["videoId"], "123456789")
        self.assertIsNone(meta["title"])
        self.assertIsNone(meta["description"])
        self.assertIsNone(meta["durationSec"])
        self.assertIsNone(meta["durationFormatted"])
        self.assertEqual(meta["categories"], [])
        self.assertEqual(meta["tags"], [])
        self.assertIsNone(meta["viewCount"])
        self.assertIsNone(meta["qualityTierSummary"])
        self.assertFalse(meta["hasHd"])
        self.assertFalse(meta["hasSd"])

    def test_format_inspection_tiers_filters_storyboard_and_drm(self):
        info = _sample_full_facebook_info()
        detailed, options = inspect_facebook_formats_hasyim56(info, has_ffmpeg=False)

        ids = [f["formatId"] for f in detailed]
        self.assertNotIn("storyboard_0", ids)
        self.assertNotIn("drm_720p", ids)
        self.assertEqual(ids, ["sd", "hd", "dash_v_1080p", "dash_a_128"])

        by_id = {f["formatId"]: f for f in detailed}
        self.assertEqual(by_id["sd"]["qualityTier"], "SD")
        self.assertEqual(by_id["sd"]["sizeSource"], "exact")
        self.assertFalse(by_id["sd"]["sizeEstimated"])
        self.assertEqual(by_id["hd"]["qualityTier"], "HD")
        self.assertEqual(by_id["hd"]["sizeSource"], "approx")
        self.assertTrue(by_id["hd"]["sizeEstimated"])
        self.assertEqual(by_id["dash_v_1080p"]["sizeSource"], "bitrate_estimate")
        self.assertTrue(by_id["dash_v_1080p"]["hasVideo"])
        self.assertFalse(by_id["dash_v_1080p"]["hasAudio"])
        self.assertTrue(by_id["dash_a_128"]["isAudioOnly"])

        option_ids = [o["formatId"] for o in options]
        self.assertIn("facebook_best", option_ids)
        self.assertIn("facebook_hd", option_ids)
        self.assertIn("facebook_sd", option_ids)
        self.assertIn("audio_m4a", option_ids)
        self.assertIn("fmt:hd", option_ids)
        self.assertIn("fmt:dash_v_1080p", option_ids)

        best_opt = next(o for o in options if o["formatId"] == "facebook_best")
        self.assertEqual(best_opt["rawFormatId"], "hd")

    def test_sd_only_does_not_invent_hd(self):
        sd_only = {
            "id": "555555555",
            "duration": 20.0,
            "formats": [
                {
                    "format_id": "sd",
                    "width": 640,
                    "height": 360,
                    "vcodec": "h264",
                    "acodec": "aac",
                    "ext": "mp4",
                }
            ],
        }
        detailed, options = inspect_facebook_formats_hasyim56(sd_only)
        meta = build_facebook_inspection_metadata_hasyim56(
            sd_only, sd_only, "https://www.facebook.com/watch/?v=555555555", "https://www.facebook.com/watch/?v=555555555", "555555555", detailed
        )
        self.assertEqual(meta["qualityTierSummary"], "SD")
        self.assertFalse(meta["hasHd"])
        self.assertTrue(meta["hasSd"])
        option_ids = [o["formatId"] for o in options]
        self.assertIn("facebook_sd", option_ids)
        self.assertNotIn("facebook_hd", option_ids)
        cands, err = select_facebook_adaptive_candidates_hasyim56(sd_only["formats"], "facebook_hd")
        self.assertEqual(cands, [])
        self.assertEqual(err, "FORMAT_UNAVAILABLE")

    def test_dash_only_without_ffmpeg_reports_mux_requirement_and_injection_guard(self):
        dash_only = [
            {"format_id": "dash_v", "width": 1280, "height": 720, "vcodec": "h264", "acodec": "none", "ext": "mp4"},
            {"format_id": "dash_a", "vcodec": "none", "acodec": "aac", "ext": "m4a"},
        ]
        cands, err = select_facebook_adaptive_candidates_hasyim56(dash_only, "facebook_best", has_ffmpeg=False, native_muxer_available=False)
        self.assertEqual(cands, [])
        self.assertEqual(err, "FFMPEG_UNAVAILABLE")

        cands_mux, err_mux = select_facebook_adaptive_candidates_hasyim56(dash_only, "facebook_best", has_ffmpeg=False, native_muxer_available=True)
        self.assertEqual(cands_mux, [])
        self.assertEqual(err_mux, "NATIVE_MUX_REQUIRED")

        cands_ff, err_ff = select_facebook_adaptive_candidates_hasyim56(dash_only, "fmt:dash_v", has_ffmpeg=True)
        self.assertIsNone(err_ff)
        self.assertEqual(cands_ff, ["dash_v+bestaudio", "dash_v"])

        with self.assertRaises(Hasyim56EngineError) as ctx:
            build_facebook_format_selector_hasyim56("fmt:bad;rm -rf /")
        self.assertEqual(ctx.exception.code, "FORMAT_UNAVAILABLE")

        self.assertEqual(
            build_format_selector_hasyim56("fmt:hd", has_ffmpeg=False, platform="facebook"),
            "hd",
        )
        cands_manual, err_manual = select_adaptive_format_candidates_hasyim56(
            _sample_full_facebook_info()["formats"],
            "fmt:sd",
            has_ffmpeg=False,
            platform="facebook",
        )
        self.assertIsNone(err_manual)
        self.assertEqual(cands_manual[0], "sd")


class FacebookEngineIntegrationAndSafetyTests(unittest.TestCase):
    def setUp(self):
        clear_inspect_cache_hasyim56()

    def test_filename_sanitization_and_duplicate_avoidance(self):
        with tempfile.TemporaryDirectory() as tmp:
            first = sanitize_facebook_filename_hasyim56("Video Keren!! /\\:*?\"<>|", "10153231379946729", "mp4", tmp)
            self.assertEqual(first, "facebook_video_keren_10153231379946729.mp4")
            with open(os.path.join(tmp, first), "wb") as f:
                f.write(b"data")
            second = sanitize_facebook_filename_hasyim56("Video Keren!! /\\:*?\"<>|", "10153231379946729", "mp4", tmp)
            self.assertEqual(second, "facebook_video_keren_10153231379946729_2.mp4")
            no_title = sanitize_facebook_filename_hasyim56(None, "987654321", "m4a", tmp)
            self.assertEqual(no_title, "facebook_987654321.m4a")

    def test_final_file_info_rejects_temp_empty_html_and_resolves_mime(self):
        with tempfile.TemporaryDirectory() as tmp:
            for suffix in (".part", ".ytdl", ".tmp", ".aria2"):
                temp_path = os.path.join(tmp, f"video.mp4{suffix}")
                with open(temp_path, "wb") as f:
                    f.write(b"partial")
                self.assertFalse(build_facebook_final_file_info_hasyim56(temp_path)["valid"])

            empty = os.path.join(tmp, "empty.mp4")
            open(empty, "wb").close()
            self.assertFalse(build_facebook_final_file_info_hasyim56(empty)["valid"])

            html = os.path.join(tmp, "err.mp4")
            with open(html, "wb") as f:
                f.write(b"<!DOCTYPE html><html><body>Login required</body></html>")
            self.assertFalse(build_facebook_final_file_info_hasyim56(html)["valid"])

            valid_mp4 = os.path.join(tmp, "ok.mp4")
            with open(valid_mp4, "wb") as f:
                f.write(b"\x00\x00\x00\x18ftypmp42" + b"0" * 64)
            info_mp4 = build_facebook_final_file_info_hasyim56(
                valid_mp4,
                {"width": 1280, "height": 720, "vcodec": "h264", "acodec": "aac", "duration": 42.0},
            )
            self.assertTrue(info_mp4["valid"])
            self.assertEqual(info_mp4["mimeType"], "video/mp4")
            self.assertEqual(info_mp4["resolution"], "1280x720")
            self.assertEqual(info_mp4["durationFormatted"], "0:42")

            valid_m4a = os.path.join(tmp, "audio.m4a")
            with open(valid_m4a, "wb") as f:
                f.write(b"\x00\x00\x00\x18ftypM4A " + b"0" * 64)
            self.assertEqual(build_facebook_final_file_info_hasyim56(valid_m4a)["mimeType"], "audio/mp4")

    def test_redacts_facebook_signed_params_tokens_and_cookies(self):
        raw = (
            "GET https://video.xx.fbcdn.net/v/video.mp4?oh=OHSECRET&oe=OESECRET&_nc_ohc=OHC123&"
            "_nc_sid=SID123&_nc_ht=scontent&efg=EFGSECRET&access_token=TOK123&fb_dtsg=DTSG99&lsd=LSD88 "
            "cookie: c_user=1000123; xs=XSSECRET; datr=DATRSECRET; fr=FRSECRET; sb=SBSECRET"
        )
        redacted = redact_facebook_sensitive_text_hasyim56(raw)
        for secret in (
            "OHSECRET",
            "OESECRET",
            "OHC123",
            "SID123",
            "EFGSECRET",
            "TOK123",
            "DTSG99",
            "LSD88",
            "1000123",
            "XSSECRET",
            "DATRSECRET",
            "FRSECRET",
            "SBSECRET",
        ):
            self.assertNotIn(secret, redacted)
        self.assertIn("[REDACTED]", redacted)

        logs = []
        logger = Hasyim56YdlLogger(lambda lvl, msg: logs.append((lvl, msg)))
        logger.warning("URL https://video.fbcdn.net/v?oh=TOPSECRET&c_user=999999")
        self.assertNotIn("TOPSECRET", logs[0][1])
        self.assertNotIn("999999", logs[0][1])

    def test_inspect_and_download_success_mocked(self):
        info = _sample_full_facebook_info()
        events = []

        def fake_download(url, opts):
            out_path = opts["outtmpl"]
            with open(out_path, "wb") as f:
                f.write(b"\x00\x00\x00\x18ftypmp42" + b"F" * 1024)
            for hook in opts.get("progress_hooks", []):
                hook({"status": "downloading", "downloaded_bytes": 512, "total_bytes": 1024, "speed": 4096.0, "eta": 1})
                hook({"status": "finished", "downloaded_bytes": 1024, "total_bytes": 1024})
            return info, out_path

        fake_ytdlp = _make_fake_ytdlp(extract_fn=lambda u, d, o: info, download_fn=fake_download)
        with tempfile.TemporaryDirectory() as tmp:
            with patch.dict(sys.modules, {"yt_dlp": fake_ytdlp}):
                inspect_raw = inspect_media_hasyim56("https://fb.watch/abc123XYZ/", work_dir=tmp)
                inspect_obj = json.loads(inspect_raw)
                self.assertTrue(inspect_obj["ok"])
                self.assertEqual(inspect_obj["platform"], "FACEBOOK")
                self.assertEqual(inspect_obj["targetFolder"], FACEBOOK_FOLDER_NAME)
                self.assertEqual(inspect_obj["postId"], "10153231379946729")
                self.assertIn("facebookMetadata", inspect_obj)
                self.assertEqual(inspect_obj["facebookMetadata"]["qualityTierSummary"], "HD & SD")
                self.assertIn("rawFormats", inspect_obj)
                self.assertIn("qualityOptions", inspect_obj)

                dl_raw = start_download_hasyim56(
                    job_id="fbjob01",
                    url="https://fb.watch/abc123XYZ/",
                    work_dir=tmp,
                    format_id="facebook_best",
                    progress_callback=lambda s: events.append(json.loads(s)),
                )
                dl_obj = json.loads(dl_raw)
                self.assertTrue(dl_obj["ok"])
                self.assertEqual(dl_obj["platform"], "FACEBOOK")
                self.assertEqual(dl_obj["targetFolder"], "Facebook")
                self.assertTrue(dl_obj["fileName"].startswith("facebook_"))
                self.assertTrue(dl_obj["finalFileInfo"]["valid"])
                self.assertEqual(dl_obj["finalFileInfo"]["mimeType"], "video/mp4")
                self.assertIn("facebookMetadata", dl_obj)
                self.assertTrue(any(e.get("speedBytesPerSec") == 4096.0 for e in events))
                self.assertTrue(any(e.get("etaSeconds") == 1 for e in events))

    def test_error_classification_and_cooperative_cancel(self):
        self.assertEqual(classify_facebook_exception_hasyim56(TimeoutError("Read timed out")).code, "TIMEOUT")
        self.assertEqual(classify_facebook_exception_hasyim56(ConnectionError("Connection reset by peer")).code, "NETWORK_ERROR")

        auth_err = classify_facebook_exception_hasyim56(
            RuntimeError("This video is only available for registered users")
        )
        self.assertEqual(auth_err.code, "ACCESS_DENIED")
        self.assertEqual(auth_err.error_category, "AUTH_REQUIRED")
        self.assertFalse(auth_err.retryable)

        login_err = classify_facebook_exception_hasyim56(RuntimeError("Please log in to continue"))
        self.assertEqual(login_err.code, "ACCESS_DENIED")
        self.assertEqual(login_err.error_category, "AUTH_REQUIRED")

        private_err = classify_facebook_exception_hasyim56(RuntimeError("This video is private"))
        self.assertEqual(private_err.code, "ACCESS_DENIED")
        self.assertEqual(private_err.error_category, "PRIVATE_CONTENT")

        no_video_err = classify_facebook_exception_hasyim56(RuntimeError("There is no video in this post"))
        self.assertEqual(no_video_err.code, "NO_VIDEO_MEDIA")

        parse_err = classify_facebook_exception_hasyim56(RuntimeError("Cannot parse data; please report this issue"))
        self.assertEqual(parse_err.code, "EXTRACTION_FAILED")
        self.assertEqual(parse_err.error_category, "EXTRACTOR_INCOMPATIBLE")
        self.assertTrue(parse_err.retryable)

        not_found_err = classify_facebook_exception_hasyim56(RuntimeError("HTTP Error 404: Not Found"))
        self.assertEqual(not_found_err.code, "MEDIA_UNAVAILABLE")

        rate_err = classify_facebook_exception_hasyim56(RuntimeError("HTTP Error 429: Too Many Requests"))
        self.assertEqual(rate_err.code, "RATE_LIMITED")

        job_id = "cancel_fb_01"
        cancel_job_hasyim56(job_id)
        try:
            hook = make_progress_hook_hasyim56(job_id)
            with self.assertRaises(Hasyim56CancelledError):
                hook({"status": "downloading", "downloaded_bytes": 100, "total_bytes": 1000})
        finally:
            clear_cancel_hasyim56(job_id)


class ExistingPlatformsRegressionAfterFacebookTests(unittest.TestCase):
    def test_instagram_youtube_and_tiktok_remain_unchanged(self):
        self.assertEqual(YOUTUBE_FOLDER_NAME, "Youtube")
        self.assertEqual(TIKTOK_FOLDER_NAME, "TikTok")
        self.assertEqual(FACEBOOK_FOLDER_NAME, "Facebook")

        self.assertEqual(detect_platform_from_url_hasyim56("https://www.instagram.com/reel/AbC_123/"), "instagram")
        self.assertEqual(detect_platform_from_url_hasyim56("https://www.youtube.com/watch?v=dQw4w9WgXcQ"), "youtube")
        self.assertEqual(detect_platform_from_url_hasyim56("https://vt.tiktok.com/ZSNxYz123/"), "tiktok")
        self.assertEqual(detect_platform_from_url_hasyim56("https://fb.watch/abc123XYZ/"), "facebook")

        self.assertEqual(
            validate_instagram_url_hasyim56("https://www.instagram.com/reel/AbC_123/"),
            ("https://www.instagram.com/reel/AbC_123/", "AbC_123", "REEL"),
        )
        self.assertEqual(
            validate_youtube_url_hasyim56("https://www.youtube.com/watch?v=dQw4w9WgXcQ"),
            ("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "dQw4w9WgXcQ", "VIDEO"),
        )
        self.assertEqual(
            validate_tiktok_url_hasyim56("https://vt.tiktok.com/ZSNxYz123/"),
            ("https://vt.tiktok.com/ZSNxYz123/", "ZSNxYz123", "VIDEO"),
        )

        self.assertIn("ext=mp4", build_format_selector_hasyim56("hd_1080p", has_ffmpeg=False, platform="instagram"))
        self.assertIn("ext=mp4", build_format_selector_hasyim56("hd_1080p", has_ffmpeg=False, platform="youtube"))
        self.assertIn("vcodec!=none", build_format_selector_hasyim56("tiktok_best", has_ffmpeg=False, platform="tiktok"))


if __name__ == "__main__":
    unittest.main()
