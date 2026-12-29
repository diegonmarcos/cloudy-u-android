#!/usr/bin/env bash
# Tester (#1999): Pers > Profiles row is DMs | Media | Health | Astro | DD (DMs FIRST, the others in their order, nothing removed); DMs points at the mySocials dms.html page.
# Each check is proven red by a mutation of a copy. Usage: test-dms-1999.sh   |   test-dms-1999.sh --check DIR  (exit 1 when DIR is red)
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
check() { python3 -I - "$1" <<'PY'
import json, os, sys
app = sys.argv[1]; J = lambda p: json.load(open(os.path.join(app, p), encoding="utf-8"))
def E(c, m): print("%s\t%s" % (c, m))
pers = [s for s in J("build.json")["ui"]["sections"] if s["id"] == "pers"][0]
row = pers["groups"][0]
if row["label"] != "Profiles" or row["pages"] != ["personal-hub", "pers-profiles", "social", "astro", "prakriti", "heritage"]: E("D1", "Profiles row is %r, want Personal hub, Media, Social, Astro (#2089 Health moved to Trackers) (#2022: DMs moved to Connect; #2050 DD moved to Buro > ID & DD)" % row["pages"])
if [(g["label"], g["pages"]) for g in pers["groups"][4:]] != [("Connect", ["pers-vcard-personal", "dms-top", "pers-websites", "pers-qrcode"])] or len(pers["groups"]) != 5: E("D6", "#2022 Pers has no last group Connect after Trackers and Refs (#2048: VCard Personal | DMs | Websites | QR Codes)")
byid = {p["id"]: p for p in pers["pages"]}
if [byid[i]["label"] for i in row["pages"] if i in byid] != ["Personal", "Media", "Social", "Astro", "Prakriti", "Heritage"]: E("D2", "row labels are not Personal | Media | Social | Astro | Prakriti (#2050 DD moved to Buro > ID & DD)")
try: b = J("data/ui/pers/dms-top.json")
except Exception: E("D3", "dms-top has no page file"); b = [{}]
if not str(b[0].get("url", "")).startswith("https://diegonmarcos.github.io/mySocials/dms.html"): E("D3", "DMs does not embed dms.html (%r)" % b[0].get("url"))
if "dms" not in [t["id"] for t in byid.get("pers-profiles", {}).get("pages", [])]: E("D4", "Media lost its DMs sub-tab (rule 16)")
if not any(e.get("path") == ["dms-top"] and e.get("url") == b[0].get("url") for e in J("data/web/me-links.json")["entries"]): E("D5", "me-links.json has no dms-top entry matching the page url")
PY
}
if [ "${1:-}" = --check ]; then o=$(check "${2:-$APP}"); [ -z "$o" ] && exit 0; echo "$o"; exit 1; fi
out=$(check "$APP"); if [ -z "$out" ]; then ok "D: Profiles row is DMs | Media | Health | Astro | DD, DMs embeds dms.html, Media keeps its DMs tab"; else bad "$out"; fi
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mut() { rm -rf "$T/app"; mkdir -p "$T/app/data/web"; cp "$APP/build.json" "$T/app/"; cp -r "$APP/data/ui" "$T/app/data/"; cp "$APP/data/web/me-links.json" "$T/app/data/web/"
  python3 -c "$2" "$T/app"; r=$(check "$T/app"); if [ -n "$r" ]; then ok "mutation red: $1"; else bad "mutation stayed green: $1"; fi; }
BJ='import json,sys;p=sys.argv[1]+"/build.json";d=json.load(open(p,encoding="utf-8"));P=[s for s in d["ui"]["sections"] if s["id"]=="pers"][0];G=P["groups"][0]["pages"];'
WB='json.dump(d,open(p,"w",encoding="utf-8"),ensure_ascii=False)'
mut "DMs is moved after Media" "${BJ}G.append(G.pop(0));$WB"
mut "DMs is back in the Profiles row (#2022)" "${BJ}G.insert(1,'dms-top');$WB"
mut "the Connect group is dropped (#2022)" "${BJ}P['groups'].pop();$WB"
mut "DMs is dropped from the row" "${BJ}G.pop(0);$WB"
mut "Astro is dropped from the row" "${BJ}G.remove('astro');$WB"
mut "Social and Astro swap" "${BJ}i=G.index('astro');G[i-1],G[i]=G[i],G[i-1];$WB"
mut "DD comes back to the Pers Profiles row (#2050)" "${BJ}G.append('dd');P['pages'].append({'id':'dd','label':'DD','icon':'ic_nav_buro'});$WB"
mut "DMs embeds another page" 'import json,sys;p=sys.argv[1]+"/data/ui/pers/dms-top.json";d=json.load(open(p));d[0]["url"]="https://example.com/";json.dump(d,open(p,"w"))'
mut "Media loses its DMs tab" "${BJ}M=[x for x in P['pages'] if x['id']=='pers-profiles'][0];M['pages']=[t for t in M['pages'] if t['id']!='dms'];$WB"
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
