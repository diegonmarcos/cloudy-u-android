#!/usr/bin/env bash
# Tester (#2209): the SuperApp Setup reorganisation, nothing removed (rule 16, REORGANISE = new display, no entry lost).
#   S1  Cloud > Apps > Quickmarks: the Setup group is "Setup Device" in the owner order Store, Account | Launcher, NG Firewall, Dev | Peer Control,
#       Buds, Watch, Ring; "Setup C3" follows it: Cloud C3 | Cloud - Infra, Network, Projects, AGI, Stores, Obsv | Morpheus, Watchtower, Watchdog (#2275).
#   S2  every Setup C3 deep link is `extapp:cloud-c3#page:<section>/<page>` naming a section and page DECLARED in ac_cloud-c3/build.json (the Me
#       deep-link design); the Configs deep-link pages carry the same targets.
#   S3  the Setup page: DEVICE (Apps, Launcher, Network, Dev) then CLOUD (Fleet, C3) as `parent` titles over the groups; Dev holds X-Ray Device and
#       Watchdog (and Logcat Fleet until Cloud C3 ships Obsv > Logs); Fleet holds Peer Control, Buds, Watch, Ring, Others.
#   S4  parity: every Setup page and every Setup quickmark tile of the previous layout is still reachable (a page id, an alias, or the new tile).
#   S6  Cloud - AGI is one plain tile like its siblings (no popup): a tap opens Cloud C3 on its AGI section. Every destination of the folder it
#       replaced (OLD_AGI) is still a page of Cloud C3 > AGI, under the same group and label; a folder inside a folder still opens;
#       no Setup C3 entry says Topology; Cloud C3 opens on Home and every other entry keeps its target (#2273).
#   S9  the Labs tile and the one-hand C3 node open Cloud C3 on Home like Setup does (#2378).
#   S7  no label of Setup > Device or of the shared top bar says Account; its Profile entry opens the shared default Profile sheet first (#2324).
#   S8  every Setup entry that opens the Cloud C3 app (no page of its own) names Home, so it never resumes the page left open (#2273).
#   S5  Buds, Watch, Ring and Others are real pages routed to BtDevicesFragment (kind per page), reading BLUETOOTH_CONNECT (perms need bt_connect).
# Each is then mutated and must turn red. Static, no device, no build.   bash aa_cloud-superapp/test/test-setup-2209.sh
set -u
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
command -v python3 >/dev/null || { echo "FATAL: python3 missing"; exit 2; }
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys, copy
from importlib.util import spec_from_file_location, module_from_spec
R = sys.argv[1]
# The destinations of the removed Cloud - AGI folder: group label -> (page label, page id).
OLD_AGI = {
    'Models': [('C3 ML Router', 'agi_ml_router'), ('Claude', 'agi_claude'), ('Gemini', 'agi_gemini'), ('Lite', 'agi_lite'), ('Tiny', 'agi_tiny')],
    'Apps': [('C3 ML Router App', 'agi_app_router'), ('Self Healing System', 'agi_self_healing')],
    'Context': [('Plugins', 'agi_plugins'), ('Agents', 'agi_ctx_agents'), ('Skills', 'agi_skills'), ('Rules', 'agi_rules'), ('MCPs', 'agi_mcps'),
                ('Hooks', 'agi_hooks'), ('Memory', 'agi_memory')],
    'Agents': [('Active', 'agi_agents_active'), ('Idle', 'agi_agents_idle'), ('History', 'agi_agents_history')],
}
bj0 = json.load(open(R + '/aa_cloud-superapp/build.json'))
c3bj = json.load(open(R + '/ac_cloud-c3/build.json'))
PAGES_KT = open(R + '/aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp/launcher/SectionPages.kt').read()
SRC = R + '/aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp/'
CODE = {n: open(SRC + p).read() for n, p in (('grid', 'launcher/GroupedTilesFragment.kt'), ('profile', 'accountpage/AccountPageFragment.kt'))}
BAR = R + '/ab_cloud-libs-shared/libs/bottomnav/src/'
CODE['strings'] = open(BAR + 'androidMain/res/values/strings.xml').read()
CODE['wasm'] = open(BAR + 'wasmJsMain/kotlin/com/diegonmarcos/superapp/bottomnav/NavPlatformWasm.kt').read()
sec = lambda bj, i: [s for s in bj['ui']['sections'] if s['id'] == i][0]
grp = lambda bj, t: [g for g in sec(bj, 'cloud')['tile_groups'] if g['title'] == t]
lab = lambda g: [t['label'] for t in g['tiles']]
# every page of ac_cloud-c3 (section/page), and its aliases (the old ids still spoken)
def _walk(prefix, pages):
    for p in pages:
        yield prefix + '/' + p['id']
        yield from _walk(prefix + '/' + p['id'], p.get('pages', []))
# the DECLARED tree of ac_cloud-c3 (#2218 nests pages: network/net_health/vpn_health): section/page and every nested path
C3_SECTIONS = {s['id'] for s in c3bj['ui']['sections'] if not s.get('pages')}   # #2273 a section without pages (Home) is linked by its id
C3_PAGES = {x for s in c3bj['ui']['sections'] for x in _walk(s['id'], s.get('pages', []))}
# the Setup + Launcher pages of the layout before #2209 (id, label): all must still be declared on the Configs page
OLD_PAGES = [('launcher-hub', 'Launcher'), ('controls', 'Quick Actions'), ('panels-ui', 'UI'), ('app-folders', 'Folders'), ('onehand', 'One-Hand'), ('notify', 'Notify'),
             ('ng-firewall', 'NG Firewall'), ('wifi', 'Wi-Fi'), ('bluetooth', 'Bluetooth'), ('dns', 'DNS'), ('wg', 'VPN'), ('firewall', 'Firewall'), ('os-perms', 'OS Perms'),
             ('webserver', 'Webserver'), ('proxy', 'Proxy'), ('store', 'Store'), ('profile', 'Profile'), ('c3', 'Cloudy C3'), ('kde', 'Peer Control'),
             ('c3-watchdog', 'Watchdog'), ('xray', 'X-Ray Device'), ('logcat-fleet', 'Logcat Fleet'), ('profile-app', 'Profile'), ('perms', 'Perms'),
             ('agents-watchdog', 'Agents'), ('logcat', 'Logcat app'), ('xray-app', 'X-Ray App'), ('app-about', 'About')]
OLD_ACTIONS = ['update', 'kde_connect', 'animations', 'sync-clipboard', 'saving-mode', 'focus-mode']
OLD_TILES = {'configs-launcher': 'page:config/launcher-hub', 'configs-ng-firewall': 'page:config/ng-firewall', 'configs-store': 'extapp:cloud-store',
             'configs-account': 'page:config/profile', 'c3': 'extapp:cloud-c3#page:home'}   # configs-profile -> alias of configs-account, configs-about -> page app-about

def walk(tiles):
    for t in tiles:
        yield t
        yield from walk(t.get('tiles', []))

def check(n, bj, code=CODE, c3=None):
    c3 = c3 or c3bj
    f = []; pages = {p['id']: p for p in sec(bj, 'config')['pages']}
    if n == 'S1':
        d = grp(bj, 'Setup Device'); c = grp(bj, 'Setup C3')
        if len(d) != 1 or len(c) != 1: return ['Setup Device / Setup C3 groups: %d / %d' % (len(d), len(c))]
        if lab(d[0]) != ['Store', 'Profile', '|', 'Launcher', 'NG Firewall', 'Dev', '|', 'Peer Control', 'Buds', 'Watch', 'Ring']: f.append('Setup Device = %r' % lab(d[0]))
        if lab(c[0]) != ['Cloud C3', '|', 'Cloud - Infra', 'Cloud - Network', 'Cloud - Projects', 'Cloud - AGI', 'Cloud - Stores', 'Cloud - Obsv', '|', 'Morpheus', 'Watchtower', 'Watchdog']: f.append('Setup C3 = %r' % lab(c[0]))
        order = [g['title'] for g in sec(bj, 'cloud')['tile_groups']]
        if order.index('Setup C3') != order.index('Setup Device') + 1: f.append('Setup C3 is not right below Setup Device: %r' % order)
        if grp(bj, 'Setup'): f.append('a group still wears the old title Setup')
        icons = [t['icon'] for g in sec(bj, 'cloud')['tile_groups'] for t in g['tiles'] if t.get('icon')]
        for t in d[0]['tiles'] + c[0]['tiles']:
            if t.get('icon') and icons.count(t['icon']) > 1: f.append('tile %s shares its icon %s with another Cloud tile' % (t['id'], t['icon']))
    elif n == 'S2':
        for t in walk(grp(bj, 'Setup C3')[0]['tiles']):
            tg = t.get('target', '')
            if t.get('separator') or t.get('tiles') or t.get('id', '').startswith('setup-c3-app-'): continue   # #2275 the C3 apps' own tiles are not deep links
            if not tg.startswith('extapp:cloud-c3#page:'): f.append('%s is not a Cloud C3 deep link: %r' % (t['id'], tg)); continue
            pg = tg.split('#page:', 1)[1]
            if pg not in C3_PAGES and pg not in C3_SECTIONS: f.append('%s targets %s, which ac_cloud-c3 does not declare' % (t['id'], pg))
        for i in ('c3-infra', 'c3-network', 'c3-projects', 'c3-agi', 'c3-stores', 'c3-obsv'):
            p = pages.get(i, {}); st = [t for t in grp(bj, 'Setup C3')[0]['tiles'] if t.get('id') == 'setup-' + i]
            first = st[0] if st else {}
            while first.get('tiles'): first = first['tiles'][0]   # a folder's Configs link is its first page
            if not st or p.get('action') != first.get('target'): f.append('Configs page %s action %r != its quickmark tile' % (i, p.get('action')))
    elif n == 'S3':
        P = lambda g: [p['label'] for p in sec(bj, 'config')['pages'] if p.get('group') == g and not p.get('hidden') and not p.get('separator')]
        if P('Dev') != ['X-Ray Device', 'Watchdog', 'Logcat Fleet', 'Obsv Logs']: f.append('Dev = %r' % P('Dev'))
        if P('Fleet') != ['Peer Control', 'Buds', 'Watch', 'Ring', 'Others']: f.append('Fleet = %r' % P('Fleet'))
        want = {'Apps': 'Device', 'Launcher': 'Device', 'Network': 'Device', 'Dev': 'Device', 'Fleet': 'Cloud', 'C3': 'Cloud'}
        order = []
        for p in sec(bj, 'config')['pages']:
            if p.get('hidden') or p.get('is_action') or p.get('group') in (None, '', 'Configs'): continue
            if p['group'] not in want: f.append('page %s is in the unexpected group %s' % (p['id'], p['group'])); continue
            if p.get('parent') != want[p['group']]: f.append('page %s parent %r != %r' % (p['id'], p.get('parent'), want[p['group']]))
            if not order or order[-1] != p['group']: order.append(p['group'])
        if order != ['Apps', 'Launcher', 'Network', 'Dev', 'Fleet', 'C3']: f.append('group order %r' % order)
        if pages['logcat-fleet'].get('group') != 'Dev' or pages['c3-logs'].get('action') != 'extapp:cloud-c3#page:ops/obs_logcat': f.append('Logcat Fleet left Dev or its link to Cloud C3 > Obsv > Logs is gone')
    elif n == 'S4':
        for pid, label in OLD_PAGES:
            p = pages.get(pid)
            if p is None: f.append('page %s is gone' % pid)
            elif p['label'] != label: f.append('page %s label %r != %r' % (pid, p['label'], label))
            elif p.get('hidden') and pid not in (pages['launcher-hub'].get('hub_pages') or []): f.append('page %s went hidden' % pid)
        for a in OLD_ACTIONS:
            if a not in pages or not pages[a].get('is_action'): f.append('Actions row lost %s' % a)
        tiles = {t['id']: t for g in sec(bj, 'cloud')['tile_groups'] for t in g['tiles']}
        for tid, tg in OLD_TILES.items():
            if tiles.get(tid, {}).get('target') != tg: f.append('quickmark tile %s target %r != %r' % (tid, tiles.get(tid, {}).get('target'), tg))
        if 'configs-profile' not in (tiles.get('configs-account', {}).get('aliases') or []): f.append('Profile is not an alias of the Account tile')
        if pages.get('app-about', {}).get('label') != 'About': f.append('About page lost')
        for t in ('configs-launcher', 'configs-ng-firewall', 'configs-store', 'configs-account', 'c3'):
            if t not in tiles: f.append('tile %s is gone' % t)
    elif n == 'S6':
        row = grp(bj, 'Setup C3')[0]['tiles']
        for t in walk(row):
            if re.search('topolog', t.get('label', '') + t.get('target', '') + t.get('id', ''), re.I): f.append('Setup C3 still says Topology: %s' % t.get('id'))
        agi = [s for s in c3['ui']['sections'] if s['id'] == 'agi'][0]; names = {p['id']: p['label'] for p in agi['pages']}
        here = {g['label']: g['pages'] for g in agi['groups']}
        for group, old in OLD_AGI.items():
            lost = [lab_ for lab_, i in old if names.get(i) != lab_ or i not in here.get(group, [])]
            if lost: f.append('Cloud C3 > AGI > %s lost %r' % (group, lost))
        tile_ = {t.get('id'): t for t in row}
        at = tile_.get('setup-c3-agi', {})
        if 'tiles' in at: f.append('Cloud - AGI opens a popup again')
        if at.get('target') != 'extapp:cloud-c3#page:agi/agi_ml_router': f.append('Cloud - AGI target %r' % at.get('target'))
        keep = {'c3': 'home', 'setup-c3-infra': 'infra/providers', 'setup-c3-network': 'network/net_health/vpn_health', 'setup-c3-projects': 'projects/prj-home',
                'setup-c3-stores': 'stores/stores_commits', 'setup-c3-obsv': 'ops/alerts'}
        for i, pg in keep.items():
            if tile_.get(i, {}).get('target') != 'extapp:cloud-c3#page:' + pg: f.append('%s target %r' % (i, tile_.get(i, {}).get('target')))
        if 'if (child.children.isEmpty()) click(child.target) else folder = child' not in code['grid']: f.append('a folder inside a folder does not open')
    elif n == 'S7':
        said = [t['label'] for g in grp(bj, 'Setup Device') for t in g['tiles']] + [p.get('label', '') for p in sec(bj, 'config')['pages'] if p.get('parent') == 'Device']
        if [x for x in said if re.search(r'\bAccount\b', x)]: f.append('Setup > Device still says Account: %r' % said)
        p = pages.get('profile', {})
        if p.get('label') != 'Profile' or (p.get('tabs') or [''])[0] != 'profile-credentials': f.append('the Profile entry does not open on the Profile tab: %r %r' % (p.get('label'), p.get('tabs')))
        if 'AccountPageModel.PAGE_PROFILE -> AppProfileView(' not in code['profile']: f.append('the Profile tab does not draw the shared sheet')
        if '<string name="app_top_bar_account">Profile</string>' not in code['strings'] or 'account = "Profile"' not in code['wasm']: f.append('the top bar entry is not labelled Profile')
    elif n == 'S8':
        opens = [p.get('action', '') for p in sec(bj, 'config')['pages']] + [t.get('target', '') for title in ('Setup Device', 'Setup C3') for t in walk(grp(bj, title)[0]['tiles'])]
        opens = [o for o in opens if o.split('#')[0] == 'extapp:cloud-c3' and not o.startswith('extapp:cloud-c3#page:') or o == 'extapp:cloud-c3#page:home']
        if len(opens) != 2 or set(opens) != {'extapp:cloud-c3#page:home'}: f.append('Setup entries opening Cloud C3: %r' % opens)
    elif n == 'S9':
        labs = [t.get('target') for t in sec(bj, 'cloud')['tiles_labs'] if t.get('id') == 'c3']
        node = [x.get('target') for x in bj['onehand']['circular_menu']['nodes'] if x.get('label') == 'C3']
        if labs + node != ['extapp:cloud-c3#page:home'] * 2: f.append('Labs / one-hand C3 open %r' % (labs + node))
    elif n == 'S5':
        for kind in ('buds', 'watch', 'ring', 'others'):
            if kind not in pages or pages[kind].get('hidden'): f.append('page %s missing or hidden' % kind)
            if 'pageId == "%s"' % kind not in PAGES_KT or 'BtDevices.Kind.%s' % kind.upper() not in PAGES_KT: f.append('%s is not routed to BtDevicesFragment' % kind)
            # Others has no quickmark tile (the owner row ends at Ring): it is the Fleet page of Configs
            if kind != 'others' and not any(t.get('target') == 'page:config/' + kind for g in grp(bj, 'Setup Device') for t in g['tiles']): f.append('no Setup Device tile opens %s' % kind)
        if 'bt_connect' not in bj['perms']['needs']: f.append('perms.needs lacks bt_connect (BLUETOOTH_CONNECT)')
    return f

fails = 0
for n, t in (('S1', 'Setup Device and Setup C3 read in the owner order'), ('S2', 'every Setup C3 target names a declared Cloud C3 page'),
             ('S3', 'DEVICE and CLOUD parents over Apps, Launcher, Network, Dev | Fleet, C3'), ('S4', 'every entry of the previous Setup is still reachable'),
             ('S5', 'Buds, Watch, Ring and Others are routed device pages with the Bluetooth permission'),
             ('S6', 'Cloud - AGI is one tap into Cloud C3 > AGI, which keeps every old destination; no Topology, every other entry kept'),
             ('S7', 'no Account label in Setup > Device or the top bar; Profile is the shared sheet'),
             ('S8', 'Cloud C3 and Cloudy C3 open Cloud C3 on Home'),
             ('S9', 'the Labs and one-hand C3 entries open Cloud C3 on Home')):
    r = check(n, bj0); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r)))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, s, fn, code=CODE, c3=None):
    global fails
    bj = copy.deepcopy(bj0); fn(bj)
    red = bool(check(s, bj, code, c3 or c3bj)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, s)); fails += not red
tile = lambda bj, i: [t for g in sec(bj, 'cloud')['tile_groups'] for t in g['tiles'] if t['id'] == i][0]
page = lambda bj, i: [p for p in sec(bj, 'config')['pages'] if p['id'] == i][0]
def swap(bj):
    g = grp(bj, 'Setup Device')[0]['tiles']; g[0], g[1] = g[1], g[0]
mut('Store and Account swap places', 'S1', swap)
mut('the Dev tile is dropped', 'S1', lambda b: grp(b, 'Setup Device')[0]['tiles'].remove(tile(b, 'configs-dev')))
mut('a deep link names a page Cloud C3 does not declare', 'S2', lambda b: tile(b, 'setup-c3-stores').__setitem__('target', 'extapp:cloud-c3#page:stores/stores_nope'))
mut('a deep link is a plain page: target', 'S2', lambda b: tile(b, 'setup-c3-infra').__setitem__('target', 'page:config/infra'))
mut('Watchdog leaves Dev', 'S3', lambda b: page(b, 'c3-watchdog').__setitem__('group', 'Fleet'))
mut('the CLOUD parent is lost', 'S3', lambda b: page(b, 'kde').pop('parent'))
mut('Peer Control is dropped', 'S4', lambda b: sec(b, 'config')['pages'].remove(page(b, 'kde')))
mut('the Profile alias is dropped', 'S4', lambda b: tile(b, 'configs-account').__setitem__('aliases', []))
mut('About goes hidden', 'S4', lambda b: page(b, 'app-about').__setitem__('hidden', True))
mut('the Ring page is hidden', 'S5', lambda b: page(b, 'ring').__setitem__('hidden', True))
mut('the Bluetooth permission need is dropped', 'S5', lambda b: b['perms']['needs'].remove('bt_connect'))
mut('a Topology entry returns', 'S6', lambda b: tile(b, 'setup-c3-infra').__setitem__('label', 'Cloud - Topology'))
mut('Cloud C3 opens where it was left', 'S6', lambda b: grp(b, 'Setup C3')[0]['tiles'][0].__setitem__('target', 'extapp:cloud-c3'))
mut('Cloud - Obsv is dropped', 'S6', lambda b: grp(b, 'Setup C3')[0]['tiles'].remove([t for t in grp(b, 'Setup C3')[0]['tiles'] if t.get('id') == 'setup-c3-obsv'][0]))
mut('the popup returns', 'S6', lambda b: tile(b, 'setup-c3-agi').__setitem__('tiles', [{'id': 'x', 'label': 'Models', 'tiles': []}]))
mut('Cloud - AGI opens Cloud C3 elsewhere', 'S6', lambda b: tile(b, 'setup-c3-agi').__setitem__('target', 'extapp:cloud-c3#page:home'))
def c3_mut(name, fn):
    c3 = copy.deepcopy(c3bj); fn([x for x in c3['ui']['sections'] if x['id'] == 'agi'][0])
    mut(name, 'S6', lambda b: None, c3=c3)
c3_mut('Cloud C3 drops an AGI group', lambda a: a['groups'].pop())
c3_mut('Cloud C3 drops an AGI page from its group', lambda a: a['groups'][0]['pages'].pop())
c3_mut('Cloud C3 renames an AGI page', lambda a: a['pages'][0].__setitem__('label', 'Router'))
mut('nested folders stop opening', 'S6', lambda b: None, dict(CODE, grid=CODE['grid'].replace('else folder = child', '')))
mut('the entry says Account', 'S7', lambda b: page(b, 'profile').__setitem__('label', 'Account'))
mut('the tile says Account', 'S7', lambda b: tile(b, 'configs-account').__setitem__('label', 'Account'))
mut('Profile is no longer the shared sheet', 'S7', lambda b: None, dict(CODE, profile=CODE['profile'].replace('AppProfileView(', 'Text(')))
mut('the top bar says Account', 'S7', lambda b: None, dict(CODE, strings=CODE['strings'].replace('>Profile</string>', '>Account</string>')))
mut('the web top bar says Account', 'S7', lambda b: None, dict(CODE, wasm=CODE['wasm'].replace('account = "Profile"', 'account = "Account"')))
mut('Cloudy C3 resumes the page left open', 'S8', lambda b: page(b, 'c3').__setitem__('action', 'extapp:cloud-c3'))
mut('Cloud C3 resumes the page left open', 'S8', lambda b: tile(b, 'c3').__setitem__('target', 'extapp:cloud-c3'))
mut('the Labs tile resumes the page left open', 'S9', lambda b: [t for t in sec(b, 'cloud')['tiles_labs'] if t['id'] == 'c3'][0].__setitem__('target', 'extapp:cloud-c3'))
print('\n== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
