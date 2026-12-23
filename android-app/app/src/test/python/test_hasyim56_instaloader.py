"""Unit and integration tests for isolated hasyim56_instaloader Python engine and CLI bridge."""

import json
import os
import subprocess
import sys
import tempfile
import types
import unittest
from datetime import datetime, timezone

REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "..", "..", ".."))
PYTHON_SRC = os.path.join(REPO_ROOT, "android-app", "app", "src", "main", "python")
BRIDGE_SCRIPT = os.path.join(REPO_ROOT, "tools", "instaloader_bridge.py")
if PYTHON_SRC not in sys.path:
    sys.path.insert(0, PYTHON_SRC)

from hasyim56_instaloader import (  # noqa: E402
    HASYIM56_INSTALOADER_PLUGIN_SIGNATURE,
    cancel_instaloader_job_hasyim56,
    download_images_hasyim56,
    get_instaloader_info_hasyim56,
    initialize_instaloader_hasyim56,
    inspect_images_hasyim56,
    validate_instaloader_env_hasyim56,
)
from hasyim56_instaloader.adapter_instaloader import (  # noqa: E402
    detect_image_extension,
    is_cancelled_instaloader,
    safe_output_path_instaloader,
    validate_instagram_shortcode_url,
)
from hasyim56_instaloader.errors_instaloader import (  # noqa: E402
    InstaloaderEngineError,
    classify_instaloader_exception,
)

JPEG_BYTES = b"\xff\xd8\xff\xe0\x00\x10JFIF" + b"\x00" * 64
PNG_BYTES = b"\x89PNG\r\n\x1a\n" + b"\x00" * 64


class _FakeResponse:
    def __init__(self, status_code=200, content=JPEG_BYTES, headers=None):
        self.status_code = status_code
        self.content = content
        self.headers = headers or {"Content-Type": "image/jpeg"}


class _FakeSidecarNode:
    def __init__(self, display_url, is_video=False, video_url=None):
        self.display_url = display_url
        self.is_video = is_video
        self.video_url = video_url


class _FakeOwnerProfile:
    def __init__(self, full_name="Demo Creator"):
        self.full_name = full_name


MP4_BYTES = b"\x00\x00\x00\x18ftypisom" + b"\x00" * 64


class _FakeSession:
    def __init__(self, behavior="ok", cancel_job_id=None):
        self.behavior = behavior
        self.cancel_job_id = cancel_job_id
        self.calls = []

    def get(self, url, timeout=60, stream=False):
        self.calls.append(url)
        if self.cancel_job_id:
            cancel_instaloader_job_hasyim56(self.cancel_job_id)
        if self.behavior == "http_429":
            return _FakeResponse(status_code=429, content=b"rate limited")
        if self.behavior == "http_404":
            return _FakeResponse(status_code=404, content=b"missing")
        if self.behavior == "http_html":
            return _FakeResponse(status_code=200, content=b"<!DOCTYPE html><html>Login</html>", headers={"Content-Type": "text/html"})
        if self.behavior == "network_once" and len(self.calls) == 1:
            raise RuntimeError("Connection reset by peer")
        if url.endswith(".mp4"):
            return _FakeResponse(status_code=200, content=MP4_BYTES, headers={"Content-Type": "video/mp4"})
        if url.endswith(".png"):
            return _FakeResponse(status_code=200, content=PNG_BYTES, headers={"Content-Type": "image/png"})
        return _FakeResponse(status_code=200, content=JPEG_BYTES, headers={"Content-Type": "image/jpeg"})


def _install_fake_instaloader(mode="single", session_behavior="ok", cancel_job_id=None):
    fake_mod = types.ModuleType("instaloader")
    fake_mod.__version__ = "4.14.1-test"

    class LoginRequiredException(Exception):
        pass

    class QueryReturnedNotFoundException(Exception):
        pass

    class TooManyRequestsException(Exception):
        pass

    class ConnectionException(Exception):
        pass

    fake_mod.LoginRequiredException = LoginRequiredException
    fake_mod.QueryReturnedNotFoundException = QueryReturnedNotFoundException
    fake_mod.TooManyRequestsException = TooManyRequestsException
    fake_mod.ConnectionException = ConnectionException

    class FakeContext:
        def __init__(self):
            self._session = _FakeSession(behavior=session_behavior, cancel_job_id=cancel_job_id)

    class FakeInstaloader:
        def __init__(self, **kwargs):
            self.kwargs = kwargs
            self.context = FakeContext()

    class FakePost:
        def __init__(self, shortcode):
            self.shortcode = shortcode
            self.owner_username = "demo_creator"
            self.owner_profile = _FakeOwnerProfile("Demo Creator")
            self.caption = "Original high-quality Instagram caption #instaflow"
            self.likes = 420
            self.comments = 15
            self.date_utc = datetime(2026, 12, 1, 10, 30, 0, tzinfo=timezone.utc)
            self.is_video = False
            self.video_url = None
            if mode == "carousel":
                self.typename = "GraphSidecar"
                self.url = "https://scontent.cdninstagram.com/slide1.jpg"
                self._nodes = [
                    _FakeSidecarNode("https://scontent.cdninstagram.com/slide1.jpg", is_video=False),
                    _FakeSidecarNode("https://scontent.cdninstagram.com/slide2.png", is_video=False),
                    _FakeSidecarNode("https://scontent.cdninstagram.com/slide3_video_thumb.jpg", is_video=True, video_url="https://scontent.cdninstagram.com/v3.mp4"),
                    _FakeSidecarNode("https://scontent.cdninstagram.com/slide4.jpg", is_video=False),
                ]
            elif mode == "image_carousel":
                self.typename = "GraphSidecar"
                self.url = "https://scontent.cdninstagram.com/img1.jpg"
                self._nodes = [
                    _FakeSidecarNode("https://scontent.cdninstagram.com/img1.jpg", is_video=False),
                    _FakeSidecarNode("https://scontent.cdninstagram.com/img2.png", is_video=False),
                ]
            elif mode == "video_post":
                self.typename = "GraphVideo"
                self.is_video = True
                self.url = "https://scontent.cdninstagram.com/video_thumb.jpg"
                self.video_url = "https://scontent.cdninstagram.com/video_post.mp4"
                self._nodes = []
            else:
                self.typename = "GraphImage"
                self.url = "https://scontent.cdninstagram.com/single.png"
                self._nodes = []

        def get_sidecar_nodes(self):
            return iter(self._nodes)

        @classmethod
        def from_shortcode(cls, context, shortcode):
            if mode == "private":
                raise LoginRequiredException("Login required to access private post")
            if mode == "not_found":
                raise QueryReturnedNotFoundException("Post not found")
            if mode == "rate_limited":
                raise TooManyRequestsException("429 Too Many Requests")
            if mode == "network_error":
                raise ConnectionException("Failed to connect to Instagram")
            return cls(shortcode)

    fake_mod.Instaloader = FakeInstaloader
    fake_mod.Post = FakePost
    sys.modules["instaloader"] = fake_mod
    return fake_mod


class TestHasyim56Instaloader(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.prev_mod = sys.modules.get("instaloader")

    def tearDown(self):
        if self.prev_mod is not None:
            sys.modules["instaloader"] = self.prev_mod
        else:
            sys.modules.pop("instaloader", None)
        self.tmp.cleanup()

    def test_init_info_and_env_validation(self):
        _install_fake_instaloader("single")
        init = json.loads(initialize_instaloader_hasyim56(self.tmp.name))
        self.assertTrue(init["ok"])
        self.assertEqual(init["pluginSignature"], HASYIM56_INSTALOADER_PLUGIN_SIGNATURE)
        self.assertEqual(init["instaloaderVersion"], "4.14.1-test")

        info = json.loads(get_instaloader_info_hasyim56(self.tmp.name))
        self.assertTrue(info["instaloaderAvailable"])
        self.assertEqual(info["executionMode"], "isolated_instaloader_python_api")

        env = json.loads(validate_instaloader_env_hasyim56(self.tmp.name))
        self.assertTrue(env["ready"])
        self.assertTrue(env["storageWritable"])

    def test_url_validation_shortcode_and_path_confinement(self):
        norm, code, mtype = validate_instagram_shortcode_url(
            "https://www.instagram.com/some_user/p/C8xYzDemo01/?img_index=2"
        )
        self.assertEqual(norm, "https://www.instagram.com/p/C8xYzDemo01/")
        self.assertEqual(code, "C8xYzDemo01")
        self.assertEqual(mtype, "POST")

        for bad in [
            "",
            "http://www.instagram.com/p/AbCd12/",
            "https://127.0.0.1/p/AbCd12/",
            "https://user:pass@www.instagram.com/p/AbCd12/",
            "https://evil.example.com/p/AbCd12/",
            "https://www.instagram.com/p/../etc/passwd",
        ]:
            with self.assertRaises(InstaloaderEngineError):
                validate_instagram_shortcode_url(bad)

        safe_p = safe_output_path_instaloader(self.tmp.name, ("../../escape.png",))
        self.assertTrue(safe_p.startswith(os.path.realpath(self.tmp.name) + os.sep))
        self.assertEqual(detect_image_extension(head_bytes=PNG_BYTES), ".png")
        self.assertEqual(detect_image_extension(head_bytes=JPEG_BYTES), ".jpg")
        self.assertEqual(detect_image_extension(content_type="image/webp"), ".webp")

    def test_single_image_download_preserves_format_caption_and_metadata(self):
        _install_fake_instaloader("single")
        inspect = json.loads(
            inspect_images_hasyim56("https://www.instagram.com/p/SingleImg01/", self.tmp.name)
        )
        self.assertTrue(inspect["ok"])
        self.assertFalse(inspect["isCarousel"])
        self.assertEqual(inspect["imageCount"], 1)

        events = []
        dl = json.loads(
            download_images_hasyim56(
                job_id="ig_single_1",
                url="https://www.instagram.com/p/SingleImg01/",
                work_dir=self.tmp.name,
                options_json=json.dumps({"saveCaption": True, "saveMetadata": True, "skipDuplicates": True}),
                progress_callback=lambda raw: events.append(json.loads(raw)),
            )
        )
        self.assertTrue(dl["ok"])
        self.assertEqual(dl["imageCount"], 1)
        self.assertEqual(dl["skippedDuplicates"], 0)
        image_files = [f for f in dl["files"] if f["kind"] == "image"]
        self.assertEqual(len(image_files), 1)
        self.assertTrue(image_files[0]["fileName"].endswith(".png"))
        self.assertTrue(os.path.isfile(image_files[0]["filePath"]))
        self.assertTrue(os.path.isfile(dl["captionFile"]["filePath"]))
        self.assertTrue(os.path.isfile(dl["metadataFile"]["filePath"]))
        self.assertGreaterEqual(len(events), 3)

        # Duplicate detection: second run skips existing image cleanly
        dl2 = json.loads(
            download_images_hasyim56(
                job_id="ig_single_2",
                url="https://www.instagram.com/p/SingleImg01/",
                work_dir=self.tmp.name,
                options_json=json.dumps({"skipDuplicates": True}),
            )
        )
        self.assertTrue(dl2["ok"])
        self.assertEqual(dl2["skippedDuplicates"], 1)

    def test_carousel_full_and_selective_multi_image_download(self):
        _install_fake_instaloader("carousel")
        inspect = json.loads(
            inspect_images_hasyim56("https://www.instagram.com/p/Carousel99/", self.tmp.name)
        )
        self.assertTrue(inspect["ok"])
        self.assertTrue(inspect["isCarousel"])
        self.assertEqual(inspect["totalItems"], 4)
        self.assertEqual(inspect["imageCount"], 3)

        # Download all photo slides (skips video slide 3 by default)
        dl_all = json.loads(
            download_images_hasyim56(
                job_id="ig_car_all",
                url="https://www.instagram.com/p/Carousel99/",
                work_dir=self.tmp.name,
                options_json=json.dumps({"skipVideos": True, "saveCaption": True, "saveMetadata": True}),
            )
        )
        self.assertTrue(dl_all["ok"])
        imgs = [f for f in dl_all["files"] if f["kind"] == "image"]
        self.assertEqual([f["index"] for f in imgs], [1, 2, 4])
        self.assertTrue(imgs[1]["fileName"].endswith(".png"))

        # Selective download of slides 2 and 4 with overwrite (skipDuplicates=False)
        dl_sel = json.loads(
            download_images_hasyim56(
                job_id="ig_car_sel",
                url="https://www.instagram.com/p/Carousel99/",
                work_dir=self.tmp.name,
                options_json=json.dumps({"indices": [2, 4], "skipDuplicates": False}),
            )
        )
        self.assertTrue(dl_sel["ok"])
        sel_imgs = [f for f in dl_sel["files"] if f["kind"] == "image"]
        self.assertEqual([f["index"] for f in sel_imgs], [2, 4])
        self.assertEqual(dl_sel["skippedDuplicates"], 0)

    def test_error_classification_retry_and_cancellation(self):
        for mode, expected_code, expected_retry in [
            ("private", "ACCESS_DENIED", False),
            ("not_found", "MEDIA_UNAVAILABLE", False),
            ("rate_limited", "RATE_LIMITED", True),
            ("network_error", "NETWORK_ERROR", True),
        ]:
            _install_fake_instaloader(mode)
            res = json.loads(
                inspect_images_hasyim56("https://www.instagram.com/p/ErrPost01/", self.tmp.name)
            )
            self.assertFalse(res["ok"])
            self.assertEqual(res["errorCode"], expected_code)
            self.assertEqual(res["retryable"], expected_retry)

        # Transient network drop retries and recovers automatically
        _install_fake_instaloader("single", session_behavior="network_once")
        recovered = json.loads(
            download_images_hasyim56(
                job_id="ig_retry_ok",
                url="https://www.instagram.com/p/RetryOk01/",
                work_dir=self.tmp.name,
            )
        )
        self.assertTrue(recovered["ok"])

        # HTML login page rejected instead of saving corrupt image
        _install_fake_instaloader("single", session_behavior="http_html")
        bad_html = json.loads(
            download_images_hasyim56(
                job_id="ig_bad_html",
                url="https://www.instagram.com/p/BadHtml01/",
                work_dir=self.tmp.name,
            )
        )
        self.assertFalse(bad_html["ok"])
        self.assertEqual(bad_html["errorCode"], "OUTPUT_INVALID")

        # Cooperative cancellation cleans up cancel flag
        _install_fake_instaloader("carousel", cancel_job_id="ig_cancel_mid")
        cancelled = json.loads(
            download_images_hasyim56(
                job_id="ig_cancel_mid",
                url="https://www.instagram.com/p/CancelMe01/",
                work_dir=self.tmp.name,
            )
        )
        self.assertFalse(cancelled["ok"])
        self.assertEqual(cancelled["errorCode"], "CANCELLED")
        self.assertFalse(is_cancelled_instaloader("ig_cancel_mid"))

        self.assertEqual(classify_instaloader_exception(RuntimeError("429 Too Many Requests")).code, "RATE_LIMITED")

        # Connection aborted must be treated as retryable NETWORK_ERROR, never CANCELLED
        conn_abort = classify_instaloader_exception(
            RuntimeError("Connection aborted: Remote end closed connection without response")
        )
        self.assertEqual(conn_abort.code, "NETWORK_ERROR")
        self.assertTrue(conn_abort.retryable)

        # Official Instaloader exception class names
        PrivateProfileNotFollowedException = type("PrivateProfileNotFollowedException", (Exception,), {})
        ProfileNotExistsException = type("ProfileNotExistsException", (Exception,), {})
        BadResponseException = type("BadResponseException", (Exception,), {})
        QueryReturnedBadRequestException = type("QueryReturnedBadRequestException", (Exception,), {})

        self.assertEqual(classify_instaloader_exception(PrivateProfileNotFollowedException("private")).code, "ACCESS_DENIED")
        self.assertEqual(classify_instaloader_exception(ProfileNotExistsException("missing")).code, "MEDIA_UNAVAILABLE")
        self.assertEqual(classify_instaloader_exception(BadResponseException("bad json")).code, "NETWORK_ERROR")
        self.assertEqual(classify_instaloader_exception(QueryReturnedBadRequestException("bad req")).code, "INVALID_ARGUMENT")

        # Non-image Content-Type / XML payload rejected cleanly
        from hasyim56_instaloader.adapter_instaloader import is_html_or_invalid_image
        self.assertTrue(is_html_or_invalid_image(JPEG_BYTES, content_type="text/plain; charset=utf-8"))
        self.assertTrue(is_html_or_invalid_image(b"<?xml version='1.0'?><Error>Denied</Error>", content_type="application/octet-stream"))
        self.assertTrue(is_html_or_invalid_image(b"tiny"))
        self.assertFalse(is_html_or_invalid_image(JPEG_BYTES, content_type="image/jpeg"))

    def test_detect_media_type_and_routing_metadata(self):
        from hasyim56_instaloader import detect_instagram_media_type_hasyim56

        # Single image -> instaloader
        _install_fake_instaloader("single")
        single = json.loads(
            detect_instagram_media_type_hasyim56("https://www.instagram.com/p/RouteImg01/", self.tmp.name)
        )
        self.assertTrue(single["ok"])
        self.assertEqual(single["typename"], "GraphImage")
        self.assertEqual(single["recommendedEngine"], "instaloader")
        self.assertFalse(single["isVideo"])
        self.assertFalse(single["isMixedMedia"])
        self.assertEqual(single["imageCount"], 1)
        self.assertEqual(single["videoCount"], 0)
        self.assertTrue(single["thumbnailUrl"].startswith("https://"))

        # Image-only carousel -> instaloader
        _install_fake_instaloader("image_carousel")
        img_car = json.loads(
            detect_instagram_media_type_hasyim56("https://www.instagram.com/p/RouteCar01/", self.tmp.name)
        )
        self.assertTrue(img_car["ok"])
        self.assertEqual(img_car["typename"], "GraphSidecar")
        self.assertTrue(img_car["isCarousel"])
        self.assertFalse(img_car["isMixedMedia"])
        self.assertEqual(img_car["recommendedEngine"], "instaloader")
        self.assertEqual(img_car["imageCount"], 2)
        self.assertEqual(img_car["videoCount"], 0)

        # Mixed-media carousel -> instaloader_hybrid
        _install_fake_instaloader("carousel")
        mixed = json.loads(
            detect_instagram_media_type_hasyim56("https://www.instagram.com/p/RouteMix01/", self.tmp.name)
        )
        self.assertTrue(mixed["ok"])
        self.assertEqual(mixed["typename"], "GraphSidecar")
        self.assertTrue(mixed["isCarousel"])
        self.assertTrue(mixed["isMixedMedia"])
        self.assertEqual(mixed["recommendedEngine"], "instaloader_hybrid")
        self.assertEqual(mixed["imageCount"], 3)
        self.assertEqual(mixed["videoCount"], 1)

        # Video-only post (GraphVideo) -> ytdlp
        _install_fake_instaloader("video_post")
        vid = json.loads(
            detect_instagram_media_type_hasyim56("https://www.instagram.com/p/RouteVid01/", self.tmp.name)
        )
        self.assertTrue(vid["ok"])
        self.assertEqual(vid["typename"], "GraphVideo")
        self.assertTrue(vid["isVideo"])
        self.assertTrue(vid["isVideoOnly"])
        self.assertEqual(vid["recommendedEngine"], "ytdlp")
        self.assertEqual(vid["mediaType"], "VIDEO")

    def test_mixed_media_carousel_downloads_images_and_videos_in_order(self):
        _install_fake_instaloader("carousel")
        dl = json.loads(
            download_images_hasyim56(
                job_id="ig_mixed_all",
                url="https://www.instagram.com/p/MixedCar01/",
                work_dir=self.tmp.name,
                options_json=json.dumps({
                    "skipVideos": False,
                    "skipDuplicates": False,
                    "saveCaption": True,
                    "saveMetadata": True,
                }),
            )
        )
        self.assertTrue(dl["ok"])
        self.assertTrue(dl["isMixedMedia"])
        self.assertEqual(dl["imageCount"], 3)
        self.assertEqual(dl["videoCount"], 1)
        self.assertEqual(dl["mediaCount"], 4)
        self.assertEqual(dl["skippedVideos"], 0)
        media_files = [f for f in dl["files"] if f["kind"] in ("image", "video")]
        self.assertEqual([f["index"] for f in media_files], [1, 2, 3, 4])
        self.assertEqual([f["kind"] for f in media_files], ["image", "image", "video", "image"])
        self.assertTrue(media_files[1]["fileName"].endswith(".png"))
        self.assertTrue(media_files[2]["fileName"].endswith(".mp4"))
        self.assertEqual(media_files[2]["mimeType"], "video/mp4")
        for f in media_files:
            self.assertTrue(os.path.isfile(f["filePath"]))
            self.assertGreater(f["sizeBytes"], 0)
        self.assertTrue(os.path.isfile(dl["captionFile"]["filePath"]))
        self.assertTrue(os.path.isfile(dl["metadataFile"]["filePath"]))

    def test_cli_bridge_reports_honest_status(self):
        proc = subprocess.run(
            [sys.executable, BRIDGE_SCRIPT],
            input=json.dumps({"action": "info", "workDir": self.tmp.name}),
            text=True,
            capture_output=True,
            timeout=10,
            check=False,
        )
        self.assertEqual(proc.returncode, 0)
        parsed = json.loads(proc.stdout.strip().splitlines()[-1])
        self.assertTrue(parsed["ok"])
        self.assertEqual(parsed["engineId"], "hasyim56-instaloader-v1")

    def test_granular_error_classification_redaction_and_retry_backoff(self):
        from hasyim56_instaloader.config_instaloader import (
            compute_backoff_sec_instaloader,
            parse_retry_after_sec_instaloader,
        )
        from hasyim56_instaloader.errors_instaloader import redact_sensitive_text_instaloader

        # Exact error reported by users: connect timeout vs read timeout
        conn_to = classify_instaloader_exception(
            RuntimeError("HTTPSConnection(host='www.instagram.com', port=443): Connection to www.instagram.com timed out.")
        )
        self.assertEqual(conn_to.code, "TIMEOUT")
        self.assertEqual(conn_to.error_category, "CONNECTION_TIMEOUT")
        self.assertTrue(conn_to.retryable)

        read_to = classify_instaloader_exception(RuntimeError("Read timed out. (read timeout=12)"))
        self.assertEqual(read_to.code, "TIMEOUT")
        self.assertEqual(read_to.error_category, "READ_TIMEOUT")
        self.assertTrue(read_to.retryable)

        dns_err = classify_instaloader_exception(RuntimeError("Temporary failure in name resolution"))
        self.assertEqual(dns_err.code, "NETWORK_ERROR")
        self.assertEqual(dns_err.error_category, "DNS_FAILURE")
        self.assertTrue(dns_err.retryable)

        ssl_err = classify_instaloader_exception(RuntimeError("SSL certificate verify failed"))
        self.assertEqual(ssl_err.code, "NETWORK_ERROR")
        self.assertEqual(ssl_err.error_category, "SSL_ERROR")
        self.assertFalse(ssl_err.retryable)

        srv_err = classify_instaloader_exception(RuntimeError("HTTP 503 Service Unavailable"))
        self.assertEqual(srv_err.code, "NETWORK_ERROR")
        self.assertEqual(srv_err.error_category, "SERVER_ERROR")
        self.assertEqual(srv_err.http_status, 503)
        self.assertTrue(srv_err.retryable)

        # Redaction strips cookies, sessionid, authorization headers, and GitHub tokens
        leaky = "Cookie: sessionid=abc123; csrftoken=xyz999 Authorization: Bearer secret_jwt_token token=my_secret_123"
        redacted = redact_sensitive_text_instaloader(leaky)
        self.assertNotIn("abc123", redacted)
        self.assertNotIn("xyz999", redacted)
        self.assertNotIn("secret_jwt_token", redacted)
        self.assertNotIn("my_secret_123", redacted)
        self.assertIn("[REDACTED]", redacted)

        # Retry-After parsing and jittered backoff bounds
        self.assertEqual(parse_retry_after_sec_instaloader("4"), 4.0)
        self.assertEqual(parse_retry_after_sec_instaloader("999"), 15.0)
        self.assertIsNone(parse_retry_after_sec_instaloader("not-a-number"))
        self.assertEqual(compute_backoff_sec_instaloader(1, jitter=False), 0.75)
        self.assertGreaterEqual(compute_backoff_sec_instaloader(1, jitter=True, retry_after_sec=3.0), 2.0)

    def test_inspect_retry_cancel_and_session_cleanup(self):
        fake_mod = _install_fake_instaloader("single")
        closed_sessions = []
        created_kwargs = []
        attempts = {"count": 0}
        orig_post = fake_mod.Post
        orig_loader = fake_mod.Instaloader

        class TrackingSession(_FakeSession):
            def close(self):
                closed_sessions.append(True)

        class TrackingLoader(orig_loader):
            def __init__(self, **kwargs):
                super().__init__(**kwargs)
                created_kwargs.append(kwargs)
                self.context._session = TrackingSession()

        class FlakyPost(orig_post):
            @classmethod
            def from_shortcode(cls, context, shortcode):
                attempts["count"] += 1
                if attempts["count"] == 1:
                    raise fake_mod.ConnectionException("Connection timed out once")
                return orig_post(shortcode)

        fake_mod.Instaloader = TrackingLoader
        fake_mod.Post = FlakyPost

        res = json.loads(
            inspect_images_hasyim56(
                "https://www.instagram.com/p/RetryInspect01/",
                self.tmp.name,
                job_id="ig_inspect_retry",
                timeout_sec=12.0,
                max_retries=1,
            )
        )
        self.assertTrue(res["ok"])
        self.assertEqual(attempts["count"], 2)
        self.assertEqual(created_kwargs[0]["max_connection_attempts"], 1)
        self.assertLessEqual(created_kwargs[0]["request_timeout"], 12.0)
        self.assertEqual(len(closed_sessions), 1)
        self.assertFalse(is_cancelled_instaloader("ig_inspect_retry"))

        # Pre-cancelled inspect aborts immediately without contacting Instagram
        attempts["count"] = 0
        cancel_instaloader_job_hasyim56("ig_inspect_cancelled")
        cancelled = json.loads(
            inspect_images_hasyim56(
                "https://www.instagram.com/p/CancelInspect01/",
                self.tmp.name,
                job_id="ig_inspect_cancelled",
            )
        )
        self.assertFalse(cancelled["ok"])
        self.assertEqual(cancelled["errorCode"], "CANCELLED")
        self.assertEqual(attempts["count"], 0)
        self.assertFalse(is_cancelled_instaloader("ig_inspect_cancelled"))

    def test_shared_real_session_reused_and_reset_on_ssl_error_and_explicit_reset(self):
        from hasyim56_instaloader.engine_instaloader import reset_instaloader_session_hasyim56

        fake_mod = _install_fake_instaloader("single")
        created_sessions = []
        closed_sessions = []
        orig_post = fake_mod.Post
        orig_loader = fake_mod.Instaloader
        state = {"raise_ssl": False}

        class RealShapedSession(_FakeSession):
            def __init__(self):
                super().__init__()
                self.adapters = {}
                self.cookies = {}
                self.verify = True
                created_sessions.append(self)

            def mount(self, prefix, adapter):
                self.adapters[prefix] = adapter

            def close(self):
                closed_sessions.append(self)

        class RealSessionLoader(orig_loader):
            def __init__(self, **kwargs):
                super().__init__(**kwargs)
                self.context._session = RealShapedSession()

        class MaybeSslPost(orig_post):
            @classmethod
            def from_shortcode(cls, context, shortcode):
                if state["raise_ssl"]:
                    raise RuntimeError("SSL certificate verify failed")
                return orig_post(shortcode)

        fake_mod.Instaloader = RealSessionLoader
        fake_mod.Post = MaybeSslPost

        reset_instaloader_session_hasyim56()
        try:
            r1 = json.loads(
                inspect_images_hasyim56(
                    "https://www.instagram.com/p/Reuse01/",
                    self.tmp.name,
                    job_id="ig_reuse_1",
                    timeout_sec=10.0,
                    max_retries=0,
                )
            )
            r2 = json.loads(
                inspect_images_hasyim56(
                    "https://www.instagram.com/p/Reuse02/",
                    self.tmp.name,
                    job_id="ig_reuse_2",
                    timeout_sec=10.0,
                    max_retries=0,
                )
            )
            self.assertTrue(r1["ok"])
            self.assertTrue(r2["ok"])
            # First session kept alive across calls; second temporary loader session closed.
            self.assertEqual(len(created_sessions), 2)
            self.assertNotIn(created_sessions[0], closed_sessions)

            # SSL_ERROR closes and resets the shared session
            state["raise_ssl"] = True
            r_ssl = json.loads(
                inspect_images_hasyim56(
                    "https://www.instagram.com/p/SslErr01/",
                    self.tmp.name,
                    job_id="ig_ssl_err",
                    timeout_sec=10.0,
                    max_retries=0,
                )
            )
            self.assertFalse(r_ssl["ok"])
            self.assertEqual(r_ssl["errorCategory"], "SSL_ERROR")
            self.assertIn("elapsedMs", r_ssl)
            self.assertIn(created_sessions[0], closed_sessions)

            # Explicit reset after fresh session closes it
            state["raise_ssl"] = False
            created_sessions.clear()
            closed_sessions.clear()
            r3 = json.loads(
                inspect_images_hasyim56(
                    "https://www.instagram.com/p/Reset01/",
                    self.tmp.name,
                    job_id="ig_reset_1",
                    timeout_sec=10.0,
                    max_retries=0,
                )
            )
            self.assertTrue(r3["ok"])
            self.assertEqual(len(closed_sessions), 0)
            reset_instaloader_session_hasyim56()
            self.assertEqual(len(closed_sessions), 1)
        finally:
            reset_instaloader_session_hasyim56()

    def test_fetch_image_bytes_closes_owned_session_on_success(self):
        from hasyim56_instaloader.engine_instaloader import _fetch_image_bytes

        closed = []

        class OwnedFakeSession:
            def get(self, url, timeout=None, stream=False):
                return _FakeResponse(200, JPEG_BYTES, {"Content-Type": "image/jpeg"})

            def close(self):
                closed.append(True)

        fake_requests = types.ModuleType("requests")
        fake_requests.Session = OwnedFakeSession
        prev_requests = sys.modules.get("requests")
        sys.modules["requests"] = fake_requests
        try:
            dummy_loader = types.SimpleNamespace(context=types.SimpleNamespace(_session=None))
            raw, ctype = _fetch_image_bytes(
                loader=dummy_loader,
                image_url="https://cdn.example.com/photo.jpg",
                timeout_sec=5.0,
                max_bytes=1024 * 1024,
                max_retries=0,
                job_id="ig_owned_sess",
            )
            self.assertEqual(raw, JPEG_BYTES)
            self.assertEqual(ctype, "image/jpeg")
            self.assertEqual(len(closed), 1)
        finally:
            if prev_requests is None:
                sys.modules.pop("requests", None)
            else:
                sys.modules["requests"] = prev_requests

    def test_download_images_retries_post_fetch_and_honors_cancel(self):
        fake_mod = _install_fake_instaloader("single")
        orig_post = fake_mod.Post
        attempts = {"count": 0}

        class FlakyDownloadPost(orig_post):
            @classmethod
            def from_shortcode(cls, context, shortcode):
                attempts["count"] += 1
                if attempts["count"] == 1:
                    raise fake_mod.ConnectionException("Connection timed out once")
                return orig_post(shortcode)

        fake_mod.Post = FlakyDownloadPost

        res = json.loads(
            download_images_hasyim56(
                job_id="ig_dl_retry_post",
                url="https://www.instagram.com/p/DlRetry01/",
                work_dir=self.tmp.name,
            )
        )
        self.assertTrue(res["ok"])
        self.assertEqual(attempts["count"], 2)

        attempts["count"] = 0
        cancel_instaloader_job_hasyim56("ig_dl_cancel_pre")
        cancelled = json.loads(
            download_images_hasyim56(
                job_id="ig_dl_cancel_pre",
                url="https://www.instagram.com/p/DlCancel01/",
                work_dir=self.tmp.name,
            )
        )
        self.assertFalse(cancelled["ok"])
        self.assertEqual(cancelled["errorCode"], "CANCELLED")
        self.assertEqual(attempts["count"], 0)

    def test_instaloadercancelled_typo_fixed_in_classifier(self):
        class InstaloaderCancelledError(Exception):
            pass

        err = classify_instaloader_exception(InstaloaderCancelledError("cancelled by user"))
        self.assertEqual(err.code, "CANCELLED")
        self.assertFalse(err.retryable)

    def test_handshake_timeout_and_distinct_access_denied_categories(self):
        hs_to = classify_instaloader_exception(
            RuntimeError("_ssl.c:989: The handshake operation timed out")
        )
        self.assertEqual(hs_to.code, "TIMEOUT")
        self.assertEqual(hs_to.error_category, "CONNECTION_TIMEOUT")
        self.assertTrue(hs_to.retryable)

        err_403 = classify_instaloader_exception(RuntimeError("HTTP 403 Forbidden"))
        self.assertEqual(err_403.code, "ACCESS_DENIED")
        self.assertEqual(err_403.error_category, "HTTP_403")
        self.assertEqual(err_403.http_status, 403)
        self.assertFalse(err_403.retryable)

        err_priv = classify_instaloader_exception(RuntimeError("This is a private profile"))
        self.assertEqual(err_priv.code, "ACCESS_DENIED")
        self.assertEqual(err_priv.error_category, "PRIVATE_CONTENT")
        self.assertFalse(err_priv.retryable)

        err_401 = classify_instaloader_exception(RuntimeError("HTTP 401 Unauthorized"))
        self.assertEqual(err_401.code, "ACCESS_DENIED")
        self.assertEqual(err_401.error_category, "AUTH_REQUIRED")
        self.assertEqual(err_401.http_status, 401)
        self.assertFalse(err_401.retryable)

    def test_real_session_resets_on_connect_timeout_retry_and_rate_controller_cancels(self):
        from hasyim56_instaloader.engine_instaloader import (
            _make_cancellable_rate_controller_factory,
            reset_instaloader_session_hasyim56,
        )
        from hasyim56_instaloader.errors_instaloader import InstaloaderCancelledError

        fake_mod = _install_fake_instaloader("single")
        created_sessions = []
        closed_sessions = []
        attempts = {"count": 0}
        orig_post = fake_mod.Post
        orig_loader = fake_mod.Instaloader

        class RealShapedSession(_FakeSession):
            def __init__(self):
                super().__init__()
                self.adapters = {}
                self.cookies = {}
                self.verify = True
                created_sessions.append(self)

            def mount(self, prefix, adapter):
                self.adapters[prefix] = adapter

            def close(self):
                closed_sessions.append(self)

        class RealSessionLoader(orig_loader):
            def __init__(self, **kwargs):
                super().__init__(**kwargs)
                self.context._session = RealShapedSession()

        class TimeoutOncePost(orig_post):
            @classmethod
            def from_shortcode(cls, context, shortcode):
                attempts["count"] += 1
                if attempts["count"] == 1:
                    raise fake_mod.ConnectionException(
                        "HTTPSConnection(host='www.instagram.com', port=443): Connection to www.instagram.com timed out."
                    )
                return orig_post(shortcode)

        fake_mod.Instaloader = RealSessionLoader
        fake_mod.Post = TimeoutOncePost

        reset_instaloader_session_hasyim56()
        try:
            res = json.loads(
                inspect_images_hasyim56(
                    "https://www.instagram.com/p/TimeoutReset01/",
                    self.tmp.name,
                    job_id="ig_timeout_reset",
                    timeout_sec=12.0,
                    max_retries=1,
                )
            )
            self.assertTrue(res["ok"])
            self.assertEqual(attempts["count"], 2)
            # First real session must be closed & replaced after CONNECTION_TIMEOUT
            self.assertGreaterEqual(len(created_sessions), 2)
            self.assertIn(created_sessions[0], closed_sessions)
            self.assertNotIn(created_sessions[-1], closed_sessions)
        finally:
            reset_instaloader_session_hasyim56()

        # Verify cancellable RateController aborts sleep promptly on cancellation
        class BaseRateController:
            def __init__(self, ctx):
                self.ctx = ctx

            def sleep(self, secs):
                raise AssertionError("Base sleep should be overridden")

        fake_with_rc = types.SimpleNamespace(RateController=BaseRateController)
        factory = _make_cancellable_rate_controller_factory(fake_with_rc, "ig_rc_cancel")
        self.assertIsNotNone(factory)
        rc = factory(object())
        cancel_instaloader_job_hasyim56("ig_rc_cancel")
        with self.assertRaises(InstaloaderCancelledError):
            rc.sleep(60.0)

    def test_errno7_dns_refused_empty_and_network_attempts(self):
        exact_err = (
            "HTTPSConnection(host='www.instagram.com', port=443): "
            "Failed to resolve 'www.instagram.com' ([Errno 7] No address associated with hostname)"
        )
        dns = classify_instaloader_exception(RuntimeError(exact_err))
        self.assertEqual(dns.code, "NETWORK_ERROR")
        self.assertEqual(dns.error_category, "DNS_FAILURE")
        self.assertTrue(dns.retryable)

        refused = classify_instaloader_exception(ConnectionRefusedError("[Errno 111] Connection refused"))
        self.assertEqual(refused.code, "NETWORK_ERROR")
        self.assertEqual(refused.error_category, "CONNECTION_REFUSED")
        self.assertTrue(refused.retryable)

        empty = classify_instaloader_exception(RuntimeError("Empty reply from server"))
        self.assertEqual(empty.code, "NETWORK_ERROR")
        self.assertEqual(empty.error_category, "EMPTY_RESPONSE")
        self.assertTrue(empty.retryable)

        _install_fake_instaloader("network_error")
        err_res = json.loads(
            inspect_images_hasyim56(
                "https://www.instagram.com/p/NetDiag01/?igsh=secret_query",
                self.tmp.name,
                job_id="ig_net_diag",
                timeout_sec=10.0,
                max_retries=0,
            )
        )
        self.assertFalse(err_res["ok"])
        self.assertIsInstance(err_res.get("networkAttempts"), list)
        self.assertEqual(len(err_res["networkAttempts"]), 1)
        self.assertEqual(err_res["networkAttempts"][0]["host"], "www.instagram.com")
        self.assertIn("startedAt", err_res["networkAttempts"][0])
        self.assertIn("exceptionType", err_res["networkAttempts"][0])
        self.assertNotIn("secret_query", json.dumps(err_res["networkAttempts"]))

        _install_fake_instaloader("single")
        ok_res = json.loads(
            inspect_images_hasyim56(
                "https://www.instagram.com/p/OkDiag01/",
                self.tmp.name,
                job_id="ig_ok_diag",
                timeout_sec=10.0,
                max_retries=0,
            )
        )
        self.assertTrue(ok_res["ok"])
        self.assertTrue(ok_res["networkAttempts"][0]["ok"])
        self.assertEqual(ok_res["networkAttempts"][0]["host"], "www.instagram.com")


if __name__ == "__main__":
    unittest.main()
