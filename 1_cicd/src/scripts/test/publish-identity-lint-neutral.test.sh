#!/usr/bin/env bash
# #2208 P1c: the lint partial's fenced block and its `needs:` line are not in the APK, so they move no publish
# identity; an edit anywhere else in a ship workflow (just outside the fence included) still does.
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
      - run: echo build
Y
git -C "$F" init -q . && git -C "$F" add -A && git -C "$F" -c user.email=t@t -c user.name=t commit -qm base
export CLOUD_ANDROID_ROOT="$F"
ident() { sh "$ID" compute ac_cloud-a 2>/dev/null; }
commit() { git -C "$F" add -A && git -C "$F" -c user.email=t@t -c user.name=t commit -qm "$1"; }
BASE="$(ident)"; [ -n "$BASE" ] || fail "fixture: empty identity"

# inject the lint exactly as the partial does: a fenced job before the build job, a needs line after its key
python3 - "$WF" <<'PY'
import sys
p = sys.argv[1]; t = open(p).read()
fence = ("  # ── LINT-MANAGED: injected by _lint.yml.in ──\n  lint:\n    runs-on: ubuntu-latest\n    steps:\n      - run: echo lint\n"
         "  # ── end LINT-MANAGED ──\n")
t = t.replace("jobs:\n", "jobs:\n" + fence, 1).replace("  build_and_publish:\n", "  build_and_publish:\n    needs: [lint]  # lint-managed\n", 1)
open(p, "w").write(t)
PY
commit "inject lint"
[ "$(ident)" = "$BASE" ] && ok "injecting the lint block and the needs line moves no identity" || fail "N1 injecting the lint moved the identity"

sed -i 's/echo lint$/echo lint more/' "$WF"; commit "edit inside fence"
[ "$(ident)" = "$BASE" ] && ok "editing the lint job inside the fence moves no identity" || fail "N2 an edit inside the fence moved the identity"

sed -i 's/needs: \[lint\]  # lint-managed/needs: [lint, other]  # lint-managed/' "$WF"; commit "edit needs"
[ "$(ident)" = "$BASE" ] && ok "editing the managed needs line moves no identity" || fail "N3 an edit of the needs line moved the identity"

# mutants: anything else in the workflow still publishes
sed -i 's/echo build$/echo build2/' "$WF"; commit "build step"
[ "$(ident)" != "$BASE" ] && ok "M1 an edit of the build job just outside the fence still moves the identity" || fail "M1 a build-step edit stayed hidden"
sed -i 's/echo build2$/echo build/' "$WF"; commit "revert"
[ "$(ident)" = "$BASE" ] && ok "reverting it restores the identity" || fail "revert did not restore the identity"

python3 - "$WF" <<'PY'
import sys
p = sys.argv[1]; t = open(p).read()
t = t.replace("  # ── end LINT-MANAGED ──\n", "  # ── end LINT-MANAGED ──\n  extra:\n    runs-on: ubuntu-latest\n", 1)
open(p, "w").write(t)
PY
commit "job after fence"
[ "$(ident)" != "$BASE" ] && ok "M2 a job added right after the fence still moves the identity" || fail "M2 a job after the fence stayed hidden"

# a STEP-level fence (the vault-contract checkout injected in front of a tester step) is neutral too
git -C "$F" -c user.email=t@t -c user.name=t revert --no-edit HEAD >/dev/null
python3 - "$WF" <<'PY'
import sys
p = sys.argv[1]; t = open(p).read()
blk = ("      # \u2500\u2500 LINT-MANAGED: vault schema \u2500\u2500\n      - name: vault contract\n        run: echo x\n      # \u2500\u2500 end LINT-MANAGED \u2500\u2500\n")
t = t.replace("      - run: echo build\n", blk + "      - run: echo build\n", 1)
open(p, "w").write(t)
PY
commit "step fence"
[ "$(ident)" = "$BASE" ] && ok "a step-level fenced block moves no identity" || fail "N4 a step-level fence moved the identity"

[ "$FAILURES" -eq 0 ] && { echo "== RESULT(#2208 lint-neutral identity): held =="; exit 0; }
echo "== RESULT(#2208 lint-neutral identity): $FAILURES check(s) failed =="; exit 1
