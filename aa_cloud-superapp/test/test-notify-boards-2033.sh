#!/usr/bin/env bash
# #2033 Notify > Boards: Network, Device, Battery and Tasks ARE the status bar dropdown tables (moved whole to boards/<name>),
# the dropdowns are thin references, Mesh is Configs > VPN > Overview, Boards row B is Network, Mesh, Data, Device, Battery | X-Ray.
#  B1  ownership: the four tables live under boards/network, boards/device, boards/battery, boards/tasks (package = folder); the
#      battery table left libs:battery; build.json names each dropdown's board.
#  B2  thin references: the launcher dropdowns draw the board's table and keep no row, section or field list of their own.
#  B3  the boards draw the tables: stack_network / stack_device / stack_battery are exactly the dropdown table; Tasks leads with
#      the clock chip's table and keeps every card it had; Mesh is the mesh_overview kind on WireGuardFragment's Overview.
#  B4  RULE 16 against test/data/boards-2033-before-e9ed871f.json: every dropdown group, network table row, network section,
#      test tag and header field of e9ed871f is still drawn, and every #2017 board card is still on a board (or is a group of
#      the Device table, read through the same boards/DeviceStatusSource).
#  B5  Boards row B order and the strip alignment wiring (SectionRowStrips).
#  Every check is run again on a mutated copy, which must turn it red.
set -u
cd "$(dirname "$0")/.."
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

# check <tree> : prints OK or the problems. <tree> holds build.json, the baseline, app/src/main/java/... and the battery lib.
check() {
python3 - "$1" <<'PY'
import json, os, re, sys
T = sys.argv[1]
K = f"{T}/app/src/main/java/com/diegonmarcos/superapp"
LIB = f"{T}/libs-battery"
def read(p):
    try: return open(p, encoding="utf-8").read()
    except FileNotFoundError: return None
def code(t): return re.sub(r'/\*.*?\*/|//[^\n]*', '', t or '', flags=re.S)
probs = []
b = json.load(open(f"{T}/build.json")); base = json.load(open(f"{T}/baseline.json"))
secs = {s['id']: s for s in b['ui']['sections']}
bd = secs['boards']; comm = secs['communication']
hs = b['home_status_bar']; dds = {d['id']: d for d in hs['dropdowns']}

# B1 ownership
tables = {"network": "NetworkBoardTable", "device": "DeviceBoardTable", "battery": "BatteryBoardTable", "tasks": "TasksBoardTable"}
src = {}
for d, obj in tables.items():
    t = read(f"{K}/boards/{d}/{obj}.kt")
    if t is None: probs.append(f"B1 boards/{d}/{obj}.kt missing"); src[d] = ''; continue
    src[d] = code(t)
    if f"package com.diegonmarcos.superapp.boards.{d}\n" not in t: probs.append(f"B1 boards/{d}/{obj}.kt package is not boards.{d}")
    if f"object {obj}" not in src[d]: probs.append(f"B1 {obj} not declared")
if read(f"{LIB}/BatteryEstimatePopup.kt") is not None: probs.append("B1 the battery table is still in libs:battery")
if read(f"{K}/boards/network/NetTableReader.kt") is None or read(f"{K}/network/NetTableReader.kt") is not None: probs.append("B1 NetTableReader is not under boards/network")
for dd, board in (("left_network", "boards/network"), ("right_system", "boards/device"), ("right_battery", "boards/battery")):
    if dds.get(dd, {}).get("board") != board: probs.append(f"B1 {dd}.board is not {board}")
if b.get("tasks_popup", {}).get("board") != "boards/tasks": probs.append("B1 tasks_popup.board is not boards/tasks")

# B2 thin references: each dropdown draws the board's table, and keeps no field list
thin = {
    "network/NetworkInfoPopup.kt": ("NetworkBoardTable.FullTable(", ("PopValue(", "Section(", "NetTableReader", "DeviceStatusSource")),
    "ui/SystemInfoPopup.kt": ("DeviceBoardTable.DeviceTable(", ("Cap(", "Build.MODEL", "StatusGroups", "readUptime")),
    "cal/TasksPopup.kt": ("TasksBoardTable.TasksTable(", ("AgendaTable(", "TodoTable(", "DayTimelinesCard(", "MonthGrid")),
    "system/StatusDropdowns.kt": ("StatusGroups.", ("SystemGroups.", "DeviceStatusSource", "GroupBlock(")),
}
for f, (must, never) in thin.items():
    t = code(read(f"{K}/{f}"))
    if must not in t: probs.append(f"B2 {f} does not draw the board's table ({must})")
    for n in never:
        if n in t: probs.append(f"B2 {f} keeps its own {n}")
strip = code(read(f"{K}/launcher/LauncherStatusStrip.kt"))
if "BatteryBoardTable.show(" not in strip: probs.append("B2 the battery icon does not open the Battery board's table")
if "BatteryEstimatePopup" in strip: probs.append("B2 the strip still opens BatteryEstimatePopup")
panels = code(read(f"{K}/launcher/BoardsStatusPanels.kt"))
for call in ("NetworkBoardTable.NetworkBoard()", "DeviceBoardTable.DeviceBoard()", "BatteryBoardTable.BatteryBoard(", "TasksBoardTable.TasksBoard()"):
    if call not in panels: probs.append(f"B2 the board body does not draw {call}")
for d, obj, fn in (("network", "NetworkBoardTable", "FullTable("), ("device", "DeviceBoardTable", "DeviceTable("), ("battery", "BatteryBoardTable", "BatteryTable("), ("tasks", "TasksBoardTable", "TasksTable(")):
    board_fn = {"network": "fun NetworkBoard(", "device": "fun DeviceBoard(", "battery": "fun BatteryBoard(", "tasks": "fun TasksBoard("}[d]
    body = src[d].split(board_fn, 1)
    if len(body) < 2 or fn not in body[1][:600]: probs.append(f"B2 {obj} board does not draw its own {fn}")

# B3 the boards' stacks
def stack(p): return [(c.get('kind'), c.get('resource')) for c in bd.get('stack_' + p, [])]
# #2084 the Battery board also draws the Usage Per App table moved from Actions > Battery, after its dropdown table.
extra = {"battery": [("battery_usage_per_app", None)]}
for p, dd in (("network", "left_network"), ("device", "right_system"), ("battery", "right_battery")):
    if stack(p) != [("board_status_dropdown", dd)] + extra.get(p, []): probs.append(f"B3 stack_{p} is {stack(p)}, not the {dd} table alone")
tk = stack("tasks")
old_tasks = [(c['kind'], c['resource']) for c in base['board_stacks']['tasks']]
if not tk or tk[0] != ("board_status_dropdown", "tasks_popup"): probs.append("B3 the Tasks board does not lead with the clock chip's table")
elif tk[1:] != old_tasks: probs.append(f"B3 the Tasks board lost a card it had: {tk[1:]} != {old_tasks}")
if stack("mesh") != [("mesh_overview", None)]: probs.append(f"B3 stack_mesh is {stack('mesh')}")
agg = code(read(f"{K}/launcher/AggregatorPanels.kt"))
if '"mesh_overview" -> EmbeddedFragment(' not in agg or "WireGuardFragment.newBoardInstance()" not in agg: probs.append("B3 mesh_overview is not WireGuardFragment's board instance")
wg = code(read(f"{K}/network/WireGuardFragment.kt"))
if "if (board) MeshOverviewBoard(store) else MeshScreen(store)" not in wg: probs.append("B3 the Mesh board is not the VPN page's own store")
ms = code(read(f"{K}/network/mesh/MeshScreen.kt"))
if 'const val MESH_BOARD_SUBPAGE = "overview"' not in ms or "MeshSubpage(sp, store)" not in ms.split("fun MeshOverviewBoard(", 1)[-1][:900]:
    probs.append("B3 MeshOverviewBoard does not draw the Overview subpage")
mp = b['ui'].get('mesh_page', {})
ov = [s for t in mp.get('tabs', []) for s in t.get('subpages', []) if s.get('id') == 'overview']
if not ov: probs.append("B3 Configs > VPN declares no Overview subpage")

# B4 rule 16 against e9ed871f
for dd, groups in base['dropdown_groups'].items():
    now = [g['id'] for g in dds.get(dd, {}).get('groups', [])]
    lost = [g for g in groups if g not in now]
    if lost: probs.append(f"B4 {dd} lost groups {lost}")
nt = {g['id']: [r['id'] for r in g.get('rows', [])] for g in hs.get('network_table', {}).get('groups', [])}
for g, rows in base['network_table'].items():
    lost = [r for r in rows if r not in nt.get(g, [])]
    if lost: probs.append(f"B4 network table {g} lost rows {lost}")
for key in base['network_sections']:
    if f"{key} -> Section({key})" not in src['network']: probs.append(f"B4 the Network table lost section {key}")
alltags = src['network'] + src['device'] + src['battery'] + src['tasks'] + code(read(f"{K}/boards/StatusGroups.kt")) + \
    code(read(f"{K}/network/NetworkInfoPopup.kt")) + code(read(f"{K}/ui/SystemInfoPopup.kt")) + code(read(f"{K}/cal/TasksPopup.kt"))
for surface, tags in base['test_tags'].items():
    for t in tags:
        if f'testTag("{t}")' not in alltags: probs.append(f"B4 {surface} lost field {t}")
dev = read(f"{K}/boards/device/DeviceBoardTable.kt") or ''
m = re.search(r'HEADER_FIELDS = listOf\(([^)]*)\)', dev)
hdr = re.findall(r'"([^"]+)"', m.group(1)) if m else []
if hdr != base['device_header']: probs.append(f"B4 the Device table header {hdr} != {base['device_header']}")
for part in base['battery_popup_parts']:
    if part not in src['battery']: probs.append(f"B4 the Battery table lost {part}")
if 'StatusGroups.Groups(ctx, StatusGroups.BATTERY, "batdd")' not in src['battery']: probs.append("B4 the Battery table lost the since-last-charge groups")
if 'StatusGroups.Groups(ctx, StatusGroups.SYSTEM, "sysdd")' not in src['device']: probs.append("B4 the Device table lost its declared groups")
# every #2017 board card is still on a board, or is an app group of the Device table (same provider)
cards = {c.get('resource') for k, v in bd.items() if k.startswith('stack_') and isinstance(v, list) for c in v if c.get('kind') == 'board_resources'}
dev_groups = {{'battery_live': 'battery'}.get(g['id'], g['id']) for g in dds.get('right_system', {}).get('groups', []) if g.get('source') == 'app'}
for p in ('battery', 'network', 'device', 'data'):
    for c in base['board_stacks'][p]:
        if c['kind'] == 'board_resources' and c['resource'] not in cards and c['resource'] not in dev_groups:
            probs.append(f"B4 the #2017 {p} card {c['resource']} is on no board")
        if c['kind'] == 'board_status_dropdown' and c['resource'] not in [r for _, r in stack(p)]:
            probs.append(f"B4 the {p} board no longer draws {c['resource']}")
for c in ('network', 'sensors', 'battery', 'storage', 'data'):
    if c not in cards: probs.append(f"B4 the {c} card left the boards")

# B5 order and alignment wiring
rg = {g['id']: g['pages'] for g in comm.get('row_groups', [])}
if rg.get('xray_device') != ['boards-network', 'boards-mesh', 'boards-data', 'boards-device', 'boards-battery', 'boards-xray']: probs.append(f"B5 row B (#2053 the X-Ray Device subsection) is {rg.get('xray_device')}")
order = [p['id'] for p in bd['pages'] if not p.get('hidden')]
want = ['network', 'mesh', 'data', 'device', 'battery']
idx = [order.index(p) for p in want if p in order]
if len(idx) != len(want) or idx != sorted(idx) or idx != list(range(idx[0], idx[0] + len(want))): probs.append(f"B5 the Boards pages are not in row B order: {order}")
srs = code(read(f"{K}/launcher/SectionRowStrips.kt"))
for part in ("Modifier.width(labelWidth)", "stripShiftPx(strip.size.width, span, insetPx)", "IntOffset(-(shifts[g.id] ?: 0), 0)"):
    if part not in srs: probs.append(f"B5 SectionRowStrips lost {part}")
if "SectionRowStrips(rows, pages, selected, onTab)" not in code(read(f"{K}/launcher/SectionTabsFragment.kt")): probs.append("B5 SectionTabsFragment does not draw SectionRowStrips")
print('; '.join(probs) or 'OK')
PY
}

# A tree copy of what check reads; [ "$1" ] names it.
tree() {
  local d="$WORK/$1"; mkdir -p "$d/app/src/main/java/com/diegonmarcos/superapp" "$d/libs-battery"
  cp build.json "$d/build.json"; cp test/data/boards-2033-before-e9ed871f.json "$d/baseline.json"
  cp -r app/src/main/java/com/diegonmarcos/superapp/. "$d/app/src/main/java/com/diegonmarcos/superapp/"
  cp ../ab_cloud-libs-shared/libs/battery/src/main/java/com/diegonmarcos/superapp/battery/*.kt "$d/libs-battery/"
  echo "$d"
}
K=app/src/main/java/com/diegonmarcos/superapp

echo "== the real tree =="
R=$(tree real)
res=$(check "$R")
if [ "$res" = OK ]; then ok "B1-B5: the four tables are owned by boards/, the dropdowns are thin, Mesh is the VPN Overview, row B order, nothing of e9ed871f lost"; else bad "$res"; fi

# mutate <name> <python that edits files under $M>
mutate() {
  local name=$1; local M; M=$(tree "m-$name")
  python3 - "$M" <<PY
import json, re, sys, os
M = sys.argv[1]; K = M + "/app/src/main/java/com/diegonmarcos/superapp"
def sub(p, a, b):
    s = open(p, encoding="utf-8").read(); assert a in s, "anchor missing: " + a; open(p, "w", encoding="utf-8").write(s.replace(a, b, 1))
def bj(f):
    b = json.load(open(M + "/build.json")); f(b); json.dump(b, open(M + "/build.json", "w"))
def boards(b): return next(s for s in b['ui']['sections'] if s['id'] == 'boards')
$2
PY
  if [ "$(check "$M")" = OK ]; then bad "mutation $name stayed green"; else ok "mutation $name turns it red"; fi
  rm -rf "$M"
}

echo "== mutations =="
mutate row-b-old-order 'bj(lambda b: next(s for s in b["ui"]["sections"] if s["id"] == "communication")["row_groups"][2].update(pages=["boards-mesh", "boards-data", "boards-battery", "boards-network", "boards-device", "boards-xray"]))'
mutate network-dropdown-own-table 'sub(K + "/network/NetworkInfoPopup.kt", "NetworkBoardTable.FullTable(ctx, focus, dismiss, scroll, viewportPx = { viewportPx })", "Section(ctx)")'
mutate device-dropdown-own-rows 'sub(K + "/ui/SystemInfoPopup.kt", "{ DeviceBoardTable.DeviceTable(ctx) }", "{ Cap(Build.MODEL) }")'
mutate tasks-dropdown-own-table 'sub(K + "/cal/TasksPopup.kt", "TasksBoardTable.TasksTable(source, today, decl)", "AgendaTable(decl, events)")'
mutate battery-back-to-lib 'open(M + "/libs-battery/BatteryEstimatePopup.kt", "w").write("object BatteryEstimatePopup")'
mutate battery-strip-old-popup 'sub(K + "/launcher/LauncherStatusStrip.kt", "BatteryBoardTable.show(this,", "BatteryEstimatePopup.show(c, this,")'
mutate network-board-one-table 'bj(lambda b: boards(b).update(stack_network=[{"kind": "board_resources", "resource": "network"}, {"kind": "board_status_dropdown", "resource": "left_network"}]))'
mutate device-board-2017-cards 'bj(lambda b: boards(b).update(stack_device=[{"kind": "board_resources", "resource": "device"}]))'
mutate tasks-board-lost-card 'bj(lambda b: boards(b)["stack_tasks"].pop())'
mutate tasks-board-no-table 'bj(lambda b: boards(b)["stack_tasks"].pop(0))'
mutate mesh-old-panel 'bj(lambda b: boards(b).update(stack_mesh=[{"kind": "wg_mesh"}]))'
mutate data-lost-sensors 'bj(lambda b: boards(b).update(stack_data=[c for c in boards(b)["stack_data"] if c.get("resource") != "sensors"]))'
mutate system-group-dropped 'bj(lambda b: [d["groups"].pop() for d in b["home_status_bar"]["dropdowns"] if d["id"] == "right_system"])'
mutate network-row-dropped 'bj(lambda b: b["home_status_bar"]["network_table"]["groups"][0]["rows"].pop())'
mutate network-section-dropped 'sub(K + "/boards/network/NetworkBoardTable.kt", "SSHD -> Section(SSHD)", "SSHD -> Unit")'
mutate battery-groups-dropped 'sub(K + "/boards/battery/BatteryBoardTable.kt", "if (groups) StatusGroups.Groups(ctx, StatusGroups.BATTERY, \"batdd\")", "")'
mutate device-header-dropped 'sub(K + "/boards/device/DeviceBoardTable.kt", "\"App\", \"Uptime\")", "\"App\")")'
mutate tasks-tag-dropped 'sub(K + "/boards/tasks/TasksBoardTable.kt", "testTag(\"cal:stopwatch:time\")", "testTag(\"cal:sw\")")'
mutate strips-centred 'sub(K + "/launcher/SectionRowStrips.kt", "IntOffset(-(shifts[g.id] ?: 0), 0)", "IntOffset(0, 0)")'
mutate board-body-own-copy 'sub(K + "/launcher/BoardsStatusPanels.kt", "DeviceBoardTable.DeviceBoard()", "Unit")'

echo "passed=$PASS failed=$FAIL"; [ "$FAIL" = 0 ]
