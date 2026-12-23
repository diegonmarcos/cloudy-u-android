#!/usr/bin/env bash
# The generator enumerates the repo's apps only: a symlink leaving the repo is ignored, tracked or not, target present or not, so CI
# (sibling repos absent) and a clone beside them generate the same. git, python3; no network.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
S="$ROOT/1_cicd/src/scripts"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
mkdir -p "$T/outside/app" "$T/repo/real"
echo '{}' > "$T/outside/app/build.json"; echo '{}' > "$T/repo/real/build.json"
ln -s ../outside/app "$T/repo/out-link"; ln -s ../outside/absent "$T/repo/dangling-link"; ln -s real "$T/repo/in-link"
git -C "$T/repo" init -q && git -C "$T/repo" add real out-link dangling-link in-link
foreign() { python3 -B "$S/cloud_android_app_dirs.py" "$T/repo" "$T/repo/$1"; }
foreign out-link      && ok "a tracked symlink to an app outside the repo is ignored" || fail "a symlink leaving the repo is taken as an app"
foreign dangling-link && ok "a dangling symlink leaving the repo is ignored"          || fail "a dangling outside link is taken as an app"
foreign in-link       && fail "a symlink inside the repo is ignored"                  || ok "a symlink inside the repo is an app"
foreign real          && fail "a real app dir is ignored"                             || ok "a real app dir is an app"
# every */build.json enumeration of the generator asks
E_SH="$S/cloud-android-ship-repo-workflow-engine.sh"
n_glob=$(grep -cE '\*"?/build\.json|"\*", "build\.json"|d, "build\.json"\)\)' "$E_SH"); n_ask=$(grep -cE 'foreign\(root|cloud_android_app_dirs\.py' "$E_SH")
[ "$n_ask" -ge "$n_glob" ] && ok "the workflow engine filters each of its $n_glob app enumerations" || fail "the engine enumerates apps $n_glob times and filters $n_ask"
grep -q 'foreign(root' "$S/cloud-android-mesh-slices-gen.py" && ok "the mesh slice generator filters too" || fail "the mesh slice generator takes any dir"
[ "$FAILURES" -eq 0 ] || exit 1
echo "all ok"
