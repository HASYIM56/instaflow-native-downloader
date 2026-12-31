#!/usr/bin/env python3
"""Pure-Python APK/AAB size breakdown & per-ABI diagnostic reporter.

Prints exact compressed and uncompressed sizes by top-level category
(`lib/`, `classes*.dex`, `assets/`, `res/`, `resources.arsc`, `META-INF/`, `other`),
breaks down `lib/<abi>/` with the largest `.so` entries and 16 KB ELF alignment,
and estimates single-ABI APK sizes without needing external SDK tools.
"""

from __future__ import annotations

import argparse
import os
import struct
import sys
import zipfile
from collections import defaultdict
from dataclasses import dataclass

PAGE_16K = 16384
PT_LOAD = 1


@dataclass
class EntryStats:
    compressed: int = 0
    uncompressed: int = 0
    count: int = 0

    def add(self, comp: int, uncomp: int) -> None:
        self.compressed += comp
        self.uncompressed += uncomp
        self.count += 1


def fmt_mb(num_bytes: int) -> str:
    return f"{num_bytes / (1024 * 1024):.2f} MB"


def categorize(name: str) -> str:
    if name.startswith("lib/"):
        return "lib/"
    if name.startswith("assets/"):
        return "assets/"
    if name.startswith("res/"):
        return "res/"
    if name.startswith("META-INF/"):
        return "META-INF/"
    if name.startswith("classes") and name.endswith(".dex"):
        return "classes*.dex"
    if name == "resources.arsc":
        return "resources.arsc"
    return "other"


def check_elf_16k_aligned(zf: zipfile.ZipFile, name: str) -> str:
    if not name.startswith(("lib/arm64-v8a/", "lib/x86_64/")):
        return "n/a"
    data = zf.read(name)
    if len(data) < 64 or data[:4] != b"\x7fELF" or data[4] != 2:
        return "n/a"
    endian = "<" if data[5] == 1 else ">"
    e_phoff = struct.unpack_from(endian + "Q", data, 32)[0]
    e_phentsize, e_phnum = struct.unpack_from(endian + "HH", data, 54)
    min_align = None
    for i in range(e_phnum):
        off = e_phoff + i * e_phentsize
        if off + 56 > len(data):
            break
        p_type = struct.unpack_from(endian + "I", data, off)[0]
        if p_type != PT_LOAD:
            continue
        p_align = struct.unpack_from(endian + "Q", data, off + 48)[0]
        min_align = p_align if min_align is None else min(min_align, p_align)
    if min_align is None:
        return "unknown"
    return "OK (16K+)" if min_align >= PAGE_16K else f"WARN ({min_align})"


def analyze_archive(path: str, top_n: int = 12) -> dict:
    file_size = os.path.getsize(path)
    categories: dict[str, EntryStats] = defaultdict(EntryStats)
    abis: dict[str, EntryStats] = defaultdict(EntryStats)
    abi_entries: dict[str, list[tuple[str, int, int, str]]] = defaultdict(list)
    non_lib_compressed = 0
    non_lib_uncompressed = 0

    with zipfile.ZipFile(path, "r") as zf:
        for info in zf.infolist():
            if info.is_dir():
                continue
            cat = categorize(info.filename)
            categories[cat].add(info.compress_size, info.file_size)
            if info.filename.startswith("lib/"):
                parts = info.filename.split("/", 2)
                if len(parts) >= 3:
                    abi = parts[1]
                    abis[abi].add(info.compress_size, info.file_size)
                    align = check_elf_16k_aligned(zf, info.filename) if info.filename.endswith(".so") else "n/a"
                    abi_entries[abi].append((parts[2], info.compress_size, info.file_size, align))
            else:
                non_lib_compressed += info.compress_size
                non_lib_uncompressed += info.file_size

    return {
        "path": path,
        "file_size": file_size,
        "categories": categories,
        "abis": abis,
        "abi_entries": {
            abi: sorted(items, key=lambda x: x[1], reverse=True)[:top_n]
            for abi, items in abi_entries.items()
        },
        "non_lib_compressed": non_lib_compressed,
        "non_lib_uncompressed": non_lib_uncompressed,
    }


def render_report(report: dict, markdown: bool = False) -> str:
    total_file = report["file_size"]
    cats: dict[str, EntryStats] = report["categories"]
    abis: dict[str, EntryStats] = report["abis"]
    lines: list[str] = []

    if markdown:
        lines.append(f"#### APK Size Breakdown: `{os.path.basename(report['path'])}` ({fmt_mb(total_file)})")
        lines.append("")
        lines.append("| Category | Files | Compressed (APK) | Uncompressed | Share |")
        lines.append("|---|---:|---:|---:|---:|")
        for cat, st in sorted(cats.items(), key=lambda kv: kv[1].compressed, reverse=True):
            pct = (st.compressed / total_file * 100.0) if total_file else 0.0
            lines.append(f"| `{cat}` | {st.count} | {fmt_mb(st.compressed)} | {fmt_mb(st.uncompressed)} | {pct:.1f}% |")
        if abis:
            lines.append("")
            lines.append("| ABI | `.so` Files | Lib Compressed | Lib Uncompressed | Est. Single-ABI APK |")
            lines.append("|---|---:|---:|---:|---:|")
            for abi in sorted(abis):
                st = abis[abi]
                est = report["non_lib_compressed"] + st.compressed
                lines.append(f"| `{abi}` | {st.count} | {fmt_mb(st.compressed)} | {fmt_mb(st.uncompressed)} | ~{fmt_mb(est)} |")
    else:
        lines.append(f"[APK Size] {report['path']} — {fmt_mb(total_file)} ({total_file:,} bytes)")
        lines.append("")
        lines.append("Category Breakdown:")
        for cat, st in sorted(cats.items(), key=lambda kv: kv[1].compressed, reverse=True):
            pct = (st.compressed / total_file * 100.0) if total_file else 0.0
            lines.append(f"  {cat:16s} {st.count:5d} files  comp={fmt_mb(st.compressed):>9s}  uncomp={fmt_mb(st.uncompressed):>9s}  ({pct:5.1f}%)")
        if abis:
            lines.append("")
            lines.append("Per-ABI Native Libraries & Estimated Single-ABI APK Size:")
            for abi in sorted(abis):
                st = abis[abi]
                est = report["non_lib_compressed"] + st.compressed
                lines.append(f"  {abi:14s} {st.count:4d} files  comp={fmt_mb(st.compressed):>9s}  uncomp={fmt_mb(st.uncompressed):>9s}  est_single_apk=~{fmt_mb(est)}")
                for name, comp, uncomp, align in report["abi_entries"].get(abi, [])[:6]:
                    lines.append(f"      - {name:42s} comp={fmt_mb(comp):>8s}  uncomp={fmt_mb(uncomp):>8s}  align={align}")

    return "\n".join(lines) + "\n"


def render_comparison(target: dict, baseline: dict, markdown: bool = False) -> str:
    t_size = target["file_size"]
    b_size = baseline["file_size"]
    delta = t_size - b_size
    pct = (delta / b_size * 100.0) if b_size else 0.0
    sign = "+" if delta > 0 else ""
    if markdown:
        return (
            f"\n| Comparison vs `{os.path.basename(baseline['path'])}` | Baseline | Current | Delta |\n"
            f"|---|---:|---:|---:|\n"
            f"| File size | {fmt_mb(b_size)} | {fmt_mb(t_size)} | {sign}{fmt_mb(delta)} ({sign}{pct:.1f}%) |\n"
        )
    return (
        f"\nComparison vs {baseline['path']}:\n"
        f"  baseline={fmt_mb(b_size)}  current={fmt_mb(t_size)}  delta={sign}{fmt_mb(delta)} ({sign}{pct:.1f}%)\n"
    )


def main() -> int:
    parser = argparse.ArgumentParser(description="Analyze Android APK/AAB size breakdown by category and ABI.")
    parser.add_argument("archive", help="Path to APK or AAB file")
    parser.add_argument("--markdown", action="store_true", help="Emit Markdown tables suitable for GITHUB_STEP_SUMMARY")
    parser.add_argument("--top", type=int, default=12, help="Max native libraries listed per ABI (default: 12)")
    parser.add_argument("--compare", default=None, help="Optional baseline APK/AAB path for size delta comparison")
    args = parser.parse_args()

    if not os.path.isfile(args.archive):
        print(f"[ERROR] File not found: {args.archive}", file=sys.stderr)
        return 1

    report = analyze_archive(args.archive, top_n=args.top)
    sys.stdout.write(render_report(report, markdown=args.markdown))
    if args.compare:
        if not os.path.isfile(args.compare):
            print(f"[ERROR] Baseline file not found: {args.compare}", file=sys.stderr)
            return 1
        baseline = analyze_archive(args.compare, top_n=args.top)
        sys.stdout.write(render_comparison(report, baseline, markdown=args.markdown))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
