#!/usr/bin/env bash
# Tester (#2058): Cloud > Apps > Me holds five tiles, one per Cloud Me bottom-nav page, and every old Me tile target is still reachable.
#   M1 row      the Me row reads Me-Lnktree Me-Buro Me-Vault Me-Data Me-Configs | Me-Invent.; every tile has its own icon and the drawable exists
#   M2 pages    each of the five opens `extapp:cloud-me#page:<section>/<page>`, a page Cloud Me DECLARES (ac_cloud-me/build.json, read only), on the bar
#               page of the tile's name (Lnktree, Buro, Vault, Data, Configs); Me-Vault opens Vault > Secrets
#   M3 parity   against test/data/me-row-before-2058.json (main before the change): every old tile is still a tile with its target, or an `aliases`
#               entry of a new tile whose bar page holds the old target's section (through Cloud Me's ui.renamed), and the old page is still declared
# Each check is then mutated and must turn red. Static, no device.
set -u
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
exec python3 -I - "$ROOT" <<'PY'
import json, sys, copy, re, os
root = sys.argv[1]
A = root + '/aa_cloud-superapp/'
bj0 = json.load(open(A + 'build.json'))
me0 = json.load(open(root + '/ac_cloud-me/build.json'))
OLD = [t for t in json.load(open(A + 'test/data/me-row-before-2058.json'))['tiles'] if not t.get('separator')]
DRAW = {f[:-4] for f in os.listdir(A + 'app/src/main/res/drawable') if f.endswith('.xml')}
WANT = {'Me - Lnktree': 'Lnktree', 'Me - Buro': 'Buro', 'Me - Vault': 'Vault', 'Me - Data': 'Data', 'Me - Configs': 'Configs', 'Me - Profile': 'Profile'}   # #2086 labels spaced around the dash
OWNER_REMOVED = {'myduties': '#2086 owner order: the Me-Invent. tile and its rule left the Me row'}

def ids(n):
    out = []
    for p in n.get('pages', []) or []: out.append(p['id']); out += ids(p)
    return out

def check(n, bj, me):
    f = []
    row = [x for s in bj['ui']['sections'] if s['id'] == 'cloud' for x in s['tile_groups'] if x['title'] == 'Me'][0]['tiles']
    tiles = [t for t in row if not t.get('separator')]
    ui = me['ui']; secs = {s['id']: s for s in ui['sections']}
    pg = ui['bottom_nav_paging']; pages, names = pg['pages'], pg['names']
    ren = ui.get('renamed', {})
    def target(tg):
        """(section, page) a Cloud Me target opens, through ui.renamed; the bare app opens the default section"""
        if tg == 'extapp:cloud-me': return ui.get('default_section'), None
        m = re.fullmatch(r'extapp:cloud-me#page:([\w-]+)/([\w-]+)', tg or '')
        if not m: return None, None
        s, p = m.groups()
        moved = ren.get('pages', {}).get('%s/%s' % (s, p))
        if moved: s, p = moved.split('/', 1)
        return ren.get('sections', {}).get(s, s), p
    def page_of(sec): return next((names[i] for i, p in enumerate(pages) if sec in p), None)
    if n == 'M1':
        got = ['|' if t.get('separator') else t.get('label') for t in row]
        if got != ['Me - Lnktree', 'Me - Buro', 'Me - Vault', 'Me - Data', 'Me - Configs', 'Me - Profile']: f.append('the row reads %s' % got)
        icons = [t.get('icon') for t in tiles]
        if len(set(icons)) != len(icons): f.append('two tiles share an icon: %s' % icons)
        f += ['icon %s has no drawable' % i for i in icons if i not in DRAW]
    elif n == 'M2':
        for t in tiles:
            if t.get('label') not in WANT: continue
            m = re.fullmatch(r'extapp:cloud-me#page:([\w-]+)/([\w-]+)', t.get('target', ''))
            if not m: f.append('%s opens %r, not a Cloud Me page' % (t['label'], t.get('target'))); continue
            s, p = m.groups()
            if s not in secs or p not in ids(secs[s]): f.append('%s opens %s/%s, which Cloud Me does not declare' % (t['label'], s, p)); continue
            if page_of(s) != WANT[t['label']]: f.append('%s lands on the bar page %s, not %s' % (t['label'], page_of(s), WANT[t['label']]))
        v = [t for t in tiles if t.get('label') == 'Me - Vault']
        if not v or not v[0].get('target', '').startswith('extapp:cloud-me#page:secrets/'): f.append('Me-Vault does not open Vault > Secrets')
    elif n == 'M3':
        now = {t['id']: t for t in tiles}
        alias = {a: t for t in tiles for a in t.get('aliases', [])}
        for o in OLD:
            if o['id'] in OWNER_REMOVED: continue
            s, p = target(o['target'])
            if s not in secs: f.append('%s: the old section %s is gone from Cloud Me' % (o['id'], s)); continue
            if p and p not in ids(secs[s]): f.append('%s: the old page %s/%s is no longer declared' % (o['id'], s, p))
            if o['id'] in now and now[o['id']].get('target') == o['target']: continue
            h = alias.get(o['id']) or now.get(o['id'])
            if h is None: f.append('%s (%s) is neither a tile nor an alias: its target %s is lost' % (o['id'], o['label'], o['target'])); continue
            hs, _ = target(h.get('target'))
            if page_of(hs) is None or page_of(hs) != page_of(s): f.append('%s (%s, section %s on bar page %s) is replaced by %s, which opens bar page %s' % (o['id'], o['label'], s, page_of(s), h['id'], page_of(hs)))
    elif n == 'M4':
        want = ['Me - ' + x for x in names]
        got = [t.get('label') for t in tiles]
        if got != want: f.append('the Me row %s does not equal Cloud Me\'s bottom nav %s (ui.bottom_nav_paging.names order)' % (got, want))
        last = tiles[-1] if tiles else {}
        if page_of((target(last.get('target'))[0])) != names[-1]: f.append('the last tile opens bar page %s, not %s' % (page_of(target(last.get('target'))[0]), names[-1]))
        if 'myconnect' not in last.get('aliases', []): f.append('the Connect id is no longer an alias of the last tile (deep link lost)')
        if last.get('icon') != 'ic_account_circle': f.append('the Profile tile wears %s, not the catalog profile glyph ic_account_circle' % last.get('icon'))
    return f

fails = 0
for n, t in (('M1', 'the Me row is the five bar-page tiles then Me-Invent., each with its own icon'), ('M2', 'each tile opens a declared Cloud Me page on its own bar page; Me-Vault on Secrets'), ('M3', 'every pre-#2058 Me tile target is still reachable (tile or alias on the same bar page)'), ('M4', 'the Me row equals Cloud Me\'s declared bottom nav, in order (#2091)')):
    r = check(n, bj0, me0); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r)))); fails += bool(r)
print('== mutants: each must turn its check red ==')
tile = lambda bj, i: [t for s in bj['ui']['sections'] if s['id'] == 'cloud' for g in s['tile_groups'] if g['title'] == 'Me' for t in g['tiles'] if t.get('id') == i][0]
row = lambda bj: [g for s in bj['ui']['sections'] if s['id'] == 'cloud' for g in s['tile_groups'] if g['title'] == 'Me'][0]['tiles']
def mut(name, s, fn):
    global fails
    bj, me = copy.deepcopy(bj0), copy.deepcopy(me0); fn(bj, me)
    red = bool(check(s, bj, me)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, s)); fails += not red
mut('Me-Data is dropped', 'M1', lambda b, m: row(b).remove(tile(b, 'mydata')))
mut('Me-Vault wears Me-Buro\'s icon', 'M1', lambda b, m: tile(b, 'myvault').__setitem__('icon', 'ic_p_folder'))
mut('Me-Configs wears an icon with no drawable', 'M1', lambda b, m: tile(b, 'myconfigs').__setitem__('icon', 'ic_no_such_icon'))
mut('Me-Vault opens ID, not Secrets', 'M2', lambda b, m: tile(b, 'myvault').__setitem__('target', 'extapp:cloud-me#page:id/ids'))
mut('Me-Data opens a page Cloud Me does not declare', 'M2', lambda b, m: tile(b, 'mydata').__setitem__('target', 'extapp:cloud-me#page:text/nope'))
mut('Cloud Me moves Data after Configs under another name', 'M2', lambda b, m: m['ui']['bottom_nav_paging']['names'].__setitem__(3, 'Files'))
mut('Me-Lnktree loses the Me-Pers alias', 'M3', lambda b, m: tile(b, 'me').__setitem__('aliases', ['myexperiences', 'myroadmap']))
mut('Me-LLC becomes an alias of Me-Vault', 'M3', lambda b, m: (tile(b, 'myburo').__setitem__('aliases', []), tile(b, 'myvault').__setitem__('aliases', ['myllc'])))
mut('the removed rule comes back (#2086)', 'M1', lambda b, m: row(b).append({'id': 'me-sep-1', 'label': '|', 'separator': True}))
mut('Cloud Me drops Prof > Professional (an old target)', 'M3', lambda b, m: [s['pages'].remove(p) for s in m['ui']['sections'] if s['id'] == 'prof' for p in list(s['pages']) if p['id'] == 'prof-professional'])
mut('Cloud Me adds a seventh bar page', 'M4', lambda b, m: (m['ui']['bottom_nav_paging']['pages'].append(['x']), m['ui']['bottom_nav_paging']['names'].append('Extra')))
mut('Cloud Me renames Profile to Account', 'M4', lambda b, m: m['ui']['bottom_nav_paging']['names'].__setitem__(5, 'Account'))
mut('the Me row keeps Me - Connect as the last tile', 'M4', lambda b, m: tile(b, 'myprofile').__setitem__('label', 'Me - Connect'))
mut('the Profile tile loses the myconnect alias', 'M4', lambda b, m: tile(b, 'myprofile').__setitem__('aliases', []))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
