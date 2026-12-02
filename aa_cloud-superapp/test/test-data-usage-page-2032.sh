#!/usr/bin/env bash
# Tester (#2032): the Data Usage page is ONE implementation (libs:datamanager DataUsagePage) with three entry points: X-Ray
# Device > Data usage (page:config/data-usage, a child page like Battery), Notify > Boards > Data (kind data_usage_page) and
# the Data badge's dialog (a thin host). It keeps every field the dialog drew at 970df231 (field parity against
# test/data/data-usage-2032-before-970df231.json), adds the Source / Apps / Range / Months filters, and links Cloud Dialer's
# Usage page. Static contract (the filter logic is pinned by DataUsageFiltersTest); each check is proven red by a mutation.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
ROOT="$(cd "$APP/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
DM=ab_cloud-libs-shared/libs/datamanager/src/main/java/com/diegonmarcos/superapp/datamanager
SJ=aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp
FILES="$DM/DataUsagePage.kt $DM/DataUsageDialog.kt $DM/DataUsageFilters.kt $SJ/launcher/SectionPages.kt $SJ/launcher/AggregatorPanels.kt $SJ/devcontrol/DevControlFragment.kt $SJ/devcontrol/DataUsageFragment.kt aa_cloud-superapp/build.json aa_cloud-superapp/test/data/data-usage-2032-before-970df231.json"
check() { python3 - "$1" <<'PY'
import json, os, re, sys
root = sys.argv[1]
DM = "ab_cloud-libs-shared/libs/datamanager/src/main/java/com/diegonmarcos/superapp/datamanager"
SJ = "aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp"
rd = lambda p: open(os.path.join(root, p)).read()
page, dialog, filt = rd(DM + "/DataUsagePage.kt"), rd(DM + "/DataUsageDialog.kt"), rd(DM + "/DataUsageFilters.kt")
pages, panels, dev, frag = rd(SJ + "/launcher/SectionPages.kt"), rd(SJ + "/launcher/AggregatorPanels.kt"), rd(SJ + "/devcontrol/DevControlFragment.kt"), rd(SJ + "/devcontrol/DataUsageFragment.kt")
bj = json.loads(rd("aa_cloud-superapp/build.json"))
par = json.loads(rd("aa_cloud-superapp/test/data/data-usage-2032-before-970df231.json"))
# P1 field parity
miss = [s for s in par["strings"] + par["code"] if s not in page]
miss += [r for r in par["ranges"] if '"%s"' % r not in filt]
if miss: print("P1 the page lost %d field(s) of the dialog: %s" % (len(miss), miss[:4]))
# P2 one implementation: the dialog is a thin host, it draws no card of its own
if "DataUsagePage.Page(" not in dialog or re.search(r"fun\s+(Card|Live|StoredMonth|SimCard|DrillDown)\(", dialog):
    print("P2 the dialog is not a thin host of DataUsagePage")
# P3 X-Ray Device child page
cfg = next(s for s in bj["ui"]["sections"] if isinstance(s, dict) and s.get("id") == "config")
pg = next((p for p in cfg["pages"] if p["id"] == "data-usage"), None)
if not pg or not pg.get("hidden"): print("P3 page:config/data-usage is not declared (hidden, like Battery)")
if not re.search(r'pageId == "data-usage"\s*->\s*\n?\s*com\.diegonmarcos\.superapp\.devcontrol\.DataUsageFragment\.newInstance\(\)', pages):
    print("P3 SectionPages does not open DataUsageFragment for config/data-usage")
if "DataUsagePage.Page(" not in frag: print("P3 the X-Ray page does not draw DataUsagePage")
if "DataUsagePageNav.open(" not in dev: print("P4 X-Ray Device does not open the Data usage page")
# P5 Notify > Data
bd = next(s for s in bj["ui"]["sections"] if isinstance(s, dict) and s.get("id") == "boards")
kinds = [c["kind"] for c in bd.get("stack_data", [])]
if not kinds or kinds[0] != "data_usage_page": print("P5 Notify > Data does not lead with the Data Usage page")
if [k for k in kinds if k == "board_resources"].__len__() < 5: print("P5 the Data board lost one of its cards")
if not re.search(r'"data_usage_page" -> com\.diegonmarcos\.superapp\.devcontrol\.DataUsageBoard\(panel\.url\)', panels): print("P5 the board kind is not routed")
if "scroll = false" not in frag: print("P5 the board draws a scrolling page inside a scrolling board")
# P6 filters drawn
for need in ("DataUsageFilters.toggle(f, null)", "DataUsageFilters.WIFI", "subscriptionInfos(", "DataUsageFilters.Apps.values()", "DataUsageFilters.Range.values()", "DataUsageHistoryStore.months(ctx)", "DataUsageFilters.apps(allApps, f)", "DataUsageFilters.view(device, f)"):
    if need not in page: print("P6 the page does not apply %s" % need)
# P7 the Dialer link
if '"usage"' not in page or "DIALER_PKG" not in page or frag.count("DataUsagePage.defaultLinks(ctx)") < 2 or "defaultLinks(ctx)" not in dialog:
    print("P7 the page does not link Cloud Dialer > Configs > Usage")
PY
}
out=$(check "$ROOT"); if [ -z "$out" ]; then ok "P1-P7 parity, one page, X-Ray child, Notify > Data, filters, Dialer link"; else bad "$out"; fi
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mut() { rm -rf "$T/r"; for f in $FILES; do mkdir -p "$T/r/$(dirname "$f")"; cp "$ROOT/$f" "$T/r/$f"; done
  python3 -c "$3" "$T/r/$2"; r=$(check "$T/r"); if [ -n "$r" ]; then ok "mutation red: $1"; else bad "mutation stayed green: $1"; fi; }
rep() { echo "import sys;p=sys.argv[1];s=open(p).read();assert '$1' in s, 'anchor';open(p,'w').write(s.replace('$1','$2',1))"; }
mut "the orange-bar note dropped" "$DM/DataUsagePage.kt" "$(rep 'orange bar = mobile share of the period' 'mobile share')"
mut "the per-SIM honesty note dropped" "$DM/DataUsagePage.kt" "import sys;p=sys.argv[1];s=open(p).read();i=s.index('Small(\"⚠ Android 10+');j=s.index('\n',i);open(p,'w').write(s[:i]+'Unit'+s[j:])"
mut "the drill-down dropped" "$DM/DataUsagePage.kt" "$(rep 'DataUsageProvider.dailyForUid(' 'emptyDaily(')"
mut "the dialog draws its own card again" "$DM/DataUsageDialog.kt" "$(rep '    companion object {' '    @androidx.compose.runtime.Composable private fun Card() {}\n    companion object {')"
mut "the X-Ray page undeclared" aa_cloud-superapp/build.json "import sys,json;p=sys.argv[1];d=json.load(open(p));c=[s for s in d['ui']['sections'] if isinstance(s,dict) and s.get('id')=='config'][0];c['pages']=[x for x in c['pages'] if x['id']!='data-usage'];json.dump(d,open(p,'w'))"
mut "X-Ray Device opens the dialog again" "$SJ/devcontrol/DevControlFragment.kt" "$(rep 'DataUsagePageNav.open(' 'DataUsageDialogOpen(')"
mut "Notify > Data without the page" aa_cloud-superapp/build.json "import sys,json;p=sys.argv[1];d=json.load(open(p));b=[s for s in d['ui']['sections'] if isinstance(s,dict) and s.get('id')=='boards'][0];b['stack_data']=b['stack_data'][1:];json.dump(d,open(p,'w'))"
mut "a Data board card dropped" aa_cloud-superapp/build.json "import sys,json;p=sys.argv[1];d=json.load(open(p));b=[s for s in d['ui']['sections'] if isinstance(s,dict) and s.get('id')=='boards'][0];b['stack_data']=b['stack_data'][:-1];json.dump(d,open(p,'w'))"
mut "the Apps filter not applied" "$DM/DataUsagePage.kt" "$(rep 'DataUsageFilters.apps(allApps, f)' 'allApps')"
mut "a Range label changed" "$DM/DataUsageFilters.kt" "$(rep 'TODAY(\"Today\"), ' 'TODAY(\"Todays\"), ')"
mut "the Dialer link dropped" "$SJ/devcontrol/DataUsageFragment.kt" "$(rep 'links = DataUsagePage.defaultLinks(ctx),' 'links = emptyList(),')"
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
