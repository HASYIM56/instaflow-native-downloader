#!/usr/bin/env python3
"""Isolated JSON CLI bridge invoking hasyim56_instaloader via the official Instaloader Python API."""

from __future__ import annotations

import json
import os
import sys
from typing import Any, Dict

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.abspath(os.path.join(SCRIPT_DIR, ".."))
PYTHON_MODULE_ROOT = os.path.join(REPO_ROOT, "android-app", "app", "src", "main", "python")
if PYTHON_MODULE_ROOT not in sys.path:
    sys.path.insert(0, PYTHON_MODULE_ROOT)

from hasyim56_instaloader import (  # noqa: E402
    download_images_hasyim56,
    get_instaloader_info_hasyim56,
    initialize_instaloader_hasyim56,
    inspect_images_hasyim56,
    validate_instaloader_env_hasyim56,
)


def _emit_line(obj: Dict[str, Any]) -> None:
    sys.stdout.write(json.dumps(obj, ensure_ascii=False) + "\n")
    sys.stdout.flush()


def main() -> int:
    try:
        raw = sys.stdin.read()
        req = json.loads(raw) if raw.strip() else {}
    except Exception as exc:
        _emit_line({"ok": False, "errorCode": "INVALID_ARGUMENT", "message": f"Invalid JSON input: {exc}"})
        return 1

    action = str(req.get("action") or "").strip().lower()
    work_dir = str(req.get("workDir") or "")

    if action == "info":
        sys.stdout.write(get_instaloader_info_hasyim56(work_dir=work_dir) + "\n")
        return 0

    if action == "init":
        sys.stdout.write(initialize_instaloader_hasyim56(work_dir=work_dir) + "\n")
        return 0

    if action == "validate":
        sys.stdout.write(validate_instaloader_env_hasyim56(work_dir=work_dir) + "\n")
        return 0

    if action == "inspect":
        url = str(req.get("url") or "")
        max_items = int(req.get("maxItems") or 25)
        result = inspect_images_hasyim56(url=url, work_dir=work_dir, max_items=max_items)
        sys.stdout.write(result + "\n")
        return 0 if json.loads(result).get("ok") else 2

    if action == "download":
        job_id = str(req.get("jobId") or "")
        url = str(req.get("url") or "")
        options = req.get("options") if isinstance(req.get("options"), dict) else {}

        def _on_progress(payload_json: str) -> None:
            try:
                _emit_line({"event": "progress", "data": json.loads(payload_json)})
            except Exception:
                pass

        result_str = download_images_hasyim56(
            job_id=job_id,
            url=url,
            work_dir=work_dir,
            options_json=json.dumps(options),
            progress_callback=_on_progress,
        )
        result_obj = json.loads(result_str)
        _emit_line({"event": "result", "data": result_obj})
        return 0 if result_obj.get("ok") else 2

    _emit_line({"ok": False, "errorCode": "INVALID_ARGUMENT", "message": f"Unknown action: {action}"})
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
