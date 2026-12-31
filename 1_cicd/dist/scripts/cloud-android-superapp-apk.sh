# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-superapp-apk.sh ───
#!/bin/sh
# The Cloud SuperApp x86_64 APK for an emulator test:  <ship-run-id|release> <out.apk>   (env: GH_TOKEN, REPO)
# A green Ship run whose publish gate skipped an unchanged build uploads no APK artifact; release `latest`
# then holds that very build, so take it from there and check its .sha256. A test is never skipped for it.
set -eu
run=$1 out=$2
dl=$(mktemp -d)
mkdir -p "$(dirname "$out")"
case "$run" in
  release) ;;
  ''|*[!0-9]*) echo "::error::run id must be numeric"; exit 2 ;;
  *)
    names=$(gh api "repos/$REPO/actions/runs/$run/artifacts" --paginate --jq '.artifacts[] | select(.expired|not) | .name | select(startswith("Cloud-SuperApp") and test("x86_64|universal"))')
    for name in $names; do gh run download "$run" -R "$REPO" -n "$name" -D "$dl/$name"; done ;;
esac
pick=$(find "$dl" -name '*.apk' | sort | grep -i x86_64 | head -1)
[ -n "$pick" ] || pick=$(find "$dl" -name '*.apk' | sort | head -1)
if [ -z "$pick" ]; then
  echo "run $run carries no APK artifact; taking release latest"
  assets=$(gh api "repos/$REPO/releases/tags/latest" --jq '.assets[].name')
  apk=Cloud-SuperApp-x86_64.apk
  printf '%s\n' "$assets" | grep -qxF "$apk" || apk=Cloud-SuperApp.apk
  gh release download latest -R "$REPO" -p "$apk" -p "$apk.sha256" -D "$dl"
  want=$(cut -d' ' -f1 "$dl/$apk.sha256")
  echo "$want  $dl/$apk" | sha256sum -c -
  pick=$dl/$apk
fi
cp "$pick" "$out"
rm -rf "$dl"
