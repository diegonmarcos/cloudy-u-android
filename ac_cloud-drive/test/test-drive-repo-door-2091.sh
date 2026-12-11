#!/usr/bin/env bash
# Tester (#2091 P2): Cloud Drive is the one holder of the repos and serves an IPC door (read, write, commit, push, status) to Cloud Me and Cloud Account.
#   D1 contract  IRepoWorkspace appends readFile, writeFile, commit, push AFTER the v2 methods (method order is the wire format); VERSION and VERSION_DOOR are 3
#   D2 limits    build.json::ui.repo_door (verbs, file_max_bytes, commit_message_max, forbidden segment) equals the library constants and the binder
#   D3 server    RepoWorkspaceService overrides the four verbs; read/write go through RepoDoor (confinement + listed repo), commit/push start Drive's job only after the
#                registered-clone check, none of them runs git or writes outside RepoDoor
#   D4 links     ui.connect_link resolves (fleet id in the manifest) and ConfigsScreen draws ConnectLinkCard for every page it declares, with all four Configs pages still dispatched
#   D5 hold      ui.repo_door.hold names a registry file whose non-archived entries under the prefix are the cloud-me repos
# Each check is then mutated (planted defect) and must turn red. Static, no device; python3 only.
set -u
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys, copy
root = sys.argv[1]
APP = root + '/ac_cloud-drive/'
SRC = APP + 'app/src/main/java/com/diegonmarcos/clouddrive/'
LIB = root + '/ab_cloud-libs-shared/libs/repo-workspace/src/main/'
def rd(p): return open(p, encoding='utf-8').read()
W = {
  'aidl': rd(LIB + 'aidl/com/diegonmarcos/superapp/repoworkspace/IRepoWorkspace.aidl'),
  'rw': rd(LIB + 'java/com/diegonmarcos/superapp/repoworkspace/RepoWorkspace.kt'),
  'svc': rd(SRC + 'workspace/RepoWorkspaceService.kt'),
  'door': rd(SRC + 'workspace/RepoDoor.kt'),
  'cfg': rd(SRC + 'configs/ConfigsScreen.kt'),
  'card': rd(SRC + 'configs/ConnectLinkCard.kt'),
  'decls': rd(SRC + 'Declarations.kt'),
  'gradle': rd(APP + 'app/build.gradle'),
}
BJ = json.load(open(APP + 'build.json'))
FLEET = {json.loads(l.rstrip(',\n')).get('id') for l in open(root + '/aa_cloud-superapp/data/constellation-fleet.json') if l.startswith('{"id"')}
REG = json.load(open(APP + 'data/repos.sot.json'))
V3 = ['readFile', 'writeFile', 'commit', 'push']
V2_LAST = 'requestPush'

def methods(aidl): return re.findall(r'^\s*(?:String\[\]|String|int)\s+(\w+)\(', aidl, re.M)

def check(n, W, BJ, FLEET, REG):
    f = []
    ui = BJ['ui']
    if n == 'D1':
        m = methods(W['aidl'])
        if m[-4:] != V3: f.append('the last four binder methods are %s, want %s' % (m[-4:], V3))
        if V2_LAST not in m or m.index(V2_LAST) != len(m) - 5: f.append('the v3 methods do not directly follow %s' % V2_LAST)
        for k in ('VERSION', 'VERSION_DOOR'):
            mm = re.search(r'const val %s = (\d+)' % k, W['rw'])
            if not mm or mm.group(1) != '3': f.append('%s is not 3' % k)
    elif n == 'D2':
        d = ui.get('repo_door', {})
        mm = re.search(r'const val FILE_MAX_BYTES = (\d+) \* (\d+)', W['rw'])
        if not mm or int(mm.group(1)) * int(mm.group(2)) != d.get('file_max_bytes'): f.append('file_max_bytes %s differs from the library constant' % d.get('file_max_bytes'))
        mm = re.search(r'const val COMMIT_MESSAGE_MAX = (\d+)', W['rw'])
        if not mm or int(mm.group(1)) != d.get('commit_message_max'): f.append('commit_message_max differs from the library constant')
        if '.git' not in d.get('forbidden_path_segments', []) or '".git"' not in W['rw']: f.append('.git is not forbidden both in the declaration and in validDoorPath')
        m = set(methods(W['aidl']))
        for v in d.get('verbs', []):
            if v not in m and v not in ('status',): f.append('verb %s is not a binder method' % v)
        if set(d.get('verbs', [])) != {'status'} | set(V3): f.append('verbs are %s' % d.get('verbs'))
        if set(d.get('async', [])) != {'commit', 'push'}: f.append('async verbs are %s' % d.get('async'))
    elif n == 'D3':
        s = W['svc']
        for v in V3:
            if not re.search(r'override fun %s\(' % v, s): f.append('service does not override %s' % v)
        if 'RepoDoor.read(' not in s or 'RepoDoor.write(' not in s: f.append('read/write do not go through RepoDoor')
        if 'RepoDoor.commitRefusal(' not in s or not re.search(r'OP_PUSH, RepoChanges\.handOffRefusal\(rows\(\), registered\(\), path\)', s): f.append('commit/push skip the registered-clone check')
        if 'coordinator.runOp(' not in s: f.append('commit/push do not start Drive\'s own job')
        if re.search(r'GitEngine\(', s.split('private val jobScope')[0].split('// ---- v3')[1] if '// ---- v3' in s else ''): f.append('the door verbs run git directly')
        d = W['door']
        if 'canonicalFile' not in d or 'startsWith(base.path + File.separator)' not in d: f.append('RepoDoor.confine does not canonicalise and confine')
        if 'validDoorPath' not in d: f.append('RepoDoor.confine does not reject .git paths')
        if 'reviewRefusal' not in d: f.append('RepoDoor does not require a listed repository')
    elif n == 'D4':
        c = ui.get('connect_link', {})
        if c.get('fleet') not in FLEET: f.append('connect_link.fleet %s is not in the fleet manifest' % c.get('fleet'))
        pages = [p['id'] for s in ui['sections'] if s['id'] == 'configs' for p in s['pages']]
        for k in ('drive', 'git', 'fsync', 'mounts'):
            if k not in c.get('pages', {}): f.append('no link target for Configs > %s' % k)
            if k not in pages: f.append('Configs page %s is gone' % k)
            if not re.fullmatch(r'page:declarative/[\w-]+', c.get('pages', {}).get(k, '')): f.append('target of %s is not a Cloud Me declarative page' % k)
            if not re.search(r'^\s*"%s" ->' % k, W['cfg'], re.M) and not re.search(r'"%s"[^\n]*->' % k, W['cfg']): f.append('ConfigsScreen no longer dispatches %s' % k)
        if 'ConnectLinkCard(id)' not in W['cfg']: f.append('ConfigsScreen does not draw the link card')
        if 'Declarations.connectLink' not in W['card']: f.append('the card does not read the declaration')
    elif n == 'D6':
        c = ui.get('connect_link', {}); k = W['decls']
        me = [json.loads(l.rstrip(',\n')).get('package') for l in open(root + '/aa_cloud-superapp/data/constellation-fleet.json') if l.startswith('{"id":"me"') and '"package"' in l]
        if '"%s"' % (me[0] if me else 'com.diegonmarcos.cloudme') not in k: f.append('Declarations.connectLink does not name Cloud Me')
        got = dict(re.findall(r'"(\w+)" to "([^"]+)"', k.split('val connectLink')[1].split('\n    )')[0]))
        if got != c.get('pages'): f.append('Declarations.connectLink pages differ from build.json::ui.connect_link.pages')
        if 'UI_CONNECT_LINK_B64' in k or 'UI_CONNECT_LINK_B64' in W['gradle']: f.append('the declaration is baked as BuildConfig base64 again')
    elif n == 'D5':
        h = ui.get('repo_door', {}).get('hold', {})
        names = [r['name'] for r in REG['repos'] if r['name'].startswith(h.get('name_prefix', '\0')) and not r['name'].startswith(h.get('skip_archived_prefix', '\0'))]
        for need in ('cloud-me-pvt-vault', 'cloud-me-pvt-configs', 'cloud-me-pvt-data'):
            if need not in names: f.append('%s is not held' % need)
        if not h.get('registry', '').endswith('repos.sot.json'): f.append('registry is %s' % h.get('registry'))
    return f

TITLES = {'D1': 'binder v3 appends readFile writeFile commit push; versions are 3', 'D2': 'declared limits and verbs equal the library', 'D3': 'service: confined read/write, commit/push only on a registered clone through Drive\'s job', 'D4': 'Configs Drive|Git|Fsync|Mounts keep their page and link to Cloud Me', 'D5': 'the cloud-me family is what Drive holds', 'D6': 'the Kotlin connect link equals build.json (not baked as base64)'}
fails = 0
for n, t in TITLES.items():
    r = check(n, W, BJ, FLEET, REG); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r)))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, n, fn):
    global fails
    w, b, fl, rg = copy.deepcopy(W), copy.deepcopy(BJ), set(FLEET), copy.deepcopy(REG); fn(w, b, fl, rg)
    red = bool(check(n, w, b, fl, rg)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
mut('a v3 verb moved before requestPush', 'D1', lambda w, b, f, r: w.__setitem__('aidl', w['aidl'].replace('String readFile(', 'String readFile2(')))
mut('VERSION stays 2', 'D1', lambda w, b, f, r: w.__setitem__('rw', w['rw'].replace('const val VERSION = 3', 'const val VERSION = 2')))
mut('the file limit drifts', 'D2', lambda w, b, f, r: b['ui']['repo_door'].__setitem__('file_max_bytes', 5))
mut('.git no longer forbidden', 'D2', lambda w, b, f, r: w.__setitem__('rw', w['rw'].replace('".git"', '".gitx"')))
mut('a verb is dropped', 'D2', lambda w, b, f, r: b['ui']['repo_door']['verbs'].remove('push'))
mut('the service drops writeFile', 'D3', lambda w, b, f, r: w.__setitem__('svc', w['svc'].replace('override fun writeFile(', 'fun writeFile(')))
mut('push skips the registered check', 'D3', lambda w, b, f, r: w.__setitem__('svc', w['svc'].replace('RepoChanges.handOffRefusal(rows(), registered(), path), "")', '"", "")')))
mut('confinement removed', 'D3', lambda w, b, f, r: w.__setitem__('door', w['door'].replace('canonicalFile', 'absoluteFile')))
mut('the door runs git itself', 'D3', lambda w, b, f, r: w.__setitem__('svc', w['svc'].replace('override fun push(', 'override fun pushx(').replace('        override fun readFile(', '        fun g() = GitEngine(this@RepoWorkspaceService, File("x"))\n        override fun readFile(')))
mut('unknown fleet id', 'D4', lambda w, b, f, r: b['ui']['connect_link'].__setitem__('fleet', 'nope'))
mut('a Configs page loses its link target', 'D4', lambda w, b, f, r: b['ui']['connect_link']['pages'].pop('git'))
mut('the link card is not drawn', 'D4', lambda w, b, f, r: w.__setitem__('cfg', w['cfg'].replace('ConnectLinkCard(id)', '')))
mut('Configs loses the Fsync dispatch', 'D4', lambda w, b, f, r: w.__setitem__('cfg', w['cfg'].replace('"fsync" ->', '"fsyncx" ->')))
mut('the vault repo is archived', 'D5', lambda w, b, f, r: [x.__setitem__('name', 'z-archived_' + x['name']) for x in r['repos'] if x['name'] == 'cloud-me-pvt-vault'])
mut('a Kotlin link target drifts', 'D6', lambda w, b, f, r: w.__setitem__('decls', w['decls'].replace('connect-git', 'connect-gitx')))
mut('baked as base64 again', 'D6', lambda w, b, f, r: w.__setitem__('gradle', w['gradle'] + ' UI_CONNECT_LINK_B64'))
mut('wrong prefix', 'D5', lambda w, b, f, r: b['ui']['repo_door']['hold'].__setitem__('name_prefix', 'front-'))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
