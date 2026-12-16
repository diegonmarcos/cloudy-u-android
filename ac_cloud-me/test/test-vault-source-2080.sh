#!/usr/bin/env bash
# Tester (#2080): Profile > Connect > Vault source (R1b) and the Cloud Me owner alerts (R3 phone side).
#   S1 declared  build.json::ui.account.vault.sources declares git_clone and drive_mount (label, repo_dir, hint each)
#   S2 page      Connect lists "connect-source" (Vault source), its page file is one account_page fragment `vault_source`, AccountPages dispatches it, the parity tester expects it
#   S3 card      the Active source card draws kind, remote or path, commit, commit time and read time from the recorded fetch, and every way records its head (forge, ssh, drive, file)
#   S4 kept      the selector keeps every old Connect page (sign-in, keys, repos, drive connections) in order
#   A1 codes     every code of the server's closed set has a producer in SyncAlerts, and SyncRun reports on a failed read, a token the store refuses, the rows and the write-back
#   A2 drained   Drift (refresh) and Sync now drain the outbox, and the app drains at launch; the drain URL comes from the published entries
#   A3 tested    VaultSourceTest and SyncAlerts2080Test exist
# Mutants turn each red. python3 only.
set -u
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys, copy, os
root = sys.argv[1]; M = root + '/ac_cloud-me/'; L = root + '/ab_cloud-libs-shared/libs/account/src/main/java/com/diegonmarcos/'
rd = lambda p: open(p, encoding='utf-8').read()
C = M + 'app/src/main/java/com/diegonmarcos/cloudme/'
bj = json.load(open(M + 'build.json'))
T = {'bj': bj, 'page': json.load(open(M + 'data/ui/me-profile/connect/connect-source.json')),
     'pages': rd(C + 'AccountPages.kt'), 'par': rd(M + 'test/test-account-parity-2091.sh'),
     'vs': rd(L + 'superapp/profile/VaultSource.kt'), 'ui': rd(L + 'superapp/profile/VaultSourceUi.kt'), 'cw': rd(L + 'superapp/profile/ConnectWays.kt'),
     'tabs': rd(C + 'ProfileTabs.kt'), 'pl': rd(L + 'superapp/profile/ProviderList.kt'), 'sa': rd(C + 'SyncAlerts.kt'), 'sr': rd(C + 'SyncRun.kt'), 'main': rd(C + 'MainActivity.kt'), 'tr': rd(L + 'cloudaccount/alerts/AlertTransport.kt'),
     'codes': json.load(open(root + '/ac_cloud-account/build.json'))['ui']['fleet_alert']['codes'],
     't1': os.path.exists(root + '/ac_cloud-account/app/src/test/java/com/diegonmarcos/superapp/profile/VaultSourceTest.kt'),
     't2': os.path.exists(M + 'app/src/test/java/com/diegonmarcos/cloudme/SyncAlerts2080Test.kt')}
def find(sections, sid):
    for s in sections:
        if s.get('id') == sid: return s
        for d in s.get('details', []):   # #2153 a section's detail views
            if d.get('id') == sid: return d
        r = find(s.get('pages', []), sid)
        if r: return r
def check(n, T):
    f = []; ui = T['bj']['ui']
    if n == 'S1':
        src = T['bj']['ui']['account']['vault'].get('sources', [])
        if sorted(s.get('kind') for s in src) != ['drive_mount', 'external_drive', 'git_clone']: f.append('the three sources (forge, Cloud Drive folder, external drive) are not all declared')
        for s in src:
            for k in ('label', 'repo_dir', 'hint'):
                if not s.get(k): f.append('%s has no %s' % (s.get('kind'), k))
    elif n == 'S2':
        e = find(ui['sections'], 'connect-source')
        if not e or e.get('label') != 'Vault source': f.append('Connect does not list Vault source')
        if T['page'] != [{'kind': 'fragment', 'id': 'account_page', 'page': 'vault_source'}]: f.append('the page file is not one account_page fragment vault_source')
        if '"vault_source" -> VaultSourcePage()' not in T['pages']: f.append('AccountPages does not dispatch vault_source')
        if "'connect-source'" not in T['par']: f.append('the parity tester does not expect connect-source')
    elif n == 'S3':
        for k in ('"kind"', '"where"', '"commit"', '"commit_time"', '"read"'):
            if 'line(%s' % k not in T['ui']: f.append('the card has no %s line' % k)
        for k in ('GIT_CLONE', 'DRIVE_MOUNT', 'FILE_SOURCE'):
            if k not in T['cw']: f.append('ConnectWays records no head for %s' % k)
        if 'GitSshVault.lastHead' not in T['cw']: f.append('the ssh way records no head')
        if 'fun stamp(' not in T['cw'] or 'head.json()' not in T['cw']: f.append('stamp() does not store the head under fetch.last')
        if 'VaultSource.select(ctx, o.kind)' not in T['ui']: f.append('the selector does not select')
        if 'for (o in options)' not in T['ui']: f.append('the selector does not list every option')
    elif n == 'S4':
        # #2153 the old Connect pages are the Connect and Repos tabs and the details of Connect and Repos (every old id is reachable)
        prof = find(ui['sections'], 'me-profile'); tabs = [p['id'] for p in prof['pages']]; dets = {d['id']: d['tab'] for d in prof.get('details', [])}
        for i in ('connect', 'profile-repos'):
            if i not in tabs: f.append('Profile lost the %s tab' % i)
        for i, tab in (('connect-signin-way', 'connect'), ('connect-signin-settings', 'connect'), ('connect-source', 'connect'), ('connect-drive-setup', 'profile-repos'), ('connect-keys', 'profile-repos')):
            if dets.get(i) != tab: f.append('%s is not a detail of %s' % (i, tab))
    elif n == 'S5':
        # #2153 the external drive: its own source, its own pick, a clear state when it is unplugged (never a crash or a stale OK)
        if 'EXTERNAL_DRIVE' not in T['vs'] or 'K_TREE_EXT' not in T['vs']: f.append('no external drive source or pick key')
        if 'fun reachable()' not in T['vs'] or 'DriveState.NOT_CONNECTED' not in T['vs']: f.append('an unplugged drive is not told from a readable one')
        if 'if (!tree.reachable()) return Read.Fail("the drive is not connected' not in T['vs']: f.append('a read does not refuse an unreachable drive')
        if 'drive not connected' not in T['pl'] or 'DriveState.NOT_CONNECTED' not in T['pl']: f.append('the external drive row does not say drive not connected')
        if '"external-drive" -> FolderProviderRow(e, VaultSource.EXTERNAL_DRIVE' not in T['pl'] or 'ProviderListRows(' not in T['tabs']: f.append('Connect does not list the external drive')
        if 'ConnectWays.fetchDrive(ctx, kind' not in T['pl']: f.append('the external drive does not read through fetchDrive')
        ids = [p['id'] for p in json.load(open(M + 'data/ui/me-profile/connect.json'))[0]['providers']]
        if ids[:2] != ['cloud-drive', 'external-drive']: f.append('the provider list does not open with the two drives')
    elif n == 'A1':
        for c in T['codes']:
            if '"%s"' % c not in T['sa']: f.append('no producer constant for %s' % c)
        for k in ('SyncAlerts.fetchCode(', 'SyncAlerts.tokenCode(', 'SyncAlerts.rowCodes(', 'SyncAlerts.afterSyncCodes('):
            if k not in T['sr']: f.append('SyncRun does not call %s' % k)
        if 'AlertDrain.report(' not in T['sa']: f.append('SyncAlerts does not queue through AlertDrain.report')
    elif n == 'A2':
        if T['sr'].count('SyncAlerts.drain(') < 3: f.append('Drift and Sync now do not drain on every path')
        if 'SyncAlerts.drain(' not in T['main']: f.append('the app does not drain at launch')
        if 'targetFromEntries(' not in T['sa'] or 'targetFromEntries' not in T['tr']: f.append('the drain URL is not taken from the published entries')
        if re.search(r'WorkManager|AlarmManager|JobScheduler', T['sa']): f.append('the drain schedules something')
    elif n == 'A3':
        if not (T['t1'] and T['t2']): f.append('a unit test is missing')
    return f
fails = 0
for n, t in (('S1', 'both sources declared'), ('S2', 'Vault source is a Connect page'), ('S3', 'the card and every way record the head'), ('S5', 'the external drive is a provider with its own scan and an unplugged state'), ('S4', 'Connect and Repos keep every old page'),
             ('A1', 'every closed-set code has a producer'), ('A2', 'Drift, Sync now and launch drain'), ('A3', 'unit tests exist')):
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r[:6])))); fails += bool(r)
print('== mutants ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
mut('the drive source is dropped', 'S1', lambda t: t['bj']['ui']['account']['vault']['sources'].pop())
mut('a source loses its hint', 'S1', lambda t: t['bj']['ui']['account']['vault']['sources'][0].pop('hint'))
mut('Connect drops the page', 'S2', lambda t: find(t['bj']['ui']['sections'], 'me-profile').__setitem__('details', [d for d in find(t['bj']['ui']['sections'], 'me-profile')['details'] if d['id'] != 'connect-source']))
mut('the page is not dispatched', 'S2', lambda t: t.__setitem__('pages', t['pages'].replace('"vault_source" ->', '"vault_sourcex" ->')))
mut('the card loses the commit time', 'S3', lambda t: t.__setitem__('ui', t['ui'].replace('line("commit_time"', 'lin("commit_time"')))
mut('the ssh way stops recording', 'S3', lambda t: t.__setitem__('cw', t['cw'].replace('GitSshVault.lastHead', 'x')))
mut('the selector hides an option', 'S3', lambda t: t.__setitem__('ui', t['ui'].replace('for (o in options)', 'for (o in options.take(1))')))
mut('Connect loses Repos', 'S4', lambda t: find(t['bj']['ui']['sections'], 'me-profile')['pages'].__delitem__(1))
mut('an unplugged drive reads as OK', 'S5', lambda t: t.__setitem__('vs', t['vs'].replace('if (!tree.reachable()) return Read.Fail', 'if (false) return Read.Fail')))
mut('the external drive row is gone', 'S5', lambda t: t.__setitem__('pl', t['pl'].replace('"external-drive" ->', '"external-driveX" ->')))
mut('the unplugged line is gone', 'S5', lambda t: t.__setitem__('pl', t['pl'].replace('drive not connected', 'ok')))
mut('a code has no producer', 'A1', lambda t: t.__setitem__('sa', t['sa'].replace('"vault_unreadable"', '"x"')))
mut('Sync now stops reporting rows', 'A1', lambda t: t.__setitem__('sr', t['sr'].replace('SyncAlerts.afterSyncCodes(', 'x(')))
mut('Sync now stops draining', 'A2', lambda t: t.__setitem__('sr', t['sr'].replace('SyncAlerts.drain(', 'x(')))
mut('the launch stops draining', 'A2', lambda t: t.__setitem__('main', t['main'].replace('SyncAlerts.drain(', 'x(')))
mut('a test is missing', 'A3', lambda t: t.__setitem__('t2', False))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
