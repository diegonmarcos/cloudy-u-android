#!/usr/bin/env bash
# #2503 the Code section is Cloud Code's top nav, as declared deep links.
#   C1  build.json::ui code section is what tools/derive-code-pages.py generates from ac_cloud-code/build.json::ui
#   C2  one page per Cloud Code top-nav entry (bar pages in order, then parent pages), same labels, sub-pages as its links
#   C3  every link is a page Cloud Code takes: the id is a tab or parent in its nav.json, its manifest claims acode://,
#       its page handles module "page", and SuperIntel may see the package it opens
# then plants a defect per rule in a scratch copy and requires RED for each.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
command -v python3 >/dev/null || { echo "ERROR: python3 is required"; exit 1; }

check() {
python3 -I - "$1" <<'PY'
import json, os, subprocess, sys
app = sys.argv[1]
code_dir = os.path.join(app, "..", "ac_cloud-code")
def read(p):
    with open(p, encoding="utf-8") as f: return f.read()
bad = []
if subprocess.run([sys.executable, "-I", os.path.join(app, "tools/derive-code-pages.py"), "--check"], stdout=subprocess.DEVNULL).returncode:
    bad.append("C1 the code section is not the generated one")
ui = json.loads(read(os.path.join(code_dir, "build.json")))["ui"]
mine = [s for s in json.loads(read(os.path.join(app, "build.json")))["ui"]["sections"] if s["id"] == "code"]
by_id = {s["id"]: s for s in ui["sections"]}
want = [(by_id[i]["label"], [p["label"] for p in by_id[i].get("pages", [])]) for i in ui["bottom_nav"] + ui.get("parent_pages", [])]
got = [(p["label"], [c["label"] for c in p["links"]]) for p in mine[0]["pages"]] if len(mine) == 1 else []
if got != want: bad.append("C2 the Code pages are not Cloud Code's top nav: %r != %r" % (got, want))
nav = json.loads(read(os.path.join(code_dir, "src/cloud/nav.json")))
tops = nav["tabs"] + nav.get("parents", [])
known = {t["id"] for t in tops} | {p["id"] for t in tops for p in t.get("pages", [])}
links = [l for s in mine for p in s["pages"] for l in [p] + p["links"]]
for l in links:
    if not l["link"].startswith("acode://page/") or l["link"].rsplit("/", 1)[1] not in known: bad.append("C3 %s links to no Cloud Code page: %s" % (l["id"], l["link"]))
if 'android:scheme="acode"' not in read(os.path.join(code_dir, "config.xml")): bad.append("C3 Cloud Code's manifest no longer claims acode://")
if "linkTarget(tabs, nav.redirects, link)" not in read(os.path.join(code_dir, "src/cloud/index.js")): bad.append("C3 Cloud Code does not handle page links")
if not mine or '<package android:name="%s" />' % mine[0]["link_app"] not in read(os.path.join(app, "app/src/main/AndroidManifest.xml")): bad.append("C3 the manifest does not declare the linked package in <queries>")
for b in bad: print("FAIL " + b)
sys.exit(1 if bad else 0)
PY
}

FAILS=0
ok()  { echo "  PASS: $1"; }
bad() { echo "  FAIL: $1"; FAILS=$((FAILS + 1)); }

echo "[superintel-code] Code is Cloud Code's top nav"
out="$(check "$APP")" && ok "C1-C3 hold on the real tree" || { bad "the real tree is red"; echo "$out"; }

W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
mutant() {   # mutant <name> <shell edit run in the app copy> <needle expected in the output>
  rm -rf "$W/app" "$W/ac_cloud-code"; cp -r "$APP" "$W/app"
  mkdir -p "$W/ac_cloud-code/src/cloud"
  for f in build.json config.xml src/cloud/nav.json src/cloud/index.js; do cp "$APP/../ac_cloud-code/$f" "$W/ac_cloud-code/$f"; done
  ( cd "$W/app" && eval "$2" )
  if out="$(check "$W/app" 2>&1)"; then bad "mutant '$1' stayed green"; elif grep -q -- "$3" <<<"$out"; then ok "mutant '$1' is red ($3)"; else bad "mutant '$1' is red for the wrong reason: $out"; fi
}
mutant "Cloud Code renames a page"      "sed -i 's/\"label\": \"Changes\"/\"label\": \"Diffs\"/' ../ac_cloud-code/build.json"   "C2 the Code pages"
mutant "a Code page is dropped"         "python3 -I -c \"import json;p='build.json';d=json.load(open(p));[s['pages'].pop() for s in d['ui']['sections'] if s['id']=='code'];json.dump(d,open(p,'w'),indent=2)\"" "C2 the Code pages"
mutant "a link is edited by hand"       "sed -i 's#acode://page/editor#acode://page/nowhere#' build.json"                       "C3 code_editor links to no Cloud Code page"
mutant "Cloud Code drops the scheme"    "sed -i 's/android:scheme=\"acode\"/android:scheme=\"x\"/' ../ac_cloud-code/config.xml" "C3 Cloud Code's manifest"
mutant "the handler is dropped"         "sed -i 's/linkTarget(tabs, nav.redirects, link)/null/' ../ac_cloud-code/src/cloud/index.js" "C3 Cloud Code does not handle"
mutant "the package query is dropped"   "sed -i '/com.diegonmarcos.code\"/d' app/src/main/AndroidManifest.xml"                  "C3 the manifest does not declare"

echo; [ "$FAILS" -eq 0 ] && echo "ALL PASS" || { echo "$FAILS FAILED"; exit 1; }
