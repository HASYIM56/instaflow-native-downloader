#!/usr/bin/env python3
"""Unit tests for tools/update_download_badge.py (offline, stdlib only)."""

from __future__ import annotations

import email.message
import io
import json
import os
import sys
import tempfile
import time
import unittest
import urllib.error
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

ROOT_DIR = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT_DIR / "tools"))

import update_download_badge as badge  # noqa: E402


class _FakeResponse:
    def __init__(self, body: Any, *, status: int = 200, headers: Optional[Dict[str, str]] = None) -> None:
        if isinstance(body, (dict, list)):
            self._raw = json.dumps(body).encode("utf-8")
        elif isinstance(body, str):
            self._raw = body.encode("utf-8")
        else:
            self._raw = body
        self.status = status
        self.headers = headers or {}

    def read(self) -> bytes:
        return self._raw

    def __enter__(self) -> "_FakeResponse":
        return self

    def __exit__(self, exc_type, exc, tb) -> bool:
        return False


def _make_headers(mapping: Dict[str, str]) -> email.message.Message:
    msg = email.message.Message()
    for k, v in mapping.items():
        msg[k] = v
    return msg


class TestValidationAndLinks(unittest.TestCase):
    def test_validate_repository_valid(self) -> None:
        self.assertEqual(
            badge.validate_repository("HASYIM56/instaflow-native-downloader"),
            "HASYIM56/instaflow-native-downloader",
        )
        self.assertEqual(badge.validate_repository("  owner_1/repo.name-2  "), "owner_1/repo.name-2")

    def test_aggregate_multi_asset_split_apks(self) -> None:
        releases = [
            {
                "id": 10,
                "tag_name": "v1.2.1-build.7",
                "draft": False,
                "prerelease": False,
                "assets": [
                    {"id": 1, "name": "instaflow_arm64_release.apk", "download_count": 40},
                    {"id": 2, "name": "instaflow_arm32_release.apk", "download_count": 10},
                    {"id": 3, "name": "instaflow_universal_release.apk", "download_count": 5},
                    {"id": 4, "name": "checksums.txt", "download_count": 99},
                ],
            }
        ]
        agg = badge.aggregate_release_downloads(
            releases,
            repository="HASYIM56/instaflow-native-downloader",
            asset_name="instaflow_arm64_release.apk,instaflow_arm32_release.apk,instaflow_universal_release.apk,debug.apk",
        )
        self.assertEqual(agg.total_downloads, 55)
        self.assertEqual(agg.matched_assets, 3)

    def test_validate_repository_rejects_invalid(self) -> None:
        for bad in ("", "no-slash", "a/b/c", "owner/repo;rm -rf /", "https://github.com/a/b", "../evil/repo"):
            with self.subTest(bad=bad):
                with self.assertRaises(badge.BadgeUpdateError):
                    badge.validate_repository(bad)

    def test_parse_next_link(self) -> None:
        header = (
            '<https://api.github.com/repos/foo/bar/releases?per_page=100&page=2>; rel="next", '
            '<https://api.github.com/repos/foo/bar/releases?per_page=100&page=5>; rel="last"'
        )
        self.assertEqual(
            badge.parse_next_link(header),
            "https://api.github.com/repos/foo/bar/releases?per_page=100&page=2",
        )
        self.assertIsNone(badge.parse_next_link(None))
        self.assertIsNone(badge.parse_next_link('<https://api.github.com/x>; rel="prev"'))
        self.assertIsNone(badge.parse_next_link('<http://api.github.com/x>; rel="next"'))


class TestAggregation(unittest.TestCase):
    def test_aggregate_multiple_releases_and_deduplicate(self) -> None:
        releases = [
            {
                "id": 1,
                "tag_name": "v1.0.0",
                "draft": False,
                "prerelease": False,
                "assets": [
                    {"id": 101, "name": "debug.apk", "download_count": 120},
                    {"id": 102, "name": "release.apk", "download_count": 999},
                ],
            },
            # Duplicate release id must be skipped completely
            {
                "id": 1,
                "tag_name": "v1.0.0-dup",
                "draft": False,
                "assets": [{"id": 999, "name": "debug.apk", "download_count": 500}],
            },
            # Draft release must be skipped
            {
                "id": 2,
                "tag_name": "v1.1.0-draft",
                "draft": True,
                "assets": [{"id": 201, "name": "debug.apk", "download_count": 50}],
            },
            # Case-insensitive match + duplicate asset id skipped
            {
                "id": 3,
                "tag_name": "v1.2.0-rc1",
                "draft": False,
                "prerelease": True,
                "assets": [
                    {"id": 101, "name": "debug.apk", "download_count": 120},
                    {"id": 301, "name": "DEBUG.APK", "download_count": 80},
                ],
            },
            # Release with empty/missing assets
            {"id": 4, "tag_name": "v1.3.0", "draft": False, "assets": None},
        ]
        agg = badge.aggregate_release_downloads(releases, repository="o/r", asset_name="debug.apk")
        self.assertEqual(agg.total_downloads, 200)
        self.assertEqual(agg.matched_assets, 2)
        self.assertEqual(agg.scanned_releases, 3)
        self.assertEqual(agg.skipped_drafts, 1)
        self.assertEqual(agg.duplicate_releases_skipped, 1)
        self.assertEqual(agg.duplicate_assets_skipped, 1)

    def test_aggregate_rejects_invalid_payloads_and_counts(self) -> None:
        with self.assertRaises(badge.BadgeUpdateError):
            badge.aggregate_release_downloads({"not": "a list"}, repository="o/r")  # type: ignore[arg-type]

        for bad_count in (True, False, -1, "10", 12.5, None):
            with self.subTest(bad_count=bad_count):
                releases = [
                    {
                        "id": 1,
                        "tag_name": "v1",
                        "draft": False,
                        "assets": [{"id": 1, "name": "debug.apk", "download_count": bad_count}],
                    }
                ]
                with self.assertRaises(badge.BadgeUpdateError):
                    badge.aggregate_release_downloads(releases, repository="o/r")


class TestPaginationAndRetry(unittest.TestCase):
    def test_fetch_all_releases_link_header_pagination(self) -> None:
        seen_urls: List[str] = []

        def fake_opener(request, timeout=20):
            url = request.full_url
            seen_urls.append(url)
            if "page=1" in url:
                return _FakeResponse(
                    [{"id": 1, "draft": False, "assets": [{"id": 11, "name": "debug.apk", "download_count": 5}]}],
                    headers={"Link": '<https://api.github.com/repos/o/r/releases?per_page=1&page=2>; rel="next"'},
                )
            return _FakeResponse(
                [{"id": 2, "draft": False, "assets": [{"id": 22, "name": "debug.apk", "download_count": 7}]}],
                headers={},
            )

        releases = badge.fetch_all_releases("o/r", per_page=1, opener=fake_opener, sleeper=lambda _: None)
        self.assertEqual(len(seen_urls), 2)
        self.assertEqual(len(releases), 2)

    def test_fetch_all_releases_page_fallback_without_link_header(self) -> None:
        calls: List[str] = []

        def fake_opener(request, timeout=20):
            calls.append(request.full_url)
            if "page=1" in request.full_url:
                return _FakeResponse([{"id": 1}, {"id": 2}])
            return _FakeResponse([{"id": 3}])

        releases = badge.fetch_all_releases("o/r", per_page=2, opener=fake_opener, sleeper=lambda _: None)
        self.assertEqual(len(calls), 2)
        self.assertEqual([r["id"] for r in releases], [1, 2, 3])

    def test_fetch_all_releases_blocks_foreign_pagination_host(self) -> None:
        def fake_opener(request, timeout=20):
            return _FakeResponse(
                [{"id": 1}],
                headers={"Link": '<https://evil.example/releases?page=2>; rel="next"'},
            )

        with self.assertRaises(badge.BadgeUpdateError) as ctx:
            badge.fetch_all_releases("o/r", opener=fake_opener, sleeper=lambda _: None)
        self.assertIn("unexpected pagination host", str(ctx.exception))

    def test_fetch_json_page_retries_transient_503_and_urlerror(self) -> None:
        sleeps: List[float] = []
        attempts = {"n": 0}

        def fake_opener(request, timeout=20):
            attempts["n"] += 1
            if attempts["n"] == 1:
                raise urllib.error.HTTPError(request.full_url, 503, "Service Unavailable", _make_headers({}), None)
            if attempts["n"] == 2:
                raise urllib.error.URLError("temporary dns failure")
            return _FakeResponse([{"ok": True}])

        data, _ = badge.fetch_json_page(
            "https://api.github.com/repos/o/r/releases",
            max_retries=3,
            opener=fake_opener,
            sleeper=sleeps.append,
        )
        self.assertEqual(data, [{"ok": True}])
        self.assertEqual(attempts["n"], 3)
        self.assertEqual(len(sleeps), 2)

    def test_fetch_json_page_handles_rate_limit_429_and_403(self) -> None:
        sleeps: List[float] = []
        attempts = {"n": 0}

        def fake_opener(request, timeout=20):
            attempts["n"] += 1
            if attempts["n"] == 1:
                raise urllib.error.HTTPError(
                    request.full_url,
                    429,
                    "Too Many Requests",
                    _make_headers({"Retry-After": "2"}),
                    None,
                )
            if attempts["n"] == 2:
                reset_ts = str(int(time.time()) + 3)
                raise urllib.error.HTTPError(
                    request.full_url,
                    403,
                    "Rate Limit Exceeded",
                    _make_headers({"X-RateLimit-Remaining": "0", "X-RateLimit-Reset": reset_ts}),
                    None,
                )
            return _FakeResponse([])

        data, _ = badge.fetch_json_page(
            "https://api.github.com/repos/o/r/releases",
            max_retries=3,
            opener=fake_opener,
            sleeper=sleeps.append,
        )
        self.assertEqual(data, [])
        self.assertEqual(len(sleeps), 2)
        self.assertEqual(sleeps[0], 2.0)
        self.assertGreater(sleeps[1], 0.0)
        self.assertLessEqual(sleeps[1], 60.0)

    def test_fetch_json_page_rejects_invalid_json_and_redacts_token(self) -> None:
        with self.assertRaises(badge.BadgeUpdateError) as ctx_json:
            badge.fetch_json_page(
                "https://api.github.com/repos/o/r/releases",
                opener=lambda req, timeout=20: _FakeResponse("{invalid-json"),
                sleeper=lambda _: None,
            )
        self.assertIn("Invalid JSON", str(ctx_json.exception))

        secret = "ghp_1234567890abcdefghijklmnop"

        def leaky_opener(req, timeout=20):
            raise urllib.error.URLError(f"Auth failed using Bearer {secret} and {secret}")

        with self.assertRaises(badge.BadgeUpdateError) as ctx_err:
            badge.fetch_json_page(
                "https://api.github.com/repos/o/r/releases",
                token=secret,
                max_retries=0,
                opener=leaky_opener,
                sleeper=lambda _: None,
            )
        self.assertNotIn(secret, str(ctx_err.exception))
        self.assertIn("[REDACTED]", str(ctx_err.exception))


class TestFormattingAndSvg(unittest.TestCase):
    def test_format_download_count(self) -> None:
        self.assertEqual(badge.format_download_count(0), "0")
        self.assertEqual(badge.format_download_count(42), "42")
        self.assertEqual(badge.format_download_count(999), "999")
        self.assertEqual(badge.format_download_count(1000), "1K+")
        self.assertEqual(badge.format_download_count(12840), "12.8K+")
        self.assertEqual(badge.format_download_count(1_500_000), "1.5M+")
        self.assertEqual(badge.format_download_count(12840, mode="exact"), "12,840")

    def test_render_download_badge_svg_matches_reference_spec_and_escapes_xml(self) -> None:
        svg = badge.render_download_badge_svg(
            12840,
            label="Total App Downloads",
            asset_name="debug.apk",
            matched_assets=12,
            scanned_releases=15,
            updated_at="2026-12-23T00:00:00Z",
        )
        root = ET.fromstring(svg)
        self.assertEqual(root.tag, "{http://www.w3.org/2000/svg}svg")
        for expected in (
            "#151515",
            "#292929",
            "#252525",
            "#383838",
            "#35d77b",
            "#ffffff",
            "#999999",
            "M12 3v12",
            "m7 10 5 5 5-5",
            "M5 17v3h14v-3",
            "12.8K+",
            "Total App Downloads",
            "total=12840",
        ):
            self.assertIn(expected, svg)

        escaped_svg = badge.render_download_badge_svg(5, label='Downloads & "APKs" <ok>')
        ET.fromstring(escaped_svg)
        self.assertIn("Downloads &amp; &quot;APKs&quot; &lt;ok&gt;", escaped_svg)


class TestMainCli(unittest.TestCase):
    def test_seed_count_writes_valid_svg_and_fallback_preserves_it(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            out_path = os.path.join(tmp, "badge.svg")
            rc = badge.main(["--seed-count", "12840", "--output", out_path])
            self.assertEqual(rc, 0)
            with open(out_path, "r", encoding="utf-8") as fh:
                original = fh.read()
            ET.fromstring(original)
            self.assertIn("12.8K+", original)

            # Force API failure via non-HTTPS api-base with fallback enabled
            rc_fallback = badge.main(
                [
                    "--repo",
                    "o/r",
                    "--api-base",
                    "http://invalid.local",
                    "--output",
                    out_path,
                    "--fallback-keep-existing",
                ]
            )
            self.assertEqual(rc_fallback, 0)
            with open(out_path, "r", encoding="utf-8") as fh:
                after = fh.read()
            self.assertEqual(after, original)

            # Without fallback flag, error exits non-zero
            rc_fail = badge.main(
                [
                    "--repo",
                    "o/r",
                    "--api-base",
                    "http://invalid.local",
                    "--output",
                    out_path,
                ]
            )
            self.assertEqual(rc_fail, 1)


if __name__ == "__main__":
    unittest.main()
