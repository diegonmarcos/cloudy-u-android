#!/usr/bin/env bash
# 785 Update all: a refused install stays refused when another app's parallel install takes the process-wide progress state
# before this app's row is read. StoreInstallWatch.failedFor reads the package's own Install-stage note besides that state, and
# StoreCacheStagesTest holds it with a deterministic test. Each check has a mutation that must go red.
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
W="$ROOT/ab_cloud-libs-shared/libs/appstore/src/main/java/com/diegonmarcos/superapp/appstore/StoreInstallWatch.kt"
T="$HERE/../app/src/test/java/com/diegonmarcos/superapp/apps/StoreCacheStagesTest.kt"
pass=0; fail=0
check() {  # WATCH_TEXT TEST_TEXT
    local w="$1" t="$2"
    grep -qF 'ApkCache.noteOf(ctx, pkg)?.stage == ApkCache.STAGE_INSTALL' <<<"$w" || return 1
    grep -qF 'failedFor(ctx, app.pkg)' <<<"$w" || return 1
    grep -qF '785 a refused install stays refused when another app takes the progress bar before its row is read' <<<"$t" || return 1
    grep -qF 'UpdateProgress.update(UpdateProgress.State.Idle)   // the other app' <<<"$t" || return 1
    grep -qF 'cancelInstallSheet(v.file.absolutePath, pkg)' <<<"$t" || return 1
    grep -qF 'up.outcomes.first { it.app.id == two().id }.result' <<<"$t" || return 1
    return 0
}
WT="$(cat "$W")"; TT="$(cat "$T")"
if check "$WT" "$TT"; then echo "  PASS  I1 the watch reads the package's own refusal, and the race and the two-app batch are held by tests"; pass=$((pass+1)); else echo "  FAIL  I1"; fail=$((fail+1)); fi
mut() { if check "$2" "$3"; then echo "  FAIL  mutation stayed green: $1"; fail=$((fail+1)); else echo "  PASS  mutation goes red: $1"; pass=$((pass+1)); fi; }
mut "the watch trusts the global progress state alone" "${WT//ApkCache.noteOf(ctx, pkg)?.stage == ApkCache.STAGE_INSTALL/false}" "$TT"
mut "the race test removed" "$WT" "${TT//785 a refused install stays refused when another app takes the progress bar before its row is read/x}"
mut "the fake sheet files every verdict under one package again" "$WT" "${TT//cancelInstallSheet(v.file.absolutePath, pkg)/cancelInstallSheet(v.file.absolutePath)}"
mut "the second app's outcome no longer asserted" "$WT" "${TT//up.outcomes.first { it.app.id == two().id }.result/null}"
echo "test-install-watch-own-verdict-785: $pass passed, $fail failed"
[ "$fail" -eq 0 ]
