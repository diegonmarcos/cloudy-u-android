#!/usr/bin/env bash
# #2104 the built-APK merged-manifest check must be RED when an APK permission has no Perms row, when a catalogue permission
# is not in perms.needs, and when perms.needs lists a row the APK does not ask for; GREEN on a conforming APK.
set -u
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(cd "$HERE/../../../.." && pwd)"
CHECK="$HERE/../cloud-android-merged-manifest-check.py"
fails=0
mk() {
  local r; r="$(mktemp -d)"
  mkdir -p "$r/1_cicd/src/data" "$r/fleet-private-data" "$r/data/fleet"
  cp "$REPO/fleet-private-data/perms-catalogue.json" "$r/fleet-private-data/"
  echo '{"reasons_asset": "reasons.json"}' > "$r/1_cicd/src/data/perms-guard.json"
  echo '{"android.permission.INTERNET": "net", "*.permission.RUN_COMMAND": "terminal"}' > "$r/reasons.json"
  echo '{"apps": {"com.x.a": {"needs": ["notifications"]}}}' > "$r/data/fleet/app-perms.json"
  printf "uses-permission: name='android.permission.INTERNET'\nuses-permission: name='android.permission.POST_NOTIFICATIONS'\nuses-permission: name='com.t.permission.RUN_COMMAND'\n" > "$r/perms.txt"
  echo "$r"
}
expect() {
  python3 "$CHECK" --root "$1" --perms-file "$1/perms.txt" --package com.x.a > "$1/out.txt" 2>&1; got=$?
  if [ "$got" -eq "$2" ]; then echo "  ok   $3"; else echo "  FAIL $3 (exit $got, wanted $2)"; cat "$1/out.txt"; fails=$((fails+1)); fi
  rm -rf "${1:?}"
}
expect "$(mk)" 0 "a conforming APK is green"
r="$(mk)"; echo "uses-permission: name='android.permission.VIBRATE'" >> "$r/perms.txt"; expect "$r" 1 "an APK permission with no Perms row is red"
r="$(mk)"; echo "uses-permission: name='android.permission.CAMERA'" >> "$r/perms.txt"; expect "$r" 1 "a catalogue permission missing from perms.needs is red"
r="$(mk)"; sed -i 's/"notifications"/"notifications", "camera"/' "$r/data/fleet/app-perms.json"; expect "$r" 1 "a Perms row the APK does not ask for is red"
r="$(mk)"; echo '{"apps": {}}' > "$r/data/fleet/app-perms.json"; expect "$r" 1 "an APK whose package has no Perms declaration is red"
r="$(mk)"; echo "uses-permission: name='android.permission.health.READ_STEPS'" >> "$r/perms.txt"; sed -i 's/"notifications"/"notifications", "health_connect"/' "$r/data/fleet/app-perms.json"; expect "$r" 0 "a Health Connect permission with its health_connect row is green"
[ "$fails" -eq 0 ] && echo "merged-manifest-check.test: all green" || { echo "merged-manifest-check.test: $fails FAILED"; exit 1; }
