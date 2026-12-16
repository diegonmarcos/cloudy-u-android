#!/usr/bin/env bash
# Tester (#2091 P4 step 3): the sync engine lives in Cloud Me. Static, python3 only; each check is mutated and must turn red.
#   Y1 engine   SyncEngine states (IN_SYNC, DRIFTED, MISSING, NEWER_ON_DEVICE), both lanes, the observed gate and the secrets-never-pulled rule
#   Y2 door     the repo file is read THROUGH Cloud Drive's door (readFile), its repo and path come from libs:auth's config source, never a forge call or a literal
#   Y3 run      Sync now: push over the fleet IPC, pull and commit back through the door, the fleet token filed and Cloud C3 Webserver opened, nothing printed
#   Y4 pages    Drift, Sync now, Health and Activity are account_page fragments (not link pages); the lane markers are the page's data
#   Y5 tests    the JVM suite pins every state and the no-value rule
set -u
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys, copy
root = sys.argv[1]; ME = root + '/ac_cloud-me/'
def rd(p): return open(p, encoding='utf-8').read()
C = ME + 'app/src/main/java/com/diegonmarcos/cloudme/'
T = {'eng': rd(root + '/ab_cloud-libs-shared/libs/account/src/main/java/com/diegonmarcos/superapp/profile/SyncEngine.kt'), 'run': rd(C + 'SyncRun.kt'), 'scr': rd(C + 'SyncScreens.kt') + rd(C + 'ProfileTabs.kt'), 'jvm': rd(ME + 'app/src/test/java/com/diegonmarcos/cloudme/SyncEngine2091Test.kt'),
     'pages': {n: json.load(open(ME + 'data/ui/me-profile/%s.json' % n)) for n in ('sync/sync-drift', 'sync', 'sync/sync-health', 'sync/sync-activity')}}
def check(n, T):
    f = []
    if n == 'Y1':
        e = T['eng']
        for s in ('IN_SYNC', 'DRIFTED', 'MISSING', 'NEWER_ON_DEVICE'):
            if s not in e: f.append('state %s is gone' % s)
        if 'if (p !in observed) return@mapNotNull null' not in e: f.append('an unobserved field can be drift')
        if 'it.lane == Lane.CONFIGS && it.state == State.NEWER_ON_DEVICE' not in e: f.append('the pull is not limited to the configs lane')
        if 'heldBack' not in e: f.append('a secret newer on the device is not held back')
        if re.search(r'data class Row\([^)]*(value|val v\b)', e): f.append('a Row can hold a value')
        if 'baseline[p] != null && baseline[p] == fp(r)' not in e: f.append('the last sync does not decide who moved')
    elif n == 'Y2':
        r = T['run']
        if 'client.readFile(' not in r: f.append('the repo file is not read through the door')
        if 'AuthDeclaration.configSource' not in r: f.append('the repo and file are not the declared config source')
        if re.search(r'ForgeClient|api\.github\.com|HttpURLConnection|OkHttp', r): f.append('a forge or network call in the run')
        if re.search(r'"[a-z0-9-]*cloud-me-pvt[a-z-]*"|superapp-config\.json', r): f.append('a repo or file name is restated in Kotlin')
    elif n == 'Y3':
        r = T['run']
        for k in ('model.pushServerToRuntime(plan.push)', 'model.pullRuntimeToLocal(plan.pull)', 'client.writeFile(', 'client.commit(', 'client.push(', 'FleetTokenImport.land(', 'SyncBaseline.save('):
            if k not in r: f.append('the run lacks ' + k)
        if 'extapp:cloud-c3-webserver' not in T['scr']: f.append('Cloud C3 Webserver is not offered the token')
        if re.search(r'Log\.|println\(', r + T['scr'] + T['eng']): f.append('the sync code logs or prints')
    elif n == 'Y4':
        # #2153 the Sync tab (sync.json) is the run itself; Drift, Health and Activity are detail views of it
        for k, pg in (('sync/sync-drift', 'drift'), ('sync/sync-health', 'health_connections'), ('sync/sync-activity', 'activity')):
            b = T['pages'][k]
            if len(b) != 1 or b[0].get('id') != 'account_page' or b[0].get('page') != pg: f.append('%s is not the account_page %s fragment' % (k, pg))
        if len(T['pages']['sync']) != 1 or T['pages']['sync'][0].get('id') != 'profile_tab' or T['pages']['sync'][0].get('tab') != 'sync': f.append('sync is not the profile_tab sync fragment')
        for k in ('sync/sync-drift', 'sync'):
            if not T['pages'][k][0].get('secret_markers'): f.append('%s declares no secret_markers' % k)
        if 'syncMarkers(decl)' not in T['scr']: f.append('the screens do not read the declared markers')
    elif n == 'Y5':
        for k in ('fun everyStateIsReached', 'fun aFieldTheAppDidNotObserveIsNeverDrift', 'fun lanesFollowTheDeclaredMarkersAndSecretsNeverGoBackToTheRepo', 'fun noValueIsEverInARowOrAPlanLine', 'fun theLastSyncDecidesWhoMovedAndTheOrderOfKeysIsNotDrift'):
            if k not in T['jvm']: f.append('the JVM suite lacks ' + k)
    return f
TITLES = {'Y1': 'the engine: states, lanes, observed gate', 'Y2': 'the repo file comes through the door', 'Y3': 'Sync now moves, commits back and delivers the token', 'Y4': 'the Sync pages are native', 'Y5': 'JVM suite'}
fails = 0
for n, t in TITLES.items():
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r[:6])))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
rep = lambda k, a, b: (lambda t: t.__setitem__(k, t[k].replace(a, b)))
mut('unobserved counted', 'Y1', rep('eng', 'if (p !in observed) return@mapNotNull null', ''))
mut('secrets pulled', 'Y1', rep('eng', 'it.lane == Lane.CONFIGS && it.state', 'it.state'))
mut('a Row holds a value', 'Y1', rep('eng', 'data class Row(val path: String,', 'data class Row(val value: String, val path: String,'))
mut('no baseline', 'Y1', rep('eng', 'baseline[p] != null && baseline[p] == fp(r)', 'false'))
mut('read without the door', 'Y2', rep('run', 'client.readFile(', 'x.get('))
mut('a literal file name', 'Y2', lambda t: t.__setitem__('run', t['run'] + '\nval f = "superapp-config.json"'))
mut('a forge call', 'Y2', lambda t: t.__setitem__('run', t['run'] + '\nForgeClient(x)'))
mut('no push', 'Y3', rep('run', 'model.pushServerToRuntime(plan.push)', 'Unit'))
mut('no commit back', 'Y3', rep('run', 'client.commit(', 'x.commit('))
mut('the token is not delivered', 'Y3', rep('scr', 'extapp:cloud-c3-webserver', 'extapp:x'))
mut('a value is logged', 'Y3', lambda t: t.__setitem__('run', t['run'] + '\nandroid.util.Log.d("x", v)'))
mut('Drift is a link page again', 'Y4', lambda t: t['pages']['sync/sync-drift'].__setitem__(0, {'kind': 'link_grid', 'links': []}))
mut('no markers', 'Y4', lambda t: t['pages']['sync'][0].pop('secret_markers'))
mut('a JVM test is gone', 'Y5', rep('jvm', 'fun everyStateIsReached', 'fun x'))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
