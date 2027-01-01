#!/usr/bin/env bash
# Tester (#2528): no real identity or account number is in the wallet's public sources, nor in the built web page (CLOUD_WEB_DIST, the
# wasm job). Numbers are recognised by their own check digits (IBAN mod 97, Spanish DNI / NIE letter, Brazilian CPF), so the declared
# mocks (zeros, the documentation examples) pass and a real one cannot. The wallet.json declarations must name private paths, never
# values. Mutants plant synthetic valid numbers, computed here, and each must turn the guard red.
set -u
APP="${WALLET_APP:-$(cd "$(dirname "$0")/.." && pwd)}"
ROOT="${WALLET_ROOT:-$APP/..}"
export APP ROOT
check() {
  python3 - <<'PY'
import json, os, re, sys
app, root = os.environ['APP'], os.environ['ROOT']
libs = os.path.join(root, 'ab_cloud-libs-shared/libs')
LEN = {'AT': 20, 'BE': 16, 'BR': 29, 'CH': 21, 'DE': 22, 'ES': 24, 'FR': 27, 'GB': 22, 'IE': 22, 'IT': 27, 'LT': 20, 'LU': 20, 'NL': 18, 'PT': 25}
EXAMPLES = {'12345678Z', '99999999R', '00000000T', 'X0000000T', '123.456.789-09'}   # published documentation examples and the declared mocks
def iban(s):
    s = s.replace(' ', '')
    return LEN.get(s[:2]) == len(s) and int(''.join(str(int(c, 36)) for c in s[4:] + s[:4])) % 97 == 1
def dni(s):
    n = s[:-1].translate(str.maketrans('XYZ', '012'))
    return 'TRWAGMYFPDXBNJZSQVHLCKE'[int(n) % 23] == s[-1]
def cpf(s):
    d = [int(c) for c in s if c.isdigit()]
    if len(set(d)) == 1 or d[:3] == [0, 0, 0]: return False
    for n in (9, 10):
        if sum(v * (n + 1 - i) for i, v in enumerate(d[:n])) * 10 % 11 % 10 != d[n]: return False
    return True
RULES = [
    ('IBAN', re.compile(r'(?<![A-Za-z0-9])([A-Z]{2}\d{2}(?: ?[A-Z0-9]{4}){2,6}(?: ?[A-Z0-9]{1,3})?)(?![A-Za-z0-9])'), iban),
    ('DNI/NIE', re.compile(r'(?<![A-Za-z0-9])(\d{8}[A-Z]|[XYZ]\d{7}[A-Z])(?![A-Za-z0-9])'), lambda s: not s.startswith(('0000', 'X000')) and dni(s)),
    ('CPF', re.compile(r'(?<![0-9.])(\d{3}\.\d{3}\.\d{3}-\d{2})(?![0-9])'), cpf),
    ('CPF', re.compile(r'(?i)\bcpf\b\W{1,4}(\d{11})(?!\d)'), cpf),
]
def files():
    for base in (os.path.join(app, 'app/src'), os.path.join(app, 'app/build.gradle'), os.path.join(app, 'build.json'), os.path.join(app, 'test'),
                 os.path.join(libs, 'wallet/src'), os.path.join(libs, 'vcard/src')):
        if os.path.isfile(base): yield base
        for d, _, fs in os.walk(base):
            for f in fs:
                if not f.endswith(('.webp', '.png', '.jpg')): yield os.path.join(d, f)
    dist = os.environ.get('CLOUD_WEB_DIST', '')
    for d, _, fs in os.walk(dist) if dist else ():
        for f in fs:   # skiko is the renderer: third-party binary, no string of ours
            if not f.startswith('skiko') and not f.endswith(('.webp', '.png', '.jpg', '.ttf')): yield os.path.join(d, f)
p = []
for path in files():
    raw = open(path, 'rb').read()
    texts = [raw.decode('utf-8', 'ignore')]
    if path.endswith('.wasm'): texts += [raw.decode('utf-16-le', 'ignore'), raw[1:].decode('utf-16-le', 'ignore')]   # Kotlin/Wasm literals
    for kind, rx, real in RULES:
        for text in texts:
            for m in rx.finditer(text):
                if m.group(1) not in EXAMPLES and real(m.group(1)):
                    p.append('a %s with valid check digits is in %s' % (kind, os.path.relpath(path, root)))   # the number is never printed
wallet = json.load(open(os.path.join(app, 'app/src/main/assets/wallet.json')))
for d in wallet.get('documents', []):
    for path in list(d.get('from', {}).values()) + [e[1] for e in d.get('extra', [])]:
        if not re.fullmatch(r'(ids\.(es|br)|idFields\.(es|br)\.[A-Za-z0-9]+)', path): p.append('document %s declares a value, not a private path' % d['id'])
    if set(d) - {'id', 'country', 'type', 'title', 'scan', 'records', 'kind', 'image', 'drawn', 'from', 'issuer', 'extra'}:
        p.append('document %s holds an undeclared key' % d['id'])
for label, key, mock in wallet.get('account', {}).get('rows', []):
    if key == 'iban' and re.search(r'[1-9]', mock): p.append('the mock IBAN is not all zeros')
if not wallet.get('documents') or not wallet.get('account'): p.append('the documents or the account declaration is gone')
print('; '.join(sorted(set(p))) or 'OK')
sys.exit(1 if p else 0)
PY
}
[ -n "${WALLET_MUT:-}" ] && { check >/dev/null; exit $?; }
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
if out="$(check)"; then ok "no real identity or account number in the sources${CLOUD_WEB_DIST:+ and the built page}"; else bad "$out"; fi

TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
# synthetic numbers with correct check digits, made now
read -r IBAN DNI NIE CPF < <(python3 - <<'PY'
bban = '2100' '0418' '4502' '0005' '1332'
chk = 98 - int(''.join(str(int(c, 36)) for c in bban + 'ES00')) % 97
dni = 48213907
nie = 7391482
base = [int(c) for c in '481' '390' '275']
for n in (9, 10): base.append(sum(v * (n + 1 - i) for i, v in enumerate(base[:n])) * 10 % 11 % 10)
s = ''.join(map(str, base))
print('ES%02d%s' % (chk, bban), '%d%s' % (dni, 'TRWAGMYFPDXBNJZSQVHLCKE'[dni % 23]), 'X%07d%s' % (nie, 'TRWAGMYFPDXBNJZSQVHLCKE'[nie % 23]),
      '%s.%s.%s-%s' % (s[:3], s[3:6], s[6:9], s[9:]))
PY
)
J=ac_cloud-wallet/app/src/main/assets/wallet.json
K=ab_cloud-libs-shared/libs/wallet/src/commonMain/kotlin/com/diegonmarcos/superapp/wallet/WalletModel.kt
copy() {
  D="$TMP/m"; rm -rf "$D"; mkdir -p "$D/ac_cloud-wallet" "$D/ab_cloud-libs-shared/libs" "$D/dist"
  cp -r "$APP/app" "$APP/test" "$APP/build.json" "$D/ac_cloud-wallet/"
  cp -r "$ROOT/ab_cloud-libs-shared/libs/wallet" "$ROOT/ab_cloud-libs-shared/libs/vcard" "$D/ab_cloud-libs-shared/libs/"
}
expect_red() { if CLOUD_WEB_DIST="$D/dist" WALLET_MUT=1 WALLET_APP="$D/ac_cloud-wallet" WALLET_ROOT="$D" bash "$0"; then bad "mutation survived: $1"; else ok "mutation caught: $1"; fi; }
mutate() {  # mutate <label> <path under the copy root> <old> <new>
  copy
  python3 - "$D/$2" "$3" "$4" <<'PY' || { bad "mutation not applied: $1"; return; }
import sys
p, old, new = sys.argv[1:4]
s = open(p, encoding='utf-8').read()
if old not in s: sys.exit(1)
open(p, 'w', encoding='utf-8').write(s.replace(old, new, 1))
PY
  expect_red "$1"
}
mutate "a real IBAN as the account's mock" $J 'LT00 0000 0000 0000 0000' "$IBAN"
mutate "a DNI in a source file" $K 'const val NOT_LOADED = "' "const val NOT_LOADED = \"$DNI "
mutate "a NIE in the declaration" $J '"title": "NIE / residence"' "\"title\": \"NIE $NIE\""
mutate "a CPF in the declaration" $J '"title": "CPF"' "\"title\": \"CPF $CPF\""
mutate "a document declares a value instead of a path" $J '"number": "ids.es"' '"number": "a-value"'
copy; python3 -c 'import sys; open(sys.argv[1], "wb").write(b"\x00asm" + sys.argv[2].encode("utf-16-le"))' "$D/dist/app.wasm" " $DNI "; expect_red "a DNI baked into the wasm"
echo
echo "== RESULT: $PASS passed, $FAIL failed =="
[ "$FAIL" -eq 0 ]
