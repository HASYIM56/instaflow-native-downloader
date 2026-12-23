"""Unit, integration (mocked), and regression tests for TikTok yt-dlp downloader module."""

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
    TIKTOK_FOLDER_NAME,
    YOUTUBE_FOLDER_NAME,
    cancel_job_hasyim56,
    detect_platform_from_url_hasyim56,
    inspect_media_hasyim56,
    start_download_hasyim56,
    validate_media_url_hasyim56,
    validate_tiktok_url_hasyim56,
)
from hasyim56_ytdlp.adapter_hasyim56 import (  # noqa: E402
    Hasyim56YdlLogger,
    clear_cancel_hasyim56,
    make_progress_hook_hasyim56,
    validate_instagram_url_hasyim56,
    validate_youtube_url_hasyim56,
)
from hasyim56_ytdlp.config_hasyim56 import (  # noqa: E402
    build_format_selector_hasyim56,
    select_adaptive_format_candidates_hasyim56,
)
from hasyim56_ytdlp.engine_hasyim56 import clear_inspect_cache_hasyim56  # noqa: E402
from hasyim56_ytdlp.errors_hasyim56 import Hasyim56CancelledError, Hasyim56EngineError  # noqa: E402
from hasyim56_ytdlp.tiktok_hasyim56 import (  # noqa: E402
    build_tiktok_final_file_info_hasyim56,
    build_tiktok_format_selector_hasyim56,
    build_tiktok_inspection_metadata_hasyim56,
    classify_tiktok_exception_hasyim56,
    format_duration_human_hasyim56,
    inspect_tiktok_formats_hasyim56,
    is_temp_download_file_hasyim56,
    redact_tiktok_sensitive_text_hasyim56,
    sanitize_tiktok_filename_hasyim56,
    select_tiktok_adaptive_candidates_hasyim56,
)


def _sample_full_tiktok_info(video_id: str = "7106594312292453675") -> dict:
    return {
        "id": video_id,
        "title": "Sample Viral Dance! #fyp",
        "description": "Caption lengkap untuk video TikTok publik #dance #fyp",
        "uploader": "kreator_hebat",
        "uploader_id": "1234567890",
        "creator": "Kreator Hebat",
        "channel": "kreator_hebat",
        "channel_id": "MS4wLjABAAAAexample",
        "webpage_url": f"https://www.tiktok.com/@kreator_hebat/video/{video_id}",
        "extractor": "TikTok",
        "extractor_key": "TikTok",
        "thumbnails": [
            {"url": "https://p16-sign.tiktokcdn.com/small.jpg", "width": 320, "height": 568, "preference": 1},
            {"url": "https://p16-sign.tiktokcdn.com/large.jpg", "width": 720, "height": 1280, "preference": 2},
        ],
        "upload_date": "20260115",
        "timestamp": 1768435200,
        "duration": 65.4,
        "categories": ["Entertainment"],
        "tags": ["dance", "fyp", "tiktok"],
        "view_count": 150000,
        "like_count": 12400,
        "comment_count": 320,
        "repost_count": 88,
        "availability": "public",
        "track": "Original Sound",
        "artist": "Kreator Hebat",
        "aspect_ratio": 0.5625,
        "dynamic_range": "SDR",
        "formats": [
            {
                "format_id": "download_wm",
                "format_note": "watermarked",
                "width": 576,
                "height": 1024,
                "fps": 30,
                "vcodec": "h264",
                "acodec": "aac",
                "asr": 44100,
                "audio_channels": 2,
                "vbr": 800.0,
                "abr": 96.0,
                "tbr": 896.0,
                "filesize": 7300000,
                "ext": "mp4",
                "protocol": "https",
                "dynamic_range": "SDR",
            },
            {
                "format_id": "bytevc1_720p_nowm",
                "format_note": "no watermark",
                "width": 720,
                "height": 1280,
                "fps": 30,
                "vcodec": "hevc",
                "acodec": "aac",
                "asr": 44100,
                "audio_channels": 2,
                "vbr": 1200.0,
                "abr": 128.0,
                "tbr": 1328.0,
                "filesize_approx": 10800000,
                "ext": "mp4",
                "protocol": "https",
                "dynamic_range": "HDR10",
            },
            {
                "format_id": "h264_1080p_nowm",
                "format_note": "no watermark",
                "width": 1080,
                "height": 1920,
                "fps": 60,
                "vcodec": "h264",
                "acodec": "aac",
                "asr": 48000,
                "audio_channels": 2,
                "vbr": 2400.0,
                "abr": 128.0,
                "tbr": 2528.0,
                "ext": "mp4",
                "protocol": "https",
                "dynamic_range": "SDR",
            },
            {
                "format_id": "audio_128",
                "format_note": "audio only",
                "vcodec": "none",
                "acodec": "aac",
                "asr": 44100,
                "audio_channels": 2,
                "abr": 128.0,
                "tbr": 128.0,
                "filesize": 1040000,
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
            return _sample_full_tiktok_info()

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


class TikTokUrlValidationTests(unittest.TestCase):
    def test_valid_tiktok_url_variants(self):
        cases = [
            (
                "https://www.tiktok.com/@kreator/video/7106594312292453675?is_from_webapp=1&sender_device=pc",
                "https://www.tiktok.com/@kreator/video/7106594312292453675",
                "7106594312292453675",
                "VIDEO",
            ),
            (
                "https://m.tiktok.com/v/7106594312292453675.html",
                "https://www.tiktok.com/video/7106594312292453675",
                "7106594312292453675",
                "VIDEO",
            ),
            (
                "https://www.tiktok.com/embed/v2/7106594312292453675",
                "https://www.tiktok.com/embed/v2/7106594312292453675",
                "7106594312292453675",
                "VIDEO",
            ),
            (
                "https://www.tiktok.com/@kreator/photo/7200000000000000001",
                "https://www.tiktok.com/@kreator/photo/7200000000000000001",
                "7200000000000000001",
                "IMAGE",
            ),
            (
                "https://vm.tiktok.com/ZM8AbCdEf/",
                "https://vm.tiktok.com/ZM8AbCdEf/",
                "ZM8AbCdEf",
                "VIDEO",
            ),
            (
                "https://vt.tiktok.com/ZSNxYz123/",
                "https://vt.tiktok.com/ZSNxYz123/",
                "ZSNxYz123",
                "VIDEO",
            ),
            (
                "https://www.tiktok.com/t/ZT8AbCdEf/",
                "https://www.tiktok.com/t/ZT8AbCdEf/",
                "ZT8AbCdEf",
                "VIDEO",
            ),
        ]
        for raw, expected_norm, expected_id, expected_type in cases:
            with self.subTest(raw=raw):
                self.assertEqual(detect_platform_from_url_hasyim56(raw), "tiktok")
                norm, vid, mtype = validate_tiktok_url_hasyim56(raw)
                self.assertEqual(norm, expected_norm)
                self.assertEqual(vid, expected_id)
                self.assertEqual(mtype, expected_type)
                plat, m_norm, m_vid, m_type = validate_media_url_hasyim56(raw)
                self.assertEqual((plat, m_norm, m_vid, m_type), ("tiktok", expected_norm, expected_id, expected_type))

    def test_rejects_invalid_and_unsafe_tiktok_urls(self):
        invalid = [
            "",
            "http://www.tiktok.com/@user/video/7106594312292453675",
            "https://evil.com/@user/video/7106594312292453675",
            "https://user:pass@www.tiktok.com/@user/video/7106594312292453675",
            "https://127.0.0.1/@user/video/7106594312292453675",
            "https://www.tiktok.com:8443/@user/video/7106594312292453675",
            "https://www.tiktok.com/@user/video/../../etc/passwd",
            "https://www.tiktok.com/@onlyprofile",
            "https://www.tiktok.com/",
            "https://vm.tiktok.com/",
            "https://www.tiktok.com/music/sound-12345",
        ]
        for bad in invalid:
            with self.subTest(bad=bad):
                with self.assertRaises(Hasyim56EngineError) as ctx:
                    validate_tiktok_url_hasyim56(bad)
                self.assertEqual(ctx.exception.code, "INVALID_URL")


class TikTokMetadataAndFormatTests(unittest.TestCase):
    def test_maps_complete_metadata_and_human_duration(self):
        info = _sample_full_tiktok_info()
        meta = build_tiktok_inspection_metadata_hasyim56(
            info=info,
            raw_info=info,
            original_url="https://vt.tiktok.com/ZSNxYz123/",
            normalized_url="https://vt.tiktok.com/ZSNxYz123/",
            fallback_video_id="ZSNxYz123",
        )
        self.assertEqual(meta["videoId"], "7106594312292453675")
        self.assertEqual(meta["title"], "Sample Viral Dance! #fyp")
        self.assertEqual(meta["description"], "Caption lengkap untuk video TikTok publik #dance #fyp")
        self.assertEqual(meta["uploader"], "kreator_hebat")
        self.assertEqual(meta["uploaderId"], "1234567890")
        self.assertEqual(meta["creator"], "Kreator Hebat")
        self.assertEqual(meta["channel"], "kreator_hebat")
        self.assertEqual(meta["channelId"], "MS4wLjABAAAAexample")
        self.assertEqual(meta["extractor"], "TikTok")
        self.assertEqual(meta["extractorKey"], "TikTok")
        self.assertEqual(meta["thumbnailUrl"], "https://p16-sign.tiktokcdn.com/large.jpg")
        self.assertEqual(meta["thumbnailWidth"], 720)
        self.assertEqual(meta["thumbnailHeight"], 1280)
        self.assertEqual(meta["uploadDate"], "20260115")
        self.assertEqual(meta["timestamp"], 1768435200)
        self.assertEqual(meta["durationSec"], 65.4)
        self.assertEqual(meta["durationFormatted"], "1:05")
        self.assertEqual(meta["categories"], ["Entertainment"])
        self.assertEqual(meta["tags"], ["dance", "fyp", "tiktok"])
        self.assertEqual(meta["viewCount"], 150000)
        self.assertEqual(meta["likeCount"], 12400)
        self.assertEqual(meta["commentCount"], 320)
        self.assertEqual(meta["repostCount"], 88)
        self.assertEqual(meta["availability"], "public")
        self.assertEqual(meta["track"], "Original Sound")
        self.assertEqual(meta["artist"], "Kreator Hebat")
        self.assertEqual(meta["extraMetadata"]["dynamic_range"], "SDR")

        self.assertEqual(format_duration_human_hasyim56(0), "0:00")
        self.assertEqual(format_duration_human_hasyim56(3723), "1:02:03")
        self.assertIsNone(format_duration_human_hasyim56(None))
        self.assertIsNone(format_duration_human_hasyim56(-5))

    def test_handles_partial_and_null_metadata_safely(self):
        meta = build_tiktok_inspection_metadata_hasyim56(
            info={"id": None, "title": None, "duration": None, "tags": None, "view_count": None},
            raw_info=None,
            original_url="https://www.tiktok.com/@u/video/123456",
            normalized_url="https://www.tiktok.com/@u/video/123456",
            fallback_video_id="123456",
        )
        self.assertEqual(meta["videoId"], "123456")
        self.assertIsNone(meta["title"])
        self.assertIsNone(meta["durationSec"])
        self.assertIsNone(meta["durationFormatted"])
        self.assertEqual(meta["categories"], [])
        self.assertEqual(meta["tags"], [])
        self.assertIsNone(meta["viewCount"])
        self.assertIsNone(meta["likeCount"])
        self.assertIsNone(meta["commentCount"])
        self.assertIsNone(meta["repostCount"])

    def test_format_inspection_tiers_size_estimates_and_no_storyboard(self):
        info = _sample_full_tiktok_info()
        detailed, options = inspect_tiktok_formats_hasyim56(info)

        # Storyboard mhtml must be filtered out
        ids = [f["formatId"] for f in detailed]
        self.assertNotIn("storyboard_0", ids)
        self.assertEqual(len(detailed), 4)

        by_id = {f["formatId"]: f for f in detailed}
        # Exact filesize
        self.assertEqual(by_id["download_wm"]["sizeBytes"], 7300000)
        self.assertFalse(by_id["download_wm"]["sizeEstimated"])
        self.assertEqual(by_id["download_wm"]["sizeSource"], "exact")
        self.assertTrue(by_id["download_wm"]["watermarked"])
        # Approximate filesize
        self.assertEqual(by_id["bytevc1_720p_nowm"]["sizeBytes"], 10800000)
        self.assertTrue(by_id["bytevc1_720p_nowm"]["sizeEstimated"])
        self.assertEqual(by_id["bytevc1_720p_nowm"]["sizeSource"], "approx")
        self.assertEqual(by_id["bytevc1_720p_nowm"]["dynamicRange"], "HDR10")
        # Bitrate estimate (2528 kbps * 1000 / 8 * 65.4)
        self.assertEqual(by_id["h264_1080p_nowm"]["sizeSource"], "bitrate_estimate")
        self.assertGreater(by_id["h264_1080p_nowm"]["sizeBytes"], 20_000_000)
        self.assertEqual(by_id["h264_1080p_nowm"]["fps"], 60.0)
        self.assertEqual(by_id["h264_1080p_nowm"]["audioSampleRate"], 48000)
        self.assertEqual(by_id["h264_1080p_nowm"]["audioChannels"], 2)
        self.assertEqual(by_id["h264_1080p_nowm"]["aspectRatio"], "9:16")

        option_ids = [o["formatId"] for o in options]
        self.assertIn("tiktok_best", option_ids)
        self.assertIn("tiktok_medium", option_ids)
        self.assertIn("tiktok_low", option_ids)
        self.assertIn("audio_m4a", option_ids)
        self.assertIn("fmt:h264_1080p_nowm", option_ids)

        best_opt = next(o for o in options if o["formatId"] == "tiktok_best")
        self.assertEqual(best_opt["rawFormatId"], "h264_1080p_nowm")
        self.assertFalse(best_opt["watermarked"])

    def test_empty_formats_and_selector_injection_protection(self):
        detailed, options = inspect_tiktok_formats_hasyim56({"formats": []})
        self.assertEqual(detailed, [])
        self.assertEqual(options, [])

        cands, err = select_tiktok_adaptive_candidates_hasyim56([], "tiktok_best")
        self.assertEqual(cands, [])
        self.assertEqual(err, "FORMAT_UNAVAILABLE")

        with self.assertRaises(Hasyim56EngineError) as ctx:
            build_tiktok_format_selector_hasyim56("fmt:bad;rm -rf /")
        self.assertEqual(ctx.exception.code, "FORMAT_UNAVAILABLE")

        self.assertEqual(
            build_format_selector_hasyim56("fmt:h264_1080p_nowm", has_ffmpeg=False, platform="tiktok"),
            "h264_1080p_nowm",
        )
        cands_manual, err_manual = select_adaptive_format_candidates_hasyim56(
            _sample_full_tiktok_info()["formats"],
            "fmt:bytevc1_720p_nowm",
            has_ffmpeg=False,
            platform="tiktok",
        )
        self.assertIsNone(err_manual)
        self.assertEqual(cands_manual, ["bytevc1_720p_nowm"])


class TikTokEngineIntegrationAndSafetyTests(unittest.TestCase):
    def setUp(self):
        clear_inspect_cache_hasyim56()

    def test_filename_sanitization_and_duplicate_avoidance(self):
        with tempfile.TemporaryDirectory() as tmp:
            first = sanitize_tiktok_filename_hasyim56("Halo Dunia!! /\\:*?\"<>|", "7106594312292453675", "mp4", tmp)
            self.assertEqual(first, "tiktok_halo_dunia_7106594312292453675.mp4")
            with open(os.path.join(tmp, first), "wb") as f:
                f.write(b"data")
            second = sanitize_tiktok_filename_hasyim56("Halo Dunia!! /\\:*?\"<>|", "7106594312292453675", "mp4", tmp)
            self.assertEqual(second, "tiktok_halo_dunia_7106594312292453675_2.mp4")
            no_title = sanitize_tiktok_filename_hasyim56(None, "99999", "m4a", tmp)
            self.assertEqual(no_title, "tiktok_99999.m4a")

    def test_final_file_info_rejects_temp_empty_and_html(self):
        with tempfile.TemporaryDirectory() as tmp:
            part = os.path.join(tmp, "video.mp4.part")
            with open(part, "wb") as f:
                f.write(b"partial")
            self.assertTrue(is_temp_download_file_hasyim56(part))
            self.assertFalse(build_tiktok_final_file_info_hasyim56(part)["valid"])

            empty = os.path.join(tmp, "empty.mp4")
            open(empty, "wb").close()
            self.assertFalse(build_tiktok_final_file_info_hasyim56(empty)["valid"])

            html = os.path.join(tmp, "err.mp4")
            with open(html, "wb") as f:
                f.write(b"<!DOCTYPE html><html><body>Access denied</body></html>")
            self.assertFalse(build_tiktok_final_file_info_hasyim56(html)["valid"])

            valid = os.path.join(tmp, "ok.mp4")
            with open(valid, "wb") as f:
                f.write(b"\x00\x00\x00\x18ftypmp42" + b"0" * 64)
            info = build_tiktok_final_file_info_hasyim56(
                valid,
                {"width": 1080, "height": 1920, "vcodec": "h264", "acodec": "aac", "duration": 15.0},
            )
            self.assertTrue(info["valid"])
            self.assertEqual(info["mimeType"], "video/mp4")
            self.assertEqual(info["resolution"], "1080x1920")
            self.assertEqual(info["videoCodec"], "h264")
            self.assertEqual(info["durationFormatted"], "0:15")

    def test_redacts_tiktok_signed_urls_and_tokens(self):
        raw = (
            "GET https://v16-webapp.tiktok.com/video?x-expires=999&x-signature=SECRET123&"
            "msToken=MSSECRET&a_bogus=ABOGUS&_signature=SIG999 cookie=sessionid_ss=SESS; sid_tt=SID"
        )
        redacted = redact_tiktok_sensitive_text_hasyim56(raw)
        for secret in ("SECRET123", "MSSECRET", "ABOGUS", "SIG999", "SESS", "SID"):
            self.assertNotIn(secret, redacted)
        self.assertIn("[REDACTED]", redacted)

        logs = []
        logger = Hasyim56YdlLogger(lambda lvl, msg: logs.append((lvl, msg)))
        logger.warning("URL https://cdn.tiktok.com/v?signature=TOPSECRET&verifyFp=VERIF")
        self.assertNotIn("TOPSECRET", logs[0][1])
        self.assertNotIn("VERIF", logs[0][1])

    def test_inspect_short_link_and_download_success_mocked(self):
        info = _sample_full_tiktok_info()
        events = []

        def fake_download(url, opts):
            out_path = opts["outtmpl"]
            with open(out_path, "wb") as f:
                f.write(b"\x00\x00\x00\x18ftypmp42" + b"X" * 1024)
            for hook in opts.get("progress_hooks", []):
                hook({"status": "downloading", "downloaded_bytes": 512, "total_bytes": 1024, "speed": 2048.0, "eta": 1})
                hook({"status": "finished", "downloaded_bytes": 1024, "total_bytes": 1024})
            return info, out_path

        fake_ytdlp = _make_fake_ytdlp(extract_fn=lambda u, d, o: info, download_fn=fake_download)
        with tempfile.TemporaryDirectory() as tmp:
            with patch.dict(sys.modules, {"yt_dlp": fake_ytdlp}):
                inspect_raw = inspect_media_hasyim56("https://vt.tiktok.com/ZSNxYz123/", work_dir=tmp)
                inspect_obj = json.loads(inspect_raw)
                self.assertTrue(inspect_obj["ok"])
                self.assertEqual(inspect_obj["platform"], "TIKTOK")
                self.assertEqual(inspect_obj["targetFolder"], TIKTOK_FOLDER_NAME)
                self.assertEqual(inspect_obj["postId"], "7106594312292453675")
                self.assertIn("tikTokMetadata", inspect_obj)
                self.assertIn("rawFormats", inspect_obj)
                self.assertIn("qualityOptions", inspect_obj)

                dl_raw = start_download_hasyim56(
                    job_id="ttjob01",
                    url="https://vt.tiktok.com/ZSNxYz123/",
                    work_dir=tmp,
                    format_id="tiktok_best",
                    progress_callback=lambda s: events.append(json.loads(s)),
                )
                dl_obj = json.loads(dl_raw)
                self.assertTrue(dl_obj["ok"])
                self.assertEqual(dl_obj["platform"], "TIKTOK")
                self.assertEqual(dl_obj["targetFolder"], "TikTok")
                self.assertTrue(dl_obj["fileName"].startswith("tiktok_"))
                self.assertTrue(dl_obj["finalFileInfo"]["valid"])
                self.assertTrue(any(e.get("speedBytesPerSec") == 2048.0 for e in events))
                self.assertTrue(any(e.get("etaSeconds") == 1 for e in events))

    def test_error_classification_timeout_network_private_extractor_and_cancel(self):
        self.assertEqual(classify_tiktok_exception_hasyim56(TimeoutError("Read timed out")).code, "TIMEOUT")
        self.assertEqual(classify_tiktok_exception_hasyim56(ConnectionError("Connection reset by peer")).code, "NETWORK_ERROR")
        self.assertEqual(classify_tiktok_exception_hasyim56(RuntimeError("Video is private")).code, "ACCESS_DENIED")
        self.assertEqual(classify_tiktok_exception_hasyim56(RuntimeError("There is no video in this post")).code, "NO_VIDEO_MEDIA")
        self.assertEqual(
            classify_tiktok_exception_hasyim56(RuntimeError("Unable to extract webpage video data")).code,
            "EXTRACTION_FAILED",
        )

        # Cooperative cancellation on progress hook
        job_id = "cancel_tt_01"
        cancel_job_hasyim56(job_id)
        try:
            hook = make_progress_hook_hasyim56(job_id)
            with self.assertRaises(Hasyim56CancelledError):
                hook({"status": "downloading", "downloaded_bytes": 100, "total_bytes": 1000})
        finally:
            clear_cancel_hasyim56(job_id)


class ExistingPlatformRegressionTests(unittest.TestCase):
    def test_instagram_and_youtube_unchanged(self):
        self.assertEqual(YOUTUBE_FOLDER_NAME, "Youtube")
        self.assertEqual(detect_platform_from_url_hasyim56("https://www.instagram.com/reel/AbC_123/"), "instagram")
        self.assertEqual(detect_platform_from_url_hasyim56("https://www.youtube.com/watch?v=dQw4w9WgXcQ"), "youtube")
        self.assertEqual(detect_platform_from_url_hasyim56("https://youtu.be/dQw4w9WgXcQ"), "youtube")

        ig_norm, ig_id, ig_type = validate_instagram_url_hasyim56("https://www.instagram.com/reel/AbC_123/")
        self.assertEqual((ig_norm, ig_id, ig_type), ("https://www.instagram.com/reel/AbC_123/", "AbC_123", "REEL"))

        yt_norm, yt_id, yt_type = validate_youtube_url_hasyim56("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        self.assertEqual((yt_norm, yt_id, yt_type), ("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "dQw4w9WgXcQ", "VIDEO"))

        self.assertIn("ext=mp4", build_format_selector_hasyim56("hd_1080p", has_ffmpeg=False, platform="instagram"))
        self.assertIn("ext=mp4", build_format_selector_hasyim56("hd_1080p", has_ffmpeg=False, platform="youtube"))


if __name__ == "__main__":
    unittest.main()
