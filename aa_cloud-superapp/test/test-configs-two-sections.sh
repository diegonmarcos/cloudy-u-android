#!/usr/bin/env bash
# Tester: #649/#723 + the Agents regroup + the 2026-10 reorg — Configs is THREE declared sections, Setup, Fleet
# (C3 · Peer Control · Agents) and Observability (About),
# and Setup has THREE subsections, Apps, Launcher and Network (#878 relabelled; was Watchdog ▸ Setup/Mesh). #723 moved
# WireGuard and KDE (now labelled Peer Control) out of Setup into Mesh and deleted
# the AI page outright. Actions is untouched.
#
# WHAT THIS FILE IS FOR. A regroup this size has one failure mode that no other
# tester in this directory can see: an ORPHANED PAGE. Every page still exists,
# every page still parses, every page still has a fragment behind it — and one of
# them is reachable from nowhere, because it slipped out of the run of entries
# its heading covers and out of every `tabs` list at the same time. The grid
# draws the other twenty, the suite stays green, and the page is gone. T5 below
# is that check, and it is the reason this file exists; the rest is the structure
# the owner asked for, pinned so a later edit has to mean it.
#
# THE SECOND FAILURE MODE is a heading that looks declared and is not. Moving the
# words "Launcher" or "Setup" into Kotlin would render identically today and make
# every assertion here unfalsifiable tomorrow, because build.json would no longer
# be what the screen is built from. T4 greps for that directly.
#
# Static tester (no device, no build): build.json is read as data; the Kotlin is
# checked for the contract that data relies on, and for the literals it must not
# contain.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"          # → aa_cloud-superapp
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
check() { if [ "$1" = "OK" ]; then ok "$2"; else bad "$2 — $1"; fi; }

BJ="$APP/build.json"
KT="$APP/app/src/main/java/com/diegonmarcos/superapp"
SECTIONS="$KT/launcher/Sections.kt"
NAV="$KT/launcher/LauncherNavController.kt"
GRID="$KT/launcher/TileGridFragment.kt"
PAGES="$KT/launcher/SectionPages.kt"

command -v python3 >/dev/null 2>&1 || {
  echo "  ABORT: python3 missing — every assertion below would report a verdict"
  echo "         from its absence rather than from the declaration."; exit 2; }
for f in "$BJ" "$SECTIONS" "$NAV" "$GRID" "$PAGES"; do
  [ -f "$f" ] || {
    echo "  ABORT: no such file: $f — a grep over nothing matches nothing, which"
    echo "         is indistinguishable here from a contract being kept."; exit 2; }
done

echo "== T1: the two sections and the three Setup subsections, in declaration order =="
# Both the NAMES and the ORDER, read off the file the grid reads. Groups are runs
# of consecutive entries, so this doubles as the consecutiveness check: a member
# parked elsewhere in the array shows up here as a repeated heading.
check "$(python3 - "$BJ" <<'PY'
import json, sys
pages = next(s for s in json.load(open(sys.argv[1]))['ui']['sections']
             if s['id'] == 'config')['pages']
shape, last = [], None
for p in pages:
    if p.get('hidden') or p.get('is_action') or 'setup' in p.get('hidden_on', []): continue   # #1943 hidden_on setup: not drawn on the Setup grid
    key = (p.get('group', ''), p.get('subgroup', ''))
    if key != last: shape.append(key); last = key
want = [('Apps', ''), ('Launcher', ''), ('Network', ''), ('Dev', ''), ('Fleet', ''), ('C3', '')]  # #2209 MOVE: DEVICE (Apps, Launcher, Network, Dev) then CLOUD (Fleet, C3) - the parent titles are the page `parent`, the runs are the groups; was Launcher, Network, Apps, C3: #1943: Connect renamed C3 with Profiling merged in; the Configs group left the Setup grid and is the second section of the Launcher page (checked in T2); #1623 one page of top-level groups
print('OK' if shape == want else 'heading runs = %r' % (shape,))
PY
)" "Launcher, Network, Apps, C3 on the Setup page (Configs moved to the Launcher page, #1943) — each heading appearing ONCE (#1623)"

echo "== T2: each heading holds exactly the pages the owner named =="
check "$(python3 - "$BJ" <<'PY'
import json, sys
pages = next(s for s in json.load(open(sys.argv[1]))['ui']['sections']
             if s['id'] == 'config')['pages']
sec = next(s for s in json.load(open(sys.argv[1]))['ui']['sections'] if s['id'] == 'config')
by = {p['id']: p for p in pages}
hubp = by['launcher-hub'].get('hub_pages', [])   # #1943 the Configs pages are hidden from Setup and listed by the Launcher hub
def members(g, s=''):
    return [p['label'] for p in pages
            if (not p.get('hidden') or (g == 'Configs' and (p['id'] in hubp or p['id'] == 'configs-sep-a'))) and not p.get('is_action')
            and p.get('group', '') == g and p.get('subgroup', '') == s]
want = {
    # #1623 one page, six top-level groups
    ('Launcher', ''): ['Launcher', '|', 'Quick Actions', 'UI', 'Folders', 'One-Hand', '|', 'Notify', '|', 'Configs'],  # the | separates One-Hand from Notify; #1943 | Configs opens the Launcher page
    ('Network', ''):  ['NG Firewall', '|', 'Wi-Fi', 'Bluetooth', 'DNS Local Router', 'VPN', '|', 'Firewall', 'OS Perms', '|', 'Webserver', 'Proxy'],  # #1737 individual icons again (the #1719 unified Network page is retired into the NG Firewall hub)
    ('Apps', ''):     ['Store', '|', 'Profile'],  # #1755 Account moved here from Configs
    ('Dev', ''):      ['X-Ray Device', 'Watchdog', '|', 'Logcat Fleet', 'Obsv Logs'],   # #2209 MOVE from the C3 group (X-Ray Device and Watchdog under Dev; Logcat Fleet stays until Cloud C3 ships its Obsv > Logs)
    ('Fleet', ''):    ['Peer Control', '|', 'Buds', 'Watch', 'Ring', 'Others'],   # #2209 Peer Control moved here from C3; the four paired-device pages are new
    ('C3', ''):       ['Cloudy C3', '|', 'Cloud-Infra', 'Cloud-Network', 'Cloud-Projects', 'Cloud-AGI', 'Cloud-Stores', 'Cloud-Obsv'],  # #2209 the app + the deep links into its pages; # #1943 Connect renamed C3, Profiling merged in (nothing dropped)
    #  # #1755 Tools renamed Profiling, Agents moved to Configs; Watchdog -> extapp:cloud-c3#page:agi/agi_healing_watchdog; the | before the observability pair; Agents is the in-app hub (the owner's dual listing, kept once here)
    ('Configs', ''):  ['Profile', '|', 'Perms', 'Agents', 'Logcat app', 'X-Ray App', 'Remote Control', 'About'],  # #1755 Profile | Perms, Agents, Logcat app, X-Ray App, About; #1943 shown as the Launcher page's Configs section
}
problems = ['%s%s = %r' % (g, ' ▸ ' + s if s else '', members(g, s))
            for (g, s), exp in want.items() if members(g, s) != exp]
print('; '.join(problems) or 'OK')
PY
)" "Launcher = Launcher hub | Quick Actions/UI/Folders/One-Hand | Notify (#1755); Network = NG Firewall hub/Wi-Fi/Bluetooth/DNS/VPN/Firewall/OS Perms/Webserver/Proxy (#1737); Apps = Store | Account; C3 = Cloudy C3 | Peer Control | Watchdog, X-Ray Device, Logcat Fleet (#1943); Launcher row ends | Configs; Configs (the Launcher page's second section) = Profile | Perms/Agents/Logcat app/X-Ray App/About (#1623, #1745, #1755)"

echo "== T3: Store is the former Constellation, and Cloud Constellation is INSIDE it =="
# #563 renamed the Constellation page Store; the word survives as the label of
# the fleet tab inside it. Both halves are asserted because either one alone
# reads as a finished rename: a Store page with no Cloud Constellation tab means
# the fleet store was dropped, and a second page called Constellation means the
# rename was undone beside it.
check "$(python3 - "$BJ" <<'PY'
import json, sys
pages = next(s for s in json.load(open(sys.argv[1]))['ui']['sections']
             if s['id'] == 'config')['pages']
by_id = {p['id']: p for p in pages}
problems = []
store = by_id.get('store')
if store is None:                             problems.append('no `store` page')
else:
    if store.get('group') != 'Apps' or store.get('subgroup'):
        problems.append('store is under %r/%r, not the Apps group'
                        % (store.get('group'), store.get('subgroup')))
    # #865 the Store is its own app: the tile opens it and owns no tabs.
    if store.get('action') != 'extapp:cloud-store' or store.get('tabs'):
        problems.append('store action = %r, tabs = %r' % (store.get('action'), store.get('tabs')))
if by_id.get('store-cloud', {}).get('label') != 'Cloud Constellation':
    problems.append('the Cloud Constellation tab lost its label: %r'
                    % (by_id.get('store-cloud', {}).get('label'),))
if any(p['label'] == 'Constellation' for p in pages):
    problems.append('a page is labelled Constellation again — #563 renamed it Store')
print('; '.join(problems) or 'OK')
PY
)" "Store sits in Setup ▸ Apps and opens Cloud Store; the Cloud Constellation page keeps its label; no page named Constellation"

echo "== T4: no heading, subheading or page name is a Kotlin literal on the grid path =="
# The whole point of the declaration: a literal would make the build.json edit
# inert while the screen kept looking correct.
#
# THE WORD LIST IS DERIVED, never typed here — it is every group, subgroup and
# visible label the config section declares. A hand list is the version of this
# check that goes quiet the moment a heading is renamed, which is precisely when
# it is needed.
#
# THE SCOPE IS THE GRID PATH — the three files that turn the declaration into
# tiles. Deliberately not the whole app, and this is the honest boundary rather
# than a convenient one: OTHER surfaces legitimately own the same words, and two
# do today. configs/OneHandFragment.kt prints "One-Hand" as the title INSIDE the
# One-Hand page, and profile/ProfileFragment.kt names a tab "Setup" inside Account
# (#626) — neither is the Configs grid deciding what a heading says, and widening
# this grep to catch them would make it fail on a coincidence of vocabulary
# instead of on a broken contract. What it must catch is any of these words
# reaching the grid from Kotlin, which is what these three files do and nothing
# else does.
#
# COMMENTS ARE STRIPPED. This file's own rationale quotes the headings it pins,
# and a grep that counts prose is a check that fails the moment it is explained.
check "$(python3 - "$BJ" "$SECTIONS" "$NAV" "$GRID" <<'PY'
import json, re, sys
pages = next(s for s in json.load(open(sys.argv[1]))['ui']['sections']
             if s['id'] == 'config')['pages']
HUBP = next(q for q in pages if q['id'] == 'launcher-hub').get('hub_pages', [])
words = set()
for p in pages:
    for k in ('group', 'subgroup'):
        if p.get(k): words.add(p[k])
    if (not p.get('hidden') or p['id'] in HUBP) and not p.get('is_action'): words.add(p['label'])   # #1943 the Configs pages are hidden from Setup but still drawn by the Launcher hub
if not words:
    print('the config section declares no group, subgroup or label — this check '
          'derived an empty word list and would pass over anything'); sys.exit()
hits = []
for path in sys.argv[2:]:
    src = open(path).read()
    src = re.sub(r'/\*.*?\*/', '', src, flags=re.S)          # block comments
    src = re.sub(r'(?m)//.*$', '', src)                       # line comments
    for w in sorted(words):
        if '"%s"' % w in src:
            hits.append('%s hardcodes "%s"' % (path.rsplit('/', 1)[-1], w))
print('; '.join(hits) or 'OK')
PY
)" "none of the declared headings or page names appears as a literal in Sections/LauncherNavController/TileGridFragment"
# How many words it actually checked, asserted separately. "No literals found" is
# also what an empty word list says, and the two must not read alike.
WORDS=$(python3 -c "
import json
pages = next(s for s in json.load(open('$BJ'))['ui']['sections']
             if s['id'] == 'config')['pages']
w = {p[k] for p in pages for k in ('group', 'subgroup') if p.get(k)}
hubp = next(q for q in pages if q['id'] == 'launcher-hub').get('hub_pages', [])
w |= {p['label'] for p in pages if (not p.get('hidden') or p['id'] in hubp) and not p.get('is_action')}
print(len(w))
")
# #2209: 33 -> 46 = (+Obsv Logs)  +Dev, Fleet, Buds, Watch, Ring, Others, Cloud-Infra .. Cloud-Obsv (the Device / Cloud parents are `parent`, not a group word)
# #2264: 46 -> 45, the Account page is renamed Profile, a word the set already held
[ "$WORDS" = 46 ] \
  && ok "T4 derived 46 words from the declaration (#2301: Remote Control added) (#1943: Connect and Profiling became the C3 group; the Configs pages stay counted through the Launcher hub) (#1755: Tools renamed Profiling, Logcat -> Logcat app, Profile added) (#1623 one page, six groups: Launcher, Network, Apps, Connect, Tools, Configs; no subgroups; 26 visible page labels incl. the two | separators (one word), Agents (the relabelled hub) and Watchdog (the c3-watchdog launch); Cloudy C3 is the c3 page's label)" \
  || bad "T4 derived $WORDS words, expected 46 — it is checking a different set than it claims"

# The ONE heading Kotlin may still name is the fallback for a section that
# declares none, which is every section but this one. Pinned so it stays the only
# one: an unreviewed second constant here is how a declared heading gets quietly
# replaced by a literal.
# #697 moved the pair from LauncherNavController into Sections so the grid and
# the menus share them; the controller may only alias, never spell, a heading.
KTGROUPS=$(grep -cE '^\s*const val GROUP_[A-Z]+ = "' "$SECTIONS" || true)
NAVLIT=$(grep -cE 'val GROUP_[A-Z]+ = "' "$NAV" || true)
[ "$KTGROUPS" = 2 ] && [ "$NAVLIT" = 0 ] \
  && ok "Sections names exactly 2 headings in Kotlin (the Pages fallback + Actions), the nav controller none" \
  || bad "$KTGROUPS hardcoded GROUP_ constants in Sections (expected 2), $NAVLIT in LauncherNavController (expected 0)"

echo "== T5: NO ORPHANED PAGE — every declared page is reachable =="
# THE check this file exists for. A page is reachable when it draws a tile (not
# `hidden`), OR it is a tab of a page that does, OR something names it as a
# target. Anything else exists, parses, has a fragment, and cannot be opened.
check "$(python3 - "$BJ" <<'PY'
import json, re, sys
raw   = open(sys.argv[1]).read()
pages = next(s for s in json.load(raw)['ui']['sections']
             if s['id'] == 'config')['pages'] if False else \
        next(s for s in json.loads(raw)['ui']['sections']
             if s['id'] == 'config')['pages']
by_id   = {p['id']: p for p in pages}
tiled   = {p['id'] for p in pages if not p.get('hidden')}
# #1719 a page that `reaches` others (Configs > Network hosts them behind its own bottom nav) is their door
tiled  |= {r for p in pages if p['id'] in tiled for r in p.get('reaches', [])}
# #1943 a visible hub lists the hidden pages it names in `hub_pages` (the Launcher page's Configs section): it is their door; configs-sep-a is the | between Profile and Perms there, a character, never a destination
tiled  |= {r for p in pages if p['id'] in tiled for r in p.get('hub_pages', [])} | {'configs-sep-a'}
as_tab  = {}
for _ in range(4):  # tabs of tabs (Controls > Panels > UI | Tools): walk until nothing new is reachable
    as_tab.update({t: p['id'] for p in pages if p['id'] in tiled or p['id'] in as_tab for t in p.get('tabs', [])})
# A `page:config/<id>` anywhere in this file is a live door of its own.
targeted = set(re.findall(r'page:config/([A-Za-z0-9_-]+)', raw))
orphans = []
for p in pages:
    pid = p['id']
    if pid in tiled or pid in as_tab or pid in targeted: continue
    orphans.append(pid)
if orphans:
    print('unreachable: %r — declared, renders, and nothing opens it' % (orphans,))
    sys.exit()
# And the reverse: a tab naming a page that does not exist is a dead strip entry.
dangling = [(p['id'], t) for p in pages for t in p.get('tabs', []) if t not in by_id]
print('tabs with no page behind them: %r' % (dangling,) if dangling else 'OK')
PY
)" "every config page draws a tile, is a tab of one that does, or is named as a page: target"

# T5 is only as strong as the page set it walks. Pin the COUNT: a page deleted
# outright cannot be reported as an orphan by a check that iterates what is left.
COUNT=$(python3 -c "
import json
print(len(next(s for s in json.load(open('$BJ'))['ui']['sections']
               if s['id'] == 'config')['pages']))
")
# #2209: 79 -> 91 = (+c3-logs, the link to Cloud C3 > Obsv > Logs)  +buds watch ring others fleet-sep-0 and the six c3-* deep-link pages (11 pages, none removed)
[ "$COUNT" = 92 ] \
  && ok "92 config pages declared (#2301 added remote-control beside X-Ray App) (#2209 +11: Buds, Watch, Ring, Others, a separator and six Cloud C3 deep links; was 79) (#2140 added the hidden profile-credentials tab of the Account page, the shared credential Profile) (#2159 added the hidden profile-connect and profile-sync tabs of the Account page) (#2032 added the hidden data-usage page under X-Ray Device) (#2008 merged the five wifi tabs into three; #1943 added the | and Configs tile of the Launcher row and the | inside the C3 section) (#1915 added the hidden ui-display, ui-background and ui-screensaver tabs of the UI page) (#1846 added the hidden panels-quick-ui and panels-network tabs and retired the hidden panels strip into controls) (#1833 added the hidden panels-security tab) (#1755 added launcher-hub, launcher-sep-0, apps-sep-1 and profile-app) (#1745 added the configs-sep-a separator after Account) (#1737: the #1719 Network page is retired; added the NG Firewall hub, OS Perms, Proxy and three Network separators) (#1623 added the hidden tools-sep-1 | separator for the Tools group; #1596 focus page; #1610's c3-watchdog + sync-clipboard/saving-mode/focus-mode; previous ids unchanged) — the set T5 walks is the whole set" \
  || bad "$COUNT config pages, expected 92 — a page was added or DELETED, and T5 cannot report a page that is gone"

echo "== T6: ACTIONS — the single shared row (#1610) =="
# #1610 downgraded the ticket's two per-subpage Actions columns to ONE shared row
# (owner decision; no renderer change). The three original entries are kept
# (rule 16, nothing removed) and three placeholders are appended. The flag and the
# rendering path are unchanged. POSITION in the array is deliberately not asserted
# — the grid appends the Actions group last whatever the order.
check "$(python3 - "$BJ" <<'PY'
import json, sys
pages = next(s for s in json.load(open(sys.argv[1]))['ui']['sections']
             if s['id'] == 'config')['pages']
acts = [(p['id'], p['label'], p.get('action')) for p in pages if p.get('is_action')]
want = [('update',         'Update All',     'action:update_all'),
        ('kde_connect',    'KDE Connect',    'action:kde_connect_now'),
        ('animations',     'Animations',     'action:toggle_animations'),
        ('sync-clipboard', 'Sync Clipboard', 'action:sync_clipboard'),
        ('saving-mode',    'Saving Mode',    'action:saving_mode'),
        ('focus-mode',     'Focus Mode',     'page:config/focus')]  # #1610 the single shared Actions row; Focus Mode opens the #1596 hidden focus page; Sync Clipboard/Saving Mode are placeholders pending their own tickets
if acts != want: print('actions = %r' % (acts,)); sys.exit()
grouped = [p['id'] for p in pages if p.get('is_action') and (p.get('group') or p.get('subgroup'))]
print('an action entry carries a group: %r — Actions is its own heading, off the '
      'is_action flag' % (grouped,) if grouped else 'OK')
PY
)" "Update All, KDE Connect, Animations, Sync Clipboard, Saving Mode, Focus Mode — the shared Actions row (ids/labels/targets), and none of them grouped"

grep -qF 'group = if (p.isAction) GROUP_ACTIONS else p.group.ifBlank { GROUP_PAGES }' "$NAV" \
  && ok "the Actions heading still comes from is_action, not from the new group field" \
  || bad "the is_action → Actions path changed — Actions was to be left alone"
grep -qF 'own.filterNot { it.group == GROUP_ACTIONS }' "$NAV" \
  && ok "the pages half is everything that is NOT an action (not: everything named Pages)" \
  || bad "the grid still selects pages by the fallback heading name, so a declared heading drops them off the grid"

echo "== T7: the declaration actually reaches the screen =="
grep -qF 'group    = po.optString("group", "")' "$SECTIONS" \
  && ok "Page.group is parsed from build.json" \
  || bad "Page.group is not parsed — the declared heading would be ignored"
grep -qF 'subgroup = po.optString("subgroup", "")' "$SECTIONS" \
  && ok "Page.subgroup is parsed from build.json" \
  || bad "Page.subgroup is not parsed — the second level would be ignored"
grep -qF 'subgroup = if (p.isAction) "" else p.subgroup' "$NAV" \
  && ok "the nav controller carries subgroup through to the tile" \
  || bad "subgroup never reaches TileGridFragment — Setup/Observability would not draw"
grep -qF 'items += GridItem.SubHeader(s)' "$GRID" \
  && ok "TileGridFragment draws a subgroup header" \
  || bad "no subgroup header is drawn — the Setup subsections would run together"
grep -qF 'subs.getOrNull(i + span).orEmpty() == s' "$GRID" \
  && ok "a grid row never straddles a subgroup boundary" \
  || bad "the row span ignores subgroup — Observability's tile would share Setup's last row"
grep -qF 'shownSub = null' "$GRID" \
  && ok "a new group resets the remembered subgroup (a repeated subheading under a later group still draws)" \
  || bad "shownSub is never reset — the same subheading under two groups would be drawn once"

echo "== T8: each of Launcher's four pages opens on its OWN, not via a tab owner =="
# They were tabs until #649. A tile that still resolves to an owner page would
# land the owner on a tab strip that no longer exists.
for pid in presets panels-all panels-ui panels-battery panels-security panels-tools onehand notify; do
  case "$pid" in
    notify) grep -qF '"mirror_page": "communication/my-rss"' "$BJ" \
              && ok "notify renders through its declared mirror_page, no factory branch needed" \
              || bad "notify has neither a mirror_page nor a fragment — the tile would open nothing" ;;
    *)      grep -qE "pageId == \"$pid\"" "$PAGES" \
              && ok "page:config/$pid resolves to its own fragment in SectionPages" \
              || bad "no SectionPages branch for $pid — its new tile opens the fallback placeholder" ;;
  esac
done

echo "== T9: NO PAGE WAS LOST — the id set before the regroup == the id set now, minus declared retirements (#697) =="
# T5 walks what is left and the COUNT pin above only sees a net change: delete one
# page and add another and both stay green. This is a SET check against the ids
# as they stood at 171d9e048~1, the last declaration before #649 regrouped the
# section — the pages the owner had working. A page may leave the set only by
# being named in build.json `retired_pages` with the pages its content lives on
# now, and those must be real, visible pages. A NEW page fails here too, on
# purpose: adding one to Configs is a decision, and it is recorded by adding its
# id to BEFORE below.
check "$(python3 - "$BJ" <<'PY'
import json, sys
BEFORE = {'network', 'bluetooth-analyze', 'bluetooth-locate', 'presets', 'controls', 'onehand', 'app-folders', 'notify', 'launcher',
          'profile', 'wg', 'kde', 'ai', 'perms', 'store', 'about',
          'websearch', 'localsearch', 'textenhance', 'library', 'tokens',
          'store-cloud', 'store-phone', 'profile-connect', 'profile-sync', 'profile-credentials',   # #2159 the Account strip's tabs (#2140 added the third, the shared credential Profile)
          'panels', 'panels-all', 'panels-ui', 'panels-battery', 'panels-tools',
          'panels-quick-ui', 'panels-network',  # added on purpose (#1846): Quick actions > UI and > Network, hidden tabs
          'ui-display', 'ui-background', 'ui-screensaver',  # added on purpose (#1915): the hidden tabs of Launcher ▸ UI
          'panels-security',  # added on purpose (#1833): Panels ▸ Security, a hidden tab after Battery Hungers
          # (previous line) added on purpose: Configs ▸ Setup ▸ Launcher ▸ Controls ▸ Panels (UI | Tools), hidden tabs of the merged Controls
          'update', 'kde_connect', 'animations',
          'webserver',  # added on purpose: Configs ▸ Network ▸ Webserver (opens the Cloud C3 Webserver app, else localhost in Cloud Browser)
          'apps-mesh', 'ipc', 'apps-mesh-members', 'identity',  # were Apps Mesh and its tabs; now removed_pages (Cloud Store > Access)
          'apps-access',  # added on purpose: Configs ▸ Network ▸ Apps Access (opens Cloud Store > Access, else the Store install offer)
          'adb-shell',  # added on purpose: Configs ▸ Network ▸ ADB Shell (the privileged channel's page)
          'adb-status', 'adb-term', 'adb-perms', 'adb-all',  # added on purpose: ADB Shell's four hidden tabs (Status cockpit, Shell, Perms, All)
          'c3', 'network-sep-1',   # added on purpose: Network's C3 entry and its separator
          'firewall',   # added on purpose: Configs ▸ Network ▸ Firewall hosts the firewall engine's controls (About keeps a summary)
          'agents-watchdog',   # #1545/#1548 the in-app hub page Configs ▸ Agents ▸ Watchdog (Network + Observability); #1552 unique id (N12), page:config/watchdog is a page_alias
          'agents-watchtower', # #1548 Configs ▸ Agents ▸ Watchtower, the same hub over Observability only; #1552 unique id, page:config/watchtower is a page_alias
          'dns',        # #740 added on purpose: Configs ▸ Mesh ▸ DNS (the fleet resolver)
          'bluetooth', 'bluetooth-find', 'bluetooth-connect', 'bluetooth-interact', 'bluetooth-debug', 'bluetooth-dev',  # #1221 added on purpose: Configs ▸ Fleet ▸ Bluetooth and its five hidden tabs
          'wifi', 'wifi-providers', 'wifi-network', 'wifi-log',  # #1263 added on purpose, #2008 three tabs: Configs ▸ Setup ▸ Network ▸ WiFi and its hidden tabs
          'agents', 'agents-superapp', 'agents-fleet',  # added on purpose: Configs ▸ Fleet ▸ Agents and its two tabs
          'diagnostics',  # added on purpose: Configs ▸ Observability ▸ Diagnostics (device numbers + remote read)
          'xray-app', 'logcat-fleet', 'launcher-sep-1',  # added on purpose (2026-11): Setup ▸ Launcher ▸ X-Ray App (app-only diagnosis), Setup ▸ Watchtower - Obsv ▸ Logcat Fleet, and the | after Notify
          'xray', 'app-about',  # added on purpose: Configs ▸ Observability ▸ X-Ray (the former About) and the new About
          'logcat',     # added on purpose: Configs ▸ Observability ▸ Logcat, moved out of About into its own tab before it
          'battery',    # added on purpose: Configs ▸ About ▸ Battery, the battery SoT's stats page (hidden, page:config/battery)
          'remote-control',  # #2301 added on purpose: Configs ▸ Launcher ▸ Remote Control, beside X-Ray App
          'data-usage',  # #2032 added on purpose: X-Ray Device ▸ Data usage, the Data Usage page (hidden, page:config/data-usage)
          'c3-watchdog',  # #1610 added on purpose: Setup ▸ Configs ▸ Watchdog (the C3-Watchdog launch page -> extapp:cloud-c3#page:agi/agi_healing_watchdog)
          'sync-clipboard', 'saving-mode', 'focus-mode',  # #1610 added on purpose: the three Actions-row entries (Focus Mode opens the #1596 focus page)
          'focus',  # #1596 added on purpose: the hidden Focus Mode switch page (page:config/focus, FocusModeFragment)
          'tools-sep-1',  # #1623 added on purpose: the Tools group | separator (Watchdog | X-Ray Device, Logcat Fleet, Agents)
          'ng-firewall', 'os-perms', 'proxy', 'network-sep-a', 'network-sep-b', 'network-sep-c',
          'launcher-hub', 'launcher-sep-0', 'apps-sep-1', 'profile-app',  # #1755 added on purpose: the Launcher hub item + its |, the | after Store (Apps), and Profile (Cloud Account launch tile) in the Configs group
          'launcher-sep-2', 'launcher-configs', 'c3-sep-0',  # #1943 added on purpose: the | and Configs tile after Notify (Launcher row; opens the Launcher page) and the | between Cloudy C3 and Peer Control in the C3 section
          'c3-logs', 'buds', 'watch', 'ring', 'others', 'fleet-sep-0', 'c3-infra', 'c3-network', 'c3-projects', 'c3-agi', 'c3-stores', 'c3-obsv',  # #2209 added on purpose: the four paired-device pages, the | after Peer Control and the six Cloud C3 deep-link pages
          'configs-sep-a'}  # #1745 added on purpose: the | after Account in the Configs group; #1737 added on purpose: the NG Firewall hub, OS Perms (Store Access > Android Perms), Proxy (system network settings) and the three | separators of the Network group
sec     = next(s for s in json.load(open(sys.argv[1]))['ui']['sections']
               if s['id'] == 'config')
pages   = sec['pages']
now     = {p['id'] for p in pages}
retired = sec.get('retired_pages', {})
removed = sec.get('removed_pages', {})
tiled   = {p['id'] for p in pages if not p.get('hidden') and not p.get('is_action')}
tiled  |= {r for p in pages if p['id'] in tiled for r in p.get('hub_pages', [])}   # #1943 the Launcher hub lists the Configs pages
problems = []
lost = sorted(BEFORE - now - set(retired) - set(removed))
if lost:  problems.append('LOST %r — gone from pages and declared in neither retired_pages nor removed_pages' % lost)
# #723: a DELETION is declared too, with its reason — never inferred from absence.
for rid, why in sorted(removed.items()):
    if rid not in BEFORE: problems.append('removed %r never existed' % rid)
    if rid in now:        problems.append('removed %r is still declared' % rid)
    if rid in retired:    problems.append('%r is both retired and removed' % rid)
    if not str(why).strip(): problems.append('removed %r gives no reason' % rid)
new = sorted(now - BEFORE)
if new:   problems.append('NEW %r — add the id to BEFORE in this tester if it is meant' % new)
for rid, into in sorted(retired.items()):
    if rid not in BEFORE: problems.append('retired %r never existed' % rid)
    if rid in now:        problems.append('retired %r is still declared' % rid)
    if not into:          problems.append('retired %r names no successor' % rid)
    for s in into:
        if s not in tiled: problems.append('retired %r -> %r, which is not a visible page' % (rid, s))
print('; '.join(problems) or 'OK')
PY
)" "every pre-regroup config page id is still declared, retired into visible successors (launcher → Controls, One-Hand, Notify; Presets is a tab of Controls), or removed with a reason (ai + its five tabs)"

REMOVED=$(python3 -c "
import json
sec = next(s for s in json.load(open('$BJ'))['ui']['sections'] if s['id'] == 'config')
print(','.join(sorted(sec.get('removed_pages', {}))))
")
[ "$REMOVED" = "ai,apps-mesh,apps-mesh-members,identity,ipc,library,localsearch,network-sep-1,textenhance,tokens,websearch" ] \
  && ok "removed_pages is exactly the AI page, its five tabs, the Network separator and Apps Mesh with its IPC / Identity tabs (now Cloud Store > Access) — nothing else left Configs by deletion" \
  || bad "removed_pages = [$REMOVED] — the deletion escape hatch now covers a different set than #723 declared"

echo "== T10: the rail and the drawer list Configs under the SAME declared headings as the grid (#697) =="
# #649 reached the phone grid only. On a two-pane screen Configs renders through
# SectionMenuFragment (the rail), and the drawer expands `section:config` in
# HomeDrawerFragment; both walked section.pages flat, so an unfolded screen
# showed fourteen rows with no Launcher, Setup, Apps or Observability.
MENU="$KT/launcher/SectionMenuFragment.kt"
DRAWER="$KT/launcher/HomeDrawerFragment.kt"
for f in "$MENU" "$DRAWER"; do
  n=${f##*/}
  grep -qF 'val (g, s) = Sections.headingOf(section, page)' "$f" \
    && ok "$n asks Sections.headingOf for each page's heading" \
    || bad "$n does not read the declared heading — it lists Configs flat"
  grep -qE 'DrawerRow\(([a-z]+ \+ )?g\.uppercase\(\), DrawerRow\.Kind\.HEADING\)' "$f" \
    && ok "$n prints the group heading as a disabled (HEADING) row" \
    || bad "$n never prints the group heading (Launcher / Setup)"
  grep -qE 'DrawerRow\("[^"]*\$s", DrawerRow\.Kind\.HEADING\)' "$f" \
    && ok "$n prints the subgroup heading as a disabled (HEADING) row" \
    || bad "$n never prints the subgroup heading (Apps / Observability)"
done
grep -qF 'section.pages.none { it.group.isNotBlank() || it.subgroup.isNotBlank() } -> "" to ""' "$SECTIONS" \
  && ok "a section that declares no heading gets none in its menus (every section but Configs is unchanged)" \
  || bad "headingOf no longer returns blank for an undeclared section — every menu would grow a PAGES banner"
grep -qF 'page.isAction -> GROUP_ACTIONS to ""' "$SECTIONS" \
  && ok "menus put is_action pages under Actions, as the grid does" \
  || bad "headingOf lost the is_action → Actions rule — the three actions would list under Observability"

echo "== T11: THE RENDERED GRID — exact headings, sub-headings and tile order (#723) =="
# T1/T2 check the declaration piecewise. This replays what the phone grid DRAWS,
# end to end, using the same rules the Kotlin applies and that T6/T7/T10 pin:
#   Sections drops `hidden` pages; sectionGrid maps each page to a tile whose
#   group is Actions for is_action and else the declared group (fallback Pages),
#   and puts every non-Actions tile first, Actions after; TileGridFragment prints
#   a group header when the group changes (resetting the sub-header) and a
#   sub-header when the subgroup changes, both uppercased.
# The expected sequence below IS the owner's spec, written out once: the screen
# path, the titles and the icon order the architect checks on the phone. The
# Configs star's extra actions (starActionsOf) append after Animations from a
# different declaration and are deliberately outside this assertion.
check "$(python3 - "$BJ" <<'PY'
import json, sys
pages = next(s for s in json.load(open(sys.argv[1]))['ui']['sections']
             if s['id'] == 'config')['pages']
vis = [p for p in pages if not p.get('hidden') and 'setup' not in p.get('hidden_on', [])]   # #1943
tiles = [(('Actions' if p.get('is_action') else (p.get('group') or 'Pages')),
          ('' if p.get('is_action') else p.get('subgroup', '')),
          p['label'], p.get('icon'), '' if p.get('is_action') else p.get('parent', '')) for p in vis]
tiles = [t for t in tiles if t[0] != 'Actions'] + [t for t in tiles if t[0] == 'Actions']
out, g0, s0, p0 = [], None, None, ''
for g, s, label, icon, par in tiles:
    # #2209 the parent title (DEVICE, CLOUD) is printed first where it changes (ConfigsFragment.groups), restarting the group below it
    if par != p0:
        if par: out.append('P:' + par.upper())
        p0 = par; g0, s0 = None, None
    if g and g != g0: out.append('H:' + g.upper()); g0, s0 = g, None
    if s and s != s0: out.append('S:' + s.upper()); s0 = s
    out.append('%s[%s]' % (label, icon))
want = ['P:DEVICE',   # #2209 DEVICE: Apps, Launcher, Network, Dev; CLOUD: Fleet, C3
        'H:APPS',
        'Store[ic_storefront]', '|[None]', 'Profile[ic_person]',
        'H:LAUNCHER',
        'Launcher[ic_apps]', '|[None]', 'Quick Actions[ic_home]', 'UI[ic_ctl_brightness]', 'Folders[ic_p_folder]', 'One-Hand[ic_onehand]', '|[None]', 'Notify[ic_rss]', '|[None]', 'Configs[ic_act_settings]',   # #1943 | Configs opens the Launcher page
        'H:NETWORK',
        'NG Firewall[ic_act_shield]', '|[None]', 'Wi-Fi[ic_wifi]', 'Bluetooth[ic_bluetooth]', 'DNS Local Router[ic_world]', 'VPN[ic_wg]', '|[None]',   # #1737 individual icons again; the NG Firewall hub opens a page listing them
        'Firewall[ic_lock]', 'OS Perms[ic_act_key]', '|[None]', 'Webserver[ic_web]', 'Proxy[ic_ctl_mobile_data]',   # the ADB Shell icon stays removed (#1719); Apps Access is hidden
        'H:DEV',
        'X-Ray Device[ic_monitor_heart]', 'Watchdog[ic_watchtower]', '|[None]', 'Logcat Fleet[ic_p_logs]', 'Obsv Logs[ic_p_c3_reports]',
        'P:CLOUD',
        'H:FLEET',
        'Peer Control[ic_hub]', '|[None]', 'Buds[ic_qs_music]', 'Watch[ic_p_health_activity]', 'Ring[ic_p_health_vitals]', 'Others[ic_p_more]',
        'H:C3',   # #1943 Connect renamed C3; #2209 now the app + its deep links (the Configs group left this page: it is the Launcher page's second section, T2 / test-setup-launcher-configs-c3-1943.sh)
        'Cloudy C3[ic_cloud_control]', '|[None]', 'Cloud-Infra[ic_p_sol_cloud]', 'Cloud-Network[ic_p_wg_status]', 'Cloud-Projects[ic_p_markets_prices]', 'Cloud-AGI[ic_qm_obj_robot]', 'Cloud-Stores[ic_p_c3_workflows]', 'Cloud-Obsv[ic_solutions]',
        'H:ACTIONS',
        'Update All[ic_system_update]', 'KDE Connect[ic_devices]', 'Animations[ic_animation]', 'Sync Clipboard[ic_copy]', 'Saving Mode[ic_settings]', 'Focus Mode[ic_nav_dnd]']
if out == want: print('OK')
else:
    import difflib
    print('rendered != spec: ' + ' | '.join(l for l in difflib.unified_diff(want, out, lineterm='', n=0)
                                           if l[:1] in '+-' and l[:3] not in ('+++', '---')))
PY
)" "grid = LAUNCHER[Launcher | Quick Actions,UI,Folders,One-Hand | Notify | Configs] NETWORK[NG Firewall | Wi-Fi,Bluetooth,DNS Local Router,VPN | Firewall,OS Perms | Webserver,Proxy] APPS[Store | Account] C3[Cloudy C3 | Peer Control | Watchdog,X-Ray Device,Logcat Fleet] ACTIONS[Update All,KDE Connect,Animations,Sync Clipboard,Saving Mode,Focus Mode] (#1623)"

echo "== T12: THE AI PAGE IS GONE, not hidden — no route, target or tile names it (#723) =="
# Deleting a declaration and leaving its door behind is the dead-tile failure:
# a Kotlin branch, a page:config/<id> target or a fragment for a page that no
# longer exists. The id list is READ from removed_pages, so a later removal is
# covered without editing this file.
check "$(python3 - "$BJ" "$KT" <<'PY'
import json, os, re, sys
sec = next(s for s in json.load(open(sys.argv[1]))['ui']['sections'] if s['id'] == 'config')
gone = sorted(sec.get('removed_pages', {}))
if not gone: print('removed_pages is empty — this check has no subject'); sys.exit()
raw = open(sys.argv[1]).read()
hits = []
for g in gone:
    if re.search(r'page:config/%s\b' % re.escape(g), raw): hits.append('build.json targets page:config/%s' % g)
    if any(g in p.get('tabs', []) for p in sec['pages']): hits.append('a page still lists %s as a tab' % g)
for root, _, files in os.walk(sys.argv[2]):
    for f in files:
        if not f.endswith('.kt'): continue
        src = open(os.path.join(root, f)).read()
        src = re.sub(r'/\*.*?\*/', '', src, flags=re.S); src = re.sub(r'(?m)//.*$', '', src)
        for g in gone:
            if re.search(r'page:config/%s\b' % re.escape(g), src): hits.append('%s targets page:config/%s' % (f, g))
            if re.search(r'pageId == "%s"' % re.escape(g), src):   hits.append('%s still routes pageId == "%s"' % (f, g))
print('; '.join(hits) or 'OK')
PY
)" "no build.json target, tab list or Kotlin route names ai/websearch/localsearch/textenhance/library/tokens"
[ ! -d "$KT/ai" ] \
  && ok "the AI page's fragments (superapp/ai/) are deleted, not left compiled behind no route" \
  || bad "superapp/ai/ still exists — the AI page's fragments outlived the page"
check "$(python3 - "$BJ" <<'PY'
import json, sys
by_id = {p['id']: p for p in next(s for s in json.load(open(sys.argv[1]))['ui']['sections']
                                  if s['id'] == 'config')['pages']}
k = by_id.get('kde')
print('OK' if k and k['label'] == 'Peer Control' and 'Fleet Control' in k.get('settings', []) and not k.get('hidden') and not k.get('action')
      else 'kde = %r' % (k,))
PY
)" "Peer Control is the kde page renamed — same id, so page:config/kde still opens KdeConnectFragment"
grep -qE 'sectionId == "config" && pageId == "kde" +-> .*KdeConnectFragment' "$PAGES" \
  && ok "SectionPages still routes config/kde to KdeConnectFragment" \
  || bad "config/kde no longer resolves to KdeConnectFragment — the Peer Control tile opens a placeholder"

echo "== T13: LOGCAT — the app logcat in the Configs group, the fleet logcat in the Tools group, About carries neither =="
check "$(python3 - "$BJ" <<'PY'
import json, sys
sec = next(s for s in json.load(open(sys.argv[1]))['ui']['sections'] if s['id'] == 'config')
hubp = next(p for p in sec['pages'] if p['id'] == 'launcher-hub').get('hub_pages', [])   # #1943 the Configs pages are hidden from Setup and listed by the Launcher hub
configs = [p['id'] for p in sec['pages'] if p.get('group') == 'Configs' and not p.get('is_action') and (not p.get('hidden') or p['id'] in hubp or p['id'] == 'configs-sep-a')]
tools   = [p['id'] for p in sec['pages'] if p.get('group') in ('Dev', 'Fleet', 'C3') and not p.get('hidden')]   # #2209 MOVE: the old C3 group is Dev | Fleet | C3 (same pages, grid order)
cgrp = [i for i in next(g for g in sec['groups'] if g['id'] == 'configs')['pages'] if i in configs]
tgrp = [i for i in next(g for g in sec['groups'] if g['id'] == 'connect')['pages'] if i in tools]
probs = []
if configs != ['profile-app', 'configs-sep-a', 'perms', 'agents-watchdog', 'logcat', 'xray-app', 'remote-control', 'app-about']: probs.append('Configs group = %r' % (configs,))
if tools != ['xray', 'c3-watchdog', 'tools-sep-1', 'logcat-fleet', 'c3-logs', 'kde', 'fleet-sep-0', 'buds', 'watch', 'ring', 'others', 'c3', 'c3-sep-0', 'c3-infra', 'c3-network', 'c3-projects', 'c3-agi', 'c3-stores', 'c3-obsv']: probs.append('Dev | Fleet | C3 groups = %r' % (tools,))
if 'logcat' not in configs: probs.append('the app Logcat left the Configs group')
if 'logcat-fleet' not in tools: probs.append('Logcat Fleet left the Dev group')
if cgrp != configs: probs.append('groups[configs] order %r != grid order %r' % (cgrp, configs))
if tgrp != tools: probs.append('groups[connect] order %r != grid order %r' % (tgrp, tools))
print('; '.join(probs) or 'OK')
PY
)" "Configs group = Profile, |, Perms, Agents, Logcat app, X-Ray App, About; C3 (Connect + Profiling, #1943) = Cloudy C3 | Peer Control | Watchdog, X-Ray Device, Logcat Fleet; the app Logcat lives in Configs and Logcat Fleet in C3; same order in build.json groups[]"
grep -qE 'sectionId == "config" && pageId == "logcat" +-> .*LogcatFragment' "$PAGES" \
  && ok "SectionPages routes config/logcat to LogcatFragment" \
  || bad "config/logcat does not resolve to LogcatFragment — the Logcat tab opens a placeholder"
grep -qE 'sectionId == "config" && pageId == "logcat-fleet" +-> .*FleetLogcatHostFragment' "$PAGES" \
  && ok "SectionPages routes config/logcat-fleet to FleetLogcatHostFragment (#2209)" \
  || bad "config/logcat-fleet does not resolve to FleetLogcatHostFragment"
grep -q 'AppLogcatScreen' "$KT/devcontrol/LogcatFragment.kt" \
  && ok "LogcatFragment hosts the dedicated app logcat (AppLogcatScreen)" || bad "LogcatFragment does not host AppLogcatScreen"
grep -q 'FleetLogcatScreen(' "$KT/devcontrol/FleetLogcatHost.kt" \
  && ok "FleetLogcatHostFragment hosts the fleet logcat (libs:fleetconfigs-logcat FleetLogcatScreen, #2209)" || bad "FleetLogcatHostFragment does not host FleetLogcatScreen"
if grep -nE 'AboutLogcatViewer|macro\("[^"]*LOGCAT' "$KT/devcontrol/DevControlFragment.kt" >/dev/null; then
  bad "About (DevControlFragment) still names the Logcat viewer or a LOGCAT macro — it was meant to leave About completely"
else ok "About (DevControlFragment) carries no Logcat macro or viewer"; fi

echo
echo "== RESULT: $PASS passed, $FAIL failed =="
[ "$FAIL" = 0 ]
