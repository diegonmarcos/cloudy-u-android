#!/usr/bin/env bash
# Tester (#2091 P3): Cloud Me fetches the private-repo keys and hands them to Cloud Drive; Drive clones with them; no key is ever shown.
#   K1 page    connect-keys.json is ONE fragment block `connect_keys` declaring a `fetch` source for every kind (token, deploy, ssh), each a catalogued credential granted to Cloud Me
#   K2 grants  Account seeds the three credentials for Cloud Me (a SEED_VERSION step that carries them) and SectionScreen dispatches connect_keys
#   K3 screen  ConnectKeysScreen fetches through AccountClient, hands over through the door, clones through the door, and draws no value
#   K4 tested  RepoKeysTest and DoorKeysTest exist
# Mutants turn each red. python3 only.
set -u
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys, copy, os
root = sys.argv[1]; M = root + '/ac_cloud-me/'
rd = lambda p: open(p, encoding='utf-8').read()
L = root + '/ab_cloud-libs-shared/libs/'
T = {'page': json.load(open(M + 'data/ui/declarative/me-profile/connect/connect-keys.json')),
     'cat': rd(L + 'fleet-endpoints/src/main/kotlin/com/diegonmarcos/superapp/fleetendpoints/AppCredentialsContract.kt'),
     'vault': rd(L + 'account/src/main/java/com/diegonmarcos/superapp/settings/AccountVault.kt'),
     'sec': rd(M + 'app/src/main/java/com/diegonmarcos/cloudme/SectionScreen.kt'),
     'scr': rd(M + 'app/src/main/java/com/diegonmarcos/cloudme/ConnectKeysScreen.kt'),
     'rk': rd(M + 'app/src/main/java/com/diegonmarcos/cloudme/RepoKeys.kt'),
     't1': os.path.exists(M + 'app/src/test/java/com/diegonmarcos/cloudme/RepoKeysTest.kt'), 't2': os.path.exists(root + '/ac_cloud-drive/app/src/test/java/com/diegonmarcos/clouddrive/workspace/DoorKeysTest.kt')}
def entry_line(cat, cid):
    m = re.search(r'Entry\("%s",[^\n]*' % re.escape(cid), cat)
    return m.group(0) if m else ''
def check(n, T):
    f = []
    if n == 'K1':
        p = T['page']
        if len(p) != 1 or p[0].get('id') != 'connect_keys' or p[0].get('kind') != 'fragment': return ['the page is not one connect_keys fragment']
        kinds = {x.get('kind'): x.get('credential') for x in p[0].get('fetch', [])}
        if set(kinds) != {'token', 'deploy', 'ssh'}: f.append('fetch kinds are %s' % sorted(kinds))
        for k, c in kinds.items():
            e = entry_line(T['cat'], c)
            if not e: f.append('%s is not in the credential catalogue' % c)
            elif 'PKG_ME' not in e: f.append('%s is not granted to Cloud Me in the catalogue' % c)
    elif n == 'K2':
        for c in ('git.github_token', 'git.deploy_key', 'git.ssh_key'):
            if not re.search(r'\d+ to mapOf\("com\.diegonmarcos\.cloudme" to listOf\([^)]*"cred\.%s"' % re.escape(c), T['vault']): f.append('no seed step grants cred.%s to Cloud Me' % c)
        v = re.search(r'SEED_VERSION = (\d+)', T['vault']); steps = [int(x) for x in re.findall(r'^\s*(\d+) to mapOf', T['vault'], re.M)]
        if not v or not steps or int(v.group(1)) != max(steps): f.append('SEED_VERSION is not the last seed step')
        if '"connect_keys" ->' not in T['sec']: f.append('SectionScreen does not dispatch connect_keys')
    elif n == 'K3':
        s = T['scr']
        if 'RepoKeys.fetch(' not in s: f.append('the keys are not fetched through RepoKeys.fetch')
        if 'AccountClient.credential(' not in T['rk'] or 'AppCredentialsStore.get(' not in T['rk']: f.append('RepoKeys.fetch reads neither Cloud Me\'s own store nor Cloud Account\'s App credentials')
        if 'client.handKeys(' not in s: f.append('the keys are not handed over the door')
        if 'client.cloneRepo(' not in s: f.append('Clone does not go through the door')
        if 'client.heldRepos()' not in s: f.append('the held list is not read from Drive')
        if re.search(r'(Text|ConfigsRow|ConfigsSubheading)\([^\n]*\.value', s): f.append('a value is drawn')
        if 'Log.' in s or 'Log.' in T['rk']: f.append('the key screen or rules log')
        if 'override fun toString' not in T['rk'] or '<redacted>' not in T['rk']: f.append('Fetched can print its value')
    elif n == 'K4':
        if not T['t1']: f.append('RepoKeysTest is missing')
        if not T['t2']: f.append('DoorKeysTest is missing')
    return f
fails = 0
for n, t in (('K1', 'the page declares a fetch source per kind, each a credential Cloud Me may read'), ('K2', 'Account seeds the grants for Cloud Me and the page is dispatched'), ('K3', 'fetch, hand over and clone go through Account and the door; no value drawn'), ('K4', 'unit tests exist')):
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r)))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
mut('a kind is not fetched', 'K1', lambda t: t['page'][0]['fetch'].pop())
mut('a credential outside the catalogue', 'K1', lambda t: t['page'][0]['fetch'][0].__setitem__('credential', 'git.nope'))
mut('the page is two blocks', 'K1', lambda t: t['page'].append({'kind': 'note'}))
mut('the catalogue does not grant Cloud Me the deploy key', 'K1', lambda t: t.__setitem__('cat', re.sub(r'(Entry\("git\.deploy_key"[^\n]*?)PKG_ME', r'\1PKG_DRIVE', t['cat'])))
mut('the seed step is gone', 'K2', lambda t: t.__setitem__('vault', t['vault'].replace('cred.git.deploy_key', 'cred.x')))
mut('SEED_VERSION not bumped', 'K2', lambda t: t.__setitem__('vault', re.sub(r'SEED_VERSION = \d+', 'SEED_VERSION = 1', t['vault'])))
mut('the page is not dispatched', 'K2', lambda t: t.__setitem__('sec', t['sec'].replace('"connect_keys" ->', '"connect_keysx" ->')))
mut('no fetch', 'K3', lambda t: t.__setitem__('scr', t['scr'].replace('RepoKeys.fetch(', 'x(')))
mut('no own-store read', 'K3', lambda t: t.__setitem__('rk', t['rk'].replace('AppCredentialsStore.get(', 'x(')))
mut('no hand-over', 'K3', lambda t: t.__setitem__('scr', t['scr'].replace('client.handKeys(', 'x(')))
mut('no clone', 'K3', lambda t: t.__setitem__('scr', t['scr'].replace('client.cloneRepo(', 'x(')))
mut('a value is drawn', 'K3', lambda t: t.__setitem__('scr', t['scr'] + '\nConfigsRow("k", it.value, c)'))
mut('Fetched prints its value', 'K3', lambda t: t.__setitem__('rk', t['rk'].replace('<redacted>', 'x')))
mut('the screen logs', 'K3', lambda t: t.__setitem__('scr', t['scr'] + '\nLog.d("x", "y")'))
mut('no unit test', 'K4', lambda t: t.__setitem__('t1', False))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
