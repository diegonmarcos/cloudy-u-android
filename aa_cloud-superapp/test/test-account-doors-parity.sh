#!/usr/bin/env bash
# #2159 PARITY: every exported component and IPC op of Cloud Account's manifest has a SuperApp equivalent under the new names.
#   D1 every exported component of ac_cloud-account's manifest is mapped (an unmapped one is red: a new door must be mapped here first)
#   D2 each mapped door exists in the SuperApp manifest: accountdata provider, autofill provider (same read/write permissions),
#      MAIL_OAUTH_CODE activity (same permission), ACCOUNT_OPEN target; the launcher entry is Setup > Apps > Account (page:config/profile)
#   D3 the accountdata door IS the shared provider class (every IPC op of AccountData.Provider.call is served) and it is gated by the
#      fleet signature permission in the manifest
#   D4 the new names are the old names with the SuperApp package (AccountDoors), and the old ones are untouched while Cloud Account lives
#   D5 MUTATION: dropping each SuperApp door turns D2 red
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"; ROOT="$(cd "$APP/.." && pwd)"
OLD="$ROOT/z_archive/ac_cloud-account/app/src/main/AndroidManifest.xml"; NEW="$APP/app/src/main/AndroidManifest.xml"
DOORS="$ROOT/ab_cloud-libs-shared/libs/fleet-endpoints/src/main/kotlin/com/diegonmarcos/superapp/fleetendpoints/AccountDoors.kt"
PROV="$APP/app/src/main/java/com/diegonmarcos/superapp/accountdoor/AccountDoorProvider.kt"
DATA="$ROOT/ab_cloud-libs-shared/libs/account/src/main/java/com/diegonmarcos/superapp/profile/AccountData.kt"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
for f in "$NEW" "$DOORS" "$PROV" "$DATA"; do [ -f "$f" ] || { echo "ERROR: missing $f" >&2; exit 2; }; done
OLD_PRESENT=1; [ -f "$OLD" ] || OLD_PRESENT=0

# stdin: a manifest. Prints the exported <activity>/<provider> names, one per line (alias targets included).
exported() { python3 -c '
import sys,re
t=sys.stdin.read()
for m in re.finditer(r"<(activity|provider|service|receiver|activity-alias)\b([^>]*)>", t, re.S):
    a=m.group(2)
    if re.search(r"android:exported=\"true\"", a):
        n=re.search(r"android:name=\"([^\"]+)\"", a); print(m.group(1)+" "+(n.group(1) if n else "?"))'; }

# the mapping: old exported component -> the SuperApp manifest needle that serves it (a fixed string that must appear there)
MAP=$(cat <<'M'
activity .MainActivity|com.diegonmarcos.superapp.ACCOUNT_OPEN
activity com.diegonmarcos.superapp.profile.MailOAuthCodeActivity|com.diegonmarcos.superapp.MAIL_OAUTH_CODE
provider com.diegonmarcos.cloudaccount.data.AccountFleetDataProvider|android:authorities="${applicationId}.accountdata"
provider .autofill.AutofillSotProvider|android:authorities="${applicationId}.autofill"
M
)

echo "== D1 every exported component of Cloud Account is mapped =="
if [ "$OLD_PRESENT" = 1 ]; then
  while IFS= read -r comp; do
    [ -z "$comp" ] && continue
    if printf '%s\n' "$MAP" | cut -d'|' -f1 | grep -qxF "$comp"; then ok "mapped: $comp"; else bad "exported component $comp has no SuperApp equivalent in the map"; fi
  done < <(exported < "$OLD")
else
  ok "Cloud Account's manifest is archived: the map stands as the record of what it exported"
fi

d2() {   # $1 = the SuperApp manifest
  local m="$1" r=0 comp needle
  while IFS='|' read -r comp needle; do
    grep -qF -- "$needle" "$m" || { echo "$comp: '$needle' is not in the SuperApp manifest"; r=1; }
  done <<<"$MAP"
  python3 - "$m" <<'P' || r=1
import re,sys
t=open(sys.argv[1]).read()
def blk(pat):
    m=re.search(pat,t,re.S); return m.group(0) if m else ""
a=blk(r'<provider[^>]*accountdoor\.AccountDoorProvider[^>]*/>')
if 'android:permission="com.diegonmarcos.cloud.permission.CONSTELLATION_DATA"' not in a or 'android:exported="true"' not in a:
    print("accountdata door is not exported behind CONSTELLATION_DATA"); sys.exit(1)
f=blk(r'<provider[^>]*AutofillSotProvider[^>]*/>')
for p in ('android:readPermission="com.diegonmarcos.cloud.permission.AUTOFILL_PROFILE_READ"','android:writePermission="com.diegonmarcos.cloud.permission.AUTOFILL_PROFILE_WRITE"'):
    if p not in f: print("autofill door lacks "+p); sys.exit(1)
o=blk(r'<activity[^>]*MailOAuthCodeActivity[^>]*>')
if 'android:permission="com.diegonmarcos.cloud.permission.CONSTELLATION_DATA"' not in o:
    print("MAIL_OAUTH_CODE door lacks the fleet signature permission"); sys.exit(1)
P
  return $r
}
echo "== D2 the SuperApp serves each door under its new name =="
msg=$(d2 "$NEW") && ok "D2: accountdata, autofill, MAIL_OAUTH_CODE and ACCOUNT_OPEN doors are declared with their permissions" || bad "D2: $msg"
grep -qF 'const val ACCOUNT_TARGET = "page:config/profile"' "$APP/app/src/main/java/com/diegonmarcos/superapp/accountpage/AccountPageModel.kt" \
  && ok "D2: the OPEN door lands on Setup > Apps > Account (page:config/profile)" || bad "D2: the OPEN door has no Account page target"

echo "== D3 the accountdata door is the shared provider (every IPC op served, signature-gated) =="
grep -qE 'class AccountDoorProvider : AccountData\.Provider\(\)' "$PROV" && grep -qF 'super.call(method, arg, extras)' "$PROV" \
  && ok "D3: AccountDoorProvider extends AccountData.Provider and delegates call() to it" || bad "D3: the door is not the shared provider class"
OPS=$(grep -oE 'METHOD_[A-Z_]+ *(=|->)|"mesh_device"' "$DATA" | wc -l)
[ "$OPS" -ge 8 ] && ok "D3: AccountData.Provider declares its $OPS IPC ops in one place (the SuperApp serves that class)" || bad "D3: the provider's op list is not where this guard reads it"

echo "== D4 the new names are the old ones with the SuperApp package =="
grep -qF 'NEW_AUTHORITY = "$NEW_PACKAGE.accountdata"' "$DOORS" && grep -qF 'OLD_AUTHORITY = "$OLD_PACKAGE.accountdata"' "$DOORS" \
  && grep -qF 'NEW_AUTOFILL_AUTHORITY = "$NEW_PACKAGE.autofill"' "$DOORS" && grep -qF 'NEW_ACTION_MAIL_OAUTH_CODE = "$NEW_PACKAGE.MAIL_OAUTH_CODE"' "$DOORS" \
  && ok "D4: AccountDoors names every door once, new beside old" || bad "D4: AccountDoors does not name the doors"
if [ "$OLD_PRESENT" = 1 ]; then
  grep -qF 'android:authorities="${applicationId}.accountdata"' "$OLD" && grep -qF 'android:authorities="com.diegonmarcos.cloudaccount.autofill"' "$OLD" \
    && ok "D4: Cloud Account still serves the old names" || bad "D4: Cloud Account's old doors changed"
fi

echo "== D5 mutation: dropping a door is caught =="
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
for needle in 'accountdoor.AccountDoorProvider' 'AutofillSotProvider' 'superapp.MAIL_OAUTH_CODE' 'superapp.ACCOUNT_OPEN'; do
  grep -vF -- "$needle" "$NEW" > "$T/m.xml"
  cmp -s "$NEW" "$T/m.xml" && { bad "D5: mutation '$needle' did not apply"; continue; }
  d2 "$T/m.xml" >/dev/null 2>&1 && bad "D5: dropping '$needle' was NOT caught" || ok "D5: dropping '$needle' -> RED"
done

echo "== D6 every client asks the NEW door first and the OLD one as the fallback =="
LIBS="$ROOT/ab_cloud-libs-shared/libs"
d6() {   # file, fixed string that must be there (new listed before old)
  grep -qF -- "$2" "$1" || { echo "$(basename "$1") does not list the new door before the old one"; return 1; }
}
# #2216 the launcher moved to src/commonMain (shared with the wasm page); read it wherever it is
ACCOUNT_LAUNCH="$LIBS/bottomnav/src/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/AccountLaunch.kt"
[ -f "$ACCOUNT_LAUNCH" ] || ACCOUNT_LAUNCH="$LIBS/bottomnav/src/main/kotlin/com/diegonmarcos/superapp/bottomnav/AccountLaunch.kt"
CHK=(
  "$LIBS/fleet-endpoints/src/main/kotlin/com/diegonmarcos/superapp/fleetendpoints/AccountDoors.kt|listOf(NEW_AUTHORITY, OLD_AUTHORITY)"
  "$LIBS/fleet-endpoints/src/main/kotlin/com/diegonmarcos/superapp/fleetendpoints/AccountDoors.kt|listOf(NEW_PACKAGE, OLD_PACKAGE)"
  "$LIBS/perms/src/main/java/com/diegonmarcos/superapp/perms/VaultGrants.kt|listOf(NEW_AUTHORITY, AUTHORITY)"
  "$LIBS/appstore/src/main/java/com/diegonmarcos/superapp/appstore/FleetBearer.kt|listOf(NEW_ACCOUNT_AUTHORITY, ACCOUNT_AUTHORITY)"
  "$LIBS/autofill/src/main/java/com/diegonmarcos/superapp/autofill/AutocompleteContract.kt|listOf(NEW_AUTHORITY, AUTHORITY)"
  "$LIBS/autofill/src/main/java/com/diegonmarcos/superapp/autofill/AutofillSot.kt|listOf(NEW_AUTHORITY, AUTHORITY)"
  "$LIBS/fleet-data-client/src/main/java/com/diegonmarcos/superapp/fleetdata/FleetDataRouting.kt|listOf(ACCOUNT_NEW, ACCOUNT)"
  "$ACCOUNT_LAUNCH|listOf(newIntent(), intent())"
  "$ROOT/ac_cloud-search/app/src/main/java/com/diegonmarcos/cloudsearch/data/FleetBearer.kt|listOf(NEW_ACCOUNT_AUTHORITY, ACCOUNT_AUTHORITY)"
  "$ROOT/ac_cloud-kg-store/app/src/main/java/com/diegonmarcos/cloudkgstore/KgServices.kt|listOf(NEW_ACCOUNT_AUTHORITY, ACCOUNT_AUTHORITY)"
  "$ROOT/ac_cloud-c3-webserver/src-tauri/gen/android/app/src/main/java/com/diegonmarcos/cloudwebserver/FleetTokenAndroid.kt|listOf(NEW_ACCOUNT_URI, ACCOUNT_URI)"
  "$ROOT/ac_cloud-dialer/app/src/main/kotlin/org/fossify/phone/sim/SimSecretVault.kt|listOf(NEW_AUTHORITY, AUTHORITY)"
  "$ROOT/ac_cloud-keyboard/../ab_cloud-libs-shared/libs/keyboard/src/main/java/helium314/keyboard/latin/autocomplete/AutocompleteSync.kt|AutocompleteContract.AUTHORITIES"
  "$LIBS/autofill/src/main/java/com/diegonmarcos/superapp/autofill/AutofillSotClient.kt|AutofillSot.AUTHORITIES"
  "$LIBS/fleet-endpoints-android/src/main/java/com/diegonmarcos/superapp/fleetendpoints/android/AccountDoor.kt|AccountDoors.resolve(AccountDoors.AUTHORITIES"
)
for c in "${CHK[@]}"; do
  f="${c%%|*}"; needle="${c#*|}"
  [ -f "$f" ] || { bad "D6: $f is missing"; continue; }
  msg=$(d6 "$f" "$needle") && ok "D6: $(basename "$f") asks new first" || bad "D6: $msg"
done
# the shared client and the app sites call through the one resolver / door
for f in "$ROOT/ac_cloud-mail/app/src/main/kotlin/app/sterna/fleet/MailEndpointSync.kt" "$ROOT/ac_cloud-mail/app/src/main/kotlin/app/sterna/fleet/CloudAccountOAuthBroker.kt" \
         "$ROOT/ac_cloud-mail/app/src/main/kotlin/app/sterna/fleet/MailAccountSync.kt" "$ROOT/ac_cloud-drive/app/src/main/java/com/diegonmarcos/clouddrive/storage/DriveCredentialsClient.kt"; do
  grep -qF 'AccountDoor.' "$f" && ok "D6: $(basename "$f") calls through AccountDoor" || bad "D6: $(basename "$f") does not call through AccountDoor"
done
grep -qF 'AccountDoor.start(' "$ROOT/ac_cloud-mail/app/src/main/kotlin/app/sterna/ui/connect/ConnectScreen.kt" && ok "D6: Mail's MAIL_OAUTH_CODE launch goes through AccountDoor.start (new action first)" || bad "D6: Mail's MAIL_OAUTH_CODE launch is not new-first"
grep -qF 'ACCOUNT_OPEN' "$LIBS/browser/src/main/java/com/diegonmarcos/superapp/browser/BrowserHostFragment.kt" && ok "D6: Cloud Browser's OPEN link tries the SuperApp's ACCOUNT_OPEN first" || bad "D6: Cloud Browser's OPEN link is not new-first"
echo "-- D6 mutation: swapping the order is caught --"
FB="$LIBS/perms/src/main/java/com/diegonmarcos/superapp/perms/VaultGrants.kt"
sed 's/listOf(NEW_AUTHORITY, AUTHORITY)/listOf(AUTHORITY, NEW_AUTHORITY)/' "$FB" > "$T/vg.kt"
cmp -s "$FB" "$T/vg.kt" && bad "D6: mutation did not apply" || { d6 "$T/vg.kt" 'listOf(NEW_AUTHORITY, AUTHORITY)' >/dev/null 2>&1 && bad "D6: old-first order was NOT caught" || ok "D6: old-first order -> RED"; }
# #2163 Cloud Chat reads the Mattermost login through the shared door client (new door first) and the door grants it
CHAT="$ROOT/ac_cloud-chat/android/app/src/main/java/com/mattermost/rnbeta/AccountLoginModule.kt"
CATALOG="$ROOT/ab_cloud-libs-shared/libs/fleet-endpoints/src/main/kotlin/com/diegonmarcos/superapp/fleetendpoints/AppCredentialsContract.kt"
VAULT="$ROOT/ab_cloud-libs-shared/libs/account/src/main/java/com/diegonmarcos/superapp/settings/AccountVault.kt"
grep -qF 'AccountClient.credential(' "$CHAT" 2>/dev/null && ok "D6: Cloud Chat's login read goes through AccountClient (AccountDoor, new door first)" || bad "D6: Cloud Chat does not read its login through AccountClient"
grep -F 'Entry("mattermost.login"' "$CATALOG" | grep -qF 'PKG_CHAT' && grep -F 'Entry("mattermost.password"' "$CATALOG" | grep -qF 'PKG_CHAT' && ok "D6: the catalogue grants Cloud Chat the Mattermost login" || bad "D6: Cloud Chat is not granted the Mattermost login in the catalogue"
grep -qE '[0-9]+ to mapOf\("com.diegonmarcos.comms.chat" to listOf\("cred.mattermost.login", "cred.mattermost.password"\)\)' "$VAULT" && ok "D6: a vault seed version grants Cloud Chat the Mattermost login" || bad "D6: no vault seed grants Cloud Chat the Mattermost login"
echo "passed $PASS, failed $FAIL"
[ "$FAIL" -eq 0 ]
