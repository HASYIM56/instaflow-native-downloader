"""Regression tests for comprehensive native Android yt-dlp downloader audit fixes."""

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

from hasyim56_ytdlp import inspect_media_hasyim56, start_download_hasyim56  # noqa: E402
from hasyim56_ytdlp.adapter_hasyim56 import safe_output_path_hasyim56  # noqa: E402
from hasyim56_ytdlp.config_hasyim56 import (  # noqa: E402
    Hasyim56RuntimeConfig,
    build_ydl_options_hasyim56,
)
from hasyim56_ytdlp.engine_hasyim56 import (  # noqa: E402
    _cleanup_prefix_temp_files,
    _matches_job_prefix,
    clear_inspect_cache_hasyim56,
)
from hasyim56_ytdlp.errors_hasyim56 import redact_sensitive_text_hasyim56  # noqa: E402
from hasyim56_ytdlp.facebook_hasyim56 import (  # noqa: E402
    _estimate_size_bytes as fb_estimate_size_bytes,
    build_facebook_format_selector_hasyim56,
    inspect_facebook_formats_hasyim56,
    select_facebook_adaptive_candidates_hasyim56,
)
from hasyim56_ytdlp.tiktok_hasyim56 import (  # noqa: E402
    _estimate_size_bytes as tt_estimate_size_bytes,
    inspect_tiktok_formats_hasyim56,
    select_tiktok_adaptive_candidates_hasyim56,
)


class AuditRegressionTests(unittest.TestCase):
    def setUp(self):
        clear_inspect_cache_hasyim56()

    def tearDown(self):
        clear_inspect_cache_hasyim56()

    def test_unknown_size_is_not_marked_estimated_across_platforms(self):
        self.assertEqual(tt_estimate_size_bytes({}, None), (0, False, "unknown"))
        self.assertEqual(fb_estimate_size_bytes({}, None), (0, False, "unknown"))

    def test_tiktok_and_facebook_manual_labels_are_human_readable_without_raw_id(self):
        tt_info = {
            "duration": 10.0,
            "formats": [
                {
                    "format_id": "h264_1080p_nowm",
                    "width": 1080,
                    "height": 1920,
                    "fps": 60,
                    "vcodec": "h264",
                    "acodec": "aac",
                    "ext": "mp4",
                    "filesize": 2000000,
                }
            ],
        }
        _, tt_opts = inspect_tiktok_formats_hasyim56(tt_info)
        manual_tt = next(o for o in tt_opts if o["formatId"] == "fmt:h264_1080p_nowm")
        self.assertNotIn("[h264_1080p_nowm]", manual_tt["label"])
        self.assertIn("60 fps", manual_tt["label"])
        self.assertIn("MP4", manual_tt["label"])
        self.assertIn("Video + Audio", manual_tt["label"])
        self.assertEqual(manual_tt["rawFormatId"], "h264_1080p_nowm")

        fb_info = {
            "duration": 12.0,
            "formats": [
                {
                    "format_id": "dash_v_1080p",
                    "width": 1920,
                    "height": 1080,
                    "fps": 30,
                    "vcodec": "av01",
                    "acodec": "none",
                    "ext": "webm",
                }
            ],
        }
        _, fb_opts = inspect_facebook_formats_hasyim56(fb_info, has_ffmpeg=False, native_muxer_available=True)
        manual_fb = next(o for o in fb_opts if o["formatId"] == "fmt:dash_v_1080p")
        self.assertNotIn("[dash_v_1080p]", manual_fb["label"])
        self.assertIn("30 fps", manual_fb["label"])
        self.assertIn("WEBM", manual_fb["label"])
        self.assertIn("Video Only", manual_fb["label"])

    def test_tiktok_video_only_requires_ffmpeg_when_no_muxer_available(self):
        dash_formats = [
            {
                "format_id": "v1080",
                "width": 1080,
                "height": 1920,
                "vcodec": "h264",
                "acodec": "none",
                "ext": "mp4",
            },
            {
                "format_id": "a128",
                "vcodec": "none",
                "acodec": "aac",
                "abr": 128,
                "ext": "m4a",
            },
        ]
        cands, err = select_tiktok_adaptive_candidates_hasyim56(
            dash_formats, "tiktok_best", has_ffmpeg=False, native_muxer_available=False
        )
        self.assertEqual(cands, [])
        self.assertEqual(err, "FFMPEG_UNAVAILABLE")

        cands_mux, err_mux = select_tiktok_adaptive_candidates_hasyim56(
            dash_formats, "tiktok_best", has_ffmpeg=False, native_muxer_available=True
        )
        self.assertEqual(cands_mux, [])
        self.assertEqual(err_mux, "NATIVE_MUX_REQUIRED")

    def test_engine_does_not_fabricate_missing_metadata_or_timestamp(self):
        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.27-test"
        fake_mod.version = fake_version

        class SparseYoutubeDL:
            def __init__(self, opts):
                self.opts = opts

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def extract_info(self, url, download=False):
                return {
                    "id": "Sparse01",
                    "title": "Sparse Media",
                    "uploader_id": "sparse_user",
                    "formats": [
                        {
                            "format_id": "399",
                            "ext": "webm",
                            "vcodec": "vp9",
                            "acodec": "none",
                            "fps": 60,
                            "filesize": "not_a_number",
                        }
                    ],
                }

        fake_mod.YoutubeDL = SparseYoutubeDL
        with tempfile.TemporaryDirectory() as tmp:
            with patch.dict(sys.modules, {"yt_dlp": fake_mod, "yt_dlp.version": fake_version}):
                raw = inspect_media_hasyim56("https://www.youtube.com/watch?v=Sparse01abc", tmp)
                res = json.loads(raw)
                self.assertTrue(res["ok"])
                self.assertEqual(res["publishedAt"], "")
                self.assertIsNone(res["durationSec"])
                fmt = res["formats"][0]
                self.assertEqual(fmt["container"], "webm")
                self.assertEqual(fmt["resolution"], "")
                self.assertEqual(fmt["codec"], "vp9")
                self.assertFalse(fmt["hasAudio"])
                self.assertEqual(fmt["sizeBytes"], 0)
                self.assertFalse(fmt["sizeEstimated"])
                self.assertEqual(fmt["sizeSource"], "unknown")
                self.assertIn("60 fps", fmt["label"])
                self.assertIn("WEBM", fmt["label"])
                self.assertIn("Video Only", fmt["label"])
                self.assertEqual(fmt["rawFormatId"], "399")

    def test_engine_does_not_invent_dummy_format_when_formats_empty(self):
        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.27-test"
        fake_mod.version = fake_version

        class EmptyFormatsYoutubeDL:
            def __init__(self, opts):
                self.opts = opts

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def extract_info(self, url, download=False):
                return {
                    "id": "Empty01",
                    "title": "No Formats",
                    "formats": [],
                }

        fake_mod.YoutubeDL = EmptyFormatsYoutubeDL
        with tempfile.TemporaryDirectory() as tmp:
            with patch.dict(sys.modules, {"yt_dlp": fake_mod, "yt_dlp.version": fake_version}):
                res = json.loads(inspect_media_hasyim56("https://www.instagram.com/reel/Empty01/", tmp))
                self.assertTrue(res["ok"])
                self.assertEqual(res["formats"], [])

    def test_paths_home_and_temp_are_separated_and_audio_m4a_skips_forced_reencode(self):
        with tempfile.TemporaryDirectory() as tmp:
            fake_ffmpeg = os.path.join(tmp, "ffmpeg")
            with open(fake_ffmpeg, "wb") as fh:
                fh.write(b"bin")
            os.chmod(fake_ffmpeg, 0o755)
            cfg = Hasyim56RuntimeConfig(work_dir=tmp, ffmpeg_location=fake_ffmpeg)
            opts = build_ydl_options_hasyim56(
                config=cfg,
                format_id="audio_m4a",
                output_template="%(title)s.%(ext)s",
                extract_only=False,
                platform="youtube",
            )
            self.assertNotEqual(opts["paths"]["home"], opts["paths"]["temp"])
            self.assertTrue(os.path.isdir(opts["paths"]["temp"]))
            pp = opts["postprocessors"][0]
            self.assertEqual(pp["key"], "FFmpegExtractAudio")
            self.assertNotIn("preferredquality", pp)

            opts_192 = build_ydl_options_hasyim56(
                config=cfg,
                format_id="audio_192k",
                output_template="%(title)s.%(ext)s",
                extract_only=False,
                platform="youtube",
            )
            self.assertEqual(opts_192["postprocessors"][0]["preferredquality"], "192")

    def test_prefix_cleanup_does_not_delete_other_parallel_jobs(self):
        with tempfile.TemporaryDirectory() as tmp:
            job1_prefix = os.path.join(tmp, "hasyim56_youtube_abc_job1")
            job1_part = job1_prefix + ".mp4.part"
            job10_file = os.path.join(tmp, "hasyim56_youtube_abc_job10.mp4")
            with open(job1_part, "wb") as fh:
                fh.write(b"p1")
            with open(job10_file, "wb") as fh:
                fh.write(b"p10")

            self.assertTrue(_matches_job_prefix(job1_part, job1_prefix))
            self.assertFalse(_matches_job_prefix(job10_file, job1_prefix))

            _cleanup_prefix_temp_files(job1_prefix)
            self.assertFalse(os.path.exists(job1_part))
            self.assertTrue(os.path.exists(job10_file))

    def test_safe_output_path_handles_spaces_and_unicode(self):
        with tempfile.TemporaryDirectory() as base:
            spaced = os.path.join(base, "dir with spaces & café")
            out = safe_output_path_hasyim56(spaced, "video halo dunia.mp4")
            self.assertTrue(os.path.isdir(spaced))
            self.assertTrue(out.endswith("video halo dunia.mp4"))

    def test_redact_youtube_signed_params(self):
        raw = "https://rr1.googlevideo.com/videoplayback?sig=TOPSECRET&lsig=LSIGSECRET&signature=FULLSIG&sparams=SPARAMS&x-goog-signature=GSIG"
        redacted = redact_sensitive_text_hasyim56(raw)
        for secret in ("TOPSECRET", "LSIGSECRET", "FULLSIG", "SPARAMS", "GSIG"):
            self.assertNotIn(secret, redacted)
        self.assertIn("[REDACTED]", redacted)

    def test_tiktok_progressive_download_does_not_fail_with_single_audio_track_mismatch(self):
        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.12"
        fake_mod.version = fake_version

        tt_url = "https://www.tiktok.com/@creator/video/7106594312292453675"
        sample_info = {
            "id": "7106594312292453675",
            "title": "TikTok Progressive Demo",
            "uploader_id": "creator",
            "duration": 15.0,
            "extractor": "TikTok",
            "formats": [
                {
                    "format_id": "h264_1080p_nowm",
                    "width": 1080,
                    "height": 1920,
                    "vcodec": "h264",
                    "acodec": "aac",
                    "ext": "mp4",
                    "filesize": 4500000,
                },
                {
                    "format_id": "audio_128",
                    "vcodec": "none",
                    "acodec": "aac",
                    "abr": 128,
                    "ext": "m4a",
                    "filesize_approx": 240000,
                },
            ],
        }
        seen_formats = []

        class FakeTikTokYoutubeDL:
            def __init__(self, opts):
                self.opts = opts
                if opts.get("format"):
                    seen_formats.append(opts["format"])

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def prepare_filename(self, info):
                return self.opts["outtmpl"] % {"ext": info.get("ext", "mp4")}

            def extract_info(self, url, download=False):
                if download:
                    return self._write_download(sample_info)
                return dict(sample_info)

            def process_ie_result(self, info, download=True):
                if download:
                    return self._write_download(info)
                return info

            def _write_download(self, info):
                out_path = self.opts["outtmpl"]
                if "%(ext)s" in out_path:
                    out_path = out_path.replace("%(ext)s", "mp4")
                os.makedirs(os.path.dirname(out_path), exist_ok=True)
                with open(out_path, "wb") as fh:
                    fh.write(b"\x00\x00\x00\x18ftypmp42" + b"\x00" * 64)
                result = dict(info)
                result.update({"format_id": "h264_1080p_nowm", "vcodec": "h264", "acodec": "aac", "ext": "mp4"})
                return result

        fake_mod.YoutubeDL = FakeTikTokYoutubeDL
        with tempfile.TemporaryDirectory() as tmp:
            with patch.dict(sys.modules, {"yt_dlp": fake_mod, "yt_dlp.version": fake_version}):
                inspected = json.loads(inspect_media_hasyim56(tt_url, tmp))
                self.assertTrue(inspected["ok"])

                res = json.loads(
                    start_download_hasyim56(
                        "job_tt_single",
                        tt_url,
                        tmp,
                        "tiktok_best",
                        None,
                        None,
                        True,
                        "audio_128",
                    )
                )
                self.assertTrue(res["ok"], res)
                self.assertFalse(res.get("requiresMux", False))
                self.assertEqual(res["platform"], "TIKTOK")

    def test_tiktok_manual_progressive_fmt_skips_plus_bestaudio_with_ffmpeg(self):
        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.12"
        fake_mod.version = fake_version

        tt_url = "https://www.tiktok.com/@creator/video/7106594312292453676"
        sample_info = {
            "id": "7106594312292453676",
            "title": "TikTok Manual Format",
            "uploader_id": "creator",
            "duration": 10.0,
            "extractor": "TikTok",
            "formats": [
                {
                    "format_id": "h264_1080p_nowm",
                    "width": 1080,
                    "height": 1920,
                    "vcodec": "h264",
                    "acodec": "aac",
                    "ext": "mp4",
                }
            ],
        }
        download_selectors = []

        class FakeManualDL:
            def __init__(self, opts):
                self.opts = opts

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def prepare_filename(self, info):
                return self.opts["outtmpl"].replace("%(ext)s", "mp4")

            def extract_info(self, url, download=False):
                if download:
                    download_selectors.append(self.opts.get("format"))
                    out_path = self.opts["outtmpl"].replace("%(ext)s", "mp4")
                    with open(out_path, "wb") as fh:
                        fh.write(b"\x00\x00\x00\x18ftypmp42" + b"\x00" * 64)
                    return {**sample_info, "format_id": "h264_1080p_nowm", "vcodec": "h264", "acodec": "aac", "ext": "mp4"}
                return dict(sample_info)

            def process_ie_result(self, info, download=True):
                if download:
                    return self.extract_info(tt_url, download=True)
                return info

        fake_mod.YoutubeDL = FakeManualDL
        with tempfile.TemporaryDirectory() as tmp:
            fake_ffmpeg = os.path.join(tmp, "ffmpeg")
            with open(fake_ffmpeg, "wb") as fh:
                fh.write(b"bin")
            os.chmod(fake_ffmpeg, 0o755)
            with patch.dict(sys.modules, {"yt_dlp": fake_mod, "yt_dlp.version": fake_version}):
                json.loads(inspect_media_hasyim56(tt_url, tmp))
                res = json.loads(
                    start_download_hasyim56("job_tt_manual", tt_url, tmp, "fmt:h264_1080p_nowm", fake_ffmpeg)
                )
                self.assertTrue(res["ok"], res)
                self.assertEqual(download_selectors, ["h264_1080p_nowm"])

    def test_facebook_prefers_h264_over_av1_and_vp9_at_equal_resolution(self):
        fb_info = {
            "duration": 20.0,
            "formats": [
                {
                    "format_id": "dash_av1_1080",
                    "width": 1920,
                    "height": 1080,
                    "fps": 30,
                    "tbr": 3200,
                    "vcodec": "av01.0.08M.08",
                    "acodec": "none",
                    "ext": "mp4",
                },
                {
                    "format_id": "dash_vp9_1080",
                    "width": 1920,
                    "height": 1080,
                    "fps": 30,
                    "tbr": 3000,
                    "vcodec": "vp9",
                    "acodec": "none",
                    "ext": "webm",
                },
                {
                    "format_id": "dash_h264_1080",
                    "width": 1920,
                    "height": 1080,
                    "fps": 30,
                    "tbr": 2400,
                    "vcodec": "avc1.640028",
                    "acodec": "none",
                    "ext": "mp4",
                },
                {
                    "format_id": "dash_audio_128",
                    "vcodec": "none",
                    "acodec": "mp4a.40.2",
                    "abr": 128,
                    "ext": "m4a",
                },
            ],
        }
        _, opts = inspect_facebook_formats_hasyim56(fb_info, has_ffmpeg=True)
        best = next(o for o in opts if o["formatId"] == "facebook_best")
        self.assertEqual(best["rawFormatId"], "dash_h264_1080")
        cands, err = select_facebook_adaptive_candidates_hasyim56(fb_info["formats"], "facebook_hd", has_ffmpeg=True)
        self.assertIsNone(err)
        self.assertEqual(cands[0], "dash_h264_1080+bestaudio")

        selector = build_facebook_format_selector_hasyim56("facebook_best", has_ffmpeg=True)
        self.assertLess(selector.index("vcodec^=avc1"), selector.index("bestvideo[ext=mp4]+bestaudio[ext=m4a]"))

        # When AV1 is the ONLY format, never hide or fabricate another codec
        av1_only = {"duration": 10.0, "formats": [fb_info["formats"][0], fb_info["formats"][3]]}
        _, av1_opts = inspect_facebook_formats_hasyim56(av1_only, has_ffmpeg=True)
        av1_best = next(o for o in av1_opts if o["formatId"] == "facebook_best")
        self.assertEqual(av1_best["rawFormatId"], "dash_av1_1080")

    def test_facebook_and_tiktok_distinguish_exact_approx_unknown_and_stream_modes(self):
        formats = [
            {"format_id": "prog_exact", "width": 720, "height": 1280, "vcodec": "h264", "acodec": "aac", "ext": "mp4", "filesize": 123456},
            {"format_id": "v_approx", "width": 1080, "height": 1920, "vcodec": "h264", "acodec": "none", "ext": "mp4", "filesize_approx": 654321},
            {"format_id": "a_unknown", "vcodec": "none", "acodec": "aac", "ext": "m4a"},
        ]
        fb_det, _ = inspect_facebook_formats_hasyim56({"formats": formats}, has_ffmpeg=True)
        fb_by_id = {f["formatId"]: f for f in fb_det}
        self.assertEqual(fb_by_id["prog_exact"]["sizeSource"], "exact")
        self.assertFalse(fb_by_id["prog_exact"]["sizeEstimated"])
        self.assertEqual(fb_by_id["v_approx"]["sizeSource"], "approx")
        self.assertTrue(fb_by_id["v_approx"]["sizeEstimated"])
        self.assertEqual(fb_by_id["a_unknown"]["sizeSource"], "unknown")
        self.assertFalse(fb_by_id["a_unknown"]["sizeEstimated"])
        self.assertEqual(fb_by_id["a_unknown"]["sizeBytes"], 0)
        self.assertTrue(fb_by_id["a_unknown"]["isAudioOnly"])
        self.assertFalse(fb_by_id["v_approx"]["hasAudio"])

        tt_det, _ = inspect_tiktok_formats_hasyim56({"formats": formats}, has_ffmpeg=True)
        tt_by_id = {f["formatId"]: f for f in tt_det}
        self.assertEqual(tt_by_id["prog_exact"]["sizeSource"], "exact")
        self.assertEqual(tt_by_id["v_approx"]["sizeSource"], "approx")
        self.assertEqual(tt_by_id["a_unknown"]["sizeSource"], "unknown")
        self.assertEqual(tt_by_id["a_unknown"]["sizeBytes"], 0)

    def test_instagram_sparse_metadata_and_unknown_size_not_fabricated(self):
        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.12"
        fake_mod.version = fake_version

        class SparseIgDL:
            def __init__(self, opts):
                self.opts = opts

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def extract_info(self, url, download=False):
                return {
                    "id": "IgSparse01",
                    "title": "",
                    "formats": [
                        {
                            "format_id": "ig_v_only",
                            "ext": "mp4",
                            "vcodec": "h264",
                            "acodec": "none",
                        }
                    ],
                }

        fake_mod.YoutubeDL = SparseIgDL
        with tempfile.TemporaryDirectory() as tmp:
            with patch.dict(sys.modules, {"yt_dlp": fake_mod, "yt_dlp.version": fake_version}):
                res = json.loads(inspect_media_hasyim56("https://www.instagram.com/reel/IgSparse01/", tmp))
                self.assertTrue(res["ok"])
                self.assertIsNone(res["durationSec"])
                fmt = res["formats"][0]
                self.assertEqual(fmt["sizeBytes"], 0)
                self.assertFalse(fmt["sizeEstimated"])
                self.assertEqual(fmt["sizeSource"], "unknown")
                self.assertTrue(fmt["hasVideo"])
                self.assertFalse(fmt["hasAudio"])
                self.assertIn("Video Only", fmt["label"])

    def test_manual_stale_format_reports_clear_reinspect_message(self):
        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.12"
        fake_mod.version = fake_version

        tt_url = "https://www.tiktok.com/@creator/video/7106594312292453699"

        class StaleFmtDL:
            def __init__(self, opts):
                self.opts = opts

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def extract_info(self, url, download=False):
                if download:
                    raise Exception("ERROR: Requested format is not available")
                return {
                    "id": "7106594312292453699",
                    "title": "Stale Format Test",
                    "formats": [
                        {"format_id": "new_720p", "width": 720, "height": 1280, "vcodec": "h264", "acodec": "aac", "ext": "mp4"}
                    ],
                }

        fake_mod.YoutubeDL = StaleFmtDL
        with tempfile.TemporaryDirectory() as tmp:
            with patch.dict(sys.modules, {"yt_dlp": fake_mod, "yt_dlp.version": fake_version}):
                res = json.loads(start_download_hasyim56("job_stale", tt_url, tmp, "fmt:old_removed_1080"))
                self.assertFalse(res["ok"])
                self.assertEqual(res["errorCode"], "FORMAT_UNAVAILABLE")
                self.assertIn("inspect again", res["message"].lower())


if __name__ == "__main__":
    unittest.main()
