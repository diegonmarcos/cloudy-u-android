#!/usr/bin/env bash
# test-roadmap-tree.sh — #1350 RoadMap drift guard.
#   T1 data/repos/roadmap-tree.json is exactly the render of the committed snapshot data/repos/roadmap-tree.dirs.txt
#      (data/regen-roadmap-tree.py --check).
#   T2 the rules hold on the shipped tree: separators are section titles (never folders), each section owns its
#      "<n>." folders, tooling and dot folders are hidden at every depth, the snapshot holds no hidden folder.
#   T3 the snapshot is current with the private vault when this runner can read it (--check-live); CI's token cannot
#      read a private repo, so there it SKIPS and T1 is the guard. Refresh where gh can read the vault:
#        ./data/regen-roadmap-tree.py --refresh      (then commit roadmap-tree.dirs.txt and roadmap-tree.json)
#   T4 a synthetic flat vault (test/fixtures/roadmap-flat) renders to its committed golden tree.
#   Mutations: each check must go red on its own break, on a scratch copy; one that changes nothing is itself a failure.
set -uo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok() { echo "  PASS: $1"; PASS=$((PASS+1)); }
bad() { echo "  FAIL: $1"; FAIL=$((FAIL+1)); }

rules() { # <app dir>: prints one line per violation
  python3 - "$1" <<'PY'
import json, os, re, sys
app = sys.argv[1]
rd = lambda n: open(os.path.join(app, "data/repos", n), encoding="utf-8")
t = json.load(rd("roadmap-tree.json"))
snap = [l.strip() for l in rd("roadmap-tree.dirs.txt") if l.strip()]
declared = json.load(rd("roadmap-tree.sections.json"))
HIDDEN = {"0_docs", "0_hub", "1_workflows", "_dotfiles", "a_docs"}
def num(name):
    m = re.match(r"^(\d+(?:\.\d+)*)_", name); return m.group(1) if m else ""
top = [d for d in snap if "/" not in d]
seps = {num(d): d for d in top if d.endswith("___") and num(d)}
heads = {d for n, d in seps.items() if "." not in n}
def owner(name):
    for o, children in declared.items():
        if name in children and o in top: return o
    parts = num(name).split(".")
    for k in range(len(parts) - 1, 0, -1):
        if ".".join(parts[:k]) in seps: return seps[".".join(parts[:k])]
    return ""
if t.get("_schema") != "cloud-me-roadmap-tree/v1": print("schema is not cloud-me-roadmap-tree/v1")
secs = t.get("sections", [])
if {s.get("separator") for s in secs if s.get("separator")} != heads: print("the sections are not the vault's top separators")
for s in secs:
    if s.get("separator") and (not s.get("title") or s["title"].endswith("_")): print(f"section title {s.get('title')!r} keeps its suffix")
drawn = []
def walk(f, holder):
    drawn.append(f["path"])
    want = f["path"].rsplit("/", 1)[0] if "/" in f["path"] else owner(f["path"])
    if holder != want: print(f"{f['path']} sits under {holder or 'Other'}, not {want or 'Other'}")
    for c in f.get("children", []): walk(c, f["path"])
for s in secs:
    for f in s.get("folders", []): walk(f, s.get("separator", ""))
if heads & set(drawn): print("a section separator is drawn as a folder")
if any(p.split("/")[0] in HIDDEN or any(q.startswith(".") for q in p.split("/")) for p in drawn): print("a hidden tooling or dot folder is in the tree")
if sorted(drawn) != sorted(d for d in snap if d not in heads): print("the tree does not draw every snapshot folder exactly once")
if any(p.split("/")[0] in HIDDEN or any(q.startswith(".") for q in p.split("/")) for p in snap): print("the snapshot holds a hidden folder")
if any(c not in top for cs in declared.values() for c in cs): print("a declared folder is not in the vault")
if t.get("folder_count") != len(drawn): print(f"folder_count {t.get('folder_count')} vs {len(drawn)} drawn")
if app == os.environ.get("APP_REAL") and len(drawn) < 50: print(f"only {len(drawn)} folders drawn")
PY
}
export APP_REAL="$APP"

# the synthetic flat vault and its golden render: every ownership rule, independent of what the real vault holds today
golden() { # <app dir>
  python3 - "$1" "$APP/test/fixtures/roadmap-flat" <<'PY'
import importlib.util, json, os, sys
sp = importlib.util.spec_from_file_location("regen", os.path.join(sys.argv[1], "data/regen-roadmap-tree.py"))
r = importlib.util.module_from_spec(sp); sys.dont_write_bytecode = True; sp.loader.exec_module(r)
d = sys.argv[2]
got = r.text(r.render(open(d + "/dirs.txt").read().split(), json.load(open(d + "/sections.json"))))
sys.exit(0 if got == open(d + "/tree.json").read() else 1)
PY
}

echo "== T1 roadmap-tree.json is the render of its snapshot =="
if (cd "$APP" && python3 data/regen-roadmap-tree.py --check >/dev/null); then ok "roadmap-tree.json is current with roadmap-tree.dirs.txt"; else bad "roadmap-tree.json drifted from its snapshot — run ./data/regen-roadmap-tree.py"; fi
echo "== T2 the tree follows the rules =="
r="$(rules "$APP")"; if [ -z "$r" ]; then ok "separators are titles, tooling folders hidden, folders only"; else bad "rules"; echo "$r" | sed 's/^/        /'; fi
echo "== T3 the snapshot is current with the vault (when readable) =="
(cd "$APP" && python3 data/regen-roadmap-tree.py --check-live); rc=$?
case $rc in 0) ok "the snapshot matches the vault";; 3) ok "vault not readable here: skipped, T1 guards the committed snapshot";; *) bad "the vault moved past the snapshot — ./data/regen-roadmap-tree.py --refresh";; esac

echo "== T4 the synthetic flat vault renders to its golden tree =="
if golden "$APP"; then ok "fixture render equals test/fixtures/roadmap-flat/tree.json"; else bad "the flat-layout fixture renders differently"; fi

echo "== mutations =="
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
mk() { rm -rf "$W/a"; mkdir -p "$W/a/data/repos"; cp "$APP/data/regen-roadmap-tree.py" "$W/a/data/"; cp "$APP"/data/repos/roadmap-tree.* "$W/a/data/repos/"; }
sum_tree() { cat data/regen-roadmap-tree.py data/repos/roadmap-tree.* | cksum; }
apply() { local before; before="$(sum_tree)"; eval "$1" >/dev/null 2>&1; [ "$(sum_tree)" != "$before" ]; }
red_check() { mk; if ! (cd "$W/a" && apply "$2"); then bad "mutation changed nothing: $1"; elif (cd "$W/a" && python3 data/regen-roadmap-tree.py --check >/dev/null 2>&1); then bad "NOT red: $1"; else ok "red: $1"; fi; }
red_rules() { mk; if ! (cd "$W/a" && apply "$2"); then bad "mutation changed nothing: $1"; elif [ -z "$(rules "$W/a")" ]; then bad "NOT red: $1"; else ok "red: $1"; fi; }
red_golden() { mk; if ! (cd "$W/a" && apply "$2"); then bad "mutation changed nothing: $1"; elif golden "$W/a" 2>/dev/null; then bad "NOT red: $1"; else ok "red: $1"; fi; }
# targets are picked by role from the tree (d), never by a folder's name
edit() { printf '%s' "python3 -c \"import json;p='data/repos/roadmap-tree.json';d=json.load(open(p));s=d['sections'];$1;json.dump(d,open(p,'w'))\""; }
red_check "a folder added to the snapshot without a re-render" "echo '2.9___New' >> data/repos/roadmap-tree.dirs.txt"
red_check "the generated tree edited by hand" "$(edit "s[0]['folders'][0]['name']+='-renamed'")"
red_check "the generator stops hiding _dotfiles" "sed -i 's/\"_dotfiles\", /\"_none\", /' data/regen-roadmap-tree.py; echo '_dotfiles' >> data/repos/roadmap-tree.dirs.txt"
red_rules "a dot folder leaks into the tree" "$(edit "f=s[0]['folders'][0];f['children'].append({'name':'.obsidian','path':f['path']+'/.obsidian','children':[]});d['folder_count']+=1")"
red_rules "a section separator drawn as a folder" "$(edit "s[1]['folders'].insert(0,{'name':s[1]['separator'],'path':s[1]['separator'],'children':[]});d['folder_count']+=1")"
red_rules "a folder in the wrong section" "$(edit "s[0]['folders'].append(s[1]['folders'].pop())")"
red_rules "a section title keeps its suffix" "$(edit "s[0]['title']+='___'")"
red_rules "a section dropped" "$(edit "s.pop()")"
red_rules "the snapshot keeps a tooling folder" "echo '0_hub' >> data/repos/roadmap-tree.dirs.txt"
red_check "the declared owners are ignored" "echo '{}' > data/repos/roadmap-tree.sections.json"
red_check "the generator stops treating ___ names as separators" "sed -i 's/endswith(\"___\")/endswith(\"_________\")/' data/regen-roadmap-tree.py"
red_golden "the generator takes the shortest prefix" "sed -i 's/range(len(parts) - 1, 0, -1)/range(1, len(parts))/' data/regen-roadmap-tree.py"
red_golden "the generator ignores the declared owners" "sed -i 's/if named.get(name) in top:/if False:/' data/regen-roadmap-tree.py"

echo; echo "== RESULT: $PASS passed, $FAIL failed =="
[ "$FAIL" -eq 0 ]
