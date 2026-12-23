#!/usr/bin/env bash
# #1360 the perms guard must be RED for every way an app can lose a permission (code needs it undeclared, manifest and
# build.json disagreeing, another app's engine used without its grant checked, a stale generated asset, no page) and
# GREEN on a conforming tree. One fixture fleet per case (the real catalogue and policy); the real tree is the next step.
set -u
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(cd "$HERE/../../../.." && pwd)"
GUARD="$HERE/../cloud-android-perms-guard.py"
fails=0
OUT="$(mktemp)"
mk() {
  local r; r="$(mktemp -d)"
  mkdir -p "$r/1_cicd/src/data" "$r/fleet-private-data"
  cp "$REPO/1_cicd/src/data/perms-guard.json" "$r/1_cicd/src/data/"
  python3 - "$r/1_cicd/src/data/perms-guard.json" <<'PY'
import json, sys
p = json.load(open(sys.argv[1])); p["pending_page"] = {}; p["pending_page_max"] = 0; p["not_android"] = {}
op = p["one_place"]; op["baseline"] = {}; op["baseline_max"] = 0; op["forks"] = {}; op["min_files"] = 1; op["allow"] = op["allow"] + ["a/PermsPage.kt"]
op["exceptions"] = [{"path": "ac_cloud-a/app/src/main/java/a/bg/", "tokens": ["appops set"], "why": "acts on other apps through the shell broker"}]
aj = p["account_jump"]; aj["tolerated"] = {}; aj["pending"] = {}; aj["tolerated_max"] = 0; aj["min_files"] = 1
p["reasons_asset"] = "reasons.json"
j = p["jit_grants"]; j["baseline"] = {}; j["baseline_max"] = 0
json.dump(p, open(sys.argv[1], "w"))
PY
  cp "$REPO/fleet-private-data/perms-catalogue.json" "$r/fleet-private-data/"
  cp "$REPO/1_cicd/src/data/perms-grants.json" "$REPO/1_cicd/src/data/perms-api-signatures.json" "$r/1_cicd/src/data/"
  echo '{"android.permission.INTERNET": "Opens network connections."}' > "$r/reasons.json"
  # ac_cloud-a: a Compose app on the shared scaffold that runs git in cld.termux and posts notifications
  mkdir -p "$r/ac_cloud-a/app/src/main/java/a" "$r/ac_cloud-termux/app/src/main/java/t"
  echo 'buildJson.modules.each { name, _spec -> include ":${name}" }' > "$r/ac_cloud-a/settings.gradle"
  cat > "$r/ac_cloud-a/build.json" <<'J'
{"android": {"application_id": "com.x.a"}, "modules": {"libs:ui-nav-bars": {"dir": "../x"}, "libs:perms": {"dir": "../ab_cloud-libs-shared/libs/perms"}},
 "perms": {"needs": ["notifications"], "helpers": [{"package": "cld.termux", "label": "Cloud Termux", "needs": ["all_files"], "why": "git runs there"}], "first_run": "libs:perms"}}
J
  cat > "$r/ac_cloud-a/app/src/main/AndroidManifest.xml" <<'X'
<manifest><uses-permission android:name="android.permission.POST_NOTIFICATIONS" /><uses-permission android:name="android.permission.INTERNET" />
<queries><package android:name="cld.termux" /></queries><application/></manifest>
X
  printf 'class A { fun f() { NotificationCompat.Builder(c, "x"); TermuxGitWire.run(c) } }\n' > "$r/ac_cloud-a/app/src/main/java/a/A.kt"
  echo 'buildJson.modules.each { name, _spec -> include ":${name}" }' > "$r/ac_cloud-termux/settings.gradle"
  echo '{"modules": {"libs:perms": {"dir": "../ab_cloud-libs-shared/libs/perms"}}, "perms": {"needs": ["all_files"], "helpers": [], "first_run": "libs:perms"}}' > "$r/ac_cloud-termux/build.json"
  echo 'android { defaultConfig { applicationId "cld.termux" } }' > "$r/ac_cloud-termux/app/build.gradle"
  echo '<manifest><uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE" /><application/></manifest>' > "$r/ac_cloud-termux/app/src/main/AndroidManifest.xml"
  printf 'class T { fun f() = Environment.isExternalStorageManager() }\n' > "$r/ac_cloud-termux/app/src/main/java/t/T.kt"
  python3 "$GUARD" "$r" --write >/dev/null
  echo "$r"
}
expect() { # name want-exit root
  python3 "$GUARD" "$3" > "$OUT" 2>&1; got=$?
  if [ "$got" -eq "$2" ]; then echo "  ok   $1"; else echo "  FAIL $1 (exit $got, wanted $2)"; cat "$OUT"; fails=$((fails+1)); fi
  rm -rf "${3:?}"
}
jset() { # file python-statement-on-d
  python3 - "$1" "$2" <<'PY'
import json, sys
d = json.load(open(sys.argv[1])); exec(sys.argv[2]); json.dump(d, open(sys.argv[1], "w"))
PY
}
regen() { python3 "$GUARD" "$1" --write >/dev/null; }
A=ac_cloud-a/app/src/main
expect "a conforming fleet is green" 0 "$(mk)"
r="$(mk)"; printf 'class B { fun g() = (c.getSystemService(UsageStatsManager::class.java)) }\n' > "$r/$A/java/a/B.kt"; expect "P1 code using UsageStatsManager without usage_access declared is red" 1 "$r"
r="$(mk)"; printf 'class B { fun g() = Environment.getExternalStorageDirectory() }\n' > "$r/$A/java/a/B.kt"; expect "P1 code reading shared storage without all_files declared is red" 1 "$r"
r="$(mk)"; printf 'class B { fun g() = am.setExactAndAllowWhileIdle(0, 0L, p) }\n' > "$r/$A/java/a/B.kt"; expect "P1 an exact alarm without exact_alarm declared is red" 1 "$r"
r="$(mk)"; printf 'class B { // Environment.getExternalStorageDirectory()\n}\n' > "$r/$A/java/a/B.kt"; expect "a gated API named only in a comment is green" 0 "$r"
r="$(mk)"; mkdir -p "$r/ac_cloud-a/app/src/commonMain/kotlin/a"; printf 'class B { fun g() = (c.getSystemService(UsageStatsManager::class.java)) }\n' > "$r/ac_cloud-a/app/src/commonMain/kotlin/a/B.kt"; expect "P1 (#2216) the same use in app/src/commonMain, which the APK compiles too, is red" 1 "$r"
r="$(mk)"; printf 'class B { fun g() = UsageStatsManager::class }\n' > "$r/$A/java/a/B.kt"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["waived"]={"usage_access":"only shows the toggle, reads nothing"}'; regen "$r"; expect "a waiver with a reason is green" 0 "$r"
r="$(mk)"; printf 'class B { fun g() = UsageStatsManager::class }\n' > "$r/$A/java/a/B.kt"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["waived"]={"usage_access":"x"}'; regen "$r"; expect "a waiver without a reason is red" 1 "$r"
r="$(mk)"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["needs"].append("camera")'; regen "$r"; expect "P2 a declared need the manifest does not ask for is red" 1 "$r"
r="$(mk)"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["needs"].append("usage_access")'; regen "$r"; expect "P2 usage_access declared without PACKAGE_USAGE_STATS in the manifest is red" 1 "$r"
r="$(mk)"; sed -i 's#<application/>#<uses-permission android:name="android.permission.CAMERA" /><application/>#' "$r/$A/AndroidManifest.xml"; expect "P3 a manifest permission missing from perms.needs is red" 1 "$r"
r="$(mk)"; sed -i 's#<application/>#<application><service android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE"/></application>#' "$r/$A/AndroidManifest.xml"; expect "P3 an accessibility service missing from perms.needs is red" 1 "$r"
r="$(mk)"; mkdir -p "$r/ab_cloud-libs-shared/libs/lib1/src/main"; echo '<manifest><uses-permission android:name="android.permission.RECORD_AUDIO" /></manifest>' > "$r/ab_cloud-libs-shared/libs/lib1/src/main/AndroidManifest.xml"; jset "$r/ac_cloud-a/build.json" 'd["modules"]["libs:lib1"]={}'; expect "P3 a permission merged in from a linked lib is red when undeclared" 1 "$r"
r="$(mk)"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["helpers"]=[]'; regen "$r"; expect "P4 running git in cld.termux without declaring the helper is red" 1 "$r"
r="$(mk)"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["helpers"][0]["needs"]=[]'; regen "$r"; expect "P4 the helper declared without the grant its engine needs is red" 1 "$r"
r="$(mk)"; jset "$r/ac_cloud-termux/build.json" 'd["perms"]["needs"]=[]'; sed -i 's#<uses-permission[^>]*/>##' "$r/ac_cloud-termux/app/src/main/AndroidManifest.xml"; : > "$r/ac_cloud-termux/app/src/main/java/t/T.kt"; regen "$r"; expect "P4 the helper app not declaring the grant itself is red" 1 "$r"
r="$(mk)"; sed -i 's#<queries><package android:name="cld.termux" /></queries>##' "$r/$A/AndroidManifest.xml"; expect "P4 no <queries> for the helper (its state is unreadable) is red" 1 "$r"
r="$(mk)"; printf 'class S { val a = "cld.termux.sharedstore" }\n' > "$r/$A/java/a/S.kt"; : > "$r/$A/java/a/A.kt"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["helpers"]=[]; d["perms"]["needs"]=[]'; sed -i 's#<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />##' "$r/$A/AndroidManifest.xml"; regen "$r"; expect "P4 opening the shared-store provider without the helper is red" 1 "$r"
r="$(mk)"; jset "$r/data/fleet/app-perms.json" 'd["apps"]["com.x.a"]["needs"]=[]'; expect "P5 a stale app-perms dataset entry is red" 1 "$r"
# #2178 a companion library APK is declared (package + why + module) and must really request nothing
mkc() { local r; r="$(mk)"; mkdir -p "$r/ac_cloud-a/rootfs-lib/src/main"; echo '<manifest><application android:hasCode="false"/></manifest>' > "$r/ac_cloud-a/rootfs-lib/src/main/AndroidManifest.xml"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["companions"]=[{"package":"com.x.a.lib","module_dir":"rootfs-lib","why":"payload carrier, no grants"}]'; echo "$r"; }
r="$(mkc)"; python3 "$GUARD" "$r" --write >/dev/null; expect "P5 a declared companion with no permissions is green and keyed by its package" 0 "$r"
r="$(mkc)"; python3 "$GUARD" "$r" --write >/dev/null; jset "$r/data/fleet/app-perms.json" 'del d["apps"]["com.x.a.lib"]'; expect "P5 a companion missing from the dataset is red" 1 "$r"
r="$(mkc)"; echo '<manifest><uses-permission android:name="android.permission.INTERNET"/><application/></manifest>' > "$r/ac_cloud-a/rootfs-lib/src/main/AndroidManifest.xml"; python3 "$GUARD" "$r" --write >/dev/null; expect "P5 a companion that requests a permission while declared grant-free is red" 1 "$r"
r="$(mkc)"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["companions"][0].pop("why")'; python3 "$GUARD" "$r" --write >/dev/null; expect "P5 a companion without a why is red" 1 "$r"
r="$(mk)"; : > "$r/data/fleet/app-perms.json"; expect "P5 an emptied app-perms dataset is red" 1 "$r"
r="$(mk)"; rm "$r/data/fleet/app-perms.json"; expect "P5 a missing app-perms dataset is red" 1 "$r"
r="$(mk)"; jset "$r/data/fleet/app-perms.json" 'del d["apps"]["com.x.a"]'; expect "P5 an app missing from the dataset is red" 1 "$r"
r="$(mk)"; mkdir -p "$r/$A/assets"; echo '{"needs": []}' > "$r/$A/assets/app-perms.json"; expect "P5 a baked per-app assets/app-perms.json copy is red (#1547)" 1 "$r"
r="$(mk)"; jset "$r/ac_cloud-a/build.json" 'del d["modules"]["libs:perms"]'; expect "P5 linking ui-nav-bars without libs:perms is red" 1 "$r"
r="$(mk)"; jset "$r/ac_cloud-termux/build.json" 'del d["modules"]["libs:perms"]'; expect "P5 a Gradle app with needs and no libs:perms is red" 1 "$r"
r="$(mk)"; jset "$r/ac_cloud-a/build.json" 'del d["perms"]'; expect "P0 an app without a perms block is red" 1 "$r"
r="$(mk)"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["needs"].append("no_such_grant")'; regen "$r"; expect "an unknown catalogue id is red" 1 "$r"
r="$(mk)"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["first_run"]="own:Missing.kt"'; regen "$r"; expect "P6 first_run own:<file> naming no file is red" 1 "$r"
r="$(mk)"; printf 'class A { fun f() { NotificationCompat.Builder(c, "x"); TermuxGitWire.run(c); PermsActivity.intent(c, "first-run", emptyList()) } }\n' > "$r/$A/java/a/A.kt"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["first_run"]="own:A.kt"'; regen "$r"; expect "P6 first_run own:<file> naming a real file is green" 0 "$r"
r="$(mk)"; jset "$r/ac_cloud-a/build.json" 'd["ui"]={"general":{"perms":[{"permissions":["android.permission.INTERNET"]}]}}'; expect "P5 an app's own Perms section missing a manifest permission is red" 1 "$r"
r="$(mk)"; jset "$r/1_cicd/src/data/perms-guard.json" 'd["pending_page"]={"ac_cloud-a":"a fork that asks in its own screens"}; d["pending_page_max"]=1'; expect "a pending app that links libs:perms must leave the list (red)" 1 "$r"
r="$(mk)"; jset "$r/ac_cloud-termux/build.json" 'del d["modules"]["libs:perms"]'; jset "$r/1_cicd/src/data/perms-guard.json" 'd["pending_page"]={"ac_cloud-termux":"a fork that asks in its own screens"}; d["pending_page_max"]=0'; expect "the pending list growing past its max is red" 1 "$r"
r="$(mk)"; jset "$r/ac_cloud-termux/build.json" 'del d["modules"]["libs:perms"]'; jset "$r/1_cicd/src/data/perms-guard.json" 'd["pending_page"]={"ac_cloud-termux":"a fork that asks in its own screens"}; d["pending_page_max"]=1'; regen "$r"; expect "a listed pending app within the max is green" 0 "$r"
# P7 (#1515): one place asks. Each forbidden call outside the Perms page is red; the declared places are green.
r="$(mk)"; printf 'class B { fun g(a: Activity) = a.requestPermissions(arrayOf("x"), 1) }\n' > "$r/$A/java/a/B.kt"; expect "P7 requestPermissions outside the Perms page is red" 1 "$r"
r="$(mk)"; printf 'class B { val l = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {} }\n' > "$r/$A/java/a/B.kt"; expect "P7 an ActivityResultContracts.RequestPermission launcher outside the Perms page is red" 1 "$r"
r="$(mk)"; printf 'class B { val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION) }\n' > "$r/$A/java/a/B.kt"; expect "P7 opening a special-access settings intent outside the Perms page is red" 1 "$r"
r="$(mk)"; printf 'class B { val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS) }\n' > "$r/$A/java/a/B.kt"; expect "P7 opening App info outside the Perms page is red" 1 "$r"
r="$(mk)"; printf 'class B { val c = "pm grant com.x android.permission.WRITE_SECURE_SETTINGS" }\n' > "$r/$A/java/a/B.kt"; expect "P7 a pm grant line outside the Perms page is red" 1 "$r"
r="$(mk)"; printf 'class B { val c = "cmd appops set com.x RUN_ANY allow" }\n' > "$r/$A/java/a/B.kt"; expect "P7 an appops set line outside the Perms page is red" 1 "$r"
r="$(mk)"; printf 'class B { // requestPermissions( and pm grant, only prose\n}\n' > "$r/$A/java/a/B.kt"; expect "P7 the calls named only in a comment are green" 0 "$r"
r="$(mk)"; printf 'class P { fun g(a: Activity) = a.requestPermissions(arrayOf("x"), 1) }\n' > "$r/$A/java/a/PermsPage.kt"; expect "P7 the same call inside an allowed Perms page file is green" 0 "$r"
r="$(mk)"; mkdir -p "$r/$A/java/a/bg"; printf 'class C { val c = "cmd appops set com.other RUN_ANY allow" }\n' > "$r/$A/java/a/bg/C.kt"; expect "P7 the declared bgpolicy exception (acts on other apps) is green" 0 "$r"
r="$(mk)"; mkdir -p "$r/$A/java/a/bg"; printf 'class C { val c = "pm grant com.x android.permission.CAMERA" }\n' > "$r/$A/java/a/bg/C.kt"; expect "P7 the exception covers only its declared tokens (pm grant there is red)" 1 "$r"
r="$(mk)"; jset "$r/1_cicd/src/data/perms-guard.json" 'd["one_place"]["exceptions"][0]["why"]="x"'; expect "P7 an exception without a why is red" 1 "$r"
r="$(mk)"; printf 'class B { fun g(a: Activity) = a.requestPermissions(arrayOf("x"), 1) }\n' > "$r/$A/java/a/B.kt"; jset "$r/1_cicd/src/data/perms-guard.json" 'd["one_place"]["baseline"]={"ac_cloud-a/app/src/main/java/a/B.kt":"not moved into a Perms row yet"}; d["one_place"]["baseline_max"]=1'; expect "P7 a baselined site is green" 0 "$r"
r="$(mk)"; printf 'class B { fun g(a: Activity) = a.requestPermissions(arrayOf("x"), 1) }\n' > "$r/$A/java/a/B.kt"; jset "$r/1_cicd/src/data/perms-guard.json" 'd["one_place"]["baseline"]={"ac_cloud-a/app/":"a vendored fork that asks itself"}; d["one_place"]["baseline_max"]=1'; expect "P7 a baselined directory prefix is green" 0 "$r"
r="$(mk)"; jset "$r/1_cicd/src/data/perms-guard.json" 'd["one_place"]["baseline"]={"ac_cloud-a/app/src/main/java/a/A.kt":"not moved into a Perms row yet"}; d["one_place"]["baseline_max"]=1'; expect "P7 a baseline entry that no longer violates must be dropped (red)" 1 "$r"
r="$(mk)"; printf 'class B { fun g(a: Activity) = a.requestPermissions(arrayOf("x"), 1) }\n' > "$r/$A/java/a/B.kt"; jset "$r/1_cicd/src/data/perms-guard.json" 'd["one_place"]["baseline"]={"ac_cloud-a/app/src/main/java/a/B.kt":"not moved into a Perms row yet"}; d["one_place"]["baseline_max"]=0'; expect "P7 the baseline growing past its max is red" 1 "$r"
r="$(mk)"; printf 'class B { fun g(a: Activity) = a.requestPermissions(arrayOf("x"), 1) }\n' > "$r/$A/java/a/B.kt"; jset "$r/1_cicd/src/data/perms-guard.json" 'd["one_place"]["baseline"]={"ac_cloud-a/app/src/main/java/a/B.kt":"x"}; d["one_place"]["baseline_max"]=1'; expect "P7 a baseline entry without a reason is red" 1 "$r"
r="$(mk)"; jset "$r/1_cicd/src/data/perms-guard.json" 'd["one_place"]["min_files"]=50'; expect "P7 a guard that scans nothing (lost the fleet) is red" 1 "$r"
# P7 strict (#1515): a vendored fork is exempt file by file and token by token, never by directory.
FK='d["one_place"]["forks"]={"ac_cloud-termux/":{"why":"vendored upstream fork kept as is for rebases","files":{"ac_cloud-termux/app/src/main/java/t/F.kt":["requestPermissions("]}}}'
r="$(mk)"; printf 'class F { fun g(a: Activity) = a.requestPermissions(arrayOf("x"), 1) }\n' > "$r/ac_cloud-termux/app/src/main/java/t/F.kt"; jset "$r/1_cicd/src/data/perms-guard.json" "$FK"; expect "P7 a listed fork file with its listed token is green" 0 "$r"
r="$(mk)"; printf 'class G { fun g(a: Activity) = a.requestPermissions(arrayOf("x"), 1) }\n' > "$r/ac_cloud-termux/app/src/main/java/t/G.kt"; printf 'class F { fun g(a: Activity) = a.requestPermissions(arrayOf("x"), 1) }\n' > "$r/ac_cloud-termux/app/src/main/java/t/F.kt"; jset "$r/1_cicd/src/data/perms-guard.json" "$FK"; expect "P7 an unlisted file inside a listed fork is red" 1 "$r"
r="$(mk)"; printf 'class F { fun g(a: Activity) { a.requestPermissions(arrayOf("x"), 1); Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION) } }\n' > "$r/ac_cloud-termux/app/src/main/java/t/F.kt"; jset "$r/1_cicd/src/data/perms-guard.json" "$FK"; expect "P7 a new token in a listed fork file is red" 1 "$r"
r="$(mk)"; jset "$r/1_cicd/src/data/perms-guard.json" "$FK"; expect "P7 a listed fork file that no longer asks is red (the list only shrinks)" 1 "$r"
r="$(mk)"; printf 'class F { fun g(a: Activity) = a.requestPermissions(arrayOf("x"), 1) }\n' > "$r/ac_cloud-termux/app/src/main/java/t/F.kt"; jset "$r/1_cicd/src/data/perms-guard.json" 'd["one_place"]["forks"]={"ac_cloud-termux/":{"why":"x","files":{"ac_cloud-termux/app/src/main/java/t/F.kt":["requestPermissions("]}}}'; expect "P7 a fork without a why is red" 1 "$r"
# P8 (#1550): a needed permission a compiled lib caps with maxSdkVersion below target_sdk, not overridden, is red.
bt() {  # add a capping bluetooth-style lib the app compiles, give the app target_sdk and a fine_location need
  local r="$1"
  mkdir -p "$r/ab_cloud-libs-shared/libs/bt/src/main"
  echo 'dependencies { }' > "$r/ab_cloud-libs-shared/libs/bt/build.gradle"
  echo '<manifest><uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" android:maxSdkVersion="30" /></manifest>' > "$r/ab_cloud-libs-shared/libs/bt/src/main/AndroidManifest.xml"
  jset "$r/ac_cloud-a/build.json" 'd["android"]["target_sdk"]=34; d["modules"]["libs:bt"]={"dir":"../ab_cloud-libs-shared/libs/bt"}; d["perms"]["needs"]=d["perms"]["needs"]+["fine_location"]'
  jset "$r/ac_cloud-a/app/src/main/AndroidManifest.xml.tmp" 'pass' 2>/dev/null || true
}
addfine() {  # add the app's own FINE uses-permission, optionally with tools:remove
  local r="$1"; local attr="$2"
  python3 - "$r/ac_cloud-a/app/src/main/AndroidManifest.xml" "$attr" <<'PY'
import sys
p,attr=sys.argv[1],sys.argv[2]
s=open(p).read().replace('<application/>', '<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION"%s /><application/>' % attr)
open(p,'w').write(s)
PY
  regen "$r"
}
r="$(mk)"; bt "$r"; addfine "$r" ""; expect "P8 a lib-capped fine_location the app needs without an override is red" 1 "$r"
r="$(mk)"; bt "$r"; addfine "$r" ' tools:remove="android:maxSdkVersion"'; expect "P8 the same with tools:remove on the app's declaration is green" 0 "$r"
# P9 (#2104): the merged manifest against the Perms page (a catalogue row, a covered family or a reason row), both sides.
RS=reasons.json
addperm() { sed -i "s#<application/>#<uses-permission android:name=\"$2\" /><application/>#" "$1/$A/AndroidManifest.xml"; }
r="$(mk)"; addperm "$r" android.permission.VIBRATE; expect "P9 a manifest permission with no Perms page row (no reason) is red" 1 "$r"
r="$(mk)"; addperm "$r" android.permission.VIBRATE; jset "$r/$RS" 'd["android.permission.VIBRATE"]="Vibrates for notifications."'; expect "P9 the same with its reason row is green" 0 "$r"
r="$(mk)"; jset "$r/$RS" 'd["android.permission.VIBRATE"]="Vibrates for notifications."'; expect "P9 a reason row no manifest asks for is red (both sides)" 1 "$r"
r="$(mk)"; addperm "$r" 'com.x.permission.RUN_COMMAND'; jset "$r/$RS" 'd["*.permission.RUN_COMMAND"]="Runs a command in the terminal."'; expect "P9 a custom permission matched by a *suffix reason is green" 0 "$r"
r="$(mk)"; addperm "$r" android.permission.health.READ_STEPS; expect "P3 a Health Connect permission needs the health_connect row declared (red)" 1 "$r"
r="$(mk)"; mkdir -p "$r/ab_cloud-libs-shared/libs/lib2/src/main"; echo '<manifest><uses-permission android:name="android.permission.NFC" /></manifest>' > "$r/ab_cloud-libs-shared/libs/lib2/src/main/AndroidManifest.xml"; jset "$r/ac_cloud-a/build.json" 'd["modules"]["libs:lib2"]={}'; expect "P9 a permission merged in from a linked lib with no reason is red" 1 "$r"
# P10 (#2104): no jump to Cloud Account for a permission or grant.
r="$(mk)"; printf 'class B { fun g(c: Context) = c.startActivity(AccountLaunch.intent().putExtra("page", "grants")) }
' > "$r/$A/java/a/B.kt"; expect "P10 an app launching Cloud Account's grants page is red" 1 "$r"
r="$(mk)"; printf 'class B { fun g(c: Context) = c.startActivity(Intent("com.diegonmarcos.cloudaccount.OPEN").setPackage("com.diegonmarcos.cloudaccount")) }
' > "$r/$A/java/a/B.kt"; expect "P10 a raw cloudaccount.OPEN intent in an app is red" 1 "$r"
r="$(mk)"; printf 'class B { val a = AccountHandoff.openAt(c, "vault", "grants") }
' > "$r/$A/java/a/B.kt"; expect "P10 a handoff open into Cloud Account is red" 1 "$r"
r="$(mk)"; printf 'class B { val m = "Cloud Account has not granted this app: Account > Secrets" }
' > "$r/$A/java/a/B.kt"; expect "P10 text sending the person to Account > Secrets is red" 1 "$r"
r="$(mk)"; mkdir -p "$r/$A/res/values"; echo '<resources><string name="x">Allow it under Secrets in Cloud Account.</string></resources>' > "$r/$A/res/values/strings.xml"; expect "P10 a strings.xml line sending the person to Cloud Account is red" 1 "$r"
r="$(mk)"; printf 'class B { val a = rememberAccountLauncher() }
' > "$r/$A/java/a/B.kt"; expect "P10 the shared top-bar Account action (navigation) is green" 0 "$r"
r="$(mk)"; printf 'class B { val m = "Grant it on Configs > Perms" }
' > "$r/$A/java/a/B.kt"; expect "P10 text pointing at the app's own Perms page is green" 0 "$r"
r="$(mk)"; printf 'class B { fun g(c: Context) = c.startActivity(Intent("x").setPackage(ACCOUNT_PKG)) }
' > "$r/$A/java/a/B.kt"; jset "$r/1_cicd/src/data/perms-guard.json" 'd["account_jump"]["tolerated"]={"ac_cloud-a/app/src/main/java/a/B.kt":"opens the sign-in provider page, not a permission or a grant"}; d["account_jump"]["tolerated_max"]=1'; expect "P10 a tolerated non-grant launch with a reason is green" 0 "$r"
r="$(mk)"; jset "$r/1_cicd/src/data/perms-guard.json" 'd["account_jump"]["tolerated"]={"ac_cloud-a/app/src/main/java/a/B.kt":"opens the sign-in provider page, not a permission or a grant"}; d["account_jump"]["tolerated_max"]=1'; expect "P10 a tolerated entry that no longer launches must be dropped (red)" 1 "$r"
r="$(mk)"; printf 'class B { fun g(c: Context) = c.startActivity(Intent("x").setPackage(ACCOUNT_PKG)) }
' > "$r/$A/java/a/B.kt"; jset "$r/1_cicd/src/data/perms-guard.json" 'd["account_jump"]["tolerated"]={"ac_cloud-a/app/src/main/java/a/B.kt":"x"}; d["account_jump"]["tolerated_max"]=1'; expect "P10 a tolerated entry without a reason is red" 1 "$r"
r="$(mk)"; printf 'class B { fun g(c: Context) = c.startActivity(AccountLaunch.intent().putExtra(EXTRA_GRANT, "x")) }
' > "$r/$A/java/a/B.kt"; jset "$r/1_cicd/src/data/perms-guard.json" 'd["account_jump"]["pending"]={"ac_cloud-a/app/src/main/java/a/B.kt":"another ticket owns this file and drops the launch"}'; expect "P10 a pending file of another ticket is covered but green" 0 "$r"
r="$(mk)"; jset "$r/1_cicd/src/data/perms-guard.json" 'd["account_jump"]["min_files"]=50'; expect "P10 a guard that scans nothing is red" 1 "$r"
# P12 (#2104): every runtime / special id has a request path in the app's own code.
r="$(mk)"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["first_run"]="own:A.kt"'; regen "$r"; expect "P12 own first run that asks nothing is red" 1 "$r"
r="$(mk)"; printf 'class A { fun f(a: Activity) = a.requestPermissions(arrayOf("x"), 1) }
' > "$r/$A/java/a/A.kt"; jset "$r/1_cicd/src/data/perms-guard.json" 'd["one_place"]["allow"]=d["one_place"]["allow"]+["ac_cloud-a/app/src/main/java/a/A.kt"]'; jset "$r/ac_cloud-a/build.json" 'd["perms"]["first_run"]="own:A.kt"'; regen "$r"; expect "P12 own first run whose file asks is green" 0 "$r"
# P13 (#2104): vault / fleet grants are declared, listed on the Perms page and asked from the app.
r="$(mk)"; printf 'class B { val b = FleetBearer.token(c) }
' > "$r/$A/java/a/B.kt"; expect "P13 code using the fleet.bearer grant without perms.grants is red" 1 "$r"
r="$(mk)"; printf 'class B { val b = FleetBearer.token(c) }
' > "$r/$A/java/a/B.kt"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["grants"]=["fleet.bearer"]'; regen "$r"; expect "P13 the same with the grant declared is green" 0 "$r"
r="$(mk)"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["grants"]=["no.such.grant"]'; regen "$r"; expect "P13 a grant id outside the catalogue is red" 1 "$r"
r="$(mk)"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["grants"]=["fleet.bearer"]'; regen "$r"; jset "$r/data/fleet/app-perms.json" 'd["apps"]["com.x.a"]["grants"]=[]'; expect "P13 a dataset entry that lost its grants (stale) is red" 1 "$r"
r="$(mk)"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["grants"]=["fleet.bearer"]'; regen "$r"; python3 - "$r" <<'PY'
import json,sys; d=json.load(open(sys.argv[1]+"/data/fleet/app-perms.json")); g=d["apps"]["com.x.a"]["grants"][0]; assert g["label"] and g["why"], g
PY
echo "  ok   P13 the dataset carries each grant's label and why (the Perms row's text)"
r="$(mk)"; mkdir -p "$r/ab_cloud-libs-shared/libs/keyboard/src/main"; echo 'plugins {}' > "$r/ab_cloud-libs-shared/libs/keyboard/build.gradle"; jset "$r/ac_cloud-a/build.json" 'd["modules"]["libs:keyboard"]={"dir":"../ab_cloud-libs-shared/libs/keyboard"}'; expect "P13 a linked lib that reads a grant (keyboard, autocomplete.read) needs it declared (red)" 1 "$r"
# P14 / P15 (#2104): permission-requiring APIs outside the catalogue, and foreground service types.
VIB='android.permission.VIBRATE'
r="$(mk)"; printf 'class B { fun g(v: Vibrator) = v.vibrate(1L) }\n' > "$r/$A/java/a/B.kt"; expect "P14 a Vibrator.vibrate call with no VIBRATE in the merged manifest is red" 1 "$r"
r="$(mk)"; printf 'class B { fun g(v: Vibrator) = v.vibrate(1L) }\n' > "$r/$A/java/a/B.kt"; addperm "$r" $VIB; jset "$r/$RS" 'd["android.permission.VIBRATE"]="Vibrates."'; expect "P14 the same with VIBRATE declared (and its Perms row reason) is green" 0 "$r"
r="$(mk)"; printf 'class B { // v.vibrate(1L) only in prose\n}\n' > "$r/$A/java/a/B.kt"; expect "P14 the call named only in a comment is green" 0 "$r"
r="$(mk)"; printf 'import android.os.VibrationEffect\nclass B\n' > "$r/$A/java/a/B.kt"; expect "P14 an import alone is not a use (green)" 0 "$r"
r="$(mk)"; printf 'class B { fun g(v: Vibrator) = v.vibrate(1L) }\n' > "$r/$A/java/a/B.kt"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["waived"]={"android.permission.VIBRATE":"the call sits behind a feature flag that is off"}'; regen "$r"; expect "P14 a waiver with a reason is green" 0 "$r"
r="$(mk)"; mkdir -p "$r/ab_cloud-libs-shared/libs/lib3/src/main/java/l"; echo 'plugins {}' > "$r/ab_cloud-libs-shared/libs/lib3/build.gradle"; printf 'class L { fun g(m: WifiManager) = m.getConnectionInfo() }\n' > "$r/ab_cloud-libs-shared/libs/lib3/src/main/java/l/L.kt"; jset "$r/ac_cloud-a/build.json" 'd["modules"]["libs:lib3"]={"dir":"../ab_cloud-libs-shared/libs/lib3"}'; expect "P14 a compiled shared lib using an API whose permission nothing declares is red" 1 "$r"
r="$(mk)"; sed -i 's#<application/>#<application><service android:foregroundServiceType="dataSync"/></application>#' "$r/$A/AndroidManifest.xml"; expect "P15 a dataSync foreground service without FOREGROUND_SERVICE_DATA_SYNC is red" 1 "$r"
r="$(mk)"; addperm "$r" android.permission.FOREGROUND_SERVICE_DATA_SYNC; sed -i 's#<application/>#<application><service android:foregroundServiceType="dataSync"/></application>#' "$r/$A/AndroidManifest.xml"; jset "$r/$RS" 'd["android.permission.FOREGROUND_SERVICE_DATA_SYNC"]="Foreground sync."'; expect "P15 the same with the type permission is green" 0 "$r"
# perms.apk_variance (#2104): a reasoned difference between the repo manifests and the built APK
r="$(mk)"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["apk_variance"]={"android.permission.CAMERA":"merged at build time from the fork tree, not in this repo"}'; regen "$r"; expect "P9 apk_variance with a reason is green" 0 "$r"
r="$(mk)"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["apk_variance"]={"android.permission.CAMERA":"x"}'; regen "$r"; expect "P9 apk_variance without a reason is red" 1 "$r"
r="$(mk)"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["apk_variance"]={"no_such_thing":"a reason that is long enough to count"}'; regen "$r"; expect "P9 apk_variance naming neither an id nor a permission is red" 1 "$r"
r="$(mk)"; jset "$r/ac_cloud-a/build.json" 'd["perms"]["needs"].append("camera"); d["perms"]["apk_variance"]={"camera":"merged at build time from the fork tree, not in this repo"}'; regen "$r"; expect "P2 a need the repo manifest lacks is green under a reasoned apk_variance" 0 "$r"
# P16 (#2104): a call to Cloud Account's provider asks a missing grant in context (GrantRetry), or is baselined.
r="$(mk)"; printf 'class B { fun g(c: Context) = c.contentResolver.call(Uri.parse("content://com.diegonmarcos.cloudaccount.accountdata"), "secret", "x", null) }\n' > "$r/$A/java/a/B.kt"; expect "P16 a provider call with no in-context grant request is red" 1 "$r"
r="$(mk)"; printf 'class B { fun g(c: Context) = GrantRetry.ensureBundle(c, "tmp.grant") { c.contentResolver.call(Uri.parse("content://com.diegonmarcos.cloudaccount.accountdata"), "secret", "x", null) } }\n' > "$r/$A/java/a/B.kt"; expect "P16 the same call wrapped in GrantRetry is green" 0 "$r"
r="$(mk)"; printf 'class B { fun g(c: Context) = c.contentResolver.call(Uri.parse("content://other.provider"), "x", null, null) }\n' > "$r/$A/java/a/B.kt"; expect "P16 a call to another provider is not covered (green)" 0 "$r"
r="$(mk)"; printf 'class B { fun g(c: Context) = c.contentResolver.call(Uri.parse("content://com.diegonmarcos.cloudaccount.accountdata"), "secret", "x", null) }\n' > "$r/$A/java/a/B.kt"; jset "$r/1_cicd/src/data/perms-guard.json" 'd["jit_grants"]["baseline"]={"ac_cloud-a/app/src/main/java/a/B.kt":"another ticket moves this call onto GrantRetry"}; d["jit_grants"]["baseline_max"]=1'; expect "P16 a baselined call with a reason is green" 0 "$r"
r="$(mk)"; jset "$r/1_cicd/src/data/perms-guard.json" 'd["jit_grants"]["baseline"]={"ac_cloud-a/app/src/main/java/a/B.kt":"another ticket moves this call onto GrantRetry"}; d["jit_grants"]["baseline_max"]=1'; expect "P16 a baseline entry that no longer violates must be dropped (red)" 1 "$r"
rm -f "${OUT:?}"
[ "$fails" -eq 0 ] && echo "perms-guard.test: all green" || { echo "perms-guard.test: $fails FAILED"; exit 1; }
