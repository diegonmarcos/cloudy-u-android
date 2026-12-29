#!/usr/bin/env bash
# Tester (#2043): the bottom nav in PAGES of icons, Cloud Me first.
#   P1 declared  build.json::ui.bottom_nav_paging is Page 1 Prof, Lnktree, Pers | Page 2 Inventory, Buro, LLC (#2048: Proj left the bar) | #2050 Page 3
#                ID, Secrets, Money | Page 4 Configs (names, wrap and the swipe-up expansion: test-bottom-nav-2050.sh); every ui.bottom_nav id
#                is on exactly one page, no other id, no empty page, one way of declaring it; ui.bottom_nav (the membership) is unchanged
#   P2 baked     app/build.gradle bakes it as UI_BOTTOM_NAV_PAGING_B64 and FAILS the build on a split that repeats, misses or adds an id
#   P3 wired     Sections reads it through NavDecl.fromBuildConfig and MeBottomBar hands Sections.bottomPages() to NavBarBottom
#   P4 the lib   libs:bottomnav NavBarPages holds the rules (18% turn, rubber band 3, one page per swipe); libs:ui-nav-bars NavBarBottom
#                draws pages only for a split of 2+ pages (else today's one row), with dots centred below the icons and no text
#   P5 proofs    the Robolectric suites (lib model, drawn bar, Cloud Me with both screenshots) and the mutation workflow exist
# The behaviour itself (snap, rubber band, dots, selection across pages, remembered page, one-page pixel parity) is MEASURED by
# NavBarBottomPages2043Test / NavBarPages2043Test / MeBottomNavPages2043Test; every check here is proven red by a mutation of a copy.
# Usage: test-bottom-nav-pages-2043.sh   |   test-bottom-nav-pages-2043.sh --check APPDIR
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
check() { python3 -I - "$1" <<'PY'
import json, os, re, sys
app = sys.argv[1]; root = os.path.dirname(app)
def E(c, m): print("%s\t%s" % (c, m))
def T(p):
    try: return open(os.path.join(app, p), encoding="utf-8").read()
    except OSError: return ""
def R(p):
    try: return open(os.path.join(root, p), encoding="utf-8").read()
    except OSError: return ""
def problems(paging, bar):
    """The rule of libs:bottomnav NavBarPages.problems, restated: every bar id on exactly one page."""
    out = []
    if not isinstance(paging, dict): return ["not an object"]
    if "icons_per_page" in paging and "pages" in paging: out.append("both icons_per_page and pages")
    if "icons_per_page" in paging and not (isinstance(paging["icons_per_page"], int) and paging["icons_per_page"] >= 1): out.append("icons_per_page < 1")
    if "pages" in paging:
        pg = paging["pages"]
        if not isinstance(pg, list) or not pg or any(not isinstance(p, list) or not p for p in pg): return out + ["pages is not a list of non-empty id lists"]
        named = [i for p in pg for i in p]
        out += ["%r on %d pages" % (i, named.count(i)) for i in sorted(set(named)) if named.count(i) > 1]
        out += ["%r is not a ui.bottom_nav id" % i for i in sorted(set(named)) if i not in bar]
        out += ["%r is on no page" % i for i in bar if i not in named]
    return out
b = json.load(open(os.path.join(app, "build.json"), encoding="utf-8")); ui = b["ui"]
bar = ui.get("bottom_nav") or []
want = [["prof", "lnktree", "pers"], ["inventory", "buro", "llc"], ["id", "secrets", "money"], ["text", "media", "bin"], ["cfg-android", "cfg-desktop", "cfg-infra"], ["me-connect", "me-repos", "me-sync"]]   # #2048, #2050 owner order (pages Lnktree | Buro | Vault | Configs)
if bar != ["prof", "lnktree", "pers", "inventory", "buro", "llc", "id", "secrets", "money", "text", "media", "bin", "cfg-android", "cfg-desktop", "cfg-infra", "me-connect", "me-repos", "me-sync"]: E("P1", "ui.bottom_nav (the bar's membership) changed: %r" % bar)   # #2048 Proj left the bar; #2050 ID, Secrets, Money and Configs joined it
pg = ui.get("bottom_nav_paging")
p = problems(pg, bar) if pg is not None else ["ui.bottom_nav_paging is not declared"]
if p: E("P1", "ui.bottom_nav_paging: %s" % "; ".join(p))
elif (pg or {}).get("pages") != want: E("P1", "the pages are %r, the owner's split is %r" % ((pg or {}).get("pages"), want))
g = T("app/build.gradle")
if 'buildConfigField "String", "UI_BOTTOM_NAV_PAGING_B64"' not in g or "b64(uiPaging)" not in g: E("P2", "app/build.gradle does not bake ui.bottom_nav_paging as UI_BOTTOM_NAV_PAGING_B64")
for need in ("every ui.bottom_nav id is on exactly one page", "which is not a ui.bottom_nav id", "on no page", "declares both icons_per_page and pages"):
    if need not in g: E("P2", "app/build.gradle does not refuse a split: %r" % need)
K = "app/src/main/java/com/diegonmarcos/cloudme/"
if "uiBottomNavPagingB64 = BuildConfig.UI_BOTTOM_NAV_PAGING_B64" not in T(K + "Sections.kt") or "decl.bottomPageIds()" not in T(K + "Sections.kt"):
    E("P3", "Sections does not read the pages from BuildConfig")
if "pages = Sections.bottomPages()" not in T(K + "MeBottomNav.kt"): E("P3", "MeBottomBar does not hand the pages to NavBarBottom")
L = "ab_cloud-libs-shared/libs/"
m = R(L + "bottomnav/src/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/NavBarPages.kt")
for need in ("TURN_FRACTION: Float = 0.18f", "RUBBER_BAND: Float = 3f", "return (current + step).coerceIn(0, count - 1)", "if (pages.size < 2 || pages.any { it.isEmpty() }) return null"):
    if need not in m: E("P4", "NavBarPages lost %r" % need)
n = R(L + "ui-nav-bars/src/commonMain/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottom.kt") or R(L + "ui-nav-bars/src/androidMain/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottom.kt")  # #2216 moved to src/commonMain
if "pages: List<List<String>> = emptyList()," not in n: E("P4", "NavBarBottom does not take the pages (default none)")
gate = n.find("val groups = NavBarPages.group(entries.map { it.id }, pages)"); row = n.find("val cell = BottomSpec.cellWidth(maxWidth, entries.size)")
if gate < 0 or row < 0 or gate > row: E("P4", "NavBarBottom does not choose the paged bar before today's one row")
pb = n[n.find("private fun PagedBar("):n.find("NAV_BAR_BOTTOM_CONTENT_TAG: String")] if "private fun PagedBar(" in n else ""
dots = pb[pb.find("testTag(BottomTags.PAGER)") - 200:] if "testTag(BottomTags.PAGER)" in pb else ""
if not dots or "Alignment.BottomCenter" not in dots or "Arrangement.spacedBy(BottomSpec.DOT_GAP)" not in dots: E("P4", "the page dots are not one centred row at the bottom of the bar")
if "Text(" in dots: E("P4", "the page indicator draws text")
if "NavBarPages.settle(" not in pb or "pos.animateTo(target.toFloat(), settleSpec)" not in pb: E("P4", "a released drag does not settle on a whole page")
if "store.write(key, target)" not in pb: E("P4", "the shown page is not remembered")
tests = {
    L + "bottomnav/src/test/kotlin/com/diegonmarcos/superapp/bottomnav/NavBarPages2043Test.kt": ["the declaration validates every section exactly once", "a swipe snaps to the next page, one page at a time, and a short one snaps back"],
    L + "ui-nav-bars/src/test/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottomPages2043Test.kt": ["a swipe slides the whole row and snaps to the next page, never half an icon", "one page draws no indicator and exactly the pixels of today's bar", "selecting a section on another page moves the bar there", "the page shown is remembered when the bar comes back"],
    "ac_cloud-me/app/src/test/java/com/diegonmarcos/cloudme/MeBottomNavPages2043Test.kt": ["page-1.png", "page-2.png"],
}
for f, names in tests.items():
    t = R(f)
    for nm in names:
        if nm not in t: E("P5", "%s lost %r" % (f, nm))
w = R(".github/workflows/bottomnav-pages-2043-mutation.yml")
for leg in ("no-turn", "half-page", "no-rubber", "dots-one-page", "dot-stuck", "no-follow", "no-remember", "decl-dup", "decl-missing", "me-one-page"):
    if leg not in w: E("P5", "the mutation workflow has no leg %s" % leg)
PY
}
if [ "${1:-}" = --check ]; then o=$(check "${2:-$APP}"); [ -z "$o" ] && exit 0; echo "$o"; exit 1; fi
out=$(check "$APP"); if [ -z "$out" ]; then ok "P1-P5 the pages are declared, validated, baked, wired, drawn by the lib and proven"; else bad "$out"; fi
ROOT="$(dirname "$APP")"
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mut() { # name, expected key, python edit (argv[1] = the copied app dir; its parent is the copied repo root)
  rm -rf "$T/r"; mkdir -p "$T/r/ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme" "$T/r/.github/workflows"
  cp "$APP/build.json" "$T/r/ac_cloud-me/"; cp "$APP/app/build.gradle" "$T/r/ac_cloud-me/app/"
  cp "$APP/app/src/main/java/com/diegonmarcos/cloudme/Sections.kt" "$APP/app/src/main/java/com/diegonmarcos/cloudme/MeBottomNav.kt" "$T/r/ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/"
  for f in ab_cloud-libs-shared/libs/bottomnav/src/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/NavBarPages.kt \
           ab_cloud-libs-shared/libs/ui-nav-bars/src/commonMain/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottom.kt \
 ab_cloud-libs-shared/libs/ui-nav-bars/src/androidMain/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottom.kt \
           ab_cloud-libs-shared/libs/bottomnav/src/test/kotlin/com/diegonmarcos/superapp/bottomnav/NavBarPages2043Test.kt \
           ab_cloud-libs-shared/libs/ui-nav-bars/src/test/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottomPages2043Test.kt \
           ac_cloud-me/app/src/test/java/com/diegonmarcos/cloudme/MeBottomNavPages2043Test.kt \
           .github/workflows/bottomnav-pages-2043-mutation.yml; do
    [ -f "$ROOT/$f" ] || continue; mkdir -p "$T/r/$(dirname "$f")"; cp "$ROOT/$f" "$T/r/$f"; done
  python3 -I -c "$3" "$T/r/ac_cloud-me"; r=$(check "$T/r/ac_cloud-me" | cut -f1 | sort -u | tr '\n' ' ')
  case " $r" in *" $2 "*) ok "mutation red ($2): $1";; *) bad "mutation stayed green: $1 (wanted $2, got '$r')";; esac; }
BJ='import json,sys;p=sys.argv[1]+"/build.json";d=json.load(open(p,encoding="utf-8"));U=d["ui"];P=U["bottom_nav_paging"]["pages"];'
WB='json.dump(d,open(p,"w",encoding="utf-8"),ensure_ascii=False)'
ED='import sys,os;p=os.path.join(sys.argv[1],"%s");s=open(p,encoding="utf-8").read();'
NBB=../ab_cloud-libs-shared/libs/ui-nav-bars/src/commonMain/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottom.kt; [ -f "$ROOT/ab_cloud-libs-shared/libs/ui-nav-bars/src/commonMain/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottom.kt" ] || NBB=../ab_cloud-libs-shared/libs/ui-nav-bars/src/androidMain/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottom.kt   # #2216 NavBarBottom.kt moved to src/commonMain
WS=';open(p,"w",encoding="utf-8").write(s)'
mut "a section on two pages" P1 "${BJ}P[0].append('llc');$WB"
mut "a section on no page" P1 "${BJ}P[1].remove('llc');$WB"
mut "an id that is no bar section (LLCs)" P1 "${BJ}P[0].insert(1,'llcs');$WB"
mut "an empty page" P1 "${BJ}P.append([]);$WB"
mut "both ways of declaring at once" P1 "${BJ}U['bottom_nav_paging']['icons_per_page']=4;$WB"
mut "the pages are not the owner's split" P1 "${BJ}P[0].reverse();$WB"
mut "the declaration is dropped" P1 "${BJ}U.pop('bottom_nav_paging');$WB"
mut "the bar's membership is reordered" P1 "${BJ}U['bottom_nav'].reverse();$WB"
mut "the pages are not baked" P2 "$(printf "$ED" app/build.gradle)s=s.replace('\"UI_BOTTOM_NAV_PAGING_B64\"','\"UI_X\"')$WS"
mut "the build no longer refuses a repeated id" P2 "$(printf "$ED" app/build.gradle)s=s.replace('every ui.bottom_nav id is on exactly one page','')$WS"
mut "Sections ignores the pages" P3 "$(printf "$ED" app/src/main/java/com/diegonmarcos/cloudme/Sections.kt)s=s.replace('uiBottomNavPagingB64 = BuildConfig.UI_BOTTOM_NAV_PAGING_B64','')$WS"
mut "the bar is drawn without its pages" P3 "$(printf "$ED" app/src/main/java/com/diegonmarcos/cloudme/MeBottomNav.kt)s=s.replace('pages = Sections.bottomPages()','')$WS"
mut "a short drag turns the page" P4 "$(printf "$ED" ../ab_cloud-libs-shared/libs/bottomnav/src/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/NavBarPages.kt)s=s.replace('= 0.18f','= 0.01f')$WS"
mut "a single page draws the indicator" P4 "$(printf "$ED" ../ab_cloud-libs-shared/libs/bottomnav/src/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/NavBarPages.kt)s=s.replace('pages.size < 2','pages.size < 1')$WS"
mut "the indicator gets a page counter" P4 "$(printf "$ED" $NBB)s=s.replace('repeat(count) { i ->','Text(\"1/2\"); repeat(count) { i ->')$WS"
mut "the row rests where the finger left it" P4 "$(printf "$ED" $NBB)s=s.replace('pos.animateTo(target.toFloat(), settleSpec)','Unit')$WS"
mut "the shown page is forgotten" P4 "$(printf "$ED" $NBB)s=s.replace('store.write(key, target)','Unit')$WS"
mut "a measured test is dropped" P5 "$(printf "$ED" ../ab_cloud-libs-shared/libs/ui-nav-bars/src/test/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottomPages2043Test.kt)s=s.replace('the page shown is remembered when the bar comes back','x')$WS"
mut "a mutation leg is dropped" P5 "$(printf "$ED" ../.github/workflows/bottomnav-pages-2043-mutation.yml)s=s.replace('no-remember','x')$WS"
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
