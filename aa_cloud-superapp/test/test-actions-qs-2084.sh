#!/usr/bin/env bash
# #2084 Actions (Quick actions): the Samsung One UI quick panel, the intro removed, Usage Per App moved to Notify > Battery.
#  A1  INTRO GONE (owner order): no Actions sub-page opens with the Control / Security title or the caption paragraph; the
#      strings are gone from both locales.
#  A2  ONE KIT: libs:ui-kit KitQuickSettings.kt holds every One UI element (pill, toggle grid + toggle, slider, multi-column
#      card, medium tile + two-column row, round button + row, container), colours through LocalKitPalette only (no colour
#      literal); the Actions pages draw through it and the app defines no KitQs* of its own (no duplicate).
#  A3  FIELD PARITY per sub-page against test/data/actions-qs-before-2084.json (frozen from origin/main c567ba89e2): every
#      control id each page drew before is still declared for that page AND its renderer still tags it, in both shapes
#      (pill and toggle; bar and dense row): Security / UI / Network / Others tiles, Battery / UI / Network / Others / All
#      switches, masters, sliders, presets, steppers and tags, Preset headers / tiles / ADB status.
#  A4  MOVED, NOT DELETED: the Usage Per App table (BatteryUsageBody) is drawn by Notify > Battery (boards.stack_battery kind
#      battery_usage_per_app -> AggregatorPanels -> BatteryUsageBody(), and communication/boards-battery mirrors boards/battery)
#      and no longer by Actions > Battery or All; every row source and column of the table is still in it.
#  Every check is run again on a mutated copy of the tree, which must turn it red (the planted defects below).
set -u
cd "$(dirname "$0")/.."
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

K=app/src/main/java/com/diegonmarcos/superapp
KIT=../ab_cloud-libs-shared/libs/ui-kit/src/androidMain/kotlin/com/diegonmarcos/superapp/uikit/KitQuickSettings.kt
for f in build.json test/data/actions-qs-before-2084.json "$KIT" $K/configs/ControlFragment.kt $K/settings/LauncherConfigFragment.kt \
         $K/settings/LauncherPresetsFragment.kt $K/launcher/AggregatorPanels.kt $K/launcher/ResourcesBatteryUsage.kt \
         $K/bgpolicy/BatteryHunger.kt $K/configs/DeviceControls.kt app/src/main/res/values/strings.xml app/src/main/res/values-es/strings.xml; do
  [ -f "$f" ] || { echo "  ABORT: no such file: $f - a check over nothing proves nothing"; exit 2; }
done

# check <tree> : prints OK or the problems
check() {
python3 - "$1" <<'PY'
import json, re, sys
T = sys.argv[1]
K = T + "/k"
def read(p): return open(p, encoding="utf-8").read()
def code(t): return re.sub(r'//[^\n]*', '', re.sub(r'/\*.*?\*/', '', t, flags=re.S))
b = json.load(open(T + "/build.json")); base = json.load(open(T + "/baseline.json"))
cf, lcf, pre = code(read(K + "/configs/ControlFragment.kt")), code(read(K + "/settings/LauncherConfigFragment.kt")), code(read(K + "/settings/LauncherPresetsFragment.kt"))
agg, usage, hunger, dc = code(read(K + "/launcher/AggregatorPanels.kt")), code(read(K + "/launcher/ResourcesBatteryUsage.kt")), code(read(K + "/bgpolicy/BatteryHunger.kt")), read(K + "/configs/DeviceControls.kt")
kit = code(read(T + "/kit.kt"))
probs = []

def fn(src, name):
    """The body of `fun name(` up to the next member at the same indent (good enough for these files)."""
    i = src.find('fun %s(' % name)
    if i < 0: return ''
    j = src.find('\n    @Composable', i + 1); k = src.find('\n    private fun ', i + 1); l = src.find('\n    companion object', i + 1)
    ends = [x for x in (j, k, l) if x > 0]
    return src[i:min(ends)] if ends else src[i:]
def block(src, head):
    i = src.find(head)
    if i < 0: return ''
    d = 0
    for n in range(src.index('{', i), len(src)):
        d += {'{': 1, '}': -1}.get(src[n], 0)
        if d == 0: return src[i:n + 1]
    return src[i:]

# A1 intro gone
if re.search(r'R\.string\.control_(title|caption)', cf): probs.append('A1 the ControlFragment intro is drawn again')
for loc in ("values", "values-es"):
    s = read(T + "/res/%s/strings.xml" % loc)
    for k in ("control_title", "control_caption", "control_title_security"):
        if 'name="%s"' % k in s: probs.append('A1 %s/%s still declared' % (loc, k))

# A2 one kit
for f in ("KitQsPillTile", "KitQsToggleGrid", "KitQsToggle", "KitQsSlider", "KitQsMultiColumnCard", "KitQsMediumTile",
          "KitQsTwoColumns", "KitQsRoundButton", "KitQsRoundButtonRow", "KitQsContainer", "KitQsPanel"):
    if not re.search(r'\nfun (<T> )?%s\(' % f, kit): probs.append('A2 the kit has no %s' % f)
if re.search(r'Color\(0x|Color\.(White|Black|Gray|Red|Green|Blue)\b', kit): probs.append('A2 the kit holds a colour literal')
if 'LocalKitPalette.current' not in kit: probs.append('A2 the kit does not read the theme palette')
for name, src, need in (("ControlFragment", cf, ("KitQsToggleGrid(", "KitQsTwoColumns(", "KitQsMultiColumnCard(", "KitQsToggle(", "KitQsPillTile(")),
                        ("LauncherConfigFragment", lcf, ("KitQsToggleGrid(", "KitQsToggle(", "KitQsSlider(", "KitQsPillTile(", "KitQsMediumTile(", "KitQsRoundButton(", "KitQsContainer")),
                        ("LauncherPresetsFragment", pre, ("KitQsPillTile(", "KitQsContainer"))):
    for n in need:
        if n not in src: probs.append('A2 %s does not draw %s' % (name, n))
dups = [p for p in read(T + "/app-kt-index.txt").split('\n') if p]
if dups: probs.append('A2 the app defines its own quick-settings composables: %s' % dups)

# A3 parity: what each page declares now, computed the way DeviceControls / LauncherSettingsPrefs read it
blk = dc[dc.index('val byId: Map<String, Control> = mapOf('):]
impl = set(re.findall(r'^        "([a-z0-9_]+)" to ', blk[:blk.index('\n    )\n')], re.M))
cp = b['ui']['control_panel']['groups']
by = [None] * len(cp)
for i, g in enumerate(cp):
    if g.get('derive'): continue
    rows = [c['id'] for c in g.get('controls', []) if c['id'] in impl]
    if rows: by[i] = (g, rows, False)
for i, g in enumerate(cp):
    f = g.get('derive')
    if not f: continue
    rows = [c['id'] for j, gg in enumerate(cp) if by[j] and not by[j][2] for c in gg.get('controls', []) if c['id'] in impl and c.get(f) is True]
    if rows: by[i] = (g, rows, True)
def tab_controls(tab): return {r for x in by if x and x[0].get('draw', True) and x[0].get('tab', 'tools') == tab for r in x[1]}
ls = b['ui']['launcher_settings']
def toggles(tab):
    gs = [g for g in ls['toggle_groups'] if g.get('tab', 'tools') == tab]
    return {x['id'] for g in gs for x in ls['toggles'] if x.get('group') == g['id']}, {g.get('master_label') for g in gs if g.get('master')}
pages = {"panels-battery": (None, 'battery', 'showBattery'), "panels-security": ('security', None, 'showSecurity'),
         "panels-quick-ui": ('ui', 'ui', 'showQuickUi'), "panels-network": ('network', 'network', 'showNetwork'),
         "panels-tools": ('tools', 'tools', 'showTools')}
allc, allt, allm = set(), set(), set()
for page, (ctab, ttab, flag) in pages.items():
    old = base['pages'][page]
    now_c = tab_controls(ctab) if ctab else set()
    now_t, now_m = toggles(ttab) if ttab else (set(), set())
    allc |= now_c; allt |= now_t; allm |= now_m
    for c in old['controls']:
        if c not in now_c: probs.append('A3 %s lost control %s' % (page, c))
    for t in old['toggles']:
        if t not in now_t: probs.append('A3 %s lost switch %s' % (page, t))
    for m in old['masters']:
        if m not in now_m: probs.append('A3 %s lost master %s' % (page, m))
    body = block(lcf, 'if (%s) {' % flag)
    if not body: probs.append('A3 %s has no `if (%s)` block' % (page, flag)); continue
    if ctab and ctab != 'tools' and 'ControlsGridHost(' not in body: probs.append('A3 %s no longer hosts its tile grid' % page)
    if ctab == 'tools' and 'ControlsGridHost()' not in body: probs.append('A3 %s no longer hosts its tile grid' % page)
    if ttab and 'toggleGroups(' not in body: probs.append('A3 %s no longer draws its switch groups' % page)
    if not re.search(r'val %s = all \|\|' % flag, lcf): probs.append('A3 All no longer draws %s' % page)
for c in base['pages']['panels-all']['controls']:
    if c not in allc: probs.append('A3 All lost control %s' % c)
for t in base['pages']['panels-all']['toggles']:
    if t not in allt: probs.append('A3 All lost switch %s' % t)
for l in base['pages']['panels-all']['sliders']:
    if l not in (ls['scale']['label'], ls['brightness']['label'], ls['screensaver_timeout']['label']): probs.append('A3 slider %s gone' % l)
for l in base['pages']['panels-all']['slider_presets']:
    if l not in [p['label'] for p in ls['scale'].get('presets', [])]: probs.append('A3 Scale preset %s gone' % l)
# the renderers still tag every id, in BOTH shapes
tile = fn(cf, 'Tile')
for need in ('.testTag(tileTag(decl.id))', 'testTag("control:badge:${decl.id}")', 'testTag("control:light:${decl.id}")',
             'testTag("control:detail:${decl.id}")', 'testTag("control:note:${decl.id}")', 'KitQsToggle(decl.label', 'KitQsPillTile(decl.label'):
    if need not in tile: probs.append('A3 the control tile lost %s' % need)
if 'Tile(decl, control, scope, m, pill = true)' not in cf or 'Tile(decl, control, scope, m)' not in cf: probs.append('A3 a tile shape bypasses the one Tile')
if 'for (group in DeviceControls.groupsOn(tab))' not in cf: probs.append('A3 the tile page no longer draws every group of its tab')
tt = fn(lcf, 'toggleTile')
if 'testTag("toggle:${item.id}")' not in tt or 'testTag("toggle:badge:${item.id}")' not in tt: probs.append('A3 the switch tile lost its tags')
tr = fn(lcf, 'toggleRow')
if tr.count('testTag("master:$label")') < 2: probs.append('A3 a master switch shape lost master:<label>')
sr = fn(lcf, 'sliderRow')
if sr.count('testTag("slider:$label")') < 2: probs.append('A3 a slider shape lost slider:<label>')
if sr.count('testTag("slider:preset:${preset.label}")') < 2: probs.append('A3 a slider shape lost its preset buttons')
st = fn(lcf, 'stepperRow')
for t in ('testTag("stepper:$label:Fewer icons per row")', 'testTag("stepper:$label:More icons per row")',     # the pill
          'testTag("stepper:$label:$desc")', '"Fewer icons per row", -1)', '"More icons per row", 1)'):          # the dense row
    if t not in st: probs.append('A3 a stepper shape lost %s' % t)
if st.count('testTag("stepper:readout:$label")') < 2: probs.append('A3 a stepper shape lost its readout')
for t in base['pages']['panels-battery']['tags']:
    if 'testTag("%s")' % t not in hunger: probs.append('A3 Battery lost %s' % t)
if 'launcher:default-cta' not in block(lcf, 'if (showTools) {'): probs.append('A3 Others lost launcher:default-cta')
for g in b['ui']['launcher_presets']['groups']:
    if g['id'] not in base['pages']['presets']['headers']: continue
for h in base['pages']['presets']['headers']:
    if h not in [g['id'] for g in b['ui']['launcher_presets']['groups']]: probs.append('A3 Preset lost group %s' % h)
kinds = {'profile': 'launcher_profiles', 'theme': 'launcher_themes', 'mode': 'launcher_modes'}
now_tiles = {'%s:%s' % (g['id'], x['id']) for g in b['ui']['launcher_presets']['groups'] for x in b['ui'][kinds[g['kind']]]}
for t in base['pages']['presets']['tiles']:
    if t not in now_tiles: probs.append('A3 Preset lost tile %s' % t)
for need in ('KitTags.tile("${group.id}:${t.id}")', 'KitTags.header(group.id)', 'testTag("presets-adb-text")', 'testTag("presets-adb-recheck")',
             'testTag("presets-adb-open")', 'Modifier.testTag(TAG_ADB)'):
    if need not in pre: probs.append('A3 Preset lost %s' % need)

# A4 moved, not deleted
mv = base['moved_to_notify_battery']
boards = next(s for s in b['ui']['sections'] if s['id'] == 'boards')
comm = next(s for s in b['ui']['sections'] if s['id'] == 'communication')
if not any(c.get('kind') == 'battery_usage_per_app' for c in boards.get('stack_battery', [])): probs.append('A4 Notify > Battery does not declare the Usage Per App table')
if not any(p.get('mirror_page') == 'boards/battery' for p in comm['pages']): probs.append('A4 Notify no longer mirrors the Battery board')
if '"battery_usage_per_app" -> BatteryUsageBody()' not in agg: probs.append('A4 the battery_usage_per_app kind does not draw BatteryUsageBody')
if 'BatteryUsageBody' in lcf: probs.append('A4 Actions still draws the Usage Per App table')
for src in mv['row_sources'] + mv['columns']:
    if src not in usage: probs.append('A4 the moved table lost %s' % src)
for t in ('TAG)', '$TAG:window', '$TAG:pair', '$TAG:period:', '$TAG:app:'):
    if t not in usage: probs.append('A4 the moved table lost tag %s' % t)
if 'private const val TAG = "resources:battery:usage"' not in usage: probs.append('A4 the moved table changed its tag root')
print('; '.join(probs) or 'OK')
PY
}

tree() {
  local d="$WORK/$1"; mkdir -p "$d/k" "$d/res/values" "$d/res/values-es"
  cp build.json "$d/build.json"; cp test/data/actions-qs-before-2084.json "$d/baseline.json"; cp "$KIT" "$d/kit.kt"
  cp -r $K/. "$d/k/"
  cp app/src/main/res/values/strings.xml "$d/res/values/"; cp app/src/main/res/values-es/strings.xml "$d/res/values-es/"
  echo "$d"
}
# The app's own KitQs* definitions (there must be none: the kit lives in libs:ui-kit).
index() { grep -rlE '^\s*(internal |private )?fun (<T> )?KitQs[A-Za-z]*\(' "$1/k" | sed "s#^$1/##" > "$1/app-kt-index.txt" || true; }

echo "== the real tree =="
R=$(tree real); index "$R"
res=$(check "$R")
if [ "$res" = OK ]; then ok "A1-A4: no intro, one kit, every frozen control id still rendered on its page, Usage Per App moved to Notify > Battery"; else bad "$res"; fi

mutate() {
  local name=$1; local M; M=$(tree "m-$name")
  if ! python3 - "$M" <<PY
import json, re, sys
M = sys.argv[1]; K = M + "/k"
def sub(p, a, b):
    s = open(p, encoding="utf-8").read(); assert a in s, "anchor missing: " + a; open(p, "w", encoding="utf-8").write(s.replace(a, b, 1))
def bj(f):
    b = json.load(open(M + "/build.json")); f(b); json.dump(b, open(M + "/build.json", "w"))
def grp(b, gid): return next(g for g in b['ui']['control_panel']['groups'] if g['id'] == gid)
$2
PY
  then bad "mutation $name could not be planted (its anchor moved)"; rm -rf "$M"; return; fi
  index "$M"
  if [ "$(check "$M")" = OK ]; then bad "mutation $name stayed green"; else ok "mutation $name turns it red"; fi
  rm -rf "$M"
}

echo "== planted defects =="
mutate intro-back 'sub(K + "/configs/ControlFragment.kt", "            KitQsPanel {", "            Text(stringResource(R.string.control_caption))\n            KitQsPanel {")'
mutate intro-string-back 'sub(M + "/res/values-es/strings.xml", "</resources>", "    <string name=\"control_caption\">x</string>\n</resources>")'
mutate kit-colour-literal 'sub(M + "/kit.kt", "if (active) p.accent else p.surfaceSelected", "if (active) Color(0xFFC7AEFB) else p.surfaceSelected")'
mutate kit-element-missing 'sub(M + "/kit.kt", "fun KitQsMultiColumnCard(", "fun KitQsDenseCard(")'
mutate app-own-kit-copy 'open(K + "/configs/QsCopy.kt", "w").write("package x\nfun KitQsToggle(label: String) {}\n")'
mutate network-wifi-dropped 'bj(lambda b: grp(b, "network").update(controls=[c for c in grp(b, "network")["controls"] if c["id"] != "wifi"]))'
mutate security-tile-unimplemented 'sub(K + "/configs/DeviceControls.kt", "        \"usb_debugging\" to ", "        \"usb_debugging_gone\" to ")'
mutate switch-group-moved-off-ui 'bj(lambda b: [g.update(tab="tools") for g in b["ui"]["launcher_settings"]["toggle_groups"] if g["id"] == "others"])'
mutate master-dropped 'bj(lambda b: [g.update(master=False) for g in b["ui"]["launcher_settings"]["toggle_groups"] if g["id"] == "battery"])'
mutate toggle-tag-renamed 'sub(K + "/settings/LauncherConfigFragment.kt", "testTag(\"toggle:${item.id}\")", "testTag(\"switch:${item.id}\")")'
mutate pill-master-untagged 'sub(K + "/settings/LauncherConfigFragment.kt", "}.testTag(\"master:$label\"), onClick", "}, onClick")'
mutate bar-preset-untagged 'sub(K + "/settings/LauncherConfigFragment.kt", "Modifier.testTag(\"slider:preset:${preset.label}\"),\n", "Modifier,\n")'
mutate stepper-pill-untagged 'sub(K + "/settings/LauncherConfigFragment.kt", "Modifier.testTag(\"stepper:$label:More icons per row\"),\n", "Modifier,\n")'
mutate pill-bypasses-tile 'sub(K + "/configs/ControlFragment.kt", "Tile(decl, control, scope, m, pill = true)", "PillTile(decl, control, scope, m)")'
mutate tile-light-untagged 'sub(K + "/configs/ControlFragment.kt", "modifier = Modifier.testTag(\"control:light:${decl.id}\")", "modifier = Modifier")'
mutate network-grid-dropped 'sub(K + "/settings/LauncherConfigFragment.kt", "ControlsGridHost(R.id.network_grid_host, com.diegonmarcos.superapp.configs.QuickControls.TAB_NETWORK)", "Unit")'
mutate all-drops-security 'sub(K + "/settings/LauncherConfigFragment.kt", "val showSecurity = all || scope == SCOPE_SECURITY", "val showSecurity = scope == SCOPE_SECURITY")'
mutate hunger-rank-untagged 'sub(K + "/bgpolicy/BatteryHunger.kt", "Modifier.testTag(\"battery-hunger:rank\")", "Modifier")'
mutate default-cta-dropped 'sub(K + "/settings/LauncherConfigFragment.kt", ".testTag(\"launcher:default-cta\")", "")'
mutate preset-tile-untagged 'sub(K + "/settings/LauncherPresetsFragment.kt", "Modifier.testTag(KitTags.tile(\"${group.id}:${t.id}\"))", "Modifier")'
mutate preset-adb-text-untagged 'sub(K + "/settings/LauncherPresetsFragment.kt", ".testTag(\"presets-adb-text\")", "")'
mutate theme-dropped 'bj(lambda b: b["ui"]["launcher_themes"].pop())'
mutate usage-back-on-actions 'sub(K + "/settings/LauncherConfigFragment.kt", "toggleGroups(\"battery\", settingsPrefs, epoch)", "toggleGroups(\"battery\", settingsPrefs, epoch)\n                com.diegonmarcos.superapp.launcher.BatteryUsageBody()")'
mutate usage-not-on-notify 'bj(lambda b: next(s for s in b["ui"]["sections"] if s["id"] == "boards").update(stack_battery=[c for c in next(s for s in b["ui"]["sections"] if s["id"] == "boards")["stack_battery"] if c["kind"] != "battery_usage_per_app"]))'
mutate usage-kind-not-drawn 'sub(K + "/launcher/AggregatorPanels.kt", "\"battery_usage_per_app\" -> BatteryUsageBody()", "\"battery_usage_per_app\" -> Unit")'
mutate usage-column-dropped 'sub(K + "/launcher/ResourcesBatteryUsage.kt", "s.mAh, Math.round(s.share * 100)", "0.0, 0")'
mutate usage-source-dropped 'sub(K + "/launcher/ResourcesBatteryUsage.kt", "BatteryRepository.privilegedChannel(ctx)", "null")'

echo "passed=$PASS failed=$FAIL"; [ "$FAIL" = 0 ]
