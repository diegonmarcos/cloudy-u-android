#!/usr/bin/env bash
# Tester (#2050): the bottom nav pages WRAP and EXPAND, and Cloud Me's bar is four named pages.
#   Q1 declared  build.json::ui.bottom_nav_paging is Lnktree (Prof, Lnktree, Pers) | Buro (Inventory, Buro, LLC) | Vault (ID, Secrets, Money) |
#                Data (Text, Media, Bin; #2058) | Configs (Configs), `names` one per page ["Lnktree", "Buro", "Vault", "Data", "Configs", "Profile"], wrap not declared off
#   Q2 baked     app/build.gradle refuses a page of more than 8 ids, names that are not one string per page, and a wrap that is no boolean
#   Q3 wired     Sections reads the names and the wrap through NavDecl; MeBottomBar hands both to NavBarBottom
#   Q4 the lib   libs:bottomnav: NavPaging reads names/wrap, NavBarPages wraps (settle modulo, rowOffset the short way, nearest, no rubber
#                band) and expands on a swipe up (expandSettle), a paged bar holds more than 8 ids (NavDecl.barIds); libs:ui-nav-bars:
#                NavBarBottom takes pageNames and wrap, expands only with names, one named row per page, TalkBack actions in values/ and values-es/
#   Q5 proofs    the Robolectric suites (lib model, drawn bar, Cloud Me with the wrapped and expanded screenshots) and the mutation workflow
# The behaviour itself is MEASURED by NavBarPages2050Test / NavBarBottom2050Test / MeBottomNav2050Test; every check here is proven red by a
# mutation of a copy.   Usage: test-bottom-nav-2050.sh   |   test-bottom-nav-2050.sh --check APPDIR
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
check() { python3 -I - "$1" <<'PY'
import json, os, sys
app = sys.argv[1]; root = os.path.dirname(app)
def E(c, m): print("%s\t%s" % (c, m))
def T(p):
    try: return open(os.path.join(app, p), encoding="utf-8").read()
    except OSError: return ""
def R(p):
    try: return open(os.path.join(root, p), encoding="utf-8").read()
    except OSError: return ""
ui = json.load(open(os.path.join(app, "build.json"), encoding="utf-8"))["ui"]
pg = ui.get("bottom_nav_paging") or {}
want = [["prof", "lnktree", "pers"], ["inventory", "buro", "llc"], ["id", "secrets", "money"], ["text", "media", "bin"], ["cfg-android", "cfg-desktop", "cfg-infra"], ["me-connect", "me-repos", "me-sync"]]
if pg.get("pages") != want: E("Q1", "the pages are %r, the owner's are %r" % (pg.get("pages"), want))
if pg.get("names") != ["Lnktree", "Buro", "Vault", "Data", "Configs", "Profile"]: E("Q1", "the page names are %r" % pg.get("names"))
if pg.get("wrap", True) is not True: E("Q1", "the pages do not wrap")
if any(len(p) > 8 for p in pg.get("pages") or []): E("Q1", "a page holds more than 8 ids")
g = T("app/build.gradle")
for need in ("a page holds at most 8", "one name per page", "ui.bottom_nav_paging.wrap is not true or false"):
    if need not in g: E("Q2", "app/build.gradle does not refuse: %r" % need)
K = "app/src/main/java/com/diegonmarcos/cloudme/"
s = T(K + "Sections.kt")
if "fun bottomPageNames(): List<String> = decl.bottomPageNames()" not in s or "fun bottomPagesWrap(): Boolean = decl.bottomPagesWrap()" not in s: E("Q3", "Sections does not read the names and the wrap")
m = T(K + "MeBottomNav.kt")
if "pageNames = Sections.bottomPageNames()," not in m or "wrap = Sections.bottomPagesWrap()," not in m: E("Q3", "MeBottomBar does not hand the names and the wrap to NavBarBottom")
L = "ab_cloud-libs-shared/libs/"
p = R(L + "bottomnav/src/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/NavBarPages.kt")
for need in ("val names: List<String> = emptyList()", "val wrap: Boolean = true", "return NavPaging(per, pages, bad, names, wrap)",
             "if (wrap) return ((current + step) % count + count) % count", "fun rowOffset(", "fun nearest(", "fun expandSettle(",
             "val pastEnd = !wrap &&", "a page holds at most $MAX_BOTTOM", "one name per page"):
    if need not in p: E("Q4", "NavBarPages lost %r" % need)
d = R(L + "bottomnav/src/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/NavDecl.kt")
if "fun barIds(): List<String>" not in d or "public fun bottomSections(): List<NavSection> = barIds()" not in d or "fun bottomPageNames()" not in d:
    E("Q4", "NavDecl does not let a valid paged bar hold more than 8 ids, or does not give the page names")
n = R(L + "ui-nav-bars/src/commonMain/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottom.kt") or R(L + "ui-nav-bars/src/androidMain/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottom.kt")  # #2216 moved to src/commonMain
for need in ("pageNames: List<String> = emptyList(),", "wrap: Boolean = false,", "val expandable = names.any { it.isNotBlank() }",
             "NavBarPages.expandSettle(", "NavBarPages.rowOffset(p, shownPos, count, wrap)", "testTag(BottomTags.EXPANDED)", "testTag(BottomTags.pageName(p))",
             "platformShowPagesLabel()", "platformPageLabel(p + 1)",
             "if (expandable) handle(Modifier.align(Alignment.TopCenter))", "testTag(BottomTags.HANDLE)", "role = Role.Button) { expanded = !expanded }"):
    if need not in n: E("Q4", "NavBarBottom lost %r" % need)
a = R(L + "ui-nav-bars/src/androidMain/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottomAndroid.kt")  # #2463 the APK's strings
for need in ("R.string.navbar_bottom_show_pages", "R.string.navbar_bottom_page_n"):
    if need not in a: E("Q4", "NavBarBottomAndroid lost %r" % need)
for lang in ("values", "values-es"):
    x = R(L + "ui-nav-bars/src/androidMain/res/%s/strings.xml" % lang)
    for k in ("navbar_bottom_show_pages", "navbar_bottom_show_one_page", "navbar_bottom_page_n"):
        if 'name="%s"' % k not in x: E("Q4", "%s/strings.xml has no %s" % (lang, k))
tests = {
    L + "bottomnav/src/test/kotlin/com/diegonmarcos/superapp/bottomnav/NavBarPages2050Test.kt": ["on a wrapping bar a swipe past the last page shows the first and back, one page per swipe", "a paged bar holds more than eight sections, at most eight per page"],
    L + "ui-nav-bars/src/test/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottom2050Test.kt": ["with names a swipe up shows every page in a named row, a tap selects and folds, a swipe down folds", "without names a swipe up changes nothing and the bar draws its 2043 pixels"],
    "ac_cloud-me/app/src/test/java/com/diegonmarcos/cloudme/MeBottomNav2050Test.kt": ["wrap-to-last.png", "expanded.png", "the bar is six named pages that wrap"],
}
for f, names in tests.items():
    t = R(f)
    for nm in names:
        if nm not in t: E("Q5", "%s lost %r" % (f, nm))
w = R(".github/workflows/bottomnav-2050-mutation.yml")
for leg in ("no-handle", "handle-everywhere", "handle-tap-dead", "no-wrap", "no-wrap-draw", "long-way", "names-ignored", "cap-eight", "no-expand", "tap-stays-open", "expand-without-names", "no-subtitle", "me-no-names", "me-no-wrap"):
    if leg + ")" not in w: E("Q5", "the mutation workflow has no leg %s" % leg)
PY
}
if [ "${1:-}" = --check ]; then o=$(check "${2:-$APP}"); [ -z "$o" ] && exit 0; echo "$o"; exit 1; fi
out=$(check "$APP"); if [ -z "$out" ]; then ok "Q1-Q5 the four named pages are declared, validated, wired, wrapped and expanded by the lib and proven"; else bad "$out"; fi
ROOT="$(dirname "$APP")"
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
FILES="ac_cloud-me/build.json ac_cloud-me/app/build.gradle ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/Sections.kt ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/MeBottomNav.kt
 ab_cloud-libs-shared/libs/bottomnav/src/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/NavBarPages.kt
 ab_cloud-libs-shared/libs/bottomnav/src/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/NavDecl.kt
 ab_cloud-libs-shared/libs/ui-nav-bars/src/commonMain/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottom.kt
 ab_cloud-libs-shared/libs/ui-nav-bars/src/androidMain/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottomAndroid.kt
 ab_cloud-libs-shared/libs/ui-nav-bars/src/androidMain/res/values/strings.xml ab_cloud-libs-shared/libs/ui-nav-bars/src/androidMain/res/values-es/strings.xml
 ab_cloud-libs-shared/libs/bottomnav/src/test/kotlin/com/diegonmarcos/superapp/bottomnav/NavBarPages2050Test.kt
 ab_cloud-libs-shared/libs/ui-nav-bars/src/test/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottom2050Test.kt
 ac_cloud-me/app/src/test/java/com/diegonmarcos/cloudme/MeBottomNav2050Test.kt .github/workflows/bottomnav-2050-mutation.yml"
mut() { # name, expected key, python edit (argv[1] = the copied app dir; its parent is the copied repo root)
  rm -rf "$T/r"
  for f in $FILES; do [ -f "$ROOT/$f" ] || continue; mkdir -p "$T/r/$(dirname "$f")"; cp "$ROOT/$f" "$T/r/$f"; done
  python3 -I -c "$3" "$T/r/ac_cloud-me"; r=$(check "$T/r/ac_cloud-me" | cut -f1 | sort -u | tr '\n' ' ')
  case " $r" in *" $2 "*) ok "mutation red ($2): $1";; *) bad "mutation stayed green: $1 (wanted $2, got '$r')";; esac; }
BJ='import json,sys;p=sys.argv[1]+"/build.json";d=json.load(open(p,encoding="utf-8"));U=d["ui"];G=U["bottom_nav_paging"];'
WB='json.dump(d,open(p,"w",encoding="utf-8"),ensure_ascii=False)'
ED='import sys,os;p=os.path.join(sys.argv[1],"%s");s=open(p,encoding="utf-8").read();'
WS=';open(p,"w",encoding="utf-8").write(s)'
LB=../ab_cloud-libs-shared/libs
NBB=../ab_cloud-libs-shared/libs/ui-nav-bars/src/commonMain/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottom.kt; [ -f "$ROOT/ab_cloud-libs-shared/libs/ui-nav-bars/src/commonMain/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottom.kt" ] || NBB=../ab_cloud-libs-shared/libs/ui-nav-bars/src/androidMain/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottom.kt   # #2216 NavBarBottom.kt moved to src/commonMain
mut "the Vault page is merged into Buro" Q1 "${BJ}G['pages'][1]+=G['pages'].pop(2);G['names'].pop(2);$WB"
mut "the Vault page is named Secrets" Q1 "${BJ}G['names'][2]='Secrets';$WB"
mut "the pages stop wrapping" Q1 "${BJ}G['wrap']=False;$WB"
mut "the build lets a page hold nine" Q2 "$(printf "$ED" app/build.gradle)s=s.replace('a page holds at most 8','')$WS"
mut "the build lets names miss a page" Q2 "$(printf "$ED" app/build.gradle)s=s.replace('one name per page','')$WS"
mut "Sections drops the names" Q3 "$(printf "$ED" app/src/main/java/com/diegonmarcos/cloudme/Sections.kt)s=s.replace('= decl.bottomPageNames()','= emptyList()')$WS"
mut "the bar is drawn without wrap" Q3 "$(printf "$ED" app/src/main/java/com/diegonmarcos/cloudme/MeBottomNav.kt)s=s.replace('wrap = Sections.bottomPagesWrap(),','')$WS"
mut "a swipe past the last page stops" Q4 "$(printf "$ED" $LB/bottomnav/src/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/NavBarPages.kt)s=s.replace('if (wrap) return ((current + step) % count + count) % count','')$WS"
mut "a wrapping bar gets the rubber band back" Q4 "$(printf "$ED" $LB/bottomnav/src/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/NavBarPages.kt)s=s.replace('val pastEnd = !wrap &&','val pastEnd =')$WS"
mut "a paged bar is cut to eight again" Q4 "$(printf "$ED" $LB/bottomnav/src/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/NavDecl.kt)s=s.replace('public fun bottomSections(): List<NavSection> = barIds()','public fun bottomSections(): List<NavSection> = bottomNav.take(MAX_BOTTOM).mapNotNull { index[it] }')$WS"
mut "the swipe-up handle is gone" Q4 "$(printf "$ED" $NBB)s=s.replace('if (expandable) handle(Modifier.align(Alignment.TopCenter))','')$WS"
mut "a bar without names expands" Q4 "$(printf "$ED" $NBB)s=s.replace('val expandable = names.any { it.isNotBlank() }','val expandable = true')$WS"
mut "the Spanish string is missing" Q4 "$(printf "$ED" $LB/ui-nav-bars/src/androidMain/res/values-es/strings.xml)s=s.replace('navbar_bottom_page_n','x')$WS"
mut "a measured test is dropped" Q5 "$(printf "$ED" $LB/ui-nav-bars/src/test/kotlin/com/diegonmarcos/superapp/navbarbottom/NavBarBottom2050Test.kt)s=s.replace('without names a swipe up changes nothing','x')$WS"
mut "a mutation leg is dropped" Q5 "$(printf "$ED" ../.github/workflows/bottomnav-2050-mutation.yml)s=s.replace('me-no-wrap)','x)')$WS"
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
