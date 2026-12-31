#!/usr/bin/env bash
# Tester (#2505): Prof's LLCs row became Designers, with the rows Products, Experiences and NGO below it.
#   R1 parity  nothing of the old LLCs row (test/fixtures/prof-llcs-row-2505.json) is lost: every page keeps its declaration, page file and me-links entry, field for field, in Designers or Products
#   R2 rows    the rows are Profiles, Designers, Products, Experiences, NGO, Contact, with exactly their pages, in order
#   R3 pages   every new page is declared, embeds its https page and has its me-links entry
# Each check is proven red by a mutation of a copy.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
check() { python3 - "$1" "$APP/test/fixtures/prof-llcs-row-2505.json" <<'PY'
import json, os, sys
app = sys.argv[1]; old = json.load(open(sys.argv[2], encoding="utf-8"))
load = lambda f: json.load(open(os.path.join(app, f), encoding="utf-8"))
prof = next(s for s in load("build.json")["ui"]["sections"] if s["id"] == "prof")
pages = {p["id"]: p for p in prof["pages"]}; groups = {g["id"]: g for g in prof["groups"]}
entries = {e["path"][0]: e for e in load("data/web/me-links.json")["entries"] if e.get("section") == "prof" and e.get("path")}
def file(i):
    f = "data/ui/prof/%s.json" % i
    return load(f) if os.path.isfile(os.path.join(app, f)) else None
kept = groups.get("companies", {}).get("pages", []) + groups.get("products", {}).get("pages", [])
if groups.get("companies", {}).get("icon") != old["group"]["icon"]: print("R1\tthe row lost its icon")
for p in old["pages"]:
    i = p["id"]
    if i not in kept: print("R1\t%s is in neither Designers nor Products" % i)
    if pages.get(i) != p: print("R1\tthe declaration of %s changed" % i)
    if file(i) != old["files"][i]: print("R1\tthe page file of %s changed" % i)
    if entries.get(i) != old["entries"].get(i): print("R1\tthe me-links entry of %s changed" % i)
NEW = {"kombuchaspirits": "KOMbucha&Spirits", "wellness-retreats": "Wellness&Retreats", "creativelab-sauna": "CreativeLab&Sauna", "education-sustainability": "Education & Sustainability"}
ROWS = [("Designers", ["leafy", "nexus", "stark"]), ("Products", ["terrariumsai", "kombuchaspirits"]), ("Experiences", ["wellness-retreats", "creativelab-sauna"]), ("NGO", ["education-sustainability"])]
got = [(g["label"], g["pages"]) for g in prof["groups"]]
if [g[0] for g in got] != ["Profiles"] + [r[0] for r in ROWS] + ["Contact"] or got[1:-1] != ROWS: print("R2\tthe Prof rows are %r" % got[1:])
for i, label in NEW.items():
    url = "https://diegonmarcos.github.io/%s/" % i
    if pages.get(i, {}).get("label") != label: print("R3\t%s is not declared as %s" % (i, label))
    f = file(i)
    if not f or f[0].get("url") != url or f[0].get("link") != url: print("R3\t%s does not embed %s" % (i, url))
    if entries.get(i, {}).get("url") != url: print("R3\t%s has no me-links entry" % i)
PY
}
out=$(check "$APP"); if [ -z "$out" ]; then ok "R1-R3 the old row is kept, the new rows and pages exist"; else bad "$out"; fi
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mut() { rm -rf "$T/app"; mkdir -p "$T/app"; cp "$APP/build.json" "$T/app/"; cp -r "$APP/data" "$T/app/data"
  python3 -c "$3" "$T/app"; r=$(check "$T/app"); if echo "$r" | grep -q "^$2"; then ok "mutation red: $1"; else bad "mutation stayed green: $1"; fi; }
BJ='import json,sys;p=sys.argv[1]+"/build.json";d=json.load(open(p));S={s["id"]:s for s in d["ui"]["sections"]};G={g["id"]:g for g in S["prof"]["groups"]};'
WR='json.dump(d,open(p,"w"))'
mut "TerrariumSai is lost in the move" R1 "${BJ}G['products']['pages'].remove('terrariumsai');$WR"
mut "TerrariumSai changes its icon" R1 "${BJ}[x for x in S['prof']['pages'] if x['id']=='terrariumsai'][0]['icon']='public';$WR"
mut "TerrariumSai changes its link" R1 'import json,sys;p=sys.argv[1]+"/data/ui/prof/terrariumsai.json";d=json.load(open(p));d[0]["link"]="https://diegonmarcos.com/";json.dump(d,open(p,"w"))'
mut "Designers is still LLCs" R2 "${BJ}G['companies']['label']='LLCs';$WR"
mut "the NGO row is missing" R2 "${BJ}S['prof']['groups'].remove(G['ngo']);$WR"
mut "a new page is not declared" R3 "${BJ}S['prof']['pages']=[x for x in S['prof']['pages'] if x['id']!='creativelab-sauna'];$WR"
mut "a new page file is lost" R3 'import os,sys;os.remove(sys.argv[1]+"/data/ui/prof/kombuchaspirits.json")'
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
