#!/usr/bin/env bash
# The built web page in headless Chromium (Playwright): a framable world stays framed, an unframable one takes the same tab there.
if [ -z "${CLOUD_WEB_DIST:-}" ]; then
    echo "note: no CLOUD_WEB_DIST; the unframable-world walk runs in the wasm job"
    exit 0
fi
exec node "$(dirname "$0")/unframable-web.mjs"
