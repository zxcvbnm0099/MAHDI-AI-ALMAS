#!/usr/bin/env python3
"""Build the MAHDI AI ALMAS update manifest from a real APK and version.json."""

import argparse
import hashlib
import json
from pathlib import Path
import re

from release_version import release


ROOT = Path(__file__).resolve().parents[1]
ASSET_NAME = "mahdi-ai-almas.apk"
DEFAULT_REPO = "zxcvbnm0099/MAHDI-AI-ALMAS"


def sha256(path: Path) -> str:
    with path.open("rb") as handle:
        return hashlib.file_digest(handle, "sha256").hexdigest()


def build_manifest(apk: Path, repo: str, block: dict) -> dict:
    if apk.name != ASSET_NAME:
        raise ValueError(f"APK must be named {ASSET_NAME}")
    if not apk.is_file() or apk.stat().st_size <= 0:
        raise ValueError(f"APK is missing or empty: {apk}")
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repo):
        raise ValueError(f"Invalid repository: {repo}")
    url = f"https://github.com/{repo}/releases/latest/download/{ASSET_NAME}"
    return {
        "versionCode": block["version_code"],
        "versionName": block["version_name"],
        "appName": "MAHDI AI ALMAS",
        "apkUrl": url,
        "mirrorUrls": [url],
        "sha256": sha256(apk),
        "sizeBytes": apk.stat().st_size,
        "changelog": block.get("changelog", []),
        "force": bool(block.get("is_critical", False)),
    }


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--repo", default=DEFAULT_REPO)
    args = parser.parse_args()
    block, _ = release(json.loads((ROOT / "version.json").read_text(encoding="utf-8")))
    manifest = build_manifest(args.apk, args.repo, block)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"Wrote {args.output} for {manifest['versionName']} ({manifest['sizeBytes']} bytes)")


if __name__ == "__main__":
    main()
