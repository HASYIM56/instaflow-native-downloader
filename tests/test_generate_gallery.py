#!/usr/bin/env python3
"""Unit tests for docs/screenshots/generate_gallery.py (offline, stdlib only)."""

from __future__ import annotations

import re
import struct
import sys
import tempfile
import unittest
import urllib.parse
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT_DIR / "docs" / "screenshots"))

import generate_gallery as gallery  # noqa: E402


def _make_png(width: int = 108, height: int = 240) -> bytes:
    ihdr = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + struct.pack(">I", 13) + b"IHDR" + ihdr + b"\x00\x00\x00\x00"


def _make_gif(width: int = 64, height: int = 128) -> bytes:
    return b"GIF89a" + struct.pack("<HH", width, height) + b"\x00\x00\x00"


def _make_jpeg(width: int = 720, height: int = 1600) -> bytes:
    sof0_payload = struct.pack(">BHHB", 8, height, width, 3) + b"\x01\x11\x00\x02\x11\x00\x03\x11\x00"
    sof0 = b"\xff\xc0" + struct.pack(">H", len(sof0_payload) + 2) + sof0_payload
    return b"\xff\xd8" + sof0 + b"\xff\xd9"


def _make_webp_vp8x(width: int = 540, height: int = 1200) -> bytes:
    flags = b"\x00\x00\x00\x00"
    w_bytes = (width - 1).to_bytes(3, "little")
    h_bytes = (height - 1).to_bytes(3, "little")
    vp8x_data = flags + w_bytes + h_bytes
    chunk = b"VP8X" + struct.pack("<I", len(vp8x_data)) + vp8x_data
    riff_size = len(b"WEBP" + chunk)
    return b"RIFF" + struct.pack("<I", riff_size) + b"WEBP" + chunk


class TestGalleryGenerator(unittest.TestCase):
    def test_detects_all_12_arbitrary_images_and_valid_relative_paths(self) -> None:
        sample_files = {
            "alpha home screen.png": _make_png(1080, 2400),
            "BETA_FEED(1).PNG": _make_png(1080, 2340),
            "capture #03.jpg": _make_jpeg(720, 1600),
            "delta-view.JPEG": _make_jpeg(1080, 1920),
            "epsilon motion.gif": _make_gif(320, 640),
            "zeta_preview.webp": _make_webp_vp8x(540, 1200),
            "img_2.png": _make_png(100, 200),
            "img_10.png": _make_png(100, 200),
            "tampilan gelap.jpg": _make_jpeg(900, 1600),
            "unduhan & progress.webp": _make_webp_vp8x(600, 1200),
            "zzz_settings.GIF": _make_gif(200, 400),
            "12345.jpeg": _make_jpeg(1080, 2400),
        }
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            for name, payload in sample_files.items():
                (folder / name).write_bytes(payload)
            # Non-image & invalid-signature files must not be included in the 12 screenshots
            (folder / "README.md").write_text("# old", encoding="utf-8")
            (folder / "notes.txt").write_text("ignore me", encoding="utf-8")
            (folder / "generate_gallery.py").write_text("# script", encoding="utf-8")
            (folder / "corrupted.png").write_text("not really a png", encoding="utf-8")
            (folder / "empty.jpg").write_bytes(b"")

            scan = gallery.scan_screenshots(folder)
            self.assertEqual(len(scan.entries), 12)
            self.assertEqual(scan.entries[0].label, "Screenshot 01")
            self.assertEqual(scan.entries[11].label, "Screenshot 12")
            self.assertEqual(scan.skipped_invalid_images, ["corrupted.png", "empty.jpg"])

            # Natural ordering check: img_2.png comes before img_10.png
            names = [e.filename for e in scan.entries]
            self.assertLess(names.index("img_2.png"), names.index("img_10.png"))

            # Verify dimension detection on each format
            by_name = {e.filename: e for e in scan.entries}
            self.assertEqual((by_name["alpha home screen.png"].width, by_name["alpha home screen.png"].height), (1080, 2400))
            self.assertEqual((by_name["capture #03.jpg"].width, by_name["capture #03.jpg"].height), (720, 1600))
            self.assertEqual((by_name["epsilon motion.gif"].width, by_name["epsilon motion.gif"].height), (320, 640))
            self.assertEqual((by_name["zeta_preview.webp"].width, by_name["zeta_preview.webp"].height), (540, 1200))

            # Render and verify every generated relative img/href path resolves to an existing file
            md = gallery.render_gallery_markdown(scan)
            self.assertIn("**Total screenshot terdeteksi:** **12** gambar", md)
            for idx in range(1, 13):
                self.assertIn(f"### Screenshot {idx:02d}", md)

            img_srcs = re.findall(r'<img src="([^"]+)"', md)
            self.assertEqual(len(img_srcs), 12)
            for src in img_srcs:
                self.assertTrue(src.startswith("./"))
                decoded_name = urllib.parse.unquote(src[2:])
                self.assertTrue((folder / decoded_name).is_file(), f"Missing file for {src} -> {decoded_name}")

            # Special characters (#, space, &) must be percent-encoded
            self.assertIn("./capture%20%2303.jpg", md)
            self.assertIn("./alpha%20home%20screen.png", md)
            self.assertIn("./unduhan%20%26%20progress.webp", md)
            self.assertIn("corrupted.png", md)

    def test_rename_add_delete_replace_updates_automatically(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            out_md = folder / "README.md"
            (folder / "one.png").write_bytes(_make_png(100, 100))
            (folder / "two.jpg").write_bytes(_make_jpeg(200, 200))

            rc = gallery.main(["--dir", str(folder), "--output", str(out_md)])
            self.assertEqual(rc, 0)
            self.assertEqual(gallery.main(["--dir", str(folder), "--output", str(out_md), "--check"]), 0)

            # Rename one.png -> renamed_screen.png and add a 3rd image
            (folder / "one.png").rename(folder / "renamed_screen.png")
            (folder / "three.webp").write_bytes(_make_webp_vp8x(300, 600))
            self.assertEqual(gallery.main(["--dir", str(folder), "--output", str(out_md), "--check"]), 1)

            rc_regen = gallery.main(["--dir", str(folder), "--output", str(out_md)])
            self.assertEqual(rc_regen, 0)
            content = out_md.read_text(encoding="utf-8")
            self.assertIn("**Total screenshot terdeteksi:** **3** gambar", content)
            self.assertIn("renamed_screen.png", content)
            self.assertNotIn("one.png", content)

            # Delete one file -> down to 2
            (folder / "two.jpg").unlink()
            gallery.main(["--dir", str(folder), "--output", str(out_md)])
            content_after = out_md.read_text(encoding="utf-8")
            self.assertIn("**Total screenshot terdeteksi:** **2** gambar", content_after)
            self.assertNotIn("two.jpg", content_after)

    def test_empty_directory_renders_valid_markdown(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            out_md = folder / "README.md"
            rc = gallery.main(["--dir", str(folder), "--output", str(out_md)])
            self.assertEqual(rc, 0)
            content = out_md.read_text(encoding="utf-8")
            self.assertIn("**Total screenshot terdeteksi:** **0** gambar", content)
            self.assertIn("Belum ada file gambar valid", content)

    def test_actual_magic_bytes_used_when_extension_mismatches(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            # JPEG binary saved with .png extension
            (folder / "mislabeled.png").write_bytes(_make_jpeg(320, 480))
            scan = gallery.scan_screenshots(folder)
            self.assertEqual(len(scan.entries), 1)
            self.assertEqual(scan.entries[0].format_name, "JPEG")
            self.assertEqual((scan.entries[0].width, scan.entries[0].height), (320, 480))


if __name__ == "__main__":
    unittest.main()
