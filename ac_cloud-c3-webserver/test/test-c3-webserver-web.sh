#!/usr/bin/env bash
# #2490 the web build: the APK and the browser page are one set of pages. Static: (1) field parity, every c3_ tag the pages drew before the move
# is still drawn (test/web-parity-tags.json, only grows); (2) every file of build.json::web.sources exists and every ui/ page is either shared or
# one of the phone's own; (3) a shared file names no android.*, java.* or org.json. When the wasm job hands over a built dist (CLOUD_WEB_DIST),
# every page of build.json::ui opens in headless Chromium (Playwright, web-host/web-walk.mjs).
set -euo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
python3 - "$APP" <<'PY'
import glob, json, os, re, sys
app = sys.argv[1]
bj = json.load(open(app + "/build.json"))
kdir = os.path.join(app, bj["native"]["kotlin"]["dir"])
# the pages that are the phone itself; the browser draws its own 'needs the phone' card in their place (wasmJsMain)
PHONE = {"ui/AgentAccessCard.kt", "ui/DeviceAccessCards.kt", "ui/FleetTokenPage.kt", "ui/VpnReader.kt", "ui/WebFrame.kt"}
shared = []
bad = []
for pat in bj["web"]["sources"]["files"]:
    hit = [p for p in glob.glob(os.path.join(kdir, pat.replace("**", "*"))) if p.endswith(".kt")]
    if not hit: bad.append("web.sources.files names %s: no such file" % pat)
    shared += [os.path.relpath(p, kdir) for p in hit]
def rd(rel): return open(os.path.join(kdir, rel), encoding="utf-8").read()
shared += [os.path.relpath(p, kdir) for p in glob.glob(kdir + "/web/src/commonMain/**/*.kt", recursive=True)]
pages = {os.path.relpath(p, kdir) for p in glob.glob(kdir + "/ui/*.kt")}
for p in sorted(pages - set(shared) - PHONE): bad.append("%s is neither shared with the web page nor one of the phone's own" % p)
for p in shared:
    code = re.sub(r"/\*.*?\*/", "", re.sub(r'(?<![:"])//[^\n]*', "", rd(p)), flags=re.S)
    for m in re.finditer(r"\b(?:java|org\.json|android)\.[A-Za-z]\w*\.[\w.]*", re.sub(r'"(?:\\.|[^"\\\n])*"', '""', code)):
        bad.append("%s names %s: a shared file cannot" % (p, m.group(0)))
drawn = "\n".join(rd(os.path.relpath(p, kdir)) for p in glob.glob(kdir + "/**/*.kt", recursive=True) if "/wasmJsMain/" not in p and "/build/" not in p)
for t in json.load(open(app + "/test/web-parity-tags.json"))["tags"]:
    if '"' + t not in drawn: bad.append("field parity: the tag %s is no longer drawn" % t)
for e in bad: print("FAIL " + e)
print("web parity: %d shared file(s), %d phone-only: %s" % (len(shared), len(PHONE), "FAILED" if bad else "HELD"))
sys.exit(1 if bad else 0)
PY
if [ -z "${CLOUD_WEB_DIST:-}" ]; then
    echo "note: no CLOUD_WEB_DIST; the headless browser walk runs in the wasm job"
    exit 0
fi
exec node "$APP/../ab_cloud-libs-shared/web-host/web-walk.mjs" "$APP"
