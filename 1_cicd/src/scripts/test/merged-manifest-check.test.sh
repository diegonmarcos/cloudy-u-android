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
# the built APK itself (no aapt2 on the runner): a binary AndroidManifest.xml in a zip is read by the embedded reader
mkapk() {  # out.apk perm...
  python3 - "$@" <<'PY'
import struct, sys, zipfile
out, perms = sys.argv[1], sys.argv[2:]
strs = ["package", "name", "manifest", "uses-permission", "com.x.a"] + perms
def pool():
    body = b""; offs = []
    for t in strs:
        offs.append(len(body)); body += struct.pack("<H", len(t)) + t.encode("utf-16-le") + b"\0\0"
    body += b"\0" * (-len(body) % 4)
    n = len(strs); hs = 28; start = hs + 4 * n
    return struct.pack("<HHIIIIII", 1, hs, start + len(body), n, 0, 0, start, 0)[:28] + struct.pack("<%dI" % n, *offs) + body
def start(tag, attrs):
    ext = struct.pack("<IIHHHHHH", 0xffffffff, strs.index(tag), 0x14, 0x14, len(attrs), 0, 0, 0)
    a = b"".join(struct.pack("<IIIHBBI", 0xffffffff, strs.index(k), strs.index(v), 8, 0, 3, strs.index(v)) for k, v in attrs)
    size = 16 + len(ext) + len(a)
    return struct.pack("<HHIII", 0x102, 16, size, 1, 0xffffffff) + ext + a
body = pool() + start("manifest", [("package", "com.x.a")]) + b"".join(start("uses-permission", [("name", p)]) for p in perms)
zipfile.ZipFile(out, "w").writestr("AndroidManifest.xml", struct.pack("<HHI", 3, 8, 8 + len(body)) + body)
PY
}
apk() {  # root verdict-name want
  ANDROID_HOME=/nonexistent python3 "$CHECK" --root "$1" --apk "$1/a.apk" > "$1/out.txt" 2>&1; got=$?
  if [ "$got" -eq "$2" ]; then echo "  ok   $3"; else echo "  FAIL $3 (exit $got, wanted $2)"; cat "$1/out.txt"; fails=$((fails+1)); fi
  rm -rf "${1:?}"
}
r="$(mk)"; mkapk "$r/a.apk" android.permission.INTERNET android.permission.POST_NOTIFICATIONS; apk "$r" 0 "a conforming binary APK is green (read without aapt2)"
r="$(mk)"; mkapk "$r/a.apk" android.permission.INTERNET android.permission.POST_NOTIFICATIONS android.permission.VIBRATE; apk "$r" 1 "a binary APK permission with no Perms row is red"
r="$(mk)"; mkapk "$r/a.apk" android.permission.INTERNET; apk "$r" 1 "a binary APK missing a permission its Perms row needs is red"
# perms.apk_variance: a reasoned difference between the repo manifests and the built APK is skipped both ways
r="$(mk)"; echo "uses-permission: name='android.permission.CAMERA'" >> "$r/perms.txt"; echo '{"apps": {"com.x.a": {"needs": ["notifications"], "apk_variance": {"camera": "merged at build from the fork tree"}}}}' > "$r/data/fleet/app-perms.json"; expect "$r" 0 "an APK permission under a reasoned apk_variance is green"
r="$(mk)"; echo "uses-permission: name='android.permission.VIBRATE'" >> "$r/perms.txt"; echo '{"reasons_asset": "reasons.json", "apk_check_warn_only": {"com.x.a": "the published APK could not be read when the check was introduced"}}' > "$r/1_cicd/src/data/perms-guard.json"; expect "$r" 0 "a warn-only package reports a mismatch and stays green"
r="$(mk)"; echo "uses-permission: name='android.permission.VIBRATE'" >> "$r/perms.txt"; echo '{"reasons_asset": "reasons.json", "apk_check_exempt": {"com.x.a": "upstream tree"}}' > "$r/1_cicd/src/data/perms-guard.json"; echo '{"apps": {}}' > "$r/data/fleet/app-perms.json"; expect "$r" 0 "an exempt package with no declaration is skipped"
[ "$fails" -eq 0 ] && echo "merged-manifest-check.test: all green" || { echo "merged-manifest-check.test: $fails FAILED"; exit 1; }
