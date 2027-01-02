#!/usr/bin/env bash
# Tester (#2536 #2537): field parity of Cloud Me's ID and Pay with the tree before (test/fixtures/id-pay-before-2536.json).
#   K1 pages    every former page is drawn by a declared page, or is the owner-ordered removal (the Account launch tab)
#   K2 records  every record of the removed wallet file browsers is on a card page, or was ordered off the wallet (home.retired)
#   K3 rows     ID is Docs (All, IDs, VCards, DD), Events, Records, Forms (Autocomplete, Autofill); every page is in exactly one row
#   K4 profiles Autocomplete is Spanish, Brazilian, Professional, Personal, Vault, each profile drawing every field of its card
#   K5 banks    every declared pay card is on All and on exactly one bank page
# Each check is mutated (planted defect) and must turn red. Static, python3 only.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
command -v python3 >/dev/null || { echo "FATAL: python3 missing"; exit 2; }
exec python3 -I - "$APP" <<'PY'
import copy, json, os, sys
app = sys.argv[1] + '/'
def rd(p): return open(app + p, encoding='utf-8').read()
def tree(root): return {os.path.relpath(os.path.join(r, f), app + root)[:-5]: json.load(open(os.path.join(r, f), encoding='utf-8')) for r, _, fs in os.walk(app + root) for f in fs if f.endswith('.json')}
W = '../ab_cloud-libs-shared/libs/wallet/src/commonMain/kotlin/com/diegonmarcos/superapp/wallet/'
T = {'bj': json.loads(rd('build.json')), 'fx': json.loads(rd('test/fixtures/id-pay-before-2536.json'))['pages'], 'files': tree('data/ui'), 'records': tree('data/files/wallet'),
     'wallet': json.loads(rd('../ac_cloud-wallet/app/src/main/assets/wallet.json')), 'vcards': json.loads(rd('../ab_cloud-libs-shared/libs/vcard/src/main/assets/vcards.json')),
     'screens': rd('app/src/main/java/com/diegonmarcos/cloudme/VaultScrollScreens.kt'), 'scroll': rd(W + 'WalletScroll.kt'), 'model': rd(W + 'WalletModel.kt'),
     'filters': rd(W + 'WalletFilters.kt'), 'pay': rd(W + 'WalletPayUi.kt')}

PROFILES = {'es': 'id-es', 'br': 'id-br', 'professional': 'professional', 'personal': 'personal'}
EVENTS = {'tickets': 'id-tickets', 'bookings': 'id-bookings', 'passes': 'id-passes', 'cal': 'id-cal'}
# former page -> the page that draws it now; a former page not listed must still be itself
MOVED = {'id/ids': 'id/ids', 'id/wallet': 'id/id-scroll', 'id/id-events': 'id/id-tickets', 'id/acct-ids': 'id/ids', 'id/id-vcards': 'id/id-vcards',
         'id/autocomplete': 'id/autocomplete/autocomplete-vault', 'id/vault-repo': 'cfg-infra/vault-repo', 'id/id-scroll': 'id/id-scroll'}
REDRAWN = {'id/ids': 'ids', 'id/id-scroll': 'all', 'id/id-vcards': 'vcards', 'id/id-tickets': 'tickets'}   # page -> its wallet_scroll page
OWNER_REMOVED = {'id/account'}

def scroll(T, key):
    return [b.get('page') for b in T['files'].get(key, []) if b.get('id') == 'wallet_scroll']
def sec(T, i): return next(s for s in T['bj']['ui']['sections'] if s['id'] == i)
def declared(T, key):
    parts = key.split('/'); ps = sec(T, parts[0]).get('pages', [])
    for c in parts[1:]:
        n = next((p for p in ps if p['id'] == c), None)
        if n is None: return False
        ps = n.get('pages', [])
    return True
def rows(T, i): return {g['id']: g['pages'] for g in sec(T, i).get('groups', [])}

def check(n, T):
    f = []
    if n == 'K1':
        for key, was in T['fx'].items():
            if key in OWNER_REMOVED:
                if declared(T, key): f.append('%s was ordered off and is declared again' % key)
                continue
            to = MOVED.get(key, key)
            if not declared(T, to) or to not in T['files']: f.append('%s: its page %s is not declared or has no file' % (key, to)); continue
            if to in REDRAWN:
                if scroll(T, to) != [REDRAWN[to]]: f.append('%s: %s is not the %s card page' % (key, to, REDRAWN[to]))
            elif T['files'][to] != was: f.append('%s: %s draws other blocks' % (key, to))
        if 'AccountUiPage("personal", "ids")' not in T['screens'] or not T['files'].get('id/ids', [{}])[0].get('title'): f.append('the hand-typed account IDs have no toggle on ID > IDs')
    elif n == 'K2':
        w = T['wallet']; by = {name: {c['id'] for c in w.get(name, [])} for name in ('ids', 'docs', 'passes', 'tickets', 'bookings', 'cards', 'vcards')}
        retired = set(w['home']['retired'])
        where = {'ids/id': 'ids', 'ids/doc': 'docs', 'events/passes': 'passes', 'events/tickets': 'tickets', 'events/bookings': 'bookings', 'pay': 'cards', 'vcards': 'vcards'}
        for path, rec in T['records'].items():
            name = next((v for k, v in where.items() if path.startswith(k + '/')), None)
            if name is None: f.append('record %s is in no known folder' % path); continue
            if name == 'vcards' and rec['id'] in retired: continue   # #2528 ordered off the wallet
            if rec['id'] not in by[name]: f.append('record %s is on no card page' % rec['id'])
            if name == 'passes' and '"%s"' % rec['kind'] not in T['filters']: f.append('pass %s (%s) is not a pass kind' % (rec['id'], rec['kind']))
        for k in ('eventCards(cards, page)', 'WalletCalendarView(', 'WalletIdsTab(', 'DocumentEntry(', 'VcardEntry(', 'EventEntry(it, actions)'):
            if k not in T['scroll']: f.append('the scroll no longer draws %s' % k)
    elif n == 'K3':
        g = rows(T, 'id')
        if g.get('id-docs') != ['id-scroll', 'ids', 'id-vcards', 'due-diligence']: f.append('ID · Docs is %s' % g.get('id-docs'))
        if g.get('id-forms') != ['autocomplete', 'acct-autocomplete']: f.append('ID · Forms is %s' % g.get('id-forms'))
        if g.get('id-events') != list(EVENTS.values()): f.append('ID · Events is %s' % g.get('id-events'))
        for page, pid in EVENTS.items():
            if scroll(T, 'id/' + pid) != [page] or not declared(T, 'id/' + pid): f.append('Events has no %s page' % page)
        if [p['id'] for p in sec(T, 'id')['pages'] if p['id'] == 'due-diligence' and [c['id'] for c in p.get('pages', [])] == ['dd-shareholder', 'personal-dd']] != ['due-diligence']: f.append('DD lost its children')
        for s in ('id', 'pay'):
            named = [x for r in rows(T, s).values() for x in r]
            if sorted(named) != sorted(p['id'] for p in sec(T, s)['pages']): f.append('%s: a page is in no row or in two' % s)
    elif n == 'K4':
        kids = [p['id'] for p in next((p for p in sec(T, 'id')['pages'] if p['id'] == 'autocomplete'), {}).get('pages', [])]
        if kids != ['autocomplete-' + k for k in list(PROFILES) + ['vault']]: f.append('Autocomplete children are %s' % kids)
        known = {c['id'] for c in T['vcards']['cards'] + T['vcards']['ids']}
        for k, card in PROFILES.items():
            if scroll(T, 'id/autocomplete/autocomplete-' + k) != ['card:' + card] or card not in known: f.append('profile %s does not draw the card %s' % (k, card))
        for k in ('card.titles.forEachIndexed', 'card.entries.map', 'card.name', 'face.front.map', 'face.back.forEach', 'face.blood', 'face.mrz.forEachIndexed'):
            if k not in T['model']: f.append('the rows of a card lost %s' % k)
        if 'VcardEntry(it, served?.text, actions, opened = true)' not in T['scroll']: f.append('a profile page does not open its rows')
    elif n == 'K5':
        cards = T['wallet']['cards']
        pages = {b[0][len('bank:'):]: p['id'] for p in sec(T, 'pay')['pages'] for b in [scroll(T, 'pay/' + p['id'])] if b and b[0].startswith('bank:')}
        banks = [p for p in sec(T, 'pay')['pages'] if (scroll(T, 'pay/' + p['id']) or [''])[0].startswith('bank:')]
        if len(banks) != len(pages): f.append('two pages draw one bank')
        for c in cards:
            if c['tagline'].split(' · ')[0] not in pages: f.append('card %s is on no bank page' % c['id'])
        # the declared cards are the owner's Revolut ones; the Wise and Santander pages stay, empty until the owner's own cards sync
        if not any(c['tagline'].split(' · ')[0] == 'Revolut' for c in cards): f.append('the page of Revolut has no card')
        if any(c['tagline'].split(' · ')[0] != 'Revolut' for c in cards): f.append('a card the owner does not hold is declared')
        if sorted(pages) != ['Revolut', 'Santander', 'Wise']: f.append('the bank pages are %s' % sorted(pages))
        if scroll(T, 'pay/pay-scroll') != ['pay'] or 'if (bank != null) bankCards(cards, bank) else if (page == "pay") payCards(cards)' not in T['scroll']: f.append('All does not draw every card, or a bank page not its own')
        if 'payCards(cards).filter { bankOf(it) == bank }' not in T['pay'] or 'substringBefore(" · ")' not in T['pay']: f.append('a bank is not the tagline prefix')
    return f

TITLES = {'K1': 'every former ID and Pay page is still drawn, or was ordered off', 'K2': 'every wallet record of the removed browsers is on a card page',
          'K3': 'the rows are Docs, Events, Records, Forms and no page is in two', 'K4': 'the four profiles draw every field', 'K5': 'every card is on All and one bank page'}
fails = 0
for n, t in TITLES.items():
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r[:6])))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
rep = lambda k, a, b: (lambda t: t.__setitem__(k, t[k].replace(a, b)))
grp = lambda t, s, i: next(g for g in sec(t, s)['groups'] if g['id'] == i)['pages']
mut('the moved Repo viewer is lost', 'K1', lambda t: t['files'].pop('cfg-infra/vault-repo'))
mut('the Vault note changes', 'K1', lambda t: t['files'].__setitem__('id/autocomplete/autocomplete-vault', []))
mut('Wallet is not redrawn', 'K1', lambda t: t['files'].__setitem__('id/id-scroll', []))
mut('the Account IDs toggle is gone', 'K1', rep('screens', 'AccountUiPage("personal", "ids")', 'Nothing()'))
mut('a ticket leaves the declaration', 'K2', lambda t: t['wallet']['tickets'].pop(0))
mut('a pass kind is no longer a pass', 'K2', rep('filters', '"gym"', '"spa"'))
mut('All stops drawing the events', 'K2', rep('scroll', 'EventEntry(it, actions)', 'Unit'))
mut('an Events child is missing', 'K3', lambda t: grp(t, 'id', 'id-events').remove('id-passes'))
mut('DD is left in Forms', 'K3', lambda t: grp(t, 'id', 'id-forms').insert(0, grp(t, 'id', 'id-docs').pop()))
mut('a page is in two rows', 'K3', lambda t: grp(t, 'id', 'id-forms').append('ids'))
mut('a profile drops a field', 'K4', rep('model', 'face.mrz.forEachIndexed', 'emptyList<String>().forEachIndexed'))
mut('a profile draws another card', 'K4', lambda t: t['files']['id/autocomplete/autocomplete-es'][0].__setitem__('page', 'card:id-br'))
mut('a profile page is missing', 'K4', lambda t: next(p for p in sec(t, 'id')['pages'] if p['id'] == 'autocomplete')['pages'].pop(1))
mut('a card is on the wrong bank', 'K5', lambda t: t['wallet']['cards'][-1].__setitem__('tagline', 'Nowhere · Physical'))
mut('a bank page is missing', 'K5', lambda t: t['files'].pop('pay/pay-wise'))
mut('an invented Wise card is declared', 'K5', lambda t: t['wallet']['cards'].append(dict(t['wallet']['cards'][0], id='card_x', tagline='Wise · Virtual')))
mut('a bank page draws every card', 'K5', rep('pay', 'payCards(cards).filter { bankOf(it) == bank }', 'payCards(cards)'))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
