#!/usr/bin/env bash
# Tester (#2159): Cloud Account is a page of the SuperApp (Setup > Apps > Account), proven against the old app, static (no device, no build).
#   A  parity: every section and page of z_archive/ac_cloud-account/build.json::ui.sections has a declared home in this app (Connect and Sync are the two
#      declared pages of the Account page, read over IPC from Cloud Me; Configs General | Perms | About are this app's own Configs pages);
#      an old page nobody mapped is red, a mapped home that is not declared here is red.
#   B  field parity: the old app's two links to Cloud Me (ConnectLinkRow.kt: package, activity, extra, target, caption, missing line) are
#      kept word for word by AccountPageModel / AccountIpc / AccountPageData.
#   C  nav shape: `profile` declares exactly tabs [profile-connect, profile-sync, profile-credentials] (the shared strip draws them); the tab pages are declared
#      hidden pages of the same group with the labels Connect, Sync and Profile, all are routed to AccountPageFragment, the third (#2140) draws the shared
#      libs:bottomnav AppProfileView embedded and no credential Profile of its own, and the fragment draws no
#      tab row, segmented row or chip row of its own.
#   D  Setup > Apps entry: the Account tile (profile, group Apps) opens the page (no extapp: action, tabs instead), the Configs > Profile tile
#      redirects to it, and the Cloud > Apps Configs row tiles Account and Profile target page:config/profile; no tile launches the APK.
#   E  IPC contract: the four routes are the contract's names, the Sync request vocabulary is the contract's, and an error reads {error, reason}.
# Each rule is then mutated and must turn red.   bash aa_cloud-superapp/test/test-account-page-parity.sh
set -u
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
command -v python3 >/dev/null || { echo "FATAL: python3 missing"; exit 2; }
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys, copy
root = sys.argv[1]
rd = lambda p: open(root + '/' + p, encoding='utf-8').read()
SA = 'aa_cloud-superapp/'
PKG = SA + 'app/src/main/java/com/diegonmarcos/superapp/accountpage/'
OLD_BJ = json.loads(rd('z_archive/ac_cloud-account/build.json'))
OLD_LINK = rd('z_archive/ac_cloud-account/app/src/main/java/com/diegonmarcos/cloudaccount/ConnectLinkRow.kt')
BJ = json.loads(rd(SA + 'build.json'))
SRC = {k: rd(PKG + k + '.kt') for k in ('AccountPageModel', 'AccountIpc', 'AccountPageData', 'AccountPageFragment')}
SRC['SectionPages'] = rd(SA + 'app/src/main/java/com/diegonmarcos/superapp/launcher/SectionPages.kt')

# where each page of the old app lives now: (kind, id). tab = a declared page of the Account strip; page = a page of this app's own Configs.
HOME = {
    ('connect', 'cloud-me'): ('tab', 'profile-connect'),
    ('sync', 'cloud-me-sync'): ('tab', 'profile-sync'),
    ('configs', 'general'): ('page', 'launcher-hub'),
    ('configs', 'perms'): ('page', 'perms'),
    ('configs', 'about'): ('page', 'app-about'),
}
LINKS = (('Connect', 'connect'), ('Sync', 'sync'))   # (label in the old decl, section)

def cfg(bj): return next(s for s in bj['ui']['sections'] if s['id'] == 'config')
def pages(bj): return {p['id']: p for p in cfg(bj)['pages']}

def old_link(name):
    """The Kotlin string literals of the old ConnectLink decl (decl / syncDecl)."""
    m = re.search(r'val %s: JSONObject\? by lazy \{\s*JSONObject\(\)(.*?)\n    \}' % name, OLD_LINK, re.S)
    body = m.group(1)
    return dict(re.findall(r'\.put\("(\w+)", "([^"]*)"\)', body))

def const(src, name):
    m = re.search(r'const val %s = "([^"]*)"' % name, src)
    return m.group(1) if m else None

def check(rule, bj, src):
    f = []; pg = pages(bj)
    if rule == 'A':
        for s in OLD_BJ['ui']['sections']:
            for p in s['pages']:
                home = HOME.get((s['id'], p['id']))
                if home is None: f.append('old page %s/%s has no declared home' % (s['id'], p['id'])); continue
                kind, hid = home
                if hid not in pg: f.append('old page %s/%s: home %s is not declared here' % (s['id'], p['id'], hid))
                elif kind == 'tab' and hid not in (pg.get('profile', {}).get('tabs') or []): f.append('%s is not a tab of profile' % hid)
        if OLD_BJ['ui'].get('bottom_nav') != ['connect', 'sync']: f.append('the old bottom nav is no longer Connect | Sync: re-map the pages')
    if rule == 'B':
        m, d, dp = src['AccountPageModel'], src['AccountIpc'], src['AccountPageData']
        for old_name, key, cap, tgt in (('decl', 'connect', 'CONNECT_CAPTION', 'CONNECT_TARGET'), ('syncDecl', 'sync', 'SYNC_CAPTION', 'SYNC_TARGET')):
            o = old_link(old_name)
            if const(m, cap) != o.get('caption'): f.append('%s caption %r != old %r' % (key, const(m, cap), o.get('caption')))
            if const(m, tgt) != o.get('target'): f.append('%s target %r != old %r' % (key, const(m, tgt), o.get('target')))
            if const(m, 'MISSING') != o.get('missing'): f.append('missing line %r != old %r' % (const(m, 'MISSING'), o.get('missing')))
            if const(d, 'CLOUD_ME_PKG') != o.get('package'): f.append('Cloud Me package %r != old %r' % (const(d, 'CLOUD_ME_PKG'), o.get('package')))
            if const(m, 'CLOUD_ME_ACTIVITY') != o.get('activity'): f.append('activity %r != old %r' % (const(m, 'CLOUD_ME_ACTIVITY'), o.get('activity')))
            if const(m, 'CLOUD_ME_EXTRA') != o.get('extra'): f.append('extra %r != old %r' % (const(m, 'CLOUD_ME_EXTRA'), o.get('extra')))
        if 'Intent.ACTION_MAIN' not in dp or 'CATEGORY_LAUNCHER' not in dp or 'FLAG_ACTIVITY_SINGLE_TOP' not in dp: f.append('the link intent is not the old one (MAIN, LAUNCHER, SINGLE_TOP)')
        if 'Install Cloud Me' not in src['AccountPageFragment']: f.append('no install action when Cloud Me is absent')
    if rule == 'C':
        p = pg.get('profile')
        if not p or p.get('tabs') != ['profile-connect', 'profile-sync', 'profile-credentials']: f.append('profile tabs = %r' % (p or {}).get('tabs'))
        for pid, label in (('profile-connect', 'Connect'), ('profile-sync', 'Sync'), ('profile-credentials', 'Profile')):
            q = pg.get(pid)
            if not q: f.append('%s not declared' % pid); continue
            if q.get('label') != label: f.append('%s label %r' % (pid, q.get('label')))
            if not q.get('hidden') or q.get('group') != (p or {}).get('group') or q.get('tabs') or q.get('action'): f.append('%s is not a plain hidden page of the Account group' % pid)
            if 'pageId == "%s"' % pid not in src['SectionPages'] or 'AccountPageFragment.newInstance(pageId)' not in src['SectionPages']: f.append('%s is not routed to AccountPageFragment' % pid)
        for bad in ('TabRow', 'ScrollableTabRow', 'KitSegmented', 'KitChip', 'FilterChip', 'PageTabs', 'NavBarTop', 'SegmentedButton'):
            if re.search(r'\b%s\b' % bad, src['AccountPageFragment']): f.append('the fragment draws its own %s' % bad)
        if src['AccountPageModel'].count('const val PAGE_') != 3: f.append('the page model declares other than three pages')
        if 'AccountPageModel.PAGE_PROFILE -> AppProfileView(' not in src['AccountPageFragment'] or 'embedded = true' not in src['AccountPageFragment']: f.append('the Profile tab does not draw the shared AppProfileView embedded')
        if 'import com.diegonmarcos.superapp.bottomnav.AppProfileView' not in src['AccountPageFragment']: f.append('the Profile tab does not use libs:bottomnav AppProfileView')
        if re.search(r'AppProfileContract|AccountClient\.appProfile|CredCard', src['AccountPageFragment']): f.append('the fragment draws a credential Profile of its own beside the shared one')
    if rule == 'D':
        p = pg.get('profile', {})
        if p.get('group') != 'Apps' or p.get('hidden') or p.get('label') != 'Account': f.append('the Account tile is not a visible Account tile of Setup > Apps')
        if p.get('action'): f.append('the Account tile still launches %r' % p.get('action'))
        pa = pg.get('profile-app', {})
        if pa.get('redirect') != 'config/profile' or pa.get('action'): f.append('Configs > Profile does not redirect to the Account page')
        row = {}
        for s in bj['ui']['sections']:
            for g in s.get('tile_groups', []):
                for t in g.get('tiles', []):
                    # #2209 MOVE: the Profile tile is an alias of the Account tile (Setup Device row), so a tile answers to its id or an alias
                    for k in [t.get('id')] + list(t.get('aliases') or []):
                        if k in ('configs-account', 'configs-profile'): row[k] = t.get('target')
        for tid in ('configs-account', 'configs-profile'):
            if row.get(tid) != 'page:config/profile': f.append('%s targets %r' % (tid, row.get(tid)))
        for s in bj['ui']['sections']:
            for g in s.get('tile_groups', []):
                for t in g.get('tiles', []):
                    if t.get('target') == 'extapp:cloud-account': f.append('tile %s still launches the APK' % t.get('id'))
        for q in cfg(bj)['pages']:
            if q.get('action') == 'extapp:cloud-account': f.append('page %s still launches the APK' % q['id'])
    if rule == 'E':
        d = src['AccountIpc']
        for name, val in (('CONNECT_STATE', 'profile/connect.state'), ('CONNECT_RUN', 'profile/connect.run'), ('SYNC_STATE', 'profile/sync.state'), ('SYNC_RUN', 'profile/sync.run')):
            if const(d, name) != val: f.append('%s = %r, contract says %r' % (name, const(d, name), val))
        for lst, vals in (('SYNC_SCOPES', ['all', 'app']), ('SYNC_KINDS', ['secrets', 'configs', 'both']), ('SYNC_MODES', ['sync', 'dryRun', 'push', 'pull'])):
            m = re.search(r'val %s = listOf\(([^)]*)\)' % lst, d)
            if not m or re.findall(r'"(\w+)"', m.group(1)) != vals: f.append('%s is not %r' % (lst, vals))
        if 'o.has("error")' not in d or 'o.optString("reason")' not in d: f.append('an {error, reason} answer is not read')
    return f

def mut_bj(fn):
    def go(bj, src):
        b = copy.deepcopy(bj); fn(b); return b, src
    return go
def mut_src(key, a, b):
    def go(bj, src):
        s = dict(src)
        if a not in s[key]: raise SystemExit('mutation did not apply: %s %r' % (key, a))
        s[key] = s[key].replace(a, b, 1); return bj, s
    return go
def prof(b): return pages(b)['profile']

failed = 0
def say(ok, msg):
    global failed
    print(('  PASS: ' if ok else '  FAIL: ') + msg); failed += 0 if ok else 1

for rule, title in (('A', 'every old page has a declared home here'), ('B', 'the old links to Cloud Me are kept word for word'),
                    ('C', 'nav shape: Connect | Sync | Profile declared under profile, no in-page tab row, Profile is the shared view'), ('D', 'Setup > Apps entry opens the page, no tile launches the APK'),
                    ('E', 'the IPC contract names')):
    f = check(rule, BJ, SRC); say(not f, '%s %s%s' % (rule, title, '' if not f else ' -> ' + '; '.join(f)))

MUT = [
    ('A', 'an old page loses its home', mut_bj(lambda b: cfg(b)['pages'].__setitem__(slice(None), [p for p in cfg(b)['pages'] if p['id'] != 'perms']))),
    ('A', 'Sync tab dropped from profile', mut_bj(lambda b: prof(b).__setitem__('tabs', ['profile-connect']))),
    ('B', 'link caption changed', mut_src('AccountPageModel', 'Open Cloud Me > Profile > Sync', 'Open Sync')),
    ('B', 'missing-line changed', mut_src('AccountPageModel', 'Cloud Me is not installed"', 'No Cloud Me"')),
    ('B', 'link extra changed', mut_src('AccountPageModel', 'shortcut_action', 'action')),
    ('B', 'install action dropped', mut_src('AccountPageFragment', 'Install Cloud Me', 'Get it')),
    ('C', 'tab order swapped', mut_bj(lambda b: prof(b).__setitem__('tabs', ['profile-sync', 'profile-connect']))),
    ('C', 'the Profile tab dropped', mut_bj(lambda b: prof(b).__setitem__('tabs', ['profile-connect', 'profile-sync']))),
    ('C', 'the Profile tab is renamed', mut_bj(lambda b: pages(b)['profile-credentials'].__setitem__('label', 'Credentials'))),
    ('C', 'the Profile route is lost', mut_src('SectionPages', 'pageId == "profile-credentials"', 'pageId == "profile-credentialsx"')),
    ('C', 'the Profile tab no longer draws the shared view', mut_src('AccountPageFragment', 'AccountPageModel.PAGE_PROFILE -> AppProfileView(', 'AccountPageModel.PAGE_PROFILE -> Text(')),
    ('C', 'the Profile tab is not embedded', mut_src('AccountPageFragment', 'embedded = true', 'embedded = false')),
    ('C', 'the fragment grows a credential Profile of its own', mut_src('AccountPageFragment', 'GroupTitle("Cloud Me")', 'AccountClient.appProfile(ctx); GroupTitle("Cloud Me")')),
    ('C', 'a tab page becomes visible', mut_bj(lambda b: pages(b)['profile-sync'].pop('hidden'))),
    ('C', 'the sync route is lost', mut_src('SectionPages', 'pageId == "profile-sync"', 'pageId == "profile-syncx"')),
    ('C', 'the fragment draws a tab row', mut_src('AccountPageFragment', 'GroupTitle("Cloud Me")', 'TabRow(); GroupTitle("Cloud Me")')),
    ('D', 'the Account tile launches the APK again', mut_bj(lambda b: prof(b).__setitem__('action', 'extapp:cloud-account'))),
    ('D', 'Configs > Profile launches the APK again', mut_bj(lambda b: pages(b)['profile-app'].__setitem__('action', 'extapp:cloud-account'))),
    ('D', 'a Configs row tile launches the APK again', mut_bj(lambda b: [t.__setitem__('target', 'extapp:cloud-account') for s in b['ui']['sections'] for g in s.get('tile_groups', []) for t in g.get('tiles', []) if t.get('id') == 'configs-account'])),
    ('E', 'a route renamed', mut_src('AccountIpc', '"profile/sync.run"', '"profile/sync.go"')),
    ('E', 'a sync mode renamed', mut_src('AccountIpc', '"dryRun"', '"dry-run"')),
    ('E', 'the error answer is not read', mut_src('AccountIpc', 'o.optString("reason")', 'o.optString("why")')),
]
for rule, name, fn in MUT:
    bj, src = fn(BJ, SRC)
    f = check(rule, bj, src)
    say(bool(f), 'mutation %s: %s -> %s' % (rule, name, 'RED' if f else 'NOT CAUGHT'))
print('\n== RESULT: %d failed ==' % failed)
sys.exit(1 if failed else 0)
PY
