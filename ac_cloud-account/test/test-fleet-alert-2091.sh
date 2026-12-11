#!/usr/bin/env bash
# Tester (#2091 P9): the phone's alert outbox declaration matches the server's closed set and is wired.
#   F1 codes   ui.fleet_alert.codes == the server's codes (vendored copy test/data/fleet-alert-server-2091.json; also the sibling checkout when present) and path == the server route
#   F2 ladder  backoff_s is non-empty, non-decreasing, positive; max_queue and ttl_s positive
#   F3 wired   AlertOutbox reads only declared values (no code literal), gradle bakes UI_FLEET_ALERT_B64, AlertOutboxTest exists
# Mutants turn each red. python3 only.
set -u
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys, copy, os
root = sys.argv[1]; A = root + '/ac_cloud-account/'
rd = lambda p: open(p, encoding='utf-8').read()
sib = '/home/user/cloudy-u-containers/infra-api_c3-public-api/build.json'
T = {'d': json.load(open(A + 'build.json'))['ui']['fleet_alert'], 'srv': json.load(open(A + 'test/data/fleet-alert-server-2091.json')),
     'kt': rd(A + 'app/src/main/java/com/diegonmarcos/cloudaccount/alerts/AlertOutbox.kt'), 'gradle': rd(A + 'app/build.gradle'), 'test': os.path.exists(A + 'app/src/test/java/com/diegonmarcos/cloudaccount/AlertOutboxTest.kt'),
     'live': sorted(json.load(open(sib))['fleet_alert']['codes']) if os.path.exists(sib) else None}
def check(n, T):
    f = []; d = T['d']
    if n == 'F1':
        if sorted(d['codes']) != sorted(T['srv']['codes']): f.append('codes differ from the server set: %s' % (set(d['codes']) ^ set(T['srv']['codes'])))
        if d['path'] != T['srv']['route']: f.append('path differs from the server route')
        if T['live'] is not None and T['live'] != sorted(T['srv']['codes']): f.append('the vendored server copy is stale against the sibling checkout')
    elif n == 'F2':
        b = d['backoff_s']
        if not b or any(x <= 0 for x in b) or b != sorted(b): f.append('backoff_s is not a positive non-decreasing ladder')
        if d['max_queue'] <= 0 or d['ttl_s'] <= 0: f.append('max_queue / ttl_s not positive')
    elif n == 'F3':
        if re.search(r'"(bundle_stale|write_back_needed|token_mismatch|sync_failed|drive_unreachable|vault_unreadable)"', T['kt']): f.append('AlertOutbox restates a code literal')
        if 'UI_FLEET_ALERT_B64' not in T['gradle']: f.append('gradle does not bake the declaration')
        if not T['test']: f.append('AlertOutboxTest is missing')
    return f
fails = 0
for n, t in (('F1', 'codes and route equal the server'), ('F2', 'the backoff ladder and bounds are sane'), ('F3', 'declared, baked, unit-tested')):
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r)))); fails += bool(r)
print('== mutants ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
mut('a code the server lacks', 'F1', lambda t: t['d']['codes'].append('free_text'))
mut('wrong route', 'F1', lambda t: t['d'].__setitem__('path', '/x'))
mut('a decreasing ladder', 'F2', lambda t: t['d'].__setitem__('backoff_s', [600, 30]))
mut('an empty ladder', 'F2', lambda t: t['d'].__setitem__('backoff_s', []))
mut('a code literal in Kotlin', 'F3', lambda t: t.__setitem__('kt', t['kt'] + '\nval x = "sync_failed"'))
mut('gradle stops baking', 'F3', lambda t: t.__setitem__('gradle', t['gradle'].replace('UI_FLEET_ALERT_B64', 'X')))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
