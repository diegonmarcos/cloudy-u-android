#!/usr/bin/env bash
# The adopt guard must be GREEN on the tree as committed and RED for each way an APK can lose the adopt capability. Each case
# mutates a throwaway copy of the guard's inputs.
set -u
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../../../.." && pwd)"
GUARD="$HERE/../cloud-android-adopt-guard.py"
CORE=ab_cloud-libs-shared/libs/core/src/main/AndroidManifest.xml
ZIRKUS=ad_CG-Zirkusverse/src-tauri/gen/android/app
fails=0
base="$(mktemp -d)"; trap 'rm -rf "$base"' EXIT
(cd "$ROOT" && git ls-files -z -- '*.gradle' '*.gradle.kts' '*.patch' '*AndroidManifest.xml' aa_cloud-superapp/data/constellation-fleet.json \
  | xargs -0 cp --parents -t "$base/") || exit 1

expect() { # name want-exit must-print mutation
  local r out got; r="$(mktemp -d)"; cp -a "$base/." "$r/"
  (cd "$r" && eval "$4")
  out="$(python3 "$GUARD" "$r" 2>&1)"; got=$?
  if [ "$got" -eq "$2" ] && [[ "$out" == *"$3"* ]]; then echo "  ok   $1"
  else echo "  FAIL $1 (exit $got, wanted $2 naming '$3')"; echo "$out"; fails=$((fails+1)); fi
  rm -rf "$r"
}
expect "the committed tree is green" 0 "adopt guard OK" true
expect "removed from one app (Zirkusverse unlinks libs:core)" 1 "A2 cg-zirkusverse" "sed -i '/project(\":libs:core\")/d' $ZIRKUS/build.gradle.kts"
expect "a commented-out link does not count" 1 "A2 calc" "sed -i \"s|^\( *\)\(implementation project(':libs:core')\)|\1// \2|\" ac_cloud-calc/app/build.gradle"
expect "removed from a no-code APK" 1 "A2 lib-rootfs-termux" "sed -i '/feature.ADOPT/d' ac_cloud-termux/rootfs-lib/src/main/AndroidManifest.xml"
expect "an app removes it at merge time" 1 "A3 cg-zirkusverse" \
  "sed -i 's|</application>|<meta-data android:name=\"com.diegonmarcos.cloud.feature.ADOPT\" tools:node=\"remove\" />&|' $ZIRKUS/src/main/AndroidManifest.xml"
expect "a per-app copy beside the shared one" 1 "A4 cg-zirkusverse" \
  "sed -i 's|</application>|<meta-data android:name=\"com.diegonmarcos.cloud.feature.ADOPT\" android:value=\"true\" />&|' $ZIRKUS/src/main/AndroidManifest.xml"
expect "the shared flag is dropped" 1 "A1 " "sed -i '/feature.ADOPT/d' $CORE"
expect "an empty roster is not a pass" 1 "A5 " "echo '{\"apps\":[]}' > aa_cloud-superapp/data/constellation-fleet.json"
[ "$fails" -eq 0 ] || { echo "$fails case(s) failed"; exit 1; }
