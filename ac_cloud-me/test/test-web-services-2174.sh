#!/usr/bin/env bash
# Tester (#2174, NEVER SIMPLIFY): Cloud Me > Profile > Connect gained a second table, Web Services, directly after Providers: every browser and web sign-in on the phone, active
# AND expired, as METADATA. Static, python3 only; each check is mutated (a planted defect) and must turn red.
#   W1 order    the Web Services table is drawn right after the Providers table, in Connect
#   W2 parity   Providers and every earlier Connect field stay (the seven providers, IDs, identity card, Scan, detail menus); the table uses the dense blocks, no chip or tab row
#   W3 classify Active / Expired by expiry (session cookies have none); an expired or purged sign-in is kept in the ledger, never dropped
#   W4 sources  every store is a row: the five browsers (installed or not, with the reason), the passkey store, Cloud Browser over its door, accounts, the fleet's OAuth grants
#   W5 no value NO cookie or token value is read: the only SQL names metadata columns, a row/cookie has no value field, no token getter, no log, no value in the ledger (both apps)
#   W6 door     Cloud Browser serves the metadata behind the signature permission; Cloud Me can see the other browsers' packages
#   W7 tests    the JVM suites exist (WebServices2174Test, WebAuthMeta2174Test)
set -u
ROOT="${CLOUD_ANDROID_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && while [ "$PWD" != "/" ] && [ ! -e "$PWD/.git" ]; do cd ..; done; printf '%s' "$PWD")}"
exec python3 -I - "$ROOT" <<'PY'
import json, re, sys
root = sys.argv[1]
ME = 'ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/'
BR = 'ac_cloud-browser/app/src/main/java/com/diegonmarcos/cloudbrowser/provider/'
FILES = {'tabs': ME + 'ProfileTabs.kt', 'ws': ME + 'WebServices.kt', 'scan': ME + 'WebServicesScan.kt', 'table': ME + 'WebServicesTable.kt', 'me_manifest': 'ac_cloud-me/app/src/main/AndroidManifest.xml',
         'connect': 'ac_cloud-me/data/ui/me-profile/connect.json', 'bmeta': BR + 'WebAuthMeta.kt', 'bprov': BR + 'WebAuthMetaProvider.kt', 'bman': 'ac_cloud-browser/app/src/main/AndroidManifest.xml',
         'mtest': 'ac_cloud-me/app/src/test/java/com/diegonmarcos/cloudme/WebServices2174Test.kt', 'btest': 'ac_cloud-browser/app/src/test/java/com/diegonmarcos/cloudbrowser/WebAuthMeta2174Test.kt'}
def rd(p):
    try: return open(root + '/' + p, encoding='utf-8').read()
    except OSError: return ''
BASE = {k: rd(v) for k, v in FILES.items()}
def code(s): return re.sub(r'(?ms)/\*.*?\*/|^[ \t]*//[^\n]*', '', s)
def check(n, T):
    f = []; tabs = T['tabs']
    if n == 'W1':
        a = tabs.find('"me:connect:providers"'); b = tabs.find('WebServicesTable(tick)')
        if a < 0 or b < 0: f.append('Connect has no Providers table or no Web Services table')
        elif a > b: f.append('Web Services is drawn BEFORE Providers')
        elif 'DenseGroup(' in tabs[a:b]: f.append('another table sits between Providers and Web Services')
        if b >= 0 and 'private fun SyncTab' in tabs and b > tabs.find('private fun SyncTab'): f.append('Web Services is not inside the Connect tab')
    elif n == 'W2':
        for k in ('IdentityCard(card, onFix = { tick++ }, fixLabel = "Scan")', 'KitAction("Scan", "me:connect:scan")', 'DetailMenus(details, "connect", open)', 'DenseGroup("IDs by provider", "me:connect:ids")',
                  'DenseGroup("Providers · connect one or more", "me:connect:providers")', '"me:connect:provider:" + pr.id', '"Sign in", "Add account" ->', 'idsSummary(scan.providers)'):
            if k not in tabs: f.append('Connect lost %s' % k)
        try:
            ids = [p['id'] for p in json.loads(T['connect'])[0]['providers']]
            if ids != ['cloud-drive', 'external-drive', 'cloudflare', 'cloud-authelia', 'github', 'gitea', 'google']: f.append('the declared providers changed: %s' % ids)
        except Exception as e: f.append('connect.json unreadable: %s' % e)
        t = T['table']
        for k in ('DenseHeader(', 'DenseRow(', 'onToggle'):
            if k not in t: f.append('the table is not drawn with %s' % k)
        if re.search(r'NavBarTopSecondRow|PageTabs|TabRow|FilterChip|FlowRow|AssistChip|KitChip|LazyRow', t + tabs): f.append('a custom tab or chip row is drawn')
    elif n == 'W3':
        w = T['ws']
        if not re.search(r'fun classify\(expiry: Long\?, now: Long\): State = if \(expiry != null && expiry > 0L && expiry <= now\) State.EXPIRED else State.ACTIVE', w): f.append('classify is not "expired only when an expiry has passed"')
        if 'val session = cs.any { !it.persistent || it.expires <= 0L }' not in w or 'val expiry = if (session) null' not in w: f.append('session cookies are not Active with no expiry')
        if 'State.EXPIRED, note = "no longer in the store"' not in w: f.append('a purged sign-in is not kept as Expired')
        if '(cur + kept)' not in w: f.append('the merge no longer returns the kept rows')
        if 'prefs.edit().putString(KEY, WebServices.encode(out))' not in T['scan']: f.append('the ledger is not written back')
    elif n == 'W4':
        w = T['ws']; s = T['scan']
        for b in ('Chrome', 'Samsung Internet', 'Firefox', 'Brave', 'Edge'):
            if '"%s"' % b not in w: f.append('browser %s is not listed' % b)
        if 'for (b in WebServices.BROWSERS) found += WebServices.browserRow(b, install(ctx, b.pkg))' not in s: f.append('a browser is not a row, installed or not')
        if 'fun browserRow(' not in w or 'if (install == null) unreadable(' not in w or 'uid 2000' not in w: f.append('browserRow has no exact reason')
        if 'PASSKEY_SRC, "—", WebServices.PASSKEY, WebServices.PASSKEY_REASON' not in s: f.append('the passkey store is not a row')
        for k in ('ownStore(ctx, now)', 'cloudBrowser(ctx, now)', 'accounts(ctx)', 'grants(ctx, now)'):
            if 'add(' not in s or k not in s: f.append('source %s is not scanned' % k)
        if 'content://$BROWSER_PKG.webauth/cookies' not in s: f.append('Cloud Browser is not read over its door')
        if 'AuthMethod.WEB_OAUTH' not in s: f.append('the fleet OAuth grants are not read')
        if re.search(r'proxy|reachable|ping', code(w + s), re.I): f.append('a proxy status instead of the real reason')
    elif n == 'W5':
        w = T['ws']; s = T['scan']; tb = T['table']
        m = re.search(r'const val SQL = "([^"]*)"', w); sql = m.group(1).lower() if m else ''
        if not sql or 'value' in sql or '*' in sql: f.append('Cloud Me runs a statement that can read a value: %r' % sql)
        m = re.search(r'const val SQL = "([^"]*)"', T['bmeta']); bsql = m.group(1).lower() if m else ''
        if not bsql or 'value' in bsql or '*' in bsql: f.append('Cloud Browser runs a statement that can read a value: %r' % bsql)
        if 'rawQuery(WebServices.SQL' not in s: f.append('the scan runs another statement than WebServices.SQL')
        if 'rawQuery(WebAuthMeta.SQL' not in T['bprov']: f.append('the door runs another statement than WebAuthMeta.SQL')
        for nm, cls in (('Row', 'data class Row\\((.*?)\\n    \\)'), ('Cookie', 'data class Cookie\\((.*?)\\)\\n')):
            mm = re.search(cls, w, re.S)
            if not mm: f.append('data class %s not found' % nm); continue
            names = re.findall(r'val (\w+):', mm.group(1))
            want = ['source', 'domain', 'kind', 'firstSeen', 'lastUsed', 'expiry', 'state', 'note'] if nm == 'Row' else ['host', 'name', 'created', 'lastUsed', 'expires', 'persistent']
            if names != want: f.append('%s fields are %s, not exactly the metadata' % (nm, names))
        bad = r'encrypted_value|getBlob|getAuthToken|peekAuthToken|getPassword|getUserData|getCookie|android\.util\.Log|\bLog\.|println|Timber|printStackTrace'
        for nm, src in (('WebServices', w), ('WebServicesScan', s), ('WebServicesTable', tb), ('WebAuthMeta', T['bmeta']), ('WebAuthMetaProvider', T['bprov'])):
            if re.search(bad, code(src)): f.append('%s reads a value, calls a token getter or logs: %s' % (nm, re.search(bad, code(src)).group(0)))
        enc = re.search(r'fun encode\(.*?\n    }\.toString\(\)', w, re.S)
        if not enc or re.search(r'put\("(value|token|secret|cookie|password|cred)', enc.group(0), re.I): f.append('the ledger writes a value')
        if re.search(r'put\("(value|token|secret|cookie|password)', code(s) + code(T['bprov']), re.I): f.append('a value is put somewhere')
    elif n == 'W6':
        bm = T['bman']; tag = bm.split('.provider.WebAuthMetaProvider')[-1].split('>')[0] if '.provider.WebAuthMetaProvider' in bm else ''
        if 'android:permission="com.diegonmarcos.cloud.permission.CONSTELLATION_DATA"' not in tag or '${applicationId}.webauth' not in tag: f.append('the door is not behind the signature permission')
        if 'WebAuthMeta.allowed(' not in T['bprov'] or 'throw SecurityException' not in T['bprov']: f.append('the door does not re-check the caller')
        if 'insert' in code(T['bprov']) and 'Uri? = null' not in T['bprov']: f.append('the door writes')
        for p in ('com.android.chrome', 'com.sec.android.app.sbrowser', 'org.mozilla.firefox', 'com.brave.browser', 'com.microsoft.emmx'):
            if '<package android:name="%s" />' % p not in T['me_manifest']: f.append('Cloud Me cannot see %s' % p)
    elif n == 'W7':
        for k, names in (('mtest', ('a future expiry is Active', 'a sign-in the browser purged stays as Expired', 'every other browser is a row with its exact reason', 'Web Services is drawn right after Providers', 'Providers and every earlier Connect field stay', 'a cookie file full of secrets yields rows')), ('btest', ('the statement names metadata columns and never a value column',))):
            for nme in names:
                if nme not in T[k]: f.append('test missing: %s' % nme)
    return f
CHECKS = {'W1': 'Web Services is right after Providers', 'W2': 'Providers and every Connect field stay, dense blocks only', 'W3': 'Active/Expired by expiry, nothing dropped', 'W4': 'every store is a row, unreadable ones with the reason',
          'W5': 'no cookie or token value is read, logged, stored or sent', 'W6': 'the door is signature-guarded, the browsers are visible', 'W7': 'the JVM suites exist'}
fails = 0
for n, d in CHECKS.items():
    r = check(n, BASE)
    if r: fails += 1; print('  FAIL: %s %s' % (n, d)); [print('        ' + x) for x in r]
    else: print('  PASS: %s %s' % (n, d))
def mut(name, n, key, old, new, count=1):
    global fails
    if old not in BASE[key]: print('  FAIL: mutant "%s": its anchor is gone from %s' % (name, key)); fails += 1; return
    T = dict(BASE); T[key] = BASE[key].replace(old, new, count)
    if check(n, T): print('  PASS: mutant "%s" is red (%s)' % (name, n))
    else: print('  FAIL: mutant "%s" stayed green' % name); fails += 1
def move_after_providers(s):
    s = s.replace('        WebServicesTable(tick)\n', '', 1); i = s.index('        DenseGroup("Providers · connect one or more"'); return s[:i] + '        WebServicesTable(tick)\n' + s[i:]
T = dict(BASE); T['tabs'] = move_after_providers(BASE['tabs'])
print('  PASS: mutant "Web Services before Providers" is red (W1)' if check('W1', T) else '  FAIL: mutant "Web Services before Providers" stayed green'); fails += 0 if check('W1', T) else 1
mut('the Web Services table is gone', 'W1', 'tabs', 'WebServicesTable(tick)', 'x()')
mut('the Providers group is gone', 'W2', 'tabs', 'DenseGroup("Providers · connect one or more", "me:connect:providers")', 'DenseGroup("Providers", "me:connect:providers")')
mut('IDs by provider is gone', 'W2', 'tabs', 'DenseGroup("IDs by provider", "me:connect:ids")', 'DenseGroup("IDs", "x")')
mut('a provider is removed from the declaration', 'W2', 'connect', '"id": "gitea"', '"id": "gitea2"')
mut('a chip row is drawn', 'W2', 'table', 'DenseRow(r.domain', 'FilterChip(r.domain')
mut('the table drops the fold header', 'W2', 'table', 'DenseHeader(', 'Text(')
mut('Expired is no longer by expiry', 'W3', 'ws', 'expiry <= now) State.EXPIRED', 'expiry < 0) State.EXPIRED')
mut('a session cookie gets an expiry', 'W3', 'ws', 'val expiry = if (session) null', 'val expiry = if (false) null')
mut('a purged sign-in is dropped', 'W3', 'ws', '(cur + kept)', '(cur)')
mut('the ledger is not written back', 'W3', 'scan', 'prefs.edit().putString(KEY, WebServices.encode(out)).apply()', 'out.size')
mut('the browsers are not rows', 'W4', 'scan', 'for (b in WebServices.BROWSERS) found += WebServices.browserRow(b, install(ctx, b.pkg))', '')
mut('a browser is skipped', 'W4', 'ws', 'BrowserSpec("Brave", "com.brave.browser"), ', '')
mut('the passkey row is gone', 'W4', 'scan', 'found += WebServices.unreadable(PASSKEY_SRC', 'found += listOf<WebServices.Row>().size.let { WebServices.unreadable("x"')
mut('a proxy status replaces the reason', 'W4', 'ws', 'which Android lets only', 'which is reachable, ping ok, only')
mut('a value field is added to a row', 'W5', 'ws', 'val note: String = "",\n    )', 'val note: String = "", val value: String = "",\n    )')
mut('a value field is added to a cookie', 'W5', 'ws', 'val persistent: Boolean)', 'val persistent: Boolean, val v: String)')
mut('the SQL reads value', 'W5', 'ws', 'is_persistent FROM', 'is_persistent, value FROM')
mut('the SQL reads encrypted_value', 'W5', 'ws', 'SELECT host_key,', 'SELECT encrypted_value, host_key,')
mut('the SQL selects star', 'W5', 'ws', 'SELECT host_key, name, creation_utc, last_access_utc, expires_utc, is_persistent FROM', 'SELECT * FROM')
mut("Cloud Browser's door reads value", 'W5', 'bmeta', 'is_persistent FROM cookies', 'is_persistent, value FROM cookies')
mut('the scan logs', 'W5', 'scan', 'val files = File(ctx.dataDir', 'android.util.Log.d("ws", "x"); val files = File(ctx.dataDir')
mut('the door logs', 'W5', 'bprov', 'val out = MatrixCursor', 'android.util.Log.d("ws", "x"); val out = MatrixCursor')
mut('a token getter is called', 'W5', 'scan', 'val list = AccountManager.get(ctx).accounts', 'AccountManager.get(ctx).getPassword(null); val list = AccountManager.get(ctx).accounts')
mut('the cookie value is read through the CookieManager', 'W5', 'scan', 'runCatching { android.webkit.CookieManager.getInstance().flush() }', 'runCatching { android.webkit.CookieManager.getInstance().getCookie("x") }')
mut('the ledger stores a value', 'W5', 'ws', '.put("note", r.note)', '.put("note", r.note).put("value", r.domain)')
mut('the door loses its permission', 'W6', 'bman', 'android:authorities="${applicationId}.webauth"\n            android:exported="true"\n            android:permission="com.diegonmarcos.cloud.permission.CONSTELLATION_DATA"', 'android:authorities="${applicationId}.webauth"\n            android:exported="true"')
mut('the door stops checking the caller', 'W6', 'bprov', 'throw SecurityException', 'error')
mut('Cloud Me cannot see Chrome', 'W6', 'me_manifest', '<package android:name="com.android.chrome" />', '')
mut('the unit suite is gone', 'W7', 'mtest', 'a cookie file full of secrets yields rows', 'x')
print('ALL GREEN' if fails == 0 else 'RED (%d)' % fails)
sys.exit(1 if fails else 0)
PY
