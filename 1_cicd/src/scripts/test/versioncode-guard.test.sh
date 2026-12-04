#!/usr/bin/env bash
# #1783 P5: the version code guard goes red on each way a version code can turn non-deterministic or go down.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
G="$ROOT/1_cicd/src/scripts/cloud-android-versioncode-guard.py"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
# The old wall-clock block, pinned: Cloud Wallet's app/build.gradle as it was just before #1783 P5 migrated it
# (2ff506cd3^). Every app is migrated now, so reading a live app's gradle file gave a fixture with no old block, and the
# baseline and M3 went red for the fixture's reason, not the guard's.
OLD_SRC="1_cicd/src/scripts/test/fixtures/versioncode-old-block.gradle.fixture"
cp "$ROOT/$OLD_SRC" "$W/old.gradle"
grep -q "def codeFinal" "$W/old.gradle" || { fail "fixture source $OLD_SRC has no codeFinal"; exit 1; }
grep -q "FLEET_SOURCE_TIME" "$W/old.gradle" && { fail "fixture source $OLD_SRC is already migrated: it must carry the OLD block"; exit 1; }

mk() {  # mk <dir>: a fixture repo with one old-block app (pending) and one migrated app
    local d="$1"; mkdir -p "$d/1_cicd/src/data" "$d/a/app" "$d/b/app"
    cp "$ROOT/1_cicd/src/data/version-floor.json" "$d/1_cicd/src/data/"
    python3 - "$d" "$W/old.gradle" <<'PY'
import json, sys
d, old = sys.argv[1:3]
cfg = json.load(open(d + "/1_cicd/src/data/version-floor.json")); cfg["pending"] = ["a/app/build.gradle"]
json.dump(cfg, open(d + "/1_cicd/src/data/version-floor.json", "w"))
PY
    cp "$W/old.gradle" "$d/a/app/build.gradle"; cp "$W/old.gradle" "$d/b/app/build.gradle"
    python3 "$G" --root "$d" apply b/app/build.gradle >/dev/null
    git -C "$d" init -q . && git -C "$d" add -A
}
red() { python3 "$G" --root "$1" check >/dev/null 2>&1 && fail "$2 stayed green" || ok "$2 goes red"; }

mk "$W/ok"; python3 "$G" --root "$W/ok" check >/dev/null && ok "a pending old block plus a migrated block is green" || fail "the baseline fixture is red"
grep -q "FLEET_SOURCE_TIME" "$W/ok/b/app/build.gradle" && ok "apply rewrites the block (source commit time)" || fail "apply did not rewrite"
! grep -q "format(new java.util.Date())" "$W/ok/b/app/build.gradle" && ok "apply removes the wall clock from BUILD_TIMESTAMP" || fail "BUILD_TIMESTAMP still reads the clock"

mk "$W/m1"; sed -i 's/Math.max(3462240L/Math.max(3000000L/' "$W/m1/b/app/build.gradle"; git -C "$W/m1" add -A; red "$W/m1" "M1 a lowered floor (a code could go down)"
mk "$W/m2"; python3 - "$W/m2" <<'PY'
import json, sys
p = sys.argv[1] + "/1_cicd/src/data/version-floor.json"; c = json.load(open(p)); c["pending"].append("b/app/build.gradle"); json.dump(c, open(p, "w"))
PY
git -C "$W/m2" add -A; red "$W/m2" "M2 a migrated file left in pending"
mk "$W/m3"; python3 - "$W/m3" <<'PY'
import json, sys
p = sys.argv[1] + "/1_cicd/src/data/version-floor.json"; c = json.load(open(p)); c["pending"] = []; json.dump(c, open(p, "w"))
PY
git -C "$W/m3" add -A; red "$W/m3" "M3 an app on the wall-clock block that is not pending"
mk "$W/m4"; sed -i "s/return java.time.LocalDateTime.now(java.time.ZoneOffset.UTC)/return java.time.LocalDateTime.ofEpochSecond(System.currentTimeMillis() \/ 1000, 0, java.time.ZoneOffset.UTC)/" "$W/m4/b/app/build.gradle"; git -C "$W/m4" add -A; red "$W/m4" "M4 a wall clock call in the version block"
mk "$W/m5"; sed -i 's/"floor": 3462240/"floor": 3462241/' "$W/m5/1_cicd/src/data/version-floor.json"; git -C "$W/m5" add -A; red "$W/m5" "M5 a floor that no longer matches floor_utc"

# #2049 the fleet version rule: the versionName is "<declared MAJOR.MINOR>.<source minute>" through fleetVersionName
grep -q 'versionName "${fleetVersionName(buildJson.android.version_name)} (sha-${shortSha})"' "$W/ok/b/app/build.gradle" && ok "apply puts versionName on the fleet rule" || fail "apply left versionName off the fleet rule"
mk "$W/m6"; sed -i 's/versionName "${fleetVersionName(buildJson.android.version_name)} (sha-${shortSha})"/versionName "${buildJson.android.version_name} (sha-${shortSha})"/' "$W/m6/b/app/build.gradle"; git -C "$W/m6" add -A; red "$W/m6" "M6 a versionName back on the static declared name (v0.1.0-dev forever)"
mk "$W/m7"; sed -i 's/codeFinal - 3000000}"/codeFinal - 3000001}"/' "$W/m7/b/app/build.gradle"; git -C "$W/m7" add -A; red "$W/m7" "M7 a versionName patch that is not the minute versionCode counts"
mk "$W/m8"; sed -i '/def fleetVersionName = {/,/^}$/d' "$W/m8/b/app/build.gradle"; git -C "$W/m8" add -A; red "$W/m8" "M8 the fleetVersionName rule removed"
# #2049 follow-up: the block counts version-floor.json::rule.tick_seconds (1); a block left on the minute collides within a minute
grep -q 'getSeconds(), 1L)' "$W/ok/b/app/build.gradle" && ok "apply renders the declared one-second tick" || fail "apply did not render the declared tick"
mk "$W/m9"; sed -i 's/getSeconds(), 1L)/getSeconds(), 60L)/' "$W/m9/b/app/build.gradle"; git -C "$W/m9" add -A; red "$W/m9" "M9 a block counting minutes again (two commits of one minute share a code)"
mk "$W/m10"; sed -i 's/Math.floorDiv(java.time.Duration.between(base, fleetSourceTime).getSeconds(), 1L)/java.time.Duration.between(base, fleetSourceTime).toMinutes()/' "$W/m10/b/app/build.gradle"; git -C "$W/m10" add -A; red "$W/m10" "M10 the old toMinutes() block"

python3 "$G" --root "$ROOT" check >/dev/null && ok "the real tree is held" || fail "the real tree violates the version code guard"
echo
[ "$FAILURES" -eq 0 ] && { echo "== RESULT(#1783 version code guard): held =="; exit 0; }
echo "== RESULT(#1783 version code guard): $FAILURES check(s) failed =="; exit 1
