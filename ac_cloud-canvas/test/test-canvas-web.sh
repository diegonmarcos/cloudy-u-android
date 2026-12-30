#!/bin/sh
# #2490 headless walk of Cloud Canvas's built web page: every declared page opens, composes and draws its own content.
# Needs the dist (CLOUD_WEB_DIST, set by the wasm job); without it the APK job skips it.
set -eu
APP="$(cd "$(dirname "$0")/.." && pwd)"
if [ -z "${CLOUD_WEB_DIST:-}" ]; then
    [ -z "${CLOUD_WEB_REQUIRE_DIST:-}" ] || { echo "FAIL: CLOUD_WEB_REQUIRE_DIST is set and there is no CLOUD_WEB_DIST"; exit 1; }
    echo "SKIP: no web dist (the wasm job runs this)"; exit 0
fi
exec node "$APP/../ab_cloud-libs-shared/web-host/web-walk.mjs" "$APP"
