#!/usr/bin/env bash
# publish-fork retries `oras push` on GHCR's transient "manifest blob unknown", a bounded number of times, and on
# nothing else. Drives the real step_publish_fork of cloud-mail-engine.sh with a stubbed registry: no network, no oras.
set -euo pipefail

ENGINE="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/cloud-mail-engine.sh"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
FAILS=0

# run <fail-first-N-calls> <error text>  -> prints "rc=<status> calls=<oras pushes>"
run() {
  local dir; dir="$(mktemp -d "$WORK/fixture.XXXX")"
  mkdir -p "$dir/dist"; : > "$dir/dist/cloud-comms-mail.apk"; : > "$dir/calls"
  printf '%s' '{"mode":"single-app","forks":{"mail":{"image":"img"}},"release":{"ghcr":{"registry":"r","namespace":"n","media_type":"m"}}}' > "$dir/build.json"
  local rc=0
  ( cd "$dir" && env -u GHCR_CREATE_TOKEN ORAS_PUSH_RETRY_SECONDS=0 GITHUB_SHA=0123456789 FAIL_FIRST="$1" ERR="$2" bash -c '
      set -euo pipefail
      set -- help
      source "'"$ENGINE"'" >/dev/null
      in_nix() { echo x >> "$SCRIPT_DIR/calls"
        if [ "$(wc -l < "$SCRIPT_DIR/calls")" -le "$FAIL_FIRST" ]; then echo "$ERR" >&2; return 7; fi; }
      _ghcr_gate_public() { :; }
      step_publish_fork publish-fork mail
    ' >/dev/null 2>&1 ) || rc=$?
  printf 'rc=%s calls=%s' "$rc" "$(wc -l < "$dir/calls" | tr -d ' ')"
}
expect() {
  if [ "$2" = "$3" ]; then echo "  [PASS] $1"; else echo "  [FAIL] $1 (expected $2, got $3)"; FAILS=1; fi
}
BLOB='Error response from registry: manifest blob unknown: blob unknown to registry'

expect "a clean publish pushes each of the two tags once" "rc=0 calls=2" "$(run 0 "$BLOB")"
expect "one transient refusal is retried and the publish goes through" "rc=0 calls=3" "$(run 1 "$BLOB")"
expect "two refusals are retried: the third attempt goes through" "rc=0 calls=4" "$(run 2 "$BLOB")"
expect "a refusal that persists stops after three attempts with the push's status" "rc=7 calls=3" "$(run 99 "$BLOB")"
expect "the registry's error code spelling is recognised" "rc=0 calls=3" "$(run 1 'MANIFEST_BLOB_UNKNOWN')"
expect "any other failure is not retried" "rc=7 calls=1" "$(run 99 'unauthorized: authentication required')"

[ "$FAILS" = 0 ] || { echo "test-fork-oras-retry: FAILED"; exit 1; }
echo "test-fork-oras-retry: all cases passed"
