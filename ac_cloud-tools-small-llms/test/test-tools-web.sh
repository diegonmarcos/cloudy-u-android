#!/usr/bin/env bash
# #2490 the web build carries the APK's sections: statically, every section build.json declares is either drawn by the shared AppRoot or
# is drawn by the page itself or has a browser reason; and, when the wasm job hands over a built dist (CLOUD_WEB_DIST), test/web-pages.mjs opens every section and page
# in headless Chromium (no server: requests are answered from the dist).
set -uo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
python3 - "$APP" <<'PY' || exit 1
import json, re, sys
app = sys.argv[1]
src = app + "/app/src"
declared = {s["id"] for s in json.load(open(app + "/build.json"))["ui"]["sections"]}
root = open(src + "/commonMain/kotlin/com/diegonmarcos/cloudtoolssmallllms/AppRoot.kt").read()
main = open(src + "/wasmJsMain/kotlin/com/diegonmarcos/cloudtoolssmallllms/Main.kt").read()
def missing(main_text):
    drawn = set(re.findall(r'(?m)^\s*"(\w+)" -> \w+Page\(', root))
    why = main_text[main_text.index("private fun reason"):main_text.index("private fun NeedsPhone")]
    drawn |= set(re.findall(r'if \(s == "(\w+)"\) Web\w+\(', main_text))   # a section the web page draws itself (the AI chat)
    return sorted(declared - drawn - set(re.findall(r'(?m)^\s*"(\w+)" -> "', why)))
if not declared or missing(main):
    sys.exit("FAIL the web says nothing about section(s) %s" % missing(main))
if missing(main.replace('"store" ->', '"storex" ->')) != ["store"]:
    sys.exit("FAIL the mutant (the store reason dropped) stayed green")
print("ok  %d declared sections each have a web page or a reason (mutant red)" % len(declared))
PY
if [ -z "${CLOUD_WEB_DIST:-}" ]; then
    echo "note: no CLOUD_WEB_DIST; the headless browser walk runs in the wasm job"
    exit 0
fi
exec node "$APP/test/web-pages.mjs"
