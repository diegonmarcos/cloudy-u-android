#!/usr/bin/env bash
# Tester (#2172, NEVER SIMPLIFY): Cloud Me Profile is dense, Profile > Repos shows Private first (root cause of the empty Private table fixed), both tables fold, nothing is truncated, the
# "Details" block is gone with every item of it still reachable, Configs and Profile are broken out into bottom-nav pages, Profile > Repos has All | Cloud Me, and the repo viewers derive their
# sub-pages from the folders of the fetched tree, the repo names coming from ONE declaration. Static, python3 only; every check is mutated and must turn red.
#   R1 cause    the Public group no longer takes the shared row budget: no `limit`, `budget`, `take(` or "and N more" in the Repos tab; the groups come from ReposView.groups, Private first
#   R2 folds    Private open and Public folded by default (ReposView.openByDefault), each group header folds its rows; the rows are a lazy list (virtualised)
#   R3 details  no "Details" card on Connect, Repos or Sync; every declared detail view is still opened from a toolbar menu with the same tags; the three tabs pass their details
#   R4 dense    the rows are DenseRow (one line), the toolbar is DenseActions; no ProfileGroup card, no KitActionBar in the three tabs
#   R5 nav      the bar is Profile = Connect | Repos | Sync and Configs = Android | Desktop | Infra (pages, names), hosts are off the bar, every old Configs page is hosted once, Repos = All | Cloud Me
#   R6 repos    ui.cloud_me_repos declares the five repos once (repo + target + sections), build.gradle validates and writes the asset, the new Kotlin names no repo literally
#   R7 viewer   the viewer derives folders from the door's listing (RepoFolders), marks mapped sections without a folder, Cloud Drive's door lists a folder; the viewer pages exist
#   R8 tests    the JVM tests exist (Private first, folds, no truncation, Cloud Me filter, folders of a fixture tree)
set -u
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys, copy, os
root = sys.argv[1]; ME = root + '/ac_cloud-me/'; C = ME + 'app/src/main/java/com/diegonmarcos/cloudme/'
def rd(p): return open(p, encoding='utf-8').read()
def js(p): return json.load(open(p, encoding='utf-8'))
T = {'bj': js(ME + 'build.json'), 'tabs': rd(C + 'ProfileTabs.kt'), 'dense': rd(C + 'ProfileDense.kt'), 'repos': rd(C + 'CloudMeRepos.kt'), 'folders': rd(C + 'RepoFolders.kt'), 'screen': rd(C + 'RepoFoldersScreen.kt'),
     'sec': rd(C + 'SectionScreen.kt'), 'gradle': rd(ME + 'app/build.gradle'), 'door': rd(root + '/ac_cloud-drive/app/src/main/java/com/diegonmarcos/clouddrive/workspace/RepoDoor.kt'),
     'jvm': rd(ME + 'app/src/test/java/com/diegonmarcos/cloudme/ReposView2172Test.kt'), 'files': {},
     'src': rd(C + 'BuroRepoSource.kt'), 'loader': rd(C + 'BuroPackLoader.kt'), 'app': rd(C + 'App.kt'), 'sscr': rd(C + 'SecretsScreen.kt'), 'bscr': rd(C + 'BuroScreens.kt'), 'data': rd(C + 'BuroData.kt'),
     'jvm2': rd(ME + 'app/src/test/java/com/diegonmarcos/cloudme/BuroRepoSource2172Test.kt')}
for dp, _, fs in os.walk(ME + 'data/ui'):
    for f in fs:
        if f.endswith('.json'): T['files'][os.path.relpath(dp + '/' + f, ME + 'data/ui')] = js(dp + '/' + f)
def sec(bj, i): return next(s for s in bj['ui']['sections'] if s['id'] == i)
def flat(ps):
    for p in ps:
        yield p; yield from flat(p.get('pages', []))
def tab_src(t, name):
    a = t['tabs'].index('private fun %s(' % name); m = re.search(r'\n(?:private )?(?:internal )?(?:fun|val)\s|\n// ── ', t['tabs'][a + 10:]); return t['tabs'][a:a + 10 + (m.start() if m else len(t['tabs']))]
def check(n, T):
    f = []; bj = T['bj']; ui = bj['ui']; tabs = T['tabs']
    if n == 'R1':
        r = tab_src(T, 'ReposTab')
        for bad in ('limit', 'budget', '.take(', 'more: use the source filter'):
            if bad in r: f.append('the Repos tab still has %r (a shared row cap starved Private)' % bad)
        if 'ReposView.groups(' not in r: f.append('the Repos tab does not draw ReposView.groups')
        m = re.search(r'val ORDER = listOf\(([^)]*)\)', T['repos'])
        if not m or not m.group(1).split(',')[0].strip().endswith('PRIVATE'): f.append('Private is not first in ReposView.ORDER')
        if 'rows.filter { it.visibility == v }' not in T['repos']: f.append('a group does not take every row of its own visibility')
        if 'take(' in T['repos'].split('object ReposView')[1]: f.append('ReposView cuts a group')
        if '"limit"' in json.dumps(T['files'].get('me-profile/profile-repos.json', [])) or 'limit' in T['files'].get('me-profile/profile-repos.json', [{}])[0]: f.append('the Repos page file still declares a limit')
    elif n == 'R2':
        if 'fun openByDefault(v: ProfileScan.Visibility): Boolean = v != ProfileScan.Visibility.PUBLIC' not in T['repos']: f.append('Private is not open and Public folded by default')
        r = tab_src(T, 'ReposTab')
        if 'LazyColumn(' not in r or 'items(g.rows' not in r: f.append('the rows are not a lazy list')
        if 'DenseHeader(' not in r or 'onToggle' not in r or 'open = isOpen' not in r: f.append('a group header does not fold its rows')
        if 'if (isOpen) items(' not in r: f.append('a folded group still draws its rows')
        if 'verticalScroll' in r: f.append('the Repos tab scrolls a plain Column (not virtualised)')
    elif n == 'R3':
        code = re.sub(r'/\*.*?\*/|//[^\n]*', '', tabs, flags=re.S)
        for card in ('"Details"', 'DetailGroups', 'ProfileGroup('):
            if card in code: f.append('ProfileTabs still has %s' % card)
        for tb in ('connect', 'repos', 'sync'):
            if 'DetailMenus(details, "%s"' % tb not in tabs: f.append('the %s tab does not offer the detail views as toolbar menus' % tb)
        d = T['dense']
        if '"me:$tab:detail:" + rows[0].id' not in d or '"me:$tab:detail:" + d.id' not in d or '"me:$tab:group:$group"' not in d: f.append('a detail view lost its test tag')
        if 'details.groupBy { it.group.ifBlank { "More" } }.forEach' not in d: f.append('the menus are not one button per declared group')
        det = next(s for s in ui['sections'] if s['id'] == 'me-profile')['details']
        if {x['tab'] for x in det} != {'connect', 'profile-repos', 'sync'}: f.append('a detail names a tab no toolbar serves')
        for need in ('connect-signin-way', 'connect-signin-settings', 'connect-signin-provider', 'connect-provider', 'connect-drive-setup', 'connect-git', 'connect-rclone', 'connect-fuse', 'connect-fsync', 'connect-repos', 'connect-keys',
                     'sync-app', 'sync-report', 'sync-drift', 'sync-push', 'sync-import-configs', 'sync-health-connections', 'sync-health-apps', 'sync-health-endpoints', 'sync-activity', 'sync-fleetdata'):
            if need not in [x['id'] for x in det]: f.append('detail %s is no longer declared' % need)
        if 'open("connect-repos")' not in tab_src(T, 'ReposTab'): f.append('a repo row no longer opens Repo state, commit and push')
        if 'open("sync-report")' not in tabs or 'open("sync-app:"' not in tabs: f.append('the Sync rows no longer open the report and the app diff')
    elif n == 'R4':
        for k in ('DenseRow(', 'DenseActions(', 'DenseGroup('):
            if k not in tabs: f.append('the tabs no longer use %s' % k)
        for bad in ('ProfileRow(', 'KitActionBar(', 'ProfileGroup('):
            if bad in tabs: f.append('the tabs still use %s (big rows / pills / cards)' % bad)
        d = T['dense']
        if not re.search(r'maxLines = 1[^)]*testTag\("\$tag:line"\)', d) or 'FilledTonalButton' in d or 'KitCard' in d: f.append('a dense row is not one line without a pill or a card')
        for t in (':dot', ':line', ':action', ':open'):
            if '"$tag%s"' % t not in d: f.append('the dense row lost the %s tag' % t)
    elif n == 'R5':
        pg = ui['bottom_nav_paging']
        if pg['pages'][-2:] != [['cfg-android', 'cfg-desktop', 'cfg-infra'], ['me-connect', 'me-repos', 'me-sync']]: f.append('bar pages end with %s' % pg['pages'][-2:])
        if pg['names'][-2:] != ['Configs', 'Profile']: f.append('page names end with %s' % pg['names'][-2:])
        if sorted(sum(pg['pages'], [])) != sorted(ui['bottom_nav']): f.append('the paging does not name every bar id once')
        for i, lab in (('cfg-android', 'Android'), ('cfg-desktop', 'Desktop'), ('cfg-infra', 'Infra'), ('me-connect', 'Connect'), ('me-repos', 'Repos'), ('me-sync', 'Sync')):
            s = sec(bj, i)
            if s['label'] != lab: f.append('section %s is labelled %r' % (i, s['label']))
            if i in ('cfg-android', 'cfg-desktop', 'cfg-infra', 'me-connect', 'me-repos', 'me-sync') and s.get('hosted'): f.append('bar section %s is hosted' % i)
        for h in ('declarative', 'me-profile'):
            if h in ui['bottom_nav']: f.append('host %s is still on the bar' % h)
            if not sec(bj, h).get('hosted'): f.append('host %s is not marked hosted' % h)
        if [p['label'] for p in sec(bj, 'me-repos')['pages']] != ['All', 'Cloud Me']: f.append('Repos sub-pages are %s' % [p['label'] for p in sec(bj, 'me-repos')['pages']])
        old = [p['id'] for p in flat(sec(bj, 'declarative')['pages']) if not p.get('pages')]
        got = []
        for s in ('cfg-android', 'cfg-desktop', 'cfg-infra'):
            for p in flat(sec(bj, s)['pages']):
                fl = T['files'].get('%s/%s.json' % (s, p['id']))
                if fl is None: f.append('page %s/%s has no file' % (s, p['id'])); continue
                if fl[0].get('id') == 'hosted_page':
                    got.append(fl[0]['page'])
                    if fl[0].get('section') != 'declarative': f.append('hosted page %s names section %s' % (p['id'], fl[0].get('section')))
        for i in old:
            if got.count(i) != 1: f.append('old Configs page %s is hosted %d times' % (i, got.count(i)))
        for a, b in (('cfg-android', 'android'), ('cfg-desktop', 'desktop'), ('cfg-infra', 'c3')):
            if T['files'].get('%s/%s.json' % (a, {'android': 'ha-android', 'desktop': 'ha-desktop', 'c3': 'ha-c3'}[b]), [{}])[0].get('page') != b: f.append('%s does not open %s first' % (a, b))
        for a, tb, flt in (('pf-connect', 'connect', None), ('pf-repos-all', 'profile-repos', 'all'), ('pf-repos-cloudme', 'profile-repos', 'cloudme'), ('pf-sync', 'sync', None)):
            fl = next((v for k, v in T['files'].items() if k.endswith('/' + a + '.json')), [{}])[0]
            if fl.get('id') != 'profile_tab' or fl.get('tab') != tb or fl.get('filter') != flt: f.append('%s is not the %s tab (filter %s)' % (a, tb, flt))
        if '!section.hosted' not in T['sec'] or '"hosted_page" ->' not in T['sec']: f.append('SectionScreen does not host pages or hide the host strip')
    elif n == 'R6':
        d = ui.get('cloud_me_repos', {}); roles = d.get('roles', [])
        want = [('lnktree', 'cloud-me_lnktree', 'public'), ('buro', 'cloud-me_buro', 'private'), ('vault', 'cloud-me_vault', 'private'), ('data', 'cloud-me_data', 'private'), ('configs', 'cloud-me_configs', 'private')]
        if [(r['role'], r['target'], r['visibility']) for r in roles] != want: f.append('the five roles/targets/visibilities are %s' % [(r['role'], r['target'], r['visibility']) for r in roles])
        if not all(r.get('repo') for r in roles): f.append('a role has no repo')
        ids = {s['id'] for s in ui['sections']}
        for r in roles:
            for m in r['sections']:
                if m['section'] not in ids: f.append('%s maps the undeclared section %s' % (r['role'], m['section']))
        if not set(d.get('prefixes', [])) >= {'cloud-me-', 'cloud-me_'}: f.append('the Cloud Me filter does not match both name schemes')
        g = T['gradle']
        if "'cloud-me-repos.json'" not in g or 'ui.cloud_me_repos' not in g or 'which is not a ui.sections id' not in g: f.append('app/build.gradle does not validate and write the declaration')
        if 'cloud-me-repos.json' not in T['repos']: f.append('CloudMeRepos does not read the asset')
        for nm in ('repos', 'folders', 'screen', 'dense'):
            for m in re.finditer(r'cloud-me[-_](?:pvt|pub)?[-_]?(?:vault|data|configs|buro|tasks|profiles)', re.sub(r'/\*.*?\*/|//[^\n]*', '', T[nm], flags=re.S)):
                f.append('%s names the repo literally: %s' % (nm, m.group(0)))
        if 'cloud-me-pvt-' in tab_src(T, 'ReposTab'): f.append('the Repos tab names a repo literally')
    elif n == 'R7':
        if 'fun derive(' not in T['folders'] or 'it.dir && !it.name.startsWith(".")' not in T['folders']: f.append('the folders are not derived from the listing')
        if 'noFolderYet' not in T['folders'] or 'no folder yet' not in T['screen']: f.append('a section without a folder is not marked')
        if 'RepoFolders.derive(s.top, role.sections)' not in T['screen'] or 'client.readFile(row.path, ""' not in T['screen']: f.append('the viewer does not read the tree through the door')
        if 'fun list(' not in T['door'] or 'r.endsWith("/")' not in T['door'] or '".git"' not in T['door']: f.append('Cloud Drive\'s door does not list a folder without .git')
        if '"repo_folders" -> RepoFoldersScreen' not in T['sec']: f.append('SectionScreen does not host the viewer')
        for s, p, role in (('cfg-infra', 'vault-repo', 'vault'),   # #2536 moved from ID to the Configs repo viewers
                            ('buro', 'buro-repo', 'buro'), ('text', 'data-repo', 'data'), ('cfg-infra', 'configs-repo', 'configs')):
            fl = T['files'].get('%s/%s.json' % (s, p), [{}])[0]
            if fl.get('id') != 'repo_folders' or fl.get('role') != role: f.append('%s/%s is not the %s viewer' % (s, p, role))
            if p not in [x['id'] for x in flat(sec(bj, s)['pages'])]: f.append('%s does not declare page %s' % (s, p))
        if 'ACTION' in T['screen'] and 'writeFile' in T['screen']: f.append('the viewer writes')
        if re.search(r'writeFile|\.commit\(|\.push\(|handKeys', T['screen']): f.append('the viewer is not read-only')
    elif n == 'R10':
        nc = lambda x: re.sub(r'/\*.*?\*/|//[^\n]*', '', x, flags=re.S)
        if re.search(r'cloud-me[-_](?:pvt|pub)', nc(T['loader'])): f.append('BuroPackLoader still names a repo literally')
        if 'ROLE_OF' not in T['loader'] or 'CloudMeRepos.role(d, r)?.repo' not in T['loader']: f.append('the pack to repo mapping is not role plus the declaration')
        if 'BuroRepoFirst(BuroRepoSource(), BuroPackLoader(' not in T['app']: f.append('App does not install the repo-first source')
        sr = T['src']
        for k in ('buro-pack/packs.json', 'dr.read(path, file', 'fromRepo = true', 'class BuroRepoFirst', 'Clone it in Profile > Repos > Cloud Me', 'showing the online copy', 'Repo not on this phone'):
            if k not in sr: f.append('BuroRepoSource lost %r' % k)
        if next((r.get('packs') for r in ui['cloud_me_repos']['roles'] if r['role'] == 'vault'), None) != {'role': 'buro', 'file': 'Buro/Packs/packs.json'}: f.append('the Vault packs are not declared in the Buro repo')
        if 'dr.read(holderPath, packsFile)' not in sr: f.append('BuroRepoSource does not read packs.json from the declared holder')
        if re.search(r'writeFile|\.commit\(|\.push\(|handKeys', sr): f.append('the repo source is not read-only')
        if 'note' not in T['data'] or 's.note' not in T['sscr'] or 's.note' not in T['bscr']: f.append('a page does not show where its data came from')
        for k in ('read the same datasets from the repo tree as from the signed pack', 'falls back to the online copy and says so', 'the repo name comes from the declaration'):
            if k not in T['jvm2']: f.append('the JVM test "%s" is missing' % k)
    elif n == 'R9':
        import base64
        secs = []
        for x in ui['sections']:
            b = dict(x); b.pop('details', None); secs.append(b)
        sz = len(base64.b64encode(json.dumps(secs, separators=(',', ':'), ensure_ascii=False).encode()))
        if sz > 59000: f.append('the sections blob is %d bytes before the Tasks rows are added at build time; javac caps a String constant at 65535 (keep prose out of ui.sections, put it under ui._doc_*)' % sz)
    elif n == 'R8':
        for k in ('the Private table is not empty', 'no group is cut', 'Private is open by default, Public is folded', 'the Cloud Me sub-page lists only the cloud me repos', "a viewer's sub-pages are the folders of the fetched tree", 'marked no folder yet',
                  "the bar's Profile and Configs pages are the broken-out sections", 'Android, Desktop and Infra hold every page the old Configs held'):
            if k not in T['jvm']: f.append('the JVM test "%s" is missing' % k)
    return f
TITLES = {'R1': 'the empty-Private cause is gone: no shared row cap, Private first', 'R2': 'Private open, Public folded, rows virtualised', 'R3': 'no Details card, every detail view reachable from a toolbar menu',
          'R4': 'one-line rows, small actions, no cards or pills', 'R5': 'Profile = Connect | Repos | Sync and Configs = Android | Desktop | Infra as bar pages; Repos = All | Cloud Me', 'R6': 'the five repos are declared once, the code names none',
          'R7': 'viewers derive folders from the fetched tree, mark sections without a folder, read only', 'R8': 'the JVM tests exist', 'R9': 'the baked sections blob stays under the javac constant cap', 'R10': 'the private sections read the cloned repo first, the online copy only as a said fallback, names from the declaration'}
fails = 0
for n, t in TITLES.items():
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r[:6])))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
rep = lambda k, a, b: (lambda t: t.__setitem__(k, t[k].replace(a, b)))
mut('a row budget is back', 'R1', rep('tabs', 'val shown = rows.filter', 'var budget = 60; val shown = rows.filter'))
mut('and N more is back', 'R1', rep('tabs', 'scan?.forgeNotes?.forEach', 'if (false) Text("and 3 more: use the source filter"); scan?.forgeNotes?.forEach'))
mut('a group is cut', 'R1', rep('repos', 'rows.filter { it.visibility == v }', 'rows.filter { it.visibility == v }.take(60)'))
mut('Public first', 'R1', rep('repos', 'listOf(ProfileScan.Visibility.PRIVATE, ProfileScan.Visibility.PUBLIC', 'listOf(ProfileScan.Visibility.PUBLIC, ProfileScan.Visibility.PRIVATE'))
mut('the page file declares a limit again', 'R1', lambda t: t['files']['me-profile/profile-repos.json'][0].__setitem__('limit', 60))
mut('Public is open by default', 'R2', rep('repos', 'v != ProfileScan.Visibility.PUBLIC', 'true'))
mut('the rows are a plain column', 'R2', rep('tabs', 'LazyColumn(Modifier.weight(1f)', 'Column(Modifier.verticalScroll(rememberScrollState()).weight(1f)'))
mut('a folded group still draws its rows', 'R2', rep('tabs', 'if (isOpen) items(', 'if (true) items('))
mut('the Details card is back', 'R3', rep('tabs', 'DenseActions(listOf(KitAction("Scan"', 'DenseGroup("Details", "x") {}; DenseActions(listOf(KitAction("Scan"'))
mut('Sync loses its detail menus', 'R3', rep('tabs', 'DetailMenus(details, "sync", open)', 'Unit'))
mut('Repos loses its detail menus', 'R3', rep('tabs', 'DetailMenus(details, "repos", open)', 'Unit'))
mut('a detail loses its tag', 'R3', rep('dense', '"me:$tab:detail:" + d.id', '"x" + d.id'))
mut('Keys is no longer declared', 'R3', lambda t: sec(t['bj'], 'me-profile').__setitem__('details', [d for d in sec(t['bj'], 'me-profile')['details'] if d['id'] != 'connect-keys']))
mut('the repo row no longer opens Repo state', 'R3', rep('tabs', 'onOpen = { open("connect-repos") }', 'onOpen = null'))
mut('a big pill row is back', 'R4', rep('tabs', 'DenseRow(r.name', 'ProfileRow(r.name'))
mut('the action bar is back', 'R4', rep('tabs', 'DenseActions(listOf(KitAction("Scan"', 'KitActionBar(listOf(KitAction("Scan"'))
mut('the dense row wraps', 'R4', rep('dense', 'maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("$tag:line")', 'maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("$tag:line")'))
mut('Configs is one page again', 'R5', lambda t: t['bj']['ui']['bottom_nav_paging']['pages'].__setitem__(-2, ['declarative']))
mut('Profile is one page again', 'R5', lambda t: t['bj']['ui']['bottom_nav_paging']['pages'].__setitem__(-1, ['me-profile']))
mut('the host is on the bar', 'R5', lambda t: t['bj']['ui']['bottom_nav'].append('declarative'))
mut('Repos loses Cloud Me', 'R5', lambda t: sec(t['bj'], 'me-repos').__setitem__('pages', sec(t['bj'], 'me-repos')['pages'][:1]))
mut('a Configs page is hosted twice', 'R5', lambda t: t['files'].__setitem__('cfg-desktop/ha-cfg-desktop.json', [{'kind': 'fragment', 'id': 'hosted_page', 'section': 'declarative', 'page': 'android'}]))
mut('a Configs page is hosted nowhere', 'R5', lambda t: t['files'].pop('cfg-infra/ha-memory.json'))
mut('the Cloud Me tab has no filter', 'R5', lambda t: t['files']['me-repos/pf-repos-cloudme.json'][0].pop('filter'))
mut('the host strip is drawn again', 'R5', rep('sec', ' && !section.hosted', ''))
mut('a target is renamed', 'R6', lambda t: t['bj']['ui']['cloud_me_repos']['roles'][2].__setitem__('target', 'cloud-me-vault'))
mut('a role maps an undeclared section', 'R6', lambda t: t['bj']['ui']['cloud_me_repos']['roles'][1]['sections'].append({'section': 'nope', 'folder': 'x'}))
mut('the code names a repo', 'R6', rep('screen', 'fun load(', 'val R = "cloud-me-pvt-vault"; fun load('))
mut('gradle stops writing the asset', 'R6', rep('gradle', "'cloud-me-repos.json'", "'x.json'"))
mut('the prefixes lose one scheme', 'R6', lambda t: t['bj']['ui']['cloud_me_repos'].__setitem__('prefixes', ['cloud-me-']))
mut('folders become a fixed list', 'R7', rep('folders', 'it.dir && !it.name.startsWith(".")', 'true'))
mut('no folder yet is not marked', 'R7', rep('screen', 'no folder yet', 'x'))
mut('the door cannot list', 'R7', rep('door', 'fun list(', 'fun lst('))
mut('the viewer writes', 'R7', rep('screen', 'client.readFile(row.path, ""', 'client.writeFile(row.path, ""'))
mut('a viewer page is gone', 'R7', lambda t: t['files'].pop('cfg-infra/vault-repo.json'))
mut('prose is put into the sections', 'R9', lambda t: sec(t['bj'], 'me-sync').__setitem__('_doc', 'x' * 6000))
mut('the loader names a repo again', 'R10', rep('loader', 'fun roleOf', 'val x = "cloud-me-pvt-vault"; fun roleOf'))
mut('the repo-first source is not installed', 'R10', rep('app', 'BuroRepoFirst(BuroRepoSource(), ', '('))
mut('the fallback does not say where to clone', 'R10', rep('src', 'Clone it in Profile > Repos > Cloud Me', 'x'))
mut('the repo source stops reading packs.json', 'R10', rep('src', 'buro-pack/packs.json', 'x.json'))
mut('the Vault packs go back to the vault', 'R10', lambda t: t['bj']['ui']['cloud_me_repos']['roles'][2].pop('packs'))
mut('the holder is ignored', 'R10', rep('src', 'dr.read(holderPath, packsFile)', 'dr.read(path, packsFile)'))
mut('Secrets stops showing its source', 'R10', rep('sscr', 's.note', '""'))
mut('the JVM test is dropped', 'R8', rep('jvm', 'no group is cut', 'x'))
print('== RESULT: %d failed ==' % fails); sys.exit(1 if fails else 0)
PY
