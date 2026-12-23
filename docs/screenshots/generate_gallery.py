#!/usr/bin/env python3
"""Auto-generate a GitHub-ready Markdown Screenshot Preview Gallery.

Scans docs/screenshots/ (or a target directory) purely by valid image file
extension AND binary magic-byte signature — completely independent of file
names or naming patterns.

Uses only the Python 3.11 standard library.
"""

from __future__ import annotations

import argparse
import html
import os
import re
import struct
import sys
import tempfile
import urllib.parse
from dataclasses import dataclass
from pathlib import Path
from typing import Dict, List, Optional, Sequence, Tuple

SUPPORTED_EXTENSIONS: Tuple[str, ...] = (".png", ".jpg", ".jpeg", ".webp", ".gif")
DEFAULT_OUTPUT_NAME = "README.md"
DEFAULT_PREVIEW_WIDTH = 320
DEFAULT_TITLE = "InstaFlow — Screenshot Preview Gallery"

_NATURAL_CHUNK_RE = re.compile(r"(\d+)")
_FORMAT_LABELS: Dict[str, str] = {
    ".png": "PNG",
    ".jpg": "JPEG",
    ".jpeg": "JPEG",
    ".webp": "WebP",
    ".gif": "GIF",
}


@dataclass(frozen=True)
class ScreenshotEntry:
    index: int
    label: str
    anchor: str
    filename: str
    relative_url: str
    format_name: str
    width: Optional[int]
    height: Optional[int]
    size_bytes: int


@dataclass(frozen=True)
class ScanResult:
    entries: List[ScreenshotEntry]
    skipped_invalid_images: List[str]
    skipped_non_images: List[str]


def _natural_sort_key(filename: str) -> Tuple[Tuple[AnySort, ...], str]:
    """Deterministic case-insensitive natural ordering (e.g. img2 < img10)."""
    parts = _NATURAL_CHUNK_RE.split(filename.casefold())
    key_chunks: List[Tuple[int, object]] = []
    for part in parts:
        if not part:
            continue
        if part.isdigit():
            key_chunks.append((0, int(part)))
        else:
            key_chunks.append((1, part))
    return (tuple(key_chunks), filename)


# Alias for readability without extra imports
AnySort = Tuple[int, object]


def detect_image_format(header: bytes) -> Optional[str]:
    """Detect real image format from leading magic bytes."""
    if len(header) >= 8 and header[:8] == b"\x89PNG\r\n\x1a\n":
        return "PNG"
    if len(header) >= 3 and header[:3] == b"\xff\xd8\xff":
        return "JPEG"
    if len(header) >= 6 and header[:6] in (b"GIF87a", b"GIF89a"):
        return "GIF"
    if len(header) >= 12 and header[:4] == b"RIFF" and header[8:12] == b"WEBP":
        return "WebP"
    return None


def _parse_png_dimensions(data: bytes) -> Optional[Tuple[int, int]]:
    if len(data) < 24 or data[12:16] != b"IHDR":
        return None
    width, height = struct.unpack(">II", data[16:24])
    if width > 0 and height > 0:
        return int(width), int(height)
    return None


def _parse_gif_dimensions(data: bytes) -> Optional[Tuple[int, int]]:
    if len(data) < 10:
        return None
    width, height = struct.unpack("<HH", data[6:10])
    if width > 0 and height > 0:
        return int(width), int(height)
    return None


def _parse_webp_dimensions(data: bytes) -> Optional[Tuple[int, int]]:
    if len(data) < 30:
        return None
    chunk_type = data[12:16]
    if chunk_type == b"VP8X" and len(data) >= 30:
        width = 1 + int.from_bytes(data[24:27], "little")
        height = 1 + int.from_bytes(data[27:30], "little")
        return (width, height) if width > 0 and height > 0 else None
    if chunk_type == b"VP8 " and len(data) >= 30:
        if data[23:26] == b"\x9d\x01\x2a":
            width = struct.unpack("<H", data[26:28])[0] & 0x3FFF
            height = struct.unpack("<H", data[28:30])[0] & 0x3FFF
            return (width, height) if width > 0 and height > 0 else None
    if chunk_type == b"VP8L" and len(data) >= 25 and data[20] == 0x2F:
        bits = struct.unpack("<I", data[21:25])[0]
        width = (bits & 0x3FFF) + 1
        height = ((bits >> 14) & 0x3FFF) + 1
        return (width, height) if width > 0 and height > 0 else None
    return None


def _parse_jpeg_dimensions(path: Path) -> Optional[Tuple[int, int]]:
    sof_markers = {
        0xC0, 0xC1, 0xC2, 0xC3,
        0xC5, 0xC6, 0xC7,
        0xC9, 0xCA, 0xCB,
        0xCD, 0xCE, 0xCF,
    }
    try:
        with path.open("rb") as fh:
            if fh.read(2) != b"\xff\xd8":
                return None
            while True:
                byte = fh.read(1)
                if not byte:
                    return None
                while byte != b"\xff":
                    byte = fh.read(1)
                    if not byte:
                        return None
                while byte == b"\xff":
                    byte = fh.read(1)
                    if not byte:
                        return None
                marker = byte[0]
                if marker in (0xD8, 0xD9, 0x01) or (0xD0 <= marker <= 0xD7):
                    continue
                length_raw = fh.read(2)
                if len(length_raw) < 2:
                    return None
                seg_len = struct.unpack(">H", length_raw)[0]
                if seg_len < 2:
                    return None
                if marker in sof_markers:
                    frame = fh.read(5)
                    if len(frame) < 5:
                        return None
                    height, width = struct.unpack(">HH", frame[1:5])
                    return (int(width), int(height)) if width > 0 and height > 0 else None
                fh.seek(seg_len - 2, os.SEEK_CUR)
    except OSError:
        return None


def read_image_dimensions(path: Path, fmt: str, header: bytes) -> Optional[Tuple[int, int]]:
    """Safely extract (width, height) from image headers without external libraries."""
    if fmt == "PNG":
        return _parse_png_dimensions(header)
    if fmt == "GIF":
        return _parse_gif_dimensions(header)
    if fmt == "WebP":
        return _parse_webp_dimensions(header)
    if fmt == "JPEG":
        return _parse_jpeg_dimensions(path)
    return None


def format_file_size(size_bytes: int) -> str:
    value = max(0, int(size_bytes))
    if value >= 1024 * 1024:
        return f"{value / (1024 * 1024):.2f} MB"
    if value >= 1024:
        return f"{value / 1024:.1f} KB"
    return f"{value} B"


def _format_dimensions(width: Optional[int], height: Optional[int]) -> str:
    if width and height:
        return f"{width} × {height} px"
    return "—"


def _escape_md_cell(text: str) -> str:
    return text.replace("\\", "\\\\").replace("|", "\\|").replace("\r", " ").replace("\n", " ")


def encode_relative_image_url(filename: str) -> str:
    """Build a GitHub-safe relative URL for a sibling file in docs/screenshots/."""
    encoded = urllib.parse.quote(filename, safe="-_.~")
    return f"./{encoded}"


def scan_screenshots(
    directory: Path,
    *,
    extensions: Sequence[str] = SUPPORTED_EXTENSIONS,
) -> ScanResult:
    """Scan a directory and identify every valid image file regardless of filename."""
    if not directory.exists() or not directory.is_dir():
        return ScanResult(entries=[], skipped_invalid_images=[], skipped_non_images=[])

    allowed_exts = {ext.lower() if ext.startswith(".") else f".{ext.lower()}" for ext in extensions}
    candidates: List[Path] = []
    skipped_non_images: List[str] = []

    for child in directory.iterdir():
        # Skip directories, symlinks escaping folder, and hidden dotfiles
        if child.name.startswith(".") or not child.is_file() or child.is_symlink():
            continue
        ext = child.suffix.lower()
        if ext in allowed_exts:
            candidates.append(child)
        else:
            skipped_non_images.append(child.name)

    candidates.sort(key=lambda p: _natural_sort_key(p.name))

    valid_items: List[Tuple[Path, str, Optional[Tuple[int, int]], int]] = []
    skipped_invalid: List[str] = []

    for path in candidates:
        try:
            stat = path.stat()
            if stat.st_size <= 0:
                skipped_invalid.append(path.name)
                continue
            with path.open("rb") as fh:
                header = fh.read(64)
        except OSError:
            skipped_invalid.append(path.name)
            continue

        detected_fmt = detect_image_format(header)
        expected_fmt = _FORMAT_LABELS.get(path.suffix.lower())
        if detected_fmt is None:
            # File has an image extension but invalid binary signature
            skipped_invalid.append(path.name)
            continue

        # Trust actual binary signature if extension differs (e.g., JPEG saved as .png)
        fmt_name = detected_fmt or expected_fmt or "IMAGE"
        dims = read_image_dimensions(path, fmt_name, header)
        valid_items.append((path, fmt_name, dims, int(stat.st_size)))

    pad_width = max(2, len(str(len(valid_items))))
    entries: List[ScreenshotEntry] = []
    for idx, (path, fmt_name, dims, size_bytes) in enumerate(valid_items, start=1):
        num_str = f"{idx:0{pad_width}d}"
        label = f"Screenshot {num_str}"
        anchor = f"screenshot-{num_str}"
        entries.append(
            ScreenshotEntry(
                index=idx,
                label=label,
                anchor=anchor,
                filename=path.name,
                relative_url=encode_relative_image_url(path.name),
                format_name=fmt_name,
                width=dims[0] if dims else None,
                height=dims[1] if dims else None,
                size_bytes=size_bytes,
            )
        )

    skipped_invalid.sort(key=_natural_sort_key)
    skipped_non_images.sort(key=_natural_sort_key)
    return ScanResult(
        entries=entries,
        skipped_invalid_images=skipped_invalid,
        skipped_non_images=skipped_non_images,
    )


def render_gallery_markdown(
    scan: ScanResult,
    *,
    title: str = DEFAULT_TITLE,
    preview_width: int = DEFAULT_PREVIEW_WIDTH,
) -> str:
    """Render clean, GitHub-compatible Screenshot Preview Gallery Markdown."""
    total = len(scan.entries)
    ext_list = ", ".join(f"`{ext}`" for ext in SUPPORTED_EXTENSIONS)
    lines: List[str] = [
        f"# {title}",
        "",
        "Galeri dokumentasi visual aplikasi yang dibuat dan diperbarui **secara otomatis** berdasarkan seluruh file gambar valid di direktori ini (`docs/screenshots/`), tanpa pencocokan nama file maupun konfigurasi manual.",
        "",
        "> **Catatan Otomatisasi:** Halaman ini dikelola oleh [`generate_gallery.py`](./generate_gallery.py) dan workflow GitHub Actions [`update-screenshot-gallery.yml`](../../.github/workflows/update-screenshot-gallery.yml). Menambah, mengganti, menghapus, atau mengganti nama file gambar akan otomatis memperbarui daftar galeri ini.",
        "",
        "## Ringkasan",
        "",
        f"- **Total screenshot terdeteksi:** **{total}** gambar",
        f"- **Format yang didukung:** {ext_list}",
        "- **Validasi deteksi:** ekstensi file dan tanda tangan biner (*magic bytes*)",
        "- **Referensi jalur:** *relative path* URL-encoded (`./...`) kompatibel dengan GitHub Markdown Preview",
        "",
        "---",
        "",
        "## Indeks Screenshot",
        "",
    ]

    if not scan.entries:
        lines.extend(
            [
                "_Belum ada file gambar valid di direktori `docs/screenshots/` saat ini._",
                "",
                "Tambahkan file gambar aplikasi (`.png`, `.jpg`, `.jpeg`, `.webp`, atau `.gif`) langsung ke folder `docs/screenshots/`, lalu jalankan:",
                "",
                "```bash",
                "python3 docs/screenshots/generate_gallery.py",
                "```",
                "",
                "Atau push gambar ke branch `main` agar GitHub Actions memperbarui galeri ini secara otomatis.",
                "",
                "---",
                "",
            ]
        )
        return "\n".join(lines)

    lines.extend(
        [
            "| No. | Screenshot | Format | Dimensi | Ukuran | File |",
            "| :---: | :--- | :---: | :---: | :---: | :--- |",
        ]
    )

    for entry in scan.entries:
        dims_str = _format_dimensions(entry.width, entry.height)
        size_str = format_file_size(entry.size_bytes)
        safe_filename = _escape_md_cell(entry.filename)
        lines.append(
            f"| {entry.index:02d} | [{entry.label}](#{entry.anchor}) | {entry.format_name} | "
            f"{dims_str} | {size_str} | [`{safe_filename}`]({entry.relative_url}) |"
        )

    lines.extend(
        [
            "",
            "---",
            "",
            "## Galeri Preview",
            "",
            "> Klik gambar mana pun untuk membuka tampilan resolusi penuh.",
            "",
        ]
    )

    for idx, entry in enumerate(scan.entries):
        dims_str = _format_dimensions(entry.width, entry.height)
        size_str = format_file_size(entry.size_bytes)
        alt_text = html.escape(f"{entry.label} — {entry.filename}", quote=True)
        src_attr = html.escape(entry.relative_url, quote=True)
        safe_filename = _escape_md_cell(entry.filename)

        lines.extend(
            [
                f"### {entry.label}",
                "",
                f"<p align=\"center\">",
                f"  <a href=\"{src_attr}\">",
                f"    <img src=\"{src_attr}\" alt=\"{alt_text}\" width=\"{preview_width}\" />",
                f"  </a>",
                f"</p>",
                "",
                f"<p align=\"center\"><sub><strong>{entry.label}</strong> · {entry.format_name} · {dims_str} · {size_str} · <code>{html.escape(entry.filename)}</code></sub></p>",
                "",
                "<p align=\"right\"><sub><a href=\"#indeks-screenshot\">↑ Kembali ke Indeks</a></sub></p>",
                "",
            ]
        )
        if idx < total - 1:
            lines.extend(["---", ""])

    if scan.skipped_invalid_images:
        skipped_list = ", ".join(f"`{_escape_md_cell(name)}`" for name in scan.skipped_invalid_images)
        lines.extend(
            [
                "---",
                "",
                "### File Dilewati (Bukan Gambar Valid)",
                "",
                f"File berikut memiliki ekstensi gambar tetapi tidak lolos pemeriksaan tanda tangan biner atau berukuran 0 byte: {skipped_list}.",
                "",
            ]
        )

    return "\n".join(lines)


def write_text_atomic(output_path: Path, content: str) -> None:
    output_path.parent.mkdir(parents=True, exist_ok=True)
    fd, tmp_name = tempfile.mkstemp(prefix=".gallery_", suffix=".tmp", dir=str(output_path.parent))
    try:
        with os.fdopen(fd, "w", encoding="utf-8", newline="\n") as fh:
            fh.write(content)
        os.replace(tmp_name, output_path)
    except BaseException:
        if os.path.exists(tmp_name):
            try:
                os.unlink(tmp_name)
            except OSError:
                pass
        raise


def main(argv: Optional[Sequence[str]] = None) -> int:
    default_dir = Path(__file__).resolve().parent
    parser = argparse.ArgumentParser(
        description="Scan screenshots directory and generate GitHub-compatible Markdown gallery."
    )
    parser.add_argument(
        "--dir",
        type=Path,
        default=default_dir,
        help="Target screenshots directory (default: directory containing this script).",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=None,
        help=f"Output Markdown file path (default: <dir>/{DEFAULT_OUTPUT_NAME}).",
    )
    parser.add_argument(
        "--width",
        type=int,
        default=DEFAULT_PREVIEW_WIDTH,
        help=f"Preview image display width in pixels (default: {DEFAULT_PREVIEW_WIDTH}).",
    )
    parser.add_argument(
        "--title",
        type=str,
        default=DEFAULT_TITLE,
        help="Main heading title for the generated Markdown document.",
    )
    parser.add_argument(
        "--check",
        action="store_true",
        help="Verify that existing output matches current scan without modifying files.",
    )
    args = parser.parse_args(argv)

    target_dir: Path = args.dir.resolve()
    output_path: Path = args.output.resolve() if args.output else (target_dir / DEFAULT_OUTPUT_NAME)

    if args.width < 64 or args.width > 1600:
        print("ERROR: --width must be between 64 and 1600 pixels.", file=sys.stderr)
        return 2

    scan = scan_screenshots(target_dir)
    rendered = render_gallery_markdown(scan, title=args.title, preview_width=args.width)

    if args.check:
        if not output_path.is_file():
            print(f"OUT_OF_DATE: {output_path} does not exist.", file=sys.stderr)
            return 1
        existing = output_path.read_text(encoding="utf-8")
        if existing != rendered:
            print(f"OUT_OF_DATE: {output_path} differs from current directory scan.", file=sys.stderr)
            return 1
        print(
            f"UP_TO_DATE: {output_path} matches scan "
            f"(detected={len(scan.entries)}, skipped_invalid={len(scan.skipped_invalid_images)})."
        )
        return 0

    write_text_atomic(output_path, rendered)
    print(
        f"Generated {output_path}: detected={len(scan.entries)}, "
        f"skipped_invalid={len(scan.skipped_invalid_images)}, "
        f"skipped_non_images={len(scan.skipped_non_images)}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
