#!/usr/bin/env bash
# Tester (#2091 step 4 follow-up): Cloud Account's OPEN intent forwards EVERY old section/page id to the Cloud Me page that took it over.
#   F1 every id   each section, container and leaf page of the pre-reduction tree (test/data/account-ui-before-step4-2091.json), and every id HubNav.LEGACY
#                 maps (all earlier layouts), resolves to a SignInContract.OWNER_FORWARD row, except Account's own Configs (General | Perms | About)
#   F2 target     the forward row of a leaf is exactly its ui.account_parity `me` page; a container or section id lands on its first leaf's page; every target
#                 page exists in Cloud Me (declared, any depth)
#   F3 wired      MainActivity forwards through SignInOwner.forward, keeps Account's own Configs and an unknown id (no layout ever had it) on its link page;
#                 SignInOwner.forward asks the sign-in targets first, the forward table second
# Each check is mutated (planted defect) and must turn red. Static, python3 only.
set -u
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys, copy
root = sys.argv[1]
def rd(p): return open(root + '/' + p, encoding='utf-8').read()
L = 'ab_cloud-libs-shared/libs/'
T = {'bj': json.loads(rd('ac_cloud-me/build.json')), 'fx': json.loads(rd('ac_cloud-me/test/data/account-ui-before-step4-2091.json'))['ui'],
     'contract': rd(L + 'fleet-endpoints/src/main/kotlin/com/diegonmarcos/superapp/fleetendpoints/SignInContract.kt'),
     'hub': rd(L + 'account/src/main/java/com/diegonmarcos/cloudaccount/hub/HubNav.kt'),
     'owner': rd(L + 'account/src/main/java/com/diegonmarcos/superapp/profile/SignInOwner.kt'),
     'main': rd('z_archive/ac_cloud-account/app/src/main/java/com/diegonmarcos/cloudaccount/MainActivity.kt')}
def table(c):
    b = c[c.index('val OWNER_FORWARD'):]; b = b[:b.index('\n    )')]
    return dict(re.findall(r'"([\w/-]+)" to "(page:[\w/-]+)"', b))
def legacy(h):
    b = h[h.index('val LEGACY'):]; b = b[:b.index('\n    )')]
    return re.findall(r'\("([\w-]*)" to "([\w-]*)"\) to \("([\w-]*)" to "([\w-]*)"\)', b)
def known(h): return re.search(r'ORDER = listOf\(([^)]*)\)', h).group(1).replace('"', '').replace(' ', '').split(',') + ['configs']
def first(n):
    while n.get('pages'): n = n['pages'][0]
    return n['id']
def old_ids(fx):
    """every (section, page-or-None) of the old tree: sections, containers, leaves; Account's own Configs excluded"""
    out = []
    for s in fx['sections']:
        if s['id'] == 'configs': continue
        out.append((s['id'], None))
        def w(n):
            for p in n.get('pages', []):
                out.append((s['id'], p['id'])); w(p)
        w(s)
    return out
def leaf_of(fx, sec, pg):
    s = next(x for x in fx['sections'] if x['id'] == sec); n = s
    if pg:
        def find(m):
            for p in m.get('pages', []):
                if p['id'] == pg: return p
                r = find(p)
                if r: return r
        n = find(s)
    return first(n)
def pages_of_me(bj):
    idx = set()
    def w(n, sec):
        for p in n.get('pages', []): idx.add(sec + '/' + p['id']); w(p, sec)
        for d in n.get('details', []): idx.add(sec + '/' + d['id'])   # #2153 detail views
    for s in bj['ui']['sections']: w(s, s['id'])
    return idx
def resolve(h, s, p):
    ks = known(h)
    ex = {(a, b): (c, d) for a, b, c, d in legacy(h)}
    if (s, p or '') in ex: c, d = ex[(s, p or '')]; return c, d or None
    if s in ks: return s, p
    hit = ex.get((s, ''))
    if hit is None: return None
    return hit[0], hit[1] or None
def fwd(t, s, p):
    return table(t['contract']).get(s if not p else s + '/' + p)
def check(n, T):
    f = []; tb = table(T['contract']); par = {k: v for k, v in T['bj']['ui']['account_parity'].items() if not k.startswith('_')}; me = pages_of_me(T['bj'])
    if n == 'F1':
        if not tb: f.append('no OWNER_FORWARD rows')
        for s, p in old_ids(T['fx']):
            if (s if not p else s + '/' + p) not in tb: f.append('old id %s/%s has no forward row' % (s, p))
        for a, b, c, d in legacy(T['hub']):
            if (a == 'configs' and b in ('', 'settings', 'setup', 'runbook', 'apps', 'configs', 'perms', 'adb-shell', 'push', 'android', 'cloud-apps', 'phone-apps', 'desktop', 'c3', 'infra', 'containers', 'repos')) or True:
                r = resolve(T['hub'], a, b or None)
                if r is None or fwd(T, r[0], r[1]) is None: f.append('legacy id %s/%s resolves to %s with no forward row' % (a, b, r))
        for s in ('vault', 'config', 'connect', 'devices', 'activity'):
            if fwd(T, s, None) is None: f.append('section %s has no forward row' % s)
        if any(k.startswith('configs') for k in tb): f.append('Account\'s own Configs is forwarded')
    elif n == 'F2':
        # #2529 a page that moved (id/acct-cards -> pay/acct-cards) is still reached: both sides are read through ui.renamed, as the app reads a deep link
        live = lambda x: T['bj']['ui']['renamed']['pages'].get(x, x)
        for s, p in old_ids(T['fx']):
            k = s if not p else s + '/' + p; t = tb.get(k)
            if not t: continue
            leaf = s + '/' + leaf_of(T['fx'], s, p)
            row = par.get(leaf)
            if not row: f.append('%s: leaf %s has no parity row' % (k, leaf)); continue
            if live(t.replace('page:', '')) != live(row['me']): f.append('%s forwards to %s, parity says page:%s' % (k, t, row['me']))
        for k, t in tb.items():
            if live(t.replace('page:', '')) not in me: f.append('%s -> %s is not a Cloud Me page' % (k, t))
    elif n == 'F3':
        m = T['main']; o = T['owner']
        if 'SignInOwner.forward(this, place.first, place.second)' not in m: f.append('MainActivity does not forward through SignInOwner.forward')
        if 's == "configs" && (p == null || com.diegonmarcos.superapp.fleetconfigs.isFleetConfigsPage(p))) return false' not in m: f.append('Account\'s own Configs is not kept')
        if 'if (s !in HubNav.KNOWN && HubNav.LEGACY[s to ""] == null) return false' not in m: f.append('an unknown id is not kept on the link page')
        if 'SignInContract.ownerTarget(section, page) ?: SignInContract.forwardTarget(section, page) ?: return false' not in o: f.append('SignInOwner.forward does not use the forward table')
        if 'fun forwardTarget(' not in T['contract'] or 'OWNER_FORWARD[' not in T['contract']: f.append('no forwardTarget over OWNER_FORWARD')
        if not re.search(r'fun forwardTarget\([^\n]*\n?[^\n]*= OWNER_FORWARD\[if \(page\.isNullOrEmpty\(\)\) section\.orEmpty\(\) else "\$section/\$page"\]\n', T['contract']): f.append('forwardTarget is not a plain table lookup (a catch-all?)')
    return f
TITLES = {'F1': 'every old section, container, leaf and earlier-layout id has a forward row', 'F2': 'each row is the parity page (first leaf for a container) and exists in Cloud Me', 'F3': 'MainActivity forwards, keeps its Configs and unknown ids'}
fails = 0
for n, t in TITLES.items():
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r[:6])))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
rp = lambda k, a, b: (lambda t: t.__setitem__(k, t[k].replace(a, b, 1)))
mut('vault/keys row dropped', 'F1', rp('contract', '"vault/keys" to "page:secrets/acct-keys",', ''))
mut('a section row dropped', 'F1', rp('contract', '"devices" to "page:declarative/devices-mesh",', '') )
mut('a container row dropped', 'F1', rp('contract', '"config/android" to', '"config/androidx" to'))
mut('a legacy id lands on a missing row', 'F1', rp('hub', '("account" to "connect") to ("connect" to "signin")', '("account" to "connect") to ("connect" to "nowhere")'))
mut('Account\'s own Configs is forwarded', 'F1', rp('contract', '"vault" to "page:id/acct-ids",', '"vault" to "page:id/acct-ids", "configs/about" to "page:configs/about",'))
mut('a row names a missing Cloud Me page', 'F2', rp('contract', '"vault/tokens" to "page:secrets/acct-tokens"', '"vault/tokens" to "page:secrets/acct-nope"'))
mut('a row goes to another page than parity', 'F2', rp('contract', '"vault/cards" to "page:id/acct-cards"', '"vault/cards" to "page:id/acct-ids"'))
mut('a container goes to the wrong leaf', 'F2', rp('contract', '"vault/secrets" to "page:secrets/acct-providers"', '"vault/secrets" to "page:secrets/acct-keys"'))
mut('parity row loses its Cloud Me page', 'F2', lambda t: t['bj']['ui']['account_parity']['vault/ids'].__setitem__('me', 'id/acct-gone'))
mut('MainActivity stops forwarding', 'F3', rp('main', 'SignInOwner.forward(this, place.first, place.second)', 'false'))
mut('Account\'s Configs forwarded', 'F3', rp('main', 'if (s == "configs" &&', 'if (false &&'))
mut('unknown id forwards to the default', 'F3', rp('main', 'if (s !in HubNav.KNOWN && HubNav.LEGACY[s to ""] == null) return false', ''))
mut('forward ignores the table', 'F3', rp('owner', ' ?: SignInContract.forwardTarget(section, page)', ''))
mut('a catch-all forward', 'F3', rp('contract', 'OWNER_FORWARD[', 'OWNER_FORWARD.getOrDefault(x, "page:id/acct-ids") ?: OWNER_FORWARD['))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
