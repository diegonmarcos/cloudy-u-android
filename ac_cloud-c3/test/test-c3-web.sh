#!/usr/bin/env bash
# #2490 the web build: the declaration's walk pages exist, and when the wasm job hands over a built dist (CLOUD_WEB_DIST) each opens in headless Chromium (Playwright: this word makes the job install it).
set -euo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
jq -e '[.. | objects | .id? // empty] as $ids | (.web.walk | length) > 0 and all(.web.walk[]; . as $p | $ids | index($p) != null)' "$APP/build.json" >/dev/null \
    || { echo "FAIL build.json::web.walk names a page build.json::ui does not declare"; exit 1; }
if [ -z "${CLOUD_WEB_DIST:-}" ]; then
    echo "note: no CLOUD_WEB_DIST; the headless browser walk runs in the wasm job"
    exit 0
fi
if [ -n "$(find "$CLOUD_WEB_DIST" -name '*.map' -print -quit)" ] || grep -q 'sourceMappingURL=' "$CLOUD_WEB_DIST/app.js"; then
    echo "FAIL the web dist carries a source map"; exit 1
fi
exec node "$APP/test/web-walk-c3.mjs"
