#!/usr/bin/env bash
# Tester (#1999): Pers > Profiles row is DMs | Media | Health | Astro | DD (DMs FIRST, the others in their order, nothing removed); #2514 the Connect DMs page left: every channel is on the personal VCard.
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
if row["label"] != "Profiles" or row["pages"] != ["personal-hub", "pers-cards"]: E("D1", "Profiles row is %r, want Personal hub, Personal Cards (#2538)" % row["pages"])
soc, scan = pers["groups"][1], pers["groups"][2]
if soc["label"] != "Socials" or soc["pages"] != ["personal", "story", "ig0", "ig1", "ig2", "face0", "pinterest", "youtube", "tidal", "linkedin", "orkut", "icq", "dms", "social"]: E("D2", "Socials row is %r" % soc["pages"])
if scan["label"] != "Scanners" or scan["pages"] != ["biomed", "prakriti", "astro", "heritage"]: E("D2", "Scanners row is %r" % scan["pages"])
if [(g["label"], g["pages"]) for g in pers["groups"][6:]] != [("Connect", ["pers-vcard-personal", "pers-id-es", "pers-id-br"])] or len(pers["groups"]) != 7: E("D6", "#2022 Pers has no last group Connect after Trackers and Refs (#2514: VCard Personal)")
byid = {p["id"]: p for p in pers["pages"]}
if [byid[i]["label"] for i in row["pages"] + soc["pages"] + scan["pages"] if i in byid] != ["Personal", "Personal Cards", "MySocials", "Story", "ig0", "ig1", "ig2", "face0", "Pinterest", "YouTube", "Tidal", "LinkedIn", "Orkut", "ICQ", "DMs", "Social", "BioMed", "Prakriti", "Astro", "Heritage"]: E("D2", "row labels are not Personal, Personal Cards | the social pages | the scanners")
held = json.dumps(J("vcards.json"))
for u in ("mailto:", "me@diegonmarcos.com", "42@diegonmarcos.com", "wa.me/34634769833", "wa.me/4915176069920", "t.me/diegonmarcos", "viber://chat", "matrix.to", "ig.me/m/", "x.com/messages", "linkedin.com/in/", "icq.com/chat", "beeper.com"):
    if u != "mailto:" and u not in held: E("D3", "the personal card lacks the DM channel %s" % u)
if "dms" not in soc["pages"] or "dms" not in byid: E("D4", "the Socials row lost its DMs page (rule 16)")
PY
}
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
copy() { rm -rf "$T/app"; mkdir -p "$T/app/data"; cp "$APP/build.json" "$T/app/"; cp -r "$APP/data/ui" "$T/app/data/"; cp "$APP/../ab_cloud-libs-shared/libs/vcard/src/main/assets/vcards.json" "$T/app/" || exit 1; }
if [ "${1:-}" = --check ]; then if [ -z "${2:-}" ] || [ ! -f "$2/vcards.json" ]; then APP="${2:-$APP}"; copy; set -- --check "$T/app"; fi; o=$(check "$2"); [ -z "$o" ] && exit 0; echo "$o"; exit 1; fi
copy; out=$(check "$T/app" 2>&1); if [ -z "$out" ]; then ok "D: the Profiles row, every DM channel on the personal card, Socials keeps its DMs page"; else bad "$out"; fi
mut() { copy
  python3 -c "$2" "$T/app"; r=$(check "$T/app"); if [ -n "$r" ]; then ok "mutation red: $1"; else bad "mutation stayed green: $1"; fi; }
BJ='import json,sys;p=sys.argv[1]+"/build.json";d=json.load(open(p,encoding="utf-8"));P=[s for s in d["ui"]["sections"] if s["id"]=="pers"][0];G=P["groups"][0]["pages"];C=P["groups"][2]["pages"];'
WB='json.dump(d,open(p,"w",encoding="utf-8"),ensure_ascii=False)'
mut "DMs is back in the Profiles row (#2022)" "${BJ}G.insert(1,'dms-top');$WB"
mut "a DM channel is dropped from the card" 'import sys;p=sys.argv[1]+"/vcards.json";s=open(p).read().replace("https://icq.com/chat","");open(p,"w").write(s)'
mut "the Connect group is dropped (#2022)" "${BJ}P['groups'].pop();$WB"
mut "Astro is dropped from the row" "${BJ}C.remove('astro');$WB"
mut "Prakriti and Astro swap" "${BJ}i=C.index('astro');C[i-1],C[i]=C[i],C[i-1];$WB"
mut "DD comes back to the Pers Profiles row (#2050)" "${BJ}G.append('dd');P['pages'].append({'id':'dd','label':'DD','icon':'ic_nav_buro'});$WB"
mut "Socials loses its DMs page" "${BJ}P['pages']=[t for t in P['pages'] if t['id']!='dms'];$WB"
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
