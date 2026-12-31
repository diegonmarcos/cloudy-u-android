#!/usr/bin/env bash
# Tester (#2305): Cloud Me > Lnktree > Projects > Unix is generated from Cloud C3's Projects declaration (ac_cloud-c3/build.json
# ui.projects_nav.area_overrides pj-unix) by data/regen-proj-row.py. G1 the committed row, page files and links are what the declaration
# produces; G2 every link the row had before it was generated is still in it (test/fixtures/proj-repo-urls-1932.json). Each is proven red
# by a mutation of a copy.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
check() {  # check <cloud me dir> <c3 dir> : prints problems
  python3 -I "$1/data/regen-proj-row.py" --check 2>&1 | grep -v '^$'
  python3 -I - "$1" "$APP/test/fixtures/proj-repo-urls-1932.json" <<'PY'
import json, os, sys
app, base = sys.argv[1], json.load(open(sys.argv[2], encoding="utf-8"))
for pid, url in base.items():
    if not pid.startswith("pj-unix-"): continue
    f = os.path.join(app, "data/ui/lnktree/pj-unix", pid + ".json")
    if not os.path.exists(f) or json.load(open(f, encoding="utf-8"))[0].get("url") != url: print("G2\t%s lost its link %s" % (pid, url))
PY
}
out=$(check "$APP"); if [ -z "$out" ]; then ok "G1 G2 the Unix row is Cloud C3's declaration and keeps its links"; else bad "$out"; fi
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mut() {  # mut <name> <python edit of $T> <expected line prefix>
  rm -rf "$T/m"; mkdir -p "$T/m/ac_cloud-me/data/web" "$T/m/ac_cloud-me/data/ui/lnktree" "$T/m/ac_cloud-c3"
  cp "$APP/build.json" "$T/m/ac_cloud-me/"; cp "$APP/data/regen-proj-row.py" "$T/m/ac_cloud-me/data/"; cp "$APP/data/web/me-links.json" "$T/m/ac_cloud-me/data/web/"
  cp -r "$APP/data/ui/lnktree/pj-unix" "$T/m/ac_cloud-me/data/ui/lnktree/pj-unix"; cp "$APP/../ac_cloud-c3/build.json" "$T/m/ac_cloud-c3/"
  python3 -I -c "$2" "$T/m"; r=$(check "$T/m/ac_cloud-me"); if echo "$r" | grep -q "^$3"; then ok "mutation red: $1"; else bad "mutation stayed green: $1"; fi; }
ED='import sys
def ed(f, a, b):
    p = sys.argv[1] + "/" + f; s = open(p, encoding="utf-8").read(); assert a in s, a; open(p, "w", encoding="utf-8").write(s.replace(a, b, 1))
'
mut "Cloud C3 renames a project" "${ED}ed('ac_cloud-c3/build.json', 'Cloudy-Linux', 'Cloudy-Penguin')" DRIFT
# JSON-aware: only the block the generator reads (ui.projects_nav) is edited; the same repo name elsewhere in the file feeds nothing here
mut "Cloud C3 adds a repo view" 'import json,sys
p=sys.argv[1]+"/ac_cloud-c3/build.json"; d=json.load(open(p,encoding="utf-8")); n=json.dumps(d["ui"]["projects_nav"],ensure_ascii=False); assert "cloudy-u-linux" in n
d["ui"]["projects_nav"]=json.loads(n.replace("cloudy-u-linux","cloud-me-pub-stack",1)); json.dump(d,open(p,"w",encoding="utf-8"),ensure_ascii=False)' DRIFT
mut "the row is edited by hand" "${ED}ed('ac_cloud-me/build.json', 'Cloudy-Android', 'SuperApp')" DRIFT
mut "a page file is edited by hand" "${ED}ed('ac_cloud-me/data/ui/lnktree/pj-unix/pj-unix-cloudme.json', 'cloud-me-___', 'cloud-me')" DRIFT
mut "a link entry is edited by hand" "${ED}ed('ac_cloud-me/data/web/me-links.json', '\"label\": \"Cloudy-C3\"', '\"label\": \"Cloudy\"')" DRIFT
mut "a stale page file stays" 'import sys;open(sys.argv[1]+"/ac_cloud-me/data/ui/lnktree/pj-unix/pj-unix-old.json","w").write("[]")' DRIFT
mut "a current link is dropped" 'import os,sys;os.remove(sys.argv[1]+"/ac_cloud-me/data/ui/lnktree/pj-unix/pj-unix-cloudy.json")' G2
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
