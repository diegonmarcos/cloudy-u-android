#!/usr/bin/env bash
# Tester (#2528): what was ordered off the wallet stays off (the Virtual Business Card, the imported vCard, General-Contactless, the
# All / Revolut / Cash / Crypto pills), Pay keeps the one Cards pill and the Account Transfer card, and the app draws the universal ID
# cards from cloud-me-api's copy, the one Cloud Me reads. Behaviour: WalletParity2528Test. Mutants must turn it red.
set -u
APP="${WALLET_APP:-$(cd "$(dirname "$0")/.." && pwd)}"
ROOT="${WALLET_ROOT:-$APP/..}"
check() {
  python3 - "$APP" "$ROOT" <<'PY'
import json, os, re, sys
app, root = sys.argv[1:3]
read = lambda *p: open(os.path.join(*p), encoding='utf-8').read()
w = json.loads(read(app, 'app/src/main/assets/wallet.json'))
p = []
retired = {'vcard_imported_1', 'vcard_profile', 'card_general_contactless'}
if set(w['home'].get('retired', [])) != retired: p.append('home.retired is not exactly the three ordered off')
if w['home']['defaultCard'] in retired: p.append('the default card is a removed one')
kept = {c['id'] for c in w['cards'] if c['tagline'].startswith('Revolut')} - retired
if len(kept) != 5: p.append('%d Revolut cards are left, not 5' % len(kept))
card = w['account'].get('card', {})
if card.get('id') != 'account_transfer' or card.get('brand') != 'Account Transfer': p.append('no Account Transfer card is declared')
if not os.path.isfile(os.path.join(root, 'ab_cloud-libs-shared/libs/wallet/src/main/assets/wallet/%s.webp' % card.get('image'))): p.append('the card has no face')
for key in ('revolut.', 'paypal.', 'wise.'):
    rows = [r for r in w['account']['rows'] if r[1].startswith(key)]
    if not rows or any(r[2] for r in rows): p.append('%s rows are missing or hold a value' % key)
pay = next(s for s in json.loads(read(app, 'build.json'))['ui']['sections'] if s['id'] == 'pay')
if [x['label'] for x in pay['pages']] != ['Cards']: p.append('the Pay pills are %s, not Cards alone' % [x['label'] for x in pay['pages']])
kt = os.path.join(root, 'ab_cloud-libs-shared/libs/wallet/src/commonMain/kotlin/com/diegonmarcos/superapp/wallet')
if 'return curated(env.walletJson, stored(env))' not in read(kt, 'WalletStore.kt'): p.append('the store no longer curates the records')
if re.search(r'TransferCard\(account|Account transfers', read(kt, 'WalletPayUi.kt')): p.append('Pay draws the old account block again')
# #2537 Pay is only the card stack: nothing under it; an opened pay card carries its own fields and actions
pay_ui, page_ui, scroll_ui = read(kt, 'WalletPayUi.kt'), read(kt, 'WalletPageUi.kt'), read(kt, 'WalletScroll.kt')
tab = pay_ui[pay_ui.index('internal fun WalletPayTab('):pay_ui.index('internal fun isPayCard(')]
if re.search(r'Hero|DetailsBar|ChipRow|WalletChip', tab): p.append('the Pay tab draws a panel under its card stack again')
panel = pay_ui[pay_ui.index('internal fun PayCardPanel('):pay_ui.index('/** The account\'s transfer card')]
for chip in ('Copy IBAN', 'Copy all', 'QR (EPC)', 'Share PDF', 'Reveal', 'Freeze', 'Limits', 'Transactions', 'Open Revolut'):
    if '"%s"' % chip not in panel: p.append('the opened pay card lost its %s action' % chip)
if 'DetailsBar("pay_${card.id}", rows, actions, opened = true)' not in panel or 'payRows(card, pay, holder), actions, opened = true' not in panel: p.append('an opened pay card does not show every field')
if 'PayCardPanel(card = card)' not in page_ui: p.append('the opened card page does not carry the pay panel')
if 'if (page == "transfers") item {' not in scroll_ui: p.append('the Account Transfer card is drawn under the card pages, not on its Transfers page')
rows = scroll_ui[scroll_ui.index('fun payRows('):]; rows = rows[:rows.index('\n}\n')]
for label in ('Label', 'Bank', 'Kind', 'Form', 'Network', 'Holder', 'Number', 'Expiry', 'CVV', 'Account', 'Use', 'Status', 'Card ID'):
    if 'DetailRow("%s"' % label not in rows: p.append('a pay card lost its %s field' % label)
if 'payRows(it, pay, holder), actions, opened = true)' not in scroll_ui: p.append('a pay card on the card pages folds its fields')
java = os.path.join(app, 'app/src/main/java/com/diegonmarcos/cloudwallet')
if 'CloudPersonal.qrcodes(' not in read(java, 'MainActivity.kt'): p.append('the wallet does not read cloud-me-api for personal/qrcodes')
mine, me = read(java, 'CloudPersonal.kt'), read(root, 'ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/CloudMeApiData.kt')
for const in ('SERVICE = "cloud-me-api"', 'fleet-data/1/personal', 'cloud-me_configs', 'qrcodes.json'):
    if const not in mine or const not in me: p.append('the wallet and Cloud Me no longer read the same %s' % const)
print('; '.join(p) or 'OK')
sys.exit(1 if p else 0)
PY
}
[ -n "${WALLET_MUT:-}" ] && { check >/dev/null; exit $?; }
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
if out="$(check)"; then ok "the removals hold and Pay is the Cards pill with the Account Transfer card"; else bad "$out"; fi

TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
K=ab_cloud-libs-shared/libs/wallet
mutate() {  # mutate <label> <path under the copy root> <old> <new>
  local d="$TMP/m"; rm -rf "$d"; mkdir -p "$d/ac_cloud-wallet" "$d/ab_cloud-libs-shared/libs" "$d/ac_cloud-me/app/src/main"
  cp -r "$APP/app" "$APP/test" "$APP/build.json" "$d/ac_cloud-wallet/"; cp -r "$ROOT/$K" "$d/$K"; cp -r "$ROOT/ac_cloud-me/app/src/main/java" "$d/ac_cloud-me/app/src/main/"
  python3 - "$d/$2" "$3" "$4" <<'PY' || { bad "mutation not applied: $1"; return; }
import sys
p, old, new = sys.argv[1:4]
s = open(p, encoding='utf-8').read()
if old not in s: sys.exit(1)
open(p, 'w', encoding='utf-8').write(s.replace(old, new, 1))
PY
  if WALLET_MUT=1 WALLET_APP="$d/ac_cloud-wallet" WALLET_ROOT="$d" bash "$0"; then bad "mutation survived: $1"; else ok "mutation caught: $1"; fi
}
J=ac_cloud-wallet/app/src/main/assets/wallet.json
mutate "the Virtual Business Card comes back" $J '"vcard_profile", "card_general_contactless"' '"card_general_contactless"'
mutate "General-Contactless comes back" $J ', "card_general_contactless"]' ']'
mutate "a Crypto pill comes back" ac_cloud-wallet/build.json '{"id": "pay_cards", "label": "Cards", "icon": ""}' '{"id": "pay_cards", "label": "Cards", "icon": ""}, {"id": "pay_crypto", "label": "Crypto", "icon": ""}'
mutate "PayPal gets an invented value" $J '"paypal.email", ""' '"paypal.email", "x@example.test"'
mutate "the store stops curating" $K/src/commonMain/kotlin/com/diegonmarcos/superapp/wallet/WalletStore.kt 'return curated(env.walletJson, stored(env))' 'return stored(env)'
mutate "the panel under the Pay stack comes back" $K/src/commonMain/kotlin/com/diegonmarcos/superapp/wallet/WalletPayUi.kt 'showAddTile = true)
        }' 'showAddTile = true)
        }
        Hero { }'
mutate "the opened pay card loses Copy IBAN" $K/src/commonMain/kotlin/com/diegonmarcos/superapp/wallet/WalletPayUi.kt 'WalletChip("Copy IBAN")' 'WalletChip("Copy")'
mutate "the opened card page drops the pay panel" $K/src/commonMain/kotlin/com/diegonmarcos/superapp/wallet/WalletPageUi.kt 'PayCardPanel(card = card)' 'Unit'
mutate "the Account Transfer card goes back under the cards" $K/src/commonMain/kotlin/com/diegonmarcos/superapp/wallet/WalletScroll.kt 'if (page == "transfers") item {' 'item {'
mutate "a pay card loses its Network field" $K/src/commonMain/kotlin/com/diegonmarcos/superapp/wallet/WalletScroll.kt 'DetailRow("Network", card.network),' ''
mutate "a pay card folds its fields again" $K/src/commonMain/kotlin/com/diegonmarcos/superapp/wallet/WalletScroll.kt 'payRows(it, pay, holder), actions, opened = true)' 'payRows(it, pay, holder), actions)'
mutate "the wallet stops reading cloud-me-api" ac_cloud-wallet/app/src/main/java/com/diegonmarcos/cloudwallet/MainActivity.kt 'CloudPersonal.qrcodes(applicationContext)' 'null'
echo
echo "== RESULT: $PASS passed, $FAIL failed =="
[ "$FAIL" -eq 0 ]
