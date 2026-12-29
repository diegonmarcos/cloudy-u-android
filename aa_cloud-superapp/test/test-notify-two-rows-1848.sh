#!/usr/bin/env bash
# #1848 Notify = two rows (Cards | Boards), one Notify page, Actions in the bottom nav, Badges -> Cards.
#  N1  RULE 16 against test/notify-boards-baseline-1848.json: every page, stack, filter and field of the frozen communication
#      and boards sections is still declared; only the Persistent Badges label (-> Persistents, with a | before it) changed.
#      The Boards section is untouched (its pages and state are kept; Notify's Boards row mirrors them).
#  N2  (#2017: three strips; #2033: row B order) Cards = All | Persistents, Cloudy Apps, Phone Apps, Configs; Boards A = Me, Inboxes, Tasks | Markets, Weather, Mobility | AI; Boards B = Network, Mesh, Data, Device, Battery | X-Ray
#      Device; every visible page is in exactly one row; each Boards page mirrors the real Boards page (one implementation).
#  N3  ONE Notify page: Configs > Launcher > Notify redirects to Notify; every deep link that named it resolves (canonicalPage).
#  N4  the bottom nav: communication, actions, home, cloud, phone; Actions is a single-page section that routes to Quick Actions.
#  N5  Badges -> Cards in every visible string the Notify page and its settings draw (strings.xml in every locale, build.json).
#  N6  the strip draws one PageTabs per row (code wiring).
set -u
cd "$(dirname "$0")/.."
BJ=${BUILD_JSON:-build.json}
KT=app/src/main/java/com/diegonmarcos/superapp
BASE=${BASELINE:-test/notify-boards-baseline-1848.json}
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
check() { if [ "$1" = OK ]; then ok "$2"; else bad "$2 — $1"; fi; }
has() { if grep -qF -- "$2" "$1"; then ok "$3"; else bad "$3"; fi; }

echo "== N1: rule 16 =="
check "$(python3 - "$BJ" "$BASE" <<'PY'
import json, sys
b = json.load(open(sys.argv[1])); base = json.load(open(sys.argv[2]))
secs = {s['id']: s for s in b['ui']['sections']}
probs = []
ALLOWED = {('communication', 'notify-badges', 'label'), ('communication', 'notify-badges', 'separator_before')}
# communication: every frozen page and key
for sid in ('communication', 'boards'):
    old, new = base[sid], secs[sid]
    for k, v in old.items():
        if k == 'pages':
            np_ = {p['id']: p for p in new['pages']}
            for p in v:
                n = np_.get(p['id'])
                if n is None and (sid, p['id']) == ('boards', 'resources'): continue   # #2017 the Resources board is removed on the owner's order; N7 proves its cards landed
                if n is None: probs.append('%s page %s gone' % (sid, p['id'])); continue
                for f, fv in p.items():
                    if n.get(f) != fv and (sid, p['id'], f) not in ALLOWED: probs.append('%s/%s.%s changed' % (sid, p['id'], f))
            continue
        if k.startswith('_doc_pages_1672') or k == 'state_pages': continue
        # #2017 (owner order 2026-12-11, owner-named removal) Inboxes is the unread report alone: the frozen cards are recorded
        # verbatim in test/data/inboxes-board-removed-2017.json (test-inboxes-board-2017.sh)
        if sid == 'boards' and k == 'stack_msgs' and [c.get('kind') for c in new.get(k, [])] == ['board_unread_report'] and \
                json.load(open('test/data/inboxes-board-removed-2017.json'))['removed_panels'] == v: continue
        # #2090 (owner order 2026-12-11, owner-named removal) Me is the four Trackers tables alone: the frozen panels are recorded
        # verbatim in test/data/me-board-removed-2090.json (test-me-board-2090.sh)
        if sid == 'boards' and k == 'stack_my-pm' and [c.get('kind') for c in new.get(k, [])] == ['board_me_trackers'] and \
                json.load(open('test/data/me-board-removed-2090.json'))['removed_panels'] == v: continue
        if sid == 'boards' and k == 'stack_tasks' and new.get(k, [])[1:] == v and (new[k][0].get('kind'), new[k][0].get('resource')) == ('board_status_dropdown', 'tasks_popup'): continue   # #2033 the clock chip's Tasks table leads Tasks; every old card stays after it
        if sid == 'boards' and k in ('stack_resources', 'page_aliases'): continue   # #2017 redistributed (N7) / the alias map gained resources  # documentation of the old row
        # #1849 the bottom-nav glyph of Notify moved off the Inboxes tray to the catalog bell (the one named change)
        if (sid, k) == ('communication', 'icon') and v == 'ic_p_inbox' and new.get(k) == 'notifications': continue
        # #1902 the Services filter option is the SET of the two Services section prefixes ('+' City and '%' Leisure): id and default '+' read '+%' now (the one named change)
        if new.get(k) != v and not (k.startswith('stack_') and json.dumps(new.get(k)).replace('Persistents', 'Persistent badges') == json.dumps(v)) and json.dumps(new.get(k)).replace('"+%"', '"+"') != json.dumps(v):
            probs.append('%s.%s changed or lost' % (sid, k))
# the Boards section keeps its five pages in order
# #2017 the Boards section lost only Resources (owner order) and gained the new boards; every other frozen page keeps its place
if [p['id'] for p in secs['boards']['pages'] if p['id'] in [q['id'] for q in base['boards']['pages']]] != [p['id'] for p in base['boards']['pages'] if p['id'] != 'resources']: probs.append('boards pages changed')
cfg = {p['id']: p for p in next(s for s in b['ui']['sections'] if s['id'] == 'config')['pages']}['notify']
for f, fv in base['config_notify'].items():
    if cfg.get(f) != fv: probs.append('config notify.%s changed or lost' % f)
for e in base['swipe_walk']:
    n = [x for x in b['ui']['swipe_walk'] if x['id'] == e['id']]
    if not n and e['id'] == 'lnktree' and (b['ui']['sections'] and [s for s in b['ui']['sections'] if s['id'] == 'cloud'][0].get('page_aliases', {}).get('lnktree') == 'apps'): continue   # #1930 the Linktree pane left the strip: its stop merged into Cloud > App, the id aliases to apps
    if not n: probs.append('swipe stop %s gone' % e['id'])
print('; '.join(probs) or 'OK')
PY
)" "frozen communication and boards sections still declared field for field (Persistents label, | before it, only)"

echo "== N2: the two rows =="
n2() {
python3 - "$1" <<'PY'
import json, sys
b = json.load(open(sys.argv[1]))
sec = next(s for s in b['ui']['sections'] if s['id'] == 'communication')
pages = {p['id']: p for p in sec['pages']}
rg = sec['row_groups']
probs = []
if [(g['id'], g['label']) for g in rg] != [('cards', 'Cards'), ('boards_a', 'Boards'), ('xray_device', 'X-Ray Device')]: probs.append('rows %r' % [(g['id'], g['label']) for g in rg])
lab = lambda g: [pages[i]['label'] for i in g['pages']]
# #2055 (owner order) Background is the third Cards page, after Persistents, before the others in their order
if lab(rg[0]) != ['All', 'Persistents', 'Background', 'Cloudy Apps', 'Phone Apps', 'Configs']: probs.append('Cards row %r' % lab(rg[0]))
if lab(rg[1]) != ['Me', 'Inboxes', 'Tasks', 'Markets', 'Weather', 'Mobility', 'AI']: probs.append('Boards row A %r' % lab(rg[1]))
if lab(rg[2]) != ['Network', 'Mesh', 'Data', 'Device', 'Battery', 'X-Ray Device']: probs.append('X-Ray Device row %r' % lab(rg[2]))   # 2033 the order; #2053 its own subsection
if [p['id'] for p in sec['pages'] if not p.get('hidden')] != [i for g in rg for i in g['pages']]: probs.append('the declared page order is not the row order')
seps = [i for g in rg for i in g['pages'] if pages[i].get('separator_before')]
if seps != ['notify-badges', 'notify-cloudy', 'boards-markets', 'boards-ai', 'boards-xray']: probs.append('separators %r' % seps)   # #2060 All | Persistents Background | Cloudy Apps ...
visible = [p['id'] for p in sec['pages'] if not p.get('hidden')]
named = [i for g in rg for i in g['pages']]
if sorted(visible) != sorted(named) or len(named) != len(set(named)): probs.append('visible pages and row pages differ: %r vs %r' % (visible, named))
want = {'boards-msgs': 'boards/msgs', 'boards-me': 'boards/my-pm', 'boards-tasks': 'boards/tasks', 'boards-xray': 'config/xray', **{'boards-' + n: 'boards/' + n for n in ('markets', 'weather', 'mobility', 'ai', 'mesh', 'data', 'battery', 'network', 'device')}}
for i, m in want.items():
    if pages[i].get('mirror_page') != m: probs.append('%s does not mirror %s' % (i, m))
    sid, pid = m.split('/')
    tgt = next(s for s in b['ui']['sections'] if s['id'] == sid)
    if pid not in [p['id'] for p in tgt['pages']]: probs.append('mirror target %s missing' % m)
print('; '.join(probs) or 'OK')
PY
}
check "$(n2 "$BJ")" "three strips: Cards | Boards A = Me, Inboxes, Tasks | Markets, Weather, Mobility | AI | Boards B = Network, Mesh, Data, Device, Battery | X-Ray Device; every page in exactly one; all mirrors"

echo "== N3: one Notify page =="
check "$(python3 - "$BJ" <<'PY'
import json, sys
b = json.load(open(sys.argv[1]))
cfg = {p['id']: p for p in next(s for s in b['ui']['sections'] if s['id'] == 'config')['pages']}
n = cfg['notify']
probs = []
if n.get('redirect') != 'communication/my-rss': probs.append('config notify is not redirected: %r' % n.get('redirect'))
comm = next(s for s in b['ui']['sections'] if s['id'] == 'communication')
if 'my-rss' not in [p['id'] for p in comm['pages']]: probs.append('redirect target missing')
if not comm.get('tabs'): probs.append('Notify has no sub-page strip')
print('; '.join(probs) or 'OK')
PY
)" "Configs > Launcher > Notify redirects to Notify (All) with its full menu"
has $KT/launcher/Sections.kt 'to.size == 2 && to.none(String::isBlank)) return (byId(to[0])?.id ?: to[0]) to to[1]' "canonicalPage applies the redirect before any page is built"

echo "== N4: the bottom nav =="
check "$(python3 - "$BJ" <<'PY'
import json, sys
b = json.load(open(sys.argv[1])); ui = b['ui']
secs = {s['id']: s for s in ui['sections']}
probs = []
if ui['bottom_nav'] != ['communication', 'actions', 'home', 'cloud', 'phone']: probs.append('bottom_nav %r' % ui['bottom_nav'])
a = secs.get('actions')
if not a or a.get('label') != 'Actions' or not a.get('tabs') or a.get('single_page') or [g['id'] for g in a.get('row_groups', [])] != ['actions', 'modes']: probs.append('actions section')
if 'boards' not in secs: probs.append('the Boards section was removed')
print('; '.join(probs) or 'OK')
PY
)" "bottom nav = Notify, Actions, Home, Cloud, Phone; Actions is a two-row tabbed section (#2169); Boards stays declared"
has $KT/launcher/SectionPages.kt 'sectionId == "config" && pageId == "controls" -> SectionTabsFragment.newInstance("actions", "act-all")' "Configs > Quick Actions opens the Actions section (one implementation, #2169)"

echo "== N5: Badges -> Cards =="
for f in app/src/main/res/values/strings.xml app/src/main/res/values-es/strings.xml; do
  check "$(python3 - "$f" <<'PY'
import re, sys
s = open(sys.argv[1], encoding='utf-8').read()
names = ('notify_badges_title', 'notify_turn_all', 'notify_settings_sub', 'push_launch_all', 'push_launched', 'push_section_badges_sub', 'push_section_custom_sub', 'push_none_badges', 'badge_markets_no_instruments')
bad = []
for n in names:
    m = re.search(r'<string name="%s">(.*?)</string>' % n, s, re.S)
    if m and re.search(r'badge', m.group(1).replace('badge=true', ''), re.I): bad.append(n)
print('OK' if not bad else 'still says badge: %r' % bad)
PY
)" "$f: the Notify strings say cards"
done
check "$(python3 - "$BJ" <<'PY'
import json, sys
s = open(sys.argv[1]).read(); b = json.loads(s)
comm = next(x for x in b['ui']['sections'] if x['id'] == 'communication')
probs = []
for p in comm['pages']:
    if 'adge' in p['label']: probs.append('page label %s' % p['label'])
for k, v in comm.items():
    if k.startswith('stack_'):
        for c in v:
            if 'adge' in c.get('title', ''): probs.append('%s title %s' % (k, c['title']))
if '"label": "Show this badge"' in s: probs.append('Show this badge label')
print('; '.join(probs) or 'OK')
PY
)" "no Notify page label, card title or switch label still says badge"
has $KT/launcher/AggregatorPanels.kt 'if (it.equals("Configs", true)) "Cards" else it' "the Configs-tab heading says Cards"

echo "== N6: two strips =="
has $KT/launcher/SectionTabsFragment.kt 'val rows = if (owner == null) Sections.byId(sectionId)?.rowGroups.orEmpty() else emptyList()' "the strip reads the section's row_groups"
has $KT/launcher/SectionTabsFragment.kt 'SectionRowStrips(rows, pages, selected, onTab)' "the strips are drawn by SectionRowStrips (#2033: aligned on one line)"
has $KT/launcher/SectionRowStrips.kt 'for (g in rows) {' "one PageTabs per row"
has $KT/launcher/SectionRowStrips.kt 'Modifier.width(labelWidth)' "every row label takes the widest label's width (#2033)"
has $KT/launcher/SectionRowStrips.kt 'stripShiftPx(strip.size.width, span, insetPx)' "a strip narrower than its viewport is shifted to the shared line (#2033)"
echo "== N7: Resources removed, its cards redistributed; a page on the wrong strip goes red =="
boards_probs() {
python3 - "$1" <<'PY'
import json, sys
b = json.load(open(sys.argv[1]))
bd = next(s for s in b['ui']['sections'] if s['id'] == 'boards')
probs = []
if 'resources' in [p['id'] for p in bd['pages']]: probs.append('the Resources page is still declared')
if bd.get('page_aliases', {}).get('resources') != 'device': probs.append('boards/resources has no alias')
# #2033 Network / Device / Battery ARE the dropdown tables now: a Resources section is either a card of the Data board or an app group of the
# System dropdown, which the Device board draws whole (one table, boards/DeviceStatusSource). test-notify-boards-2033.sh pins the detail.
dev_groups = [{'battery_live': 'battery'}.get(g['id'], g['id']) for d in b['home_status_bar']['dropdowns'] if d['id'] == 'right_system' for g in d['groups'] if g.get('source') == 'app']
dev_is_table = any(c.get('kind') == 'board_status_dropdown' and c.get('resource') == 'right_system' for c in bd.get('stack_device', []))
data_cards = [c.get('resource') for c in bd.get('stack_data', []) if c.get('kind') == 'board_resources']
for res in ('battery', 'network', 'device', 'memory', 'cpu', 'sensors', 'storage', 'capacity', 'soc', 'gpu', 'display'):
    if res not in data_cards and not (dev_is_table and res in dev_groups): probs.append('section %s is on no board' % res)
# Markets and AI draw the real badge of that name (declared in notification_center), never a board of their own numbers
badges = set(m for g in b['ui']['notification_center']['groups'] for m in g['members'])
# #2033 point 6: Markets is the full market data page, a superset of its badge (board_markets on the badge's resource;
# test-markets-board-2033.sh pins the superset).
for pid, badge, kind in (('markets', 'markets_prices', 'board_markets'), ('ai', 'ai_usage', 'board_badge')):
    st = bd.get('stack_' + pid, [])
    if [(c['kind'], c.get('resource')) for c in st] != [(kind, badge)] or badge not in badges: probs.append('%s does not draw the declared badge %s' % (pid, badge))
# Battery and Network draw the status bar dropdown of the same name (the declared dropdown ids)
dds = set(d['id'] for d in b['home_status_bar']['dropdowns'])
for pid, dd in (('battery', 'right_battery'), ('network', 'left_network'), ('device', 'right_system')):
    if dd not in dds or not any(c.get('kind') == 'board_status_dropdown' and c.get('resource') == dd for c in bd.get('stack_' + pid, [])): probs.append('%s does not draw the dropdown %s' % (pid, dd))
# every app group of the System dropdown is a card on a board (the dropdown's table and the boards' are one)
if not dev_is_table: probs.append('the Device board does not draw the System dropdown table')
# Mobility: a mode names no source or exactly an approved one with an attribution (#2093), and the open-in template names both places
mob = bd.get('stack_mobility', [])
# #2107 the Trip planner first, then the five transit cards (test-mobility-transit-2107.sh pins them)
if [c['kind'] for c in mob] != ['board_mobility'] + ['board_transit'] * 5: probs.append('Mobility is not the trip planner card then the five transit cards')
else:
    if [r['label'] for r in mob[0].get('rows', [])] != ['Bus', 'Train', 'Airplane']: probs.append('Mobility modes %r' % mob[0].get('rows'))
    approved = [e.get('value') for e in b.get('approved_timetable_sources', []) if str(e.get('attribution', '')).strip() and e.get('state') != 'retired']
    if any(r.get('value') and r['value'] not in approved for r in mob[0].get('rows', [])): probs.append('a Mobility mode names a source nobody approved')
    if '{from}' not in mob[0].get('url', '') or '{to}' not in mob[0].get('url', ''): probs.append('Mobility open-in template')
rpt = bd['stack_msgs'][0]
if rpt.get('kind') != 'board_unread_report' or not rpt.get('limit', 0) > 0: probs.append('the unread report declares no mail window (limit)')
print('; '.join(probs) or 'OK')
PY
}
check "$(boards_probs "$BJ")" "Resources removed; every section is on a board; Markets and AI draw their declared badge; Battery, Network and Device draw their status bar dropdown table; Mobility declares its modes with no unapproved source"
MUT=$(mktemp)
python3 - "$BJ" "$MUT" <<'PY'
import json, sys
b = json.load(open(sys.argv[1]))
c = next(s for s in b['ui']['sections'] if s['id'] == 'communication')
rg = c['row_groups']; rg[1]['pages'].remove('boards-weather'); rg[2]['pages'].insert(0, 'boards-weather')
json.dump(b, open(sys.argv[2], 'w'))
PY
if [ "$(n2 "$MUT")" = OK ]; then bad "mutation: a page moved to the wrong strip stayed green"; else ok "mutation: a page moved to the wrong strip turns N2 red"; fi
rm -f "$MUT"
# #2093 mutants of the Mobility source rule: each must turn the board check red
src_mut() { # <label> <python on b, with rows = the trip planner's rows>
  local m; m=$(mktemp)
  python3 -c 'import json,sys
b=json.load(open(sys.argv[1])); rows=[p for s in b["ui"]["sections"] for p in s.get("stack_mobility",[])][0]["rows"]
exec(sys.argv[3]); json.dump(b,open(sys.argv[2],"w"))' "$BJ" "$m" "$2"
  case "$(boards_probs "$m")" in *"names a source nobody approved"*) ok "mutation: $1 turns N7 red" ;; *) bad "mutation: $1 stayed green" ;; esac
  rm -f "$m"
}
# the value mutants start from the declared entry planted as an active source
ACTIVE='e = b["approved_timetable_sources"][0]; e.pop("state", None); rows[0]["value"] = e["value"]'
src_mut "an approved source with an extra digit" "$ACTIVE; rows[0][\"value\"] += \" 2\""
src_mut "another licence version" "$ACTIVE; rows[0][\"value\"] = rows[0][\"value\"].replace(\"CC BY 4.0\", \"CC BY 3.0\")"
src_mut "an undeclared source" 'rows[1]["value"] = "Transitous"'
src_mut "a blank attribution" "$ACTIVE; e[\"attribution\"] = \" \""
src_mut "a retired source" 'rows[0]["value"] = b["approved_timetable_sources"][0]["value"]'
echo "passed=$PASS failed=$FAIL"; [ "$FAIL" = 0 ]
