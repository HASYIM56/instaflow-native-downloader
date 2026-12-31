"""Regression tests for multi-platform storage paths, temp isolation, and inspect cache.

Covers YouTube, TikTok, Facebook, and Instagram using isolated TemporaryDirectory
sandboxes — zero real network calls and zero writes outside temp directories.
"""

from __future__ import annotations

import json
import os
import sys
import tempfile
import threading
import unittest
from unittest.mock import patch

PYTHON_SRC = os.path.abspath(
    os.path.join(os.path.dirname(__file__), "..", "..", "main", "python")
)
if PYTHON_SRC not in sys.path:
    sys.path.insert(0, PYTHON_SRC)

from hasyim56_instaloader.adapter_instaloader import (  # noqa: E402
    safe_output_path_instaloader,
    sanitize_filename_segment,
)
from hasyim56_instaloader.config_instaloader import INSTALOADER_FOLDER_NAME  # noqa: E402
from hasyim56_instaloader.engine_instaloader import (  # noqa: E402
    get_instaloader_info_hasyim56,
    initialize_instaloader_hasyim56,
    validate_instaloader_env_hasyim56,
)
from hasyim56_instaloader.errors_instaloader import InstaloaderEngineError  # noqa: E402
from hasyim56_ytdlp.adapter_hasyim56 import (  # noqa: E402
    clear_cancel_hasyim56,
    is_cancelled_hasyim56,
    request_cancel_hasyim56,
    safe_output_path_hasyim56,
)
from hasyim56_ytdlp.config_hasyim56 import (  # noqa: E402
    FACEBOOK_FOLDER_NAME,
    TIKTOK_FOLDER_NAME,
    YOUTUBE_FOLDER_NAME,
    Hasyim56RuntimeConfig,
    build_ydl_options_hasyim56,
)
from hasyim56_ytdlp.engine_hasyim56 import (  # noqa: E402
    _INSPECT_CACHE_MAX_ENTRIES,
    _INSPECT_CACHE_TTL_SEC,
    _cache_extracted_info,
    _get_cached_extracted_info,
    _invalidate_cached_info,
    clear_inspect_cache_hasyim56,
    initialize_engine_hasyim56,
    validate_environment_hasyim56,
)
from hasyim56_ytdlp.errors_hasyim56 import Hasyim56EngineError  # noqa: E402
from hasyim56_ytdlp.facebook_hasyim56 import (  # noqa: E402
    build_facebook_final_file_info_hasyim56,
    sanitize_facebook_filename_hasyim56,
)
from hasyim56_ytdlp.tiktok_hasyim56 import (  # noqa: E402
    build_tiktok_final_file_info_hasyim56,
    is_temp_download_file_hasyim56,
    sanitize_tiktok_filename_hasyim56,
)


class StoragePathsAndCacheRegressionTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory(prefix="instaflow_storage_test_")
        self.base_dir = os.path.realpath(self._tmp.name)
        clear_inspect_cache_hasyim56()

    def tearDown(self) -> None:
        clear_inspect_cache_hasyim56()
        self._tmp.cleanup()

    def test_platform_folder_constants_remain_stable(self) -> None:
        self.assertEqual(YOUTUBE_FOLDER_NAME, "Youtube")
        self.assertEqual(TIKTOK_FOLDER_NAME, "TikTok")
        self.assertEqual(FACEBOOK_FOLDER_NAME, "Facebook")
        self.assertEqual(INSTALOADER_FOLDER_NAME, "InstaFlow_Images")

    def test_work_dir_auto_creation_and_consistency_across_repeated_runs(self) -> None:
        yt_work = os.path.join(self.base_dir, "nested", "hasyim56_ytdlp_work")
        ig_work = os.path.join(self.base_dir, "nested", "hasyim56_instaloader_work")
        self.assertFalse(os.path.exists(yt_work))
        self.assertFalse(os.path.exists(ig_work))

        # Repeated initialization simulates app restart and repeated downloads
        for _ in range(3):
            yt_res = json.loads(initialize_engine_hasyim56(work_dir=yt_work))
            ig_res = json.loads(initialize_instaloader_hasyim56(work_dir=ig_work))
            self.assertEqual(yt_res["workDir"], os.path.realpath(yt_work))
            self.assertEqual(ig_res["workDir"], os.path.realpath(ig_work))
            self.assertTrue(os.path.isdir(yt_work))
            self.assertTrue(os.path.isdir(ig_work))

        ig_info = json.loads(get_instaloader_info_hasyim56(work_dir=ig_work))
        self.assertEqual(ig_info["targetFolder"], "InstaFlow_Images")
        self.assertEqual(ig_info["workDir"], os.path.realpath(ig_work))

    def test_validate_environment_probes_clean_up_temp_files(self) -> None:
        yt_work = os.path.join(self.base_dir, "probe_yt")
        ig_work = os.path.join(self.base_dir, "probe_ig")

        yt_probe = json.loads(validate_environment_hasyim56(work_dir=yt_work))
        ig_probe = json.loads(validate_instaloader_env_hasyim56(work_dir=ig_work))

        self.assertTrue(yt_probe["storageWritable"])
        self.assertTrue(ig_probe["storageWritable"])
        # Probe temp files must not linger
        self.assertFalse(os.path.exists(os.path.join(yt_work, ".hasyim56_probe.tmp")))
        self.assertFalse(os.path.exists(os.path.join(ig_work, ".instaloader_probe.tmp")))

    def test_ytdlp_options_keep_temp_dir_isolated_across_all_platforms(self) -> None:
        for platform in ("youtube", "tiktok", "facebook", "instagram"):
            work_dir = os.path.join(self.base_dir, f"work_{platform}")
            os.makedirs(work_dir, exist_ok=True)
            cfg = Hasyim56RuntimeConfig(work_dir=work_dir)
            opts = build_ydl_options_hasyim56(
                config=cfg,
                format_id="hd_1080p",
                output_template=f"{platform}_%(id)s.%(ext)s",
                platform=platform,
            )
            paths = opts.get("paths", {})
            self.assertEqual(paths.get("home"), os.path.realpath(work_dir))
            temp_path = paths.get("temp")
            self.assertIsNotNone(temp_path)
            self.assertNotEqual(temp_path, paths.get("home"))
            self.assertEqual(os.path.basename(temp_path), ".tmp")
            self.assertTrue(os.path.commonpath([os.path.realpath(work_dir), temp_path]) == os.path.realpath(work_dir))

    def test_safe_output_path_blocks_traversal_and_rejects_invalid_names(self) -> None:
        work_dir = os.path.join(self.base_dir, "safe_out")

        # Basename confinement neutralizes traversal attempts
        confined = safe_output_path_hasyim56(work_dir, "../../etc/passwd")
        self.assertEqual(os.path.dirname(confined), os.path.realpath(work_dir))
        self.assertEqual(os.path.basename(confined), "passwd")

        confined_ig = safe_output_path_instaloader(work_dir, ("../../evil", "../clip.jpg"))
        self.assertTrue(confined_ig.startswith(os.path.realpath(work_dir) + os.sep))

        for bad in ("", ".", ".."):
            with self.assertRaises(Hasyim56EngineError):
                safe_output_path_hasyim56(work_dir, bad)
            with self.assertRaises(InstaloaderEngineError):
                safe_output_path_instaloader(work_dir, (bad,))

        with self.assertRaises(Hasyim56EngineError):
            safe_output_path_hasyim56("", "video.mp4")

        with self.assertRaises(InstaloaderEngineError):
            safe_output_path_instaloader("", ("image.jpg",))

    def test_filename_sanitization_handles_special_chars_unicode_and_duplicates(self) -> None:
        out_dir = os.path.join(self.base_dir, "dedupe")
        os.makedirs(out_dir, exist_ok=True)

        tricky_title = "Vidio: Keren/Banget*2026? #viral 🚀 ../../secret"
        tt_first = sanitize_tiktok_filename_hasyim56(tricky_title, "7399123456", ext="mp4", existing_dir=out_dir)
        fb_first = sanitize_facebook_filename_hasyim56(tricky_title, "9876543210", ext="mp4", existing_dir=out_dir)
        ig_seg = sanitize_filename_segment("Post: Special/Name*2026? 🚀")

        for name in (tt_first, fb_first, ig_seg):
            self.assertNotIn("/", name)
            self.assertNotIn("\\", name)
            self.assertNotIn("..", name)
            self.assertNotIn(":", name)
            self.assertNotIn("*", name)
            self.assertNotIn("?", name)

        self.assertTrue(tt_first.startswith("tiktok_"))
        self.assertTrue(fb_first.startswith("facebook_"))

        # Create first file -> duplicate resolution must append _2, _3
        open(os.path.join(out_dir, tt_first), "wb").close()
        tt_second = sanitize_tiktok_filename_hasyim56(tricky_title, "7399123456", ext="mp4", existing_dir=out_dir)
        self.assertNotEqual(tt_first, tt_second)
        self.assertTrue(tt_second.endswith("_2.mp4"))

        open(os.path.join(out_dir, tt_second), "wb").close()
        tt_third = sanitize_tiktok_filename_hasyim56(tricky_title, "7399123456", ext="mp4", existing_dir=out_dir)
        self.assertTrue(tt_third.endswith("_3.mp4"))

        open(os.path.join(out_dir, fb_first), "wb").close()
        fb_second = sanitize_facebook_filename_hasyim56(tricky_title, "9876543210", ext="mp4", existing_dir=out_dir)
        self.assertNotEqual(fb_first, fb_second)
        self.assertTrue(fb_second.endswith("_2.mp4"))

    def test_temp_files_isolated_and_rejected_from_final_output_validation(self) -> None:
        out_dir = os.path.join(self.base_dir, "temp_check")
        os.makedirs(out_dir, exist_ok=True)

        for suffix in (".part", ".ytdl", ".tmp", ".aria2"):
            temp_file = os.path.join(out_dir, f"sample{suffix}")
            with open(temp_file, "wb") as fh:
                fh.write(b"\x00\x00\x00\x18ftypmp42" + b"0" * 64)
            self.assertTrue(is_temp_download_file_hasyim56(temp_file), f"Expected temp flag for {suffix}")
            tt_info = build_tiktok_final_file_info_hasyim56(temp_file)
            fb_info = build_facebook_final_file_info_hasyim56(temp_file)
            self.assertFalse(tt_info["valid"])
            self.assertFalse(fb_info["valid"])

        # Empty final file must also be rejected
        empty_mp4 = os.path.join(out_dir, "empty.mp4")
        open(empty_mp4, "wb").close()
        self.assertFalse(build_tiktok_final_file_info_hasyim56(empty_mp4)["valid"])
        self.assertFalse(build_facebook_final_file_info_hasyim56(empty_mp4)["valid"])

        # Non-temp valid MP4 header passes temp gate
        real_mp4 = os.path.join(out_dir, "complete.mp4")
        with open(real_mp4, "wb") as fh:
            fh.write(b"\x00\x00\x00\x18ftypmp42" + b"A" * 2048)
        self.assertFalse(is_temp_download_file_hasyim56(real_mp4))
        self.assertTrue(build_tiktok_final_file_info_hasyim56(real_mp4)["valid"])
        self.assertTrue(build_facebook_final_file_info_hasyim56(real_mp4)["valid"])

    def test_inspect_cache_empty_hit_ttl_expiry_invalidation_and_eviction(self) -> None:
        url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        # Empty cache initially
        self.assertIsNone(_get_cached_extracted_info(url))

        sample = {"id": "dQw4w9WgXcQ", "formats": [{"format_id": "18", "ext": "mp4"}]}
        with patch("hasyim56_ytdlp.engine_hasyim56.time.monotonic", return_value=100.0):
            _cache_extracted_info(url, sample)

        # Cache hit within TTL returns isolated deep copy
        with patch("hasyim56_ytdlp.engine_hasyim56.time.monotonic", return_value=110.0):
            hit = _get_cached_extracted_info(url)
            self.assertIsNotNone(hit)
            assert hit is not None
            hit["formats"].append({"format_id": "mutated"})
            hit2 = _get_cached_extracted_info(url)
            assert hit2 is not None
            self.assertEqual(len(hit2["formats"]), 1)

        # Expired entry is purged cleanly
        with patch(
            "hasyim56_ytdlp.engine_hasyim56.time.monotonic",
            return_value=100.0 + _INSPECT_CACHE_TTL_SEC + 5.0,
        ):
            self.assertIsNone(_get_cached_extracted_info(url))

        # Manual invalidation
        _cache_extracted_info(url, sample)
        _invalidate_cached_info(url)
        self.assertIsNone(_get_cached_extracted_info(url))

        # Bounded eviction when exceeding _INSPECT_CACHE_MAX_ENTRIES
        for idx in range(_INSPECT_CACHE_MAX_ENTRIES + 4):
            with patch("hasyim56_ytdlp.engine_hasyim56.time.monotonic", return_value=200.0 + idx):
                _cache_extracted_info(f"https://www.youtube.com/watch?v=vid_{idx:07d}", sample)
        with patch("hasyim56_ytdlp.engine_hasyim56.time.monotonic", return_value=250.0):
            self.assertIsNone(_get_cached_extracted_info("https://www.youtube.com/watch?v=vid_0000000"))
            self.assertIsNotNone(
                _get_cached_extracted_info(
                    f"https://www.youtube.com/watch?v=vid_{_INSPECT_CACHE_MAX_ENTRIES + 3:07d}"
                )
            )

        clear_inspect_cache_hasyim56()
        self.assertIsNone(
            _get_cached_extracted_info(
                f"https://www.youtube.com/watch?v=vid_{_INSPECT_CACHE_MAX_ENTRIES + 3:07d}"
            )
        )

    def test_concurrent_jobs_and_cancellation_do_not_collide(self) -> None:
        work_dir = os.path.join(self.base_dir, "concurrent_jobs")
        tmp_dir = os.path.join(work_dir, ".tmp")
        os.makedirs(tmp_dir, exist_ok=True)
        errors: list[Exception] = []
        created_paths: list[str] = []
        lock = threading.Lock()

        def worker(platform: str, job_id: str) -> None:
            try:
                temp_path = safe_output_path_hasyim56(tmp_dir, f"{platform}_{job_id}.mp4.part")
                final_path = safe_output_path_hasyim56(work_dir, f"{platform}_{job_id}.mp4")
                with open(temp_path, "wb") as fh:
                    fh.write(f"payload-{platform}-{job_id}".encode("utf-8"))
                if platform == "tiktok":
                    request_cancel_hasyim56(job_id)
                    self.assertTrue(is_cancelled_hasyim56(job_id))
                    os.remove(temp_path)
                    clear_cancel_hasyim56(job_id)
                else:
                    os.replace(temp_path, final_path)
                    with lock:
                        created_paths.append(final_path)
            except Exception as exc:  # pragma: no cover - surfaced by assertEqual below
                with lock:
                    errors.append(exc)

        threads = [
            threading.Thread(target=worker, args=("youtube", "job_yt_1")),
            threading.Thread(target=worker, args=("tiktok", "job_tt_1")),
            threading.Thread(target=worker, args=("facebook", "job_fb_1")),
            threading.Thread(target=worker, args=("instagram", "job_ig_1")),
        ]
        for t in threads:
            t.start()
        for t in threads:
            t.join(timeout=5.0)

        self.assertEqual(errors, [])
        self.assertEqual(len(created_paths), 3)
        self.assertFalse(os.path.exists(os.path.join(tmp_dir, "tiktok_job_tt_1.mp4.part")))
        self.assertFalse(os.path.exists(os.path.join(work_dir, "tiktok_job_tt_1.mp4")))


if __name__ == "__main__":
    unittest.main()
