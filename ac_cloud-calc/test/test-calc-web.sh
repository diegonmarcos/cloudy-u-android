#!/usr/bin/env bash
# #2463 the web build carries the APK's pages: statically, every mode kind build.json declares and every branch of the APK's ModeScreen
# has a web line saying what works; and, when the wasm job hands over a built dist (CLOUD_WEB_DIST), test/web-pages.mjs opens every
# page and mode in headless Chromium (no server: requests are answered from the dist).
set -uo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
python3 - "$APP" <<'PY' || exit 1
import json, re, sys
app = sys.argv[1]
src = app + "/app/src"
kinds = {m["kind"] for m in json.load(open(app + "/build.json"))["ui"]["modes"]}
screens = open(src + "/main/java/com/diegonmarcos/cloudcalc/ui/ModeScreens.kt").read()
dispatch = screens[screens.index("fun ModeScreen("):screens.index("R.string.unknown_kind")]
apk = set(re.findall(r'(?m)^\s*"(\w+)" -> \w+\(', dispatch))
web = open(src + "/wasmJsMain/kotlin/com/diegonmarcos/cloudcalc/WebScreens.kt").read()
def missing(text):
    block = text[text.index("private val WORKS"):text.index("private fun docOf")]
    listed = {k for args in re.findall(r'\bon\("(?:[^"\\]|\\.)*", ([^)]*)\)', block) for k in re.findall(r'"(\w+)"', args)}
    # a ported kind has its own branch drawing the shared screen instead of a line
    listed |= {k for heads in re.findall(r'(?m)^\s*((?:"\w+"(?:, )?)+) -> Web\w+\(', text) for k in re.findall(r'\w+', heads)}
    return sorted((kinds | apk) - listed)
if not kinds or not apk or missing(web):
    sys.exit("FAIL the web says nothing about mode kind(s) %s" % missing(web))
if missing(web.replace('"sheet" ->', '"sheetx" ->')) != ["sheet"]:
    sys.exit("FAIL the mutant (the sheet branch dropped from the web) stayed green")
print("ok  %d declared and %d APK mode kinds each have a web line (mutant red)" % (len(kinds), len(apk)))
PY
if [ -z "${CLOUD_WEB_DIST:-}" ]; then
    echo "note: no CLOUD_WEB_DIST; the headless browser walk runs in the wasm job"
    exit 0
fi
exec node "$APP/test/web-pages.mjs"
