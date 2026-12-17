#!/usr/bin/env bash
# Tester (#2153, NEVER SIMPLIFY / rule 16): Cloud Me > Profile became exactly three top tabs (Connect, Repos, Sync), each feeding the next. A REORGANISATION: no data field and no action of the
# previous Profile (test/data/profile-before-3tabs-2153.json: its tree, every page file, its parity rows and renamed ids) may be lost; the old pages are tabs or DETAIL views opened from a row.
#   T1 shape    Profile declares exactly Connect, Repos, Sync as leaf tabs (no strip inside a tab); every detail names a declared tab, has a unique id and an existing page file
#   T2 pages    every page id of the previous Profile is still reachable: it is a tab, a detail view, or an old id that ui.renamed (declarative/<id> and me-profile/<id>) resolves to one
#   T3 fields   every data field of every previous page file is in the new tree: account_page keys, repo keys, repo family, secret markers, bodies, the 8 providers (id, label, icon, target), the fetch list, link pages
#   T4 actions  every action the previous screens drew is still drawn (test tags of Sync now, Deliver, Refresh, Fetch, Clone, Commit, Push ...) and the three tabs hold what the design says
#   T5 no rows  no strip, chip row or tab row is drawn inside Profile: ProfileTabs.kt uses none, and the Profile detail views are not AccountTab strips
#   T6 links    every page:me-profile/<id> in the sources that link into Cloud Me names a tab or a detail view, never a removed id
#   T7 sources  Connect lists Cloud Drive and the External drive as providers; both are declared sources; an unplugged drive reads "drive not connected"
#   T8 identity Connect opens with the identity card (You, Proved by, Evidence, Also known as); a successful drive read records the proof (names only); an unplugged drive proves nothing; JVM tests exist
#   T9 tabs     Connect = identity card, ONE provider list, details; Repos = You line, repo rows (Pull / Clone), details; Sync = You line, Sync all, Push changes back, targets with Sync, details; the flow hint under the strip
# Each check is mutated (planted defect) and must turn red. Static, python3 only.
set -u
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys, copy, os
root = sys.argv[1]; ME = root + '/ac_cloud-me/'; C = ME + 'app/src/main/java/com/diegonmarcos/cloudme/'
LIB = root + '/ab_cloud-libs-shared/libs/account/src/main/java/com/diegonmarcos/superapp/profile/'
def js(p): return json.load(open(p, encoding='utf-8'))
def rd(p): return open(p, encoding='utf-8').read()
fx = js(ME + 'test/data/profile-before-3tabs-2153.json')
T = {'bj': js(ME + 'build.json'), 'files': {}, 'tabs': rd(C + 'ProfileTabs.kt'), 'pages': rd(C + 'AccountPages.kt'), 'repos': rd(C + 'ConnectReposScreen.kt'), 'keys': rd(C + 'ConnectKeysScreen.kt'), 'sync': rd(C + 'SyncScreens.kt'),
     'ui': rd(root + '/ab_cloud-libs-shared/libs/account/src/main/java/com/diegonmarcos/superapp/profile/VaultSourceUi.kt'), 'vs': rd(root + '/ab_cloud-libs-shared/libs/account/src/main/java/com/diegonmarcos/superapp/profile/VaultSource.kt'), 'links': [], 'gradle': rd(ME + 'app/build.gradle'), 'scan': rd(C + 'ProfileScan.kt'), 'sections': rd(C + 'Sections.kt'), 'pl': rd(LIB + 'ProviderList.kt'), 'rows': rd(LIB + 'ProfileRows.kt'), 'idn': rd(LIB + 'ProfileIdentity.kt'), 'cw': rd(LIB + 'ConnectWays.kt'), 'run': rd(C + 'SyncRun.kt'), 'sec': rd(C + 'SectionScreen.kt'),
     'idtest': rd(root + '/ac_cloud-me/app/src/test/java/com/diegonmarcos/superapp/profile/ProfileIdentityTest.kt') if os.path.exists(root + '/ac_cloud-me/app/src/test/java/com/diegonmarcos/superapp/profile/ProfileIdentityTest.kt') else ''}
for dp, _, fs in os.walk(ME + 'data/ui/me-profile'):
    for f in fs:
        if f.endswith('.json'): T['files'][os.path.relpath(dp + '/' + f, ME + 'data/ui/me-profile')] = js(dp + '/' + f)
for base in ('z_archive/ac_cloud-account/app/src', 'z_archive/ac_cloud-account/build.json', 'ac_cloud-drive/app/src/main', 'ac_cloud-drive/build.json', 'aa_cloud-superapp/build.json', 'ac_cloud-me/app/src/main', 'ab_cloud-libs-shared/libs/fleet-endpoints/src/main', '1_cicd/src/data/nav-shape.json'):
    p = os.path.join(root, base); fl = [p] if os.path.isfile(p) else [os.path.join(d, f) for d, _, fs in os.walk(p) for f in fs if f.endswith(('.kt', '.json'))]
    for f in fl:
        for m in re.finditer(r'page:me-profile/([\w-]+)', rd(f)): T['links'].append((os.path.relpath(f, root), m.group(1)))
for f in ('ac_cloud-me/build.json',):
    for m in re.finditer(r'"me": "me-profile/([\w-]+)"', rd(root + '/' + f)): T['links'].append((f, m.group(1)))
# round 2 (owner order 2026-12-17): the Vault source selector is gone (all logins exist to find the repos; Cloud Drive is scanned over IPC); Mail, OpenRouter and Other left Connect for Sync > credentials
REMOVED_PAGES = {'connect-source': 'redundant Vault source selector'}
MOVED_PROVIDERS = {'openrouter', 'mail', 'other'}
def prof(bj): return next(s for s in bj['ui']['sections'] if s['id'] == 'me-profile')
def flat(ps):
    for p in ps:
        yield p; yield from flat(p.get('pages', []))
def dmap(bj): return {d['id']: d for d in prof(bj).get('details', [])}
def check(n, T):
    f = []; bj = T['bj']; pr = prof(bj); tabs = [p['id'] for p in pr['pages']]; det = dmap(bj); fl = T['files']; ren = bj['ui']['renamed']['pages']
    old_ids = [p['id'] for p in flat(fx['section']['pages'])]
    if n == 'T1':
        if tabs != ['connect', 'profile-repos', 'sync']: f.append('Profile tabs are %s, want connect, profile-repos, sync' % tabs)
        if [p['label'] for p in pr['pages']] != ['Connect', 'Repos', 'Sync']: f.append('tab labels differ')
        if any(p.get('pages') for p in pr['pages']): f.append('a tab holds a strip of its own')
        for t in tabs:
            if t + '.json' not in fl: f.append('tab %s has no page file' % t)
        ids = tabs + [d['id'] for d in pr.get('details', [])]
        for i in {i for i in ids if ids.count(i) > 1}: f.append('id %s is declared twice' % i)
        for d in pr.get('details', []):
            if d.get('tab') not in tabs: f.append('detail %s names tab %r' % (d['id'], d.get('tab')))
            if d['file'] + '.json' not in fl: f.append('detail %s has no page file %s' % (d['id'], d['file']))
            for k in ('label', 'icon', 'group'):
                if not d.get(k): f.append('detail %s has no %s' % (d['id'], k))
    elif n == 'T2':
        for i in old_ids:
            if i in REMOVED_PAGES:
                if i in det or i in tabs: f.append('removed page %s is still declared' % i)
                continue
            tgt = i if (i in tabs or i in det) else ren.get('me-profile/' + i)
            tgt = tgt.split('/')[-1] if tgt else None
            if tgt not in tabs and tgt not in det: f.append('old page %s is unreachable (resolves to %r)' % (i, tgt))
            elif i not in tabs and i not in det and ren.get('declarative/' + i, '').split('/')[-1] != tgt: f.append('old page:declarative/%s does not resolve to %s' % (i, tgt))
    elif n == 'T3':
        got = {}
        for k, b in fl.items():
            for blk in b:
                if blk.get('id') == 'account_page': got[blk['page']] = k
        # every account_page key the old Profile drew: the old key itself, or the keys its second strip split into
        want = {'signin': 1, 'signin_settings': 1, 'drive': 1, 'drift': 1, 'drift_files': 1, 'drift_working': 1, 'drift_diff': 1, 'push': 1, 'import_configs': 1,
                'health_connections': 1, 'health_apps': 1, 'health_endpoints': 1, 'activity': 1, 'fleet_data': 1, 'signin_hub': 1}
        for k in want:
            if k not in got: f.append('account page %s is on no Profile page file' % k)
            elif '"%s" ->' % k not in T['pages']: f.append('AccountPages has no branch for %s' % k)
        if '"signin_hub" ->' not in T['pages'] or 'AuthProvidersPage(' not in T['pages'] or 'ProfileScan.Provider' not in T['tabs'] and 'rememberScan(' not in T['tabs']: f.append('the Sign-in providers list is not the Connect list with a per-provider sign-in view')
        old = fx['files']
        c = fl.get('connect.json', [{}])[0]; op = old['connect/connect-signin/connect-signin-providers.json']
        newp = {p['id']: p for p in c.get('providers', [])}
        if [p['id'] for p in c.get('providers', [])][:2] != ['cloud-drive', 'external-drive']: f.append('the two drives are not the first providers')
        for l in op[1]['links']:
            q = newp.get(l['id'])
            if l['id'] in MOVED_PROVIDERS:
                m = {x['id']: x for x in fl.get('sync.json', [{}])[0].get('credentials', [])}.get(l['id'])
                if not m or m.get('label') != l['label'] or m.get('icon') != l['icon']: f.append('provider %s did not move to Sync > credentials with its label and icon' % l['id'])
                continue
            if not q: f.append('provider %s is gone' % l['id']); continue
            for k in ('label', 'icon'):
                if q.get(k) != l[k]: f.append('provider %s %s changed' % (l['id'], k))
            if q.get('target') != l['target'].replace('connect-signin-hub', 'connect'): f.append('provider %s target changed' % l['id'])
        if set(newp) != {'cloud-drive', 'external-drive', 'cloudflare', 'cloud-authelia', 'github', 'gitea', 'google'}: f.append('the Connect list is not the real identity providers: %s' % sorted(newp))
        if "The sign-in, its sessions and its settings run in Cloud Me (the sign-in owner); Cloud Account links here and answers the other apps' grants from Cloud Me." not in c.get('body', ''): f.append('the Sign-in note text is gone from the Connect tab')
        if 'connect/connect-source.json' in fl: f.append('the Vault source page file is still there')
        if c.get('provider_source') != op[1]['provider_source']: f.append('provider_source changed')
        o = old['connect/connect-repos.json'][0]; nw = fl.get('profile-repos.json', [{}])[0]
        for k in ('repo_prefix', 'skip_prefix', 'commit_message', 'section', 'page'):
            if nw.get(k) != o.get(k): f.append('repos.json %s is %r, was %r' % (k, nw.get(k), o.get(k)))
        o = old['sync/sync-now.json'][0]; nw = fl.get('sync.json', [{}])[0]
        for k in ('secret_markers', 'body'):
            if nw.get(k) != o.get(k): f.append('sync.json %s changed' % k)
        for rel in ('connect/connect-repos.json', 'connect/connect-keys.json', 'sync/sync-drift.json', 'connect/connect-signin/connect-signin-way.json', 'connect/connect-signin/connect-signin-settings.json',
                    'connect/connect-drive/connect-drive-setup.json', 'connect/connect-drive/connect-git.json', 'connect/connect-drive/connect-rclone.json', 'connect/connect-drive/connect-fuse.json', 'connect/connect-drive/connect-fsync.json', 'sync/sync-activity.json'):
            if fl.get(rel) != old[rel]: f.append('page file %s differs from the previous version' % rel)
        # the old Sync > Health (Connections, Apps, Endpoints), Drift (Files, Working, Diff), Sync now (Push, Import configs), Activity (Fleet Data) were second strips: each is a view now
        for k in ('sync/sync-health.json',): 
            if fl.get(k, [{}])[0].get('page') != 'health_connections': f.append('Health Connections is not its own view')
    elif n == 'T4':
        t = T['tabs'] + T['sync'] + T['repos'] + T['keys']
        for tag in ('me:sync-now:run', 'me:sync:token', 'me:sync-drift:refresh', 'me:connect-keys:fetch', 'me:connect-keys:clone-missing', 'me:connect-keys:clone:', 'me:connect-repos:commit:', 'me:connect-repos:push:', 'me:connect-repos:refresh:', 'me:connect-repos:message'):
            if tag not in t: f.append('the action %s is gone' % tag)
        for k in ('SyncRun.Scope(', 'Fleet token → Cloud C3 Webserver', 'extapp:cloud-c3-webserver', 'SyncReports.overview(', 'DetailMenus(details, "sync"', '"Secrets"', '"Configs"', 'Credentials to sync'):
            if k not in T['tabs']: f.append('the Sync tab lost %s' % k)
        for k in ('rememberScan(', 'IdentityCard(', 'DetailMenus(details, "connect"', 'IDs by provider'):
            if k not in T['tabs']: f.append('the Connect tab lost %s' % k)
        for k in ('ReposView.groups(', 'DetailMenus(details, "repos"', '"connect-repos"'):   # #2172 the Details card became toolbar menus (DetailMenus), the groups come from ReposView
            if k not in T['tabs']: f.append('the Repos tab lost %s' % k)
        if '"connect_repos" ->' not in T['sec'] or 'ConnectReposScreen(' not in T['sec']: f.append('the Repo state (commit, push) view is not hosted')
        if 'ProfileDetailView(' not in T['tabs'] or 'Back to' not in T['tabs']: f.append('a detail view has no Back row')
    elif n == 'T5':
        for nm in ('tabs', 'pl', 'rows'):
            if re.search(r'NavBarTopSecondRow|PageTabs|TabRow|FilterChip|FlowRow|AssistChip|KitChip', T[nm]): f.append('%s draws a strip or chip row' % nm)
        for k, pg in {'drift': 'drift', 'health_connections': 'x', 'activity': 'x'}.items():
            m = re.search(r'"%s" ->[^\n]*' % k, T['pages']); 
            if m and 'Tabbed(' in m.group(0): f.append('Profile view %s is a Tabbed strip' % k)
        a = T['pages'].index('"drift" ->'); b = T['pages'].index('"signin_hub"')
        if 'Tabbed(' in T['pages'][a:b] or 'AccountTab(' in T['pages'][a:b]: f.append('a Profile detail view still draws a strip')
        if 'Tabbed(' in T['sync']: f.append('SyncScreens draws a strip')
    elif n == 'T6':
        ok = set(tabs) | set(det)
        for src, i in T['links']:
            if i not in ok: f.append('%s links page:me-profile/%s, which is not a tab or a detail view' % (src, i))
    elif n == 'T7':
        kinds = [x['kind'] for x in bj['ui']['account']['vault']['sources']]
        for k in ('git_clone', 'drive_mount', 'external_drive'):
            if k not in kinds: f.append('source %s is not declared' % k)
        sc = T['scan']
        if 'client.listRepos()' not in sc or 'client.remoteOf(' not in sc: f.append('the drives are not scanned over Cloud Drive\'s IPC door')
        if 'fun driveProviderOf(' not in sc or 'VOLUME_STORE' not in sc: f.append('volumes are not split into Cloud Drive and External drive')
        if 'removable + shared storage' not in sc: f.append('the External drive is not labelled as removable + emulated shared storage')
        if 'Cloud Drive is not installed' not in sc or 'not answering' not in sc: f.append('an absent Cloud Drive is not reported')
        for nm in ('tabs', 'idn'):
            if re.search(r'OpenDocumentTree|rememberLauncherForActivityResult|Pick folder|Pick the Cloud Drive', T[nm]): f.append('%s still asks the user to pick a folder' % nm)
        if re.search(r'VaultSourcePage|connect-source', T['tabs'] + T['pages']): f.append('the Vault source view is still reachable')
    elif n == 'T8':
        idn = T['idn']; cw = T['cw']; sc = T['scan']
        for k in ('Proved by', 'Evidence', 'Also known as', 'Nothing has identified you yet'):
            if k not in idn: f.append('the identity card lost "%s"' % k)
        if 'ProfileIdentity.recordOwners(' not in sc or 'log.replace(f.id' not in sc: f.append('the scan does not record who the repos came from (drive owners, forge login)')
        if 'fun remoteOwner(' not in T['vs']: f.append('the repo owner is not read from the folder\'s git remote')
        if 'if (reachable[family] != true) return@flatMap emptyList<Proof>()' not in idn: f.append('an unplugged drive can still prove an identity')
        if re.search(r'token|secret|password', re.sub(r'(?s)/\*.*?\*/|//[^\n]*', '', re.search(r'data class DriveProof.*?fun decode', idn, re.S).group(0)), re.I): f.append('the drive proof carries something that is not a name')
        if 'IdentityCard(card' not in T['tabs'] or T['tabs'].index('IdentityCard(card') > T['tabs'].index('IDs by provider'): f.append('the identity card is not on top of the provider list')
        if not T['idtest'] or 'fun a_drive_read_proves_the_owner' not in T['idtest'] or 'fun an_unplugged_pendrive_proves_nothing' not in T['idtest'] or 'fun repos_found_over_ipc_identify_the_owner' not in T['idtest']: f.append('the identity unit tests are missing')
    elif n == 'T9':
        t = T['tabs']
        for k in ('YouLine(tick = tick', '"Refresh repos"', '"Source: $filter"', '"Pull"', '"Clone"', 'ReposView.groups('):
            if k not in t: f.append('the Repos tab lost %s' % k)
        for k in ('"Sync all"', '"Dry run"', '"Push changes back"', '"Pull only"', 'Apps · secrets and configs', 'SyncRun.Scope(', 'open("sync-report")', 'open("sync-app:"'):
            if k not in t: f.append('the Sync tab lost %s' % k)
        if t.count('YouLine(tick = tick') < 2: f.append('Repos and Sync do not both open with the You line')
        if 'Connect proves who you are → Repos lists your repos → Sync puts them on this phone' not in t: f.append('the flow hint is gone')
        if 'data class Scope(' not in T['run']: f.append('SyncRun has no per-row scope')
        for k in ('fun ProfileRow(', 'onOpen', 'action'):
            if k not in T['rows']: f.append('ProfileRow lost %s' % k)
    elif n == 'T10':
        g = T['gradle']; sc = T['sections']
        if "bare.remove('details')" not in g: f.append('the details are baked into UI_SECTIONS_B64 (javac caps the constant at 64KB)')
        if "'details.json'" not in g or 'details.json' not in sc: f.append('the details are not written to, and read from, the details.json asset')
        if "UI_SECTIONS_B64" in sc and 'ui.sections' in sc and 'BuildConfig.UI_SECTIONS_B64' in sc and 'optJSONArray("details")' in sc: f.append('Sections still reads details from the baked blob')
        if "d.tab in (s.pages" not in g or 'has no data/ui/' not in g: f.append('app/build.gradle does not check a detail names a tab and has its page file')
        if "(sec.details ?: [])" not in g: f.append('ui.renamed cannot name a detail view')
    return f
TITLES = {'T1': 'Profile is exactly Connect, Repos, Sync (leaf tabs); every detail is declared with its file', 'T2': 'every page of the previous Profile is reachable (tab, detail or resolved old id)', 'T3': 'every data field of the previous Profile is in the new tree',
          'T4': 'every action of the previous screens is still drawn and the tabs hold their lists', 'T5': 'no strip, chip row or tab row inside Profile', 'T6': 'nothing links to a removed id', 'T7': 'Cloud Drive and the External drive are providers, an unplugged drive says so', 'T8': 'the identity card, the drive proof, an unplugged drive proves nothing', 'T9': 'the three tabs hold their lists: You line, rows, actions, details, flow hint', 'T10': 'details stay out of the baked sections blob (asset details.json) and are checked at build time'}
fails = 0
for n, t in TITLES.items():
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r[:6])))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
P = lambda t: prof(t['bj'])
rep = lambda k, a, b: (lambda t: t.__setitem__(k, t[k].replace(a, b)))
mut('a fourth tab', 'T1', lambda t: P(t)['pages'].append({'id': 'x', 'label': 'X', 'icon': 'sync'}))
mut('a tab nests a strip', 'T1', lambda t: P(t)['pages'][0].__setitem__('pages', [{'id': 'y', 'label': 'Y'}]))
mut('tabs swap', 'T1', lambda t: P(t)['pages'].reverse())
mut('a detail file is lost', 'T1', lambda t: t['files'].pop('connect/connect-keys.json'))
mut('a detail is dropped', 'T2', lambda t: P(t).__setitem__('details', [d for d in P(t)['details'] if d['id'] != 'connect-signin-way']))
mut('an old id stops resolving', 'T2', lambda t: t['bj']['ui']['renamed']['pages'].pop('me-profile/connect-signin-hub'))
mut('Rclone is dropped', 'T2', lambda t: P(t).__setitem__('details', [d for d in P(t)['details'] if d['id'] != 'connect-rclone']))
mut('a provider is dropped', 'T3', lambda t: t['files']['connect.json'][0]['providers'].pop(2))
mut('a provider target changes', 'T3', lambda t: t['files']['connect.json'][0]['providers'][2].__setitem__('target', 'page:me-profile/sync'))
mut('the repo family is lost', 'T3', lambda t: t['files']['profile-repos.json'][0].pop('repo_prefix'))
mut('the secret markers are lost', 'T3', lambda t: t['files']['sync.json'][0].pop('secret_markers'))
mut('a fetch kind is lost', 'T3', lambda t: t['files']['connect/connect-keys.json'][0]['fetch'].pop())
mut('Fleet Data has no branch', 'T3', rep('pages', '"fleet_data" ->', '"fleet_data-x" ->'))
mut('Push is not a view', 'T3', lambda t: t['files'].__setitem__('sync/sync-push.json', [{'kind': 'fragment', 'id': 'account_page', 'page': 'nope'}]))
mut('the Sync now action is gone', 'T4', rep('tabs', 'me:sync-now:run', 'x'))
mut('the Deliver action is gone', 'T4', rep('tabs', 'extapp:cloud-c3-webserver', 'x'))
mut('Clone missing is gone', 'T4', rep('keys', 'me:connect-keys:clone-missing', 'x'))
mut('Connect loses the list', 'T4', rep('tabs', 'rememberScan(', 'x('))
mut('a detail has no Back', 'T4', rep('tabs', 'Back to', 'Go'))
mut('a chip row is added', 'T5', lambda t: t.__setitem__('tabs', t['tabs'] + '\nFlowRow {}'))
mut('Drift is a strip again', 'T5', rep('pages', '"drift" -> SyncDriftEngine(decl)', '"drift" -> Tabbed(listOf(AccountTab("a", "A") { SyncDriftEngine(decl) }))'))
mut('a link names a removed id', 'T6', lambda t: t['links'].append(('ac_cloud-drive/build.json', 'connect-signin-hub')))
mut('the external drive source is gone', 'T7', lambda t: t['bj']['ui']['account']['vault'].__setitem__('sources', t['bj']['ui']['account']['vault']['sources'][:2]))
mut('the drives are scanned by a picker again', 'T7', lambda t: t.__setitem__('tabs', t['tabs'] + ' OpenDocumentTree'))
mut('the IPC scan is gone', 'T7', rep('scan', 'client.remoteOf(', 'x('))
mut('an absent Cloud Drive is not reported', 'T7', rep('scan', 'Cloud Drive is not installed', 'ok'))
mut('the vault source returns', 'T7', lambda t: t.__setitem__('tabs', t['tabs'] + ' connect-source'))
mut('the identity card loses Proved by', 'T8', rep('idn', '"Proved by"', '"By"'))
mut('the scan stops recording the owners', 'T8', rep('scan', 'ProfileIdentity.recordOwners(', 'x('))
mut('an unplugged drive can prove', 'T8', rep('idn', 'if (reachable[family] != true) return@flatMap emptyList<Proof>()', ''))
mut('the owner is not read from .git', 'T8', rep('vs', 'fun remoteOwner(', 'fun remoteOwnerX('))
mut('the identity card sinks below the list', 'T8', lambda t: t.__setitem__('tabs', t['tabs'].replace('IdentityCard(card', 'ZZ(card', 1) + 'IdentityCard(card'))
mut('the identity tests are lost', 'T8', lambda t: t.__setitem__('idtest', ''))
mut('the You line is gone from Repos', 'T9', rep('tabs', 'YouLine(tick = tick', 'x(tick = tick'))
mut('Sync all is gone', 'T9', rep('tabs', '"Sync all"', '"Go"'))
mut('Push changes back is gone', 'T9', rep('tabs', '"Push changes back"', '"Back"'))
mut('the flow hint is gone', 'T9', rep('tabs', 'Sync puts them on this phone', 'x'))
mut('the details are baked again', 'T10', rep('gradle', "bare.remove('details')", "bare.remove('x')"))
mut('details are read from the blob again', 'T10', rep('sections', 'details.json', 'x.json'))
mut('Dry run is gone', 'T9', rep('tabs', '"Dry run"', '"Look"'))
mut('Pull only is gone', 'T9', rep('tabs', '"Pull only"', '"Down"'))
mut('the report row is gone', 'T9', rep('tabs', 'open("sync-report")', 'x()'))
mut('Pull is gone', 'T9', rep('tabs', '"Pull"', '"x"'))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
