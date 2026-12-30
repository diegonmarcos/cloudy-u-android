#!/usr/bin/env bash
# #2490 the web build: when the wasm job hands over a built dist (CLOUD_WEB_DIST), every page of build.json::ui opens in headless Chromium (Playwright: this word makes the job install it).
if [ -z "${CLOUD_WEB_DIST:-}" ]; then
    echo "note: no CLOUD_WEB_DIST; the headless browser walk runs in the wasm job"
    exit 0
fi
APP="$(cd "$(dirname "$0")/.." && pwd)"
exec node "$APP/../ab_cloud-libs-shared/web-host/web-walk.mjs" "$APP"
