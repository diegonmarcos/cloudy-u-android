#!/usr/bin/env bash
# #2501 worlds are DATA: fetched at run time into the app's storage. No world's files may be packed into the APK (or the web dist):
# no release zip, no built site (_app/immutable), no folder named after a galaxy or a favourite among the assets and resources,
# and no build script or static_assets entry that copies one in. Then a planted world file must turn it red.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
command -v python3 >/dev/null || { echo "ERROR: python3 is required"; exit 1; }
check() {
python3 - "$1" <<'PY'
import json, os, re, sys
app = sys.argv[1]
ids = [w["id"] for w in json.load(open(os.path.join(app, "test/fixtures/worlds.json"), encoding="utf-8"))["worlds"]]
world = re.compile(r"\.world\.zip|(^|/)_app/immutable/|(^|/)(%s|worlds)/" % "|".join(map(re.escape, ids)))
bad, seen = [], 0
for root in ("app/src/main/assets", "app/src/main/res", "app/src/commonMain", "app/src/androidMain", "app/src/wasmJsMain"):
    for d, _, files in os.walk(os.path.join(app, root)):
        for f in files:
            rel = os.path.relpath(os.path.join(d, f), app).replace(os.sep, "/")
            seen += 1
            if world.search(rel) and not rel.endswith(".kt"):
                bad.append("a world file is packed into the app: " + rel)
build = json.load(open(os.path.join(app, "build.json"), encoding="utf-8"))
for name, sources in build.get("web", {}).get("static_assets", {}).items():
    for s in sources:
        if re.search(r"CG-galaxy|worlds|\.world\.zip", s): bad.append("web.static_assets packs a world: " + s)
for line in open(os.path.join(app, "app/build.gradle"), encoding="utf-8"):
    if not line.lstrip().startswith("//") and re.search(r"CG-galaxy|\.world\.zip|test/fixtures", line): bad.append("app/build.gradle reads a world: " + line.strip())
if not seen: bad.append("no file was looked at")
for b in bad: print("FAIL " + b)
sys.exit(1 if bad else 0)
PY
}
check "$APP" || exit 1
echo "PASS no world file is packed into the app"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
for planted in "app/src/main/assets/galaxy-earth/index.html" "app/src/main/assets/x/_app/immutable/a.js" "app/src/main/assets/galaxy.world.zip"; do
    rm -rf "$tmp/app" && cp -r "$APP" "$tmp/app"
    mkdir -p "$tmp/app/$(dirname "$planted")" && echo x > "$tmp/app/$planted"
    if check "$tmp/app" >/dev/null; then echo "FAIL mutant survived: $planted"; exit 1; fi
    echo "PASS mutant goes red: $planted"
done
