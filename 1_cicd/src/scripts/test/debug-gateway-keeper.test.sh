#!/usr/bin/env bash
# debug-gateway-keeper.test (#2383): the SuperApp's :38080 listener comes back, and the DNS failover probe's timeout follows the link.
# Compiles the SHIPPED ListenerKeeper.kt and ProbeTimeout.kt with debug-gateway-keeper.test.kt, then plants each regression and demands red.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
APP="$ROOT/aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp"
KEEPER="$APP/devcontrol/ListenerKeeper.kt"
PROBE="$APP/network/ProbeTimeout.kt"
TEST="$ROOT/1_cicd/src/scripts/test/debug-gateway-keeper.test.kt"
for f in "$KEEPER" "$PROBE" "$TEST"; do [ -f "$f" ] || { echo "FAIL   missing input: ${f#"$ROOT"/}"; exit 1; }; done
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT

KOTLINC=(nix shell nixpkgs#kotlin -c kotlinc)
if ! command -v nix >/dev/null 2>&1; then
  if command -v kotlinc >/dev/null 2>&1; then KOTLINC=(kotlinc)
  else echo "FAIL   no Kotlin compiler and no nix to fetch one"; exit 1; fi
fi

build_and_run() {   # <ListenerKeeper.kt> <ProbeTimeout.kt>: 2 = does not compile
  rm -f "$WORK/t.jar"
  "${KOTLINC[@]}" "$1" "$2" "$TEST" -include-runtime -d "$WORK/t.jar" >"$WORK/kotlinc.log" 2>&1 || { echo COMPILE-FAILED; cat "$WORK/kotlinc.log"; return 2; }
  timeout 120 java -cp "$WORK/t.jar" KeeperTest 2>&1 | grep -v '^Picked up JAVA_TOOL_OPTIONS'
  return "${PIPESTATUS[0]}"
}

echo "== phase 1: the shipped code must PASS =="
build_and_run "$KEEPER" "$PROBE" || { echo "FAIL   the shipped keeper or probe timeout is red"; exit 1; }

echo; echo "== phase 2: each regression must turn the test RED =="
MISSED=0
mutate() {   # <label> <file> <sed expression>
  local label="$1" src="$2" m="$WORK/$(basename "$2")" k="$KEEPER" p="$PROBE"
  sed -E "$3" "$src" >"$m"
  if diff -q "$src" "$m" >/dev/null; then echo "FAIL   mutation '$label' changed nothing"; MISSED=$((MISSED+1)); return; fi
  if [ "$src" = "$KEEPER" ]; then k="$m"; else p="$m"; fi
  build_and_run "$k" "$p" >"$WORK/mutant.out"; local st=$?
  if [ "$st" -eq 2 ]; then echo "FAIL   mutant '$label' did not compile"; MISSED=$((MISSED+1))
  elif [ "$st" -eq 0 ]; then echo "FAIL   mutant '$label' still passed"; MISSED=$((MISSED+1))
  else echo "  caught: $label"; fi
}
mutate "a failed bind is final" "$KEEPER" 's/try \{ Thread\.sleep\(backoff\) \}/try { break }/'
mutate "a silent client holds the accept thread" "$KEEPER" 's/c\.soTimeout = clientTimeoutMs; //'
mutate "no health check" "$KEEPER" 's/runCatching \{ s\.close\(\) \}$/Unit/'
mutate "a healthy listener is replaced too" "$KEEPER" "s/== 'H'\.code/== 'X'.code/"
mutate "a fixed probe timeout" "$PROBE" 's/ms = if \(latencyMs == null\)/if (false) ms = if (latencyMs == null)/'
mutate "no ceiling" "$PROBE" 's/\.coerceAtMost\(ceilingMs\.toLong\(\)\)//'
mutate "no floor" "$PROBE" 's/\.coerceAtLeast\(floorMs\.toLong\(\)\)//'
mutate "a silent round changes nothing" "$PROBE" 's/ms \* 2L/ms * 1L/'
[ "$MISSED" -eq 0 ] || { echo "FAIL   $MISSED mutation(s) not caught"; exit 1; }
echo; echo "PASS   the listener comes back and the probe timeout follows the link"
