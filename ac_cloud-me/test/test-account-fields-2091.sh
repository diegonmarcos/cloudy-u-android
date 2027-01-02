#!/usr/bin/env bash
# Tester (#2091 step 4, NEVER SIMPLIFY): Cloud Account was reduced to a link to Cloud Me > Profile > Connect (and > Sync, owner correction) plus About; no data field is lost.
# The pre-reduction tree and the composable each page mounted are pinned in test/data/account-ui-before-step4-2091.json. Every check below compares that
# previous version with what Cloud Me (and what Cloud Account kept) holds now:
#   F1 pages     every one of the 43 leaf pages has a parity row and a Cloud Me page that is declared, and every strip / container page is covered by a leaf
#   F2 labels    every page's label is still shown: in the Cloud Me page (page / tab label); the one declared rename is listed in RENAMES
#   F3 mounts    every composable Cloud Account's MainActivity mounted is mounted by Cloud Me (the same page of libs:account / account-ui, so every field it drew)
#   F4 rows      the Peer Control sample rows of Account's declaration are the rows of Cloud Me's page, field for field
#   F5 decl      every key of ui (account, fleet_alert, connect_link, configs_ui) and every top-level key of Cloud Account's build.json is still there with the same value;
#                ui.account (forges, vault, runbook, connect, perms, device aliases) equals Cloud Me's; the link target and caption moved from Configs > Profile to Profile (the one path change)
#   F6 nav       Cloud Account's bottom nav is exactly [Connect, Sync], both links to Cloud Me > Profile (Connect, Sync; targets are Cloud Me pages, Kotlin copy equal); its Configs (General,
#                Perms, About, every label and icon) is off the bar and reachable from the top bar (onConfigs) and the title dropdown
# Each check is then mutated (planted defect: a page, a label, a composable, a row, a key removed) and must turn red. Static, python3 only.
set -u
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys, copy, os
root = sys.argv[1]; ME = root + '/ac_cloud-me/'
def js(p): return json.load(open(p, encoding='utf-8'))
def rd(p): return open(p, encoding='utf-8').read()
SRC = ME + 'app/src/main/java/com/diegonmarcos/cloudme/'
T = {'fx': js(ME + 'test/data/account-ui-before-step4-2091.json'), 'bj': js(ME + 'build.json'), 'acct': js(root + '/z_archive/ac_cloud-account/build.json'),
     'main': rd(root + '/z_archive/ac_cloud-account/app/src/main/java/com/diegonmarcos/cloudaccount/MainActivity.kt'), 'row': rd(root + '/z_archive/ac_cloud-account/app/src/main/java/com/diegonmarcos/cloudaccount/ConnectLinkRow.kt'),
     'src': ''.join(rd(SRC + f) for f in sorted(os.listdir(SRC)) if f.endswith('.kt')), 'files': {}}
for dp, _, fs in os.walk(ME + 'data/ui'):
    for f in fs:
        if f.endswith('.json'): T['files'][os.path.relpath(dp + '/' + f, ME)] = js(dp + '/' + f)
# labels Cloud Me words differently (same page, same fields; the new name says where it sits among Cloud Me's pages, e.g. Cloud Me's Sign-in > Providers is another page)
RENAMES = {'vault/cards': 'Pay Cards', 'connect/connections': 'Connections', 'vault/ids': 'Account IDs', 'vault/providers': 'Provider keys', 'connect/hub': 'Providers'}

def walk(ps, sec, path=()):
    for p in ps:
        yield sec, p, path
        yield from walk(p.get('pages', []), sec, path + (p['id'],))
def idx(bj):
    o = {}
    def w(n, sec, folder):
        for p in n.get('pages', []):
            o[(sec, p['id'])] = (folder + '/' + p['id'] + '.json', p)
            if p.get('pages'): w(p, sec, folder + '/' + p['id'])
        for d in n.get('details', []): o[(sec, d['id'])] = ('data/ui/' + sec + '/' + d['file'] + '.json', d)   # #2153 detail views
    for s in bj['ui']['sections']: w(s, s['id'], 'data/ui/' + s['id'])
    return o
def texts(o):
    """every label / title / text string a page declares (ids and keys excluded), lower-cased"""
    if isinstance(o, dict): return [v.lower() for k, v in o.items() if k in ('label', 'title', 'text', 'name', 'caption') and isinstance(v, str)] + [x for v in o.values() for x in texts(v)]
    if isinstance(o, list): return [x for v in o for x in texts(v)]
    return []
def strip_meta(o):
    if isinstance(o, dict): return {k: strip_meta(v) for k, v in o.items() if not k.startswith('_')}
    if isinstance(o, list): return [strip_meta(v) for v in o]
    return o

def norm(o):
    # the one path change of #2091 (owner correction): Configs > Profile > X became Profile > X, page:declarative/connect* became page:me-profile/connect*
    if isinstance(o, dict): return {k: norm(v) for k, v in o.items()}
    if isinstance(o, list): return [norm(v) for v in o]
    if isinstance(o, str): return o.replace('Configs > Profile > ', 'Profile > ').replace('page:declarative/connect', 'page:me-profile/connect')
    return o

def no_added(k, o):
    # keys added AFTER the before-step4 snapshot by a later ticket (listed on purpose: any other change still fails): #2080 ui.account.vault.sources
    import copy as _c
    o = _c.deepcopy(o)
    if k == 'account' and isinstance(o, dict) and isinstance(o.get('vault'), dict): o['vault'].pop('sources', None)
    return o
def check(n, T):
    f = []; fx = T['fx']; bj = T['bj']; par = {k: v for k, v in bj['ui']['account_parity'].items() if not k.startswith('_')}; ix = idx(bj)
    nodes = [(s['id'], p, path) for s in fx['ui']['sections'] for (_, p, path) in walk(s['pages'], s['id'])]
    leaves = [(sec, p) for sec, p, _ in nodes if not p.get('pages')]
    if n == 'F1':
        if len(leaves) != 43: f.append('the fixture has %d leaf pages, not 43' % len(leaves))
        for sec, p in leaves:
            k = sec + '/' + p['id']; r = par.get(k)
            if not r: f.append('%s has no parity row' % k); continue
            if r['mode'] == 'account_about': continue
            a, b = r['me'].split('/')
            if (a, b) not in ix: f.append('%s -> %s is not a Cloud Me page' % (k, r['me']))
    elif n == 'F2':
        for sec, p in leaves:
            k = sec + '/' + p['id']; r = par.get(k) or {}
            if r.get('mode') == 'account_about': continue
            lab = RENAMES.get(k, p['label'])
            if r.get('tab'):
                if 'AccountTab("%s", "%s")' % (r['tab'], lab) not in T['src']: f.append('%s: tab %s "%s" is not shown by Cloud Me' % (k, r['tab'], lab))
            else:
                e = ix.get(tuple(r.get('me', '/').split('/')))
                shown = set(texts(e[1]) + texts(T['files'].get(e[0], []))) if e else set()
                if lab.lower() not in shown: f.append('%s: label "%s" is not on Cloud Me page %s' % (k, lab, r.get('me')))
    elif n == 'F3':
        for k, (old, new) in fx['mounts'].items():
            if not re.search(r'\b%s\b' % re.escape(new), T['src']): f.append('%s: Cloud Account mounted %s, Cloud Me mounts no %s' % (k, old, new))
        if set(fx['mounts']) != {s + '/' + p['id'] for s, p in leaves}: f.append('mounts do not list exactly the 43 leaves')
    elif n == 'F4':
        pc = next(p for s, p in leaves if p['id'] == 'peer-control')['sample']['rows']
        e = ix.get(('declarative', 'devices-peer-control')); fl = T['files'].get(e[0]) if e else None
        rows = [r for x in (fl or []) for r in x.get('rows', [])] + e[1].get('rows', []) if e else []
        got = [(r.get('title'), r.get('caption'), r.get('state')) for r in rows]
        if got != [(r['title'], r['caption'], r['state']) for r in pc]: f.append('Peer Control rows differ: %s' % got)
    elif n == 'F5':
        ui = T['acct']['ui']
        for k, v in fx['ui'].items():
            if k in ('sections', 'bottom_nav', 'default_section') or k.startswith('_'): continue
            if k not in ui: f.append('ui.%s was removed' % k)
            elif norm(no_added(k, strip_meta(ui[k]))) != norm(strip_meta(v)): f.append('ui.%s changed' % k)
        for k in fx['top_level_keys']:
            if k not in T['acct']: f.append('build.json key %s was removed from Cloud Account' % k)
        if no_added('account', strip_meta(bj['ui'].get('account'))) != strip_meta(fx['ui']['account']): f.append('Cloud Me ui.account differs from what Cloud Account declared')
        if strip_meta(bj['ui'].get('account')) != strip_meta(ui.get('account')): f.append('Cloud Me ui.account differs from Cloud Account\'s current ui.account')
    elif n == 'F6':
        ui = T['acct']['ui']; secs = {s['id']: s for s in ui['sections']}
        if ui.get('bottom_nav') != ['connect', 'sync']: f.append('Cloud Account bottom nav is %s, not [connect, sync]' % ui.get('bottom_nav'))
        if [secs.get(i, {}).get('label') for i in ('connect', 'sync')] != ['Connect', 'Sync']: f.append('the bar labels are not Connect, Sync')
        if 'configs' in ui.get('bottom_nav', []): f.append('Configs is still on the bottom nav')
        cfg = [(p['id'], p['label'], p['icon']) for p in secs.get('configs', {}).get('pages', [])]
        if cfg != [('general', 'General', 'settings'), ('perms', 'Perms', 'security'), ('about', 'About', 'info')]: f.append('Configs pages (General, Perms, About with labels and icons) are %s' % cfg)
        for k, tgt in (('connect_link', 'page:me-profile/connect'), ('sync_link', 'page:me-profile/sync')):
            c = ui.get(k, {}); pg = tgt.split('/')[1]
            if c.get('target') != tgt: f.append('ui.%s target is %s, want %s' % (k, c.get('target'), tgt))
            if pg not in {p['id'] for s in T['bj']['ui']['sections'] if s['id'] == 'me-profile' for p in s['pages']}: f.append('Cloud Me Profile has no %s page' % pg)
            if tgt not in T['row']: f.append('ConnectLinkRow.kt does not hold %s' % tgt)
        m = T['main']
        for need in ('onConfigs = { selected = "configs"', 'FleetConfigsPageBody(', 'sections = NAV.sections', 'ConnectLink.open(this@MainActivity, it.id)', '"sync" -> ConnectLinkPage()'):
            if need not in m: f.append('MainActivity lost %r (Configs on the top bar, the Sync link)' % need)
    return f

TITLES = {'F1': 'all 43 pages of the previous Account have a parity row and a Cloud Me page', 'F2': 'every page and tab label is still shown in Cloud Me', 'F3': 'every composable Account mounted is mounted by Cloud Me',
          'F4': 'Peer Control rows are the previous rows', 'F5': 'every declaration key of Cloud Account is kept and ui.account equals Cloud Me\'s',
          'F6': 'Account bottom nav is Connect, Sync (links to Cloud Me > Profile); General, Perms, About stay, from the top bar'}
fails = 0
for n, t in TITLES.items():
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r[:6])))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
par = lambda t: t['bj']['ui']['account_parity']
mut('a page of the previous Account has no row', 'F1', lambda t: par(t).pop('vault/tokens'))
mut('a row names a page Cloud Me does not declare', 'F1', lambda t: par(t)['devices/mesh'].__setitem__('me', 'declarative/nope'))
mut('the previous tree has a page less (the fixture is shortened)', 'F1', lambda t: t['fx']['ui']['sections'][0]['pages'].pop(0))
mut('a Cloud Me tab loses its label', 'F2', lambda t: t.__setitem__('src', t['src'].replace('AccountTab("bundle", "Bundle")', 'AccountTab("bundle", "Zip")')))
mut('a Cloud Me page is renamed', 'F2', lambda t: [p.__setitem__('label', 'Zzz') for s in t['bj']['ui']['sections'] if s['id'] == 'secrets' for p in s['pages'] if p['id'] == 'acct-tokens'] and t['files'].pop('data/ui/secrets/acct-tokens.json'))
mut('Cloud Me stops mounting a composable (Grants)', 'F3', lambda t: t.__setitem__('src', re.sub(r'\bGrantsTab\b', 'Nothing', t['src'])))
mut('Cloud Me stops mounting the Drive setup', 'F3', lambda t: t.__setitem__('src', re.sub(r'\bDriveSetupPage\b', 'Nothing', t['src'])))
mut('the mount table loses a leaf', 'F3', lambda t: t['fx']['mounts'].pop('activity/fleetdata'))
mut('a Peer Control row is dropped', 'F4', lambda t: t['fx']['ui']['sections'][3]['pages'][1]['sample']['rows'].append({'title': 'Sample peer D', 'caption': 'x', 'state': 'ok'}))
mut('Account loses ui.account', 'F5', lambda t: t['acct']['ui'].pop('account'))
mut('Account loses the fleet alert declaration', 'F5', lambda t: t['acct']['ui'].pop('fleet_alert'))
mut('Account loses a forge', 'F5', lambda t: t['acct']['ui']['account']['forges'].pop())
mut('Account loses a top-level key', 'F5', lambda t: t['acct'].pop('fleet_endpoints'))
mut('Cloud Me ui.account drifts', 'F5', lambda t: t['bj']['ui']['account']['forges'].pop())
mut('Account bar gains Configs back', 'F6', lambda t: t['acct']['ui']['bottom_nav'].append('configs'))
mut('Account bar loses Sync', 'F6', lambda t: t['acct']['ui']['bottom_nav'].pop())
mut('Account bar is Sync, Connect', 'F6', lambda t: t['acct']['ui']['bottom_nav'].reverse())
mut('Account loses About', 'F6', lambda t: [s['pages'].pop() for s in t['acct']['ui']['sections'] if s['id'] == 'configs'])
mut('Account Perms loses its icon', 'F6', lambda t: [p.__setitem__('icon', '') for s in t['acct']['ui']['sections'] if s['id'] == 'configs' for p in s['pages'] if p['id'] == 'perms'])
mut('the Sync link opens a missing page', 'F6', lambda t: t['acct']['ui']['sync_link'].__setitem__('target', 'page:me-profile/syncx'))
mut('the Connect link still opens Configs > Profile', 'F6', lambda t: t['acct']['ui']['connect_link'].__setitem__('target', 'page:declarative/connect'))
mut('the top bar loses the Configs entry', 'F6', lambda t: t.__setitem__('main', t['main'].replace('onConfigs = { selected = "configs"', 'onConfigs = { selected = "connect"')))
mut('the Configs pages are no longer drawn', 'F6', lambda t: t.__setitem__('main', t['main'].replace('FleetConfigsPageBody(', 'Nothing(')))
mut('the Sync tab is not a link', 'F6', lambda t: t.__setitem__('main', t['main'].replace('ConnectLink.open(this@MainActivity, it.id)', '')))
mut('Cloud Me Profile loses Sync', 'F6', lambda t: [s['pages'].pop() for s in t['bj']['ui']['sections'] if s['id'] == 'me-profile'])
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
