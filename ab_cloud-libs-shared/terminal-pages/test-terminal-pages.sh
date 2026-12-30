#!/usr/bin/env bash
# #2490 both terminals: the shared settings pages carry every field of the preference screens they replaced (parity/check.py); and, when
# the wasm job hands over a built dist (CLOUD_WEB_DIST), the headless Playwright walk (web-host/web-walk.mjs) opens every page of
# build.json::web.pages in Chromium.
set -uo pipefail
APP="$(cd "$1" && pwd)"
HERE="$(cd "$(dirname "$0")" && pwd)"
python3 "$HERE/parity/check.py" "$APP" || exit 1
if [ -z "${CLOUD_WEB_DIST:-}" ]; then
    echo "note: no CLOUD_WEB_DIST; the headless browser walk runs in the wasm job"
    exit 0
fi
# the walk reads build.json::ui; a terminal declares its web pages under web.pages, so hand the walk that list under its own name
tmp="$(mktemp -d)"
mkdir "$tmp/$(basename "$APP")"
python3 -c 'import json,sys; print(json.dumps({"ui": {"sections": json.load(open(sys.argv[1]))["web"]["pages"]}}))' \
    "$APP/build.json" > "$tmp/$(basename "$APP")/build.json" || exit 1
node "$HERE/../web-host/web-walk.mjs" "$tmp/$(basename "$APP")"
