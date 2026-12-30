#!/usr/bin/env bash
# Tester (#2091 phase 4): Cloud Me is the sign-in owner, Cloud Account is the door, no session is lost on the way.
#   O1 owner     SignInOwner.isOwner is Cloud Me's package (the one SignInContract.OWNER_PACKAGE names, the applicationId of ac_cloud-me), isDoor is Cloud Account's; the flows other apps ask (mail OAuth) run in the owner or the door only
#   O2 policy    1_cicd's sign-in-owner-guard names ac_cloud-me as owner and aa_cloud-superapp (#2159, it replaced Cloud Account) as the declared door host, requires the owner to hold the engine binding, the forward and the owner check, and allows no other libs:account host
#   O3 door      Cloud Account's provider answers the sign-in state and the session from Cloud Me first and from its own copy second; its OPEN intent forwards to Cloud Me; Cloud Me's vaultstore answers both and only to Cloud Account
#   O4 sessions  the migration runs after the stores in Cloud Me's App, is gated like the store export (Cloud Me only, the revocable grant, a salt), verifies against a manifest, keeps the portal's own expiry, logs and reports no value
#   O5 pages     the three Cloud Account sign-in pages, Drive and Fleet Data are Cloud Me pages (the parity rows say native_page) and Cloud Account links to Cloud Me
# Each check is mutated (planted defect) and must turn red. Static, python3 only.
set -u
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys, copy
root = sys.argv[1]
def rd(p): return open(root + '/' + p, encoding='utf-8').read()
L = 'ab_cloud-libs-shared/libs/'; PR = L + 'account/src/main/java/com/diegonmarcos/superapp/profile/'
T = {'owner': rd(PR + 'SignInOwner.kt'), 'contract': rd(L + 'fleet-endpoints/src/main/kotlin/com/diegonmarcos/superapp/fleetendpoints/SignInContract.kt'),
     'gradle': rd('ac_cloud-me/app/build.gradle'), 'policy': json.loads(rd('1_cicd/src/data/sign-in-owner-guard.json')), 'data': rd(PR + 'AccountData.kt'),
     'vault': rd(PR + 'VaultMigration.kt'), 'mig': rd(PR + 'SignInMigration.kt'), 'lease': rd(PR + 'SessionLease.kt'), 'app': rd('ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/App.kt'),
     'main': rd('z_archive/ac_cloud-account/app/src/main/java/com/diegonmarcos/cloudaccount/MainActivity.kt'), 'bj': json.loads(rd('ac_cloud-me/build.json')),
     'mail1': rd(PR + 'MailOAuthSessions.kt'), 'mail2': rd(PR + 'MailOAuthCodeSessions.kt'), 'mail3': rd(PR + 'MailOAuthCodeActivity.kt')}
def check(n, T):
    f = []
    if n == 'O1':
        o = T['owner']; c = T['contract']
        pk = re.search(r'OWNER_PACKAGE = "([\w.]+)"', c)
        if not pk or not re.search(r"applicationId '%s'" % re.escape(pk.group(1)), T['gradle']): f.append('OWNER_PACKAGE is not the applicationId of ac_cloud-me')
        if 'fun isOwner(ctx: Context): Boolean = ctx.packageName == SignInContract.OWNER_PACKAGE' not in o: f.append('isOwner is not the owner package')
        if 'fun isDoor(ctx: Context): Boolean = ctx.packageName in com.diegonmarcos.superapp.fleetendpoints.AccountDoors.PACKAGES' not in o: f.append('isDoor is not the account door host (Cloud Account or the SuperApp)')
        for k in ('mail1', 'mail2'):
            if 'SignInOwner.isOwner(ctx) || SignInOwner.isDoor(ctx)' not in T[k]: f.append('%s does not run in the owner or the door' % k)
        if 'SignInOwner.isOwner(this) || SignInOwner.isDoor(this)' not in T['mail3']: f.append('the OAuth code activity does not run in the owner or the door')
    elif n == 'O2':
        p = T['policy']
        if p.get('owner') != 'ac_cloud-me': f.append('the policy owner is %s' % p.get('owner'))
        if 'aa_cloud-superapp' not in (p.get('owner_delegates') or {}): f.append('the SuperApp is not the declared door host (#2159)')
        held = {h['file']: ' '.join(h['needles']) for h in p.get('owner_must_hold', [])}
        if 'project(\':libs:account\')' not in held.get('ac_cloud-me/app/build.gradle', ''): f.append('the owner is not required to host libs:account')
        if 'login_poll_ms' not in held.get('ac_cloud-me/build.json', ''): f.append('the owner is not required to bind engines.gh')
        if 'class AccountDoorProvider : AccountData.Provider()' not in ' '.join(v for k, v in held.items() if k.startswith('aa_cloud-superapp/')): f.append('the door host is not required to be the shared provider')
        if 'OWNER_PACKAGE' not in held.get(PR + 'SignInOwner.kt', ''): f.append('the owner check is not required')
        # #2159 the SuperApp is the one declared DOOR HOST (it links libs:account for the doors only); any other allowance is a second host
        extra = [a for a in (p.get('owner_only_libs_allowed') or []) if a.get('path') != 'aa_cloud-superapp/']
        if extra: f.append('an app other than the owner and the SuperApp door host still hosts libs:account by allowance: %s' % extra)
        eng = (T['bj'].get('engines') or {}).get('gh') or {}
        if not eng.get('login_poll_ms'): f.append('the owner binds no gh engine')
    elif n == 'O3':
        d = T['data']; o = T['owner']; v = T['vault']; m = T['main']
        if 'SignInOwner.answer(ctx, provider)' not in d: f.append('the sign-in status is not answered through the owner')
        if 'SignInOwner.session(ctx' not in d: f.append('the session is not answered through the owner')
        if 'fun answer(ctx: Context, provider: String): SignInContract.Status = viaOwner(ctx, provider) ?: local(ctx, provider)' not in o: f.append('the door does not fall back to its own copy')
        if 'return SessionLease.answer(provider, allowed, probe)' not in o: f.append('the door does not fall back to its own session lease')
        if 'if (allowed && isDoor(ctx))' not in o: f.append('the owner is asked for a session of a caller that is not allowed')
        if 'METHOD_SIGNIN_STATUS ->' not in v or 'METHOD_SESSION ->' not in v: f.append('the owner provider answers no sign-in state or session')
        if 'only the account door reads through' not in v: f.append('the owner provider answers an app other than Cloud Account')
        if 'SignInOwner.forward(this' not in m: f.append('Cloud Account does not forward the sign-in pages to Cloud Me')
        if o.count('forward(') < 1 or 'ownerTarget(section, page) ?: SignInContract.forwardTarget(section, page) ?: return false' not in o: f.append('the forward does not map the old page to Cloud Me')
    elif n == 'O4':
        mg = T['mig']; a = T['app']
        if a.find('SignInMigration.run(') < a.find('VaultMigration.run(') or a.find('VaultMigration.run(') < 0: f.append('the sessions are not migrated after the stores')
        for k in ('caller != VaultMigration.ME_PACKAGE', 'VaultMigration.GRANT', 'salt.length < 16'):
            if k not in mg: f.append('the session export lacks the gate ' + k)
        if 'if (own != lines)' not in mg: f.append('the take does not check the export against its manifest')
        if 'SessionLease.snapshot()' not in mg or 'h.second >= lease.expiresAtMs' not in mg: f.append('the take does not verify the lease it reads back')
        if 'held = Held(v, expiresAtMs)' not in T['lease'] or 'ttlMs' in T['lease'][T['lease'].index('fun adopt'):T['lease'].index('fun keepFresh')]: f.append('adopt grants a fresh TTL instead of the portal\'s expiry')
        if 'if (v.isBlank() || expiresAtMs <= clock()) return false' not in T['lease'].replace('val v = cookie.trim()\n        if (cookie', '') and 'expiresAtMs <= clock()' not in T['lease']: f.append('adopt takes a lease that is already dead')
        for l in re.findall(r'\blog\(([^\n]*)\)', mg):
            if re.search(r'cookie|identit|optString|\bv\b', l) and 'rep.line' not in l: f.append('a log call may carry a value: log(%s)' % l[:60])
        if len(re.findall(r'Log\.[dwie]\(', mg)) != 1: f.append('the migration logs through something other than its one sink')
    elif n == 'O5':
        par = T['bj']['ui']['account_parity']
        for k in ('connect/hub', 'connect/signin', 'connect/settings', 'connect/drive', 'activity/fleetdata'):
            if par.get(k, {}).get('mode') != 'native_page': f.append('%s is not a native Cloud Me page' % k)
        if 'FleetDataPage(FleetDataRouting.ACCOUNT' not in rd('ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/AccountPages.kt'): f.append('Fleet Data is not drawn in Cloud Me')
        if 'if (!owner) {' not in rd(PR + 'AccountPages.kt'): f.append('the sign-in page of a non-owner host is not a link page')
    return f
TITLES = {'O1': 'Cloud Me is the owner, Cloud Account the door', 'O2': 'the guard names the owner, the door and what the owner must hold', 'O3': 'the door answers from the owner and forwards to it',
          'O4': 'the sessions migrate verified, gated, with the portal\'s expiry and no value in a log', 'O5': 'the pages are Cloud Me\'s'}
fails = 0
for n, t in TITLES.items():
    r = check(n, T); print('  %s: %s %s' % ('PASS' if not r else 'FAIL', n, t + ('' if not r else ' -> ' + '; '.join(r[:6])))); fails += bool(r)
print('== mutants: each must turn its check red ==')
def mut(name, n, fn):
    global fails
    t = copy.deepcopy(T); fn(t); red = bool(check(n, t)); print('  %s: mutant %s turns %s red' % ('PASS' if red else 'FAIL', name, n)); fails += not red
rp = lambda k, a, b: (lambda t: t.__setitem__(k, t[k].replace(a, b)))
mut('the owner is Cloud Account again', 'O1', rp('owner', 'SignInContract.OWNER_PACKAGE\n', 'SignInContract.ACCOUNT_PACKAGE\n'))
mut('the owner package is another app', 'O1', rp('contract', 'OWNER_PACKAGE = "com.diegonmarcos.cloudme"', 'OWNER_PACKAGE = "com.diegonmarcos.cloudx"'))
mut('the mail OAuth flow loses the door', 'O1', rp('mail1', 'SignInOwner.isOwner(ctx) || SignInOwner.isDoor(ctx)', 'SignInOwner.isOwner(ctx)'))
mut('the policy owner is Cloud Account', 'O2', lambda t: t['policy'].__setitem__('owner', 'ac_cloud-account'))
mut('the door is not declared', 'O2', lambda t: t['policy'].__setitem__('owner_delegates', {}))
mut('the owner is not required to hold the engine', 'O2', lambda t: t['policy'].__setitem__('owner_must_hold', [h for h in t['policy']['owner_must_hold'] if h['file'] != 'ac_cloud-me/build.json']))
mut('another app hosts libs:account by allowance', 'O2', lambda t: t['policy'].__setitem__('owner_only_libs_allowed', [{'path': 'ac_cloud-x/', 'libs': ['libs:account'], 'why': 'x'}]))
mut('the owner binds no gh engine', 'O2', lambda t: t['bj']['engines'].pop('gh'))
mut('the door answers from its own copy only', 'O3', rp('data', 'SignInOwner.answer(ctx, provider)', 'SignInOwner.local(ctx, provider)'))
mut('the door never falls back', 'O3', rp('owner', 'viaOwner(ctx, provider) ?: local(ctx, provider)', 'viaOwner(ctx, provider) ?: SignInContract.missing(provider)'))
mut('the session is asked of the owner for any caller', 'O3', rp('owner', 'if (allowed && isDoor(ctx))', 'if (isDoor(ctx))'))
mut('the owner provider answers any app', 'O3', rp('vault', 'only the account door reads through', 'anybody reads through'))
mut('Cloud Account stops forwarding', 'O3', rp('main', 'SignInOwner.forward(this', 'SignInOwner.noForward(this'))
mut('the sessions migrate before the stores', 'O4', lambda t: t.__setitem__('app', t['app'].replace('VaultMigration.run(this)', 'X.run(this)').replace('SignInMigration.run(this)', 'VaultMigration.run(this)').replace('X.run(this)', 'SignInMigration.run(this)')))
mut('anyone takes the session export', 'O4', rp('mig', 'caller != VaultMigration.ME_PACKAGE', 'false'))
mut('no manifest check', 'O4', rp('mig', 'if (own != lines)', 'if (false)'))
mut('the lease is not read back', 'O4', rp('mig', 'h.second >= lease.expiresAtMs', 'true'))
mut('adopt grants a fresh TTL', 'O4', rp('lease', 'held = Held(v, expiresAtMs)', 'held = Held(v, clock() + TTL_MS)'))
mut('the migration logs a cookie', 'O4', rp('mig', 'log(rep.line)', 'log("took " + payload.optJSONObject("lease")?.optString("cookie"))'))
mut('Fleet Data is a link again', 'O5', lambda t: t['bj']['ui']['account_parity']['activity/fleetdata'].__setitem__('mode', 'open_account'))
mut('Sign-in is a link again', 'O5', lambda t: t['bj']['ui']['account_parity']['connect/signin'].__setitem__('mode', 'open_account'))
print('== RESULT: %d failed ==' % fails)
sys.exit(1 if fails else 0)
PY
