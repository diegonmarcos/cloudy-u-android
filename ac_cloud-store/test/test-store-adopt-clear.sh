#!/usr/bin/env bash
# #2073 The Adopt all refusal list on the Cloud page is dismissable. Static: no build, no device, no network.
#   C1 the refusal captions (tag store-adopt-failure) are still drawn from StoreAdopt.lastReport (nothing removed)
#   C2 a Clear button (tag store-adopt-clear) is drawn only while the report is not empty
#   C3 Clear empties StoreAdopt.lastReport and bumps adoptTick (so the list redraws empty)
# Then each check is broken in a scratch copy and must turn red.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
REL=ab_cloud-libs-shared/libs/appstore/src/main/java/com/diegonmarcos/superapp/appstore/StoreCloudFragment.kt

check() {  # check <file>
  local f="$1" bad=0
  grep -q 'StoreAdopt.lastReport }' "$f" && grep -q 'StoreCaption("Adopt refused - $it", tag = "store-adopt-failure")' "$f" \
    && echo "  PASS: C1 refusal captions drawn from StoreAdopt.lastReport" || { echo "  FAIL: C1 refusal captions missing"; bad=1; }
  grep -q 'if (adoptReport.isNotEmpty()) StoreBar.Button(ctx.getString(R.string.store_adopt_clear)' "$f" && grep -q 'tag = "store-adopt-clear"' "$f" \
    && echo "  PASS: C2 Clear button shown while the report is not empty" || { echo "  FAIL: C2 no Clear button"; bad=1; }
  grep -q '{ StoreAdopt.lastReport = emptyList(); adoptTick++ }' "$f" \
    && echo "  PASS: C3 Clear empties the report and redraws" || { echo "  FAIL: C3 Clear does not empty the report"; bad=1; }
  return $bad
}

echo "== real tree"
check "$ROOT/$REL"; FAIL=$?

mutant() {  # mutant <name> <sed expr> <expected check>
  local t; t="$(mktemp)"; sed "$2" "$ROOT/$REL" > "$t"
  local out; out="$(check "$t")"
  if grep -q "FAIL: $3" <<<"$out"; then echo "  RED (good): $1"; else echo "  NOT RED: $1"; FAIL=1; fi
  rm -f "$t"
}
echo "== mutations"
mutant "captions dropped" 's/StoreCaption("Adopt refused - \$it", tag = "store-adopt-failure")/Unit/' C1
mutant "button removed" 's/StoreBar.Button(ctx.getString(R.string.store_adopt_clear)/StoreBar.Button(ctx.getString(R.string.store_adopt_clr)/' C2
mutant "clear does nothing" 's/StoreAdopt.lastReport = emptyList(); adoptTick++/adoptTick++/' C3

[ "$FAIL" -eq 0 ] && echo "ALL PASS" || { echo "FAILED"; exit 1; }
