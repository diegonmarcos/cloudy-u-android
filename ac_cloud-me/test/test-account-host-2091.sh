#!/usr/bin/env bash
# Tester (#2091 P3 step 1): Cloud Me hosts libs:account, and its build.json supplies the BuildConfig declarations the lib bakes, as Cloud Account's does.
#   H1 module   libs:account is a Cloud Me module (same dir as Cloud Account's) and an app dependency; every module it depends on, transitively, is declared too
#   H2 decl     build.json::ui.account (the host declaration libs:account bakes into UI_ACCOUNT_B64) equals Cloud Account's, key for key; the two cannot drift
#   H3 owner    Cloud Me binds engines.gh (#2091 phase 4: it is the sign-in owner) and Cloud Account binds none (sign-in-owner guard)
#   H4 app      the manifest names .App and App.kt hands the library its route, keeps readThrough off (Cloud Me owns the data), migrates the stores AND the sessions, and registers the Fleet Data source
#   H6 engine   the manifest queries the gh engine package and app/build.gradle binds the placeholder to the resolved package
#   H5 gradle   the app links the module; nothing of the declaration is restated in Kotlin or app/build.gradle (no UI_ACCOUNT in the app's own gradle)
# Each check is mutated (planted defect) and must turn red. Static, python3 only.
set -u
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys, copy
root = sys.argv[1]; ME = root + '/ac_cloud-me/'
def rd(p): return open(p, encoding='utf-8').read()
T = {'me': json.load(open(ME + 'build.json')), 'acct': json.load(open(root + '/z_archive/ac_cloud-account/build.json')),
     'man': rd(ME + 'app/src/main/AndroidManifest.xml'), 'app': rd(ME + 'app/src/main/java/com/diegonmarcos/cloudme/App.kt'), 'gradle': rd(ME + 'app/build.gradle')}
def closure(mods, start):
    seen = set(); todo = [start]
    while todo:
        n = todo.pop()
        if n in seen: continue
        seen.add(n); todo += (mods.get(n) or {}).get('depends_on', [])
    return seen
def check(n, T):
    f = []; mm = T['me']['modules']; am = T['acct']['modules']
    if n == 'H1':
        if 'libs:account' not in mm: return ['libs:account is not a Cloud Me module']
        if mm['libs:account'].get('dir') != am['libs:account'].get('dir'): f.append('libs:account dir differs from Cloud Account\'s')
        if 'libs:account' not in mm['app']['depends_on']: f.append('app does not depend on libs:account')
        for m in sorted(closure(mm, 'libs:account')):
            if m not in mm: f.append('%s is needed by libs:account and not declared' % m)
            elif m in am and mm[m].get('dir') != am[m].get('dir'): f.append('%s dir differs from Cloud Account\'s' % m)
    elif n == 'H2':
        a = T['acct']['ui'].get('account'); m = T['me']['ui'].get('account')
        if not m: f.append('Cloud Me declares no ui.account')
        elif m != a: f.append('ui.account differs from Cloud Account\'s: %s' % sorted(k for k in set(m) | set(a) if m.get(k) != a.get(k)))
        elif not m.get('forges') or not m.get('runbook', {}).get('steps') or not m.get('perms', {}).get('shell_verbs'): f.append('ui.account lacks forges, runbook steps or perms verbs')
    elif n == 'H3':
        g = (T['me'].get('engines') or {}).get('gh') or {}
        if g.get('fleet') != 'lib-gh' or not g.get('login_poll_ms') or not g.get('rung'): f.append('Cloud Me binds no complete engines.gh: it is the sign-in owner')
        if (T['acct'].get('engines') or {}).get('gh'): f.append('Cloud Account still binds engines.gh: only the sign-in owner (Cloud Me) signs in')
    elif n == 'H4':
        if 'android:name=".App"' not in T['man']: f.append('the manifest does not name .App')
        if 'AccountHost.route' not in T['app']: f.append('App does not hand the library its route')
        if 'readThrough = false' not in T['app']: f.append('App does not keep readThrough off')
        if 'VaultMigration.run(' not in T['app'] or 'SignInMigration.run(' not in T['app']: f.append('App does not migrate the stores and the sessions')
        if T['app'].find('SignInMigration.run(') < T['app'].find('VaultMigration.run('): f.append('the sessions are migrated before the stores')
        if 'FleetDataHost.register(FleetDataRouting.ACCOUNT' not in T['app']: f.append('App does not register the Fleet Data source')
    elif n == 'H6':
        if '<package android:name="${ghEnginePackage}"' not in T['man']: f.append('the manifest does not query the gh engine package')
        if not re.search(r'ghEnginePackage:\s*ghEnginePackage', T['gradle']): f.append('app/build.gradle does not bind the ghEnginePackage placeholder')
        if "buildJson.engines?.gh" not in T['gradle']: f.append('app/build.gradle does not resolve the gh engine from build.json::engines.gh')
    elif n == 'H5':
        if "project(':libs:account')" not in T['gradle']: f.append('app/build.gradle does not link libs:account')
        if re.search(r'UI_ACCOUNT', T['gradle']): f.append('the declaration is restated in app/build.gradle')
    return f
TITLES = {'H1': 'libs:account and its modules are declared like Cloud Account\'s', 'H2': 'ui.account equals Cloud Account\'s', 'H3': 'Cloud Me binds the sign-in engine, Cloud Account none', 'H4': 'App wires the host, the migration and Fleet Data', 'H6': 'the gh engine is visible to Cloud Me', 'H5': 'the app links the module and restates nothing'}
fails = 0
for n, t in TITLES.items():
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r[:6])))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
mut('libs:account removed', 'H1', lambda t: t['me']['modules'].pop('libs:account'))
mut('a needed module is missing', 'H1', lambda t: t['me']['modules'].pop('libs:auth'))
mut('app drops the dependency', 'H1', lambda t: t['me']['modules']['app']['depends_on'].remove('libs:account'))
mut('a forge is dropped', 'H2', lambda t: t['me']['ui']['account']['forges'].pop())
mut('a runbook step is dropped', 'H2', lambda t: t['me']['ui']['account']['runbook']['steps'].pop())
mut('the declaration is gone', 'H2', lambda t: t['me']['ui'].pop('account'))
mut('Cloud Me binds no gh engine', 'H3', lambda t: t['me']['engines'].pop('gh'))
mut('Cloud Me binds an incomplete gh engine', 'H3', lambda t: t['me']['engines']['gh'].pop('login_poll_ms'))
mut('Cloud Account binds the gh engine again', 'H3', lambda t: t['acct'].__setitem__('engines', {'gh': {'fleet': 'lib-gh'}}))
mut('the sessions are not migrated', 'H4', lambda t: t.__setitem__('app', t['app'].replace('SignInMigration.run(', 'noop(')))
mut('the Fleet Data source is not registered', 'H4', lambda t: t.__setitem__('app', t['app'].replace('FleetDataHost.register(', 'noop(')))
mut('the manifest forgets the gh engine query', 'H6', lambda t: t.__setitem__('man', t['man'].replace('${ghEnginePackage}', 'x')))
mut('the gradle forgets the gh placeholder', 'H6', lambda t: t.__setitem__('gradle', t['gradle'].replace('ghEnginePackage: ghEnginePackage', 'z: 1')))
mut('manifest loses .App', 'H4', lambda t: t.__setitem__('man', t['man'].replace('android:name=".App"', '')))
mut('readThrough turned on', 'H4', lambda t: t.__setitem__('app', t['app'].replace('readThrough = false', 'readThrough = true')))
mut('the declaration is restated in gradle', 'H5', lambda t: t.__setitem__('gradle', t['gradle'] + '\nbuildConfigField "String", "UI_ACCOUNT_B64", "x"'))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
