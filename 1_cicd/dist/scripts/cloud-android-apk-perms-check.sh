# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-apk-perms-check.sh ───
#!/bin/sh
# #2104 apk-perms-check APK: the built APK's merged-manifest permissions against the app's Perms page declaration
# (cloud-android-merged-manifest-check.py), called by every build.sh oras-push step and by publish-ghcr before an APK leaves CI.
# Fails the publish on a permission with no Perms row, a Perms row the APK does not ask for, or a package with no declaration.
# Skips (with a warning) only when the fleet-private catalogue is not materialised in this checkout, as in a local run.
apk="${1:?usage: cloud-android-apk-perms-check.sh APK}"
here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../../.." && pwd)"
[ -f "$apk" ] || { echo "apk-perms-check: no APK at $apk" >&2; exit 1; }
if [ ! -f "$root/fleet-private-data/perms-catalogue.json" ]; then
  echo "::warning::apk-perms-check skipped: the fleet-private catalogue is not materialised here"; exit 0
fi
exec python3 "$here/cloud-android-merged-manifest-check.py" --root "$root" --apk "$apk"
