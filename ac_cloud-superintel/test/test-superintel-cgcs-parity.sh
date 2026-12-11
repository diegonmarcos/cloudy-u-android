#!/usr/bin/env bash
# ╔══════════════════════════════════════════════════════════════════╗
# ║ test-superintel-cgcs-parity — #2083 the CGCs move removes nothing ║
# ╚══════════════════════════════════════════════════════════════════╝
#
# CGCs left the bottom bar and became the last child page of Context (rule 16: never simplify, a reorg ships with a field-parity test).
# test/fixtures/cgcs-parity.json is the section exactly as origin/main declared it before the move. This proves, from build.json alone:
#   P1  the Context page `cgcs` equals that snapshot FIELD FOR FIELD (every key and value: id, label, icon, nav_mode, every page with its
#       label and icon, every group with its label, icon and page order), recursively, so no page, group, persona or field is gone
#   P2  CGCs is after Skills in Context, is no section any more, and is in a Context group (the nav-shape guard N10 wants every page grouped)
#   P3  every persona of personas.json that has a group is a page of the CGCs page, in a group that is its `group` (reachable from there)
# then plants a defect per rule in a scratch copy and requires RED for each.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
command -v python3 >/dev/null || { echo "ERROR: python3 is required"; exit 1; }

check() {   # check <app dir> -> prints FAIL lines, exit 1 on any
python3 - "$1" <<'PY'
import json, os, sys
app = sys.argv[1]
bad = []
def load(*p):
    with open(os.path.join(app, *p), encoding="utf-8") as f: return json.load(f)
bj = load("build.json")
snap = load("test/fixtures/cgcs-parity.json")["section"]
secs = bj["ui"]["sections"]
ctx = next((s for s in secs if s["id"] == "context"), None)
page = next((p for p in (ctx or {}).get("pages", []) if p["id"] == "cgcs"), None)
if page is None: bad.append("P1 Context has no cgcs page"); page = {}

def diff(a, b, path):
    if isinstance(a, dict) and isinstance(b, dict):
        for k in sorted(set(a) | set(b)):
            if k not in b: bad.append("P1 %s.%s was in the old section and is gone" % (path, k))
            elif k not in a: bad.append("P1 %s.%s is new (the old section had none)" % (path, k))
            else: diff(a[k], b[k], path + "." + k)
    elif isinstance(a, list) and isinstance(b, list):
        if len(a) != len(b): bad.append("P1 %s has %d entries, the old section had %d" % (path, len(b), len(a)))
        for i, (x, y) in enumerate(zip(a, b)): diff(x, y, "%s[%d]" % (path, i))
    elif a != b: bad.append("P1 %s is %r, the old section had %r" % (path, b, a))
diff(snap, page, "cgcs")

ids = [p["id"] for p in (ctx or {}).get("pages", [])]
if not ids or ids[-1] != "cgcs" or "skills" not in ids or ids.index("skills") != len(ids) - 2: bad.append("P2 CGCs is not right after Skills in Context")
if "cgcs" in [s["id"] for s in secs]: bad.append("P2 CGCs is still a section")
if "cgcs" in bj["ui"]["bottom_nav"]: bad.append("P2 CGCs is still on the bottom bar")
if not any("cgcs" in g["pages"] for g in (ctx or {}).get("groups", [])): bad.append("P2 the cgcs page is in no Context group")

personas = load("../data/fleet/app/com.diegonmarcos.cloudsuperintel/personas.json")["personas"]
groups = {g["id"]: g["pages"] for g in page.get("groups", [])}
for p in personas:
    if not p.get("group"): continue
    if p["id"] not in [q["id"] for q in page.get("pages", [])]: bad.append("P3 persona %r is no page of CGCs" % p["id"])
    if p["id"] not in groups.get(p["group"], []): bad.append("P3 persona %r is not in its group %r of CGCs" % (p["id"], p["group"]))
for b in bad: print("FAIL " + b)
sys.exit(1 if bad else 0)
PY
}

FAILS=0
ok()  { echo "  PASS: $1"; }
bad() { echo "  FAIL: $1"; FAILS=$((FAILS + 1)); }

echo "[superintel-cgcs-parity] CGCs under Context, nothing removed"
out="$(check "$APP")" && ok "P1-P3 hold on the real tree" || { bad "the real tree is red"; echo "$out"; }

W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
mutant() {   # mutant <name> <python edit of build.json in the copy: d is the document> <needle expected in the output>
  rm -rf "$W/app" "$W/data"; cp -r "$APP" "$W/app"
  mkdir -p "$W/data/fleet/app"; cp -r "$APP/../data/fleet/app/com.diegonmarcos.cloudsuperintel" "$W/data/fleet/app/"
  ( cd "$W/app" && python3 -c "import json;p='build.json';d=json.load(open(p));c=[x for s in d['ui']['sections'] if s['id']=='context' for x in s['pages'] if x['id']=='cgcs'][0];ctx=[s for s in d['ui']['sections'] if s['id']=='context'][0]
$2
json.dump(d,open(p,'w'),indent=2)" )
  if out="$(check "$W/app" 2>&1)"; then bad "mutant '$1' stayed green"; elif grep -q -- "$3" <<<"$out"; then ok "mutant '$1' is red ($3)"; else bad "mutant '$1' is red for the wrong reason: $out"; fi
}
mutant "a persona page is dropped"   "c['pages'].pop()"                                   "P1 cgcs.pages has"
mutant "a group is dropped"          "c['groups'].pop()"                                  "P1 cgcs.groups has"
mutant "a group page is dropped"     "c['groups'][0]['pages'].pop()"                      "P1 cgcs.groups\[0\].pages has"
mutant "a page icon is changed"      "c['pages'][0]['icon']='x'"                          "P1 cgcs.pages\[0\].icon is"
mutant "the two rows are lost"       "del c['nav_mode']"                                  "P1 cgcs.nav_mode was in the old section"
mutant "a group is renamed"          "c['groups'][1]['label']='Builders'"                 "P1 cgcs.groups\[1\].label is"
mutant "a field is added"            "c['pages'][2]['extra']=1"                           "P1 cgcs.pages\[2\].extra is new"
mutant "CGCs moves before Skills"    "ctx['pages'].insert(0, ctx['pages'].pop())"         "P2 CGCs is not right after Skills"
mutant "CGCs returns as a section"   "d['ui']['sections'].append(dict(c))"                "P2 CGCs is still a section"
mutant "CGCs is in no Context group" "ctx['groups']=[g for g in ctx['groups'] if g['id']!='cgcs']" "P2 the cgcs page is in no Context group"
mutant "a persona leaves its group"  "g=c['groups'][0];g['pages'].remove('math');c['groups'][1]['pages'].append('math')" "P3 persona 'math' is not in its group"

echo; [ "$FAILS" -eq 0 ] && echo "ALL PASS" || { echo "$FAILS FAILED"; exit 1; }
