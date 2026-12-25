#!/usr/bin/env bash
# test-gh-release-race — the rolling-release publish (_gh_release_put) survives a concurrent ship. Cloud Keyboard, Cloud
# Keyboard Libs and Cloud Libs publish to the one release `latest`; ship 46970804139 (Cloud Keyboard) built and pushed its APK,
# then `gh release upload latest ... || gh release create latest ...` failed with "a release with the same tag name already
# exists": the upload failed while another ship was writing that release, and create can never succeed on an existing tag.
# Each app's own _gh_release_put is extracted and run against a stub gh; no network.
#   1 release missing             -> created with the assets
#   2 release exists              -> swap upload (cloud-android-release-swap.sh), no create
#   3 create loses the race       -> "already exists" is not fatal: the release is reused and the upload goes through
#   4 the upload fails once       -> retried, publish succeeds
#   5 the upload always fails     -> red after 3 tries (never a silent green)
# Mutation: the former `upload || create` one-liner is run on case 3 and case 4 and must go red.
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
pass=0; fail=0
ok()  { printf '  ok    %s\n' "$1"; pass=$((pass + 1)); }
bad() { printf '  FAIL  %s\n' "$1"; fail=$((fail + 1)); }

extract() { awk '/^_gh_release_put\(\) \{/{p=1} p{print} p&&/^\}/{exit}' "$1"; }

OLD='_gh_release_put() {
  local tag="$1" title="$2"; shift 2
  gh release upload "$tag" "$@" --clobber 2>/dev/null \
    || gh release create "$tag" --title "$title" --latest --notes "Auto-updated from main." "$@"
}'

# run <function file> <scenario> -> "rc=<n> creates=<n> uploads=<n>"
# scenarios: missing | exists | race (view says missing, create says already exists) | flaky (first upload fails) | down (every upload fails)
run() {
    local fn="$1" sc="$2"
    rm -f "$WORK/calls"; : > "$WORK/calls"
    cat > "$WORK/harness.sh" <<EOF
set -euo pipefail
log() { :; }
errlog() { printf 'ERR %s\n' "\$1" >&2; }
sleep() { :; }
GITHUB_WORKSPACE=/ws
# #2343 the upload goes through the fleet swap script: stand in for it, so each swap is one stub upload
sh() { case "\$1" in */1_cicd/dist/scripts/cloud-android-release-swap.sh) shift; gh release upload "\$@" ;; *) return 9 ;; esac; }
gh() {
    case "\$2" in
        view) echo view >> "$WORK/calls"; case "$sc" in missing|race) return 1 ;; *) return 0 ;; esac ;;
        create) echo create >> "$WORK/calls"
            # like GitHub: creating a tag that already has a release always fails (race: another ship made it after our view)
            case "$sc" in missing) return 0 ;; *) echo 'a release with the same tag name already exists: latest' >&2; return 1 ;; esac ;;
        upload) echo upload >> "$WORK/calls"
            case "$sc" in
                down) echo 'HTTP 422' >&2; return 1 ;;
                flaky) [ "\$(grep -c upload "$WORK/calls")" -gt 1 ] || { echo 'HTTP 502' >&2; return 1; } ;;
                race) [ "\$(grep -c create "$WORK/calls")" -gt 0 ] || { echo 'release not found' >&2; return 1; } ;;
            esac
            return 0 ;;
    esac
}
. "$fn"
_gh_release_put latest "Cloud X (rolling)" a.apk a.apk.sha256
EOF
    bash "$WORK/harness.sh" >/dev/null 2>"$WORK/err"
    local rc=$?
    echo "rc=$rc creates=$(grep -c create "$WORK/calls") uploads=$(grep -c upload "$WORK/calls")"
}

copies=0
for b in "$ROOT"/a*/build.sh; do
    grep -q '^_gh_release_put() {' "$b" || continue
    copies=$((copies + 1)); n="${b#$ROOT/}"
    extract "$b" > "$WORK/fn.sh"
    r=$(run "$WORK/fn.sh" missing); [ "$r" = "rc=0 creates=1 uploads=0" ] && ok "$n: a missing release is created" || bad "$n: missing release ($r)"
    r=$(run "$WORK/fn.sh" exists);  [ "$r" = "rc=0 creates=0 uploads=1" ] && ok "$n: an existing release gets the upload, no create" || bad "$n: existing release ($r)"
    r=$(run "$WORK/fn.sh" race);    [ "$r" = "rc=0 creates=1 uploads=1" ] && ok "$n: a create that loses the race reuses the release" || bad "$n: lost create race ($r)"
    r=$(run "$WORK/fn.sh" flaky);   [ "$r" = "rc=0 creates=0 uploads=2" ] && ok "$n: a failed upload is retried" || bad "$n: flaky upload ($r)"
    r=$(run "$WORK/fn.sh" down);    [ "${r%% *}" = "rc=1" ] && [ "${r##*uploads=}" = 3 ] && ok "$n: an upload that keeps failing is red after 3 tries" || bad "$n: failing upload ($r)"
    grep -q 'upload to release latest failed' "$WORK/err" && ok "$n: the failure says why" || bad "$n: the failure is silent"
    # every call site publishes through the helper: no `upload ... || create` pipeline left in the file
    grep -q '|| gh release create latest' "$b" && bad "$n: still carries the upload || create pipeline" || ok "$n: no upload || create pipeline left"
done
[ "$copies" -ge 3 ] && ok "$copies build.sh copies of _gh_release_put checked" || bad "only $copies build.sh copies of _gh_release_put found (expected 3: Keyboard, Keyboard Libs, Libs)"
printf '%s\n' "$OLD" > "$WORK/old.sh"
r=$(run "$WORK/old.sh" race);  [ "${r%% *}" != "rc=0" ] && ok "mutation proven red: the former pipeline fails the lost create race" || bad "mutation NOT caught on the race ($r)"
r=$(run "$WORK/old.sh" flaky); [ "${r%% *}" != "rc=0" ] && ok "mutation proven red: the former pipeline fails a flaky upload" || bad "mutation NOT caught on a flaky upload ($r)"
echo "test-gh-release-race: $pass ok, $fail failure(s)"
[ "$fail" -eq 0 ]
