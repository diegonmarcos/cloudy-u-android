#!/usr/bin/env bash
# #2208 cache: the `# cache-managed` lines of a ship workflow (which Gradle cache it restores, that it writes none) are not in
# the APK, so they move no publish identity; any other edit still does.
# Drives the REAL cloud-android-source-identity.sh on a fixture git repo. bash, git, jq; no network.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
ID="$ROOT/1_cicd/src/scripts/cloud-android-source-identity.sh"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
F="$W/fx"; WF="$F/1_cicd/src/cicd/ship-cloud-a.yml"
mkdir -p "$F/1_cicd/src/cicd" "$F/ac_cloud-a"
echo '{}' > "$F/ac_cloud-a/build.json"; echo 'class A' > "$F/ac_cloud-a/A.kt"
cat > "$WF" <<'Y'
name: x
env:
  WORK_DIR: ac_cloud-a
on:
  push:
    paths:
      - "ac_cloud-a/**"
jobs:
  build_and_publish:
    runs-on: ubuntu-latest
    steps:
      - uses: gradle/actions/setup-gradle@v6
        with:
          gradle-version: '8.10.2'
      - run: echo build
Y
git -C "$F" init -q . && git -C "$F" add -A && git -C "$F" -c user.email=t@t -c user.name=t commit -qm base
export CLOUD_ANDROID_ROOT="$F"
ident() { sh "$ID" compute ac_cloud-a 2>/dev/null; }
commit() { git -C "$F" add -A && git -C "$F" -c user.email=t@t -c user.name=t commit -qm "$1"; }
BASE="$(ident)"; [ -n "$BASE" ] || fail "fixture: empty identity"

python3 - "$WF" <<'PY'
import sys
p = sys.argv[1]; t = open(p).read()
t = t.replace("setup-gradle@v6\n", "setup-gradle@v6\n        env:  # cache-managed\n          GRADLE_BUILD_ACTION_CACHE_KEY_JOB: seed-a  # cache-managed\n", 1)
t = t.replace("'8.10.2'\n", "'8.10.2'\n          cache-read-only: true  # cache-managed\n", 1)
open(p, "w").write(t)
PY
commit "cache lines"
[ "$(ident)" = "$BASE" ] && ok "adding the cache-managed lines moves no identity" || fail "C1 the cache lines moved the identity"

sed -i 's/seed-a  # cache-managed/seed-b  # cache-managed/' "$WF"; commit "edit managed"
[ "$(ident)" = "$BASE" ] && ok "editing a managed line moves no identity" || fail "C2 a managed-line edit moved the identity"

sed -i "s/version: '8.10.2'/version: '8.11'/" "$WF"; commit "real edit"
[ "$(ident)" != "$BASE" ] && ok "M1 an unmarked edit beside the managed lines still moves the identity" || fail "M1 a real edit stayed hidden"
sed -i "s/version: '8.11'/version: '8.10.2'/" "$WF"; commit "revert"
[ "$(ident)" = "$BASE" ] && ok "reverting it restores the identity" || fail "revert did not restore the identity"
[ "$FAILURES" -eq 0 ] || exit 1
echo "all ok"
