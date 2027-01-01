#!/usr/bin/env bash
# #2503 the Tools section is Cloud Tools' pages, shared, not copied.
#   T1  build.json::ui cloudtools section is what tools/derive-tools-pages.py generates from ac_cloud-tools-small-llms/build.json::ui
#   T2  field parity: one page per Cloud Tools bar page but the AI chat, in order, with its label, icon and every sub-page
#   T3  Models, MLs and Apps are drawn by both apps from :tools-pages, which alone declares them; the module dirs are Cloud Tools'
#   T4  the data is Cloud Tools' own: the fleet manifest serves this app its tools-models file, the MLs page the shared fleet file
#   T5  Store and Sensors are declared links Cloud Tools takes, and SuperIntel may see the package it opens
#   T6  no on-device runtime here, and the Apps page says so
# then plants a defect per rule in a scratch copy and requires RED for each.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
command -v python3 >/dev/null || { echo "ERROR: python3 is required"; exit 1; }

check() {
python3 -I - "$1" <<'PY'
import json, os, re, subprocess, sys
app = sys.argv[1]
root = os.path.join(app, "..")
tools_dir = os.path.join(root, "ac_cloud-tools-small-llms")
def read(p):
    with open(p, encoding="utf-8") as f: return f.read()
bad = []
if subprocess.run([sys.executable, "-I", os.path.join(app, "tools/derive-tools-pages.py"), "--check"], stdout=subprocess.DEVNULL).returncode:
    bad.append("T1 the tools section is not the generated one")
tj, sj = json.loads(read(os.path.join(tools_dir, "build.json"))), json.loads(read(os.path.join(app, "build.json")))
ui = tj["ui"]
mine = [s for s in sj["ui"]["sections"] if s["id"] == "cloudtools"]
by_id = {s["id"]: s for s in ui["sections"]}
want = [(by_id[i]["label"], by_id[i]["icon"], [(p["label"], p["icon"]) for p in by_id[i]["pages"]]) for i in ui["bottom_nav"] if i != "ai"]
got = [(p["label"], p["icon"], [(c["label"], c["icon"]) for c in p["pages"] + p.get("links", [])]) for p in mine[0]["pages"]] if len(mine) == 1 else []
if got != want: bad.append("T2 the Tools pages are not Cloud Tools' bar: %r != %r" % (got, want))
kt = os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudsuperintel")
page = read(os.path.join(app, "app/src/commonMain/kotlin/com/diegonmarcos/cloudsuperintel/ui/ToolsPages.kt")) + read(os.path.join(kt, "ui/SiSeamsAndroid.kt"))
shell = read(os.path.join(kt, "ui/SiShell.kt"))
toolshell = read(os.path.join(tools_dir, "app/src/main/java/com/diegonmarcos/cloudtoolssmallllms/ui/ToolsShell.kt"))
for name in ("ModelsPage", "MlsPage", "AppsPage"):
    imp = "import com.diegonmarcos.cloudtoolssmallllms.ui.%s\n" % name
    if imp not in page or not re.search(r"\b%s\(" % name, page): bad.append("T3 SuperIntel does not draw the shared %s" % name)
    if not re.search(r"\b%s\(" % name, toolshell): bad.append("T3 Cloud Tools does not draw the shared %s" % name)
    decls = []
    for base in (os.path.join(tools_dir, "app/src"), os.path.join(tools_dir, "tools-pages/src")):
        for d, _, files in os.walk(base):
            decls += [os.path.relpath(os.path.join(d, f), tools_dir) for f in files if f.endswith(".kt") and re.search(r"(?m)^fun %s\(" % name, read(os.path.join(d, f)))]
    if len(decls) != 1 or not decls[0].startswith("tools-pages/"): bad.append("T3 %s must be declared once, in tools-pages: %r" % (name, decls))
if "ToolsPages(tools, entry" not in shell: bad.append("T3 the shell does not draw the Tools pages")
script = read(os.path.join(app, "app/build." + "gradle"))
for m in ("tools-data", "tools-pages"):
    if sj["modules"].get(m, {}).get("dir") != "../ac_cloud-tools-small-llms/" + m or "project(':%s')" % m not in script: bad.append("T3 %s is not Cloud Tools' module by reference" % m)
man = json.loads(read(os.path.join(root, "data/fleet/manifest.json")))
served = man["shared"].get("tools-models", {})
if served.get("source") != "data/fleet/app/%s/tools-models.json" % tj["android"]["application_id"] or sj["android"]["application_id"] not in served.get("consumers", []) or served.get("tier") != 3:
    bad.append("T4 the manifest does not serve SuperIntel Cloud Tools' tools-models")
if "FleetData.observe(ctx, ModelsData.DATASET)" not in page or 'FLEET = "constellation-fleet"' not in page: bad.append("T4 the pages do not read the served datasets")
tman = read(os.path.join(tools_dir, "app/src/main/AndroidManifest.xml"))
main = read(os.path.join(tools_dir, "app/src/main/java/com/diegonmarcos/cloudtoolssmallllms/MainActivity.kt"))
if '<data android:scheme="cloudtools" android:host="page" />' not in tman or 'd.scheme != "cloudtools"' not in main: bad.append("T5 Cloud Tools does not take cloudtools://page links")
known = {s["id"] for s in ui["sections"]} | {p["id"] for s in ui["sections"] for p in s["pages"]}
linked = [p for s in mine for p in s["pages"] if p["kind"] == "link"]
if [p["label"] for p in linked] != ["Store", "Sensors"]: bad.append("T5 the linked pages are not Store and Sensors")
for l in [x for p in linked for x in [p] + p["links"]] + [p for s in mine for p in s["pages"]]:
    if not l["link"].startswith(ui["link_base"]) or l["link"][len(ui["link_base"]):] not in known: bad.append("T5 %s links to no Cloud Tools page: %s" % (l["id"], l["link"]))
if not mine or '<package android:name="%s" />' % mine[0]["link_app"] not in read(os.path.join(app, "app/src/main/AndroidManifest.xml")): bad.append("T5 the manifest does not declare the linked package in <queries>")
strings = read(os.path.join(app, "app/src/commonMain/composeResources/values/strings.xml"))
if "Res.string.tools_no_runtime" not in page or "no on-device runtime" not in strings or "StepRun(it.macro, it.models.firstOrNull(), null, notRun, null)" not in page: bad.append("T6 the Apps page does not say it has no on-device runtime")
for b in bad: print("FAIL " + b)
sys.exit(1 if bad else 0)
PY
}

FAILS=0
ok()  { echo "  PASS: $1"; }
bad() { echo "  FAIL: $1"; FAILS=$((FAILS + 1)); }

echo "[superintel-tools] Tools is Cloud Tools' pages, shared"
out="$(check "$APP")" && ok "T1-T6 hold on the real tree" || { bad "the real tree is red"; echo "$out"; }

W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
mutant() {   # mutant <name> <shell edit run in the app copy> <needle expected in the output>
  rm -rf "${W:?}/app" "$W/ac_cloud-tools-small-llms" "$W/data"
  cp -r "$APP" "$W/app"
  mkdir -p "$W/ac_cloud-tools-small-llms" "$W/data/fleet"
  (cd "$APP/../ac_cloud-tools-small-llms" && tar --exclude=build --exclude=.gradle -cf - build.json app tools-pages) | (cd "$W/ac_cloud-tools-small-llms" && tar -xf -)
  cp "$APP/../data/fleet/manifest.json" "$W/data/fleet/"
  ( cd "$W/app" && eval "$2" )
  if out="$(check "$W/app" 2>&1)"; then bad "mutant '$1' stayed green"; elif grep -q -- "$3" <<<"$out"; then ok "mutant '$1' is red ($3)"; else bad "mutant '$1' is red for the wrong reason: $out"; fi
}
K=app/src/main/java/com/diegonmarcos/cloudsuperintel
T=../ac_cloud-tools-small-llms
mutant "Cloud Tools renames a page"   "sed -i 's/\"label\": \"Retrieval\"/\"label\": \"Search\"/' $T/build.json"                       "T2 the Tools pages"
mutant "a Tools page is dropped"      "python3 -I -c \"import json;p='build.json';d=json.load(open(p));[s['pages'].pop() for s in d['ui']['sections'] if s['id']=='cloudtools'];json.dump(d,open(p,'w'),indent=2)\"" "T2 the Tools pages"
mutant "Apps is not drawn here"       "sed -i 's/AppsPage(apps, pageId)/Foo()/' app/src/commonMain/kotlin/com/diegonmarcos/cloudsuperintel/ui/ToolsPages.kt"                                  "T3 SuperIntel does not draw the shared AppsPage"
mutant "a page is copied"             "printf '\\nfun MlsPage() = Unit\\n' >> $T/app/src/commonMain/kotlin/com/diegonmarcos/cloudtoolssmallllms/AppRoot.kt" "T3 MlsPage must be declared once"
mutant "the dataset is not served"    "sed -i 's/\"com.diegonmarcos.cloudsuperintel\"$/\"x\"/' ../data/fleet/manifest.json"          "T4 the manifest does not serve"
mutant "Cloud Tools drops the link"   "sed -i 's/android:scheme=\"cloudtools\"/android:scheme=\"x\"/' $T/app/src/main/AndroidManifest.xml" "T5 Cloud Tools does not take"
mutant "a link is edited by hand"     "sed -i 's#cloudtools://page/sensors\"#cloudtools://page/nowhere\"#' build.json"                "T5 tool_sensors links to no"
mutant "the package query is dropped" "sed -i '/com.diegonmarcos.cloudtoolssmallllms\"/d' app/src/main/AndroidManifest.xml"           "T5 the manifest does not declare"
mutant "the runtime note is dropped"  "sed -i 's/Res.string.tools_no_runtime/Res.string.tools_loading/' app/src/commonMain/kotlin/com/diegonmarcos/cloudsuperintel/ui/ToolsPages.kt"              "T6 the Apps page does not say"

echo; [ "$FAILS" -eq 0 ] && echo "ALL PASS" || { echo "$FAILS FAILED"; exit 1; }
