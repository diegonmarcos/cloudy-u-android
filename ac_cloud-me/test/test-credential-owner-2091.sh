#!/usr/bin/env bash
# Tester (#2091 P3 step 2): Cloud Me OWNS the credential stores (App credentials, provider tokens, fleet keys, grants); Cloud Account reads through.
#   S1 grant     Cloud Account seeds the revocable grant vault.migrate for Cloud Me (the last seed step) and its provider serves vault_export / vault_handover to it only
#   S2 door      Cloud Me declares the vaultstore provider behind the fleet signature permission, and the provider answers Cloud Account only
#   S3 routing   ConfigsPrefs routes the connections blob and the grants to Cloud Me once handed over, keeps the local copy, and the migration writes through putLocal
#   S4 verify    take() verifies against the manifest (counts, fingerprints, grants) and refuses a store that changed; no value is logged, reported or put in the manifest
#   S5 start     Cloud Me runs the pass at start and answers the shared pages from its own store first
#   S6 tests     the JVM suite has the end-to-end pass and each planted defect (dropped entry, lost grant, logged value, changed store)
# Each check is mutated (planted defect) and must turn red. Static, python3 only.
set -u
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
exec python3 -I - "$ROOT" <<'PY'
import re, sys, copy
root = sys.argv[1]; L = root + '/ab_cloud-libs-shared/libs/account/src/main/java/com/diegonmarcos/superapp/'; ME = root + '/ac_cloud-me/app/src/'
def rd(p): return open(p, encoding='utf-8').read()
T = {'vm': rd(L + 'profile/VaultMigration.kt'), 'data': rd(L + 'profile/AccountData.kt'), 'vault': rd(L + 'settings/AccountVault.kt'), 'prefs': rd(L + 'settings/ConfigsPrefs.kt'),
     'man': rd(ME + 'main/AndroidManifest.xml'), 'app': rd(ME + 'main/java/com/diegonmarcos/cloudme/App.kt'), 'rk': rd(ME + 'main/java/com/diegonmarcos/cloudme/RepoKeys.kt'),
     'jvm': rd(ME + 'test/java/com/diegonmarcos/cloudme/VaultMigration2091Test.kt')}
def check(n, T):
    f = []
    if n == 'S1':
        steps = [int(x) for x in re.findall(r'^\s*(\d+) to mapOf', T['vault'], re.M)]; v = re.search(r'SEED_VERSION = (\d+)', T['vault'])
        if not re.search(r'\d+ to mapOf\("com\.diegonmarcos\.cloudme" to listOf\(com\.diegonmarcos\.superapp\.profile\.VaultMigration\.GRANT\)\)', T['vault']): f.append('no seed step grants vault.migrate to Cloud Me')
        if not v or not steps or int(v.group(1)) != max(steps): f.append('SEED_VERSION is not the last seed step')
        for m in ('METHOD_EXPORT -> VaultMigration.serveExport(', 'METHOD_HANDOVER -> VaultMigration.serveHandover('):
            if m not in T['data']: f.append('the provider does not dispatch ' + m)
        if 'if (caller !in TAKERS) return refuse("only Cloud Me or the SuperApp takes the export")' not in T['vm'] or 'if (caller != ME_PACKAGE) return refuse("only Cloud Me confirms")' not in T['vm']: f.append('export or confirmation is not limited to Cloud Me')
        if T['vm'].count('grants.allow(caller, GRANT)') < 2: f.append('export or confirmation does not need the grant')
    elif n == 'S2':
        m = re.search(r'<provider[^>]*VaultStoreProvider[^>]*/>', T['man'], re.S)
        if not m: return ['the manifest declares no VaultStoreProvider']
        if '${applicationId}.vaultstore' not in m.group(0) or 'permission.CONSTELLATION_DATA' not in m.group(0): f.append('the provider is not on the vaultstore authority behind CONSTELLATION_DATA')
        if 'if (who !in com.diegonmarcos.superapp.fleetendpoints.AccountDoors.PACKAGES && who != ctx.packageName) return err("only the account door reads through")' not in T['vm']: f.append('the provider does not limit itself to the account door (Cloud Account or the SuperApp)')
        if 'FleetConfig.PERMISSION' not in T['vm']: f.append('call() does not re-check the signature permission')
    elif n == 'S3':
        if 'VaultOwnerRouting.backend(appContext)?.read(com.diegonmarcos.superapp.profile.VaultOwnerRouting.WHAT_JSON)' not in T['prefs']: f.append('the connections blob is not routed')
        if 'WHAT_GRANTS' not in T['prefs'] or 'key == K_GRANTS' not in T['prefs']: f.append('the grants are not routed')
        if not re.search(r'set\(v\) \{\s*putLocalJson\(v\)', T['prefs']) or 'fun putLocalJson(v: String) { prefs.edit().putString(K_JSON, v).apply() }' not in T['prefs']: f.append('the local copy is no longer kept on a write')
        if 'ctx.packageName == readerPackage' not in T['vm']: f.append('routing is not limited to Cloud Account')
        if 'fun putLocal(' not in T['vault']: f.append('AccountVault has no putLocal')
    elif n == 'S4':
        for k in ('the export does not match its manifest', 'val countsOk', 'fp(salt, parts[1], c) == parts[2]', '"g" ->', 'digest(manifest(connections, grants, salt)) == digest', 'object Audit'):
            if k not in T['vm']: f.append('VaultMigration lacks: ' + k)
        bad = [l for l in T['vm'].split('\n') if re.search(r'\blog\(', l) and re.search(r'\$\{?(value|v|c|x|sv|dv)\b', l)]
        if bad: f.append('a log line interpolates a value: ' + bad[0].strip()[:80])
        if re.search(r'"c\|\$p\|\$\{?(c|canon)\b', T['vm']) and 'fp(salt, p, c)' not in T['vm']: f.append('the manifest carries a value')
    elif n == 'S5':
        if 'VaultMigration.run(this)' not in T['app'] or 'thread(' not in T['app']: f.append('App does not run the pass in the background at start')
        if 'AppCredentialsStore.get(' not in T['rk'] or T['rk'].index('AppCredentialsStore.get(') > T['rk'].index('AccountClient.credential('): f.append('RepoKeys does not read its own store before Cloud Account')
        if 'AccountUiHost.current' not in T['app']: f.append('the shared pages are not answered from this store')
    elif n == 'S6':
        for k in ('fun theWholePassHandsTheStoresOverAndAccountReadsThrough', 'fun noCredentialIsLostAndTypesSurvive', 'fun everyGrantIsPreservedAndTheGranteesAreUnchanged', 'fun noValueIsLoggedOrReported',
                  'fun plantedDroppedEntryInTheMergeIsCaught', 'fun plantedLostGrantIsCaught', 'fun plantedLoggedValueIsCaughtByTheAudit', 'fun plantedStoreChangedMeanwhileIsNotConfirmed'):
            if k not in T['jvm']: f.append('the JVM suite lacks ' + k)
    return f
TITLES = {'S1': 'the grant and the provider methods', 'S2': 'the vaultstore door', 'S3': 'Account reads through, keeps its copy', 'S4': 'the take verifies and never leaks', 'S5': 'Cloud Me runs the pass and reads its own store first', 'S6': 'JVM suite with planted defects'}
fails = 0
for n, t in TITLES.items():
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r[:6])))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
rep = lambda k, a, b: (lambda t: t.__setitem__(k, t[k].replace(a, b)))
mut('the seed step is gone', 'S1', rep('vault', 'VaultMigration.GRANT)', 'x)'))
mut('export open to any package', 'S1', rep('vm', 'if (caller !in TAKERS) return refuse("only Cloud Me or the SuperApp takes the export")', ''))
mut('provider drops the handover', 'S1', rep('data', 'METHOD_HANDOVER -> VaultMigration.serveHandover(', 'x('))
mut('the provider is not signature gated', 'S2', rep('man', 'com.diegonmarcos.cloud.permission.CONSTELLATION_DATA', 'x'))
mut('the provider answers anyone', 'S2', rep('vm', 'only the account door reads through', 'x'))
mut('the grants are not routed', 'S3', rep('prefs', 'key == K_GRANTS', 'key == "x"'))
mut('the local copy is dropped', 'S3', rep('prefs', 'putLocalJson(v)\n', 'Unit\n'))
mut('routing for any app', 'S3', rep('vm', 'ctx.packageName == readerPackage', 'true'))
mut('no manifest check', 'S4', rep('vm', 'the export does not match its manifest', 'x'))
mut('counts unchecked', 'S4', rep('vm', 'val countsOk', 'val countsX'))
mut('a value is logged', 'S4', lambda t: t.__setitem__('vm', t['vm'] + '\n    fun leak(v: String) { log("copied $v") }'))
mut('no start pass', 'S5', rep('app', 'VaultMigration.run(this)', 'Unit'))
mut('own store not read', 'S5', rep('rk', 'AppCredentialsStore.get(', 'Zz.get('))
mut('Cloud Account asked first', 'S5', lambda t: t.__setitem__('rk', 'AccountClient.credential( AppCredentialsStore.get('))
mut('a planted-defect test is gone', 'S6', rep('jvm', 'fun plantedLostGrantIsCaught', 'fun x'))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
