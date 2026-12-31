#!/usr/bin/env python3
"""Fetch cumulative GitHub Releases debug.apk downloads and render a static SVG badge.

Uses only the Python standard library so GitHub Actions requires zero extra packages.
Strictly preserves the visual identity of badge-reference.html.
"""

from __future__ import annotations

import argparse
import html
import json
import os
import random
import re
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Any, Callable, Dict, List, Optional, Tuple

DEFAULT_REPO = "HASYIM56/instaflow-native-downloader"
DEFAULT_ASSET_NAME = "debug.apk"
DEFAULT_OUTPUT_PATH = ".github/badges/total-downloads.svg"
DEFAULT_LABEL = "Total App Downloads"
DEFAULT_API_BASE = "https://api.github.com"
DEFAULT_PER_PAGE = 100
DEFAULT_MAX_PAGES = 50
DEFAULT_MAX_RETRIES = 3
DEFAULT_TIMEOUT_SEC = 20
DEFAULT_MAX_RATE_LIMIT_WAIT_SEC = 60.0

_REPO_RE = re.compile(r"^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
_LINK_NEXT_RE = re.compile(r'<([^>]+)>;\s*rel="next"', re.IGNORECASE)
_TOKEN_LEAK_RE = re.compile(r"(?i)\b(gh[pousr]_[A-Za-z0-9_]{12,}|github_pat_[A-Za-z0-9_]{16,}|Bearer\s+[A-Za-z0-9._\-+/=]+)")


class BadgeUpdateError(RuntimeError):
    """Raised when GitHub Releases API fetching or validation fails."""


@dataclass(frozen=True)
class DownloadAggregation:
    repository: str
    asset_name: str
    total_downloads: int
    matched_assets: int
    scanned_releases: int
    skipped_drafts: int
    duplicate_releases_skipped: int
    duplicate_assets_skipped: int
    fetched_at: str


def _redact_secrets(text: str) -> str:
    return _TOKEN_LEAK_RE.sub("[REDACTED]", text or "")


def validate_repository(repository: str) -> str:
    repo = (repository or "").strip()
    if not _REPO_RE.match(repo):
        raise BadgeUpdateError(f"Invalid GitHub repository format: '{repo}'. Expected 'owner/repo'.")
    return repo


def parse_next_link(link_header: Optional[str]) -> Optional[str]:
    if not link_header:
        return None
    match = _LINK_NEXT_RE.search(link_header)
    if not match:
        return None
    candidate = match.group(1).strip()
    parsed = urllib.parse.urlparse(candidate)
    if parsed.scheme.lower() != "https" or not parsed.netloc:
        return None
    return candidate


def _compute_retry_delay(
    attempt: int,
    headers: Optional[Any] = None,
    status_code: Optional[int] = None,
    max_wait_sec: float = DEFAULT_MAX_RATE_LIMIT_WAIT_SEC,
) -> float:
    now = time.time()
    if headers is not None:
        retry_after = headers.get("Retry-After")
        if retry_after:
            try:
                delay = float(retry_after)
                if delay >= 0:
                    return min(max_wait_sec, max(0.5, delay))
            except ValueError:
                pass
        if status_code == 403 and str(headers.get("X-RateLimit-Remaining", "")).strip() == "0":
            reset_raw = headers.get("X-RateLimit-Reset")
            if reset_raw:
                try:
                    reset_ts = float(reset_raw)
                    wait_sec = reset_ts - now + 1.0
                    if wait_sec > 0:
                        return min(max_wait_sec, wait_sec)
                except ValueError:
                    pass
    base = 1.5 * (2.0 ** max(0, attempt - 1))
    jitter = random.uniform(0.0, 0.4 * base)
    return min(max_wait_sec, base + jitter)


def fetch_json_page(
    url: str,
    *,
    token: Optional[str] = None,
    timeout_sec: int = DEFAULT_TIMEOUT_SEC,
    max_retries: int = DEFAULT_MAX_RETRIES,
    opener: Optional[Callable[..., Any]] = None,
    sleeper: Callable[[float], None] = time.sleep,
) -> Tuple[Any, Dict[str, str]]:
    """Fetch a single JSON page from GitHub API with retry and rate-limit handling."""
    parsed = urllib.parse.urlparse(url)
    if parsed.scheme.lower() != "https":
        raise BadgeUpdateError("Refusing non-HTTPS GitHub API URL.")

    req_headers = {
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "instaflow-download-badge-bot/1.0",
    }
    clean_token = (token or "").strip()
    if clean_token:
        req_headers["Authorization"] = f"Bearer {clean_token}"

    request = urllib.request.Request(url, headers=req_headers, method="GET")
    open_fn = opener or urllib.request.urlopen

    last_err: Optional[str] = None
    for attempt in range(1, max_retries + 2):
        try:
            with open_fn(request, timeout=timeout_sec) as resp:
                status = getattr(resp, "status", 200)
                resp_headers = {str(k): str(v) for k, v in dict(getattr(resp, "headers", {}) or {}).items()}
                raw_body = resp.read().decode("utf-8", errors="strict")
                if status >= 400:
                    raise urllib.error.HTTPError(url, status, f"HTTP {status}", resp_headers, None)
                try:
                    data = json.loads(raw_body)
                except json.JSONDecodeError as exc:
                    raise BadgeUpdateError(f"Invalid JSON from GitHub Releases API: {exc}") from exc
                return data, resp_headers
        except urllib.error.HTTPError as exc:
            status_code = exc.code
            err_headers = exc.headers
            remaining = str(err_headers.get("X-RateLimit-Remaining", "")).strip() if err_headers else ""
            is_rate_limited = status_code == 429 or (status_code == 403 and remaining == "0")
            is_transient = status_code in (500, 502, 503, 504)
            last_err = f"GitHub API returned HTTP {status_code} ({_redact_secrets(str(exc.reason))})."
            if (is_rate_limited or is_transient) and attempt <= max_retries:
                delay = _compute_retry_delay(attempt, headers=err_headers, status_code=status_code)
                sleeper(delay)
                continue
            raise BadgeUpdateError(last_err) from exc
        except (urllib.error.URLError, TimeoutError, OSError) as exc:
            last_err = f"Network error while contacting GitHub API: {_redact_secrets(str(exc))}"
            if attempt <= max_retries:
                delay = _compute_retry_delay(attempt)
                sleeper(delay)
                continue
            raise BadgeUpdateError(last_err) from exc

    raise BadgeUpdateError(last_err or "Failed to fetch GitHub Releases API.")


def aggregate_release_downloads(
    releases: List[Any],
    *,
    repository: str,
    asset_name: str = DEFAULT_ASSET_NAME,
    include_prereleases: bool = True,
) -> DownloadAggregation:
    """Aggregate download_count for matching release assets with strict dedup & validation."""
    if not isinstance(releases, list):
        raise BadgeUpdateError("Expected GitHub Releases response payload to be a JSON array.")

    raw_filter = (asset_name or DEFAULT_ASSET_NAME).strip()
    target_names = {part.strip().lower() for part in raw_filter.split(",") if part.strip()}
    if not target_names:
        raise BadgeUpdateError("Asset name filter must not be empty.")

    seen_release_ids: set[int] = set()
    seen_asset_ids: set[int] = set()
    total_downloads = 0
    matched_assets = 0
    scanned_releases = 0
    skipped_drafts = 0
    dup_releases = 0
    dup_assets = 0

    for release in releases:
        if not isinstance(release, dict):
            raise BadgeUpdateError("Malformed release entry in GitHub API response.")

        release_id = release.get("id")
        if isinstance(release_id, int) and not isinstance(release_id, bool):
            if release_id in seen_release_ids:
                dup_releases += 1
                continue
            seen_release_ids.add(release_id)

        if release.get("draft") is True:
            skipped_drafts += 1
            continue

        if not include_prereleases and release.get("prerelease") is True:
            continue

        scanned_releases += 1
        assets = release.get("assets")
        if assets is None:
            continue
        if not isinstance(assets, list):
            raise BadgeUpdateError(f"Malformed assets array in release {release.get('tag_name', release_id)}.")

        for asset in assets:
            if not isinstance(asset, dict):
                raise BadgeUpdateError("Malformed asset entry in GitHub API response.")

            name = str(asset.get("name") or "").strip().lower()
            if name not in target_names:
                continue

            asset_id = asset.get("id")
            if isinstance(asset_id, int) and not isinstance(asset_id, bool):
                if asset_id in seen_asset_ids:
                    dup_assets += 1
                    continue
                seen_asset_ids.add(asset_id)

            raw_count = asset.get("download_count")
            if isinstance(raw_count, bool) or not isinstance(raw_count, int) or raw_count < 0:
                raise BadgeUpdateError(
                    f"Invalid download_count '{raw_count}' for asset '{asset.get('name')}' "
                    f"in release '{release.get('tag_name', release_id)}'."
                )

            total_downloads += raw_count
            matched_assets += 1

    return DownloadAggregation(
        repository=repository,
        asset_name=asset_name,
        total_downloads=total_downloads,
        matched_assets=matched_assets,
        scanned_releases=scanned_releases,
        skipped_drafts=skipped_drafts,
        duplicate_releases_skipped=dup_releases,
        duplicate_assets_skipped=dup_assets,
        fetched_at=datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"),
    )


def fetch_all_releases(
    repository: str,
    *,
    token: Optional[str] = None,
    api_base: str = DEFAULT_API_BASE,
    per_page: int = DEFAULT_PER_PAGE,
    max_pages: int = DEFAULT_MAX_PAGES,
    timeout_sec: int = DEFAULT_TIMEOUT_SEC,
    max_retries: int = DEFAULT_MAX_RETRIES,
    opener: Optional[Callable[..., Any]] = None,
    sleeper: Callable[[float], None] = time.sleep,
) -> List[Dict[str, Any]]:
    """Fetch every release page from GitHub Releases API using Link header + page fallback."""
    repo = validate_repository(repository)
    base = api_base.rstrip("/")
    expected_host = urllib.parse.urlparse(base).netloc.lower()
    next_url: Optional[str] = f"{base}/repos/{repo}/releases?per_page={per_page}&page=1"
    visited_urls: set[str] = set()
    all_releases: List[Dict[str, Any]] = []
    pages_fetched = 0

    while next_url:
        if pages_fetched >= max_pages:
            raise BadgeUpdateError(f"Pagination exceeded safety limit ({max_pages} pages).")
        if next_url in visited_urls:
            break
        if urllib.parse.urlparse(next_url).netloc.lower() != expected_host:
            raise BadgeUpdateError("Blocked unexpected pagination host outside GitHub API.")

        visited_urls.add(next_url)
        page_data, headers = fetch_json_page(
            next_url,
            token=token,
            timeout_sec=timeout_sec,
            max_retries=max_retries,
            opener=opener,
            sleeper=sleeper,
        )
        if not isinstance(page_data, list):
            raise BadgeUpdateError("GitHub Releases API page response is not a JSON array.")

        all_releases.extend(page_data)
        pages_fetched += 1

        link_header = headers.get("Link") or headers.get("link")
        parsed_next = parse_next_link(link_header)
        if parsed_next:
            next_url = parsed_next
        elif len(page_data) == per_page:
            next_url = f"{base}/repos/{repo}/releases?per_page={per_page}&page={pages_fetched + 1}"
        else:
            next_url = None

    return all_releases


def format_download_count(count: int, mode: str = "compact") -> str:
    """Format download counts matching the reference badge style (e.g. '12.8K+')."""
    value = max(0, int(count))
    if mode == "exact":
        return f"{value:,}"

    if value >= 1_000_000_000:
        scaled = value / 1_000_000_000.0
        txt = f"{scaled:.1f}".rstrip("0").rstrip(".")
        return f"{txt}B+"
    if value >= 1_000_000:
        scaled = value / 1_000_000.0
        txt = f"{scaled:.1f}".rstrip("0").rstrip(".")
        return f"{txt}M+"
    if value >= 1_000:
        scaled = value / 1_000.0
        txt = f"{scaled:.1f}".rstrip("0").rstrip(".")
        return f"{txt}K+"
    return str(value)


def _estimate_text_width(text: str, font_size: float, letter_spacing: float = 0.0, bold: bool = False) -> float:
    """Conservative pixel width estimator for Arial/sans-serif across SVG renderers."""
    width = 0.0
    scale = 1.04 if bold else 1.0
    for ch in text:
        if ch in "ilIj.,:;|!":
            advance = 0.29
        elif ch in "ftJr":
            advance = 0.36
        elif ch in "mwMW@":
            advance = 0.86
        elif ch == " ":
            advance = 0.30
        elif ch.isdigit():
            advance = 0.58
        elif ch.isupper():
            advance = 0.69
        else:
            advance = 0.54
        width += advance * font_size * scale + letter_spacing
    return max(0.0, width - letter_spacing if text else 0.0)


def render_download_badge_svg(
    total_downloads: int,
    *,
    label: str = DEFAULT_LABEL,
    display_mode: str = "compact",
    asset_name: str = DEFAULT_ASSET_NAME,
    matched_assets: int = 0,
    scanned_releases: int = 0,
    updated_at: Optional[str] = None,
) -> str:
    """Render static SVG badge matching design reference specification precisely.

    Reference CSS spec:
    - Pill container: padding 12px 19px 12px 13px, gap 13px, bg #151515, border 1px #292929, radius 50px,
      box-shadow 0 5px 25px rgba(0,0,0,.35)
    - Icon circle: 42x42, bg #252525, border 1px #383838, radius 50%
    - Download icon: 22x22 viewBox 0 0 24 24, stroke #fff, stroke-width 2, round cap/join
      paths: M12 3v12 / m7 10 5 5 5-5 / M5 17v3h14v-3
    - Count: Arial 16px bold, letter-spacing -0.3px, #ffffff, gap 6px to status dot
    - Status dot: 7x7 circle (#35d77b), glow 0 0 8px rgba(53,215,123,.5)
    - Label: Arial 11px medium, letter-spacing 0.2px, #999999, gap 4px below count
    """
    safe_total = max(0, int(total_downloads))
    display_count = format_download_count(safe_total, mode=display_mode)
    clean_label = (label or DEFAULT_LABEL).strip() or DEFAULT_LABEL

    # Exact CSS box model geometry
    pad_left_outer = 13.0
    pad_right_outer = 19.0
    pad_top_outer = 12.0
    pad_bottom_outer = 12.0
    icon_box_size = 42.0
    gap_icon_content = 13.0
    gap_count_dot = 6.0
    dot_diameter = 7.0
    dot_radius = dot_diameter / 2.0

    count_width = _estimate_text_width(display_count, font_size=16.0, letter_spacing=-0.3, bold=True)
    label_width = _estimate_text_width(clean_label, font_size=11.0, letter_spacing=0.2, bold=False)
    count_row_width = count_width + gap_count_dot + dot_diameter
    content_width = max(count_row_width, label_width)

    badge_w = int(round(pad_left_outer + icon_box_size + gap_icon_content + content_width + pad_right_outer))
    badge_h = int(round(pad_top_outer + icon_box_size + pad_bottom_outer))  # 66px
    badge_rx = badge_h / 2.0  # Full pill radius (33px)

    # Compact outer canvas padding so shadow renders cleanly without clipping
    canvas_pad_x = 10
    canvas_pad_top = 6
    canvas_pad_bottom = 12
    svg_w = badge_w + canvas_pad_x * 2
    svg_h = badge_h + canvas_pad_top + canvas_pad_bottom

    pill_x = float(canvas_pad_x)
    pill_y = float(canvas_pad_top)

    icon_cx = pill_x + pad_left_outer + icon_box_size / 2.0
    icon_cy = pill_y + pad_top_outer + icon_box_size / 2.0
    icon_draw_size = 22.0
    icon_scale = icon_draw_size / 24.0
    icon_tx = icon_cx - icon_draw_size / 2.0
    icon_ty = icon_cy - icon_draw_size / 2.0

    text_x = pill_x + pad_left_outer + icon_box_size + gap_icon_content
    count_y = pill_y + 30.5
    label_y = pill_y + 47.0
    dot_cx = text_x + count_width + gap_count_dot + dot_radius
    dot_cy = pill_y + 25.0

    aria_text = f"{clean_label}: {display_count} ({safe_total:,} cumulative {asset_name} downloads)"
    esc_aria = html.escape(aria_text, quote=True)
    esc_count = html.escape(display_count)
    esc_label = html.escape(clean_label)
    esc_asset = html.escape(asset_name)
    esc_updated = html.escape(updated_at or datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"))

    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{svg_w}" height="{svg_h}" '
        f'viewBox="0 0 {svg_w} {svg_h}" role="img" aria-label="{esc_aria}">\n'
        f'  <title>{esc_aria}</title>\n'
        f'  <desc>total={safe_total}; asset={esc_asset}; matched_assets={matched_assets}; '
        f'releases={scanned_releases}; updated_at={esc_updated}</desc>\n'
        f'  <defs>\n'
        f'    <filter id="badge-shadow" x="-20%" y="-25%" width="140%" height="180%">\n'
        f'      <feDropShadow dx="0" dy="5" stdDeviation="6" flood-color="#000000" flood-opacity="0.35"/>\n'
        f'    </filter>\n'
        f'    <filter id="dot-glow" x="-150%" y="-150%" width="400%" height="400%">\n'
        f'      <feDropShadow dx="0" dy="0" stdDeviation="3.2" flood-color="#35d77b" flood-opacity="0.55"/>\n'
        f'    </filter>\n'
        f'  </defs>\n'
        f'  <g filter="url(#badge-shadow)">\n'
        f'    <rect x="{pill_x:.1f}" y="{pill_y:.1f}" width="{badge_w}" height="{badge_h}" '
        f'rx="{badge_rx:.1f}" ry="{badge_rx:.1f}" fill="#151515" stroke="#292929" stroke-width="1"/>\n'
        f'  </g>\n'
        f'  <circle cx="{icon_cx:.1f}" cy="{icon_cy:.1f}" r="20.5" fill="#252525" stroke="#383838" stroke-width="1"/>\n'
        f'  <g transform="translate({icon_tx:.2f} {icon_ty:.2f}) scale({icon_scale:.5f})" '
        f'fill="none" stroke="#ffffff" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">\n'
        f'    <path d="M12 3v12"/>\n'
        f'    <path d="m7 10 5 5 5-5"/>\n'
        f'    <path d="M5 17v3h14v-3"/>\n'
        f'  </g>\n'
        f'  <g font-family="Arial,Helvetica,sans-serif" text-rendering="geometricPrecision">\n'
        f'    <text x="{text_x:.1f}" y="{count_y:.1f}" fill="#ffffff" font-size="16" font-weight="700" '
        f'letter-spacing="-0.3">{esc_count}</text>\n'
        f'    <circle cx="{dot_cx:.1f}" cy="{dot_cy:.1f}" r="{dot_radius:.1f}" fill="#35d77b" '
        f'filter="url(#dot-glow)"/>\n'
        f'    <text x="{text_x:.1f}" y="{label_y:.1f}" fill="#999999" font-size="11" font-weight="500" '
        f'letter-spacing="0.2">{esc_label}</text>\n'
        f'  </g>\n'
        f'</svg>\n'
    )


def write_svg_atomic(output_path: str, content: str) -> None:
    """Write SVG content atomically to avoid partial/corrupted badge files."""
    target_dir = os.path.dirname(os.path.abspath(output_path))
    os.makedirs(target_dir, exist_ok=True)
    fd, tmp_path = tempfile.mkstemp(prefix=".badge_", suffix=".tmp", dir=target_dir)
    try:
        with os.fdopen(fd, "w", encoding="utf-8", newline="\n") as fh:
            fh.write(content)
        os.replace(tmp_path, output_path)
    except BaseException:
        if os.path.exists(tmp_path):
            try:
                os.unlink(tmp_path)
            except OSError:
                pass
        raise


def is_valid_existing_svg(path: str) -> bool:
    if not path or not os.path.isfile(path) or os.path.getsize(path) <= 0:
        return False
    try:
        with open(path, "r", encoding="utf-8") as fh:
            content = fh.read()
        return "<svg" in content and "</svg>" in content
    except OSError:
        return False


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Update cumulative debug.apk download counter SVG badge.")
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY", DEFAULT_REPO))
    parser.add_argument("--asset", default=DEFAULT_ASSET_NAME)
    parser.add_argument("--output", default=DEFAULT_OUTPUT_PATH)
    parser.add_argument("--label", default=DEFAULT_LABEL)
    parser.add_argument("--format", choices=("compact", "exact"), default="compact")
    parser.add_argument("--api-base", default=DEFAULT_API_BASE)
    parser.add_argument("--fallback-keep-existing", action="store_true")
    parser.add_argument("--seed-count", type=int, default=None, help="Render SVG from an explicit count without API call.")
    args = parser.parse_args(argv)

    if args.seed_count is not None:
        svg = render_download_badge_svg(
            args.seed_count,
            label=args.label,
            display_mode=args.format,
            asset_name=args.asset,
        )
        write_svg_atomic(args.output, svg)
        print(f"Rendered badge at {args.output} with seed count={args.seed_count}")
        return 0

    token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN") or ""
    try:
        releases = fetch_all_releases(
            args.repo,
            token=token,
            api_base=args.api_base,
        )
        agg = aggregate_release_downloads(
            releases,
            repository=args.repo,
            asset_name=args.asset,
        )
        svg = render_download_badge_svg(
            agg.total_downloads,
            label=args.label,
            display_mode=args.format,
            asset_name=agg.asset_name,
            matched_assets=agg.matched_assets,
            scanned_releases=agg.scanned_releases,
            updated_at=agg.fetched_at,
        )
        write_svg_atomic(args.output, svg)
        print(
            f"Updated {args.output}: total_downloads={agg.total_downloads} "
            f"(formatted={format_download_count(agg.total_downloads, args.format)}), "
            f"matched_assets={agg.matched_assets}, scanned_releases={agg.scanned_releases}, "
            f"skipped_drafts={agg.skipped_drafts}, dup_releases={agg.duplicate_releases_skipped}, "
            f"dup_assets={agg.duplicate_assets_skipped}"
        )
        return 0
    except BadgeUpdateError as exc:
        safe_msg = _redact_secrets(str(exc))
        if args.fallback_keep_existing and is_valid_existing_svg(args.output):
            print(f"::warning::Badge update skipped; keeping last valid SVG ({safe_msg})", file=sys.stderr)
            return 0
        print(f"ERROR: Failed to update download badge: {safe_msg}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
