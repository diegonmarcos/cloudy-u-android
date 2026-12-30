#!/usr/bin/env bash
# #2493 Cloud C3 navigation is horizontal in every section, and Infra going horizontal lost nothing.
#   N1  every parent, group, page, label, icon, id and alias of the previous Infra (fixtures/infra-2493-before.json) is still declared, in order.
#   N2  no Cloud C3 section declares a side menu, and no Kotlin of the app forces one.
#   M   each check goes RED on a mutated copy. python3 only.
set -uo pipefail
command -v python3 >/dev/null 2>&1 || { echo "ERROR python3 absent - a verdict from a missing tool is not a verdict"; exit 1; }
python3 - "$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)" <<'PY'
import copy, json, pathlib, re, sys
app = pathlib.Path(sys.argv[1])
ui = json.loads((app / "build.json").read_text())["ui"]
before = json.loads((app / "test/fixtures/infra-2493-before.json").read_text())
kotlin = [p.read_text() for d in ("app/src/main", "app/src/commonMain") for p in (app / d).rglob("*.kt")]

def parity(ui):
    now, bad = next(s for s in ui["sections"] if s["id"] == "infra"), []
    for k in ("label", "icon"):
        if now.get(k) != before["section"][k]: bad.append("infra %s changed" % k)
    for k in ("parents", "groups", "pages"):
        old = before["section"][k]
        ids = {e["id"] for e in old}
        if [e for e in now.get(k, []) if e["id"] in ids] != old: bad.append("infra %s lost, changed or reordered an entry" % k)
    bad += ["alias %s changed" % a for a, to in before["aliases"].items() if ui["aliases"]["pages"].get(a) != to]
    return bad

def horizontal(ui, kotlin):
    bad = ["section %s is nav_mode %s" % (s["id"], s["nav_mode"]) for s in ui["sections"] if not s.get("nav_mode", "horizontal_one_row").startswith("horizontal_")]
    if any(re.search(r"\brows\s*=\s*SecondRowMode\.SideMenu", t) for t in kotlin): bad.append("Kotlin forces a side menu")
    return bad

failures = 0
def check(name, bad):
    global failures
    print("  %s  %s%s" % ("FAIL" if bad else "PASS", name, "".join("\n        " + b for b in bad)))
    failures += bool(bad)

check("N1 Infra field parity", parity(ui))
check("N2 every section is horizontal", horizontal(ui, kotlin))

def mutant(name, edit, verdict):
    global failures
    m = copy.deepcopy(ui)
    edit(m, next(s for s in m["sections"] if s["id"] == "infra"))
    red = bool(verdict(m))
    print("  %s  M %s goes red" % ("PASS" if red else "FAIL", name))
    failures += not red

mutant("a dropped page", lambda u, s: s["pages"].pop(3), parity)
mutant("a page dropped from its group", lambda u, s: s["groups"][0]["pages"].pop(), parity)
mutant("a dropped alias", lambda u, s: u["aliases"]["pages"].pop(next(iter(before["aliases"]))), parity)
mutant("Infra back to vertical_side_menu", lambda u, s: s.update(nav_mode="vertical_side_menu"), lambda m: horizontal(m, kotlin))
mutant("a side menu forced in Kotlin", lambda u, s: None, lambda m: horizontal(m, kotlin + ["it.copy(rows = SecondRowMode.SideMenu)"]))
sys.exit(1 if failures else 0)
PY
