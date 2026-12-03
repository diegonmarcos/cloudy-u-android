#!/usr/bin/env bash
# Tester (#2033 point 6): Notify > Boards > Markets is a FULL market data page and a superset of the persistent Markets
# badge; every source it reads is declared in build.json (ui.notification_center.markets_board), keyless and https; the
# Kotlin holds no endpoint of its own. Static contract (the render is pinned by MarketsBoard2033ComposeTest, the parsers by
# MarketsFullTest); each check is proven red by a mutation of a copy.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
D=app/src/main/java/com/diegonmarcos/superapp
FILES="launcher/AggregatorPanels.kt boards/markets/MarketsBoard.kt boards/markets/MarketsFull.kt boards/markets/MarketsBoardRepo.kt notificationcenter/MarketsBadgeService.kt notificationcenter/MarketsBadgeLines.kt"
check() { python3 - "$1" <<'PY'
import json, os, re, sys
app = sys.argv[1]; D = "app/src/main/java/com/diegonmarcos/superapp"
rd = lambda p: open(os.path.join(app, D, p)).read()
panels, board, full, repo, svc, lines = (rd(p) for p in ("launcher/AggregatorPanels.kt", "boards/markets/MarketsBoard.kt",
    "boards/markets/MarketsFull.kt", "boards/markets/MarketsBoardRepo.kt", "notificationcenter/MarketsBadgeService.kt", "notificationcenter/MarketsBadgeLines.kt"))
bj = json.load(open(os.path.join(app, "build.json")))
nc = bj["ui"]["notification_center"]
if not re.search(r'"board_markets" -> com\.diegonmarcos\.superapp\.boards\.markets\.MarketsBoard\.Board\(\)', panels):
    print("M1 the Markets board kind does not draw MarketsBoard")
stack = [p for s in bj["ui"]["sections"] if isinstance(s, dict) for p in s.get("stack_markets", [])]
if not any(p.get("kind") == "board_markets" for p in stack): print("M2 stack_markets does not draw board_markets")
if "MarketsBadgeLines.assemble(" not in svc or "l.bigText" not in svc or "l.actions" not in svc: print("M3 the badge does not post the shared MarketsBadgeLines")
if "for (l in m.badge.lines)" not in board: print("M4 the board does not draw every badge line")
for need in ("for (c in d.classes) AssetTable(", "CurveCard(cv)", "CurveChart(id, snaps)", "for (f in MarketsFull.QUOTE_FIELDS)", "for (t in MarketsFull.TENORS)", "spreadBp(", "p.policy.attribution", "cv.curve.attribution"):
    if need not in board: print("M5 the board lost: %s" % need)
for f in ("last", "change", "change_pct", "day_range", "previous_close", "range_52w", "volume", "time", "age", "source"):
    if '"%s"' % f not in full: print("M6 the quote table lost the field %s" % f)
for src in (board, full, repo):
    if re.search(r'"https?://', src): print("M7 an endpoint is written in Kotlin instead of build.json"); break
mb = nc.get("markets_board")
if not mb: print("M8 build.json declares no markets_board")
else:
    eps = [mb["quote_source"]["endpoint"]] + [c[k] for c in mb.get("curves", []) for k in ("endpoint", "endpoint_year_ago") if c.get(k)] + [p["endpoint"] for p in mb.get("policy", [])]
    for e in eps:
        if not e.startswith("https://") or re.search(r'(api_?key|apikey|token)=', e, re.I): print("M8 not a keyless https endpoint: %s" % e)
    cids = [c["id"] for c in mb.get("curves", [])]
    if "ust" not in cids or not any(c.startswith("ecb") for c in cids): print("M9 the US Treasury and euro area curves are not both declared")
    # #2046 adds classes (futures, bond_prices) after the #2033 five: those five stay, in order (rule 16, add-only)
    if [c["id"] for c in mb.get("classes", [])][:5] != ["equity", "fx", "rates", "commodities", "crypto"]: print("M10 the asset classes differ")
    badge = [p for p in nc["producers"] if p.get("id") == "markets_prices"][0]
    syms = {i["symbol"] for c in mb.get("classes", []) for i in c["instruments"]}
    miss = [i["symbol"] for i in badge.get("instruments", []) if i["symbol"] not in syms]
    if miss: print("M11 badge instruments missing from the board: %s" % miss)
    for c in mb.get("curves", []) + mb.get("policy", []):
        if not c.get("terms") or not c.get("attribution"): print("M12 %s carries no terms or attribution" % c["id"])
used = set(re.findall(r'R\.string\.(mkboard_[a-z0-9_]+)', board))
for loc in ("values", "values-es"):
    s = open(os.path.join(app, "app/src/main/res", loc, "strings.xml")).read()
    have = set(re.findall(r'name="(mkboard_[a-z0-9_]+)"', s))
    if used - have: print("M13 %s lacks %s" % (loc, sorted(used - have)))
PY
}
out=$(check "$APP"); if [ -z "$out" ]; then ok "M1-M13 board kind, shared badge lines, full tables, curves, declared keyless sources, strings"; else bad "$out"; fi
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mut() { rm -rf "$T/app"; mkdir -p "$T/app/app/src/main/res/values" "$T/app/app/src/main/res/values-es"
  for f in $FILES; do mkdir -p "$T/app/$D/$(dirname "$f")"; cp "$APP/$D/$f" "$T/app/$D/$f"; done
  cp "$APP/build.json" "$T/app/build.json"; cp "$APP/app/src/main/res/values/strings.xml" "$T/app/app/src/main/res/values/"
  cp "$APP/app/src/main/res/values-es/strings.xml" "$T/app/app/src/main/res/values-es/"
  python3 -c "$3" "$T/app/$2"; r=$(check "$T/app"); if [ -n "$r" ]; then ok "mutation red: $1"; else bad "mutation stayed green: $1"; fi; }
rep() { echo "import sys;p=sys.argv[1];s=open(p).read();assert '$1' in s, 'anchor';open(p,'w').write(s.replace('$1','$2',1))"; }
mb() { echo "import sys,json;p=sys.argv[1];d=json.load(open(p));m=d['ui']['notification_center']['markets_board'];$1;json.dump(d,open(p,'w'))"; }
mut "board kind back to the badge card" "$D/launcher/AggregatorPanels.kt" "$(rep 'boards.markets.MarketsBoard.Board()' 'launcher.BoardBadgeBody(panel.resource)')"
mut "badge builds its own text again" "$D/notificationcenter/MarketsBadgeService.kt" "$(rep 'MarketsBadgeLines.assemble(' 'OwnLines.assemble(')"
mut "board skips the badge lines" "$D/boards/markets/MarketsBoard.kt" "$(rep 'for (l in m.badge.lines)' 'for (l in m.badge.lines.take(1))')"
mut "yield curve chart dropped" "$D/boards/markets/MarketsBoard.kt" "$(rep 'CurveChart(id, snaps)' 'Unit')"
mut "52-week range dropped" "$D/boards/markets/MarketsFull.kt" "$(rep '"range_52w", ' '')"
mut "an endpoint hardcoded in Kotlin" "$D/boards/markets/MarketsBoardRepo.kt" "$(rep 'const val PREFS' 'val X = "https://example.org"; const val PREFS')"
mut "a keyed endpoint" build.json "$(mb "m['curves'][0]['endpoint']+='&api_key=x'")"
mut "the ECB curve undeclared" build.json "$(mb "m['curves']=[c for c in m['curves'] if not c['id'].startswith('ecb')]")"
mut "a badge instrument dropped from the board" build.json "$(mb "m['classes'][3]['instruments']=[i for i in m['classes'][3]['instruments'] if i['symbol']!='GC=F']")"
mut "attribution dropped" build.json "$(mb "m['policy'][1]['attribution']=''")"
mut "a Spanish string missing" app/src/main/res/values-es/strings.xml "$(rep 'name="mkboard_tenor"' 'name="mkboard_tenorX"')"
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
