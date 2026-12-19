#!/usr/bin/env bash
# wasm-staleness-guard.test (#2203): the guard is green on a fresh page and red, naming the rule,
# when the sidecar is missing, names no commit, or trails a commit on the trigger paths.
# git, python3 and coreutils only; no network.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
GUARD="$ROOT/1_cicd/src/scripts/cloud-android-wasm-staleness-guard.py"
[ -f "$GUARD" ] || { echo "ERROR missing $GUARD"; exit 1; }
export PYTHONDONTWRITEBYTECODE=1 GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@t GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@t
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
T="$W/t"; S="$W/side"; mkdir -p "$T/ac_cloud-fix/web" "$T/ac_cloud-fix/app" "$T/1_cicd/src/cicd" "$S"
cat > "$T/ac_cloud-fix/build.json" <<'J'
{"name":"cloud-fix","web":{"kind":"wasm","dir":"web","gh_asset":"Cloud-Fix.wasm.zip"}}
J
cat > "$T/1_cicd/src/cicd/ship-cloud-fix-wasm.yml" <<'Y'
on:
  workflow_dispatch: {}
  push:
    branches: [main]
    paths:
      - "ac_cloud-fix/web/**"
      - "ac_cloud-fix/app/**"
jobs: {}
Y
echo a > "$T/ac_cloud-fix/web/a.kt"; echo a > "$T/ac_cloud-fix/app/a.kt"
git -C "$T" init -q . && git -C "$T" add -A && git -C "$T" commit -qm one --date="2020-01-01T00:00:00"
GIT_COMMITTER_DATE="2020-01-01T00:00:00" git -C "$T" commit -q --amend -m one --date="2020-01-01T00:00:00"
C1="$(git -C "$T" rev-parse HEAD)"
run() { python3 "$GUARD" --root "$T" --sidecars "$S" --grace-minutes 0; }
printf 'identity\n%s\n' "$C1" > "$S/Cloud-Fix.wasm.zip.source"
run >/dev/null && ok "fresh page passes" || fail "fresh page is red"
rm "$S/Cloud-Fix.wasm.zip.source"
out="$(run)"; [[ $? -ne 0 && "$out" == *"S1 ac_cloud-fix"* ]] && ok "S1 a page never published is red" || fail "S1 not caught: $out"
printf 'identity\nnot-a-sha\n' > "$S/Cloud-Fix.wasm.zip.source"
out="$(run)"; [[ $? -ne 0 && "$out" == *"S2 ac_cloud-fix"* ]] && ok "S2 a sidecar without a commit is red" || fail "S2 not caught: $out"
printf 'identity\n%s\n' "$C1" > "$S/Cloud-Fix.wasm.zip.source"
echo b > "$T/ac_cloud-fix/app/a.kt"; git -C "$T" commit -qam two --date="2020-01-02T00:00:00"
out="$(run)"; [[ $? -ne 0 && "$out" == *"S3 ac_cloud-fix"* ]] && ok "S3 an app/ change after the published commit is red" || fail "S3 not caught: $out"
C2="$(git -C "$T" rev-parse HEAD)"
printf 'identity\n%s\n' "$C2" > "$S/Cloud-Fix.wasm.zip.source"
run >/dev/null && ok "republished page is green again" || fail "republished page still red"
echo x > "$T/README"; git -C "$T" add README; git -C "$T" commit -qm three
run >/dev/null && ok "a commit outside the trigger paths does not make it stale" || fail "unrelated commit made it red"
[ "$FAILURES" -eq 0 ] && { echo "all ok"; exit 0; } || exit 1
