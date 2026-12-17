#!/usr/bin/env bash
# Phone > Configs: the Android Settings screens grouped by topic and drawn like Quickmarks (owner request 2026-12).
#   T1 parity: every tile of the old flat list (tiles_configs, 16 pages) is still reachable, same label and same intent; the 6 Actions still exist
#   T2 seven topic groups in order (Connectivity, Display & Sound, Power & Storage, Apps, Privacy & Security, System, Developer), each wrapped
#   T3 sub pages: groups hold folders (tiles inside tiles), a folder has no target of its own and at least two screens
#   T4 every declared intent is a real Intent-scheme URI and has a fallback (its parent screen) unless it IS root Settings; ids unique; glyphs exist
#   T5 the Kotlin side: resolveActivity check, target -> fallback -> dimmed, drawn by the shared TileStrip/TileCell, Actions borrowed, folder sheet dims
#   M1..M3 mutants (a fallback removed, an old page dropped, a folder emptied) must turn the checker red
set -uo pipefail
APP="$(cd "$(dirname "$0")/.." && pwd)"
ROOT="${CLOUDY_ROOT:-$(cd "$APP/.." && pwd)}"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
J="$APP/build.json"
L="$APP/app/src/main/java/com/diegonmarcos/superapp/launcher"
for f in "$J" "$L/PhoneConfigIntents.kt" "$L/PhoneConfigsFragment.kt" "$L/LauncherNavController.kt" "$L/Sections.kt" "$L/TileFolderDialog.kt"; do [ -f "$f" ] || { echo "ERROR: missing $f" >&2; exit 2; }; done

checker() {
python3 - "$1" "$ROOT" <<'PY'
import json, sys, os, re, subprocess
b = json.load(open(sys.argv[1])); root = sys.argv[2]
S = {x["id"]: x for x in b["ui"]["sections"]}
ph, cfg = S["phone"], S["config"]
bad = []
groups = ph.get("tile_groups_configs") or []
def walk(ts):
    for t in ts:
        yield t
        yield from walk(t.get("tiles", []))
allt = [t for g in groups for t in walk(g["tiles"])]
leaves = [t for t in allt if not t.get("tiles")]
# T1 parity with the old flat list
OLD = ph.get("tiles_configs") or []
if len(OLD) != 16: bad.append("T1 the old list tiles_configs has %d tiles, expected 16" % len(OLD))
for o in OLD:
    if not any(l.get("target") == o["target"] for l in leaves): bad.append("T1 old page %s lost its intent %s" % (o["label"], o["target"]))
    if not any(t["label"].lower() == o["label"].lower() for t in allt): bad.append("T1 old page %s has no tile" % o["label"])
acts = [p["label"] for p in cfg["pages"] if p.get("is_action")]
for a in ["Update All", "KDE Connect", "Animations", "Sync Clipboard", "Saving Mode", "Focus Mode"]:
    if a not in acts: bad.append("T1 action %s is gone from the Configs section" % a)
pg = [p for p in ph["pages"] if p["id"] == "configs"][0]
if pg.get("actions_from_section") != "config": bad.append("T1 Phone Configs no longer borrows the Configs Actions")
# T2 topics
EXP = ["Connectivity", "Display & Sound", "Power & Storage", "Apps", "Privacy & Security", "System", "Developer"]
if [g["title"] for g in groups] != EXP: bad.append("T2 groups are %s" % [g["title"] for g in groups])
for g in groups:
    if g.get("wrap") is not True: bad.append("T2 group %s is not wrapped" % g["title"])
# T3 sub pages
folders = [t for t in allt if t.get("tiles")]
if len(folders) < 12: bad.append("T3 only %d folders (sub pages)" % len(folders))
for f in folders:
    if f.get("target"): bad.append("T3 folder %s has a target of its own" % f["id"])
    if len(f["tiles"]) < 2: bad.append("T3 folder %s holds %d screens" % (f["id"], len(f["tiles"])))
    if any(c.get("tiles") for c in f["tiles"]): bad.append("T3 folder %s nests a folder (one level only)" % f["id"])
for want in ("Wi-Fi", "Mobile network", "Bluetooth", "Special app access", "Developer"):
    if not any(f["label"] == want for f in folders): bad.append("T3 no %s folder" % want)
# T4 intents
IU = re.compile(r"^intent:#Intent;action=[A-Za-z0-9_.]+;(data=[^;]+;)?(S\.[A-Za-z0-9_.]+=[^;]+;)*end$")
ids = [t["id"] for t in allt]
if len(ids) != len(set(ids)): bad.append("T4 duplicate tile ids")
ROOTS = "intent:#Intent;action=android.settings.SETTINGS;end"
icons = set()
for t in allt:
    if not t.get("icon"): bad.append("T4 %s has no glyph" % t["id"])
    icons.add(t.get("icon", ""))
for t in leaves:
    tg = t.get("target", ""); fb = t.get("fallback", "")
    if tg.startswith("intent:"):
        if not IU.match(tg): bad.append("T4 %s: target is not an Intent URI: %s" % (t["id"], tg))
        if fb:
            if not IU.match(fb): bad.append("T4 %s: fallback is not an Intent URI: %s" % (t["id"], fb))
            if fb == tg: bad.append("T4 %s: fallback equals its target" % t["id"])
        elif tg != ROOTS: bad.append("T4 %s: intent has no fallback" % t["id"])
    elif not (tg.startswith("action:") or tg.startswith("page:")): bad.append("T4 %s: target %s" % (t["id"], tg))
if os.path.isdir(root):
    have = set()
    for d, _, fs in os.walk(root):
        if "/.git" in d or "node_modules" in d: continue
        if "/res/drawable" in d:
            have.update(os.path.splitext(f)[0] for f in fs if f.startswith("ic_"))
    for i in sorted(icons):
        if i not in have: bad.append("T4 glyph %s has no drawable" % i)
print("\n".join("FAIL " + x for x in bad))
PY
}
out="$(checker "$J")"
if [ -z "$out" ]; then ok "T1-T4 parity, topic groups, sub pages, intents with fallbacks, glyphs"; else while read -r l; do bad "${l#FAIL }"; done <<<"$out"; fi

# T5 Kotlin
miss() { grep -q -- "$2" "$1" || echo "FAIL T5 $(basename "$1") lacks: $2"; }
k="$( { miss "$L/PhoneConfigIntents.kt" "resolveActivity"; miss "$L/PhoneConfigIntents.kt" "Intent.parseUri"
        miss "$L/PhoneConfigIntents.kt" "tile.fallback"; miss "$L/PhoneConfigIntents.kt" "comingSoon = true"
        miss "$L/Sections.kt" 'optString("fallback"'; miss "$L/Sections.kt" 'optBoolean("wrap"'; miss "$L/Sections.kt" 'parseTileGroups("tile_groups_configs")'
        miss "$L/LauncherNavController.kt" "PhoneConfigsFragment.newInstance"
        miss "$L/PhoneConfigsFragment.kt" "PhoneConfigIntents.resolve"; miss "$L/PhoneConfigsFragment.kt" "TileStrip(g.tiles"
        miss "$L/PhoneConfigsFragment.kt" "GroupTitle(g.title"; miss "$L/PhoneConfigsFragment.kt" "TileFolderSheet("
        miss "$L/PhoneConfigsFragment.kt" "actionsFromSection"; miss "$L/PhoneConfigsFragment.kt" 'GroupTitle("Actions")'
        miss "$L/TileFolderDialog.kt" "child.comingSoon"; } )"
if [ -z "$k" ]; then ok "T5 resolveActivity -> fallback -> dimmed, shared TileStrip/TileCell, borrowed Actions, folder sheet dims"; else while read -r l; do bad "${l#FAIL }"; done <<<"$k"; fi

# mutants
mut() { # name, python edit
  local tmp; tmp="$(mktemp)"; python3 - "$J" "$tmp" "$2" <<'PY'
import json, sys
b = json.load(open(sys.argv[1])); ph = [s for s in b["ui"]["sections"] if s["id"] == "phone"][0]; g = ph["tile_groups_configs"]
exec(sys.argv[3]); json.dump(b, open(sys.argv[2], "w"))
PY
  local r; r="$(checker "$tmp")"; rm -f "$tmp"
  [ -n "$r" ] && ok "$1 turns the checker red" || bad "$1 stayed green"
}
mut M1 'g[0]["tiles"][0]["tiles"][2].pop("fallback")'
mut M2 'ph["tiles_configs"].append({"id":"x","label":"Zzz","icon":"ic_settings","target":"intent:#Intent;action=android.settings.ZZZ;end"})'
mut M3 'g[6]["tiles"][0]["tiles"][:] = g[6]["tiles"][0]["tiles"][:1]'
echo "passed=$PASS failed=$FAIL"; [ "$FAIL" -eq 0 ]
