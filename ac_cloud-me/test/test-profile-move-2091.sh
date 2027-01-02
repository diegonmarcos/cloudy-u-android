#!/usr/bin/env bash
# Tester (#2091 owner correction, NEVER SIMPLIFY): Profile moved from Configs > Profile to its own bottom-nav page after Configs. A MOVE, not a reorg of content:
# the previous tree (test/data/profile-before-move-2091.json, the tree at 1d746a84d8) and the tree now hold the same pages and the same page files; only the parent path changes.
#   (#2153: M1 pages and M2 files are superseded by test-profile-3tabs-2153.sh, the field-parity test of the three-tab Profile)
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
T = {'fx': js(ME + 'test/data/profile-before-move-2091.json'), 'bj': js(ME + 'build.json'), 'files': {}, 'stale': [], 'icons': open(root + '/ab_cloud-libs-shared/libs/ui-icons/src/commonMain/kotlin/com/diegonmarcos/superapp/uiicons/UiIcons.kt', encoding='utf-8').read()}
for dp, _, fs in os.walk(ME + 'data/ui'):
    for f in fs:
        if f.endswith('.json'): T['files'][os.path.relpath(dp + '/' + f, ME + 'data/ui')] = js(dp + '/' + f)
# the sources that name a Cloud Me page: no old Profile target may be left in them
for base in ('z_archive/ac_cloud-account/app/src', 'z_archive/ac_cloud-account/build.json', 'ac_cloud-drive/app/src/main', 'ac_cloud-drive/build.json', 'aa_cloud-superapp/build.json', 'ac_cloud-me/app/src/main', 'ac_cloud-me/build.json',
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
        # #2529 the Vault bar page is ID | Pay | Secrets (Money renamed Pay); the fixture keeps the order of before
        vault = lambda ids: sum(([] if i in ('secrets', 'money') else ['id', 'pay', 'secrets'] if i == 'id' else [i] for i in ids), [])
        if pg.get('names') != ['Lnktree', 'Buro', 'Vault', 'Data', 'Configs', 'Profile']: f.append('bar page names are %s' % pg.get('names'))
        # #2172 Configs and Profile are three bar pages each (the hosts declarative and me-profile left the bar)
        if pg.get('pages') != [vault(x) for x in fx['paging']['pages'][:-1]] + [['cfg-android', 'cfg-desktop', 'cfg-infra'], ['me-connect', 'me-repos', 'me-sync']]: f.append('bar pages are %s' % pg.get('pages'))
        if ui['bottom_nav'] != vault(fx['bottom_nav'][:-1]) + ['cfg-android', 'cfg-desktop', 'cfg-infra', 'me-connect', 'me-repos', 'me-sync']: f.append('ui.bottom_nav is %s' % ui['bottom_nav'])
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
            if i in ('id', 'secrets', 'money'):
                # #2529 the Vault bar page was reordered and Money renamed Pay: every page of before still resolves, through ui.renamed, to a declared page
                rp = ui['renamed']['pages']
                for x in ids:
                    to = rp.get(i + '/' + x, ui['renamed']['sections'].get(i, i) + '/' + x).split('/', 1)
                    t = sec(bj, to[0])
                    if not t or (to[1],) not in [k for k, _ in flat(t['pages'])]: f.append('section %s changed: %s is gone' % (i, x))
                continue
            # #2403 the page Trackers is gone: its four children are pages of the Trackers row in its place
            ids = [y for x in ids for y in (['trk-nav', 'trk-health', 'trk-money', 'trk-media'] if (i, x) == ('pers', 'trackers-top') else [x])]
            # #2467 Heritage follows Prakriti
            ids = [y for x in ids for y in (['prakriti', 'heritage'] if (i, x) == ('pers', 'prakriti') else [x])]
            # #2172 the repo viewer pages (repo_folders) are appended to Vault ID, Buro and Data Text
            # #2470 TerrariumSai and #2505 the Products, Experiences and NGO pages are appended to Prof
            # #2514 DMs, Websites and QR Codes (Pers) and Websites (Prof) are on the two VCards
            # #2515 EU Spain ID and Brasil ID follow VCard Personal (Pers > Connect)
            ids = [x for x in ids if x not in ('dms-top', 'pers-websites', 'pers-qrcode', 'contact-websites')]
            # #2538 the Profiles row became Personal | Personal Cards, Socials (every former Media page, then Social) and Scanners (BioMed new, then the three)
            if i == 'pers' and 'pers-profiles' in ids:
                was = ['personal-hub', 'pers-profiles', 'social', 'astro', 'prakriti', 'heritage']
                if sorted(x for x in ids if x in was) != sorted(was): f.append('the fixture Profiles row is not the one #2538 rearranged')
                ids = ['personal-hub', 'pers-cards', 'personal', 'story', 'ig0', 'ig1', 'ig2', 'face0', 'pinterest', 'youtube', 'tidal', 'linkedin', 'orkut', 'icq', 'dms',
                       'social', 'biomed', 'prakriti', 'astro', 'heritage'] + [x for x in ids if x not in was]
            if not s or [p['id'] for p in s['pages'] if p['id'] not in ('vault-repo', 'buro-repo', 'data-repo', 'terrariumsai', 'kombuchaspirits', 'wellness-retreats', 'creativelab-sauna', 'education-sustainability', 'pers-id-es', 'pers-id-br')] != ids: f.append('section %s changed' % i)
    elif n == 'M5':
        ren = ui['renamed']['pages']
        for k, p in flat(fx['profile_page']['pages']):
            # #2153 the three-tab redesign: an old id resolves to itself (a detail view) or to the tab that holds it
            if not ren.get('declarative/' + k[-1], '').startswith('me-profile/'): f.append('old page:declarative/%s does not resolve into me-profile' % k[-1])
        for a, b in T['stale']: f.append('%s still targets %s' % (a, b))
    return f
TITLES = {'M3': 'the bottom nav is exactly Linktree, Buro, Vault, Data, Configs, Profile; Profile has a catalog icon', 'M4': 'Configs keeps everything else and every other section is unchanged',
          'M5': 'old page ids resolve through ui.renamed and no source targets the old path'}
fails = 0
for n, t in TITLES.items():
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r[:6])))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
P = lambda t: sec(t['bj'], 'me-profile')
mut('Profile is not last', 'M3', lambda t: t['bj']['ui']['bottom_nav_paging']['names'].reverse())
mut('Profile is before Configs', 'M3', lambda t: t['bj']['ui']['bottom_nav_paging']['pages'].reverse())
mut('Profile is off the bar', 'M3', lambda t: t['bj']['ui']['bottom_nav'].remove('me-connect'))
mut('Profile has an icon not in the catalog', 'M3', lambda t: P(t).__setitem__('icon', 'ic_nope'))
mut('Configs loses Devices', 'M4', lambda t: sec(t['bj'], 'declarative')['pages'].pop())
mut('Configs nests Profile again', 'M4', lambda t: sec(t['bj'], 'declarative')['pages'].append({'id': 'me-profile', 'label': 'Profile'}))
mut('another section loses a page', 'M4', lambda t: sec(t['bj'], 'buro')['pages'].pop(0))
mut('an old id stops resolving', 'M5', lambda t: t['bj']['ui']['renamed']['pages'].pop('declarative/connect-keys'))
mut('a source still targets the old path', 'M5', lambda t: t['stale'].append(('ac_cloud-drive/build.json', 'page:declarative/connect-git')))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
