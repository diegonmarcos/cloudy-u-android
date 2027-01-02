#!/usr/bin/env bash
# Tester (#2489): no field of the previous wallet.json is lost, every document has its images, nothing 3D is left, the pay cards
# carry no private digits, the images are in the licence inventory and the memory budget is declared. The behaviour (filters, mock
# generator, private line) is MEASURED by libs:wallet's WalletData2489Test (CI tests.unit).
set -u
APP="${WALLET_APP:-$(cd "$(dirname "$0")/.." && pwd)}"
ROOT="${WALLET_ROOT:-$APP/..}"
export APP ROOT
check() {
  python3 - <<'PY'
import json, os, re, sys
app, root = os.environ['APP'], os.environ['ROOT']
lib = os.path.join(root, 'ab_cloud-libs-shared/libs/wallet')
images = os.path.join(lib, 'src/main/assets/wallet')
now = json.load(open(os.path.join(app, 'app/src/main/assets/wallet.json')))
before = json.load(open(os.path.join(app, 'test/wallet-before-2489.json')))
p = []
# parity: every entry and field of the previous version; an id's / doc's number and tagline are generated (MockDocument)
for section, entries in before.items():
    have = {e['id']: e for e in now.get(section, [])}
    for old in entries:
        new = have.get(old['id'])
        if new is None:
            p.append('%s %s is gone' % (section, old['id']))
            continue
        for key, value in old.items():
            if section in ('ids', 'docs') and key in ('number', 'tagline'):
                if key in new: p.append('%s: %s must be generated, not declared' % (old['id'], key))
            elif new.get(key) != value:
                p.append('%s lost or changed %s' % (old['id'], key))
def image(name, why):
    if not os.path.isfile(os.path.join(images, name + '.webp')): p.append('%s: image %s is missing' % (why, name))
for e in now['ids'] + now['docs']:
    for side in ('front', 'back'):
        face = now['specimens'].get(e['kind'], {}).get(side)
        image(face['image'] if face else 'plain_document_' + side, '%s %s' % (e['id'], side))
for e in now['passes'] + now['tickets'] + now['bookings']:
    for side in ('front', 'back'):
        image('plain_%s_%s' % (e['kind'], side), e['id'])
# #2537 six Revolut cards with their art, one mock Wise and one mock Santander drawn on their accent colour
banks = sorted(c['tagline'].split(' · ')[0] for c in now['cards'])
if banks != ['Revolut'] * 6 + ['Santander', 'Wise']: p.append('Pay holds the banks %s, not six Revolut, one Santander, one Wise' % banks)
for c in now['cards']:
    if c['tagline'].startswith('Revolut') or 'image' in c: image(c.get('image', ''), c['id'])
    elif c.get('status') != 'private': p.append('%s: a mock card is not private' % c['id'])
    for key, value in c.items():
        if key != 'accent' and re.search(r'\d{4}|\d\d/\d\d', str(value)): p.append('%s: %s holds private digits' % (c['id'], key))
# nothing 3D left, and no dependency that would draw it
banned = re.compile(r'card3d|wallet3d|filament|sceneview|cameraDistance|rotation[XY]\b|\.gl(b|tf)\b|LogStore')
for base in [os.path.join(app, 'app'), os.path.join(lib, 'build.gradle')] + [os.path.join(lib, 'src', s) for s in ('main', 'commonMain', 'androidMain', 'wasmJsMain')]:
    files = [base] if os.path.isfile(base) else [os.path.join(d, f) for d, _, fs in os.walk(base) if '/build/' not in d + '/' for f in fs]
    for f in files:
        if re.search(r'\.gl(b|tf)$|wallet3d', f): p.append('3D file left: ' + f)
        elif f.endswith(('.kt', '.gradle', '.xml', '.json')) and banned.search(open(f, encoding='utf-8').read()):
            p.append('3D renderer left in ' + f)
inventory = json.load(open(os.path.join(root, 'licenses/inventory.json')))['entries']
if 'vendored:ab_cloud-libs-shared/libs/wallet/src/main/assets/wallet' not in inventory: p.append('images not in the licence inventory')
notice = open(os.path.join(images, 'NOTICE.md'), encoding='utf-8').read()
for f in os.listdir(images):
    if f.endswith('.webp') and not f.startswith(('plain_', 'card_')) and f not in notice: p.append('%s has no source in NOTICE.md' % f)
if not json.load(open(os.path.join(app, 'build.json')))['tests'].get('memory', {}).get('max_pss_kb', 0) > 0: p.append('no memory budget')
print('; '.join(p) or 'OK')
sys.exit(1 if p else 0)
PY
}
[ -n "${WALLET_MUT:-}" ] && { check >/dev/null; exit $?; }
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
if out="$(check)"; then ok "parity, images, no 3D, private digits, licence, budget"; else bad "$out"; fi

TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
mutate() {  # mutate <label> <path under the copy root> <old> <new>
  local d="$TMP/m"; rm -rf "$d"; mkdir -p "$d/ac_cloud-wallet" "$d/ab_cloud-libs-shared/libs" "$d/licenses"
  cp -r "$APP/app" "$APP/test" "$APP/build.json" "$d/ac_cloud-wallet/"
  cp -r "$ROOT/ab_cloud-libs-shared/libs/wallet" "$d/ab_cloud-libs-shared/libs/wallet"; cp "$ROOT/licenses/inventory.json" "$d/licenses/"
  python3 - "$d/$2" "$3" "$4" <<'PY' || { bad "mutation not applied: $1"; return; }
import sys
p, old, new = sys.argv[1:4]
s = open(p, encoding='utf-8').read()
if old not in s: sys.exit(1)
open(p, 'w', encoding='utf-8').write(s.replace(old, new, 1))
PY
  if WALLET_MUT=1 WALLET_APP="$d/ac_cloud-wallet" WALLET_ROOT="$d" bash "$0"; then bad "mutation survived: $1"; else ok "mutation caught: $1"; fi
}
W=ac_cloud-wallet/app/src/main/assets/wallet.json
mutate "an event loses its location" $W '"eventLocation"' '"eventPlace"'
mutate "a document entry is dropped" $W '"id": "id_es_nie"' '"id": "id_es_nie_gone"'
mutate "a specimen image goes missing" $W '"image": "es_dni_front"' '"image": "es_dni_none"'
mutate "a Revolut card loses its art" $W '"image": "card_general_any",' ''
mutate "the Wise card goes" $W '"tagline": "Wise · Virtual"' '"tagline": "Revolut · Virtual"'
mutate "a mock card is not private" $W '"account": "EUR",
      "status": "private"
    },
    {
      "id": "card_santander_physical"' '"account": "EUR",
      "status": "ready"
    },
    {
      "id": "card_santander_physical"'
mutate "a card carries its number" $W '"account": "EUR"' '"account": "EUR", "number": "1234"'
mutate "a 3D modifier comes back" ab_cloud-libs-shared/libs/wallet/src/commonMain/kotlin/com/diegonmarcos/superapp/wallet/WalletTicketUi.kt 'PageBg' 'PageBg.card3d()'
mutate "the images leave the licence inventory" licenses/inventory.json 'vendored:ab_cloud-libs-shared/libs/wallet/src/main/assets/wallet' 'vendored:none'
mutate "the memory budget is removed" ac_cloud-wallet/build.json '"max_pss_kb"' '"max_kb"'
echo
echo "== RESULT: $PASS passed, $FAIL failed =="
[ "$FAIL" -eq 0 ]
