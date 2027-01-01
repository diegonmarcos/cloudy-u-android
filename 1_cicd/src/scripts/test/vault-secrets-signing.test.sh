#!/usr/bin/env bash
# #2517 the vault's Shared/ is becoming Secrets/. Runs each moved app's own vault resolvers (declared paths stay Shared/)
# against a fake vault laid out both ways. MIN is the number of build.sh moved so far: it only goes up, wave by wave.
set -u
ROOT="${1:-$(cd "$(dirname "$0")/../../../.." && pwd)}"
MIN=14
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
STUB='
  _decl() { case "$1" in *vault_ssh_key*) ;; *keystore*) echo Shared/k/release.jks;; *) echo Shared/k/s.yaml;; esac; }
  _release_var() { _decl "$@"; }; _json() { _decl "$@"; }; _bj() { _decl "$@"; }
  log() { :; }; errlog() { echo "$*" >&2; }; die() { echo "$*" >&2; exit 1; }
  sops() { [ -f "${@: -1}" ] && echo x; }'
fn() { awk -v f="^$2\\\\(\\\\)" '$0 ~ f{p=1} p{print} p&&/^}/{exit}' "$1"; }
run() { env -u CI -u GITHUB_ACTIONS VAULT_DIR="$T/v" bash -c "$STUB"'; . "$1"; '"$1" _ "$T/fn.sh" 2>&1 | tail -1; }
n=0; bad=0
fail() { echo "FAIL $*"; bad=$((bad+1)); }
for f in "$ROOT"/*/build.sh "$ROOT"/*/*/build.sh; do
  grep -q '/#Shared' "$f" 2>/dev/null || continue
  n=$((n+1)); name="${f#"$ROOT"/}"
  for d in Shared Secrets; do
    rm -rf "$T/v"; mkdir -p "$T/v/$d/k" "$T/v/$d/Providers/D_TOOLS-DEVICES/d2-android"
    : > "$T/v/$d/k/release.jks"; : > "$T/v/$d/k/s.yaml"; : > "$T/v/$d/Providers/D_TOOLS-DEVICES/d2-android/ssh.secrets.yaml"
    fn "$f" _resolve_signing > "$T/fn.sh"
    got="$(run '_resolve_signing >/dev/null; echo "$ANDROID_KEYSTORE_FILE"')"
    [ "$got" = "$T/v/$d/k/release.jks" ] || fail "$name: signing, vault laid out as $d/ resolved '${got:-nothing}'"
    fn "$f" _resolve_ssh_key > "$T/fn.sh"
    # a resolver that returns before touching the vault (c3-webserver) has nothing to prove
    if [ -s "$T/fn.sh" ] && ! grep -qx '  return 0' "$T/fn.sh"; then
      got="$(run '_resolve_ssh_key >/dev/null && echo "$CLOUD_SSH_KEY_B64"')"
      [ "$got" = "$(printf x | base64)" ] || fail "$name: ssh key, vault laid out as $d/ gave '${got:-nothing}'"
    fi
  done
  # every other vault read in the file that has a Shared/ declaration is rewritten too
  grep -q 'sec="$vault/$sec_rel"' "$f" && ! grep -q 'sec_rel="${sec_rel/#Shared' "$f" && fail "$name: a vault secret is read under Shared/ only"
done
# gradle's own vault reads (libs:auth's Google secret) pick the folder too, never a fixed Shared/
for g in "$ROOT"/ab_cloud-libs-shared/libs/*/build.gradle; do
  grep -q '{vaultDir}/Shared/' "$g" && fail "${g#"$ROOT"/}: reads the vault under Shared/ only"
done
[ "$n" -ge "$MIN" ] || fail "$n build.sh read both vault layouts, expected at least $MIN"
[ "$bad" = 0 ] && echo "ok   vault-secrets-signing: $n build.sh resolve the vault under Shared/ and Secrets/" || exit 1
