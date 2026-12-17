#!/usr/bin/env bash
# Cloud ▸ tabs: App | WebApps | Setup. Cloud ▸ WebApps (#2148, regression of #1062's embedded site pane) is a NATIVE icon grid of the Kotlin/Wasm web
# builds of the Cloud APKs: the page's own build.json group `tile_groups_webapps`, drawn by GroupedTilesFragment like Cloud ▸ Apps, a tap opens
# the app's web build in the embedded browser. Phone ▸ WebApps is a different page, also native (data/phone-webapps.json, the app's own icons).
#   T1 the Cloud section lists exactly apps, webapps, configs, in that order, read App | WebApps | Setup
#   T2 Cloud WebApps is a facet with `no_subtabs`, no child pages (sub_pages/menu/tabs/hub_sections), no url, no site address
#   T3 field parity with the pre-regression list: every one of the 17 Cloud APK web builds is present with the Apps page's label, glyph and its web link
#   T4 Cloud WebApps and Phone WebApps stay different: no phone web URL in the Cloud grid; Phone is native too (phone-webapps.json), no_subtabs, no site pane
#   T5 the Kotlin side drops child pages for `no_subtabs` pages, routes `tile_groups_<page>` ahead of the plain grid and draws it wrapped
#   T6 the embedded pane (Phone WebApps) keeps its contract: UA marker on embed pages only, no floating Back, refresh, offline message, link rules
#   M1..M6 mutants (child row re-added, no_subtabs dropped, grid replaced by a placeholder, a tile lost, Cloud showing phone apps, parser guard removed)
#          must each turn the checker red
set -uo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
J="$APP/build.json"; PW="$APP/data/phone-webapps.json"
SRC="$APP/app/src/main/java/com/diegonmarcos/superapp/launcher"
WP="$SRC/WebPageFragment.kt"; SEC="$SRC/Sections.kt"; NAV="$SRC/LauncherNavController.kt"; GT="$SRC/GroupedTilesFragment.kt"
for f in "$J" "$PW" "$WP" "$SEC" "$NAV" "$GT"; do [ -f "$f" ] || { echo "ERROR: missing $f" >&2; exit 2; }; done

# The checker: prints one FAIL line per broken rule, nothing when all hold. Arguments: build.json, phone-webapps.json.
checker() {
python3 - "$1" "$2" <<'PY'
import json, sys
b = json.load(open(sys.argv[1])); pw = json.load(open(sys.argv[2]))
S = {x["id"]: x for x in b["ui"]["sections"]}
cloud, phone = S["cloud"], S["phone"]
bad = []
vis = [p for p in cloud["pages"] if not p.get("hidden")]
if [p["id"] for p in vis] != ["apps", "webapps", "configs"]: bad.append("T1 order " + ",".join(p["id"] for p in vis))
if [p["label"] for p in vis] != ["App", "WebApps", "Setup"]: bad.append("T1 labels " + ",".join(p["label"] for p in vis))
w = [p for p in cloud["pages"] if p["id"] == "webapps"][0]
if w.get("placeholder"): bad.append("T2 Cloud WebApps is a placeholder")
if not w.get("facet"): bad.append("T2 Cloud WebApps is not a facet (the native grid)")
if w.get("no_subtabs") is not True: bad.append("T2 Cloud WebApps does not declare no_subtabs")
for k in ("sub_pages", "menu", "tabs", "hub_sections", "pages", "url", "webapps_base", "webapps_path"):
    if w.get(k): bad.append("T2 Cloud WebApps declares %s" % k)
# pre-regression field parity: the Kotlin/Wasm web builds of the Cloud APKs (the cloud-webapps site's wasm list), id -> label, glyph
EXP = [("cloud-dialer","Dialer","ic_p_dialer"),("cloud-myterminal","MyTerm.","ic_code"),("cloud-code","Code","ic_ide"),("cloud-nav","Navigation","ic_nav"),
 ("cloud-news","News","ic_rss"),("cloud-wallet","Wallet","ic_wallet"),("cloud-me","Me","ic_vcard"),("cloud-browser","Browser","ic_world"),
 ("cloud-vault","Vault","ic_vault"),("cloud-office","Office","ic_sheets"),("cloud-camera","Camera","ic_camera"),("cloud-notes","Notes","ic_notes"),
 ("cloud-search","Search","ic_cloud_search"),("cloud-tools-small-llms","Tools","ic_tools_small_llms"),("cloud-store","Store","ic_refresh"),
 ("cloud-drive","Drive","ic_drive")]   # #2159 no cloud-account: Account is a SuperApp page, not an app tile
groups = cloud.get("tile_groups_webapps") or []
if len(groups) != 1: bad.append("T3 Cloud WebApps has %d groups, expected 1" % len(groups))
g0 = groups[0] if groups else {}
base = "https://diegonmarcos.github.io/cloud-web/apps/"
if g0.get("tiles"): bad.append("T3 the group lists its own tiles (labels and glyphs are the Apps tiles', declared once)")
if g0.get("web_base") != base: bad.append("T3 web_base is %r, expected %r" % (g0.get("web_base"), base))
ids = g0.get("web_builds") or []
if ids != [e[0] for e in EXP]: bad.append("T3 web_builds differ: missing=%s extra=%s" % (sorted({e[0] for e in EXP} - set(ids)), sorted(set(ids) - {e[0] for e in EXP})))
# each is a real Apps-page tile (the label and glyph the Cloud Apps page draws, which the grid reuses)
apps = {}
def walk(ts):
    for t in ts:
        yield t; yield from walk(t.get("children") or [])
for g in cloud["tile_groups"]:
    for t in walk(g["tiles"]):
        tg = t.get("target", "")
        if tg.startswith("extapp:") and "#" not in tg: apps.setdefault(tg[7:], t)
for app, label, icon in EXP:
    a = apps.get(app)
    if not a: bad.append("T3 %s is not a Cloud Apps tile" % app)
    elif (a["label"], a["icon"]) != (label, icon): bad.append("T3 %s differs from its Apps tile (%s/%s)" % (app, a["label"], a["icon"]))
# phone stays a different page
pu = {a["url"] for g in pw["groups"] for a in g["apps"] if a.get("url")}
links = [(g0.get("web_base", "") + i + "/") for i in ids]
leak = [u for u in links if u in pu or "cloud-web/apps/" not in u]
if leak: bad.append("T4 Cloud WebApps shows non-Cloud-APK links: %s" % leak[:3])
pp = [p for p in phone["pages"] if p["id"] == "webapps"][0]
if pp.get("no_subtabs") is not True: bad.append("T4 Phone WebApps does not declare no_subtabs")
if not pp.get("facet"): bad.append("T4 Phone WebApps is not the native page")
for k in ("sub_pages", "menu", "tabs", "hub_sections", "pages", "url", "webapps_base", "webapps_path"):
    if pp.get(k): bad.append("T4 Phone WebApps declares %s (no child pages, and no site pane with its own tab row)" % k)
pg = phone.get("tile_groups_webapps") or []
if len(pg) != 1 or pg[0].get("phone_webapps") is not True or pg[0].get("web_builds"): bad.append("T4 Phone WebApps is not drawn from phone-webapps.json")
for m in bad: print("FAIL " + m)
PY
}

# Kotlin-side rules; reads the three sources given as arguments (sections, nav controller, grouped tiles)
kotlin_rules() {
  local sec="$1" nav="$2" gt="$3"
  grep -qF 'po.optBoolean("no_subtabs", false)' "$sec" && grep -qF 'if (subArr != null && !noSubtabs)' "$sec" \
    && grep -qF 'po.optJSONArray("tabs")?.takeUnless { noSubtabs }' "$sec" && grep -qF 'po.optJSONArray("hub_sections")?.takeUnless { noSubtabs }' "$sec" \
    || echo "FAIL T5 Sections.kt no longer drops child pages for a no_subtabs page"
  grep -qF 'parseByPage("tile_groups_") { parsePageGroups(it) }' "$sec" && grep -qF 'sectionTileGroups.mapNotNull { sg ->' "$sec" && grep -qF 't.copy(target = "$base$app/")' "$sec" \
    || echo "FAIL T5 Sections.kt does not narrow the Apps groups to the web builds"
  grep -qF 'section.tileGroupsByPage[page.id].orEmpty().isNotEmpty() ->' "$nav" && grep -qF 'GroupedTilesFragment.newInstance(section.id, pageId = page.id)' "$nav" \
    || echo "FAIL T5 the facet router does not draw a page's own groups with GroupedTilesFragment"
  grep -qF 'if (sectionId == "cloud") item(key = "h:quick")' "$gt" && [ "$(grep -c 'TileStrip(g.tiles' "$gt")" = 1 ] && ! grep -E 'TileStrip\(g\.tiles.*(wrap|own)' "$gt" >/dev/null \
    || echo "FAIL T5 GroupedTilesFragment does not draw a page's own groups with the one Cloud Apps strip"
}

out="$(checker "$J" "$PW")"; [ -z "$out" ] && ok "T1-T4 the real build.json: App | WebApps | Setup, no_subtabs, 17 web builds with parity, Phone separate" || { while read -r l; do bad "${l#FAIL }"; done <<<"$out"; }
out="$(kotlin_rules "$SEC" "$NAV" "$GT")"; [ -z "$out" ] && ok "T5 Sections.kt drops child pages for no_subtabs; the grid is routed and drawn by the one Cloud Apps strip" || { while read -r l; do bad "${l#FAIL }"; done <<<"$out"; }

# T6 the embedded browser's contract (WebPageFragment, used by every tile that opens a site)
grep -qF 'const val UA_MARKER = " CloudSuperApp-Embed/1"' "$WP" && grep -qF 'if (embed) CloudWeb.appendUserAgent(this, UA_MARKER)' "$WP" \
  && ok "T6 the UA marker is appended on embed pages only" || bad "T6 the user-agent marker is missing or unconditional"
grep -qF 'if (!embed) Icon(painterResource(R.drawable.ic_back)' "$WP" && ok "T6 an embed page has no floating Back" || bad "T6 an embed page floats a Back control over the site"
grep -qF 'PullDownToRefresh(modifier' "$WP" && grep -qF 'internal fun PullDownToRefresh(' "$WP" && ok "T6 pull-to-refresh" || bad "T6 no pull-to-refresh"
grep -qF 'You look to be offline' "$WP" && ok "T6 an offline page says so" || bad "T6 the error page blames the wrong thing"
grep -qF 'sameSite(url, target.toString())' "$WP" && grep -qF '.launchUri(target.toString())' "$WP" && ok "T6 other sites leave through the app's link rules" || bad "T6 a link to another site loads inside the pane"
h="$(python3 -c "
import json,sys
s=[x for x in json.load(open('$J'))['ui']['sections'] if x['id']=='cloud'][0]
print(','.join(p['id'] for p in s['pages'] if p.get('hide_tabs')))")"
[ -z "$h" ] && ok "T6 no Cloud page declares hide_tabs" || bad "T6 hide_tabs is on '$h'"
! grep -rqE 'hide_tabs|hideTabs' "$APP/app/src/main" && ok "T6 the shell has no strip-hiding switch" || bad "T6 the shell can hide the tab strip"

# Mutants: each planted defect must turn the checker red (a green mutant means the guard cannot see that regression)
M="$(mktemp -d)"; trap 'rm -rf "$M"' EXIT
mut() { # name, python body mutating dict b (cloud=S['cloud'], phone=S['phone'], pw)
python3 - "$J" "$PW" "$M/b.json" "$M/p.json" <<PY
import json, sys
b = json.load(open(sys.argv[1])); pw = json.load(open(sys.argv[2]))
S = {x["id"]: x for x in b["ui"]["sections"]}; cloud, phone = S["cloud"], S["phone"]
cw = [p for p in cloud["pages"] if p["id"] == "webapps"][0]
$2
json.dump(b, open(sys.argv[3], "w")); json.dump(pw, open(sys.argv[4], "w"))
PY
if [ -n "$(checker "$M/b.json" "$M/p.json")" ]; then ok "$1 is red"; else bad "$1 stayed green: the guard cannot see it"; fi
}
mut "M1 a child page row re-added to Cloud WebApps" 'cw["sub_pages"] = [{"id":"apps","label":"Apps"},{"id":"webapps","label":"WebApps"},{"id":"configs","label":"Configs"}]'
mut "M2 no_subtabs dropped from Cloud WebApps" 'cw.pop("no_subtabs")'
mut "M2b no_subtabs dropped from Phone WebApps" '[p for p in phone["pages"] if p["id"] == "webapps"][0].pop("no_subtabs")'
mut "M3 the grid replaced by a placeholder" 'cloud.pop("tile_groups_webapps"); cw["placeholder"] = True'
mut "M3b the grid emptied (page says it is live on the device)" 'cloud["tile_groups_webapps"][0]["web_builds"] = []'
mut "M4 one web build icon lost" 'cloud["tile_groups_webapps"][0]["web_builds"].pop(5)'
mut "M5 Cloud WebApps showing the phone apps" 'g=cloud["tile_groups_webapps"][0]; u=[a["url"] for gg in pw["groups"] for a in gg["apps"] if a.get("url")]; g["web_base"]=u[0].rsplit("/",1)[0]+"/"; g["web_builds"]=[x.rstrip("/").rsplit("/",1)[1] for x in u[:17]]'
mut "M5b a phone app added to the Cloud grid" 'cloud["tile_groups_webapps"][0]["web_builds"].append("gmail")'
mut "M6b Phone WebApps back to the site pane" 'pp=[p for p in phone["pages"] if p["id"]=="webapps"][0]; pp.pop("facet"); pp["webapps_base"]="https://diegonmarcos.github.io/cloud-webapps"; pp["webapps_path"]="phone/webapps/?embed=1"'
mut "M6c a second tab row (sub_pages) on Phone WebApps" '[p for p in phone["pages"] if p["id"]=="webapps"][0]["sub_pages"]=[{"id":"apps","label":"Apps"}]'
mut "M6 Cloud WebApps back to the site pane" 'cw.pop("facet"); cw["webapps_base"]="https://diegonmarcos.github.io/cloud-webapps"; cw["webapps_path"]="?embed=1"'
# Kotlin mutants: the parser guard removed / the router branch removed must turn kotlin_rules red
sed 's/if (subArr != null \&\& !noSubtabs)/if (subArr != null)/' "$SEC" > "$M/Sections.kt"
[ -n "$(kotlin_rules "$M/Sections.kt" "$NAV" "$GT")" ] && ok "M7 sub_pages no longer dropped for no_subtabs is red" || bad "M7 stayed green"
sed 's/section.tileGroupsByPage\[page.id\].orEmpty().isNotEmpty() ->/false ->/' "$NAV" > "$M/Nav.kt"
[ -n "$(kotlin_rules "$SEC" "$M/Nav.kt" "$GT")" ] && ok "M8 grid no longer routed is red" || bad "M8 stayed green"
echo "PASS=$PASS FAIL=$FAIL"; [ "$FAIL" -eq 0 ]
