#!/usr/bin/env bash
# #2208 P1c stage C: the Compose/androidx lint family runs (it was disabled while AGP 8.7.3's lint crashed on it). Fails when the
# init script disables any of those ids again, or lint-compile.json::lintdebug stops pinning the newer lint that runs them.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
INIT="$ROOT/1_cicd/src/gradle/lint-android.init.gradle"; DATA="$ROOT/1_cicd/src/data/lint-compile.json"; RUN="$ROOT/1_cicd/src/scripts/cloud-android-prebuild-lint-android.sh"
F=0; ok() { printf 'ok     %s\n' "$1"; }; fail() { printf 'FAIL   %s\n' "$1"; F=$((F + 1)); }
IDS='RememberInComposition|FrequentlyChangingValue|NonNullableMutableLiveData|ComposableNaming|FragmentLiveDataObserve|UnrememberedMutableState'
chk() { grep -Eq "disable[ .(]+.*($IDS)|($IDS).*\.each *\{ *disable" "$1" && return 1 || return 0; }
chk "$INIT" && ok "the init script disables no Compose/androidx lint id (coverage restored)" || fail "the init script disables a Compose/androidx lint id again: pin a lint that does not crash instead"
T="$(mktemp)"; trap 'rm -f "$T"' EXIT; printf "disable.add('RememberInComposition')\n" > "$T"
chk "$T" && fail "mutant: a disabled Compose id is not caught" || ok "mutant: a disabled Compose id is caught"
v="$(jq -r '.lintdebug.lint_version // empty' "$DATA")"
[ -n "$v" ] && ok "lintdebug.lint_version is pinned ($v)" || fail "lintdebug.lint_version is not pinned"
grep -q "android.experimental.lint.version" "$RUN" && ok "the runner passes the pinned lint version" || fail "the runner does not pass the lint version"
[ "$F" -eq 0 ] && echo "all ok" || { echo "$F failure(s)"; exit 1; }
