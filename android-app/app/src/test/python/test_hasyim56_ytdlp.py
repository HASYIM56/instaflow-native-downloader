"""Unit and integration tests for hasyim56 embedded yt-dlp Python modules."""

import json
import os
import sys
import tempfile
import types
import unittest

PYTHON_SRC = os.path.abspath(
    os.path.join(os.path.dirname(__file__), "..", "..", "main", "python")
)
if PYTHON_SRC not in sys.path:
    sys.path.insert(0, PYTHON_SRC)

from hasyim56_ytdlp import (  # noqa: E402
    HASYIM56_PLUGIN_SIGNATURE,
    cancel_job_hasyim56,
    get_engine_info_hasyim56,
    initialize_engine_hasyim56,
    inspect_media_hasyim56,
    start_download_hasyim56,
    validate_environment_hasyim56,
)
from hasyim56_ytdlp.adapter_hasyim56 import (  # noqa: E402
    is_cancelled_hasyim56,
    safe_output_path_hasyim56,
    validate_instagram_url_hasyim56,
)
from hasyim56_ytdlp.config_hasyim56 import (  # noqa: E402
    Hasyim56RuntimeConfig,
    build_ydl_options_hasyim56,
)
from hasyim56_ytdlp.errors_hasyim56 import (  # noqa: E402
    Hasyim56EngineError,
    classify_ytdlp_exception_hasyim56,
)


def _install_fake_ytdlp(behavior="success"):
    fake_mod = types.ModuleType("yt_dlp")
    fake_version = types.ModuleType("yt_dlp.version")
    fake_version.__version__ = "2026.12.12-test"
    fake_mod.version = fake_version

    class FakeYoutubeDL:
        def __init__(self, opts):
            self.opts = opts

        def __enter__(self):
            return self

        def __exit__(self, exc_type, exc, tb):
            return False

        def prepare_filename(self, info):
            return self.opts.get("outtmpl", "")

        def extract_info(self, url, download=False):
            if behavior == "network_error":
                raise RuntimeError("Unable to download webpage: Name resolution failed")
            if behavior == "access_denied":
                raise RuntimeError("HTTP Error 403: Login required for private content")
            if behavior == "ffmpeg_missing":
                raise RuntimeError("ERROR: ffmpeg not found for postprocessing")
            if behavior == "carousel":
                return {
                    "_type": "playlist",
                    "id": "Carousel01",
                    "uploader_id": "carousel_creator",
                    "uploader": "Carousel Creator",
                    "description": "Carousel post caption",
                    "entries": [
                        {
                            "id": "Carousel01_1",
                            "duration": 9.5,
                            "thumbnail": "https://cdn.example.com/thumb.jpg",
                            "formats": [
                                {
                                    "vcodec": "avc1",
                                    "acodec": "mp4a",
                                    "ext": "mp4",
                                    "width": 1080,
                                    "height": 1350,
                                    "filesize": 2048,
                                }
                            ],
                        }
                    ],
                }

            if download:
                hooks = self.opts.get("progress_hooks") or []
                outtmpl = self.opts["outtmpl"]
                for h in hooks:
                    h(
                        {
                            "status": "downloading",
                            "downloaded_bytes": 512,
                            "total_bytes": 1024,
                            "speed": 2048.0,
                            "eta": 1,
                            "filename": outtmpl,
                        }
                    )
                if behavior == "cancel_midway":
                    cancel_job_hasyim56("job_cancel_1")
                    for h in hooks:
                        h(
                            {
                                "status": "downloading",
                                "downloaded_bytes": 768,
                                "total_bytes": 1024,
                                "filename": outtmpl,
                            }
                        )
                with open(outtmpl, "wb") as fh:
                    fh.write(b"\x00\x00\x00\x18ftypmp42" + b"0" * 64)
                for h in hooks:
                    h(
                        {
                            "status": "finished",
                            "downloaded_bytes": 1024,
                            "total_bytes": 1024,
                            "filename": outtmpl,
                        }
                    )

            return {
                "id": "Demo01",
                "title": "Sample Reel",
                "uploader_id": "obsidian_creator",
                "uploader": "Obsidian Creator",
                "description": "Test description",
                "duration": 14,
                "formats": [
                    {
                        "vcodec": "avc1",
                        "acodec": "mp4a",
                        "ext": "mp4",
                        "width": 1080,
                        "height": 1920,
                        "filesize": 1024,
                    }
                ],
            }

    fake_mod.YoutubeDL = FakeYoutubeDL
    sys.modules["yt_dlp"] = fake_mod
    sys.modules["yt_dlp.version"] = fake_version


class TestHasyim56YtDlpPython(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.prev_ytdlp = sys.modules.get("yt_dlp")
        self.prev_ytdlp_ver = sys.modules.get("yt_dlp.version")
        from hasyim56_ytdlp.engine_hasyim56 import clear_inspect_cache_hasyim56

        clear_inspect_cache_hasyim56()

    def tearDown(self):
        from hasyim56_ytdlp.engine_hasyim56 import clear_inspect_cache_hasyim56

        clear_inspect_cache_hasyim56()
        if self.prev_ytdlp is not None:
            sys.modules["yt_dlp"] = self.prev_ytdlp
        else:
            sys.modules.pop("yt_dlp", None)
        if self.prev_ytdlp_ver is not None:
            sys.modules["yt_dlp.version"] = self.prev_ytdlp_ver
        else:
            sys.modules.pop("yt_dlp.version", None)
        self.tmp.cleanup()

    def test_plugin_signature_and_initialize(self):
        _install_fake_ytdlp("success")
        init_res = json.loads(initialize_engine_hasyim56(self.tmp.name))
        self.assertTrue(init_res["ok"])
        self.assertTrue(init_res["initialized"])
        self.assertEqual(init_res["pluginSignature"], HASYIM56_PLUGIN_SIGNATURE)

        info_res = json.loads(get_engine_info_hasyim56(self.tmp.name))
        self.assertEqual(info_res["pluginSignature"], "hasyim56")
        self.assertEqual(info_res["executionMode"], "embedded_chaquopy_local")

        env_res = json.loads(validate_environment_hasyim56(self.tmp.name))
        self.assertTrue(env_res["storageWritable"])
        self.assertFalse(env_res["ffmpegAvailable"])
        self.assertTrue(any("curl_cffi" in item for item in env_res["limitations"]))

    def test_url_validation_and_path_traversal_guard(self):
        norm, post_id, media_type = validate_instagram_url_hasyim56(
            "https://instagram.com/reels/AbC_123/?igsh=xyz"
        )
        self.assertEqual(norm, "https://www.instagram.com/reel/AbC_123/")
        self.assertEqual(post_id, "AbC_123")
        self.assertEqual(media_type, "REEL")

        for bad in [
            "",
            "http://www.instagram.com/reel/AbC123/",
            "https://127.0.0.1/reel/AbC123/",
            "https://user:pass@www.instagram.com/reel/AbC123/",
            "https://evil.example.com/reel/AbC123/",
            "https://www.instagram.com/reel/../etc/passwd",
        ]:
            with self.assertRaises(Hasyim56EngineError):
                validate_instagram_url_hasyim56(bad)

        safe_p = safe_output_path_hasyim56(self.tmp.name, "../../evil.mp4")
        self.assertTrue(safe_p.startswith(os.path.realpath(self.tmp.name) + os.sep))
        self.assertTrue(safe_p.endswith("evil.mp4"))

    def test_inspect_and_download_with_progress_and_kotlin_style_callback(self):
        _install_fake_ytdlp("success")
        inspect_res = json.loads(
            inspect_media_hasyim56("https://www.instagram.com/reel/Demo01/", self.tmp.name)
        )
        self.assertTrue(inspect_res["ok"])
        self.assertEqual(inspect_res["postId"], "Demo01")
        self.assertEqual(inspect_res["pluginSignature"], "hasyim56")

        events = []

        class KotlinBridgeCallback:
            def onProgress(self, payload_json):
                events.append(json.loads(payload_json))

        dl_res = json.loads(
            start_download_hasyim56(
                job_id="job_ok_1",
                url="https://www.instagram.com/reel/Demo01/",
                work_dir=self.tmp.name,
                format_id="hd_1080p",
                progress_callback=KotlinBridgeCallback(),
            )
        )
        self.assertTrue(dl_res["ok"])
        self.assertTrue(os.path.isfile(dl_res["filePath"]))
        self.assertGreater(len(events), 2)
        self.assertTrue(all(e["pluginSignature"] == "hasyim56" for e in events))

    def test_cancellation_and_error_classification(self):
        _install_fake_ytdlp("cancel_midway")
        res = json.loads(
            start_download_hasyim56(
                job_id="job_cancel_1",
                url="https://www.instagram.com/reel/Demo01/",
                work_dir=self.tmp.name,
            )
        )
        self.assertFalse(res["ok"])
        self.assertEqual(res["errorCode"], "CANCELLED")
        self.assertFalse(is_cancelled_hasyim56("job_cancel_1"))

        _install_fake_ytdlp("network_error")
        net_err = json.loads(
            inspect_media_hasyim56("https://www.instagram.com/reel/Demo01/", self.tmp.name)
        )
        self.assertEqual(net_err["errorCode"], "NETWORK_ERROR")
        self.assertTrue(net_err["retryable"])

        _install_fake_ytdlp("access_denied")
        auth_err = json.loads(
            inspect_media_hasyim56("https://www.instagram.com/reel/Demo01/", self.tmp.name)
        )
        self.assertEqual(auth_err["errorCode"], "ACCESS_DENIED")
        self.assertFalse(auth_err["retryable"])

        ff_err = classify_ytdlp_exception_hasyim56(RuntimeError("ffmpeg not found"))
        self.assertEqual(ff_err.code, "FFMPEG_UNAVAILABLE")

    def test_fast_inspect_options_force_ipv4_and_carousel_unwrap(self):
        opts = build_ydl_options_hasyim56(
            config=Hasyim56RuntimeConfig(work_dir=self.tmp.name),
            extract_only=True,
        )
        self.assertEqual(opts["source_address"], "0.0.0.0")
        self.assertIs(opts["check_formats"], False)
        self.assertLessEqual(opts["socket_timeout"], 12)
        self.assertEqual(opts["extractor_retries"], 1)
        self.assertEqual(opts["retries"], 1)
        self.assertIsNone(opts["cookiesfrombrowser"])

        _install_fake_ytdlp("carousel")
        res = json.loads(
            inspect_media_hasyim56("https://www.instagram.com/p/Carousel01/", self.tmp.name)
        )
        self.assertTrue(res["ok"])
        self.assertEqual(res["postId"], "Carousel01")
        self.assertEqual(res["authorHandle"], "@carousel_creator")
        self.assertEqual(res["caption"], "Carousel post caption")
        self.assertEqual(res["formats"][0]["id"], "hd_1080p")
        self.assertEqual(res["formats"][0]["sizeBytes"], 2048)

    def test_instagram_progressive_formats_probe_size_and_channel_handle(self):
        fake_net = types.ModuleType("yt_dlp.networking")

        class FakeRequest:
            def __init__(self, url, headers=None, method="GET"):
                self.url = url
                self.headers = headers or {}
                self.method = method

        fake_net.Request = FakeRequest
        sys.modules["yt_dlp.networking"] = fake_net

        try:
            fake_mod = types.ModuleType("yt_dlp")
            fake_version = types.ModuleType("yt_dlp.version")
            fake_version.__version__ = "2026.12.12-test"
            fake_mod.version = fake_version

            class FakeResp:
                def __init__(self, headers):
                    self.headers = headers

                def close(self):
                    pass

            class ProbeYoutubeDL:
                def __init__(self, opts):
                    self.opts = opts

                def __enter__(self):
                    return self

                def __exit__(self, exc_type, exc, tb):
                    return False

                def urlopen(self, req):
                    if "range_only.mp4" in req.url:
                        if req.method == "HEAD":
                            raise RuntimeError("HEAD blocked")
                        return FakeResp({"Content-Range": "bytes 0-0/456789"})
                    if "head_ok.mp4" in req.url:
                        return FakeResp({"Content-Length": "3257468"})
                    return FakeResp({})

                def extract_info(self, url, download=False):
                    return {
                        "id": "CDUMkliABpa",
                        "channel": "real_creator_handle",
                        "uploader_id": "1234567890",
                        "uploader": "Real Creator",
                        "description": "Instagram progressive clip",
                        "duration": 10.0,
                        "formats": [
                            {
                                "format_id": "dash-audio",
                                "vcodec": "none",
                                "acodec": "mp4a.40.5",
                                "ext": "m4a",
                                "abr": 64,
                                "url": "https://cdn.example.com/range_only.mp4",
                            },
                            {
                                "format_id": "dash-video",
                                "vcodec": "avc1",
                                "acodec": "none",
                                "ext": "mp4",
                                "width": 1080,
                                "height": 1920,
                                "tbr": 800,
                                "url": "https://cdn.example.com/dash_only.mp4",
                            },
                            {
                                "format_id": "2",
                                "ext": "mp4",
                                "vcodec": None,
                                "acodec": None,
                                "width": None,
                                "height": None,
                                "url": "https://cdn.example.com/head_ok.mp4",
                            },
                        ],
                    }

            fake_mod.YoutubeDL = ProbeYoutubeDL
            sys.modules["yt_dlp"] = fake_mod
            sys.modules["yt_dlp.version"] = fake_version

            res = json.loads(
                inspect_media_hasyim56("https://www.instagram.com/reel/CDUMkliABpa/", self.tmp.name)
            )
            self.assertTrue(res["ok"])
            self.assertEqual(res["authorHandle"], "@real_creator_handle")
            by_id = {f["id"]: f for f in res["formats"]}
            self.assertIn("hd_1080p", by_id)
            self.assertTrue(by_id["hd_1080p"]["hasAudio"])
            self.assertEqual(by_id["hd_1080p"]["sizeBytes"], 3257468)
            self.assertFalse(by_id["hd_1080p"]["sizeEstimated"])
            self.assertEqual(by_id["hd_1080p"]["sizeSource"], "exact")

            self.assertIn("audio_m4a", by_id)
            self.assertEqual(by_id["audio_m4a"]["sizeBytes"], 456789)
            self.assertEqual(by_id["audio_m4a"]["sizeSource"], "exact")
        finally:
            sys.modules.pop("yt_dlp.networking", None)

    def test_download_rejects_empty_or_html_output_and_sets_playlist_items(self):
        dl_opts = build_ydl_options_hasyim56(
            config=Hasyim56RuntimeConfig(work_dir=self.tmp.name),
            extract_only=False,
        )
        self.assertEqual(dl_opts["playlist_items"], "1")

        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.12-test"
        fake_mod.version = fake_version

        class HtmlOutputYoutubeDL:
            def __init__(self, opts):
                self.opts = opts

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def prepare_filename(self, info):
                return self.opts.get("outtmpl", "")

            def extract_info(self, url, download=False):
                with open(self.opts["outtmpl"], "wb") as fh:
                    fh.write(b"<!DOCTYPE html><html>Login required</html>")
                return {"id": "BadHtml01", "ext": "mp4"}

        fake_mod.YoutubeDL = HtmlOutputYoutubeDL
        sys.modules["yt_dlp"] = fake_mod
        sys.modules["yt_dlp.version"] = fake_version

        res = json.loads(
            start_download_hasyim56(
                job_id="job_html_1",
                url="https://www.instagram.com/reel/BadHtml01/",
                work_dir=self.tmp.name,
            )
        )
        self.assertFalse(res["ok"])
        self.assertEqual(res["errorCode"], "OUTPUT_INVALID")

    def test_ipv4_unavailable_triggers_ipv6_fallback(self):
        seen_source_addresses = []
        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.12-test"
        fake_mod.version = fake_version

        class Ipv6FallbackYoutubeDL:
            def __init__(self, opts):
                self.opts = opts
                seen_source_addresses.append(opts.get("source_address"))

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def extract_info(self, url, download=False):
                if self.opts.get("source_address") == "0.0.0.0":
                    raise RuntimeError("No remote IPv4 addresses available for host")
                return {
                    "id": "Ipv601",
                    "uploader_id": "v6_user",
                    "duration": 8,
                    "formats": [
                        {
                            "vcodec": "avc1",
                            "acodec": "mp4a",
                            "ext": "mp4",
                            "width": 720,
                            "height": 1280,
                            "tbr": 500,
                        }
                    ],
                }

        fake_mod.YoutubeDL = Ipv6FallbackYoutubeDL
        sys.modules["yt_dlp"] = fake_mod
        sys.modules["yt_dlp.version"] = fake_version

        res = json.loads(
            inspect_media_hasyim56("https://www.instagram.com/reel/Ipv601/", self.tmp.name)
        )
        self.assertTrue(res["ok"])
        self.assertEqual(seen_source_addresses, ["0.0.0.0", None])
        self.assertEqual(res["formats"][0]["sizeBytes"], 500000)
        self.assertTrue(res["formats"][0]["sizeEstimated"])

    def test_video_quality_tiers_lowest_fallback_and_best_thumbnail(self):
        from hasyim56_ytdlp.config_hasyim56 import build_format_selector_hasyim56

        for fid, expected_height in [
            ("hd_1080p", "height<=1080"),
            ("sd_720p", "height<=720"),
            ("video_480p", "height<=480"),
            ("video_360p", "height<=360"),
            ("video_240p", "height<=240"),
        ]:
            sel = build_format_selector_hasyim56(fid, has_ffmpeg=False)
            self.assertIn(expected_height, sel)
            self.assertIn("best[ext=mp4]/best", sel)
        lowest_sel = build_format_selector_hasyim56("video_lowest", has_ffmpeg=False)
        self.assertIn("worst[", lowest_sel)

        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.12-test"
        fake_mod.version = fake_version

        class MultiQualityYoutubeDL:
            def __init__(self, opts):
                self.opts = opts

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def extract_info(self, url, download=False):
                return {
                    "id": "Multi01",
                    "uploader_id": "multi_user",
                    "duration": 12.0,
                    "thumbnail": "https://cdn.example.com/low_thumb.jpg",
                    "thumbnails": [
                        {"url": "https://cdn.example.com/thumb_320.jpg", "width": 320, "height": 568},
                        {"url": "https://cdn.example.com/thumb_1080.jpg", "width": 1080, "height": 1920},
                    ],
                    "formats": [
                        {"vcodec": "avc1", "acodec": "mp4a", "ext": "mp4", "width": 1080, "height": 1920, "filesize": 5000000},
                        {"vcodec": "avc1", "acodec": "mp4a", "ext": "mp4", "width": 720, "height": 1280, "filesize": 3000000},
                        {"vcodec": "avc1", "acodec": "mp4a", "ext": "mp4", "width": 480, "height": 854, "filesize": 1800000},
                        {"vcodec": "avc1", "acodec": "mp4a", "ext": "mp4", "width": 360, "height": 640, "filesize": 1100000},
                        {"vcodec": "avc1", "acodec": "mp4a", "ext": "mp4", "width": 240, "height": 426, "filesize": 650000},
                        {"vcodec": "none", "acodec": "mp4a.40.2", "ext": "m4a", "abr": 128, "filesize": 192000},
                    ],
                }

        fake_mod.YoutubeDL = MultiQualityYoutubeDL
        sys.modules["yt_dlp"] = fake_mod
        sys.modules["yt_dlp.version"] = fake_version

        res = json.loads(inspect_media_hasyim56("https://www.instagram.com/reel/Multi01/", self.tmp.name))
        self.assertTrue(res["ok"])
        self.assertEqual(res["thumbnailUrl"], "https://cdn.example.com/thumb_1080.jpg")
        self.assertEqual(res["embedUrl"], "https://www.instagram.com/reel/Multi01/embed/")

        fmt_ids = [f["id"] for f in res["formats"]]
        for expected in ("hd_1080p", "sd_720p", "video_480p", "video_360p", "video_240p", "video_lowest", "audio_m4a", "audio_128k"):
            self.assertIn(expected, fmt_ids)

        # Must NOT claim 320 kbps or 192 kbps when source audio is only 128 kbps
        self.assertNotIn("audio_320k", fmt_ids)
        self.assertNotIn("audio_256k", fmt_ids)
        self.assertNotIn("audio_192k", fmt_ids)
        self.assertEqual(res["availableMaxAudioKbps"], 128)

    def test_bounded_probe_budget_and_cached_handoff_with_fallback(self):
        from hasyim56_ytdlp.adapter_hasyim56 import make_progress_hook_hasyim56
        from hasyim56_ytdlp.config_hasyim56 import HASYIM56_INSPECT_PROBE_MAX_URLS

        # 1. HLS fragment progress works even when downloaded_bytes and total_bytes are 0
        frag_events = []
        hook = make_progress_hook_hasyim56("job_hls_1", on_progress=lambda p: frag_events.append(p))
        hook({"status": "downloading", "fragment_index": 3, "fragment_count": 6, "downloaded_bytes": 0})
        self.assertEqual(frag_events[0]["stage"], "DOWNLOADING")
        self.assertEqual(frag_events[0]["progress"], 50)

        # 2. Bounded probing + cached process_ie_result handoff + fallback when cache expires
        fake_net = types.ModuleType("yt_dlp.networking")

        class FakeReq:
            def __init__(self, url, headers=None, method="GET"):
                self.url = url
                self.headers = headers or {}
                self.method = method

        fake_net.Request = FakeReq
        sys.modules["yt_dlp.networking"] = fake_net

        probe_calls = []
        ie_calls = []
        extract_calls = []

        try:
            fake_mod = types.ModuleType("yt_dlp")
            fake_version = types.ModuleType("yt_dlp.version")
            fake_version.__version__ = "2026.12.12-test"
            fake_mod.version = fake_version

            class FakeResp:
                def __init__(self, headers):
                    self.headers = headers

                def close(self):
                    pass

            class CachedYoutubeDL:
                fail_process_ie = False

                def __init__(self, opts):
                    self.opts = opts

                def __enter__(self):
                    return self

                def __exit__(self, exc_type, exc, tb):
                    return False

                def prepare_filename(self, info):
                    return self.opts.get("outtmpl", "")

                def urlopen(self, req):
                    probe_calls.append(req.url)
                    return FakeResp({"Content-Length": "2048000"})

                def extract_info(self, url, download=False):
                    extract_calls.append((url, download))
                    if download:
                        with open(self.opts["outtmpl"], "wb") as fh:
                            fh.write(b"\x00\x00\x00\x18ftypmp42" + b"0" * 64)
                    return {
                        "id": "Cache01",
                        "uploader_id": "cache_user",
                        "duration": 10.0,
                        "formats": [
                            {"vcodec": "avc1", "acodec": "mp4a", "ext": "mp4", "width": 1080, "height": 1920, "tbr": 800, "url": f"https://cdn.example.com/v1080_{i}.mp4"}
                            for i in range(6)
                        ]
                        + [
                            {"vcodec": "none", "acodec": "mp4a.40.2", "ext": "m4a", "abr": 128, "url": f"https://cdn.example.com/a_{i}.m4a"}
                            for i in range(4)
                        ],
                    }

                def process_ie_result(self, info_dict, download=True):
                    ie_calls.append(info_dict["id"])
                    if CachedYoutubeDL.fail_process_ie:
                        raise RuntimeError("HTTP Error 403: URL signature expired")
                    hooks = self.opts.get("progress_hooks") or []
                    for h in hooks:
                        h({"status": "downloading", "downloaded_bytes": 512, "total_bytes": 1024})
                    with open(self.opts["outtmpl"], "wb") as fh:
                        fh.write(b"\x00\x00\x00\x18ftypmp42" + b"0" * 64)
                    for h in hooks:
                        h({"status": "finished", "downloaded_bytes": 1024, "total_bytes": 1024})
                    return info_dict

            fake_mod.YoutubeDL = CachedYoutubeDL
            sys.modules["yt_dlp"] = fake_mod
            sys.modules["yt_dlp.version"] = fake_version

            inspect_res = json.loads(
                inspect_media_hasyim56("https://www.instagram.com/reel/Cache01/", self.tmp.name)
            )
            self.assertTrue(inspect_res["ok"])
            self.assertLessEqual(len(probe_calls), HASYIM56_INSPECT_PROBE_MAX_URLS)

            stages = []
            dl1 = json.loads(
                start_download_hasyim56(
                    job_id="job_cache_hit",
                    url="https://www.instagram.com/reel/Cache01/",
                    work_dir=self.tmp.name,
                    progress_callback=lambda raw: stages.append(json.loads(raw)["stage"]),
                )
            )
            self.assertTrue(dl1["ok"])
            self.assertEqual(ie_calls, ["Cache01"])
            # Should NOT have re-scraped extract_info on cache hit!
            self.assertEqual(len([d for _, d in extract_calls if d]), 0)
            for expected_stage in ("INITIALIZING", "VALIDATING", "EXTRACTING", "PROCESSING", "DOWNLOADING", "FINISHED_DOWNLOAD"):
                self.assertIn(expected_stage, stages)

            # Expired CDN cache falls back to fresh extract_info(download=True)
            CachedYoutubeDL.fail_process_ie = True
            dl2 = json.loads(
                start_download_hasyim56(
                    job_id="job_cache_fallback",
                    url="https://www.instagram.com/reel/Cache01/",
                    work_dir=self.tmp.name,
                )
            )
            self.assertTrue(dl2["ok"])
            self.assertEqual(len([d for _, d in extract_calls if d]), 1)
        finally:
            sys.modules.pop("yt_dlp.networking", None)

    def test_youtube_url_validation_and_platform_detection(self):
        from hasyim56_ytdlp import (
            YOUTUBE_FOLDER_NAME,
            detect_platform_from_url_hasyim56,
            validate_youtube_url_hasyim56,
        )

        self.assertEqual(YOUTUBE_FOLDER_NAME, "Youtube")
        self.assertEqual(
            detect_platform_from_url_hasyim56("https://www.youtube.com/watch?v=dQw4w9WgXcQ"),
            "youtube",
        )
        self.assertEqual(
            detect_platform_from_url_hasyim56("https://youtu.be/dQw4w9WgXcQ"),
            "youtube",
        )
        self.assertEqual(
            detect_platform_from_url_hasyim56("https://www.instagram.com/reel/AbC_123/"),
            "instagram",
        )

        valid_cases = [
            ("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL123", "https://www.youtube.com/watch?v=dQw4w9WgXcQ", "dQw4w9WgXcQ", "VIDEO"),
            ("https://youtu.be/abcDEF12345?t=10", "https://www.youtube.com/watch?v=abcDEF12345", "abcDEF12345", "VIDEO"),
            ("https://www.youtube.com/shorts/shortID9876", "https://www.youtube.com/shorts/shortID9876", "shortID9876", "REEL"),
            ("https://m.youtube.com/live/liveID12345", "https://www.youtube.com/watch?v=liveID12345", "liveID12345", "VIDEO"),
            ("https://www.youtube-nocookie.com/embed/embedID1234", "https://www.youtube.com/watch?v=embedID1234", "embedID1234", "VIDEO"),
            ("https://music.youtube.com/watch?v=musicID1234", "https://www.youtube.com/watch?v=musicID1234", "musicID1234", "VIDEO"),
        ]
        for raw, expected_norm, expected_id, expected_type in valid_cases:
            norm, vid, mtype = validate_youtube_url_hasyim56(raw)
            self.assertEqual(norm, expected_norm)
            self.assertEqual(vid, expected_id)
            self.assertEqual(mtype, expected_type)

        for bad in [
            "",
            "http://www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://user:pass@www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://127.0.0.1/watch?v=dQw4w9WgXcQ",
            "https://www.youtube.com:8443/watch?v=dQw4w9WgXcQ",
            "https://evil.example.com/watch?v=dQw4w9WgXcQ",
            "https://www.youtube.com/shorts/../etc/passwd",
            "https://www.youtube.com/watch",
        ]:
            with self.assertRaises(Hasyim56EngineError):
                validate_youtube_url_hasyim56(bad)

    def test_youtube_inspect_download_folder_youtube_and_errors(self):
        from hasyim56_ytdlp.config_hasyim56 import build_format_selector_hasyim56

        yt_sel = build_format_selector_hasyim56("hd_1080p", has_ffmpeg=False, platform="youtube")
        self.assertIn("height<=1080", yt_sel)
        opts = build_ydl_options_hasyim56(
            config=Hasyim56RuntimeConfig(work_dir=self.tmp.name),
            extract_only=True,
            platform="youtube",
        )
        self.assertEqual(opts["source_address"], "0.0.0.0")

        _install_fake_ytdlp("success")
        yt_inspect = json.loads(
            inspect_media_hasyim56("https://www.youtube.com/watch?v=dQw4w9WgXcQ", self.tmp.name)
        )
        self.assertTrue(yt_inspect["ok"])
        self.assertEqual(yt_inspect["platform"], "YOUTUBE")
        self.assertEqual(yt_inspect["targetFolder"], "Youtube")
        self.assertEqual(yt_inspect["embedUrl"], "https://www.youtube.com/embed/dQw4w9WgXcQ")

        yt_dl = json.loads(
            start_download_hasyim56(
                job_id="job_yt_1",
                url="https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                work_dir=self.tmp.name,
                format_id="hd_1080p",
            )
        )
        self.assertTrue(yt_dl["ok"])
        self.assertEqual(yt_dl["platform"], "YOUTUBE")
        self.assertEqual(yt_dl["targetFolder"], "Youtube")
        self.assertIn("hasyim56_youtube_", os.path.basename(yt_dl["filePath"]))
        self.assertTrue(os.path.isfile(yt_dl["filePath"]))

        age_err = classify_ytdlp_exception_hasyim56(RuntimeError("Sign in to confirm your age"))
        self.assertEqual(age_err.code, "ACCESS_DENIED")
        member_err = classify_ytdlp_exception_hasyim56(RuntimeError("This video is members-only"))
        self.assertEqual(member_err.code, "ACCESS_DENIED")

    def test_requested_format_not_available_classification_and_inspect_selector(self):
        from hasyim56_ytdlp.config_hasyim56 import (
            build_format_selector_hasyim56,
            build_inspect_format_selector_hasyim56,
            is_playable_format_hasyim56,
            summarize_available_formats_hasyim56,
        )

        # Error classification: must be FORMAT_UNAVAILABLE and non-retryable (not INTERNAL_ERROR)
        fmt_err = classify_ytdlp_exception_hasyim56(
            RuntimeError("[youtube] Vva-X88WrTc: Requested format is not available. Use --list-formats for a list of available formats")
        )
        self.assertEqual(fmt_err.code, "FORMAT_UNAVAILABLE")
        self.assertFalse(fmt_err.retryable)

        # Inspect options must use non-restrictive selector so skip_download does not fail on adaptive-only Shorts/videos
        inspect_no_ff = build_ydl_options_hasyim56(
            config=Hasyim56RuntimeConfig(work_dir=self.tmp.name),
            format_id="hd_1080p",
            extract_only=True,
            platform="youtube",
        )
        self.assertEqual(inspect_no_ff["format"], build_inspect_format_selector_hasyim56(False, "youtube"))
        self.assertIn("bestvideo", inspect_no_ff["format"])
        self.assertIn("bestaudio", inspect_no_ff["format"])

        # Download selector for YouTube without FFmpeg includes non-MP4 progressive fallback before final best
        yt_dl_sel = build_format_selector_hasyim56("hd_1080p", has_ffmpeg=False, platform="youtube")
        self.assertIn("best[height<=1080][vcodec!=none][acodec!=none]/", yt_dl_sel)
        self.assertIn("best[width<=1080][vcodec!=none][acodec!=none]/", yt_dl_sel)
        self.assertIn("best[ext=mp4]/best", yt_dl_sel)

        # Storyboard / mhtml / DRM formats are excluded from playable pool
        self.assertFalse(is_playable_format_hasyim56({"format_id": "sb0", "ext": "mhtml", "format_note": "storyboard", "vcodec": "images", "acodec": "none"}))
        self.assertFalse(is_playable_format_hasyim56({"format_id": "drm1", "ext": "mp4", "vcodec": "avc1", "acodec": "mp4a", "has_drm": True}))
        self.assertTrue(is_playable_format_hasyim56({"format_id": "18", "ext": "mp4", "vcodec": "avc1", "acodec": "mp4a", "height": 360}))

        summary = summarize_available_formats_hasyim56([
            {"format_id": "sb0", "ext": "mhtml", "format_note": "storyboard"},
            {"format_id": "248", "ext": "webm", "vcodec": "vp9", "acodec": "none", "width": 1920, "height": 1080},
            {"format_id": "251", "ext": "webm", "vcodec": "none", "acodec": "opus", "abr": 160},
            {"format_id": "18", "ext": "mp4", "vcodec": "avc1", "acodec": "mp4a", "width": 640, "height": 360},
        ])
        self.assertIn("progressive: 1", summary)
        self.assertIn("video-only: 1", summary)
        self.assertIn("audio-only: 1", summary)

    def test_adaptive_format_fallback_scenarios(self):
        from hasyim56_ytdlp.config_hasyim56 import select_adaptive_format_candidates_hasyim56

        # 1. Regular YouTube video (progressive + adaptive): returns progressive fallback first without FFmpeg
        regular_formats = [
            {"format_id": "137", "ext": "mp4", "vcodec": "avc1", "acodec": "none", "width": 1920, "height": 1080, "tbr": 2500},
            {"format_id": "140", "ext": "m4a", "vcodec": "none", "acodec": "mp4a", "abr": 128},
            {"format_id": "18", "ext": "mp4", "vcodec": "avc1", "acodec": "mp4a", "width": 640, "height": 360, "tbr": 600},
        ]
        cands, err = select_adaptive_format_candidates_hasyim56(regular_formats, "hd_1080p", has_ffmpeg=False, platform="youtube")
        self.assertIsNone(err)
        self.assertTrue(len(cands) >= 2)
        self.assertIn("18", cands)

        # 2. YouTube Shorts (9:16 portrait, non-MP4 progressive webm)
        shorts_formats = [
            {"format_id": "sb0", "ext": "mhtml", "format_note": "storyboard"},
            {"format_id": "43", "ext": "webm", "vcodec": "vp8", "acodec": "vorbis", "width": 360, "height": 640, "tbr": 450},
        ]
        cands_shorts, err_shorts = select_adaptive_format_candidates_hasyim56(shorts_formats, "hd_1080p", has_ffmpeg=False, platform="youtube")
        self.assertIsNone(err_shorts)
        self.assertIn("best[vcodec!=none][acodec!=none]/best", cands_shorts)
        self.assertIn("43", cands_shorts)

        # 3. Separate video + audio ONLY (no progressive):
        #    - Without FFmpeg: must NOT silently drop audio -> FFMPEG_UNAVAILABLE
        dash_only_formats = [
            {"format_id": "399", "ext": "mp4", "vcodec": "av01", "acodec": "none", "width": 1080, "height": 1920, "tbr": 1800},
            {"format_id": "251", "ext": "webm", "vcodec": "none", "acodec": "opus", "abr": 128},
        ]
        cands_no_ff, err_no_ff = select_adaptive_format_candidates_hasyim56(dash_only_formats, "hd_1080p", has_ffmpeg=False, platform="youtube")
        self.assertEqual(cands_no_ff, [])
        self.assertEqual(err_no_ff, "FFMPEG_UNAVAILABLE")

        #    - With FFmpeg: merges bestvideo + bestaudio
        cands_with_ff, err_with_ff = select_adaptive_format_candidates_hasyim56(dash_only_formats, "hd_1080p", has_ffmpeg=True, platform="youtube")
        self.assertIsNone(err_with_ff)
        self.assertIn("399+251", cands_with_ff)

        # 4. Storyboard-only / empty -> FORMAT_UNAVAILABLE
        cands_empty, err_empty = select_adaptive_format_candidates_hasyim56(
            [{"format_id": "sb0", "ext": "mhtml", "format_note": "storyboard"}],
            "hd_1080p",
            has_ffmpeg=False,
            platform="youtube",
        )
        self.assertEqual(cands_empty, [])
        self.assertEqual(err_empty, "FORMAT_UNAVAILABLE")

        # 5. Truly silent video-only source (no audio track at all)
        silent_formats = [
            {"format_id": "134", "ext": "mp4", "vcodec": "avc1", "acodec": "none", "width": 360, "height": 640, "tbr": 400},
        ]
        cands_silent, err_silent = select_adaptive_format_candidates_hasyim56(silent_formats, "hd_1080p", has_ffmpeg=False, platform="youtube")
        self.assertIsNone(err_silent)
        self.assertIn("134", cands_silent)

    def test_engine_recovers_from_requested_format_not_available_on_shorts_and_cache(self):
        seen_formats = []
        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.12-test"
        fake_mod.version = fake_version

        shorts_info = {
            "id": "Vva-X88WrTc",
            "title": "Sample YouTube Short",
            "uploader_id": "short_creator",
            "duration": 18.0,
            "formats": [
                {"format_id": "sb0", "ext": "mhtml", "format_note": "storyboard"},
                {"format_id": "247", "ext": "webm", "vcodec": "vp9", "acodec": "none", "width": 720, "height": 1280, "tbr": 900},
                {"format_id": "251", "ext": "webm", "vcodec": "none", "acodec": "opus", "abr": 128},
                {"format_id": "muxed_webm", "ext": "webm", "vcodec": "vp8", "acodec": "vorbis", "width": 360, "height": 640, "tbr": 480},
            ],
        }

        class StrictThenAdaptiveYoutubeDL:
            def __init__(self, opts):
                self.opts = opts

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def prepare_filename(self, info):
                return self.opts.get("outtmpl", "")

            def _maybe_write(self):
                outtmpl = self.opts.get("outtmpl")
                if outtmpl:
                    with open(outtmpl, "wb") as fh:
                        fh.write(b"\x00\x00\x00\x18ftypmp42" + b"0" * 64)

            def extract_info(self, url, download=False):
                fmt = self.opts.get("format")
                seen_formats.append((download, fmt, bool(self.opts.get("ignore_no_formats_error"))))
                if not download:
                    if fmt and fmt != "best/bestvideo/bestaudio":
                        raise RuntimeError("[youtube] Vva-X88WrTc: Requested format is not available. Use --list-formats for a list of available formats")
                    return shorts_info
                # Simulate yt-dlp rejecting the primary selector while succeeding on adaptive fallback
                if fmt != "muxed_webm":
                    raise RuntimeError("[youtube] Vva-X88WrTc: Requested format is not available. Use --list-formats for a list of available formats")
                self._maybe_write()
                return shorts_info

            def process_ie_result(self, info_dict, download=True):
                fmt = self.opts.get("format")
                seen_formats.append(("cache", fmt, False))
                if fmt != "muxed_webm":
                    raise RuntimeError("[youtube] Vva-X88WrTc: Requested format is not available. Use --list-formats for a list of available formats")
                self._maybe_write()
                return info_dict

        fake_mod.YoutubeDL = StrictThenAdaptiveYoutubeDL
        sys.modules["yt_dlp"] = fake_mod
        sys.modules["yt_dlp.version"] = fake_version

        inspect_res = json.loads(
            inspect_media_hasyim56("https://www.youtube.com/shorts/Vva-X88WrTc", self.tmp.name)
        )
        self.assertTrue(inspect_res["ok"])
        self.assertEqual(inspect_res["mediaType"], "REEL")
        self.assertEqual(inspect_res["targetFolder"], "Youtube")
        # Ensure storyboard format was filtered out
        self.assertTrue(all("mhtml" not in str(f.get("codec", "")).lower() for f in inspect_res["formats"]))

        # Cache-hit download fails on strict selector -> recovers adaptively via discovered format_id
        dl_res = json.loads(
            start_download_hasyim56(
                job_id="job_yt_short_fb",
                url="https://www.youtube.com/shorts/Vva-X88WrTc",
                work_dir=self.tmp.name,
                format_id="hd_1080p",
            )
        )
        self.assertTrue(dl_res["ok"])
        self.assertEqual(dl_res["resolvedFormatSelector"], "muxed_webm")
        self.assertTrue(os.path.isfile(dl_res["filePath"]))
        self.assertIn(("cache", "muxed_webm", False), seen_formats)

    def test_separate_stream_pair_selection_and_native_mux_signal(self):
        from hasyim56_ytdlp.config_hasyim56 import (
            pick_separate_stream_pair_hasyim56,
            select_adaptive_format_candidates_hasyim56,
        )

        # Prefers H.264/MP4 + AAC/M4A even when higher-bitrate VP9/Opus exists at same height
        mixed_dash = [
            {"format_id": "248", "ext": "webm", "vcodec": "vp9", "acodec": "none", "width": 1920, "height": 1080, "tbr": 3200},
            {"format_id": "137", "ext": "mp4", "vcodec": "avc1.640028", "acodec": "none", "width": 1920, "height": 1080, "tbr": 2400},
            {"format_id": "136", "ext": "mp4", "vcodec": "avc1.4d401f", "acodec": "none", "width": 1280, "height": 720, "tbr": 1200},
            {"format_id": "134", "ext": "mp4", "vcodec": "avc1.4d401e", "acodec": "none", "width": 640, "height": 360, "tbr": 500},
            {"format_id": "251", "ext": "webm", "vcodec": "none", "acodec": "opus", "abr": 160},
            {"format_id": "140", "ext": "m4a", "vcodec": "none", "acodec": "mp4a.40.2", "abr": 128},
        ]
        pair_1080 = pick_separate_stream_pair_hasyim56(mixed_dash, "hd_1080p", platform="youtube")
        self.assertIsNotNone(pair_1080)
        self.assertEqual(pair_1080[0]["format_id"], "137")
        self.assertEqual(pair_1080[1]["format_id"], "140")

        pair_720 = pick_separate_stream_pair_hasyim56(mixed_dash, "sd_720p", platform="youtube")
        self.assertEqual(pair_720[0]["format_id"], "136")
        self.assertEqual(pair_720[1]["format_id"], "140")

        pair_low = pick_separate_stream_pair_hasyim56(mixed_dash, "video_lowest", platform="youtube")
        self.assertEqual(pair_low[0]["format_id"], "134")
        self.assertEqual(pair_low[1]["format_id"], "140")

        # Falls back to VP9 + Opus when no H.264/AAC exists
        webm_only = [
            {"format_id": "248", "ext": "webm", "vcodec": "vp9", "acodec": "none", "width": 1920, "height": 1080, "tbr": 2200},
            {"format_id": "251", "ext": "webm", "vcodec": "none", "acodec": "opus", "abr": 128},
        ]
        pair_webm = pick_separate_stream_pair_hasyim56(webm_only, "hd_1080p", platform="youtube")
        self.assertEqual(pair_webm[0]["format_id"], "248")
        self.assertEqual(pair_webm[1]["format_id"], "251")

        # Returns NATIVE_MUX_REQUIRED when native_muxer_available=True and FFMPEG_UNAVAILABLE when False
        c_no, b_no = select_adaptive_format_candidates_hasyim56(
            mixed_dash, "hd_1080p", has_ffmpeg=False, platform="youtube", native_muxer_available=False
        )
        self.assertEqual((c_no, b_no), ([], "FFMPEG_UNAVAILABLE"))

        c_yes, b_yes = select_adaptive_format_candidates_hasyim56(
            mixed_dash, "hd_1080p", has_ffmpeg=False, platform="youtube", native_muxer_available=True
        )
        self.assertEqual((c_yes, b_yes), ([], "NATIVE_MUX_REQUIRED"))

    def test_environment_reports_native_muxer_without_lying_about_ffmpeg_cli(self):
        _install_fake_ytdlp("success")
        init_res = json.loads(initialize_engine_hasyim56(self.tmp.name, None, True))
        self.assertTrue(init_res["ok"])
        self.assertFalse(init_res["ffmpegAvailable"])
        self.assertTrue(init_res["nativeMuxerAvailable"])

        info_res = json.loads(get_engine_info_hasyim56(self.tmp.name, None, True))
        self.assertFalse(info_res["ffmpegAvailable"])
        self.assertTrue(info_res["nativeMuxerAvailable"])

        env_res = json.loads(validate_environment_hasyim56(self.tmp.name, None, True))
        self.assertFalse(env_res["ffmpegAvailable"])
        self.assertTrue(env_res["nativeMuxerAvailable"])
        self.assertTrue(any("FFmpegKit/MediaMuxer" in item for item in env_res["limitations"]))

    def test_dash_only_inspect_and_dual_stream_download_fast_path_and_fallback(self):
        dash_info = {
            "id": "DashOnly012",
            "title": "DASH Only Video",
            "uploader_id": "dash_creator",
            "duration": 20.0,
            "formats": [
                {"format_id": "137", "ext": "mp4", "vcodec": "avc1.640028", "acodec": "none", "width": 1080, "height": 1920, "filesize": 4000000, "tbr": 1600},
                {"format_id": "140", "ext": "m4a", "vcodec": "none", "acodec": "mp4a.40.2", "abr": 128, "filesize": 320000},
            ],
        }

        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.12-test"
        fake_mod.version = fake_version

        state = {"mode": "ok", "seen_formats": []}

        class DashYoutubeDL:
            def __init__(self, opts):
                self.opts = opts

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def prepare_filename(self, info):
                ext = "m4a" if self.opts.get("format") == "140" else "mp4"
                return self.opts["outtmpl"].replace("%(ext)s", ext)

            def _do_dl(self):
                fmt = self.opts.get("format")
                state["seen_formats"].append(fmt)
                if state["mode"] == "fail_audio" and fmt in ("140", "bestaudio[ext=m4a]/bestaudio"):
                    raise RuntimeError("HTTP Error 503: Audio stream unavailable")
                if state["mode"] == "cancel_audio" and fmt in ("140", "bestaudio[ext=m4a]/bestaudio"):
                    cancel_job_hasyim56("job_dash_cancel")
                if fmt not in ("137", "140", "bestvideo[ext=mp4]/bestvideo", "bestaudio[ext=m4a]/bestaudio"):
                    raise RuntimeError("Requested format is not available")
                out = self.prepare_filename(dash_info)
                hooks = self.opts.get("progress_hooks") or []
                for h in hooks:
                    h({"status": "downloading", "downloaded_bytes": 512, "total_bytes": 1024, "filename": out})
                with open(out, "wb") as fh:
                    fh.write(b"\x00\x00\x00\x18ftypisom" + b"x" * 128)
                for h in hooks:
                    h({"status": "finished", "downloaded_bytes": 1024, "total_bytes": 1024, "filename": out})
                return dash_info

            def extract_info(self, url, download=False):
                if not download:
                    return dash_info
                return self._do_dl()

            def process_ie_result(self, info_dict, download=True):
                return self._do_dl()

        fake_mod.YoutubeDL = DashYoutubeDL
        sys.modules["yt_dlp"] = fake_mod
        sys.modules["yt_dlp.version"] = fake_version

        # 1. Inspect without native muxer shows video-only / no audio; with native muxer shows combined hasAudio=True
        ins_no_mux = json.loads(
            inspect_media_hasyim56("https://www.youtube.com/watch?v=DashOnly012", self.tmp.name, None, False)
        )
        self.assertTrue(ins_no_mux["ok"])
        v_no_mux = [f for f in ins_no_mux["formats"] if not f["isAudioOnly"]]
        self.assertTrue(v_no_mux and all(not f["hasAudio"] for f in v_no_mux))

        ins_mux = json.loads(
            inspect_media_hasyim56("https://www.youtube.com/watch?v=DashOnly012", self.tmp.name, None, True)
        )
        self.assertTrue(ins_mux["ok"])
        by_id = {f["id"]: f for f in ins_mux["formats"]}
        self.assertIn("hd_1080p", by_id)
        self.assertTrue(by_id["hd_1080p"]["hasAudio"])
        self.assertEqual(by_id["hd_1080p"]["sizeBytes"], 4320000)

        # 2. Fast-path cached download downloads both separate streams and returns requiresMux=True
        stages = []
        dl_ok = json.loads(
            start_download_hasyim56(
                "job_dash_ok",
                "https://www.youtube.com/watch?v=DashOnly012",
                self.tmp.name,
                "hd_1080p",
                None,
                lambda raw: stages.append(json.loads(raw)["stage"]),
                True,
            )
        )
        self.assertTrue(dl_ok["ok"])
        self.assertTrue(dl_ok["requiresMux"])
        self.assertTrue(os.path.isfile(dl_ok["videoFilePath"]))
        self.assertTrue(os.path.isfile(dl_ok["audioFilePath"]))
        self.assertNotEqual(os.path.realpath(dl_ok["videoFilePath"]), os.path.realpath(dl_ok["filePath"]))
        self.assertNotEqual(os.path.realpath(dl_ok["audioFilePath"]), os.path.realpath(dl_ok["filePath"]))
        self.assertEqual(dl_ok["container"], "mp4")
        self.assertEqual(dl_ok["resolvedFormatSelector"], "137+140")
        self.assertIn("MERGING", stages)

        # 3. Failure during audio stream cleans up downloaded video temp file
        state["mode"] = "fail_audio"
        dl_fail = json.loads(
            start_download_hasyim56(
                "job_dash_fail",
                "https://www.youtube.com/watch?v=DashOnly012",
                self.tmp.name,
                "hd_1080p",
                None,
                None,
                True,
            )
        )
        self.assertFalse(dl_fail["ok"])
        leftovers = [f for f in os.listdir(self.tmp.name) if "job_dash_fail" in f]
        self.assertEqual(leftovers, [])

        # 4. Cancellation during audio stream cleans up all temp files
        state["mode"] = "cancel_audio"
        dl_cancel = json.loads(
            start_download_hasyim56(
                "job_dash_cancel",
                "https://www.youtube.com/watch?v=DashOnly012",
                self.tmp.name,
                "hd_1080p",
                None,
                None,
                True,
            )
        )
        self.assertFalse(dl_cancel["ok"])
        self.assertEqual(dl_cancel["errorCode"], "CANCELLED")
        cancel_leftovers = [f for f in os.listdir(self.tmp.name) if "job_dash_cancel" in f]
        self.assertEqual(cancel_leftovers, [])

        # 5. Uncached adaptive fallback when native_muxer_available=False still reports FFMPEG_UNAVAILABLE
        from hasyim56_ytdlp.engine_hasyim56 import clear_inspect_cache_hasyim56

        clear_inspect_cache_hasyim56()
        state["mode"] = "ok"
        dl_no_mux = json.loads(
            start_download_hasyim56(
                "job_dash_nomux",
                "https://www.youtube.com/watch?v=DashOnly012",
                self.tmp.name,
                "hd_1080p",
                None,
                None,
                False,
            )
        )
        self.assertFalse(dl_no_mux["ok"])
        self.assertEqual(dl_no_mux["errorCode"], "FFMPEG_UNAVAILABLE")

    def test_silent_video_safety_net_fetches_audio_without_path_collision(self):
        dash_info = {
            "id": "SilentNet01",
            "title": "Silent Video Safety Net",
            "uploader_id": "net_creator",
            "duration": 10.0,
            "acodec": "none",
            "vcodec": "avc1",
            "formats": [
                {"format_id": "137", "ext": "mp4", "vcodec": "avc1", "acodec": "none", "width": 1080, "height": 1920},
                {"format_id": "140", "ext": "m4a", "vcodec": "none", "acodec": "mp4a.40.2", "abr": 128},
            ],
        }

        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.12-test"
        fake_mod.version = fake_version

        class SilentReturnYoutubeDL:
            def __init__(self, opts):
                self.opts = opts

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def prepare_filename(self, info):
                if "%(ext)s" in self.opts["outtmpl"]:
                    ext = "m4a" if self.opts.get("format") == "140" else "mp4"
                    return self.opts["outtmpl"].replace("%(ext)s", ext)
                return self.opts["outtmpl"]

            def _write(self, info_dict):
                out = self.prepare_filename(info_dict)
                with open(out, "wb") as fh:
                    fh.write(b"\x00\x00\x00\x18ftypisom" + b"a" * 64)
                return info_dict

            def extract_info(self, url, download=False):
                return self._write(dict(dash_info))

            def process_ie_result(self, info_dict, download=True):
                return self._write(info_dict)

        fake_mod.YoutubeDL = SilentReturnYoutubeDL
        sys.modules["yt_dlp"] = fake_mod
        sys.modules["yt_dlp.version"] = fake_version

        # Note: cache is empty, so primary download runs directly and returns acodec="none"
        res = json.loads(
            start_download_hasyim56(
                "job_net_1",
                "https://www.youtube.com/watch?v=SilentNet01",
                self.tmp.name,
                "hd_1080p",
                None,
                None,
                True,
            )
        )
        self.assertTrue(res["ok"])
        self.assertTrue(res["requiresMux"])
        self.assertTrue(os.path.isfile(res["videoFilePath"]))
        self.assertTrue(os.path.isfile(res["audioFilePath"]))
        self.assertNotEqual(os.path.realpath(res["videoFilePath"]), os.path.realpath(res["filePath"]))
        self.assertNotEqual(os.path.realpath(res["audioFilePath"]), os.path.realpath(res["filePath"]))

    def test_long_download_resilience_options_and_backoff(self):
        from hasyim56_ytdlp.config_hasyim56 import (
            HASYIM56_MAX_FILESIZE_BYTES,
            HASYIM56_RETRY_BACKOFF_MAX_SEC,
            compute_retry_backoff_sec_hasyim56,
        )

        dl_opts = build_ydl_options_hasyim56(
            config=Hasyim56RuntimeConfig(work_dir=self.tmp.name),
            extract_only=False,
            platform="youtube",
        )
        self.assertIs(dl_opts["continuedl"], True)
        self.assertIs(dl_opts["nopart"], False)
        self.assertIs(dl_opts["updatetime"], False)
        self.assertIs(dl_opts["skip_unavailable_fragments"], False)
        self.assertGreaterEqual(dl_opts["retries"], 5)
        self.assertGreaterEqual(dl_opts["fragment_retries"], 5)
        self.assertGreaterEqual(dl_opts["file_access_retries"], 2)
        self.assertGreaterEqual(dl_opts["extractor_retries"], 3)
        self.assertGreaterEqual(dl_opts["socket_timeout"], 25)
        self.assertEqual(dl_opts["http_chunk_size"], 10 * 1024 * 1024)
        self.assertGreaterEqual(dl_opts["concurrent_fragment_downloads"], 2)
        self.assertGreaterEqual(dl_opts["buffersize"], 32 * 1024)
        self.assertEqual(dl_opts["max_filesize"], HASYIM56_MAX_FILESIZE_BYTES)
        self.assertGreaterEqual(dl_opts["max_filesize"], 1024 * 1024 * 1024)

        sleep_fns = dl_opts["retry_sleep_functions"]
        for key in ("http", "fragment", "file_access", "extractor"):
            self.assertIn(key, sleep_fns)
            self.assertTrue(callable(sleep_fns[key]))
        self.assertLess(compute_retry_backoff_sec_hasyim56(1), compute_retry_backoff_sec_hasyim56(3))
        self.assertLessEqual(compute_retry_backoff_sec_hasyim56(50), HASYIM56_RETRY_BACKOFF_MAX_SEC)

        inspect_opts = build_ydl_options_hasyim56(
            config=Hasyim56RuntimeConfig(work_dir=self.tmp.name),
            extract_only=True,
            platform="youtube",
        )
        self.assertLessEqual(inspect_opts["socket_timeout"], 12)
        self.assertEqual(inspect_opts["retries"], 1)
        self.assertEqual(inspect_opts["extractor_retries"], 1)
        self.assertIs(inspect_opts["check_formats"], False)

    def test_transient_network_errors_classified_as_retryable(self):
        retryable_samples = [
            ("IncompleteRead(1024 bytes read, 4096 more expected)", "NETWORK_ERROR"),
            ("ConnectionResetError: [Errno 104] Connection reset by peer", "NETWORK_ERROR"),
            ("RemoteDisconnected: Remote end closed connection without response", "NETWORK_ERROR"),
            ("Broken pipe", "NETWORK_ERROR"),
            ("EOF occurred in violation of protocol", "NETWORK_ERROR"),
            ("HTTP Error 502: Bad Gateway", "NETWORK_ERROR"),
            ("HTTP Error 503: Service Unavailable", "NETWORK_ERROR"),
            ("HTTP Error 504: Gateway Timeout", "TIMEOUT"),
            ("Unable to download video data: HTTP Error 500: Internal Server Error", "NETWORK_ERROR"),
            ("giving up after 10 fragment retries", "NETWORK_ERROR"),
            ("Read timed out. (read timeout=30)", "TIMEOUT"),
        ]
        for msg, expected_code in retryable_samples:
            err = classify_ytdlp_exception_hasyim56(RuntimeError(msg))
            self.assertEqual(err.code, expected_code, f"Failed for: {msg}")
            self.assertTrue(err.retryable, f"Expected retryable=True for: {msg}")

        denied = classify_ytdlp_exception_hasyim56(RuntimeError("HTTP Error 403: Login required"))
        self.assertEqual(denied.code, "ACCESS_DENIED")
        self.assertFalse(denied.retryable)

        missing = classify_ytdlp_exception_hasyim56(RuntimeError("HTTP Error 404: Not Found"))
        self.assertEqual(missing.code, "MEDIA_UNAVAILABLE")
        self.assertFalse(missing.retryable)

    def test_engine_resumes_after_transient_drop_with_monotonic_progress_and_temp_cleanup(self):
        from unittest.mock import patch

        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.12-test"
        fake_mod.version = fake_version

        state = {"attempts": 0, "part_existed_on_retry": False}

        class ResumingYoutubeDL:
            def __init__(self, opts):
                self.opts = opts

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def prepare_filename(self, info):
                return self.opts["outtmpl"]

            def extract_info(self, url, download=False):
                state["attempts"] += 1
                out = self.opts["outtmpl"]
                part_path = out + ".part"
                hooks = self.opts.get("progress_hooks") or []
                if state["attempts"] == 1:
                    with open(part_path, "wb") as fh:
                        fh.write(b"\x00\x00\x00\x18ftypmp42" + b"p" * 32)
                    for h in hooks:
                        h({"status": "downloading", "downloaded_bytes": 600, "total_bytes": 1000, "filename": out})
                    raise RuntimeError("IncompleteRead(600 bytes read, 400 more expected)")

                state["part_existed_on_retry"] = os.path.isfile(part_path)
                # Simulate yt-dlp reporting a lower percentage on resume tick before finishing
                for h in hooks:
                    h({"status": "downloading", "downloaded_bytes": 200, "total_bytes": 1000, "filename": out})
                if os.path.isfile(part_path):
                    os.remove(part_path)
                with open(out, "wb") as fh:
                    fh.write(b"\x00\x00\x00\x18ftypmp42" + b"f" * 128)
                for h in hooks:
                    h({"status": "finished", "downloaded_bytes": 1000, "total_bytes": 1000, "filename": out})
                return {"id": "Resume01234", "title": "Long Video", "ext": "mp4", "uploader_id": "creator"}

        fake_mod.YoutubeDL = ResumingYoutubeDL
        sys.modules["yt_dlp"] = fake_mod
        sys.modules["yt_dlp.version"] = fake_version

        dl_progress = []
        with patch("hasyim56_ytdlp.engine_hasyim56.compute_retry_backoff_sec_hasyim56", return_value=0.01):
            res = json.loads(
                start_download_hasyim56(
                    job_id="job_resume_ok",
                    url="https://www.youtube.com/watch?v=Resume01234",
                    work_dir=self.tmp.name,
                    progress_callback=lambda raw: (
                        lambda ev: dl_progress.append(ev["progress"])
                        if ev.get("stage") == "DOWNLOADING"
                        else None
                    )(json.loads(raw)),
                )
            )
        self.assertTrue(res["ok"])
        self.assertEqual(state["attempts"], 2)
        self.assertTrue(state["part_existed_on_retry"])
        self.assertTrue(os.path.isfile(res["filePath"]))
        self.assertEqual(dl_progress, sorted(dl_progress))
        self.assertFalse(any(name.endswith((".part", ".ytdl")) for name in os.listdir(self.tmp.name)))

    def test_engine_cancel_during_retry_backoff_cleans_temp_files(self):
        import threading
        from unittest.mock import patch

        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.12-test"
        fake_mod.version = fake_version

        class FailingYoutubeDL:
            def __init__(self, opts):
                self.opts = opts

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def prepare_filename(self, info):
                return self.opts["outtmpl"]

            def extract_info(self, url, download=False):
                part_path = self.opts["outtmpl"] + ".part"
                with open(part_path, "wb") as fh:
                    fh.write(b"partial-data")
                timer = threading.Timer(0.05, cancel_job_hasyim56, args=("job_cancel_backoff",))
                timer.start()
                raise RuntimeError("Read timed out. (read timeout=30)")

        fake_mod.YoutubeDL = FailingYoutubeDL
        sys.modules["yt_dlp"] = fake_mod
        sys.modules["yt_dlp.version"] = fake_version

        with patch("hasyim56_ytdlp.engine_hasyim56.compute_retry_backoff_sec_hasyim56", return_value=2.0):
            res = json.loads(
                start_download_hasyim56(
                    job_id="job_cancel_backoff",
                    url="https://www.youtube.com/watch?v=Cancel01234",
                    work_dir=self.tmp.name,
                )
            )
        self.assertFalse(res["ok"])
        self.assertEqual(res["errorCode"], "CANCELLED")
        leftovers = [f for f in os.listdir(self.tmp.name) if "job_cancel_backoff" in f]
        self.assertEqual(leftovers, [])

    def test_no_video_in_post_classified_for_instaloader_fallback(self):
        for msg in [
            "ERROR: [Instagram] AbCdEf12: There is no video in this post",
            "No video in this post",
            "This post does not contain any video",
        ]:
            err = classify_ytdlp_exception_hasyim56(RuntimeError(msg))
            self.assertEqual(err.code, "NO_VIDEO_MEDIA", f"Failed for: {msg}")
            self.assertFalse(err.retryable, f"Expected retryable=False for: {msg}")

    def test_granular_error_classification_redaction_and_jittered_backoff(self):
        from hasyim56_ytdlp.adapter_hasyim56 import Hasyim56YdlLogger
        from hasyim56_ytdlp.config_hasyim56 import compute_retry_backoff_sec_hasyim56
        from hasyim56_ytdlp.errors_hasyim56 import redact_sensitive_text_hasyim56

        conn_to = classify_ytdlp_exception_hasyim56(
            RuntimeError("HTTPSConnection(host='www.instagram.com', port=443): Connection to www.instagram.com timed out.")
        )
        self.assertEqual(conn_to.code, "TIMEOUT")
        self.assertEqual(conn_to.error_category, "CONNECTION_TIMEOUT")
        self.assertTrue(conn_to.retryable)

        webpage_err = classify_ytdlp_exception_hasyim56(RuntimeError("Unable to download webpage: Connection reset"))
        self.assertEqual(webpage_err.code, "NETWORK_ERROR")
        self.assertEqual(webpage_err.error_category, "CONNECTION_RESET")
        self.assertTrue(webpage_err.retryable)

        dns_err = classify_ytdlp_exception_hasyim56(RuntimeError("Unable to download webpage: Temporary failure in name resolution"))
        self.assertEqual(dns_err.code, "NETWORK_ERROR")
        self.assertEqual(dns_err.error_category, "DNS_FAILURE")
        self.assertTrue(dns_err.retryable)

        ssl_err = classify_ytdlp_exception_hasyim56(RuntimeError("Unable to download webpage: SSL certificate verify failed"))
        self.assertEqual(ssl_err.code, "NETWORK_ERROR")
        self.assertEqual(ssl_err.error_category, "SSL_ERROR")
        self.assertFalse(ssl_err.retryable)

        srv_err = classify_ytdlp_exception_hasyim56(RuntimeError("Unable to download webpage: HTTP Error 502: Bad Gateway"))
        self.assertEqual(srv_err.code, "NETWORK_ERROR")
        self.assertEqual(srv_err.error_category, "SERVER_ERROR")
        self.assertEqual(srv_err.http_status, 502)
        self.assertTrue(srv_err.retryable)

        ext_err = classify_ytdlp_exception_hasyim56(RuntimeError("Unable to extract video data from extractor"))
        self.assertEqual(ext_err.code, "EXTRACTION_FAILED")
        self.assertEqual(ext_err.error_category, "EXTRACTOR_INCOMPATIBLE")

        logs = []
        logger = Hasyim56YdlLogger(lambda lvl, msg: logs.append((lvl, msg)))
        logger.warning("Cookie: sessionid=supersecret; Authorization: Bearer tok123 password=pw999")
        self.assertEqual(len(logs), 1)
        self.assertNotIn("supersecret", logs[0][1])
        self.assertNotIn("tok123", logs[0][1])
        self.assertNotIn("pw999", logs[0][1])
        self.assertIn("[REDACTED]", redact_sensitive_text_hasyim56("sessionid=abc123"))

        self.assertEqual(compute_retry_backoff_sec_hasyim56(1, jitter=False), 1.5)
        jittered = compute_retry_backoff_sec_hasyim56(1, jitter=True, retry_after_sec=4.0)
        self.assertGreaterEqual(jittered, 3.0)
        self.assertLessEqual(jittered, 5.0)

    def test_inspect_ipv4_connect_timeout_falls_back_to_dual_stack_and_supports_cancel(self):
        seen_source_addresses = []
        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.01-test"

        class FallbackYoutubeDL:
            def __init__(self, opts):
                self.opts = opts
                seen_source_addresses.append(opts.get("source_address"))

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def extract_info(self, url, download=False):
                if self.opts.get("source_address") == "0.0.0.0":
                    raise RuntimeError(
                        "HTTPSConnection(host='www.instagram.com', port=443): Connection to www.instagram.com timed out."
                    )
                return {
                    "id": "Fallback01",
                    "title": "Recovered over dual-stack",
                    "uploader": "creator",
                    "duration": 10,
                    "formats": [
                        {
                            "format_id": "18",
                            "ext": "mp4",
                            "width": 720,
                            "height": 1280,
                            "vcodec": "avc1",
                            "acodec": "mp4a",
                            "filesize": 102400,
                        }
                    ],
                }

        fake_mod.YoutubeDL = FallbackYoutubeDL
        sys.modules["yt_dlp"] = fake_mod
        sys.modules["yt_dlp.version"] = fake_version

        res = json.loads(
            inspect_media_hasyim56(
                "https://www.instagram.com/reel/Fallback01/",
                self.tmp.name,
                job_id="yt_inspect_fb",
                timeout_sec=20.0,
            )
        )
        self.assertTrue(res["ok"])
        self.assertEqual(seen_source_addresses, ["0.0.0.0", None])
        self.assertIn("elapsedMs", res)

        # Pre-cancelled inspect aborts cleanly before calling YoutubeDL
        seen_source_addresses.clear()
        cancel_job_hasyim56("yt_inspect_cancel")
        cancelled = json.loads(
            inspect_media_hasyim56(
                "https://www.instagram.com/reel/Cancel01/",
                self.tmp.name,
                job_id="yt_inspect_cancel",
            )
        )
        self.assertFalse(cancelled["ok"])
        self.assertEqual(cancelled["errorCode"], "CANCELLED")
        self.assertEqual(seen_source_addresses, [])

    def test_error_classification_regression_aborted_404_and_cookies_wording(self):
        conn_aborted = classify_ytdlp_exception_hasyim56(
            RuntimeError("Connection aborted: Remote end closed connection without response")
        )
        self.assertEqual(conn_aborted.code, "NETWORK_ERROR")
        self.assertEqual(conn_aborted.error_category, "CONNECTION_RESET")
        self.assertTrue(conn_aborted.retryable)

        webpage_404 = classify_ytdlp_exception_hasyim56(
            RuntimeError("ERROR: Unable to download webpage: HTTP Error 404: Not Found")
        )
        self.assertEqual(webpage_404.code, "MEDIA_UNAVAILABLE")
        self.assertEqual(webpage_404.http_status, 404)
        self.assertFalse(webpage_404.retryable)

        cookies_note = classify_ytdlp_exception_hasyim56(
            RuntimeError("Browser cookies disabled in client preferences")
        )
        self.assertNotEqual(cookies_note.code, "ACCESS_DENIED")

        for auth_msg in (
            "Sign in to confirm your age",
            "Use --cookies for authentication",
            "Cookies are required to view this media",
            "HTTP Error 401: Unauthorized",
            "HTTP Error 403: Forbidden",
        ):
            err = classify_ytdlp_exception_hasyim56(RuntimeError(auth_msg))
            self.assertEqual(err.code, "ACCESS_DENIED", msg=auth_msg)

    def test_inspect_payload_includes_network_diagnostics_on_success_and_error(self):
        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.01-test"

        class AlwaysTimeoutYoutubeDL:
            def __init__(self, opts):
                self.opts = opts

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def extract_info(self, url, download=False):
                raise RuntimeError(
                    "HTTPSConnection(host='www.instagram.com', port=443): Connection to www.instagram.com timed out."
                )

        fake_mod.YoutubeDL = AlwaysTimeoutYoutubeDL
        sys.modules["yt_dlp"] = fake_mod
        sys.modules["yt_dlp.version"] = fake_version

        err_res = json.loads(
            inspect_media_hasyim56(
                "https://www.instagram.com/reel/ErrDiag01/",
                self.tmp.name,
                job_id="yt_inspect_err_diag",
                timeout_sec=10.0,
            )
        )
        self.assertFalse(err_res["ok"])
        self.assertIn("elapsedMs", err_res)
        self.assertIn("forceIpv4", err_res)
        self.assertIsInstance(err_res.get("networkAttempts"), list)
        self.assertGreaterEqual(len(err_res["networkAttempts"]), 1)
        self.assertFalse(err_res["networkAttempts"][0]["ok"])

        class OkYoutubeDL:
            def __init__(self, opts):
                self.opts = opts

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def extract_info(self, url, download=False):
                return {
                    "id": "OkDiag01",
                    "title": "OK",
                    "uploader": "creator",
                    "duration": 5,
                    "formats": [
                        {
                            "format_id": "18",
                            "ext": "mp4",
                            "width": 720,
                            "height": 1280,
                            "vcodec": "avc1",
                            "acodec": "mp4a",
                            "filesize": 12345,
                        }
                    ],
                }

        fake_mod.YoutubeDL = OkYoutubeDL
        ok_res = json.loads(
            inspect_media_hasyim56(
                "https://www.instagram.com/reel/OkDiag01/",
                self.tmp.name,
                job_id="yt_inspect_ok_diag",
                timeout_sec=10.0,
            )
        )
        self.assertTrue(ok_res["ok"])
        self.assertIn("elapsedMs", ok_res)
        self.assertIn("forceIpv4", ok_res)
        self.assertIsInstance(ok_res.get("networkAttempts"), list)
        self.assertTrue(ok_res["networkAttempts"][-1]["ok"])

    def test_start_download_ipv4_connect_timeout_falls_back_to_dual_stack(self):
        seen_source_addresses = []
        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.01-test"

        class DownloadFallbackYoutubeDL:
            def __init__(self, opts):
                self.opts = opts
                seen_source_addresses.append(opts.get("source_address"))

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def prepare_filename(self, info):
                return self.opts.get("outtmpl", "")

            def extract_info(self, url, download=False):
                if self.opts.get("source_address") == "0.0.0.0":
                    raise RuntimeError(
                        "HTTPSConnection(host='www.instagram.com', port=443): Connection to www.instagram.com timed out."
                    )
                outtmpl = self.opts.get("outtmpl")
                if download and outtmpl:
                    with open(outtmpl, "wb") as fh:
                        fh.write(b"\x00\x00\x00\x18ftypmp42" + b"0" * 64)
                return {"id": "DlFallback01", "ext": "mp4", "title": "Recovered"}

        fake_mod.YoutubeDL = DownloadFallbackYoutubeDL
        sys.modules["yt_dlp"] = fake_mod
        sys.modules["yt_dlp.version"] = fake_version

        dl_res = json.loads(
            start_download_hasyim56(
                job_id="job_dl_v6_fb",
                url="https://www.instagram.com/reel/DlFallback01/",
                work_dir=self.tmp.name,
            )
        )
        self.assertTrue(dl_res["ok"])
        self.assertEqual(seen_source_addresses[0], "0.0.0.0")
        self.assertIn(None, seen_source_addresses)
        self.assertTrue(os.path.isfile(dl_res["filePath"]))

    def test_prefer_ipv4_false_and_bounded_primary_socket_timeout(self):
        seen_opts = []
        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.01-test"

        class InspectOptsYoutubeDL:
            def __init__(self, opts):
                seen_opts.append(dict(opts))

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def extract_info(self, url, download=False):
                if len(seen_opts) == 1:
                    raise RuntimeError("Connection to www.youtube.com timed out.")
                return {
                    "id": "ShortV6_012",
                    "title": "Short OK",
                    "uploader": "creator",
                    "duration": 15,
                    "formats": [
                        {
                            "format_id": "18",
                            "ext": "mp4",
                            "width": 360,
                            "height": 640,
                            "vcodec": "avc1",
                            "acodec": "mp4a",
                            "filesize": 12345,
                        }
                    ],
                }

        fake_mod.YoutubeDL = InspectOptsYoutubeDL
        sys.modules["yt_dlp"] = fake_mod
        sys.modules["yt_dlp.version"] = fake_version

        # When prefer_ipv4=False (e.g., IPv6-only Android LinkProperties), try dual-stack first
        res = json.loads(
            inspect_media_hasyim56(
                "https://www.youtube.com/shorts/ShortV6_012",
                self.tmp.name,
                job_id="yt_ipv6_first",
                timeout_sec=35.0,
                prefer_ipv4=False,
            )
        )
        self.assertTrue(res["ok"], msg=res)
        self.assertIsNone(seen_opts[0].get("source_address"))
        self.assertEqual(seen_opts[1].get("source_address"), "0.0.0.0")
        self.assertLessEqual(seen_opts[0]["socket_timeout"], 8)

    def test_error_taxonomy_distinguishes_403_private_auth_and_avoids_false_cancel(self):
        # Upstream network message containing bare 'cancel' must NOT become user CANCELLED
        upstream_cancel = classify_ytdlp_exception_hasyim56(
            RuntimeError("Connection reset: upstream request canceled by peer")
        )
        self.assertNotEqual(upstream_cancel.code, "CANCELLED")
        self.assertEqual(upstream_cancel.code, "NETWORK_ERROR")

        # Android Private DNS errors must NOT be misclassified as private media
        private_dns = classify_ytdlp_exception_hasyim56(
            RuntimeError("DNS lookup failed: Private DNS server unreachable")
        )
        self.assertEqual(private_dns.code, "NETWORK_ERROR")
        self.assertEqual(private_dns.error_category, "DNS_FAILURE")

        # Distinct categories for HTTP 403, private content, and HTTP 401 auth
        err_403 = classify_ytdlp_exception_hasyim56(RuntimeError("HTTP Error 403: Forbidden"))
        self.assertEqual(err_403.code, "ACCESS_DENIED")
        self.assertEqual(err_403.error_category, "HTTP_403")
        self.assertEqual(err_403.http_status, 403)
        self.assertFalse(err_403.retryable)

        err_priv = classify_ytdlp_exception_hasyim56(RuntimeError("This video is private"))
        self.assertEqual(err_priv.code, "ACCESS_DENIED")
        self.assertEqual(err_priv.error_category, "PRIVATE_CONTENT")
        self.assertFalse(err_priv.retryable)

        err_401 = classify_ytdlp_exception_hasyim56(RuntimeError("HTTP Error 401: Unauthorized"))
        self.assertEqual(err_401.code, "ACCESS_DENIED")
        self.assertEqual(err_401.error_category, "AUTH_REQUIRED")
        self.assertEqual(err_401.http_status, 401)
        self.assertFalse(err_401.retryable)

    def test_ssl_env_preservation_and_optional_extractor_args(self):
        from hasyim56_ytdlp.config_hasyim56 import ensure_ssl_cert_env

        custom_ca = os.path.join(self.tmp.name, "custom_ca.pem")
        with open(custom_ca, "w", encoding="utf-8") as fh:
            fh.write("DUMMY")

        prev_ssl = os.environ.get("SSL_CERT_FILE")
        prev_req = os.environ.get("REQUESTS_CA_BUNDLE")
        try:
            os.environ["SSL_CERT_FILE"] = custom_ca
            os.environ["REQUESTS_CA_BUNDLE"] = custom_ca
            ensure_ssl_cert_env()
            self.assertEqual(os.environ["SSL_CERT_FILE"], custom_ca)
            self.assertEqual(os.environ["REQUESTS_CA_BUNDLE"], custom_ca)
        finally:
            if prev_ssl is None:
                os.environ.pop("SSL_CERT_FILE", None)
            else:
                os.environ["SSL_CERT_FILE"] = prev_ssl
            if prev_req is None:
                os.environ.pop("REQUESTS_CA_BUNDLE", None)
            else:
                os.environ["REQUESTS_CA_BUNDLE"] = prev_req

        default_opts = build_ydl_options_hasyim56(
            config=Hasyim56RuntimeConfig(work_dir=self.tmp.name),
            extract_only=True,
            platform="youtube",
        )
        self.assertNotIn("extractor_args", default_opts)

        custom_args = {"youtube": {"player_client": ["android", "web"]}}
        opts_with_args = build_ydl_options_hasyim56(
            config=Hasyim56RuntimeConfig(work_dir=self.tmp.name),
            extract_only=True,
            platform="youtube",
            extractor_args=custom_args,
        )
        self.assertEqual(opts_with_args["extractor_args"], custom_args)

    def test_errno7_dns_failure_classification_fallback_and_structured_attempts(self):
        exact_err = (
            "ERROR: [Instagram] DhKyrlFS-Ud: Unable to download webpage: "
            "HTTPSConnection(host='www.instagram.com', port=443): "
            "Failed to resolve 'www.instagram.com' ([Errno 7] No address associated with hostname)"
        )
        classified = classify_ytdlp_exception_hasyim56(RuntimeError(exact_err))
        self.assertEqual(classified.code, "NETWORK_ERROR")
        self.assertEqual(classified.error_category, "DNS_FAILURE")
        self.assertTrue(classified.retryable)
        self.assertNotIn("HTTPSConnection(", classified.message)
        self.assertIn("DNS lookup failed", classified.message)

        refused = classify_ytdlp_exception_hasyim56(ConnectionRefusedError("[Errno 111] Connection refused"))
        self.assertEqual(refused.code, "NETWORK_ERROR")
        self.assertEqual(refused.error_category, "CONNECTION_REFUSED")
        self.assertTrue(refused.retryable)

        empty_resp = classify_ytdlp_exception_hasyim56(RuntimeError("Empty reply from server"))
        self.assertEqual(empty_resp.code, "NETWORK_ERROR")
        self.assertEqual(empty_resp.error_category, "EMPTY_RESPONSE")
        self.assertTrue(empty_resp.retryable)

        seen_source_addresses = []
        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.22-test"

        class DnsFallbackYoutubeDL:
            def __init__(self, opts):
                self.opts = opts
                seen_source_addresses.append(opts.get("source_address"))

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def extract_info(self, url, download=False):
                if self.opts.get("source_address") == "0.0.0.0":
                    raise RuntimeError(exact_err)
                return {
                    "id": "DhKyrlFS-Ud",
                    "title": "Recovered over dual-stack DNS",
                    "uploader": "creator",
                    "duration": 12,
                    "formats": [
                        {
                            "format_id": "18",
                            "ext": "mp4",
                            "width": 720,
                            "height": 1280,
                            "vcodec": "avc1",
                            "acodec": "mp4a",
                            "filesize": 65536,
                        }
                    ],
                }

        fake_mod.YoutubeDL = DnsFallbackYoutubeDL
        sys.modules["yt_dlp"] = fake_mod
        sys.modules["yt_dlp.version"] = fake_version

        res = json.loads(
            inspect_media_hasyim56(
                "https://www.instagram.com/reel/DhKyrlFS-Ud/?utm_source=ig_web_copy_link",
                self.tmp.name,
                job_id="yt_dns_errno7_fb",
                timeout_sec=20.0,
            )
        )
        self.assertTrue(res["ok"], msg=res)
        self.assertEqual(seen_source_addresses, ["0.0.0.0", None])
        attempts = res["networkAttempts"]
        self.assertEqual(len(attempts), 2)
        self.assertEqual(attempts[0]["errorCategory"], "DNS_FAILURE")
        self.assertEqual(attempts[0]["host"], "www.instagram.com")
        self.assertIn("startedAt", attempts[0])
        self.assertIn("exceptionType", attempts[0])
        self.assertNotIn("utm_source", json.dumps(attempts))
        self.assertTrue(attempts[1]["ok"])

    def _multitrack_youtube_formats(self):
        return [
            {
                "format_id": "137",
                "ext": "mp4",
                "width": 1920,
                "height": 1080,
                "vcodec": "avc1.640028",
                "acodec": "none",
                "tbr": 2400,
                "filesize": 1200000,
            },
            {
                "format_id": "18",
                "ext": "mp4",
                "width": 640,
                "height": 360,
                "vcodec": "avc1.42001E",
                "acodec": "mp4a.40.2",
                "language": "en",
                "tbr": 500,
                "filesize": 400000,
            },
            {
                "format_id": "140-0",
                "ext": "m4a",
                "vcodec": "none",
                "acodec": "mp4a.40.2",
                "language": "id",
                "language_preference": 10,
                "format_note": "Indonesian original (default)",
                "abr": 128,
                "asr": 44100,
                "audio_channels": 2,
                "filesize": 200000,
            },
            {
                "format_id": "140-1",
                "ext": "m4a",
                "vcodec": "none",
                "acodec": "mp4a.40.2",
                "language": "en",
                "language_preference": -1,
                "format_note": "English (auto-dubbed)",
                "abr": 129,
                "asr": 44100,
                "audio_channels": 2,
                "filesize": 205000,
            },
            {
                "format_id": "251-0",
                "ext": "webm",
                "vcodec": "none",
                "acodec": "opus",
                "language": "ja",
                "language_preference": -1,
                "format_note": "Japanese",
                "abr": 160,
                "asr": 48000,
                "audio_channels": 2,
                "filesize": 250000,
            },
        ]

    def test_youtube_audio_options_do_not_force_english_accept_language(self):
        from hasyim56_ytdlp.config_hasyim56 import (
            Hasyim56RuntimeConfig,
            build_ydl_options_hasyim56,
        )

        cfg = Hasyim56RuntimeConfig(work_dir=self.tmp.name)
        yt_opts = build_ydl_options_hasyim56(config=cfg, platform="youtube", extract_only=True)
        ig_opts = build_ydl_options_hasyim56(config=cfg, platform="instagram", extract_only=True)
        self.assertNotIn("Accept-Language", yt_opts["http_headers"])
        self.assertEqual(ig_opts["http_headers"].get("Accept-Language"), "en-US,en;q=0.9")

    def test_extract_audio_tracks_multitrack_and_no_fabrication(self):
        from hasyim56_ytdlp.config_hasyim56 import extract_audio_tracks_hasyim56

        tracks = extract_audio_tracks_hasyim56(self._multitrack_youtube_formats())
        self.assertEqual([t["formatId"] for t in tracks], ["140-0", "251-0", "140-1"])

        id_track = tracks[0]
        self.assertEqual(id_track["language"], "id")
        self.assertEqual(id_track["languageName"], "Bahasa Indonesia")
        self.assertEqual(id_track["codec"], "mp4a.40.2")
        self.assertEqual(id_track["container"], "m4a")
        self.assertEqual(id_track["bitrateKbps"], 128)
        self.assertEqual(id_track["sampleRate"], 44100)
        self.assertEqual(id_track["channels"], 2)
        self.assertTrue(id_track["isOriginal"])
        self.assertTrue(id_track["isDefault"])
        self.assertFalse(id_track["isAutoDubbed"])

        en_track = tracks[2]
        self.assertEqual(en_track["language"], "en")
        self.assertTrue(en_track["isAutoDubbed"])
        self.assertFalse(en_track["isOriginal"])

        # Video with only English must NOT fabricate Bahasa Indonesia
        en_only = [f for f in self._multitrack_youtube_formats() if f.get("language") != "id"]
        en_only_tracks = extract_audio_tracks_hasyim56(en_only)
        self.assertFalse(any(t["language"] == "id" for t in en_only_tracks))

    def test_manual_audio_track_selectors_lock_exact_id_without_fallback(self):
        from hasyim56_ytdlp.config_hasyim56 import (
            build_format_selector_hasyim56,
            pick_separate_stream_pair_hasyim56,
            select_adaptive_format_candidates_hasyim56,
        )

        fmts = self._multitrack_youtube_formats()
        sel_id = build_format_selector_hasyim56("hd_1080p", has_ffmpeg=True, platform="youtube", audio_format_id="140-0")
        self.assertIn("+140-0", sel_id)
        self.assertNotIn("bestaudio", sel_id)

        sel_audio = build_format_selector_hasyim56("audio_m4a", has_ffmpeg=True, platform="youtube", audio_format_id="251-0")
        self.assertEqual(sel_audio, "251-0")

        # Default pair selection prefers original/default Bahasa Indonesia over higher-bitrate English auto-dub
        pair_default = pick_separate_stream_pair_hasyim56(fmts, "hd_1080p", platform="youtube")
        self.assertIsNotNone(pair_default)
        self.assertEqual(pair_default[1]["format_id"], "140-0")

        # Explicit selection of English or Japanese returns exact requested track
        pair_en = pick_separate_stream_pair_hasyim56(fmts, "hd_1080p", platform="youtube", audio_format_id="140-1")
        self.assertEqual(pair_en[1]["format_id"], "140-1")

        # Requesting a non-existent Indonesian track returns None (never silently switches!)
        en_only = [f for f in fmts if f.get("format_id") != "140-0"]
        self.assertIsNone(
            pick_separate_stream_pair_hasyim56(en_only, "hd_1080p", platform="youtube", audio_format_id="140-0")
        )
        cands, err = select_adaptive_format_candidates_hasyim56(
            en_only, "hd_1080p", has_ffmpeg=True, platform="youtube", audio_format_id="140-0"
        )
        self.assertEqual(cands, [])
        self.assertEqual(err, "AUDIO_TRACK_UNAVAILABLE")

        # Without ffmpeg + with native muxer, returns NATIVE_MUX_REQUIRED
        cands_mux, err_mux = select_adaptive_format_candidates_hasyim56(
            fmts, "hd_1080p", has_ffmpeg=False, platform="youtube", native_muxer_available=True, audio_format_id="140-0"
        )
        self.assertEqual(cands_mux, [])
        self.assertEqual(err_mux, "NATIVE_MUX_REQUIRED")

    def test_youtube_inspect_exposes_audio_tracks_and_download_locks_native_mux(self):
        from hasyim56_ytdlp.engine_hasyim56 import clear_inspect_cache_hasyim56

        clear_inspect_cache_hasyim56()
        fmts = self._multitrack_youtube_formats()
        tmp_dir = self.tmp.name
        seen_formats = []
        fake_mod = types.ModuleType("yt_dlp")
        fake_version = types.ModuleType("yt_dlp.version")
        fake_version.__version__ = "2026.12.22-test"

        class MultiTrackYoutubeDL:
            def __init__(self, opts):
                self.opts = opts

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc, tb):
                return False

            def extract_info(self, url, download=False):
                if download:
                    fmt = self.opts.get("format")
                    seen_formats.append(fmt)
                    out_tpl = self.opts.get("outtmpl", os.path.join(tmp_dir, "out.mp4"))
                    out_path = out_tpl.replace("%(ext)s", "m4a" if fmt == "140-0" else "mp4")
                    with open(out_path, "wb") as fh:
                        fh.write(b"\x00\x00\x00\x18ftypmp42" + b"\x00" * 1024)
                    self._last_path = out_path
                return {
                    "id": "dQw4w9WgXcQ",
                    "title": "Multi-track Video",
                    "uploader": "Channel",
                    "duration": 60,
                    "formats": fmts,
                    "format_id": self.opts.get("format"),
                }

            def process_ie_result(self, info, download=False):
                return self.extract_info("", download=download)

            def prepare_filename(self, info):
                return getattr(self, "_last_path", "")

        fake_mod.YoutubeDL = MultiTrackYoutubeDL
        sys.modules["yt_dlp"] = fake_mod
        sys.modules["yt_dlp.version"] = fake_version

        inspect_res = json.loads(
            inspect_media_hasyim56("https://www.youtube.com/watch?v=dQw4w9WgXcQ", self.tmp.name)
        )
        self.assertTrue(inspect_res["ok"], msg=inspect_res)
        self.assertEqual([t["formatId"] for t in inspect_res["audioTracks"]], ["140-0", "251-0", "140-1"])

        # Missing track fails explicitly with AUDIO_TRACK_UNAVAILABLE (no download performed)
        bad_res = json.loads(
            start_download_hasyim56(
                "yt_bad_track",
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                self.tmp.name,
                "hd_1080p",
                None,
                None,
                True,
                "999-id",
            )
        )
        self.assertFalse(bad_res["ok"])
        self.assertEqual(bad_res["errorCode"], "AUDIO_TRACK_UNAVAILABLE")
        self.assertEqual(seen_formats, [])

        # Selecting Bahasa Indonesia 140-0 triggers fast-path native mux even though progressive 18 (English) exists
        ok_res = json.loads(
            start_download_hasyim56(
                "yt_id_track",
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                self.tmp.name,
                "hd_1080p",
                None,
                None,
                True,
                "140-0",
            )
        )
        self.assertTrue(ok_res["ok"], msg=ok_res)
        self.assertTrue(ok_res["requiresMux"])
        self.assertEqual(ok_res["audioFormatId"], "140-0")
        self.assertEqual(ok_res["selectedAudioTrackId"], "140-0")
        self.assertEqual(ok_res["verifiedAudioTrack"]["language"], "id")
        self.assertEqual(seen_formats, ["137", "140-0"])

    def test_verify_selected_audio_track_detects_mismatch(self):
        from hasyim56_ytdlp.config_hasyim56 import verify_selected_audio_track_hasyim56

        fmts = self._multitrack_youtube_formats()
        ok, meta, err = verify_selected_audio_track_hasyim56(
            "140-0",
            {
                "format_id": "137+140-1",
                "requested_formats": [fmts[0], fmts[3]],
                "formats": fmts,
            },
        )
        self.assertFalse(ok)
        self.assertEqual(meta["formatId"], "140-1")
        self.assertIn("140-0", err)

        ok_match, meta_match, err_match = verify_selected_audio_track_hasyim56(
            "140-0",
            {
                "format_id": "137+140-0",
                "requested_formats": [fmts[0], fmts[2]],
                "formats": fmts,
            },
        )
        self.assertTrue(ok_match)
        self.assertEqual(meta_match["language"], "id")
        self.assertIsNone(err_match)


if __name__ == "__main__":
    unittest.main()
