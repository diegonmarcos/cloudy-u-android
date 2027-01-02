#!/usr/bin/env bash
# Tester (#2538): field parity of Cloud Me's Pers with the declaration before (test/fixtures/pers-before-2538.json), and the shape of the hub and Personal Cards.
#   K1 pages    every former page is a page: the former Media pages directly under Pers; same label and file content (MySocials is the home's new name, the hub keeps its portfolio url)
#   K2 links    every old path (pers/pers-profiles and each page under it) forwards to a declared page
#   K3 rows     Profiles = Personal, Personal Cards; Socials; Scanners; the other rows as before; every page in exactly one row; Health's sections kept
#   K4 hub      one tile per row but Profiles, its portfolio page kept
#   K5 cards    every portfolio entry is one row of Personal Cards; its Socials and Scanners rows are the nav's; the style is the approved mock's; no PDF
# Each check is mutated (planted defect) and must turn red. Static, python3 only.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
command -v python3 >/dev/null || { echo "FATAL: python3 missing"; exit 2; }
exec python3 -I - "$APP" <<'PY'
import copy, json, os, sys
app = sys.argv[1] + '/'
def rd(p): return open(app + p, encoding='utf-8').read()
def js(p): return json.loads(rd(p))
T = {'bj': js('build.json'), 'fx': js('test/fixtures/pers-before-2538.json'), 'snap': js('data/web/personal-portfolio.json'),
     'css': rd('data/web/pers-cards.css'), 'mock': rd('test/fixtures/pers-cards-a4-2538.html'),
     'code': rd('app/src/main/java/com/diegonmarcos/cloudme/PersCards.kt') + rd('app/src/main/java/com/diegonmarcos/cloudme/PersCardsScreen.kt'),
     'files': {os.path.relpath(os.path.join(r, f), app + 'data/ui/pers')[:-5]: json.load(open(os.path.join(r, f), encoding='utf-8'))
               for r, _, fs in os.walk(app + 'data/ui/pers') for f in fs if f.endswith('.json')}}
SOCIALS = ['personal', 'story', 'ig0', 'ig1', 'ig2', 'face0', 'pinterest', 'youtube', 'tidal', 'linkedin', 'orkut', 'icq', 'dms', 'social']
SCANNERS = ['biomed', 'prakriti', 'astro', 'heritage']
MEDIA = SOCIALS[:-1]
def pers(T): return next(s for s in T['bj']['ui']['sections'] if s['id'] == 'pers')
def leaves(ps, chain=()):
    for p in ps:
        if p.get('pages'): yield from leaves(p['pages'], chain + (p['id'],))
        else: yield '/'.join(chain + (p['id'],)), p
def rows(T): return {g['id']: g['pages'] for g in pers(T).get('groups', [])}
def now_of(key): return key[len('pers-profiles/'):] if key.startswith('pers-profiles/') else key
def block(T, key): return (T['files'].get(key) or [{}])[0]

def check(n, T):
    f = []
    now = dict(leaves(pers(T)['pages']))
    if n == 'K1':
        for key, was in T['fx']['pages'].items():
            to = now_of(key)
            if to not in now: f.append('page %s is gone' % key); continue
            label = 'MySocials' if to == 'personal' else was['label']
            if now[to]['label'] != label: f.append('%s is labelled %r, want %r' % (to, now[to]['label'], label))
            if to == 'personal-hub':
                if block(T, to).get('url') != was['blocks'][0]['url']: f.append('the hub lost the portfolio page')
            elif T['files'].get(to) != was['blocks']: f.append('%s draws other blocks than %s did' % (to, key))
        if any(k.startswith('pers-profiles') for k in list(now) + list(T['files'])): f.append('a page is still under the dissolved Media container')
        if sorted(set(now) - {now_of(k) for k in T['fx']['pages']}) != ['biomed', 'pers-cards']: f.append('the new pages are %s' % sorted(set(now) - {now_of(k) for k in T['fx']['pages']}))
    elif n == 'K2':
        ren = T['bj']['ui']['renamed']['pages']
        for old, to in [('pers-profiles', 'personal')] + [('pers-profiles/' + p, p) for p in MEDIA]:
            if ren.get('pers/' + old) != 'pers/' + to: f.append('pers/%s does not forward to pers/%s' % (old, to))
            elif to not in now: f.append('pers/%s forwards to an undeclared page' % old)
    elif n == 'K3':
        g = rows(T); was = {x['id']: x['pages'] for x in T['fx']['groups']}
        if list(g) != ['profiles', 'socials', 'scanners', 'achieves', 'trackers', 'refs', 'connect']: f.append('the rows are %s' % list(g))
        for k, want in (('profiles', ['personal-hub', 'pers-cards']), ('socials', SOCIALS), ('scanners', SCANNERS)):
            if g.get(k) != want: f.append('row %s is %s' % (k, g.get(k)))
        for k, want in was.items():
            if k != 'profiles' and g.get(k) != want: f.append('row %s changed: %s' % (k, g.get(k)))
        named = [x for r in g.values() for x in r]
        if sorted(named) != sorted(p['id'] for p in pers(T)['pages']): f.append('a page is in no row or in two')
        if [d['id'] for d in pers(T).get('details', [])] != T['fx']['details']: f.append('the sections of Health or Money changed')
    elif n == 'K4':
        hub = block(T, 'personal-hub')
        if hub.get('id') != 'pers_hub': f.append('Personal is not the hub')
        if [c['group'] for c in hub.get('categories', [])] != [k for k in rows(T) if k != 'profiles']: f.append('the tiles are %s' % [c.get('group') for c in hub.get('categories', [])])
        if any(not c.get('line') for c in hub.get('categories', [])): f.append('a tile has no line')
    elif n == 'K5':
        d = block(T, 'pers-cards')
        listed = [r['id'] for k in ('socials', 'scanners', 'achieves', 'trackers') for r in d[k]['rows']] + d['refs']['rows'] + d['connect']['rows']
        want = [e['id'] for e in T['snap']['entries'] if e['id'] not in d['not_listed']]
        if sorted(listed) != sorted(want): f.append('entries on no row or on two: %s' % sorted(set(want) ^ set(listed) | {x for x in listed if listed.count(x) > 1}))
        if d['not_listed'] != ['personal-hub', 'pers-cards', 'dd']: f.append('not_listed grew: %s' % d['not_listed'])
        for k in ('socials', 'scanners'):
            if [r['id'] for r in d[k]['rows']] != rows(T).get(k): f.append('the %s rows are not the nav row' % k)
        if '<style>@page{size:A4;margin:0}body{margin:0;background:#07030d} .page{margin:0 auto 16px}' + T['css'].rstrip('\n') + '</style>' not in T['mock']: f.append('the style is not the approved mock\'s')
        if 'pdf' in T['code'].lower(): f.append('Personal Cards names PDF')
    return f

TITLES = {'K1': 'every former Pers page is still a page', 'K2': 'every old Media path forwards', 'K3': 'the rows are the new ones and no page is in two',
          'K4': 'the hub has a tile per category', 'K5': 'every portfolio entry is one row of Personal Cards, in the mock\'s style'}
fails = 0
for n, t in TITLES.items():
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r[:6])))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
drop = lambda i: lambda t: pers(t).__setitem__('pages', [p for p in pers(t)['pages'] if p['id'] != i])
grp = lambda t, i: next(g for g in pers(t)['groups'] if g['id'] == i)['pages']
for i in ('story', 'social', 'astro', 'prakriti', 'heritage'):
    mut('%s is lost' % i, 'K1', drop(i))
mut('a social page draws another page', 'K1', lambda t: t['files']['ig0'][0].__setitem__('url', 'https://example.com/'))
mut('a page is relabelled', 'K1', lambda t: next(p for p in pers(t)['pages'] if p['id'] == 'dms').__setitem__('label', 'Messages'))
mut('the hub loses the orrery', 'K1', lambda t: t['files']['personal-hub'][0].pop('url'))
mut('an old path stops forwarding', 'K2', lambda t: t['bj']['ui']['renamed']['pages'].pop('pers/pers-profiles/orkut'))
mut('the old container forwards nowhere', 'K2', lambda t: t['bj']['ui']['renamed']['pages'].__setitem__('pers/pers-profiles', 'pers/gone'))
mut('Social leaves Socials', 'K3', lambda t: grp(t, 'socials').remove('social'))
mut('a page is in two rows', 'K3', lambda t: grp(t, 'profiles').append('astro'))
mut('a Refs page leaves its row', 'K3', lambda t: grp(t, 'refs').remove('menu'))
mut('a Health section is lost', 'K3', lambda t: pers(t)['details'].pop(0))
mut('the Trackers tile is lost', 'K4', lambda t: t['files']['personal-hub'][0]['categories'].pop(3))
mut('a new portfolio entry has no row', 'K5', lambda t: t['snap']['entries'].append({'id': 'ghost'}))
mut('an entry is on two rows', 'K5', lambda t: t['files']['pers-cards'][0]['refs']['rows'].append('geo'))
mut('an entry is hidden as not listed', 'K5', lambda t: t['files']['pers-cards'][0]['not_listed'].append('geo'))
mut('the style drifts from the mock', 'K5', lambda t: t.__setitem__('css', t['css'].replace('#120a20', '#ffffff')))
mut('a PDF export appears', 'K5', lambda t: t.__setitem__('code', t['code'] + 'PdfDocument()'))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
