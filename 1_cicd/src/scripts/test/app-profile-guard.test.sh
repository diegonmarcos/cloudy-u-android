#!/usr/bin/env bash
# app-profile-guard.test -- #2140: prove cloud-android-app-profile-guard.py is GREEN on a synthetic fleet whose apps draw Profile through
# the shared launcher, and RED, NAMING the rule, on each planted defect: the launcher no longer shows the shared dialog (AP0), the view loses
# a field or reads a credential value (AP0), an app passes an empty handler or opens Cloud Account straight from Profile (AP1), an exempt
# app that already complies (AP1 stale), an app that links libs:bottomnav without the two modules (AP2), the SuperApp's hosted Profile page loses its tab, route, shared call or embedding or grows a view of its own (AP3). python3 + coreutils only.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
GUARD="$ROOT/1_cicd/src/scripts/cloud-android-app-profile-guard.py"
[ -f "$GUARD" ] || { echo "ERROR missing $GUARD"; exit 1; }
export PYTHONDONTWRITEBYTECODE=1
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
T="$WORK/t"
LAUNCH=ab_cloud-libs-shared/libs/bottomnav/src/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/AccountLaunch.kt
VIEW=ab_cloud-libs-shared/libs/bottomnav/src/androidMain/kotlin/com/diegonmarcos/superapp/bottomnav/AppProfileView.kt
SCAFFOLD=ab_cloud-libs-shared/libs/bottomnav/src/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/AppTopBar.kt
SA_BJ=aa_cloud-superapp/build.json
SA_ROUTER=aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp/launcher/SectionPages.kt
SA_FRAG=aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp/accountpage/AccountPageFragment.kt
APPK=ac_cloud-fix/app/src/main/java/x/Main.kt

out="$(cd "$ROOT" && python3 -I "$GUARD" . 2>&1)"; rc=$?
if [ "$rc" -eq 0 ]; then ok "the real tree passes"; else fail "the real tree is red (rc=$rc)"; printf '%s\n' "$out" | grep FAIL | head; fi

fresh() {
    rm -rf "$T"; mkdir -p "$T/1_cicd/src/data" "$T/$(dirname "$LAUNCH")" "$T/$(dirname "$VIEW")" "$T/$(dirname "$APPK")"
    cp "$ROOT/1_cicd/src/data/app-profile.json" "$T/1_cicd/src/data/app-profile.json"
    cp "$ROOT/$LAUNCH" "$T/$LAUNCH"; cp "$ROOT/$VIEW" "$T/$VIEW"; cp "$ROOT/$SCAFFOLD" "$T/$SCAFFOLD"
    for f in "$SA_BJ" "$SA_ROUTER" "$SA_FRAG"; do mkdir -p "$T/$(dirname "$f")"; cp "$ROOT/$f" "$T/$f"; done
    printf 'fun x() { Scaffold(onAccount = rememberAccountLauncher(), onConfigs = {}) }\n' > "$T/$APPK"
    printf '{"modules": {"libs:bottomnav": {"dir": "../b"}, "libs:fleet-endpoints": {"dir": "../f"}, "libs:fleet-endpoints-android": {"dir": "../g"}}}\n' > "$T/ac_cloud-fix/build.json"
}
expect_red() {  # name rule
    local o rc; o="$(python3 -I "$GUARD" "$T" 2>&1)"; rc=$?
    if [ "$rc" -ne 0 ] && grep -q "FAIL $2" <<<"$o"; then ok "$1 -> red ($2)"; else fail "$1 was not red on $2 (rc=$rc)"; printf '%s\n' "$o" | head -3; fi
}
fresh; o="$(python3 -I "$GUARD" "$T" 2>&1)"; [ $? -eq 0 ] && ok "the synthetic fleet is green" || { fail "the synthetic fleet is red"; printf '%s\n' "$o" | head -3; }

fresh; sed -i 's/AppProfileDialog(/Nothing(/' "$T/$LAUNCH"; expect_red "launcher without the shared dialog" AP0
# #2216 an app whose UI moved to app/src/commonMain (the APK compiles it too) is still read
fresh; mkdir -p "$T/ac_cloud-fix/app/src/commonMain/kotlin/x"; printf 'fun y() { Scaffold(onAccount = {}, onConfigs = {}) }\n' > "$T/ac_cloud-fix/app/src/commonMain/kotlin/x/Shell.kt"; expect_red "an empty handler in app/src/commonMain" AP1
fresh; sed -i 's/ProfilePageLayer(profile)/Unit/' "$T/$SCAFFOLD"; expect_red "the scaffold no longer draws the Profile page" AP0
fresh; sed -i 's/route.open()/Unit/' "$T/$LAUNCH"; expect_red "the launcher no longer opens the route" AP0
fresh; sed -i 's/"fingerprint" to/"fp" to/' "$T/$VIEW"; expect_red "view lost the fingerprint field" AP0
fresh; sed -i 's/"issuer" to/"iss" to/' "$T/$VIEW"; expect_red "view lost the issuer field" AP0
fresh; printf 'val v = AccountClient.credential(ctx, id).value\n' >> "$T/$VIEW"; expect_red "view reads a credential value" AP0
fresh; printf 'fun x() { Scaffold(onAccount = { }, onConfigs = {}) }\n' > "$T/$APPK"; expect_red "an app with an empty Profile handler" AP1
fresh; printf 'fun x() { Scaffold(onAccount = { AccountLaunch.open(ctx) }) }\n' > "$T/$APPK"; expect_red "an app opening Cloud Account straight from Profile" AP1
fresh; python3 - "$T/1_cicd/src/data/app-profile.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1])); d["exempt"]["ac_cloud-fix"] = "stale"; json.dump(d, open(sys.argv[1], "w"))
PY
expect_red "an exempt app that already complies" AP1
fresh; sed -i 's/"libs:fleet-endpoints-android"/"libs:other"/' "$T/ac_cloud-fix/build.json"; expect_red "an app without the Account client module" AP2

fresh; sed -i 's/"profile-credentials"$//; s/"profile-sync",$/"profile-sync"/' "$T/$SA_BJ"; expect_red "the SuperApp Account strip lost the Profile tab" AP3
fresh; sed -i 's/pageId == "profile-credentials"/pageId == "gone"/' "$T/$SA_ROUTER"; expect_red "the SuperApp Profile tab is not routed" AP3
fresh; sed -i 's/PAGE_PROFILE -> AppProfileView(/PAGE_PROFILE -> Text(/' "$T/$SA_FRAG"; expect_red "the SuperApp Profile page no longer draws the shared view" AP3
fresh; sed -i 's/embedded = true/embedded = false/' "$T/$SA_FRAG"; expect_red "the SuperApp Profile page is not embedded" AP3
fresh; printf 'val x = AccountClient.appProfile(ctx)\n' >> "$T/$SA_FRAG"; expect_red "the SuperApp Profile page reads a Profile of its own" AP3

if [ "$FAILURES" -eq 0 ]; then echo "app-profile guard test: all green, every mutation proven red"; else echo "$FAILURES failure(s)"; exit 1; fi
