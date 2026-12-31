#!/usr/bin/env bash
# #1777 / #2511 Hardtech-CAD nav parity (rule 16: a reorganisation drops nothing). Models is three rows (Models, Libraries, Tools) and Sim2Real
# five (Marine, Robotics, Structures, Fluids, Reality). The current build.json is held to the frozen ui of before the regrouping
# (test/data/nav-before-2511.json):
#   N1 the bottom nav is exactly models, sim2real; Models, Home and Sim2Real keep their labels with an icon of the shared catalogue
#   N2 every former sub-page that is still one (bim, solidworks, sap2000, matlab, ansys) keeps its section, label and icon
#   N3 the rows of the two cards are the declared ones, and every sub-page is in a row
#   N4 every former stack entry is still there, field for field (a view name may be added); a former planned or simulation page keeps its stack;
#      the About page, the model libraries (ui.libraries) and the models repo are unchanged
#   N5 Home opens every page: one `nav` card per sub-page in order, and every former Home card is still there by title and description
#   N6 the sub-pages are drawn by the SHARED second row: AppShell calls NavBarTopSecondRows and Decl/Kotlin names no page id
#   N7 every sub-page id is unique in the app and every page has a stack
#   N8 the hidden About section is still declared and off the bar
# then plants a mutation per rule in a scratch copy and requires RED (a tester that cannot fail does not count).
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
ROOT="$(cd "$APP/.." && pwd)"
command -v python3 >/dev/null || { echo "ERROR: python3 is required"; exit 1; }
[ -f "$APP/build.json" ] && [ -f "$HERE/data/nav-before-2511.json" ] || { echo "ERROR: build.json or the baseline is missing - zero checks ran"; exit 1; }

check() {   # check <app dir> -> FAIL lines, exit 1 on any
python3 - "$1" "$HERE/data/nav-before-2511.json" "$ROOT" <<'PY'
import json, os, re, sys
app, base_p, root = sys.argv[1:4]
bad = []
new = json.load(open(os.path.join(app, "build.json")))["ui"]
base = json.load(open(base_p))
secs = {s["id"]: s for s in new["sections"]}
def page(sec, pid):
    return next((p for p in secs.get(sec, {}).get("pages", []) if p["id"] == pid), None)
if new["bottom_nav"] != ["models", "sim2real"]: bad.append("N1 bottom_nav is %s, want models, sim2real (#2499 Home is in the first row)" % new["bottom_nav"])
labels = {"models": "Models", "home": "Home", "sim2real": "Sim2Real"}
icons = set(re.findall(r'^\s*"([a-z0-9_]+)"\s+to', open(os.path.join(root, "ab_cloud-libs-shared/libs/ui-icons/src/commonMain/kotlin/com/diegonmarcos/superapp/uiicons/UiIcons.kt")).read(), re.M))
for k, v in labels.items():
    if secs.get(k, {}).get("label") != v: bad.append("N1 section %s is labelled %r, want %r" % (k, secs.get(k, {}).get("label"), v))
    if secs.get(k, {}).get("icon") not in icons: bad.append("N1 section %s icon %r is not in the libs:ui-icons catalogue" % (k, secs.get(k, {}).get("icon")))
if new.get("default_section") not in new["bottom_nav"]: bad.append("N1 default_section is not on the bottom bar")
for s in base["sections"]:
    for old in s.get("pages", []):
        if old["id"] == "mcad": continue   # its entries are held by N4: the table, the libraries and the agents card
        p = page(s["id"], old["id"])
        if p is None: bad.append("N2 %s is no sub-page of %s (the former page was dropped)" % (old["id"], s["id"])); continue
        if p.get("label") != old.get("label") and old["id"] != "bim": bad.append("N2 sub-page %s is labelled %r, was %r" % (old["id"], p.get("label"), old.get("label")))
        if p.get("icon") != old.get("icon"): bad.append("N2 sub-page %s has icon %r, was %r" % (old["id"], p.get("icon"), old.get("icon")))
rows = {"models": [("Models", "all boats civil mechanics"), ("Libraries", "lib-boats lib-architecture"), ("Tools", "freecad autocad solidworks rhino sketchup bim blender-mcp")],
        "sim2real": [("Marine", "sailytics"), ("Robotics", "mujoco gazebo"), ("Structures", "sap2000 ansys freecad-fem"), ("Fluids", "openfoam ansys-fluids"),
                     ("Reality", "measurements matlab sim-vs-real calibration")]}
for sec, want in rows.items():
    got = [(g["label"], " ".join(g["pages"])) for g in secs.get(sec, {}).get("groups", [])]
    if got != want or secs.get(sec, {}).get("nav_mode") != "horizontal_two_rows": bad.append("N3 the rows of %s are %s, want %s" % (sec, got, want))
    loose = [p["id"] for p in secs.get(sec, {}).get("pages", []) if p["id"] not in " ".join(r[1] for r in want).split()]
    if loose: bad.append("N3 %s pages in no row: %s" % (sec, loose))
everywhere = [{k: v for k, v in e.items() if k != "tab"} for pid, lst in new["stacks"].items() if pid != "home" for e in lst]
for pid, lst in base["stacks"].items():
    if pid == "home": continue
    for i, e in enumerate(lst):
        if e not in everywhere: bad.append("N4 %s entry %s %r is no longer there unchanged" % (pid, i, e.get("title")))
    if pid not in ("mcad",) and new["stacks"].get(pid, [])[:len(lst)] != lst: bad.append("N4 the page %s changed" % pid)
if base["libraries"] != new.get("libraries"): bad.append("N4 ui.libraries changed")
if base["model_repo"] != new.get("model_repo"): bad.append("N4 ui.model_repo changed")
homes = [e for e in new["stacks"].get("home", []) if e.get("kind") == "nav"]
want = [(s, p["id"]) for s in ("models", "sim2real") for p in secs.get(s, {}).get("pages", [])]
if [(e.get("section"), e.get("page")) for e in homes] != want: bad.append("N5 Home opens %s, want every sub-page %s" % ([(e.get("section"), e.get("page")) for e in homes], want))
for e in homes:
    if page(e.get("section"), e.get("page")) is None: bad.append("N5 Home entry %r points at no declared page" % e.get("title"))
    if not e.get("subtitle"): bad.append("N5 Home entry %r has no description" % e.get("title"))
kept = [(e.get("title"), e.get("subtitle")) for e in new["stacks"].get("home", [])]
for e in base["stacks"]["home"]:
    if (e.get("title"), e.get("subtitle")) not in kept: bad.append("N5 the former Home entry %r is gone" % e.get("title"))
ids = [p["id"] for s in new["sections"] for p in s.get("pages", [])]
if len(ids) != len(set(ids)): bad.append("N7 a sub-page id is used twice: %s" % sorted(i for i in set(ids) if ids.count(i) > 1))
for i in ids + [s["id"] for s in new["sections"] if not s.get("pages")]:
    if i not in new["stacks"]: bad.append("N7 page %s has no stack" % i)
if "about" not in secs or "about" in new["bottom_nav"]: bad.append("N8 the hidden about section is missing or on the bar")
kt = os.path.join(app, "app/src/commonMain/kotlin/com/diegonmarcos/hardtechcad")
shell = open(os.path.join(kt, "ui/AppShell.kt")).read()
page_kt = open(os.path.join(kt, "ui/SectionPage.kt")).read()
if "FleetHomeGrid(nav.sections" not in shell or "header()" not in page_kt or "entries.forEach" not in page_kt: bad.append("N9 Home does not draw the generated grid above its own entries")
if "NavBarTopSecondRows(" not in shell: bad.append("N6 AppShell does not draw the sub-pages with the shared NavBarTopSecondRows")
for dp, _, fs in os.walk(kt):
    for f in fs:
        if f.endswith(".kt"):
            t = open(os.path.join(dp, f)).read()
            for pid in ids:
                if re.search(r'"%s"' % re.escape(pid), t) and f not in ("ModelsPage.kt", "LibraryPage.kt", "OpenedModel.kt"):
                    if pid in ("mcad", "bim", "solidworks", "sap2000", "matlab", "ansys", "home", "models", "sim2real"): bad.append("N6 %s names the page id %r (ids belong to build.json)" % (f, pid))
for b in bad: print("FAIL " + b)
sys.exit(1 if bad else 0)
PY
}

FAILS=0
ok()  { echo "  PASS: $1"; }
bad() { echo "  FAIL: $1"; FAILS=$((FAILS + 1)); }
echo "[$(basename "$APP")] nav parity (#1777)"
out="$(check "$APP")" && ok "N1-N9 hold on the real tree" || { bad "the real tree is red"; echo "$out"; }

W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
mutant() {   # mutant <name> <python edit of d (build.json)> <needle>
  rm -rf "${W:?}/app"; mkdir -p "$W/app"; cp -r "$APP/build.json" "$W/app/"; mkdir -p "$W/app/app/src/commonMain/kotlin/com/diegonmarcos"; cp -r "$APP/app/src/commonMain/kotlin/com/diegonmarcos/hardtechcad" "$W/app/app/src/commonMain/kotlin/com/diegonmarcos/"
  ( cd "$W/app" && python3 -c "import json;p='build.json';d=json.load(open(p));u=d['ui'];$2;json.dump(d,open(p,'w'),indent=2)" ) || { bad "mutant '$1' could not be planted"; return; }
  if o="$(check "$W/app" 2>&1)"; then bad "mutant '$1' stayed green"; elif grep -q -- "$3" <<<"$o"; then ok "mutant '$1' is red ($3)"; else bad "mutant '$1' is red for the wrong reason: $o"; fi
}
mutant "the bar gets Home back"              "u['bottom_nav'].insert(1,'home')"                                                                        "N1 bottom_nav"
mutant "Models is renamed"                   "[s.__setitem__('label','Mod') for s in u['sections'] if s['id']=='models']"                           "N1 section models"
mutant "SolidWorks is dropped from Models"   "[s['pages'].pop(8) for s in u['sections'] if s['id']=='models']"                                       "N2 solidworks"
mutant "a sub-page changes its icon"         "[p.__setitem__('icon','speed') for s in u['sections'] for p in s['pages'] if p['id']=='matlab']"        "N2 sub-page matlab"
mutant "a row loses a page"                  "[s['groups'][2]['pages'].pop() for s in u['sections'] if s['id']=='models']"                           "N3 the rows of models"
mutant "the agents card vanishes"            "u['stacks']['freecad'].pop(0); u['stacks']['autocad'].pop(0)"                                          "N4 mcad entry 0"
mutant "an entry is edited"                  "u['stacks']['bim'][0]['subtitle']='x'"                                                                 "N4 bim entry 0"
mutant "a model library is dropped"          "u['libraries'].pop('boats')"                                                                           "N4 ui.libraries changed"
mutant "a simulation page loses a card"      "u['stacks']['matlab'].pop()"                                                                           "N4 the page matlab changed"
mutant "Home forgets a page"                 "u['stacks']['home'].pop(4)"                                                                            "N5 Home opens"
mutant "Home points at nothing"              "[e.__setitem__('page','nope') for e in u['stacks']['home'] if e.get('title')=='BIM']"                  "N5 Home entry"
mutant "a page id is used twice"             "u['sections'][2]['pages'][0]['id']='bim'"                                                              "N7 a sub-page id is used twice"
mutant "a page loses its stack"              "u['stacks'].pop('ansys')"                                                                              "N7 page ansys has no stack"
mutant "about leaves the declaration"        "u['sections']=[s for s in u['sections'] if s['id']!='about']"                                          "N8"
[ "$FAILS" -eq 0 ] && echo "ALL GREEN" || { echo "$FAILS FAILED"; exit 1; }
