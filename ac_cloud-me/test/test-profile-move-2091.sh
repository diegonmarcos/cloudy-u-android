#!/usr/bin/env bash
# Tester (#2091 owner correction, NEVER SIMPLIFY): Profile moved from Configs > Profile to its own bottom-nav page after Configs. A MOVE, not a reorg of content:
# the previous tree (test/data/profile-before-move-2091.json, the tree at 1d746a84d8) and the tree now hold the same pages and the same page files; only the parent path changes.
#   M1 pages   every page of the former Configs > Profile (Connect, Sign-in > Providers / Sign-in providers / Sign in / Settings, Repo keys, Repos, Drive connections > Drive / Git / Rclone / FUSE / Fsync,
#              Sync > Drift / Sync now / Health / Activity) is under the Profile section with the same id, label, icon, order and nesting (the `_doc` text may change); Connect and Sync sit side by side
#   M2 files   every page file moved byte-equal (JSON equal) except the page:declarative/(connect|sync)* targets that now read page:me-profile/*; no file stays behind under declarative/me-profile
#   M3 bar     the bottom nav is exactly Linktree, Buro, Vault, Data, Configs, Profile (ui.bottom_nav_paging.names/pages); ui.bottom_nav is the old bar plus me-profile; Profile has a catalog icon
#   M4 configs Configs keeps everything it had (Repos, Android, Desktop, C3, Import / Export, Fleet, Devices) and no longer nests Profile; every other section is unchanged
#   M5 links   every old page:declarative/<moved id> resolves to the page through ui.renamed; nothing in the repo still targets page:declarative/(connect|sync)*
# Each check is mutated (planted defect: a page, a label, a file, a field, the bar order, a stale target) and must turn red. Static, python3 only.
set -u
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys, copy, os
root = sys.argv[1]; ME = root + '/ac_cloud-me/'
def js(p): return json.load(open(p, encoding='utf-8'))
T = {'fx': js(ME + 'test/data/profile-before-move-2091.json'), 'bj': js(ME + 'build.json'), 'files': {}, 'stale': [], 'icons': open(root + '/ab_cloud-libs-shared/libs/ui-icons/src/main/kotlin/com/diegonmarcos/superapp/uiicons/UiIcons.kt', encoding='utf-8').read()}
for dp, _, fs in os.walk(ME + 'data/ui'):
    for f in fs:
        if f.endswith('.json'): T['files'][os.path.relpath(dp + '/' + f, ME + 'data/ui')] = js(dp + '/' + f)
# the sources that name a Cloud Me page: no old Profile target may be left in them
for base in ('ac_cloud-account/app/src', 'ac_cloud-account/build.json', 'ac_cloud-drive/app/src/main', 'ac_cloud-drive/build.json', 'aa_cloud-superapp/build.json', 'ac_cloud-me/app/src/main', 'ac_cloud-me/build.json',
             'ab_cloud-libs-shared/libs/fleet-endpoints/src', '1_cicd/src/data/nav-shape.json'):
    p = os.path.join(root, base); fl = [p] if os.path.isfile(p) else [os.path.join(d, f) for d, _, fs in os.walk(p) for f in fs if f.endswith(('.kt', '.json'))]
    for f in fl:
        for m in re.finditer(r'page:declarative/(?:connect|sync)[\w-]*', open(f, encoding='utf-8').read()): T['stale'].append((os.path.relpath(f, root), m.group(0)))
def norm(o):
    # the one change of the move: targets page:declarative/(connect|sync)* read page:me-profile/*; `_doc` and `caption` prose names the new path
    if isinstance(o, dict): return {k: norm(v) for k, v in o.items() if k != '_doc'}
    if isinstance(o, list): return [norm(v) for v in o]
    if isinstance(o, str): return re.sub(r'page:declarative/(connect|sync)', r'page:me-profile/\1', o).replace('Configs > Profile > ', 'Profile > ')
    return o
# pages and files added AFTER the move by a later ticket (listed on purpose: any other addition still fails)
ADDED_PAGES = {('connect', 'connect-source')}  # #2080 R1b Vault source
ADDED_FILES = {'connect/connect-source.json'}
def sec(bj, i): return next((s for s in bj['ui']['sections'] if s['id'] == i), None)
def flat(ps, path=()):
    for p in ps:
        yield path + (p['id'],), p
        yield from flat(p.get('pages', []), path + (p['id'],))
def check(n, T):
    f = []; fx = T['fx']; bj = T['bj']; ui = bj['ui']; ps = sec(bj, 'me-profile')
    if n == 'M1':
        if not ps: return ['no Profile section']
        was = {k: p for k, p in flat(fx['profile_page']['pages'])}
        now = {k: p for k, p in flat(ps['pages'])}
        for k, p in was.items():
            q = now.get(k)
            if not q: f.append('page %s is gone from Profile' % '/'.join(k)); continue
            for fld in ('label', 'icon'):
                if q.get(fld) != p.get(fld): f.append('page %s %s changed: %r -> %r' % ('/'.join(k), fld, p.get(fld), q.get(fld)))
            if norm({a: b for a, b in q.items() if a != 'pages'}) != norm({a: b for a, b in p.items() if a != 'pages'}): f.append('page %s declaration fields changed' % '/'.join(k))
            if [c['id'] for c in q.get('pages', []) if k + (c['id'],) not in ADDED_PAGES] != [c['id'] for c in p.get('pages', [])]: f.append('page %s children or their order changed' % '/'.join(k))
        for k in now:
            if k not in was and k not in ADDED_PAGES: f.append('page %s is new (a move adds nothing)' % '/'.join(k))
        if [p['id'] for p in ps['pages']] != ['connect', 'sync']: f.append('Profile does not hold Connect, Sync side by side: %s' % [p['id'] for p in ps['pages']])
        if ps.get('label') != 'Profile': f.append('the section is not labelled Profile')
    elif n == 'M2':
        for rel, body in fx['files'].items():
            got = T['files'].get('me-profile/' + rel)
            if got is None: f.append('page file %s was not moved' % rel)
            elif norm(got) != norm(body): f.append('page file %s differs from the previous version (a field changed)' % rel)
        have = {k[len('me-profile/'):] for k in T['files'] if k.startswith('me-profile/')}
        for k in have - set(fx['files']) - ADDED_FILES: f.append('page file %s is new' % k)
        for k in T['files']:
            if k.startswith('declarative/me-profile/'): f.append('page file %s stayed behind' % k)
    elif n == 'M3':
        pg = ui['bottom_nav_paging']
        if pg.get('names') != ['Lnktree', 'Buro', 'Vault', 'Data', 'Configs', 'Profile']: f.append('bar page names are %s' % pg.get('names'))
        if pg.get('pages') != fx['paging']['pages'] + [['me-profile']]: f.append('bar pages are %s' % pg.get('pages'))
        if ui['bottom_nav'] != fx['bottom_nav'] + ['me-profile']: f.append('ui.bottom_nav is %s' % ui['bottom_nav'])
        if sorted(sum(pg.get('pages', []), [])) != sorted(ui['bottom_nav']): f.append('the paging does not name every bar id once')
        ic = (ps or {}).get('icon', '')
        if not ic or ('"%s" to' % ic) not in T['icons']: f.append('Profile icon %r is not in the icon catalog' % ic)
    elif n == 'M4':
        d = sec(bj, 'declarative')
        want = [i for i in fx['configs_pages_before'] if i != 'me-profile']
        # #2098 the order is declared (page_order); every page Configs had keeps its place, later pages come after them
        _ids = [p['id'] for p in d['pages']]
        if _ids != d.get('page_order') or _ids[:len(want)] != want: f.append('Configs pages are %s, want the declared page_order %s starting with %s' % (_ids, d.get('page_order'), want))
        for i, ids in fx['sections_before'].items():
            s = sec(bj, i)
            if not s or [p['id'] for p in s['pages']] != ids: f.append('section %s changed' % i)
    elif n == 'M5':
        ren = ui['renamed']['pages']
        for k, p in flat(fx['profile_page']['pages']):
            if ren.get('declarative/' + k[-1]) != 'me-profile/' + k[-1]: f.append('old page:declarative/%s does not resolve to me-profile/%s' % (k[-1], k[-1]))
        for a, b in T['stale']: f.append('%s still targets %s' % (a, b))
    return f
TITLES = {'M1': 'every page of the former Configs > Profile is under Profile, same id, label, icon, order, nesting', 'M2': 'every page file moved with the same fields (only the path targets changed)',
          'M3': 'the bottom nav is exactly Linktree, Buro, Vault, Data, Configs, Profile; Profile has a catalog icon', 'M4': 'Configs keeps everything else and every other section is unchanged',
          'M5': 'old page ids resolve through ui.renamed and no source targets the old path'}
fails = 0
for n, t in TITLES.items():
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r[:6])))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
P = lambda t: sec(t['bj'], 'me-profile')
mut('a Sign-in page is dropped', 'M1', lambda t: [q['pages'].pop() for c in P(t)['pages'] if c['id'] == 'connect' for q in c['pages'] if q['id'] == 'connect-signin'])
mut('Sync is dropped', 'M1', lambda t: P(t)['pages'].pop())
mut('a label changes', 'M1', lambda t: [c.__setitem__('label', 'Link') for c in P(t)['pages'] if c['id'] == 'connect'])
mut('an icon changes', 'M1', lambda t: [c.__setitem__('icon', 'x') for c in P(t)['pages'] if c['id'] == 'sync'])
mut('Connect and Sync swap', 'M1', lambda t: P(t)['pages'].reverse())
mut('a page is added', 'M1', lambda t: P(t)['pages'].append({'id': 'extra', 'label': 'Extra'}))
mut('a page file is lost', 'M2', lambda t: t['files'].pop('me-profile/sync/sync-now.json'))
mut('a field of a page file is lost', 'M2', lambda t: t['files']['me-profile/connect/connect-repos.json'][0].pop('repo_prefix'))
mut('a link of the providers grid is lost', 'M2', lambda t: t['files']['me-profile/connect/connect-signin/connect-signin-providers.json'][1]['links'].pop())
mut('a file stays behind under Configs', 'M2', lambda t: t['files'].__setitem__('declarative/me-profile/connect/x.json', []))
mut('Profile is not last', 'M3', lambda t: t['bj']['ui']['bottom_nav_paging']['names'].reverse())
mut('Profile is before Configs', 'M3', lambda t: t['bj']['ui']['bottom_nav_paging']['pages'].reverse())
mut('Profile is off the bar', 'M3', lambda t: t['bj']['ui']['bottom_nav'].remove('me-profile'))
mut('Profile has an icon not in the catalog', 'M3', lambda t: P(t).__setitem__('icon', 'ic_nope'))
mut('Configs loses Devices', 'M4', lambda t: sec(t['bj'], 'declarative')['pages'].pop())
mut('Configs nests Profile again', 'M4', lambda t: sec(t['bj'], 'declarative')['pages'].append({'id': 'me-profile', 'label': 'Profile'}))
mut('another section loses a page', 'M4', lambda t: sec(t['bj'], 'buro')['pages'].pop())
mut('an old id stops resolving', 'M5', lambda t: t['bj']['ui']['renamed']['pages'].pop('declarative/connect-keys'))
mut('a source still targets the old path', 'M5', lambda t: t['stale'].append(('ac_cloud-drive/build.json', 'page:declarative/connect-git')))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
