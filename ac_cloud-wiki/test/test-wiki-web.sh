#!/usr/bin/env bash
# #2490 the web build carries the APK's pages: statically, the shared AppRoot reads the same declaration and every page it does not draw goes
# to the host's "needs the phone" drawing; when the wasm job hands over a built dist (CLOUD_WEB_DIST), test/web-pages.mjs opens every page
# of build.json in headless Chromium (no server: requests are answered from the dist, the dataset from a fixture).
set -uo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
python3 - "$APP" <<'PY' || exit 1
import re, sys
src = sys.argv[1] + "/app/src"
root = open(src + "/commonMain/kotlin/com/diegonmarcos/cloudwiki/AppRoot.kt").read()
main = open(src + "/wasmJsMain/kotlin/com/diegonmarcos/cloudwiki/Main.kt").read()
need = ("LibraryPage(", "NavSectionLayout(", "NavBarTopFirstRowScaffold(", "onPhone(current)")
missing = [n for n in need if n not in root] + ([] if "KitUnavailable(" in main else ["KitUnavailable("])
if missing:
    sys.exit("FAIL the web root lacks %s" % missing)
print("ok  the web root draws the shared pages and names the ones that need the phone")
PY
if [ -z "${CLOUD_WEB_DIST:-}" ]; then
    echo "note: no CLOUD_WEB_DIST; the headless browser walk runs in the wasm job"
    exit 0
fi
exec node "$APP/test/web-pages.mjs"
