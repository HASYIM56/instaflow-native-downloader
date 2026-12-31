import struct
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
import analyze_apk_size  # noqa: E402


def make_elf64(p_align: int) -> bytes:
    header = bytearray(64)
    header[0:4] = b"\x7fELF"
    header[4] = 2  # ELFCLASS64
    header[5] = 1  # little-endian
    struct.pack_into("<Q", header, 32, 64)  # e_phoff
    struct.pack_into("<HH", header, 54, 56, 1)  # e_phentsize, e_phnum
    phdr = bytearray(56)
    struct.pack_into("<I", phdr, 0, 1)  # PT_LOAD
    struct.pack_into("<Q", phdr, 48, p_align)
    return bytes(header) + bytes(phdr) + (b"\x00" * 1024)


class TestAnalyzeApkSize(unittest.TestCase):
    def test_analyze_and_render_multi_abi_apk(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            apk = Path(tmp) / "sample-release.apk"
            with zipfile.ZipFile(apk, "w", compression=zipfile.ZIP_STORED) as zf:
                zf.writestr("classes.dex", b"d" * 2048)
                zf.writestr("resources.arsc", b"r" * 512)
                zf.writestr("res/font/inter.ttf", b"f" * 1024)
                zf.writestr("assets/public/index.html", b"<html></html>")
                zf.writestr("lib/arm64-v8a/libffmpegkit.so", make_elf64(16384))
                zf.writestr("lib/armeabi-v7a/libffmpegkit.so", b"arm32" * 256)
                zf.writestr("lib/x86_64/libffmpegkit.so", make_elf64(4096))

            report = analyze_apk_size.analyze_archive(str(apk))
            self.assertEqual(set(report["abis"].keys()), {"arm64-v8a", "armeabi-v7a", "x86_64"})
            self.assertIn("classes*.dex", report["categories"])
            self.assertIn("lib/", report["categories"])
            self.assertEqual(report["abi_entries"]["arm64-v8a"][0][3], "OK (16K+)")
            self.assertEqual(report["abi_entries"]["x86_64"][0][3], "WARN (4096)")
            self.assertEqual(report["abi_entries"]["armeabi-v7a"][0][3], "n/a")

            text_out = analyze_apk_size.render_report(report, markdown=False)
            self.assertIn("Category Breakdown:", text_out)
            self.assertIn("est_single_apk=", text_out)

            md_out = analyze_apk_size.render_report(report, markdown=True)
            self.assertIn("| ABI |", md_out)
            self.assertIn("`arm64-v8a`", md_out)

            single_apk = Path(tmp) / "arm64-release.apk"
            with zipfile.ZipFile(single_apk, "w", compression=zipfile.ZIP_STORED) as zf:
                zf.writestr("classes.dex", b"d" * 2048)
                zf.writestr("lib/arm64-v8a/libffmpegkit.so", make_elf64(16384))
            single_report = analyze_apk_size.analyze_archive(str(single_apk))
            cmp_text = analyze_apk_size.render_comparison(single_report, report, markdown=False)
            self.assertIn("Comparison vs", cmp_text)
            self.assertIn("delta=-", cmp_text)
            cmp_md = analyze_apk_size.render_comparison(single_report, report, markdown=True)
            self.assertIn("| File size |", cmp_md)


if __name__ == "__main__":
    unittest.main()
