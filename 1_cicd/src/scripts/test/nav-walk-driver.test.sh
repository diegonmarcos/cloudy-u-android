#!/usr/bin/env bash
# ╔══════════════════════════════════════════════════════════════════╗
# ║ nav-walk-driver.test — the runtime nav walk's driver, offline     ║
# ╚══════════════════════════════════════════════════════════════════╝
#
# cloud-android-nav-walk.py drives a real emulator; this tester drives it against a FAKE screen (dump/tap/swipe/shell replaced),
# so the three #1760 walk failures are pinned without an emulator, each with the mutation that brings the failure back:
#
#   D1 a dropdown entry that sits more than 10 swipes down is still reached (Cloud C3: Configs sits under the whole drawer tree,
#      in the #1758 Sections group of a page below depth 0; "P6 ... no entry for section configs"). Mutation: DROPDOWN_SWIPES = 10.
#   D2 a title dropdown left open by the step before is closed before the bottom bar is read (Cloud Store: "P4 no
#      bottomnav_item_cloud on screen"). Mutation: the walker reads the bar with the popup still open.
#   D4 the dropdown is scrolled over its box, never over the visible entries' span: Cloud C3's last page entry left as a 61 px
#      sliver turned the swipe into a 21 px move, a TAP that re-opened the page and closed the dropdown. Mutation: the old span swipe.
#   D5 a dropdown scrolled to its end (Cloud C3: drawer rows only, no crumb, no entry) is still seen open and closed before the
#      bar is read. Mutation: only a crumb or an entry counts as open.
#   D3 an app whose gear opens its OWN full-screen Configs (Cloud Dialer's DialerConfigsActivity, tag dialer_configs_back) is left
#      by its back arrow before the off-bar section is entered from the dropdown ("the title dropdown did not open (to reach
#      section favorites)"). Mutation: only fleetcfg_back is recognised.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../../../.." && pwd)
WALK="$ROOT/1_cicd/src/scripts/cloud-android-nav-walk.py"

run() {  # $1 = the walker source to test; prints one line per case, exits 1 on any failed case
python3 -I - "$1" <<'PYEOF'
import importlib.util, sys, types
import xml.etree.ElementTree as ET

spec = importlib.util.spec_from_file_location("navwalk", sys.argv[1])
w = importlib.util.module_from_spec(spec); spec.loader.exec_module(w)

def node(rid, t, b=0, text=""):
    return w.Node(ET.Element("node", {"resource-id": rid, "text": text, "bounds": "[0,%d][800,%d]" % (t, b or t + 100)}))

class Screen:
    """A fake device: state -> nodes; taps, swipes and Back move the state."""
    def __init__(self): self.log = []
    def install(self):
        w.dump = lambda *a, **k: self.nodes()
        w.tap = lambda n: self.on_tap(n.rid)
        w.swipe = lambda x, y1, y2, ms=350: self.on_swipe(y1 - y2)
        w.shell = lambda cmd, timeout=90: (self.on_back() if "KEYCODE_BACK" in cmd else "")
        w.settle = lambda s=0.9: None
    def on_tap(self, rid): self.log.append(("tap", rid))
    def on_swipe(self, dy): self.log.append(("swipe", dy))
    def on_back(self): self.log.append(("back",)); return ""

def walker(sections, bottom):
    k = w.Walk.__new__(w.Walk)
    k.sections = {s: {"id": s, "label": s.title()} for s in sections}
    k.bottom = list(bottom); k.w, k.h = 1080, 2340; k.results = []; k.pkg = "x"; k.unopened = set()
    k.evidence = lambda name: None
    k.foreground = lambda: True
    k.hide_ime = lambda: None
    k.run_page = lambda *a, **kw: k.results.append({"section": a[0], "page": a[1], "status": "PASS"})
    return k

fails = 0
def ok(cond, name):
    global fails
    print(("PASS  " if cond else "FAIL  ") + name)
    fails += 0 if cond else 1

# D1: 60 rows (crumbs, pages, a long drawer tree, then the Sections group); 8 rows on screen, a swipe of 500 px moves 4 rows
class LongDropdown(Screen):
    rows = ["p%d" % i for i in range(5)] + ["drawer%d" % i for i in range(48)] + ["home", "ops", "observ", "infra", "containers", "configs", "end"]
    off = 0
    def nodes(self):
        vis = self.rows[self.off:self.off + 8]
        out = [node(w.DROPDOWN, 100, 1900), node(w.CRUMB0, 100, 180)]
        for i, r in enumerate(vis):
            out.append(node((w.ENTRY + r) if not r.startswith("drawer") else "c3_drawer_" + r, 200 + i * 200))
        return out
    def on_swipe(self, dy):
        self.off = min(self.off + 4, len(self.rows) - 8)
    def on_tap(self, rid): self.log.append(("tap", rid))
s = LongDropdown(); s.install()
k = walker(["home"], ["home"])
ok(k.pick("configs") and ("tap", w.ENTRY + "configs") in s.log, "D1 an entry 12 swipes down the dropdown is reached and tapped")

# D4: Cloud C3's shape: the one page entry left is a 61 px sliver at the top of the box, the drawer tree (no entries) fills the
# rest; a swipe under the touch slop is a TAP on what is under it (the sliver: the page re-opens and the dropdown closes)
class SliverDropdown(Screen):
    open, moved = True, 0
    def nodes(self):
        if not self.open:
            return [node(w.TITLE, 100), node(w.ITEM + "home", 2000)]
        out = [node(w.DROPDOWN, 136, 2184), node(w.ENTRY + "plugins", 136, 197)]
        out.append(node("c3_drawer_row_%d" % (self.moved // 500), 300, 380))   # the drawer tree moves under the swipes
        if self.moved >= 6000:
            out.append(node(w.ENTRY + "configs", 1900, 2000))
        return out
    def on_swipe(self, dy):
        self.log.append(("swipe", dy))
        if dy < 48: self.open = False   # a tap on the sliver
        else: self.moved += dy
s = SliverDropdown(); s.install()
k = walker(["home"], ["home"])
ok(k.pick("configs") and s.open and min(d for _, d in [x for x in s.log if x[0] == "swipe"]) >= 300,
   "D4 the dropdown is scrolled over its box, never by a sub-slop drag over a sliver entry (that taps it)")

# D2: the section-list popup is still open; Back closes it; then the bar shows
class LingeringDropdown(Screen):
    open = True
    def nodes(self):
        if self.open:
            return [node(w.DROPDOWN, 100, 1900), node(w.CRUMB0, 100, 180), node(w.ENTRY + "cloud", 200), node(w.ENTRY + "phone", 300)]
        return [node(w.TITLE, 100), node(w.CONFIGS, 100), node(w.ITEM + "cloud", 2000), node(w.ITEM + "phone", 2000)]
    def on_back(self): self.open = False; return ""
s = LingeringDropdown(); s.install()
k = walker(["cloud", "phone"], ["cloud", "phone"])
k.visit_section("cloud")
ok(not any(r["status"] == "FAIL" for r in k.results) and ("tap", w.ITEM + "cloud") in s.log,
   "D2 a dropdown left open is closed before the bottom bar is read")

# D5: the dropdown scrolled to its end shows drawer rows only (no crumb, no entry): it is still open and is closed before the bar is read
class EndScrolledDropdown(LingeringDropdown):
    def nodes(self):
        if self.open:
            return [node(w.DROPDOWN, 136, 2184), node("navtop1_actions", 136, 1917), node("c3_drawer_page_observ_mesh", 1739, 1815)]
        return super().nodes()
s = EndScrolledDropdown(); s.install()
k = walker(["cloud", "phone"], ["cloud", "phone"])
k.visit_section("cloud")
ok(not s.open and not any(r["status"] == "FAIL" for r in k.results), "D5 a dropdown scrolled past its crumbs and entries is still seen open and closed")

# D3: the gear opens the app's own full-screen Configs; its back arrow returns to the shell; only then is the section entered
class OwnConfigs(Screen):
    state = "main"
    def nodes(self):
        if self.state == "cfg":
            return [node("dialer_configs", 0, 2340), node("dialer_configs_back", 100), node("fleetcfg_general", 300)]
        return [node(w.TITLE, 100), node(w.CONFIGS, 100), node(w.ITEM + "home", 2000)]
    def on_tap(self, rid):
        self.log.append(("tap", rid))
        if rid == w.CONFIGS: self.state = "cfg"
        elif rid == "dialer_configs_back": self.state = "main"
    def on_back(self):
        self.log.append(("back",)); self.state = "main"; return ""
s = OwnConfigs(); s.install()
k = walker(["home", "favorites"], ["home"])
seen = []
k.enter_section = lambda sid: (seen.append(s.state), None)[1]
k.visit_section("favorites")
ok(seen == ["main"] and ("tap", "dialer_configs_back") in s.log, "D3 the app's own Configs screen is left by its back arrow before the dropdown is used")
# D6 #2449 a paged bar: an item on another page is found by swiping; an item on NO page is still a red row (a dropped item)
class PagedBar(Screen):
    pages = [["prof", "pers"], ["llc", "id"], ["media", "bin"]]
    at = 0
    def nodes(self): return [node(w.TITLE, 100)] + [node(w.ITEM + i, 2000) for i in self.pages[self.at]]
for sid, found in (("media", True), ("dropped", False)):
    s = PagedBar(); s.install()
    k = walker(["prof", sid], ["prof", sid]); k.bar_pages = 3
    def bar_shell(cmd, timeout=90, s=s):
        if cmd.startswith("input swipe"):
            x1, x2 = int(cmd.split()[2]), int(cmd.split()[4])
            s.at = max(0, min(2, s.at + (1 if x2 < x1 else -1)))
        return ""
    w.shell = bar_shell
    k.visit_section(sid)
    red = [r for r in k.results if r["status"] == "FAIL"]
    ok((not red and ("tap", w.ITEM + sid) in s.log) if found else (len(red) == 1 and "no bottomnav_item_dropped" in red[0]["failures"][0]),
       "D6 a paged bar: %s" % ("an item on its third page is reached" if found else "a dropped item stays red"))

# D7 #2449 one dump timeout is retried after a reconnect; two raise
import subprocess
for n, want in ((1, "<x>"), (2, None)):
    asked = []
    def slow(cmd, timeout=90, n=n):
        asked.append(cmd)
        if len(asked) <= n: raise subprocess.TimeoutExpired(cmd, timeout)
        return "<x>"
    w.shell, w.adb = slow, lambda *a, **k: None
    try: got = w.read_hierarchy()
    except subprocess.TimeoutExpired: got = None
    ok(got == want and len(asked) == 2, "D7 %d dump timeout(s): %s" % (n, "read again" if want else "raised, the page goes red"))

# D8 #2449 the shards cover every row once, whatever the count
rows = [("s", i) for i in range(628)]
ok(sum((w.shard_rows(rows, i, 12) for i in range(1, 13)), []) == rows and max(len(w.shard_rows(rows, i, 12)) for i in range(1, 13)) <= 53,
   "D8 12 shards of 628 rows: every row in exactly one, none over 53")

# D9 #2449 a project entry removed from the dropdown turns the walk red
s = Screen(); s.install()
w.dump = lambda *a, **k: [node(w.DROPDOWN, 100, 1900), node(w.CRUMB0, 100, 180), node(w.ENTRY + "prj-home", 200)]
k = walker(["projects"], ["projects"]); k.strip_tab = lambda pid: False
ok(k.goto("prj-gone", "Gone") == "the dropdown lists no entry for page prj-gone", "D9 a dropdown entry that is gone is red")
# D10 P7 a declared external page: left and Back returns is green; never left, or never back, is red
ok(w.external_pages([{"id": "topics", "pages": [{"id": "a"}, {"id": "tg", "external": True}, {"id": "n", "pages": [{"id": "d", "external": True}]}]}])
   == {("topics", "tg"), ("topics", "d")}, "D10 the external pages are read from the declaration, nested ones too")
def external(leaves, backs_needed):
    s = Screen(); s.install()
    state = {"out": False, "backs": 0}
    k = walker(["topics"], ["topics"])
    state["out"] = leaves
    k.foreground = lambda: not state["out"]
    def ext_shell(cmd, timeout=90):
        if "KEYCODE_BACK" in cmd:
            state["backs"] += 1
            if state["backs"] >= backs_needed: state["out"] = False
        return ""
    w.shell = ext_shell
    k.check_page = lambda section, label, via, pid=None: ({"alive": "ok"}, [] if not via else ["via"])
    return k.check_external("topics", "Telegram", "tg")
ok(external(True, 2) == ({"alive": "ok", "external": "left, back after 2"}, []), "D10 an external page left and returned from is green")
ok(external(False, 1)[1] == ["P7 the page is declared external but the app was not left"], "D10 an external page that never left is red")
ok(external(True, 99)[1] == ["P7 Back did not return to the app from the external page (5 presses)"], "D10 an app Back never returns to is red")
print("%d failed" % fails)
sys.exit(1 if fails else 0)
PYEOF
}

echo "── the walker as committed"
run "$WALK"

# every mutation must turn its case red
mutate() {  # $1 name, $2 python expression rewriting `s`
  local m; m=$(mktemp -d)
  python3 -I -c "import sys; s=open(sys.argv[1]).read(); t=$2; assert t!=s, 'mutation did not apply'; open(sys.argv[2],'w').write(t)" "$WALK" "$m/walk.py"
  if run "$m/walk.py" >"$m/out" 2>&1; then echo "FAIL  mutation survived: $1"; cat "$m/out"; rm -rf "$m"; exit 1; fi
  echo "PASS  mutation caught: $1 ($(grep -m1 '^FAIL' "$m/out"))"
  rm -rf "$m"
}
echo "── mutations"
mutate "the dropdown is read 10 swipes deep" 's.replace("DROPDOWN_SWIPES = 40", "DROPDOWN_SWIPES = 10")'
mutate "the bar is read with a dropdown open" 's.replace("if not any(n.rid.startswith(ITEM) for n in nodes) and dropdown_open(nodes):", "if False:")'
mutate "only fleetcfg_back leaves a Configs screen" 's.replace("next((n for n in cfg_nodes if n.rid.endswith(\"_configs_back\")), None)", "None").replace("elif cfg_nodes and find(cfg_nodes, TITLE) is None", "elif False")'
mutate "the swipe spans the visible entries" 's.replace("        if box is not None:\n            swipe(box.cx, box.b - 20, max(box.t + 20, box.b - 520), 300)", "        if entries:\n            top, bottom = min(n.t for n in entries), max(n.b for n in entries)\n            swipe(entries[0].cx, bottom - 20, max(top + 20, bottom - 500), 300)\n        elif box is not None:\n            swipe(box.cx, box.b - 20, max(box.t + 20, box.b - 520), 300)")'
mutate "only a crumb or an entry means the dropdown is open" 's.replace("find(nodes, DROPDOWN) is not None or ", "")'
mutate "a paged bar is read on its first page only" 's.replace("pages = getattr(self, \"bar_pages\", 0)", "pages = 0")'
mutate "a dump timeout is not retried" 's.replace("        adb(\"wait-for-device\", timeout=60)\n        return shell(cmd)", "        raise")'
mutate "an external page need not leave the app" 's.replace("        if not left:\n", "        if False:\n")'
mutate "Back is not required to return" 's.replace("        if not self.foreground():\n            return {\"external\"", "        if False:\n            return {\"external\"")'
echo "nav-walk-driver: all cases passed, 9 mutations caught"
