#!/usr/bin/env bash
# cloud-mail's navigation is ONE declaration (#868): build.json::ui, read through libs:bottomnav's NavDecl.
#
#   N1  ui.bottom_nav is the seven section ids Sender, Proj, Pipes, Home, Task, Contacts, Chat (#2183), ui.default_section is one of them, and Mail, Alerts and Video stay declared sections
#   N2  every section's first page is either a DESTINATION (page id = a NavHost route SternaApp serves) or a
#       `launch:<package>` hand-off; the launch pages are Cloud Tasks, Cloud Chat and Cloud Contacts, none is a destination
#   N3  app/build.gradle.kts bakes UI_BOTTOM_NAV, UI_SECTIONS_B64 and UI_DEFAULT_SECTION from build.json::ui
#   N4  the item table is DERIVED from NavDecl (no literal BottomNavItem list in Kotlin) and the island is fed from it
#   N5  no hand-rolled tab widget in the app: the All|Unread folder tabs are the shared PageTabs
#   N6  (#2214) the Sender, Proj and Pipes rows select the declared 10/20/30 tree: every declared page of the three sections has ONE
#       TagOption in TagPages.kt, its FIRST code is the #2214 code of that page (1A1.., 2A1___.., 3A1..), the #2180 code it replaces is
#       kept behind it (rollback), and Sender carries the new 1C4 Own Domains page
#   N7  (#2214 M9-M11) Intelligence is a declared section off the bar: three rows (Smart Folders, Search, OpenRouter) of three
#       pages, the first page the served route `intel`, the others row options (no composable of their own), opened from the dropdown
set -uo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
UI="$APP/app/src/main/kotlin/app/sterna/ui"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  ok: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
has() { grep -q -- "$2" "$1" && ok "$3" || bad "$3 ($1)"; }
code() { awk '{ l=$0; sub(/^[[:space:]]+/,"",l); if (l ~ /^\/\// || l ~ /^\*/ || l ~ /^\/\*/) next; print }' "$@"; }

echo "== N1/N2: the declaration =="
python3 - "$APP/build.json" "$UI/SternaApp.kt" <<'PY' && ok "bottom_nav is the seven sections (Sender Proj Pipes Home Tasks Contacts Chat; Mail Alerts Video off the bar but declared); launch pages carry launch:<package>, destinations name a served route" || bad "build.json::ui is not a valid mail nav declaration"
import json, re, sys
ui = json.load(open(sys.argv[1], encoding="utf-8"))["ui"]
app = open(sys.argv[2], encoding="utf-8").read()
bar, secs = ui["bottom_nav"], {s["id"]: s for s in ui["sections"]}
ok = bar == ["sender", "proj", "pipes", "home", "tasks", "contacts", "chat"] and all(x in secs for x in ("mail", "rss", "video")) and ui["default_section"] in bar and all(b in secs for b in bar)
launches = []
for b in bar:
    p = secs[b]["pages"][0]
    a = p.get("action", "")
    if a:
        ok = ok and a.startswith("launch:") and len(a) > 7
        launches.append(a)
    else:
        ok = ok and re.search(r'composable\(\s*"%s"' % re.escape(p["id"]), app) is not None
ok = ok and sorted(launches) == sorted(["launch:com.diegonmarcos.cloudagenda", "launch:com.diegonmarcos.comms.chat", "launch:com.diegonmarcos.cloudcontacts"])
sys.exit(0 if ok else 1)
PY

echo "== N3: baked =="
G="$APP/app/build.gradle.kts"
for f in UI_BOTTOM_NAV UI_SECTIONS_B64 UI_DEFAULT_SECTION; do has "$G" "\"$f\"" "build.gradle.kts bakes $f"; done
has "$G" 'mailUi\["sections"\]' "the sections come from build.json::ui, not a literal"

echo "== N4: derived, fed =="
BN="$UI/BottomNav.kt"; MB="$UI/MailBottomNav.kt"
has "$BN" 'NavDecl.fromBuildConfig(' "BottomNav.kt reads the declaration through NavDecl"
grep -q 'BottomNavItem(id = "' <<<"$(code "$BN")" && bad "BottomNav.kt still carries a literal item table" || ok "no literal BottomNavItem table in Kotlin"
has "$MB" 'mailNav.bottomSections()' "the island entries come from the declared bottom sections"
has "$MB" 'NavBarBottomHost(' "the bar is still the shared NavBarBottomHost"

echo "== N5: no private tab widget =="
if grep -rqE '\b(TabRow|ScrollableTabRow|PrimaryTabRow|TabLayout|NavigationBar)\b *[({]' "$APP/app/src/main" --include=*.kt; then bad "a hand-rolled tab/nav widget is back in app/src/main"; else ok "no TabRow/TabLayout/NavigationBar in app/src/main"; fi
has "$UI/inbox/InboxScreen.kt" 'NavBarTopSecondRow(' "the folder drawer's All|Unread strip is the shared NavBarTopSecondRow"

echo "== N6: the tag pages select the #2214 codes =="
python3 - "$APP/build.json" "$UI/tags/TagPages.kt" <<'PY' && ok "Sender/Proj/Pipes: every declared page selects its #2214 code first, its #2180 code kept behind it, Own Domains (1C4) declared" || bad "the tag pages do not select the declared #2214 codes"
import json, re, sys
ui = json.load(open(sys.argv[1], encoding="utf-8"))["ui"]
kt = open(sys.argv[2], encoding="utf-8").read()
want = {  # page -> (#2214 code, #2180 code or None)
    "sender": ("10___", "a___"), "sender-travel": ("1B2", "aa"), "sender-gov": ("1A2", "ab"), "sender-socials": ("1C2", "ac"),
    "sender-finance": ("1A1", "ad"), "sender-work": ("1C3", "ae"), "sender-dev": ("1C1", "af"), "sender-shopping": ("1B1", "ag"),
    "sender-subscriptions": ("1B4", "ah"), "sender-utilities": ("1A3", "ai"), "sender-personal": ("1Z1", "aj"), "sender-education": ("1A4", "ak"),
    "sender-house": ("1B3", "al"), "sender-own": ("1C4", None), "sender-others": ("1Z9", "zz"),
    "proj": ("2A___", "00___"), "proj-me": ("2A1___", "10"), "proj-work": ("2A2", "20"), "proj-c3": ("2A3___", "30"), "proj-others": ("2AZ", "90"),
    "proj-info-all": ("2B1", "IIa"), "proj-newsletters": ("2B1", "IIc"), "proj-alerts": ("2B2", "IIa"), "proj-informs": ("2B3", "IIb"),
    "proj-info-others": ("2BZ", "IIIa"), "proj-bulk-all": ("2C1", "IIIb"), "proj-ads": ("2C1", "IIIb"), "proj-spam": ("2C2", None),
    "pipes": ("3A1", "Ia"), "pipes-waiting": ("3A2", "Ib"), "pipes-done": ("3A3", "Ic"),
    "pipes-lead": ("3B1", "IVa"), "pipes-proposed": ("3B2", "IVb"), "pipes-neg": ("3B3", "IVc"), "pipes-closed": ("3B4", "IVd"),
}
secs = {s["id"]: s for s in ui["sections"]}
declared = [p["id"] for sid in ("sender", "proj", "pipes") for p in secs[sid]["pages"]]
opts = {m.group(1): re.findall(r'"([^"]+)"', m.group(2)) for m in re.finditer(r'TagOption\("([a-z0-9-]+)", tags\(([^)]*)\)', kt)}
ok = sorted(declared) == sorted(want) and sorted(opts) == sorted(want)
for page, (new, old) in want.items():
    codes = opts.get(page, [])
    ok = ok and codes[:1] == [new] and (old is None or old in codes[1:])
ok = ok and "sender-own" in secs["sender"]["groups"][0]["pages"] and [p["label"] for p in secs["sender"]["pages"] if p["id"] == "sender-own"] == ["Own Domains"]
sys.exit(0 if ok else 1)
PY

echo "== N7: the Intelligence section =="
python3 - "$APP/build.json" "$UI/SternaApp.kt" "$UI/MailBottomNav.kt" <<'PY2' && ok "Intelligence: off the bar, three rows of three, one served route, pages are row options, the dropdown never navigates to a page id" || bad "the Intelligence section is not the declared shape"
import json, re, sys
ui = json.load(open(sys.argv[1], encoding="utf-8"))["ui"]
app = open(sys.argv[2], encoding="utf-8").read(); bar = open(sys.argv[3], encoding="utf-8").read()
secs = {s["id"]: s for s in ui["sections"]}
s = secs.get("intel")
ok = s is not None and "intel" not in ui["bottom_nav"]
if ok:
    groups = [(g["label"], g["pages"]) for g in s["groups"]]
    ok = [g[0] for g in groups] == ["Smart Folders", "Search", "OpenRouter"] and all(len(p) == 3 for _, p in groups)
    ok = ok and [p for _, ps in groups for p in ps] == [p["id"] for p in s["pages"]] and s["pages"][0]["id"] == "intel"
    ok = ok and re.search(r'composable\(\s*"intel"', app) is not None
    ok = ok and all(re.search(r'composable\(\s*"%s"' % re.escape(p["id"]), app) is None for p in s["pages"][1:])
    ok = ok and "IntelPages.isSection(e.sectionId)" in bar
sys.exit(0 if ok else 1)
PY2

echo
echo "passed=$PASS failed=$FAIL"
[ "$FAIL" = 0 ]
