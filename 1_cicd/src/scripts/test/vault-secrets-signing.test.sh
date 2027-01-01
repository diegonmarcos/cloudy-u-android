#!/usr/bin/env bash
# #2517 the vault's Shared/ is becoming Secrets/. Runs each app's own _resolve_signing (declared paths stay Shared/)
# against a fake vault laid out both ways. MIN is the number of apps moved so far: it only goes up, wave by wave.
set -u
ROOT="${1:-$(cd "$(dirname "$0")/../../../.." && pwd)}"
MIN=5
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
n=0; bad=0
for f in "$ROOT"/*/build.sh "$ROOT"/*/*/build.sh; do
  grep -q 'ks_rel/#Shared' "$f" 2>/dev/null || continue
  n=$((n+1))
  awk '/^_resolve_signing\(\)/{p=1} p{print} p&&/^}/{exit}' "$f" > "$T/fn.sh"
  for d in Shared Secrets; do
    rm -rf "$T/v"; mkdir -p "$T/v/$d/k"; : > "$T/v/$d/k/release.jks"; : > "$T/v/$d/k/s.yaml"
    got="$(env -u CI -u GITHUB_ACTIONS VAULT_DIR="$T/v" bash -c '
      _release_var() { case "$1" in *keystore) echo Shared/k/release.jks;; *) echo Shared/k/s.yaml;; esac; }
      log() { :; }; errlog() { :; }; sops() { [ -f "${@: -1}" ] && echo x; }
      . "$1"; _resolve_signing >/dev/null; echo "$ANDROID_KEYSTORE_FILE"' _ "$T/fn.sh" 2>&1)"
    [ "$got" = "$T/v/$d/k/release.jks" ] || { echo "FAIL ${f#"$ROOT"/}: vault laid out as $d/ resolved '${got:-nothing}'"; bad=$((bad+1)); }
  done
done
[ "$n" -ge "$MIN" ] || { echo "FAIL $n apps read both vault layouts, expected at least $MIN"; bad=$((bad+1)); }
[ "$bad" = 0 ] && echo "ok   vault-secrets-signing: $n apps resolve the shared key under Shared/ and Secrets/" || exit 1
