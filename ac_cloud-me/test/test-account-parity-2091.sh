#!/usr/bin/env bash
# Tester (#2091 P3, P7 parity, step 4): layout v5.1. Every one of Cloud Account's 43 pages (the pre-reduction tree, pinned in test/data/account-ui-before-step4-2091.json) lands in Cloud Me (or stays in Cloud Account as About), nothing of
# Cloud Account, Cloud Me or Cloud Drive's Configs is removed, and the Connect tree, providers and links are what the design declares.
#   P1 coverage  every Account leaf page of the pre-reduction tree (the fixture) has exactly one ui.account_parity row, no row names an unknown page, and that page list equals the pre-2091 baseline
#   A  reduced   (#2091 step 4) z_archive/ac_cloud-account/build.json::ui is the link (connect/cloud-me) plus Configs General | Perms | About: no other page is declared there any more; test-account-fields-2091.sh proves each of them is Cloud Me's
#   P2 target    the row's Cloud Me page is declared and its file exists (native_existing: declared; account_about: Account still declares configs/about)
#   P3 carried   native = a single account_ui fragment on a real account-ui leaf (config/repos: connect_repos); native_page = a single account_page fragment whose key and sub-page exist in AccountPages.kt; open_account = a tile extapp:cloud-account/<section>/<page> (link_grid, or the fragment's `links`)
#   P4 kept      every pre-2091 Cloud Me section and page id, and every Cloud Drive Configs page, is still declared
#   C1 tree      Configs holds Devices (Mesh, Peer Control, Backup, Setup) and Profile > Connect (Sign-in, Repo keys, Repos, Drive connections > Git, Rclone, FUSE, Fsync) and Sync (Drift, Sync now, Health, Activity)
#   C2 providers the Sign-in > Providers page lists every provider of Cloud Account's Providers.kt in its order, Cloudflare One primary, Cloud-Authelia fallback
#   C3 links     Cloud Drive's ui.connect_link targets are Cloud Me pages; the repo family prefix equals Drive's repo_door.hold; hint_extras name section and page like Account's intent
#   C4 ID/Secrets Cloud Me ID and Secrets declare the Account vault pages; SectionScreen dispatches account_ui and connect_repos
#   N  native    (#2091 phase 4) none of the 43 rows is a link to Cloud Account any more: Sign-in, Drive connections and Fleet Data are Cloud Me's pages (native_page), About is the one page Cloud Account keeps
# Each check is then mutated (planted defect) and must turn red. Static, python3 only.
set -u
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys, copy, os
root = sys.argv[1]; ME = root + '/ac_cloud-me/'
def js(p): return json.load(open(p, encoding='utf-8'))
def rd(p): return open(p, encoding='utf-8').read()
T = {
 'bj': js(ME + 'build.json'), 'acct': {'ui': js(ME + 'test/data/account-ui-before-step4-2091.json')['ui']}, 'acct_now': js(root + '/z_archive/ac_cloud-account/build.json'), 'drive': js(root + '/ac_cloud-drive/build.json'),
 'ui': js(root + '/ab_cloud-libs-shared/libs/account-ui/account-ui.json'),
 'prov': rd(root + '/ab_cloud-libs-shared/libs/account/src/main/java/com/diegonmarcos/cloudaccount/hub/Providers.kt'),
 'sec': rd(ME + 'app/src/main/java/com/diegonmarcos/cloudme/SectionScreen.kt'),
 'buro': rd(ME + 'app/src/main/java/com/diegonmarcos/cloudme/BuroScreens.kt'),
 'pages_src': rd(ME + 'app/src/main/java/com/diegonmarcos/cloudme/AccountPages.kt') + rd(ME + 'app/src/main/java/com/diegonmarcos/cloudme/SyncScreens.kt'),
 'tabs_src': rd(ME + 'app/src/main/java/com/diegonmarcos/cloudme/ProfileTabs.kt'),
 'ids_src': rd(ME + 'app/src/main/java/com/diegonmarcos/cloudme/VaultScrollScreens.kt'),
 'acct_main': rd(root + '/z_archive/ac_cloud-account/app/src/main/java/com/diegonmarcos/cloudaccount/MainActivity.kt'),
 'base_acct': js(ME + 'test/data/account-pages-before-2091.json')['pages'], 'base_me': js(ME + 'test/data/me-pages-before-2091.json')['sections'],
 'base_drive': js(ME + 'test/data/drive-configs-before-2091.json')['configs_pages'], 'files': {},
}
for dp, _, fs in os.walk(ME + 'data/ui'):
    for f in fs:
        if f.endswith('.json'): T['files'][os.path.relpath(dp + '/' + f, ME)] = js(dp + '/' + f)

def leaves(sections):
    out = []
    def w(n, sec):
        for p in n.get('pages', []):
            if p.get('pages'): w(p, sec)
            else: out.append(sec + '/' + p['id'])
    for s in sections: w(s, s['id'])
    return out

def index(bj):
    """page id -> (section, nested file path, node) for every Cloud Me page, any depth"""
    idx = {}
    def w(n, sec, folder):
        for p in n.get('pages', []):
            idx[(sec, p['id'])] = (folder + '/' + p['id'] + '.json', p)
            if p.get('pages'): w(p, sec, folder + '/' + p['id'])
        for d in n.get('details', []):   # #2153 a section's detail views are pages too (opened from a row of a tab)
            idx[(sec, d['id'])] = ('data/ui/' + sec + '/' + d['file'] + '.json', d)
    for s in bj['ui']['sections']: w(s, s['id'], 'data/ui/' + s['id'])
    return idx

def check(n, T):
    f = []; bj = T['bj']; par = bj['ui']['account_parity']; idx = index(bj); rows = {k: v for k, v in par.items() if not k.startswith('_')}
    acc = leaves(T['acct']['ui']['sections'])
    uileaves = {l for s in T['ui']['sections'] for l in [x for x in (lambda r: r)([])]}
    def uil(sec):
        o = []
        def w(n):
            for p in n.get('pages', []):
                (w(p) if p.get('pages') else o.append(p['id']))
        w(next(s for s in T['ui']['sections'] if s['id'] == sec)); return o
    def blocks(me):
        sec, pg = me.split('/'); e = idx.get((sec, pg)); return None if not e else T['files'].get(e[0])
    if n == 'P1':
        if len(acc) != 43: f.append('Cloud Account has %d leaf pages, not 43' % len(acc))
        if sorted(acc) != sorted(T['base_acct']): f.append('Account pages differ from the baseline: %s' % sorted(set(acc) ^ set(T['base_acct'])))
        for a in acc:
            if a not in rows: f.append('%s has no parity row' % a)
        for k in rows:
            if k not in acc: f.append('parity row %s names no Account page' % k)
    elif n == 'A':
        live = leaves(T['acct_now']['ui']['sections']); ui = T['acct_now']['ui']
        if sorted(live) != sorted(['connect/cloud-me', 'sync/cloud-me-sync', 'configs/general', 'configs/perms', 'configs/about']): f.append('Cloud Account declares %s, want the Connect and Sync links plus Configs General | Perms | About' % sorted(live))
        if ui.get('bottom_nav') != ['connect', 'sync'] or ui.get('default_section') != 'connect': f.append('Cloud Account bar is %s default %s' % (ui.get('bottom_nav'), ui.get('default_section')))
        for k in ('account', 'fleet_alert', 'connect_link', 'configs_ui'):
            if k not in ui: f.append('ui.%s was removed from Cloud Account (the fleet wire keeps it)' % k)
    elif n == 'P2':
        for a, r in rows.items():
            if r['mode'] == 'account_about':
                if 'configs/about' not in acc or a != 'configs/about': f.append('%s: Account no longer keeps About' % a)
                continue
            sec, pg = r['me'].split('/')
            if (sec, pg) not in idx: f.append('%s -> %s is not declared in Cloud Me' % (a, r['me'])); continue
            if r['mode'] != 'native_existing' and idx[(sec, pg)][0] not in T['files']: f.append('%s -> %s has no page file %s' % (a, r['me'], idx[(sec, pg)][0]))
    elif n == 'P3':
        ex = {e['id']: e for e in bj['ui']['external_apps']}.get('cloud-account', {})
        if ex.get('hint_extras') != ['section', 'page']: f.append('external app cloud-account does not declare hint_extras [section, page]')
        for a, r in rows.items():
            if r['mode'] == 'native':
                b = blocks(r['me'])
                if not b or len(b) != 1: f.append('%s: %s is not a single fragment' % (a, r['me'])); continue
                b = b[0]
                if a == 'config/repos':
                    # #2153 the Repos detail view (Repo state, commit and push) hosts ConnectReposScreen: the shared configs/repos page below the Cloud Drive list
                    if b.get('id') != 'connect_repos' or (b.get('section'), b.get('page')) != ('configs', 'repos') or '"connect_repos" ->' not in T['sec']: f.append('%s: not the Repos detail over configs/repos' % a)
                elif b.get('id') != 'account_ui' or b.get('section') != r.get('ui_section') or b.get('page') != r.get('ui_page'): f.append('%s: fragment does not render account-ui %s/%s' % (a, r.get('ui_section'), r.get('ui_page')))
                if r.get('ui_page') not in uil(r.get('ui_section', 'personal')) : f.append('%s: account-ui has no leaf %s/%s' % (a, r.get('ui_section'), r.get('ui_page')))
            elif r['mode'] == 'native_merged' and r.get('ui_page') == 'ids':
                # #2536 the account IDs typed in by hand sit behind a toggle on ID > IDs, beside the Wallet's documents
                if not [x for x in blocks(r['me']) or [] if x.get('id') == 'wallet_scroll' and x.get('page') == 'ids' and x.get('title') == 'Account IDs']: f.append('%s: %s does not draw the IDs page with its Account IDs toggle' % (a, r['me']))
                if 'AccountUiPage("%s", "%s")' % (r.get('ui_section'), r.get('ui_page')) not in T['ids_src'] or '"wallet_scroll" -> WalletScrollScreen(' not in T['sec']: f.append('%s: the merged page does not render account-ui %s/%s' % (a, r.get('ui_section'), r.get('ui_page')))
                if r.get('ui_page') not in uil(r.get('ui_section', 'personal')): f.append('%s: account-ui has no leaf %s/%s' % (a, r.get('ui_section'), r.get('ui_page')))
            elif r['mode'] == 'native_merged':
                if not [x for x in blocks(r['me']) or [] if x.get('id') == 'iddd' and x.get('view') == 'paycards']: f.append('%s: %s does not draw the Pay Cards fragment' % (a, r['me']))
                if 'AccountUiPage("%s", "%s")' % (r.get('ui_section'), r.get('ui_page')) not in T['buro'] or '"iddd" -> IdddScreen(' not in T['sec']: f.append('%s: the merged page does not render account-ui %s/%s' % (a, r.get('ui_section'), r.get('ui_page')))
                if r.get('ui_page') not in uil(r.get('ui_section', 'personal')): f.append('%s: account-ui has no leaf %s/%s' % (a, r.get('ui_section'), r.get('ui_page')))
            elif r['mode'] == 'native_page':
                b = blocks(r['me'])
                if not b or len(b) != 1: f.append('%s: %s is not a single fragment' % (a, r['me'])); continue
                b = b[0]
                if b.get('id') == 'profile_tab' and r.get('account_page') == 'signin_hub':
                    # #2153 Sign-in providers is the Connect tab's ONE provider list (ProviderListRows); a row opens libs:account's AuthProvidersPage for that provider
                    if b.get('tab') != 'connect' or 'rememberScan(' not in T['tabs_src'] or 'AuthProvidersPage(' not in T['pages_src']: f.append('%s: the Connect tab does not draw the provider list' % a)
                elif b.get('id') != 'account_page' or b.get('page') != r.get('account_page'): f.append('%s: %s does not render account_page %s' % (a, r['me'], r.get('account_page')))
                if '"%s" ->' % r.get('account_page') not in T['pages_src']: f.append('%s: AccountPages.kt has no branch for %s' % (a, r.get('account_page')))
                if r.get('tab') and 'AccountTab("%s"' % r['tab'] not in T['pages_src']: f.append('%s: no sub-page %s in %s' % (a, r['tab'], r.get('account_page')))
            elif r['mode'] == 'open_account':
                b = blocks(r['me']) or []
                tg = [l.get('target') for x in b if x.get('kind') == 'link_grid' for l in x.get('links', [])] + [l.get('target') for x in b if x.get('kind') == 'fragment' for l in x.get('links', [])]
                if 'extapp:cloud-account/' + a not in tg: f.append('%s: %s holds no tile extapp:cloud-account/%s' % (a, r['me'], a))
    elif n == 'P4':
        for s, ids in T['base_me'].items():
            have = {sec_id for (sec_id, _) in idx}
            if bj['ui'].get('renamed', {}).get('sections', {}).get(s, s) not in have: f.append('Cloud Me section %s is gone' % s); continue   # #2529 money -> pay
            for i in ids:
                # #2403 a page that is gone as a page (Trackers and its two strips) lives on while ui.renamed names a live one for it
                to = tuple(bj['ui'].get('renamed', {}).get('pages', {}).get(s + '/' + i, '/').split('/', 1))
                if (s, i) not in idx and to not in idx: f.append('Cloud Me page %s/%s is gone' % (s, i))
        dp = [p['id'] for s in T['drive']['ui']['sections'] if s['id'] == 'configs' for p in s['pages']]
        for i in T['base_drive']:
            if i not in dp: f.append('Cloud Drive Configs page %s is gone' % i)
    elif n == 'C1':
        want = {'devices': ['devices-mesh', 'devices-peer-control', 'devices-backup', 'devices-setup']}
        for k, kids in want.items():
            e = idx.get(('declarative', k))
            if not e: f.append('declarative/%s is missing' % k); continue
            if [p['id'] for p in e[1].get('pages', [])] != kids: f.append('declarative/%s children are %s, want %s' % (k, [p['id'] for p in e[1].get('pages', [])], kids))
        # #2153 Profile = three leaf tabs; every old page is a tab or a detail view of one
        prof = [s for s in bj['ui']['sections'] if s['id'] == 'me-profile'][0]
        if any(p.get('pages') for p in prof['pages']): f.append('a Profile tab holds a strip of its own')
        det = {d['id']: d['tab'] for d in prof.get('details', [])}
        for i, tab in (('connect-signin-way', 'connect'), ('connect-signin-settings', 'connect'), ('connect-signin-provider', 'connect'), ('connect-drive-setup', 'profile-repos'), ('connect-git', 'profile-repos'), ('connect-rclone', 'profile-repos'), ('connect-fuse', 'profile-repos'), ('connect-fsync', 'profile-repos'),
                       ('connect-provider', 'connect'), ('sync-app', 'sync'), ('sync-report', 'sync'), ('connect-repos', 'profile-repos'), ('connect-keys', 'profile-repos'), ('sync-drift', 'sync'), ('sync-push', 'sync'), ('sync-import-configs', 'sync'), ('sync-health-connections', 'sync'), ('sync-health-apps', 'sync'), ('sync-health-endpoints', 'sync'), ('sync-activity', 'sync'), ('sync-fleetdata', 'sync')):
            if det.get(i) != tab: f.append('detail %s is not opened from the %s tab' % (i, tab))
        top = [p['id'] for s in bj['ui']['sections'] if s['id'] == 'me-profile' for p in s['pages']]
        if top != ['connect', 'profile-repos', 'sync']: f.append('Profile does not hold exactly Connect, Repos, Sync: %s' % top)
        if any(p['id'] == 'me-profile' for s in bj['ui']['sections'] if s['id'] == 'declarative' for p in s['pages']): f.append('Configs still nests a Profile page')
        # #2098 the Configs order is DECLARED (sections[declarative].page_order): the pages are exactly that list, and every
        # #2091 page keeps its place (Devices is the last of them; pages added later come after it)
        _dec = [s for s in bj['ui']['sections'] if s['id'] == 'declarative'][0]
        _ids = [p['id'] for p in _dec['pages']]; _ord = _dec.get('page_order') or []
        if _ids != _ord: f.append('Configs pages %s are not the declared page_order %s' % (_ids, _ord))
        _base = ['repos', 'android', 'desktop', 'c3', 'backup', 'fleet-configs', 'devices']
        if _ord[:len(_base)] != _base: f.append('Configs does not keep the #2091 pages in order ending with Devices before any later page: %s' % _ord)
        if bj['ui']['bottom_nav_paging']['names'] != ['Lnktree', 'Buro', 'Vault', 'Data', 'Configs', 'Profile'] or bj['ui']['bottom_nav'][-6:] != ['cfg-android', 'cfg-desktop', 'cfg-infra', 'me-connect', 'me-repos', 'me-sync']: f.append('the bottom nav is not Linktree, Buro, Vault, Data, Configs (Android, Desktop, Infra), Profile (Connect, Repos, Sync)')   # #2172
    elif n == 'C2':
        decl = re.findall(r'Provider\("([\w-]+)", "([^"]+)"', T['prov'][T['prov'].index('val CATALOG'):T['prov'].index('fun byId')])
        b = blocks('me-profile/connect') or [{}]
        pv = b[0].get('providers')
        if not pv: f.append('the Connect tab declares no provider list'); return f
        ids = [l['id'] for l in pv]
        # #2153 round 2: only real identity providers, the two drives first (scanned over IPC); Mail, OpenRouter and Other are credentials and live in Sync
        want = ['cloud-drive', 'external-drive', 'cloudflare', 'cloud-authelia', 'github', 'gitea', 'google']
        if ids != want: f.append('provider list %s is not %s' % (ids, want))
        sy = (blocks('me-profile/sync') or [{}])[0].get('credentials', [])
        if [c['id'] for c in sy] != ['openrouter', 'mail', 'other']: f.append('Sync does not carry the credentials Mail, OpenRouter, Other: %s' % [c['id'] for c in sy])
        known = dict(decl)
        for l in pv + sy:
            if l['id'] in known and l.get('name', l['label']) != known[l['id']] and not l['label'].startswith(known[l['id']]): f.append('provider %s is named %r, Providers.kt says %r' % (l['id'], l.get('name'), known[l['id']]))
        tag = {l['id']: l.get('tag') for l in pv}
        if tag.get('cloudflare') != 'primary' or tag.get('cloud-authelia') != 'fallback' or not tag.get('external-drive'): f.append('primary / fallback / external-drive tags are not declared')
    elif n == 'N':
        left = sorted(a for a, r in rows.items() if r['mode'] == 'open_account')
        if left: f.append('%d page(s) still open Cloud Account: %s' % (len(left), left))
        if len(rows) != 43: f.append('%d rows, not 43' % len(rows))
        native = [a for a, r in rows.items() if r['mode'] in ('native', 'native_page', 'native_existing', 'native_merged')]
        if len(native) != 42: f.append('%d native pages, want 42 (every page but About)' % len(native))
        for a in ('connect/hub', 'connect/signin', 'connect/settings', 'connect/drive', 'activity/fleetdata'):
            if rows.get(a, {}).get('mode') != 'native_page': f.append('%s is not a native page' % a)
        for k in ('signin_hub', 'signin', 'signin_settings', 'drive'):
            if '"%s" ->' % k not in T['pages_src']: f.append('AccountPages.kt has no branch for %s' % k)
        if 'FleetDataPage(FleetDataRouting.ACCOUNT' not in T['pages_src']: f.append('the Fleet Data page is not drawn natively')
    elif n == 'C3':
        cl = T['drive']['ui']['connect_link']['pages']
        for k, t in cl.items():
            m = re.fullmatch(r'page:([\w-]+)/([\w-]+)', t)
            if not m or (m.group(1), m.group(2)) not in idx: f.append('Drive link %s -> %s is not a Cloud Me page' % (k, t))
        b = (blocks('me-profile/profile-repos') or [{}])[0]; h = T['drive']['ui']['repo_door']['hold']
        if b.get('repo_prefix') != h['name_prefix'] or b.get('skip_prefix') != h['skip_archived_prefix']: f.append('repo family differs from Drive repo_door.hold')
        if not re.search(r'EXTRA_SECTION = "section"', T['acct_main']) or not re.search(r'EXTRA_PAGE = "page"', T['acct_main']): f.append('Account does not read section/page extras')
    elif n == 'C4':
        for s, want in (('id', ['ids', 'autocomplete', 'acct-autocomplete']), ('pay', ['paycards']), ('secrets', ['logins', 'acct-providers', 'acct-keys', 'acct-tokens', 'acct-grants', 'acct-entries', 'acct-import'])):
            for i in want:
                if (s, i) not in idx: f.append('%s/%s is not declared' % (s, i))
        grp = [g for sec in bj['ui']['sections'] if sec['id'] == 'secrets' for g in sec.get('groups', []) if g['id'] == 'sec-fleet']
        if not grp or set(grp[0]['pages']) != {'acct-providers', 'acct-keys', 'acct-tokens', 'acct-grants', 'acct-entries', 'acct-import'}: f.append('secrets group sec-fleet is wrong')
        for k in ('"account_ui" ->', '"connect_repos" ->'):
            if k not in T['sec']: f.append('SectionScreen does not dispatch %s' % k)
        if 'libs:repo-workspace' not in bj['modules']['app']['depends_on']: f.append('Cloud Me does not depend on libs:repo-workspace')
    return f

TITLES = {'P1': 'all 43 Account pages (pre-reduction fixture) have one parity row', 'A': 'Cloud Account is the Connect and Sync links plus About (Configs from the top bar), nothing else declared', 'P2': 'every row lands on a declared Cloud Me page with its file', 'P3': 'native pages render (account-ui, connect_repos, account_page), linked pages carry a deep-link tile',
  'P4': 'nothing of Cloud Me or Cloud Drive Configs was removed', 'C1': 'Profile is its own bottom-nav page after Configs (exactly Connect, Repos, Sync; every old page a tab or a detail view); Configs keeps Devices', 'C2': 'Sign-in > Providers lists every provider of Providers.kt', 'N': 'all 43 pages are native (none links to Cloud Account), About stays in Cloud Account', 'C3': 'Drive links, repo family and extras agree', 'C4': 'ID and Secrets take the Account vault pages'}
fails = 0
for n, t in TITLES.items():
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r[:6])))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
par = lambda t: t['bj']['ui']['account_parity']
mut('a parity row is dropped', 'P1', lambda t: par(t).pop('devices/diff'))
mut('Account declares a former page again', 'A', lambda t: t['acct_now']['ui']['sections'].append({'id': 'vault', 'pages': [{'id': 'ids'}]}))
mut('Account loses About', 'A', lambda t: [s['pages'].pop() for s in t['acct_now']['ui']['sections'] if s['id'] == 'configs'])
mut('Account loses the fleet wire declaration', 'A', lambda t: t['acct_now']['ui'].pop('account'))
mut('Account loses a page', 'P1', lambda t: t['acct']['ui']['sections'][0]['pages'].pop(0))
mut('a row points at an undeclared page', 'P2', lambda t: par(t)['connect/push'].__setitem__('me', 'declarative/nope'))
mut('a page file is missing', 'P2', lambda t: t['files'].pop('data/ui/me-profile/sync/sync-push.json'))
mut('About leaves Account', 'P2', lambda t: par(t)['configs/about'].__setitem__('me', 'declarative/nope') or par(t)['configs/about'].__setitem__('mode', 'native_existing'))
mut('Fleet Data has no branch', 'P3', lambda t: t.__setitem__('pages_src', t['pages_src'].replace('"fleet_data" ->', '"fleet_data-x" ->')))
mut('the Sign-in page has no branch', 'P3', lambda t: t.__setitem__('pages_src', t['pages_src'].replace('"signin_hub" ->', '"signin_hub-x" ->')))
mut('the Drive page has no branch', 'P3', lambda t: t.__setitem__('pages_src', t['pages_src'].replace('"drive" ->', '"drive-x" ->')))
mut('a Sign-in page renders another account page', 'P3', lambda t: t['files']['data/ui/me-profile/connect/connect-signin/connect-signin-way.json'][0].__setitem__('page', 'tokens'))
mut('a page is a link to Cloud Account again', 'N', lambda t: t['bj']['ui']['account_parity']['connect/drive'].__setitem__('mode', 'open_account'))
mut('Fleet Data is a link to Cloud Account again', 'N', lambda t: t['bj']['ui']['account_parity']['activity/fleetdata'].__setitem__('mode', 'open_account'))
mut('the Fleet Data page is drawn by nothing', 'N', lambda t: t.__setitem__('pages_src', t['pages_src'].replace('FleetDataPage(FleetDataRouting.ACCOUNT', 'Nothing(')))
mut('a Sign-in detail is dropped', 'C1', lambda t: [s['details'].pop(0) for s in t['bj']['ui']['sections'] if s['id'] == 'me-profile'])
mut('the account IDs toggle is gone', 'P3', lambda t: t.__setitem__('ids_src', t['ids_src'].replace('AccountUiPage("personal", "ids")', 'Nothing()')))
mut('the IDs page declares no toggle', 'P3', lambda t: t['files']['data/ui/id/ids.json'][0].pop('title'))
mut('a native page renders another account page', 'P3', lambda t: t['files']['data/ui/declarative/devices/devices-mesh.json'][0].__setitem__('page', 'tokens'))
mut('a native page has no branch', 'P3', lambda t: t.__setitem__('pages_src', t['pages_src'].replace('"mesh" ->', '"mesh-x" ->')))
mut('a sub-page is gone', 'P3', lambda t: t.__setitem__('pages_src', t['pages_src'].replace('AccountTab("bundle"', 'AccountTab("bundle-x"')))
mut('the Connect tab stops drawing the provider list', 'P3', lambda t: t.__setitem__('tabs_src', t['tabs_src'].replace('rememberScan(', 'x(')))
mut('a moved page is a link again', 'P3', lambda t: t['bj']['ui']['account_parity']['vault/tokens'].__setitem__('mode', 'open_account'))
mut('a native page renders the wrong leaf', 'P3', lambda t: t.__setitem__('buro', t['buro'].replace('AccountUiPage("personal", "cards")', 'AccountUiPage("personal", "ids")')))
mut('hint_extras dropped', 'P3', lambda t: [e.pop('hint_extras', None) for e in t['bj']['ui']['external_apps']])
mut('a Cloud Me page is removed', 'P4', lambda t: t['bj']['ui']['sections'][-3]['pages'].pop(0) if False else [s['pages'].pop(0) for s in t['bj']['ui']['sections'] if s['id'] == 'declarative'])
mut('a Drive Configs page is removed', 'P4', lambda t: [s['pages'].pop(1) for s in t['drive']['ui']['sections'] if s['id'] == 'configs'])
mut('Sync loses a page', 'C1', lambda t: [s['pages'].pop() for s in t['bj']['ui']['sections'] if s['id'] == 'me-profile'])
mut('a Profile tab holds a strip again', 'C1', lambda t: [s['pages'][0].__setitem__('pages', [{'id': 'x', 'label': 'X'}]) for s in t['bj']['ui']['sections'] if s['id'] == 'me-profile'])
mut('Devices after Profile', 'C1', lambda t: [s['pages'].reverse() for s in t['bj']['ui']['sections'] if s['id'] == 'declarative'])
mut('Profile is nested under Configs again', 'C1', lambda t: [s['pages'].append({'id': 'me-profile', 'label': 'Profile'}) for s in t['bj']['ui']['sections'] if s['id'] == 'declarative'])
mut('Connect and Sync swap', 'C1', lambda t: [s['pages'].reverse() for s in t['bj']['ui']['sections'] if s['id'] == 'me-profile'])
mut('Profile is not last on the bar', 'C1', lambda t: t['bj']['ui']['bottom_nav_paging']['names'].reverse())
mut('a provider is dropped', 'C2', lambda t: t['files']['data/ui/me-profile/connect.json'][0]['providers'].pop(5))
mut('Cloudflare not first', 'C2', lambda t: t['files']['data/ui/me-profile/connect.json'][0]['providers'].reverse())
mut('Drive link to a missing page', 'C3', lambda t: t['drive']['ui']['connect_link']['pages'].__setitem__('git', 'page:declarative/nope'))
mut('repo family drifts', 'C3', lambda t: t['files']['data/ui/me-profile/profile-repos.json'][0].__setitem__('repo_prefix', 'front-'))
mut('Secrets loses Tokens', 'C4', lambda t: [s['pages'].remove(p) for s in t['bj']['ui']['sections'] if s['id'] == 'secrets' for p in list(s['pages']) if p['id'] == 'acct-tokens'])
mut('SectionScreen drops connect_repos', 'C4', lambda t: t.__setitem__('sec', t['sec'].replace('"connect_repos" ->', '')))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
