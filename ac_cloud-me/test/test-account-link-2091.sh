#!/usr/bin/env bash
# Tester (#2091 P7): Cloud Account is a link to Cloud Me > Profile > Connect plus its own pages (About stays).
#   L1 declared  ac_cloud-account build.json::ui.connect_link names Cloud Me's package (= the fleet manifest) and a target Cloud Me declares
#   L2 drawn     MainActivity draws ConnectLinkRow above every page and the row reads the declaration (declared in Kotlin, pinned equal to build.json; never baked as BuildConfig base64)
#   L3 about     Account still declares configs/about
# Mutants must turn each red. Static, python3 only.
set -u
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys, copy
root = sys.argv[1]
A = root + '/z_archive/ac_cloud-account/'
def rd(p): return open(p, encoding='utf-8').read()
T = {'acct': json.load(open(A + 'build.json')), 'me': json.load(open(root + '/ac_cloud-me/build.json')),
     'main': rd(A + 'app/src/main/java/com/diegonmarcos/cloudaccount/MainActivity.kt'), 'row': rd(A + 'app/src/main/java/com/diegonmarcos/cloudaccount/ConnectLinkRow.kt'), 'gradle': rd(A + 'app/build.gradle'),
     'fleet': [json.loads(l.rstrip(',\n')) for l in open(root + '/aa_cloud-superapp/data/constellation-fleet.json') if l.startswith('{"id"')]}
def pages(bj):
    o = set()
    def w(n):
        for p in n.get('pages', []): o.add(p['id']); w(p)
    for s in bj['ui']['sections']: w(s)
    return o
def check(n, T):
    f = []; c = T['acct']['ui'].get('connect_link', {})
    if n == 'L1':
        me = [x for x in T['fleet'] if x.get('id') == 'me' and x.get('package')]
        if not me or me[0]['package'] != c.get('package'): f.append('connect_link.package is not Cloud Me\'s fleet package')
        m = re.fullmatch(r'page:me-profile/([\w-]+)', c.get('target', ''))
        if not m or m.group(1) not in pages(T['me']): f.append('target %s is not a Cloud Me Profile page' % c.get('target'))
        s = T['acct']['ui'].get('sync_link', {}); m = re.fullmatch(r'page:me-profile/([\w-]+)', s.get('target', ''))
        if not m or m.group(1) not in pages(T['me']) or s.get('package') != c.get('package') or s.get('extra') != c.get('extra'): f.append('sync_link %s is not a Cloud Me Profile page on the same wire' % s.get('target'))
        if 'syncDecl' not in T['row'] or 'page:me-profile/sync"' not in T['row']: f.append('ConnectLinkRow.kt does not hold the Sync link')
        if c.get('extra') != 'shortcut_action': f.append('extra is not shortcut_action')
    elif n == 'L2':
        if 'ConnectLinkRow(section?.id)' not in T['main']: f.append('MainActivity does not draw the link row')
        if 'UI_CONNECT_LINK_B64' in T['row'] or 'UI_CONNECT_LINK_B64' in T['gradle']: f.append('the declaration is baked as BuildConfig base64 (runtime-data guard)')
        parts = T['row'].split('val syncDecl')
        for decl, nm, part in ((c, 'connect_link', parts[0]), (T['acct']['ui'].get('sync_link', {}), 'sync_link', parts[1] if len(parts) > 1 else '')):
            kt = dict(re.findall(r'\.put\("(\w+)", "([^"]*)"\)', part))
            for k in ('package', 'activity', 'extra', 'target', 'caption', 'missing'):
                if kt.get(k) != decl.get(k): f.append('ConnectLinkRow %s differs from build.json::ui.%s' % (k, nm))
    elif n == 'L3':
        if 'about' not in [p['id'] for s in T['acct']['ui']['sections'] if s['id'] == 'configs' for p in s['pages']]: f.append('Account lost About')
    return f
fails = 0
for n, t in (('L1', 'the link names Cloud Me and a page it declares'), ('L2', 'the row is drawn and read from the declaration'), ('L3', 'Account keeps About')):
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r)))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
mut('wrong package', 'L1', lambda t: t['acct']['ui']['connect_link'].__setitem__('package', 'com.x'))
mut('target to a missing page', 'L1', lambda t: t['acct']['ui']['connect_link'].__setitem__('target', 'page:declarative/nope'))
mut('the Sync link opens a missing page', 'L1', lambda t: t['acct']['ui']['sync_link'].__setitem__('target', 'page:me-profile/nope'))
mut('the Sync link is gone', 'L1', lambda t: t['acct']['ui'].pop('sync_link'))
mut('row not drawn', 'L2', lambda t: t.__setitem__('main', t['main'].replace('ConnectLinkRow(section?.id)', '')))
mut('baked as base64 again', 'L2', lambda t: t.__setitem__('gradle', t['gradle'] + ' UI_CONNECT_LINK_B64'))
mut('the Kotlin target drifts', 'L2', lambda t: t.__setitem__('row', t['row'].replace('me-profile/connect"', 'me-profile/connectx"')))
mut('About removed', 'L3', lambda t: [s['pages'].pop() for s in t['acct']['ui']['sections'] if s['id'] == 'configs'])
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
