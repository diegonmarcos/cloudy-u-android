#!/usr/bin/env bash
# test-superintel-directory - #2544: the MCP directory moved to Cloud Me (ac_cloud-me/data/mcp/directory.json); Cloud SI shows a copy.
#   D1  the served dataset and the seed are byte copies of the Cloud Me source (cloud-android-mcp-directory.py check)
#   D2  nothing of the directory of before the move is gone or changed: every key, area, category, company, KG, row and field
#       (test/data/directory-before-2544.json); only `_doc` was rewritten and `via` added where an entry had none
#   D3  every entry carries a via
# then plants a mutation per rule in a scratch copy and requires RED for each.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
command -v python3 >/dev/null || { echo "ERROR: python3 is required"; exit 1; }

check() {   # check <root> -> prints FAIL lines, exit 1 on any
  local rc=0
  python3 -I "$ROOT/1_cicd/src/scripts/cloud-android-mcp-directory.py" check "$1" || rc=1
  python3 -I - "$1" <<'PY' || rc=1
import json, os, sys
root = sys.argv[1]
def load(p):
    with open(os.path.join(root, p), encoding="utf-8") as f: return json.load(f)
old = load("ac_cloud-superintel/test/data/directory-before-2544.json")
now = load("data/fleet/app/com.diegonmarcos.cloudsuperintel/directory.json")
bad = []
def kept(a, b, at):
    if isinstance(a, dict):
        if not isinstance(b, dict): bad.append("D2 %s changed" % at); return
        for k, v in a.items():
            if at == "$" and k == "_doc": continue
            if k not in b: bad.append("D2 %s.%s is gone" % (at, k))
            else: kept(v, b[k], "%s.%s" % (at, k))
        added = set(b) - set(a) - {"via"}
        if added: bad.append("D2 %s gained %s" % (at, sorted(added)))
    elif isinstance(a, list):
        if not isinstance(b, list) or len(a) != len(b): bad.append("D2 %s lost or gained rows" % at); return
        for i, (x, y) in enumerate(zip(a, b)): kept(x, y, "%s[%d]" % (at, i))
    elif a != b: bad.append("D2 %s changed" % at)
kept(old, now, "$")
if list(old["public_kgs"]) != list(now["public_kgs"]): bad.append("D2 the KG domains changed order")
for b in bad: print("FAIL " + b)
sys.exit(1 if bad else 0)
PY
  return $rc
}

fail=0
if out=$(check "$ROOT"); then echo "ok   the copies equal the Cloud Me source, nothing of before is gone, every entry has a via"; else echo "$out"; fail=1; fi

W="$(mktemp -d)"; trap 'rm -rf -- "$W"' EXIT
S=ac_cloud-me/data/mcp/directory.json
A=data/fleet/app/com.diegonmarcos.cloudsuperintel/directory.json
B=ac_cloud-superintel/app/src/main/assets/si/seed/directory.json
reset() { for p in "$S" "$A" "$B" ac_cloud-superintel/test/data/directory-before-2544.json; do mkdir -p "$W/$(dirname "$p")"; cp "$ROOT/$p" "$W/$p"; done; }
edit() { python3 -I - "$W" "$1" <<'PY'
import json, os, sys
root, code = sys.argv[1:3]
p = "ac_cloud-me/data/mcp/directory.json"
d = json.load(open(os.path.join(root, p), encoding="utf-8"))
exec(code)
body = json.dumps(d, indent=1, ensure_ascii=False) + "\n"
for q in (p, "data/fleet/app/com.diegonmarcos.cloudsuperintel/directory.json", "ac_cloud-superintel/app/src/main/assets/si/seed/directory.json"):
    open(os.path.join(root, q), "w", encoding="utf-8").write(body)
PY
}
mutant() {   # mutant <name> <rule> <command>
  reset; eval "$3"
  if out=$(check "$W"); then echo "FAIL mutation '$1' NOT caught"; fail=1
  elif grep -q "$2" <<<"$out"; then echo "ok   mutation '$1' caught"
  else echo "FAIL mutation '$1' went red for another reason: $out"; fail=1; fi
}
mutant "a hand-edited served copy"  "differs from" 'sed -i "s/Gmail/Gmai1/" "$W/$A"'
mutant "a hand-edited seed"         "differs from" 'sed -i "s/Gmail/Gmai1/" "$W/$B"'
mutant "a dropped company"          "D2" "edit \"d['categories'][2]['companies'].pop()\""
mutant "a dropped category"         "D2" "edit \"d['categories'].pop()\""
mutant "a dropped KG"               "D2" "edit \"d['public_kgs']['wiki'].pop()\""
mutant "a dropped field"            "D2" "edit \"del d['categories'][0]['companies'][0]['desc']\""
mutant "a changed description"      "D2" "edit \"d['me'][0]['desc']='x'\""
mutant "a dropped row"              "D2" "edit \"d['groups'][0]['rows'].pop()\""
mutant "a dropped area"             "D2" "edit \"d['areas'].pop()\""
mutant "a changed via"              "D2" "edit \"d['cloudy_tools'][0]['via']='services'\""
mutant "an entry without a via"     "has no via" "edit \"del d['public_kgs']['math'][0]['via']\""
exit $fail
