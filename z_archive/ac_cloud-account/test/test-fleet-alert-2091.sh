#!/usr/bin/env bash
# Tester (#2091 P9): the phone's alert outbox declaration matches the server's closed set and is wired.
#   F1 codes   ui.fleet_alert.codes == the server's codes (vendored copy test/data/fleet-alert-server-2091.json; also the sibling checkout when present) and path == the server route
#   F2 ladder  backoff_s is non-empty, non-decreasing, positive; max_queue and ttl_s positive
#   F3 wired   AlertOutbox reads only declared values (no code literal), nothing baked as BuildConfig base64, AlertOutboxTest exists
#   F4 source  AlertDecl (Kotlin) equals build.json::ui.fleet_alert
#   F5 drained AlertTransport posts through the fleet transport (mesh first, public + bearer), the service is a declared fleet endpoint whose route_paths carry the route, the app drains in the foreground and schedules nothing, nothing logs a body
# Mutants turn each red. python3 only.
set -u
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys, copy, os
root = sys.argv[1]; A = root + '/ac_cloud-account/'; L = root + '/ab_cloud-libs-shared/libs/account/'
rd = lambda p: open(p, encoding='utf-8').read()
sib = '/home/user/cloudy-u-containers/infra-api_c3-public-api/build.json'
T = {'d': json.load(open(A + 'build.json'))['ui']['fleet_alert'], 'srv': json.load(open(A + 'test/data/fleet-alert-server-2091.json')),
     'kt': rd(L + 'src/main/java/com/diegonmarcos/cloudaccount/alerts/AlertOutbox.kt'), 'gradle': rd(A + 'app/build.gradle'), 'decl': rd(L + 'src/main/java/com/diegonmarcos/cloudaccount/alerts/AlertDecl.kt'), 'tr': rd(L + 'src/main/java/com/diegonmarcos/cloudaccount/alerts/AlertTransport.kt'), 'fg': rd(A + 'app/src/main/java/com/diegonmarcos/cloudaccount/AccountForeground.kt'), 'bj': json.load(open(A + 'build.json')), 'test': os.path.exists(A + 'app/src/test/java/com/diegonmarcos/cloudaccount/AlertOutboxTest.kt'),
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
        if 'UI_FLEET_ALERT_B64' in T['gradle']: f.append('the declaration is baked as BuildConfig base64 (runtime-data guard)')
        if not T['test']: f.append('AlertOutboxTest is missing')
    elif n == 'F4':
        k = T['decl']
        m = re.search(r'path = "([^"]+)"', k); c = re.search(r'codes = setOf\(([^)]*)\)', k); b = re.search(r'backoffS = listOf\(([^)]*)\)', k)
        q = re.search(r'maxQueue = (\d+)', k); t = re.search(r'ttlS = (\d+)', k)
        if not (m and c and b and q and t): return ['AlertDecl does not declare every field']
        if m.group(1) != d['path']: f.append('path differs')
        if sorted(re.findall(r'"(\w+)"', c.group(1))) != sorted(d['codes']): f.append('codes differ')
        if [int(x) for x in b.group(1).split(',')] != d['backoff_s']: f.append('backoff differs')
        if int(q.group(1)) != d['max_queue'] or int(t.group(1)) != d['ttl_s']: f.append('bounds differ')
        sv = re.search(r'service = "([^"]+)"', k)
        if not sv or sv.group(1) != d.get('service'): f.append('service differs')
    elif n == 'F5':
        svc = [x for x in T['bj']['fleet_endpoints']['services'] if x['id'] == d.get('service')]
        if not svc: f.append('the service %s is not a fleet endpoint' % d.get('service'))
        elif not any(d['path'].startswith(r) for r in svc[0].get('route_paths', [])): f.append('route_paths of %s do not carry %s, so the router would not send it mesh first' % (d.get('service'), d['path']))
        tr = re.sub(r'/\*.*?\*/|^\s*//[^\n]*', '', T['tr'], flags=re.S | re.M)
        if 'FleetHttp.exchange(' not in tr: f.append('the POST does not ride the fleet transport (mesh first, public + bearer)')
        if re.search(r'https?://[a-z0-9.-]+\.diegonmarcos\.com', tr): f.append('a host is typed in the transport; it comes from the fleet declaration')
        if re.search(r'(?i)bearer|authorization', tr): f.append('the transport handles the bearer itself')
        if re.search(r'Log\.|println', tr): f.append('the transport logs')
        if re.search(r'WorkManager|AlarmManager|JobScheduler|startService|enqueue\w*Work', tr + T['fg'].split('fun onForeground')[1].split('fun due')[0]): f.append('the drain schedules something (#1502: Account never wakes itself)')
        if 'AlertDrain.run(' not in T['fg']: f.append('the foreground does not drain the outbox')
    return f
fails = 0
for n, t in (('F1', 'codes and route equal the server'), ('F2', 'the backoff ladder and bounds are sane'), ('F3', 'declared, not baked, unit-tested'), ('F4', 'the Kotlin declaration equals build.json'), ('F5', 'the transport drains the outbox mesh first in the foreground')):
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
mut('baked as base64 again', 'F3', lambda t: t.__setitem__('gradle', t['gradle'] + ' UI_FLEET_ALERT_B64'))
mut('route_paths lose /fleet', 'F5', lambda t: [x.__setitem__('route_paths', ['/health']) for x in t['bj']['fleet_endpoints']['services'] if x['id'] == 'c3-public-api'])
mut('the service is not a fleet endpoint', 'F5', lambda t: t['d'].__setitem__('service', 'nope'))
mut('the POST leaves the fleet transport', 'F5', lambda t: t.__setitem__('tr', t['tr'].replace('FleetHttp.exchange(', 'plain(')))
mut('a host is typed', 'F5', lambda t: t.__setitem__('tr', t['tr'] + '\nval u = "https://c3-public-api.diegonmarcos.com"'))
mut('the transport adds a bearer', 'F5', lambda t: t.__setitem__('tr', t['tr'] + '\nval h = "Authorization"'))
mut('the transport schedules work', 'F5', lambda t: t.__setitem__('tr', t['tr'] + '\nval w = WorkManager.getInstance()'))
mut('the foreground stops draining', 'F5', lambda t: t.__setitem__('fg', t['fg'].replace('AlertDrain.run(', 'x(')))
mut('Kotlin ladder drifts', 'F4', lambda t: t.__setitem__('decl', t['decl'].replace('3600', '7200')))
mut('Kotlin loses a code', 'F4', lambda t: t.__setitem__('decl', t['decl'].replace('"sync_failed", ', '')))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
