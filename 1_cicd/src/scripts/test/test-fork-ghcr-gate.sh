#!/usr/bin/env bash
# test-fork-ghcr-gate — #1477 every fork engine's GHCR visibility gate (_ghcr_gate_public) survives a token endpoint that
# answers no JSON. Ship Cloud Gallery 46933685521 pushed both tags, then the gate piped the anonymous token reply (an error
# page while GHCR refused streams) into jq under `set -e -o pipefail`: "jq: parse error" failed the publish step, so a
# published APK read as "published nothing". The gate must stay undecided on such a reply: return 0, keep the mirror (never
# reach the DELETE), and say so. It must still delete a mirror that is really private (JSON token, manifest not 200), and
# pass a public one. Each engine's own function, and the copy in every app's build.sh, is extracted and run with stub
# curl / gh; no network.
# Mutation: the former one-liner (curl | jq straight into token=) is swapped back in and must go red.
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
pass=0; fail=0
ok()  { printf '  ok    %s\n' "$1"; pass=$((pass + 1)); }
bad() { printf '  FAIL  %s\n' "$1"; fail=$((fail + 1)); }

OLD='  token="$(curl -H "Authorization:" -sS --max-time 30 \
    "https://${registry}/token?scope=${scope}&service=${registry}" 2>/dev/null \
    | jq -r '"'"'.token // empty'"'"')"'

extract() { awk '/^_ghcr_gate_public\(\) \{/{p=1} p{print} p&&/^\}/{exit}' "$1"; }

# run <function file> <token reply> <manifest status> -> prints "rc=<n> deleted=<0|1>"
run() {
    local fn="$1" reply="$2" status="$3"
    cat > "$WORK/harness.sh" <<EOF
set -euo pipefail
errlog() { printf 'ERR %s\n' "\$1" >&2; }
curl() {
    case "\$*" in
        *"/token?"*) printf '%s' '$reply' ;;
        *"/manifests/"*) printf '%s' '$status' ;;
    esac
}
gh() { echo deleted > "$WORK/deleted"; }
. "$fn"
_ghcr_gate_public ns img tag ghcr.io
EOF
    rm -f "$WORK/deleted"
    bash "$WORK/harness.sh" >/dev/null 2>"$WORK/err"
    local rc=$?
    echo "rc=$rc deleted=$([ -f "$WORK/deleted" ] && echo 1 || echo 0)"
}

engines=$(grep -l '^_ghcr_gate_public() {' "$ROOT"/1_cicd/src/scripts/cloud-*-engine.sh)
[ -n "$engines" ] || { echo "FAIL no engine defines _ghcr_gate_public"; exit 1; }
for e in $engines; do
    n=$(basename "$e")
    extract "$e" > "$WORK/fn.sh"
    [ "$(run "$WORK/fn.sh" 'Forbidden' '')" = "rc=0 deleted=0" ] && ok "$n: a non-JSON token reply keeps the mirror and does not fail the publish" || bad "$n: a non-JSON token reply fails the publish or deletes the mirror ($(run "$WORK/fn.sh" 'Forbidden' ''))"
    grep -q 'answered no JSON' "$WORK/err" && ok "$n: the undecided gate says why" || bad "$n: the undecided gate is silent"
    [ "$(run "$WORK/fn.sh" '{"token":"t"}' '200')" = "rc=0 deleted=0" ] && ok "$n: a public mirror passes" || bad "$n: a public mirror does not pass"
    [ "$(run "$WORK/fn.sh" '{"token":"t"}' '401')" = "rc=0 deleted=1" ] && ok "$n: a private mirror is still deleted" || bad "$n: a private mirror is no longer deleted"
    # mutation: the former pipeline
    python3 - "$WORK/fn.sh" "$WORK/mut.sh" "$OLD" <<'PY'
import re, sys
s = open(sys.argv[1]).read()
new = re.search(r'  local reply\n.*?\n  fi\n', s, re.S)
assert new, "fixed block not found"
open(sys.argv[2], "w").write(s[:new.start()] + sys.argv[3] + "\n" + s[new.end():])
PY
    [ "$(run "$WORK/mut.sh" 'Forbidden' '')" != "rc=0 deleted=0" ] && ok "$n: mutation proven red (the former curl | jq pipeline)" || bad "$n: mutation NOT caught (the former pipeline passes too)"
done
# every app's own build.sh that carries the gate (the vendored fork copies and the ~34 hand-kept app dispatchers alike) runs
# the same four cases and the same mutation: a copy left on the former pipeline is red here
copies=0
for b in "$ROOT"/a*/build.sh; do
    grep -q '^_ghcr_gate_public() {' "$b" || continue
    copies=$((copies + 1))
    n="${b#$ROOT/}"
    extract "$b" > "$WORK/b.sh"
    grep -q 'answered no JSON' "$WORK/b.sh" && ok "$n: carries the fixed gate" || bad "$n: carries the former gate"
    [ "$(run "$WORK/b.sh" 'Forbidden' '')" = "rc=0 deleted=0" ] && ok "$n: a non-JSON token reply keeps the mirror" || bad "$n: a non-JSON token reply fails the publish or deletes the mirror"
    [ "$(run "$WORK/b.sh" '{"token":"t"}' '200')" = "rc=0 deleted=0" ] && ok "$n: a public mirror passes" || bad "$n: a public mirror does not pass"
    [ "$(run "$WORK/b.sh" '{"token":"t"}' '401')" = "rc=0 deleted=1" ] && ok "$n: a private mirror is still deleted" || bad "$n: a private mirror is no longer deleted"
done
# the scan itself must find the fleet's copies (an empty glob would pass vacuously)
# 39 since #2502: ac_cloud-kg-store (and its build.sh) was retired into Cloud Search
[ "$copies" -ge 39 ] && ok "$copies app build.sh copies of the gate checked" || bad "only $copies app build.sh copies of the gate found (expected 39 or more)"
# mutation of the app-copy check: one copy reverted to the former pipeline must be red
first=$(grep -l '^_ghcr_gate_public() {' "$ROOT"/a*/build.sh | head -1)
extract "$first" > "$WORK/b.sh"
python3 - "$WORK/b.sh" "$WORK/bmut.sh" "$OLD" <<'PY2'
import re, sys
s = open(sys.argv[1]).read()
new = re.search(r'  local reply\n.*?\n  fi\n', s, re.S)
assert new, "fixed block not found"
open(sys.argv[2], "w").write(s[:new.start()] + sys.argv[3] + "\n" + s[new.end():])
PY2
[ "$(run "$WORK/bmut.sh" 'Forbidden' '')" != "rc=0 deleted=0" ] && ok "app copy mutation proven red (${first#$ROOT/} with the former pipeline)" || bad "app copy mutation NOT caught"
echo "test-fork-ghcr-gate: $pass ok, $fail failure(s)"
[ "$fail" -eq 0 ]
