#!/usr/bin/env bash
# Tester (#2529): the Vault bar page is ID | Pay | Secrets.
#   V1 nav     every page of the former ID, Secrets and Money is a live page drawing the same blocks (through ui.renamed), every old link resolves
#   V2 fields  every served-record path the card declaration drew is still drawn, ID > VCards is the Wallet's VCards tab over all four cards, the autofill cards draw every key
#   V3 scroll  ID, Pay and Secrets each open a Scroll page drawn by the shared libs:wallet renderers, masked, with no number in the public sources
# Each check is mutated (planted defect) and must turn red. Static, python3 only.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
exec python3 -I - "$APP" <<'PY'
import copy, json, os, re, sys
app = sys.argv[1] + '/'
def rd(p): return open(app + p, encoding='utf-8').read()
ui_dir = app + 'data/ui/'
A = 'app/src/main/java/com/diegonmarcos/cloudme/'
W = '../ab_cloud-libs-shared/libs/wallet/src/commonMain/kotlin/com/diegonmarcos/superapp/wallet/'
T = {'bj': json.loads(rd('build.json')), 'fx': json.loads(rd('test/fixtures/vault-before-2529.json')),
     'files': {os.path.relpath(os.path.join(r, f), ui_dir)[:-5]: open(os.path.join(r, f), 'rb').read() for r, _, fs in os.walk(ui_dir) for f in fs if f.endswith('.json')},
     'sec': rd(A + 'SectionScreen.kt'), 'screens': rd(A + 'VaultScrollScreens.kt'), 'scroll': rd(W + 'WalletScroll.kt'), 'parts': rd(W + 'WalletParts.kt'),
     'vcards': rd('../ab_cloud-libs-shared/libs/vcard/src/main/assets/vcards.json'), 'vtab': rd(W + 'WalletVcardsUi.kt')}

def sig(raw):
    b = json.loads(raw); b = b if isinstance(b, list) else [b]
    return ' '.join('%s:%s' % (x.get('kind'), x.get('id') or x.get('title') or '') for x in b)

def pages(T):
    """{"section/page": file path under data/ui, or None for a container}"""
    out = {}
    for s in T['bj']['ui']['sections']:
        def w(ps, d):
            for p in ps:
                out[s['id'] + '/' + p['id']] = None if p.get('pages') else '/'.join([s['id']] + d + [p['id']])
                w(p.get('pages', []), d + [p['id']])
        w(s.get('pages', []), [])
    return out

def live(T, key):
    ren = T['bj']['ui']['renamed']
    if key in ren['pages']: return ren['pages'][key]
    s, _, p = key.partition('/')
    return ren['sections'].get(s, s) + ('/' + p if p else '')

# #2536 OWNER-ORDERED REDRAW of ID: these former pages are now drawn by another page than their old blocks: old key -> (page, what it draws).
# Autocomplete's own content is its last child, Vault, unchanged.
REDRAWN = {'id/ids': ('id/ids', 'fragment:wallet_scroll'), 'id/wallet': ('id/id-scroll', 'fragment:wallet_scroll'), 'id/acct-ids': ('id/ids', 'fragment:wallet_scroll'),
           'id/account': ('id/ids', 'fragment:wallet_scroll'), 'id/autocomplete': ('id/autocomplete/autocomplete-vault', None)}

def check(n, T):
    f = []; ps = pages(T); ui = T['bj']['ui']; secs = {s['id']: s for s in ui['sections']}
    if n == 'V1':
        bar = ui['bottom_nav_paging']['pages'][2]
        if bar != ['id', 'pay', 'secrets']: f.append('the Vault bar page is %s' % bar)
        for key, was in T['fx']['pages'].items():
            to = live(T, key)
            if to not in ps: f.append('%s -> %s is not a page' % (key, to)); continue
            at, now = ps.get(to), was
            if key in REDRAWN:
                want, sig_now = REDRAWN[key]
                if want != (to if key != 'id/autocomplete' else to + '/autocomplete-vault'): f.append('%s resolves to %s, not %s' % (key, to, want)); continue
                at, now = want, sig_now or was
            if was is not None and sig(T['files'].get(at, b'[]')) != now: f.append('%s -> %s: the page draws something else or is missing' % (key, to))
        for key in T['fx']['links']:
            to = live(T, key)
            if to not in ps and to not in secs: f.append('the link %s -> %s lands nowhere' % (key, to))
    elif n == 'V2':
        if [(b.get('id'), b.get('page')) for b in json.loads(T['files'].get('id/id-vcards', b'[]'))] != [('wallet_scroll', 'vcards')]: f.append('ID > VCards is not the Wallet VCards page')
        if 'WalletVcardsTab(' not in T['scroll'] or 'VCards.parse(declaration, served)' not in T['vtab'] or 'VCards.ids(declaration, served)' not in T['vtab']: f.append('the VCards page does not draw every declared card')
        dv = json.loads(T['vcards']); known = {c['id'] for c in dv['cards'] + dv['ids']}
        if known != {'personal', 'professional', 'id-es', 'id-br'}: f.append('the declaration holds the cards %s' % sorted(known))
        lost = [k for k in T['fx']['card_paths'] if '"%s"' % k not in T['vcards']]
        if lost: f.append('paths with no home on a card: %s' % lost)
        if 'card.keys().asSequence().map' not in T['screens']: f.append('the autofill cards do not draw every key they hold')
        if 'VaultRecords.cards(' not in T['screens']: f.append('Pay > Scroll does not read the autofill cards')
    elif n == 'V3':
        for key, page in (('id/id-scroll', 'wallet_scroll'), ('pay/pay-scroll', 'wallet_scroll'), ('secrets/sec-scroll', 'secrets_scroll')):
            b = json.loads(T['files'].get(key, b'[{}]'))
            if [x.get('id') for x in b] != [page]: f.append('%s is not the %s page' % (key, page))
            sec, pid = key.split('/')
            if secs.get(sec, {}).get('pages', [{}])[0].get('id') != pid: f.append('Scroll is not first in %s' % sec)
        for k in ('"wallet_scroll" ->', '"secrets_scroll" ->', '"vault_page" ->'):
            if k not in T['sec']: f.append('SectionScreen does not dispatch %s' % k)
        if 'fragments.size == 1 && others.isNotEmpty()' not in T['sec']: f.append('a page with notes above its fragment drops the fragment')
        for k in ('WalletIdsTab(', 'WalletCardView(', 'TransferCard(', 'DetailsBar('):
            if k not in T['scroll']: f.append('the scroll does not draw with the wallet %s' % k)
        if 'LocalWalletMasked provides true' not in T['scroll'] or '••••••' not in T['parts']: f.append('values are not masked')
        for name, text in [('build.json sections', json.dumps(ui['sections'], ensure_ascii=False)), ('screens', T['screens']), ('scroll', T['scroll'])] + \
                          [(k, v.decode()) for k, v in T['files'].items() if k.split('/')[-1].startswith(('id-', 'pay-', 'sec-'))]:
            if re.search(r'\b(?:\d[ -]?){13,19}\b|\b[A-Z]{2}\d{2}(?: ?[A-Z0-9]{4}){3,}', text): f.append('%s holds a card or account number' % name)
    return f

TITLES = {'V1': 'the Vault page is ID | Pay | Secrets and every former page and link is still reached', 'V2': 'every field keeps a home', 'V3': 'Scroll pages draw the shared wallet renderers, masked, no numbers'}
fails = 0
for n, t in TITLES.items():
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r[:6])))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
ren = lambda t: t['bj']['ui']['renamed']
sec = lambda t, i: next(s for s in t['bj']['ui']['sections'] if s['id'] == i)
rep = lambda k, a, b: (lambda t: t.__setitem__(k, t[k].replace(a, b)))
mut('money is not renamed', 'V1', lambda t: ren(t)['sections'].pop('money'))
mut('an old PayCards link is dropped', 'V1', lambda t: ren(t)['pages'].pop('id/acct-cards'))
mut('a Secrets page is dropped', 'V1', lambda t: sec(t, 'secrets')['pages'].pop(1))
mut('the Pay Cards file changes', 'V1', lambda t: t['files'].__setitem__('pay/paycards', b'[]'))
mut('the Vault order changes back', 'V1', lambda t: t['bj']['ui']['bottom_nav_paging']['pages'][2].reverse())
mut('an ID path loses its place on the card', 'V2', lambda t: t.__setitem__('vcards', t['vcards'].replace('"%s"' % t['fx']['card_paths'][0], '"x"')))
mut('VCards draws one card instead of the tab', 'V2', lambda t: t['files'].__setitem__('id/id-vcards', b'[{"kind":"vcard","id":"id-es"}]'))
mut('the VCards tab loses the ID cards', 'V2', rep('vtab', 'VCards.ids(declaration, served)', 'emptyList()'))
mut('the declaration loses the Brasil card', 'V2', rep('vcards', '"id": "id-br"', '"id": "br"'))
mut('Autocomplete loses its former content', 'V1', lambda t: t['files'].__setitem__('id/autocomplete/autocomplete-vault', b'[]'))
mut('Wallet is no longer drawn by All', 'V1', lambda t: ren(t)['pages'].__setitem__('id/wallet', 'id/ids'))
mut('the autofill cards pick some keys', 'V2', rep('screens', 'card.keys().asSequence().map', 'listOf("label").map'))
mut('a Scroll page is not first', 'V3', lambda t: sec(t, 'pay')['pages'].reverse())
mut('the app stops drawing the scroll', 'V3', rep('sec', '"wallet_scroll" ->', '"x" ->'))
mut('a fragment under a note is dropped again', 'V3', rep('sec', 'fragments.size == 1 && others.isNotEmpty()', 'false'))
mut('values are shown unmasked', 'V3', rep('scroll', 'LocalWalletMasked provides true', 'LocalWalletMasked provides false'))
mut('a card number in a page', 'V3', lambda t: t['files'].__setitem__('pay/pay-banks', b'"4111 1111 1111 1111"'))
mut('an account number in a screen', 'V3', rep('screens', 'AUTOFILL', 'LT12 3456 7890 1234 5678'))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
