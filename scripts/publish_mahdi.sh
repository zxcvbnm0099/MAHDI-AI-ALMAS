#!/usr/bin/env bash
# Generate the MAHDI AI ALMAS update manifest. Publishing requires two explicit opt-ins.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
APK="${1:-$ROOT/output/mahdi-ai-almas.apk}"
REPO="${2:-zxcvbnm0099/MAHDI-AI-ALMAS}"
PUBLISH="${3:-}"

if [[ -n "$PUBLISH" && "$PUBLISH" != "--publish" ]]; then
  echo "Usage: $0 [apk_path] [owner/repo] [--publish]" >&2
  exit 2
fi

[ -f "$APK" ] || { echo "APK not found: $APK" >&2; exit 1; }
python3 "$ROOT/scripts/generate_mahdi_update.py" --apk "$APK" --output "$ROOT/update.json" --repo "$REPO"

if [[ "$PUBLISH" != "--publish" ]]; then
  echo "Manifest generated locally. No repository, release, branch, or remote file was changed."
  exit 0
fi

if [[ "${MAHDI_PUBLISH_CONFIRM:-}" != "YES" ]]; then
  echo "Refusing to publish. Set MAHDI_PUBLISH_CONFIRM=YES to confirm package publication." >&2
  exit 1
fi

VERSION_NAME="$(python3 "$ROOT/scripts/release_version.py" name "$ROOT/version.json")"
TAG="v${VERSION_NAME}"
gh auth status >/dev/null
if ! gh repo view "$REPO" >/dev/null 2>&1; then
  echo "Repository does not exist: $REPO. Create it manually before publishing." >&2
  exit 1
fi

if gh release view "$TAG" -R "$REPO" >/dev/null 2>&1; then
  gh release upload "$TAG" "$APK#mahdi-ai-almas.apk" "$ROOT/update.json#update.json" -R "$REPO" --clobber
else
  gh release create "$TAG" "$APK#mahdi-ai-almas.apk" "$ROOT/update.json#update.json" -R "$REPO" \
    --title "MAHDI AI ALMAS ${VERSION_NAME}" \
    --notes "MAHDI AI ALMAS ${VERSION_NAME}. SHA-256: $(sha256sum "$APK" | awk '{print $1}')"
fi

echo "Release assets uploaded. Commit update.json through a pull request; this script did not push any branch."
