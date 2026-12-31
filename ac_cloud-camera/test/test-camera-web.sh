#!/usr/bin/env bash
# #2490 the web build carries the camera's declarations: statically, every option action the APK declares is named by the shared settings or
# left to "Set in the installed app", and no option is filtered out; when the wasm job hands over a built dist (CLOUD_WEB_DIST),
# test/web-pages.mjs opens every mode and settings page over a fake camera in headless Chromium.
set -uo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
python3 - "$APP" <<'PY' || exit 1
import sys
src = sys.argv[1] + "/shared/src/commonMain/kotlin/cld/camera/shared/"
pages = open(src + "CameraPages.kt").read()
app = open(src + "CameraApp.kt").read()
missing = [n for n in ('else -> fixed("Set in the installed app")', "FleetConfigsExtensions.withTail(", "category?.options.orEmpty().map { webOption(", "OptionList(rows.map { it.first }") if n not in pages]
missing += [n for n in ("NavBarTopFirstRowScaffold(", "NavBarBottom(", "CapturePage(", "GalleryPage(", "ViewerPage(") if n not in app]
if missing:
    sys.exit("FAIL the shared screens lack %s" % missing)
print("ok  the shared screens draw the frame, the pages and every declared option")
PY
if [ -z "${CLOUD_WEB_DIST:-}" ]; then
    echo "note: no CLOUD_WEB_DIST; the headless browser walk runs in the wasm job"
    exit 0
fi
exec node "$APP/test/web-pages.mjs"
