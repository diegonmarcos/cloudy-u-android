#!/usr/bin/env bash
# #2169 Actions: two shared nav rows (Modes, Actions) and the Actions > All quick-settings panel. Static guards.
#  R1  NAV SHAPE: ui.sections[actions] is a tabbed section declared exactly like Notify (tabs + row_groups, no single_page), two rows,
#      Modes = All | Sandboxes | Themes | Modes, Actions = All | Battery | Security | UI | Network | Others, every page in exactly one row,
#      the old quick-actions id aliased to act-all.
#  R2  ROUTING: every page opens its fragment (the Presets page by group, the panel scopes), and Configs > Quick Actions opens this section,
#      so the old one-row pill strip is reachable nowhere.
#  R3  NO CUSTOM NAVIGATION: the panel files draw no tab or chip strip of their own; navigation is the shared rows.
#  R4  ONE KIT: every panel component kind is drawn by a libs:ui-kit KitQs* element, no colour literal and no shape of its own in the panel.
#  R5  THE ADB SHELL CARD shows wherever a shell-dependent item is drawn (Presets All and Modes, the panel pages that draw one).
#  R6  EVERY ACTION ONCE: ids are unique in the model builder and every control, toggle, slider, stepper, saver and section source is read there.
#  Every check is run again on a mutated copy of the tree, which must turn it red (the planted defects below).
set -u
cd "$(dirname "$0")/.."
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
K=app/src/main/java/com/diegonmarcos/superapp
FILES="build.json $K/launcher/SectionPages.kt $K/settings/ActionsPanel.kt $K/settings/ActionsPanelUi.kt $K/settings/ActionsPanelLive.kt $K/settings/LauncherPresetsFragment.kt $K/settings/LauncherConfigFragment.kt"
for f in $FILES; do [ -f "$f" ] || { echo "  ABORT: no such file: $f - a check over nothing proves nothing"; exit 2; }; done

tree() { local T="$WORK/$1"; mkdir -p "$T"; for f in $FILES; do mkdir -p "$T/$(dirname "$f")"; cp "$f" "$T/$f"; done; echo "$T"; }

check() {
python3 - "$1" <<'PY'
import json, re, sys
T = sys.argv[1]
K = T + "/app/src/main/java/com/diegonmarcos/superapp"
def read(p): return open(p, encoding="utf-8").read()
def code(t): return re.sub(r'//[^\n]*', '', re.sub(r'/\*.*?\*/', '', t, flags=re.S))
b = json.load(open(T + "/build.json"))
probs = []
secs = {s['id']: s for s in b['ui']['sections']}
a = secs.get('actions')
if not a: print('no actions section'); sys.exit()
# R1
if not a.get('tabs'): probs.append('R1 actions is not tabs')
if a.get('single_page'): probs.append('R1 actions is still single_page')
rows = a.get('row_groups', [])
want = [('modes', 'Modes', ['act-modes-all', 'act-sandboxes', 'act-themes', 'act-modes']),
        ('actions', 'Actions', ['act-all', 'act-battery', 'act-security', 'act-ui', 'act-network', 'act-others'])]
if [(g['id'], g['label'], g['pages']) for g in rows] != want: probs.append('R1 rows %r' % [(g['id'], g['label'], g['pages']) for g in rows])
by = {p['id']: p for p in a['pages']}
labels = [[by[i]['label'] for i in g['pages'] if i in by] for g in rows]
if labels != [['All', 'Sandboxes', 'Themes', 'Modes'], ['All', 'Battery', 'Security', 'UI', 'Network', 'Others']]: probs.append('R1 labels %r' % labels)
named = [i for g in rows for i in g['pages']]
if sorted(named) != sorted(by) or len(set(named)) != len(named): probs.append('R1 a page is in no row or in two')
if a.get('page_aliases', {}).get('quick-actions') != 'act-all': probs.append('R1 quick-actions is not aliased to act-all')
n = secs['communication']
if not n.get('tabs') or not n.get('row_groups'): probs.append('R1 Notify no longer declares tabs + row_groups (the mechanism to copy)')
# R2
sp = code(read(K + "/launcher/SectionPages.kt"))
routes = {
 'act-modes-all': 'LauncherPresetsFragment.newInstance(LauncherPresetsFragment.SCOPE_ALL)',
 'act-sandboxes': 'LauncherPresetsFragment.newInstance(LauncherPresetsFragment.SCOPE_SANDBOXES)',
 'act-themes': 'LauncherPresetsFragment.newInstance(LauncherPresetsFragment.SCOPE_THEMES)',
 'act-modes': 'LauncherPresetsFragment.newInstance(LauncherPresetsFragment.SCOPE_MODES)',
 'act-all': 'LauncherConfigFragment.newInstance(LauncherConfigFragment.SCOPE_PANEL_ALL)',
 'act-battery': 'LauncherConfigFragment.newInstance(LauncherConfigFragment.SCOPE_PANEL_BATTERY)',
 'act-security': 'LauncherConfigFragment.newInstance(LauncherConfigFragment.SCOPE_PANEL_SECURITY)',
 'act-ui': 'LauncherConfigFragment.newInstance(LauncherConfigFragment.SCOPE_PANEL_UI)',
 'act-network': 'LauncherConfigFragment.newInstance(LauncherConfigFragment.SCOPE_PANEL_NETWORK)',
 'act-others': 'LauncherConfigFragment.newInstance(LauncherConfigFragment.SCOPE_PANEL_OTHERS)'}
for pid, call in routes.items():
    if not re.search(r'sectionId == "actions" && pageId == "%s"\s*->\s*%s' % (re.escape(pid), re.escape(call)), sp): probs.append('R2 %s is not routed to %s' % (pid, call))
if 'sectionId == "config" && pageId == "controls" -> SectionTabsFragment.newInstance("actions", "act-all")' not in sp: probs.append('R2 Configs > Quick Actions does not open the Actions section')
i1 = sp.find('pageId == "controls" -> SectionTabsFragment.newInstance("actions"'); i2 = sp.find('tabs.isNotEmpty() -> SectionTabsFragment.forPage')
if i1 < 0 or i2 < 0 or i1 > i2: probs.append('R2 the controls route does not come before the generic tabs branch')
lc = code(read(K + "/settings/LauncherConfigFragment.kt"))
if 'scope.startsWith(SCOPE_PANEL_PREFIX)' not in lc or 'ActionsPanelHost(' not in lc: probs.append('R2 the panel scopes are not drawn by ActionsPanelHost')
# R3 + R4
ui = code(read(K + "/settings/ActionsPanelUi.kt")) + code(read(K + "/settings/ActionsPanelLive.kt")) + code(read(K + "/settings/ActionsPanel.kt"))
for banned in ['TabRow', 'ScrollableTabRow', 'FilterChip', 'AssistChip', 'SegmentedButton', 'PageTabs', 'NavigationBar', 'TabLayout']:
    if banned in ui: probs.append('R3 the panel draws its own strip: %s' % banned)
kit = {'PILL': 'KitQsPillTile', 'ROUND': 'KitQsToggleGrid', 'SLIDER': 'KitQsSlider', 'INFO': 'KitQsMultiColumnCard', 'LAUNCH': 'KitQsPillTile',
       'BUTTON': 'KitQsRoundButtonRow', 'SECTION': 'KitQsContainer'}
u = code(read(K + "/settings/ActionsPanelUi.kt"))
for k, el in kit.items():
    if el + '(' not in u: probs.append('R4 %s is not drawn by %s' % (k, el))
if re.search(r'Color\(\s*0x', u) or 'RoundedCornerShape' in u or 'CircleShape' in u: probs.append('R4 the panel holds a colour literal or a shape of its own')
mdl = code(read(K + "/settings/ActionsPanel.kt"))
em = re.search(r'enum class PanelKind \{(.*?)\n\}', mdl, flags=re.S)
for k in kit:
    if not em or not re.search(r'\b%s,' % k, em.group(1)): probs.append('R4 the model has no %s kind' % k)
# R5
pf = code(read(K + "/settings/LauncherPresetsFragment.kt"))
if 'showsAdbCard(scope' not in pf or 'if (showsAdbCard' not in pf: probs.append('R5 the Presets pages do not decide the ADB card by showsAdbCard')
if not re.search(r'fun showsAdbCard\(scope: String.*SCOPE_ALL.*SCOPE_MODES', pf, flags=re.S): probs.append('R5 the ADB card is not on All and Modes')
live = code(read(K + "/settings/ActionsPanelLive.kt"))
if 'AdbStatusLine(' not in live or 'ActionsPanel.showsAdbCard(items)' not in live: probs.append('R5 the panel pages do not draw the ADB card for shell-dependent items')
# R6
for needle in ['for (g in i.groups) for (r in g.rows)', 'out.putIfAbsent', 'for (t in i.toggles)', 'for (s in i.screensavers)', 'for (p in i.scale.presets)', 'add(PanelItem(SEC_BATTERY_HUNGER,', 'add(PanelItem(SEC_DISPLAY,', 'add(PanelItem(SEC_BACKGROUND,', 'add(PanelItem(ICONS_CLOUD,', 'add(PanelItem(ICONS_PHONE,', 'add(PanelItem(DEFAULT_LAUNCHER,', 'add(PanelItem(masterId(g.id),', 'add(PanelItem(BRIGHTNESS,', 'add(PanelItem(VOLUME,', 'add(PanelItem(MUTE,', 'add(PanelItem(SCALE,', 'add(PanelItem(SAVER_TIMEOUT,', 'add(PanelItem(INFO_SIM,', 'add(PanelItem(INFO_POWER,', 'add(PanelItem(INFO_VPN,']:
    if needle not in mdl: probs.append('R6 the model does not read %s' % needle)
print('; '.join(probs) or 'OK')
PY
}

echo "== R1-R6 on the real tree =="
res=$(check "$(tree real)")
if [ "$res" = OK ]; then ok "R1-R6: two shared rows with the exact pages, routed, no custom strip, one kit, ADB card, every source read once"; else bad "$res"; fi

mutate() {
  local name=$1; local M; M=$(tree "m-$name")
  if ! python3 - "$M" <<PY
import json, re, sys
M = sys.argv[1]; K = M + "/app/src/main/java/com/diegonmarcos/superapp"
def sub(p, a, b):
    s = open(p, encoding="utf-8").read(); assert a in s, "anchor missing: " + a; open(p, "w", encoding="utf-8").write(s.replace(a, b, 1))
def bj(f):
    b = json.load(open(M + "/build.json")); f(b); json.dump(b, open(M + "/build.json", "w"))
def act(b): return next(s for s in b['ui']['sections'] if s['id'] == 'actions')
$2
PY
  then bad "mutation $name could not be planted (its anchor moved)"; rm -rf "$M"; return; fi
  if [ "$(check "$M")" = OK ]; then bad "mutation $name stayed green"; else ok "mutation $name turns it red"; fi
  rm -rf "$M"
}

echo "== planted defects =="
mutate single-page-back 'bj(lambda b: act(b).update(single_page=True))'
mutate tabs-off 'bj(lambda b: act(b).update(tabs=False))'
mutate rows-swapped 'bj(lambda b: act(b).update(row_groups=list(reversed(act(b)["row_groups"]))))'
mutate page-dropped-from-row 'bj(lambda b: act(b)["row_groups"][1]["pages"].remove("act-network"))'
mutate order-changed 'bj(lambda b: act(b)["row_groups"][1]["pages"].reverse())'
mutate row-label-renamed 'bj(lambda b: act(b)["row_groups"][0].update(label="Presets"))'
mutate page-label-renamed 'bj(lambda b: [p.update(label="Misc") for p in act(b)["pages"] if p["id"] == "act-others"])'
mutate alias-dropped 'bj(lambda b: act(b)["page_aliases"].clear())'
mutate route-dropped 'sub(K + "/launcher/SectionPages.kt", "pageId == \"act-themes\"    ->", "pageId == \"act-themes-x\" ->")'
mutate route-wrong-scope 'sub(K + "/launcher/SectionPages.kt", "SCOPE_PANEL_NETWORK", "SCOPE_PANEL_OTHERS")'
mutate controls-strip-back 'sub(K + "/launcher/SectionPages.kt", "sectionId == \"config\" && pageId == \"controls\" -> SectionTabsFragment.newInstance(\"actions\", \"act-all\")", "sectionId == \"config\" && pageId == \"controls-x\" -> SectionTabsFragment.newInstance(\"actions\", \"act-all\")")'
mutate panel-not-drawn 'sub(K + "/settings/LauncherConfigFragment.kt", "ActionsPanelHost(", "ActionsPanelHostX(")'
mutate own-tabrow 'sub(K + "/settings/ActionsPanelUi.kt", "KitQsPanel(modifier) {", "KitQsPanel(modifier) {\n        androidx.compose.material3.TabRow(0) {}")'
mutate own-filterchip 'sub(K + "/settings/ActionsPanelUi.kt", "KitQsPanel(modifier) {", "KitQsPanel(modifier) {\n        FilterChip(true, {}, {})")'
mutate colour-literal 'sub(K + "/settings/ActionsPanelUi.kt", "color = LocalKitPalette.current.accent, fontSize = 12.sp", "color = Color(0xFFC7AEFB), fontSize = 12.sp")'
mutate own-shape 'sub(K + "/settings/ActionsPanelUi.kt", "KitQsPanel(modifier) {", "KitQsPanel(modifier) {\n        val s = RoundedCornerShape(8.dp)")'
mutate slider-not-kit 'sub(K + "/settings/ActionsPanelUi.kt", "KitQsSlider(", "MySlider(")'
mutate info-card-not-kit 'sub(K + "/settings/ActionsPanelUi.kt", "KitQsMultiColumnCard(cols", "MyCard(cols")'
mutate buttons-not-kit 'sub(K + "/settings/ActionsPanelUi.kt", "KitQsRoundButtonRow(Modifier", "MyRow(Modifier")'
mutate model-kind-dropped 'sub(K + "/settings/ActionsPanel.kt", "    SECTION,\n", "")'
mutate adb-card-presets-gone 'sub(K + "/settings/LauncherPresetsFragment.kt", "if (showsAdbCard(scope,", "if (true || showsAdbCard(scope,")'
mutate adb-card-not-on-modes 'sub(K + "/settings/LauncherPresetsFragment.kt", "scope == SCOPE_ALL || scope == SCOPE_MODES ||", "scope == SCOPE_ALL ||")'
mutate adb-card-panel-gone 'sub(K + "/settings/ActionsPanelLive.kt", "ActionsPanel.showsAdbCard(items)", "false")'
mutate controls-not-deduped 'sub(K + "/settings/ActionsPanel.kt", "out.putIfAbsent(item.id, item)", "out[item.id + out.size] = item")'
mutate toggles-unread 'sub(K + "/settings/ActionsPanel.kt", "for (t in i.toggles) {", "for (t in emptyList<LauncherSettingsPrefs.Item>()) {")'
mutate savers-unread 'sub(K + "/settings/ActionsPanel.kt", "for (s in i.screensavers)", "for (s in emptyList<LauncherSettingsPrefs.Item>())")'
mutate section-dropped 'sub(K + "/settings/ActionsPanel.kt", "add(PanelItem(SEC_BACKGROUND,", "val unused = (PanelItem(SEC_BACKGROUND,")'
mutate stepper-dropped 'sub(K + "/settings/ActionsPanel.kt", "add(PanelItem(ICONS_PHONE,", "val unused2 = (PanelItem(ICONS_PHONE,")'

echo "passed=$PASS failed=$FAIL"; [ "$FAIL" = 0 ]
