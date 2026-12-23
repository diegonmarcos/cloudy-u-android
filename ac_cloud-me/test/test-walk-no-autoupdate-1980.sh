#!/usr/bin/env bash
# Tester (#1980): an emulator walk that installs an APK under test switches the app's self-updater off (sources walk-no-autoupdate.sh and calls
# no_autoupdate, after the install). Without it the updater installs the published release over the APK under test mid-walk: the process is killed
# ("due to installPackageLI"), the launcher is left in front and the rest of the walk measures another binary (media walk 51215961114).
# A walk whose subject IS the self-update job says so on a line "# walk-autoupdate-kept: <reason>". Mutants: the call removed, the source removed,
# the source moved before the install: each must be refused.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
WALKS="$APP/test/*.sh"
pass=0; fail=0
ok() { pass=$((pass + 1)); echo "  PASS: $*"; }
bad() { fail=$((fail + 1)); echo "  FAIL: $*"; }
INSTALL='^[^#]*adb install( |$)'
CALL='^[^#]*\. .*walk-no-autoupdate\.sh"; *no_autoupdate'
check() {  # FILE -> 0 when the walk is safe
    local first call
    first=$(grep -nE "$INSTALL" "$1" | head -1 | cut -d: -f1)
    [ -n "$first" ] || return 0
    grep -qE '^# walk-autoupdate-kept: .+' "$1" && return 0
    call=$(grep -nE "$CALL" "$1" | head -1 | cut -d: -f1)
    [ -n "$call" ] && [ "$call" -gt "$first" ]
}
n=0
for f in $WALKS; do
    [ "$(basename "$f")" = "$(basename "$0")" ] && continue
    grep -qE "$INSTALL" "$f" || continue
    n=$((n + 1))
    check "$f" && ok "$(basename "$f")" || bad "$(basename "$f") installs an APK under test and never calls no_autoupdate after it"
done
[ "$n" -ge 15 ] && ok "$n walks with an install were judged" || bad "only $n walks with an install found: the glob or the install pattern no longer matches"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
W="$APP/test/emulator-me-media-1980.sh"
sed 's/; no_autoupdate/;/' "$W" > "$T/a.sh"; check "$T/a.sh" && bad "mutant: sourced but never called was accepted" || ok "mutant: sourced but never called is refused"
grep -v 'walk-no-autoupdate' "$W" > "$T/b.sh"; check "$T/b.sh" && bad "mutant: a walk without the script was accepted" || ok "mutant: a walk without the script is refused"
{ grep -E "$CALL" "$W"; grep -vE "$CALL" "$W"; } > "$T/c.sh"; check "$T/c.sh" && bad "mutant: called before the install was accepted" || ok "mutant: called before the install is refused"
echo "test-walk-no-autoupdate-1980: $pass passed, $fail failed"
[ "$fail" -eq 0 ]
