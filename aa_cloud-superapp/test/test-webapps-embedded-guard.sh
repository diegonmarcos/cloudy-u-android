#!/usr/bin/env bash
# #2148 ANTI-REGRESSION GUARD (owner order 2026-12-17). Cloud > WebApps is an EMBEDDED WEBPAGE (a WebView pane of the cloud-webapps site route
# cloud/webapps/ with the embed flag), NOT a native grid. Phone > WebApps is NATIVE (the Phone > Apps page: same Quickmarks + All components).
# Both have no child pages, no tabs, no menu. The page was made native by mistake on 2026-12-16 and the owner rejected it: this fails first.
#   G1 Cloud WebApps declares webapps_base (the site) + webapps_path (cloud/webapps/ with embed=1), no_subtabs, and NOTHING native (no tile_groups_webapps, facet, tiles)
#   G2 Cloud WebApps and Phone WebApps declare no sub_pages, tabs, menu, hub_sections
#   G3 the declaration says why (owner order 2026-12-17, embedded webpage, must not be made native)
#   G4 no native Cloud WebApps code path exists (tileGroupsByPage, web_builds, tile_groups_webapps in the Kotlin sources)
#   G5 Phone WebApps is native: no url/webapps_base, routed to SuitePhoneAppsFragment(web = true), which uses the Apps page's Quickmarks + All components
#   G6 every app of data/phone-webapps.json has a non-letter icon source: a shipped asset (a real PNG) or a declared installed_only system app
# M  mutants: native grid re-added, embed flag dropped, sub page re-added, Cloud made a facet, a Phone icon asset removed, Phone turned into an embedded url
set -uo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }

# check <build.json> <source root (app/src/main)> <assets dir> -> prints one line per violation
check() {
python3 - "$1" "$2" "$3" "$APP/data" <<'PY'
import json, os, re, sys
bj, src, assets, data = sys.argv[1:5]
d = json.load(open(bj))
secs = {s["id"]: s for s in d["ui"]["sections"]}
def page(sec, pid): return next((p for p in secs[sec]["pages"] if p["id"] == pid), {})
cw, pw = page("cloud", "webapps"), page("phone", "webapps")
bad = []
base, path = cw.get("webapps_base", "").rstrip("/"), cw.get("webapps_path", "")
if base != "https://diegonmarcos.github.io/cloud-webapps": bad.append("G1 Cloud WebApps is not the cloud-webapps site: %r" % base)
if not path.startswith("cloud/webapps/") or not re.search(r"[?&]embed=1(&|$)", path): bad.append("G1 Cloud WebApps path is not cloud/webapps/ with the embed flag: %r" % path)
if cw.get("url") or cw.get("facet") or not cw.get("no_subtabs"): bad.append("G1 Cloud WebApps must be the webapps_* pane with no_subtabs and no url/facet")
if any(k.startswith("tile_groups_webapps") or k.startswith("tiles_webapps") for k in secs["cloud"]): bad.append("G1 Cloud has a native webapps grid (tile_groups_webapps / tiles_webapps)")
for sec, p in (("cloud", cw), ("phone", pw)):
    for k in ("sub_pages", "tabs", "menu", "hub_sections", "pages"):
        if p.get(k): bad.append("G2 %s WebApps declares %s (no child pages, no tabs, no menu)" % (sec, k))
    if not p.get("no_subtabs"): bad.append("G2 %s WebApps lost no_subtabs" % sec)
doc = cw.get("_doc", "")
if "EMBEDDED WEBPAGE" not in doc or "2026-12-17" not in doc or "NOT NATIVE" not in doc: bad.append("G3 Cloud WebApps declaration lost the owner-order comment")
kt = ""
for r, _, fs in os.walk(src):
    for f in fs:
        if f.endswith(".kt"): kt += open(os.path.join(r, f), errors="replace").read()
for tok in ("tileGroupsByPage", "web_builds", "tile_groups_webapps"):
    if tok in kt: bad.append("G4 a native Cloud WebApps path is back: %s" % tok)
if pw.get("url") or pw.get("webapps_base") or pw.get("facet") or any(k.startswith("tile_groups_webapps") for k in secs["phone"]): bad.append("G5 Phone WebApps must be native: no url/webapps_base/facet/tile_groups_webapps")
sp = open(os.path.join(src, "java/com/diegonmarcos/superapp/launcher/SectionPages.kt")).read()
if 'sectionId == "phone" && pageId == "webapps"' not in sp or "SuitePhoneAppsFragment.newInstance(web = true)" not in sp: bad.append("G5 Phone WebApps is not routed to SuitePhoneAppsFragment(web = true)")
fr = open(os.path.join(src, "java/com/diegonmarcos/superapp/apps/SuitePhoneAppsFragment.kt")).read()
for tok in ('PhoneSubhead("Quickmarks")', 'PhoneSubhead("All Apps")', "allAppsItems(ctx, data)", "allApps(ctx, exclude = PhonePageFleet.exclude(ourApps), source = webSource)", "SearchFrame(session"):
    if tok not in fr: bad.append("G5 Phone WebApps no longer reuses the Apps page component: %s" % tok)
wa = json.load(open(os.path.join(data, "phone-webapps.json")))
ic = json.load(open(os.path.join(data, "phone-webapp-icons.json")))
only = set(ic.get("installed_only", {}))
for g in wa["groups"]:
    for a in g["apps"]:
        e = ic["icons"].get(a["pkg"])
        if a["pkg"] in only and not e: continue
        f = os.path.join(assets, e["file"]) if e else ""
        if not e or not os.path.exists(f) or open(f, "rb").read(4) not in (b"\x89PNG", b"\xff\xd8\xff\xe0", b"\xff\xd8\xff\xe1", b"RIFF", b"GIF8", b"\xff\xd8\xff\xdb"):
            bad.append("G6 %s has no real icon source (asset missing or not an image, not installed_only)" % a["pkg"])
print("\n".join(bad))
PY
}
SRC="$APP/app/src/main"; AST="$SRC/assets/webapp-icons"
out="$(check "$APP/build.json" "$SRC" "$AST")"
if [ -z "$out" ]; then ok "G1-G6 Cloud WebApps is the embedded site pane, Phone WebApps the native Apps page, no child pages, every icon real"; else bad "guard: $out"; fi

# mutants: each must be caught
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
mut() { # <name> <python statement on d (build.json) >
  python3 - "$APP/build.json" "$W/b.json" "$2" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
secs = {s["id"]: s for s in d["ui"]["sections"]}
cw = next(p for p in secs["cloud"]["pages"] if p["id"] == "webapps"); pw = next(p for p in secs["phone"]["pages"] if p["id"] == "webapps")
exec(sys.argv[3])
json.dump(d, open(sys.argv[2], "w"))
PY
  r="$(check "$W/b.json" "$SRC" "$AST")"
  [ -n "$r" ] && ok "mutant caught: $1" || bad "mutant NOT caught: $1"
}
mut "native grid re-added to Cloud"       'secs["cloud"]["tile_groups_webapps"] = [{"title": "WebApps", "tiles": []}]'
mut "Cloud made a facet (native route)"   'cw["facet"] = True'
mut "embed flag dropped"                  'cw["webapps_path"] = "cloud/webapps/"'
mut "wrong site route"                    'cw["webapps_path"] = "?embed=1"'
mut "sub page re-added to Cloud"          'cw["sub_pages"] = [{"id": "x", "label": "X"}]'
mut "tabs re-added to Phone"              'pw["tabs"] = ["a", "b"]'
mut "no_subtabs dropped"                  'del cw["no_subtabs"]'
mut "owner-order comment removed"         'cw["_doc"] = "a page"'
mut "Phone turned into an embedded url"   'pw["webapps_base"] = "https://diegonmarcos.github.io/cloud-webapps"'
# source mutants
cp -r "$SRC" "$W/src" 2>/dev/null
echo 'val x = "tileGroupsByPage"' > "$W/src/java/Zz.kt"
r="$(check "$APP/build.json" "$W/src" "$AST")"; [ -n "$r" ] && ok "mutant caught: native Cloud code path back" || bad "mutant NOT caught: native code path"
mkdir -p "$W/ast"; cp "$AST"/*.png "$W/ast/"; rm -f "$W/ast/com.whatsapp.w4b.png"
r="$(check "$APP/build.json" "$SRC" "$W/ast")"; [ -n "$r" ] && ok "mutant caught: a Phone icon asset removed (letter tile)" || bad "mutant NOT caught: icon asset removed"
echo "PASS=$PASS FAIL=$FAIL"; [ "$FAIL" -eq 0 ]
