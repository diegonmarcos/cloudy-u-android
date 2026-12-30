#!/usr/bin/env bash
# #2490 the web build carries the APK's frame: statically, the web root draws shell/BrowserShell and every declared section has a web page; when
# the wasm job hands over a built dist (CLOUD_WEB_DIST), test/web-pages.mjs opens every section and sub-page in headless Chromium.
set -uo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
python3 - "$APP" <<'PY' || exit 1
import json, sys
app = sys.argv[1]
src = app + "/app/src/"
web = open(src + "commonMain/kotlin/com/diegonmarcos/cloudbrowser/web/BrowserWebApp.kt").read()
bad = [n for n in ("BrowserFrame(", "BrowserShell(") if n not in web]
bad += ["the web root has no page for section " + s["id"] for s in json.load(open(app + "/build.json"))["ui"]["sections"] if '"%s"' % s["id"] not in web]
if bad:
    sys.exit("FAIL the web root lacks: " + "; ".join(bad))
print("ok  the web root draws the frame and every section has a web page")
PY
if [ -z "${CLOUD_WEB_DIST:-}" ]; then
    echo "note: no CLOUD_WEB_DIST; the headless browser walk runs in the wasm job"
    exit 0
fi
exec node "$APP/test/web-pages.mjs"
