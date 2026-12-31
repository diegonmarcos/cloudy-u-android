#!/usr/bin/env bash
# ╔══════════════════════════════════════════════════════════════════╗
# ║ Cloud Vault — Universal Build Dispatcher                              ║
# ║                                                                  ║
# ║ Modularized monolith Android app (maps/navigation/tracker).      ║
# ║ Single APK, gradle multi-module. All toolchain (AGP, gradle,      ║
# ║ kotlin, JDK, android-sdk) comes from flake.nix — never assume     ║
# ║ host has them.                                                    ║
# ║                                                                  ║
# ║ Commands:                                                        ║
# ║   build       gradle assembleDebug → dist/<release.artifact.debug>║
# ║   release     gradle assembleRelease (signed if keystore present) ║
# ║   dev         install + launch on connected device (adb)          ║
# ║   test        gradle test (JVM unit tests)                        ║
# ║   instrument  gradle connectedAndroidTest (needs device)          ║
# ║   lint        gradle lint                                         ║
# ║   clean       gradle clean + rm -rf dist/                         ║
# ║   shell       enter Nix devShell (gradle + sdk + jdk)             ║
# ║   ship        build + side-load via adb (USB-connected device)    ║
# ║   oras-push   push APK as OCI artifact → ghcr (release.ghcr block)║
# ║   oras-pull   pull APK from ghcr → dist/  [tag=latest]            ║
# ║   phone-install pull + copy to Android shared storage Download     ║
# ║   waydroid-install build + install APK into running Waydroid       ║
# ║   emulator    boot arm64 AVD (full-fidelity test; then `ship`)     ║
# ║   gh-release  attach APK to GitHub Release (release.gh_release)   ║
# ║   materialize-fork <key>  clone upstream@pin → tracker + patches  ║
# ║   build-fork <key>        fork's own gradlew + constellation sign ║
# ║                                                                  ║
# ║ build/release above are UNCHANGED — they still build the in-tree  ║
# ║ WebView wrapper. materialize-fork/build-fork are a SEPARATE       ║
# ║ opt-in path (build.json::forks.vault) for the Bitwarden-fork      ║
# ║ rebuild — same fork machinery ac_cloud-mail uses (clone pinned    ║
# ║ tag into gitignored tracker + apply patches/, ported verbatim).   ║
# ║                                                                  ║
# ║ NEVER bypass this script for build operations.                    ║
# ╚══════════════════════════════════════════════════════════════════╝
set -euo pipefail

# Repo identity for GHCR package linkage. GHCR binds a package to whichever repo
# first pushed it, and a workflow's GITHUB_TOKEN only grants packages bound to
# its OWN repo — after the 2026-08 android split every push was denied
# write_package because the packages were still linked to cloud-infra-desktop. This is
# the annotation GHCR reads to (re)link a package, so the link follows whichever
# repo actually ships it. Never hardcoded: CI supplies GITHUB_REPOSITORY, local
# runs fall back to the origin remote.
# A brand-new GHCR package is created PRIVATE by GitHub regardless of the repo,
# so the first push of any new artifact 401s for every unauthenticated consumer
# (the constellation store included). image.source LINKS the package to the repo
# but does NOT make it inherit visibility, and there is no REST endpoint to flip
# it for a USER-owned package (PATCH /user/packages/... returns 404) - it is a
# one-time click in the package settings UI. So this cannot self-heal; it warns
# LOUDLY instead, because the failure mode otherwise is a silent 401 in the store.
_ghcr_publish() {
  # THE PACKAGE MUST MATCH THE REPO. A public repo whose APK is private is not
  # a warning, it is a broken release: the constellation store pulls
  # unauthenticated and gets 401, which reads to a user as "the app is gone".
  #
  # GitHub creates every new USER-owned package private regardless of the repo,
  # links it via image.source without inheriting anything, and exposes no REST
  # endpoint to flip it (PATCH /user/packages/... is 404 even with
  # write:packages). So this cannot self-heal. What it CAN do is refuse to
  # report success: the mismatch fails the build, with the one URL that fixes
  # it, instead of leaving a 401 to be discovered by whoever tries to install.
  local image="$1"
  command -v gh >/dev/null 2>&1 || return 0
  local repo_vis pkg_vis want
  # An artifact may be DELIBERATELY private in a public repo — a fork whose
  # distribution is not ours to make, something not ready to be seen. That is a
  # decision this check must respect, not override: release.ghcr.visibility
  # states it, and where it is stated it wins over the repo. Without this the
  # check would push every exception toward being published, which is a worse
  # failure than the 401 it exists to prevent.
  want="$(_release_var '.release.ghcr.visibility')"
  if [ -n "$want" ] && [ "$want" != "null" ]; then
    repo_vis="$want"
  else
    repo_vis="$(gh repo view "${GITHUB_REPOSITORY:-$(_ghcr_source | sed 's|.*github.com/||')}" \
                  --json visibility --jq .visibility 2>/dev/null | tr 'A-Z' 'a-z')"
  fi
  [ -z "$repo_vis" ] && return 0
  pkg_vis="$(gh api "/user/packages/container/${image}" --jq .visibility 2>/dev/null)" || return 0
  [ "$pkg_vis" = "$repo_vis" ] && return 0
  errlog "GHCR visibility does not follow the repo."
  errlog "  repo    ${GITHUB_REPOSITORY:-$(_ghcr_source)} is ${repo_vis}"
  errlog "  package ${image} is ${pkg_vis} -> unauthenticated pulls 401"
  errlog "  GitHub creates user-owned packages private and offers no API to change it."
  errlog "  Fix once: https://github.com/users/diegonmarcos/packages/container/${image}/settings"
  errlog "  The GH Release asset is unaffected - it IS the repo, so it already follows."
  return 1
}

_ghcr_source() {
  if [ -n "${GITHUB_REPOSITORY:-}" ]; then
    printf '%s/%s\n' "${GITHUB_SERVER_URL:-https://github.com}" "$GITHUB_REPOSITORY"
  else
    git remote get-url origin 2>/dev/null \
      | sed -e 's|^git@\([^:]*\):|https://\1/|' -e 's|\.git$||'
  fi
}


SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
DIST_DIR="$SCRIPT_DIR/dist"
CMD="${1:-help}"
APP_MAIN="com.diegonmarcos.cloudvault.MainActivity"

log()    { printf "[%s] %s\n" "$(date '+%H:%M:%S')" "$1"; }
errlog() {
  printf "\033[0;31m[%s] ERROR: %s\033[0m\n" "$(date '+%H:%M:%S')" "$1" >&2
  # ALSO a GitHub annotation. Reading a job's log needs admin rights on this
  # repository, so an agent without one sees only "Process completed with exit
  # code 1" and has to guess (#628 burned a CI cycle on exactly that). An
  # annotation reaches the run summary and the public check-run API.
  if [ -n "${GITHUB_ACTIONS:-}" ]; then printf '::error::%s\n' "$1" >&2; fi
  return 0
}

# Nix-wrapped invocation: every gradle call goes through `nix develop` so the
# JDK / AGP / Android SDK are reproducible per the flake. Set BYPASS_NIX=1 to
# use host tools (only for IDE / dev — never CI).
in_nix() {
  if [ "${BYPASS_NIX:-0}" = "1" ]; then
    "$@"
  else
    command -v nix >/dev/null 2>&1 || { errlog "nix not on PATH; install nix or set BYPASS_NIX=1"; exit 1; }
    nix develop "$SCRIPT_DIR" --command "$@"
  fi
}

# Heavy `.#emulator` devShell (emulator binary + arm64 system image).
in_nix_emulator() {
  if [ "${BYPASS_NIX:-0}" = "1" ]; then
    "$@"
  else
    command -v nix >/dev/null 2>&1 || { errlog "nix not on PATH; install nix or set BYPASS_NIX=1"; exit 1; }
    nix develop "$SCRIPT_DIR#emulator" --command "$@"
  fi
}

# Lightweight metadata commands (jq/git) prefer the host binary when present.
prefer_host() {
  if command -v "$1" >/dev/null 2>&1; then
    "$@"
  else
    in_nix "$@"
  fi
}

# ── signing-key resolver (build.json::signing → vault → env) ──────────
# Resolves the ONE shared Cloud-constellation key from vault and exports the
# ANDROID_KEYSTORE_* env that the gradle signingConfig reads, so local + CI
# sign identically. THERE IS NO FALLBACK: if the one shared key cannot be
# resolved the build FAILS LOUD (exit 1) — it never substitutes or generates
# another key. CI sets VAULT_DIR (vault checkout) + SOPS_AGE_KEY.
_resolve_signing() {
  local ks_rel sec_rel vault ks store_pw key_pw alias_
  # CI delivery (two-secret): if the workflow already populated a valid keystore
  # env from the ANDROID_KEYSTORE_B64 + creds GitHub secrets, trust it as-is —
  # still the ONE shared constellation key, just delivered via CI secret instead
  # of a vault checkout. Requires a real on-disk keystore + alias, so this is NOT
  # a fallback to a random/legacy key.
  # ONLY trust a pre-set keystore inside CI (GitHub Actions delivers the shared
  # key via the ANDROID_KEYSTORE_* secrets). LOCALLY we ignore any ambient env
  # and always resolve from the vault path below — so a stray ANDROID_KEYSTORE_*
  # pointing at a random keystore can never sign a local build.
  if [ -n "${GITHUB_ACTIONS:-}${CI:-}" ] \
     && [ -n "${ANDROID_KEYSTORE_FILE:-}" ] && [ -f "${ANDROID_KEYSTORE_FILE}" ] && [ -n "${ANDROID_KEY_ALIAS:-}" ]; then
    log "signing: using pre-set ANDROID_KEYSTORE_* (CI secret delivery)"
    return 0
  fi
  ks_rel="$(_release_var '.signing.vault_keystore')"
  sec_rel="$(_release_var '.signing.vault_secrets')"
  if [ -z "$ks_rel" ] || [ -z "$sec_rel" ]; then
    errlog "FATAL signing: .signing.vault_keystore/.vault_secrets are empty in build.json."
    errlog "  ALL constellation apps MUST sign with the ONE shared key:"
    errlog "    vault/Shared/Providers/D_TOOLS-DEVICES/d2-android/release.jks (OU=Cloud Constellation)"
    errlog "  Set both paths in build.json::signing. Refusing to build with any other key."
    exit 1
  fi
  vault="${VAULT_DIR:-$HOME/git/cloud-vault}"
  ks="$vault/$ks_rel"
  if [ ! -f "$ks" ]; then
    errlog "FATAL signing: the ONE shared constellation keystore is missing at $ks"
    errlog "  Check out the vault repo (set VAULT_DIR if elsewhere). NO random/legacy fallback key is allowed."
    exit 1
  fi
  command -v sops >/dev/null 2>&1 || { errlog "FATAL signing: sops not on PATH; cannot decrypt the shared key. Refusing to build."; exit 1; }
  store_pw="$(sops --config /dev/null -d --extract '["keystore_password"]' "$vault/$sec_rel" 2>/dev/null || true)"
  key_pw="$(sops --config /dev/null -d --extract '["key_password"]' "$vault/$sec_rel" 2>/dev/null || true)"
  alias_="$(sops --config /dev/null -d --extract '["key_alias"]' "$vault/$sec_rel" 2>/dev/null || true)"
  if [ -z "$store_pw" ] || [ -z "$alias_" ]; then
    errlog "FATAL signing: cannot decrypt $sec_rel (need SOPS_AGE_KEY / SOPS_AGE_KEY_FILE)."
    errlog "  The ONE shared constellation key must be used — refusing to fall back to any other key."
    exit 1
  fi
  export ANDROID_KEYSTORE_FILE="$ks"
  export ANDROID_KEYSTORE_PASSWORD="$store_pw"
  export ANDROID_KEY_PASSWORD="$key_pw"
  export ANDROID_KEY_ALIAS="$alias_"
  log "signing: ONE shared constellation key (alias $alias_) from vault/$ks_rel"
}

# ── signature enforcement gate — the ONE guarantee ───────────────────────
# Unconditionally normalize EVERY emitted APK to the ONE shared constellation
# key: zipalign + apksigner sign with the vault key (_resolve_signing has NO
# fallback — it is the shared key or the build dies), then apksigner verify to
# prove the result is a valid signature. Whatever gradle/upstream produced
# (debug key, vendor key, fork keystore, unsigned) is overwritten — it is
# impossible to ship anything but the shared key.
_enforce_signature() {
  local apk="$1" bt zipalign apksigner
  [ -f "$apk" ] || { errlog "sign-enforce: missing APK $apk"; exit 1; }
  _resolve_signing
  bt="$(ls -d "${ANDROID_HOME:-/nonexistent}"/build-tools/* 2>/dev/null | sort -V | tail -1)"
  zipalign="$bt/zipalign"; apksigner="$bt/apksigner"
  [ -x "$apksigner" ] || { errlog "sign-enforce: apksigner missing (bt=$bt)"; exit 1; }
  "$zipalign" -f -p 4 "$apk" "${apk}.aln" 2>/dev/null && mv -f "${apk}.aln" "$apk" || rm -f "${apk}.aln"
  "$apksigner" sign --ks "$ANDROID_KEYSTORE_FILE" --ks-pass "pass:$ANDROID_KEYSTORE_PASSWORD" \
    --ks-key-alias "$ANDROID_KEY_ALIAS" --key-pass "pass:${ANDROID_KEY_PASSWORD:-$ANDROID_KEYSTORE_PASSWORD}" \
    "$apk" || { errlog "sign-enforce: re-sign with shared key failed for $apk"; exit 1; }
  rm -f "${apk}.idsig"
  "$apksigner" verify "$apk" >/dev/null 2>&1 \
    || { errlog "sign-enforce: FATAL $(basename "$apk") not validly signed after shared-key re-sign - refusing"; exit 1; }
  log "sign-enforce: OK $(basename "$apk") signed by the ONE shared constellation key"
}

# ── fork-scoped JSON read (build.json::forks.<key>) ─────────────────────
# ALWAYS use this rather than interpolating the fork key into a jq path via
# _release_var — a fork key containing a hyphen is parsed by jq as
# subtraction when interpolated into a path. Passing the key as DATA
# (--arg) and indexing with brackets makes any key safe and closes a
# shell->jq injection path. Ported verbatim from ac_cloud-mail's engine
# (cloud-mail-engine.sh::_fork_json) — same semantics, same signature.
#   _fork_json "$key" '.build.gradle_task'
#   _fork_json "$key" ''                    # the whole fork object
_fork_json() {
  local k="$1" sub="${2:-}"
  prefer_host jq -r --arg k "$k" ".forks[\$k]${sub} // empty" "$SCRIPT_DIR/build.json"
}

# Guard against shipping an APK with the wrong package identity. Ported
# verbatim from ac_cloud-mail's engine.
# $1=key, $2=apk path, $3=expected package id (defaults to .forks.<key>.app_id).
# The package ids an APK actually declares.
#
# WHY THIS IS NOT ONE LINE OF `strings` (#628).  It used to be, inside
# _assert_apk_identity:
#
#     unzip -p "$apk" AndroidManifest.xml | LC_ALL=C strings -e l
#
# and it refused #628's rootfs library APKs, whose applicationId was exactly
# right, printing an EMPTY list of "package-shaped strings found" as its
# evidence. The cause is not the encoding. In a binary-XML string pool each
# string is stored with a 16-bit LENGTH PREFIX immediately before its characters,
# and `strings` cannot know that: when the length byte happens to be PRINTABLE it
# is glued onto the front of the string it precedes. Measured on the published
# APK:
#
#     (com.diegonmarcos.cloudlib.rootfsnixdroid     <- 40 chars, 0x28 == '('
#     &com.diegonmarcos.cloudlib.rootfstermux       <- 38 chars, 0x26 == '&'
#
# `grep -Fqx` is a whole-line match, so neither matched, and the anchored
# package-shaped filter rejected both - hence the empty evidence list.
#
# So the rule the old reader really had was: it worked only while every
# applicationId it was pointed at was SHORTER THAN 32 CHARACTERS, where the
# length prefix is a control byte and `strings` starts a fresh string at the
# package name. cld.termux (10), com.diegonmarcos.superapp (25) and
# com.diegonmarcos.cloudlib.cal (29) all cleared that bar; the two rootfs
# libraries (38, 40) did not. The rule is that an applicationId of 32..126
# characters could never be read, because that length IS the printable prefix
# byte. com.diegonmarcos.cloudlib.shizukuadbdebugtools (46) would fail the same
# way, but it is LATENT and not live: lib-apks builds it and never calls this
# assert. See 1_cicd/src/scripts/test/test-apk-identity-reader.sh for the record.
#
# THE FIX IS TO STOP GUESSING AT BYTES.  aapt/aapt2 parse the chunk, so no length
# prefix, pool encoding or string length can confuse them; cloud-code-engine.sh
# has read the package that way all along. `strings` survives only as a fallback
# for a machine with no SDK, and there it extracts package-shaped SUBSTRINGS
# rather than whole lines, which is what discards a glued prefix.
_apk_declared_packages() {
  local apk="$1" out="" bt tool manifest
  bt="$(ls -d "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/nonexistent}}"/build-tools/* 2>/dev/null | sort -V | tail -1)"
  for tool in "$bt/aapt2" "$bt/aapt" aapt2 aapt; do
    command -v "$tool" >/dev/null 2>&1 || [ -x "$tool" ] || continue
    case "$tool" in
      *aapt2) out="$("$tool" dump packagename "$apk" 2>/dev/null || true)" ;;
      *)      out="$("$tool" dump badging "$apk" 2>/dev/null \
                     | sed -n "s/^package: name='\([^']*\)'.*/\1/p" || true)" ;;
    esac
    if [ -n "$out" ]; then printf '%s\n' "$out"; return 0; fi
  done
  # No SDK (a local checkout). Best effort, and explicitly weaker than the above.
  #
  # `grep -oE` with NO anchors is the whole point: it takes the package-shaped run
  # out of the middle of whatever `strings` produced, so a printable length prefix
  # is dropped instead of being matched against. The pattern is GREEDY, so
  # `com.foo.bar.baz` is emitted whole and can never be mistaken for a shorter
  # `com.foo.bar` that is not in the APK.
  #
  # Both encodings, because which one a pool uses is aapt2's choice: -e l is
  # UTF-16LE, -e S single-byte/UTF-8.
  #
  # RESIDUAL, stated because it is real: if an applicationId is 97-122 characters
  # long its length prefix is itself a lowercase letter, and the run then starts at
  # the prefix. The second `print` covers exactly that by also emitting the token
  # with its first character removed. Nothing here is authoritative - install the
  # SDK and the exact reader above answers instead.
  manifest="$(mktemp)"
  if unzip -p "$apk" AndroidManifest.xml > "$manifest" 2>/dev/null && [ -s "$manifest" ]; then
    { LC_ALL=C strings -e l "$manifest"; LC_ALL=C strings -e S "$manifest"; } 2>/dev/null \
      | grep -oE '[a-z][a-z0-9_]*(\.[a-z0-9_]+)+' \
      | awk '{ print; if (length($0) > 1) { s = $0; sub(/^./, "", s); print s } }' \
      | sort -u || true
  fi
  rm -f "$manifest"
  return 0
}

_assert_apk_identity() {
  local key="$1" apk="$2" expected_id="${3:-}"
  if [ -z "$expected_id" ]; then
    expected_id="$(_fork_json "$key" ".app_id")"
  fi
  [ -n "$expected_id" ] && [ "$expected_id" != "null" ] \
    || { errlog "identity-assert[$key]: expected package id not provided and .forks.${key}.app_id missing"; exit 1; }
  local pkgs; pkgs="$(_apk_declared_packages "$apk")"
  # `|| true` on the whole pipeline, and it is load-bearing: these engines run
  # under `set -euo pipefail`, so a grep that matches NOTHING exits 1 and takes
  # the shell down right here — before the error message below can be printed.
  # The result is an exit status with no explanation, which is the exact
  # blindness #628 was written to remove, reintroduced by its own fix.
  local shaped; shaped="$(printf '%s\n' "$pkgs" \
    | grep -E '^[a-z][a-z0-9_]*(\.[a-z0-9_]+)+$' | sort -u || true)"
  # UNREADABLE IS ITS OWN FAILURE, and saying so is the whole #628 fix. Still
  # fail-closed — nothing is published — but it must never again be reported as
  # "the package is wrong", because that verdict sent a whole afternoon after a
  # correct applicationId while the real defect was the reader.
  if [ -z "$shaped" ]; then
    errlog "identity-assert[$key]: could not read ANY package id out of $apk — refusing to publish"
    errlog "  This is NOT 'the package is wrong', it is 'the manifest could not be read'."
    errlog "  Install the Android SDK build-tools (aapt2) on this runner, or check the APK is intact."
    exit 1
  fi
  if ! printf '%s\n' "$pkgs" | grep -Fqx "$expected_id"; then
    errlog "identity-assert[$key]: APK package != $expected_id — refusing to publish"
    errlog "  Package ids read from the APK: $(printf '%s\n' "$shaped" | head -5 | tr '\n' ' ')"
    exit 1
  fi
  log "identity-assert[$key]: OK — package $expected_id confirmed in manifest"
}

# Resign an APK (in-place-safe: in != out) with the ONE shared constellation
# key — zipalign + apksigner. Ported verbatim from ac_cloud-mail's engine.
_resign_apk() {
  local in="$1" out="$2" bt zipalign apksigner ks
  _resolve_signing
  bt="$(ls -d "${ANDROID_HOME:-/nonexistent}"/build-tools/* 2>/dev/null | sort -V | tail -1)"
  zipalign="$bt/zipalign"; apksigner="$bt/apksigner"; ks="$ANDROID_KEYSTORE_FILE"
  if [ ! -x "$zipalign" ] || [ ! -x "$apksigner" ] || [ ! -f "$ks" ]; then
    errlog "resign: zipalign/apksigner/keystore missing (bt=$bt ks=$ks)"; return 1
  fi
  "$zipalign" -f 4 "$in" "${in}.aligned" || { rm -f "${in}.aligned"; return 1; }
  "$apksigner" sign --ks "$ks" --ks-pass "pass:$ANDROID_KEYSTORE_PASSWORD" \
    --ks-key-alias "$ANDROID_KEY_ALIAS" --key-pass "pass:${ANDROID_KEY_PASSWORD:-$ANDROID_KEYSTORE_PASSWORD}" \
    --out "$out" "${in}.aligned" || { rm -f "${in}.aligned"; return 1; }
  rm -f "${in}.aligned" "${out}.idsig"
  return 0
}

# Fetch a pinned upstream release APK: curl + sha256 verify (+ optional
# constellation re-sign). Ported verbatim from ac_cloud-mail's engine. Not
# exercised by the vault fork today (it builds from source), kept for parity
# so a future upstream-APK fork under this build.sh works unmodified.
_fetch_upstream_apk() {
  local key="$1" url="$2" sha="$3" resign="$4" out="$5"
  local tmp="${out}.dl"
  curl -sfL --retry 3 -o "$tmp" "$url" || { errlog "upstream[$key]: download failed"; rm -f "$tmp"; return 1; }
  local got; got="$(sha256sum "$tmp" | cut -d' ' -f1)"
  if [ "$got" != "$sha" ]; then
    errlog "upstream[$key]: sha256 mismatch (got $got, pinned $sha)"; rm -f "$tmp"; return 1
  fi
  if [ "$resign" = "true" ]; then
    _resign_apk "$tmp" "$out" || { rm -f "$tmp"; return 1; }
    rm -f "$tmp"
  else
    mv "$tmp" "$out"
  fi
  return 0
}

# ── materialize-fork <key> ─────────────────────────────────────────────
# Declaratively reconstruct a fork: clone the upstream at the pinned tag into
# its (gitignored) tracker dir, then apply the committed patch series. Same
# input → same working tree. NEVER produces a long-lived divergent clone.
# Ported verbatim (same semantics) from ac_cloud-mail's
# cloud-mail-engine.sh::step_materialize_fork.
step_materialize_fork() {
  local key="${2:-}"
  [ -n "$key" ] || { errlog "usage: build.sh materialize-fork <vault>"; exit 1; }

  local repo tracker tag blocked mtask
  repo="$(_fork_json "$key" ".upstream_repo")"
  tracker="$(_fork_json "$key" ".tracker_dir")"
  tag="$(_fork_json "$key" ".pinned_tag")"
  blocked="$(_fork_json "$key" ".blocked_on")"
  [ -n "$repo" ] && [ -n "$tracker" ] || { errlog "unknown fork '$key' in build.json::forks"; exit 1; }

  # Upstream-APK forks (no gradle_task AND no build.command) build from the
  # pinned release APK, not source — nothing to clone/patch.
  mtask="$(_fork_json "$key" ".build.gradle_task")"
  local mcmd; mcmd="$(_fork_json "$key" ".build.command")"
  if { [ -z "$mtask" ] || [ "$mtask" = "null" ]; } && { [ -z "$mcmd" ] || [ "$mcmd" = "null" ]; }; then
    log "materialize-fork[$key]: upstream-APK fork (no gradle build) — no source to materialize; build-fork resigns the pinned upstream APK."
    return 0
  fi

  if [ -n "$blocked" ] && [ "$blocked" != "null" ]; then
    errlog "fork '$key' is BLOCKED on: $blocked — resolve the blocker before materializing."
    exit 1
  fi
  if [ -z "$tag" ]; then
    errlog "fork '$key' has no pinned_tag in build.json::forks.${key}.pinned_tag."
    errlog "  Pin an upstream release tag (see $repo releases) before materializing."
    exit 1
  fi

  local dest="$SCRIPT_DIR/../$tracker"
  # Per-app model: patches always live beside the build.sh entrypoint
  # (ac_cloud-vault/patches/). SCRIPT_DIR resolves to the invocation dir.
  local patch_dir="$SCRIPT_DIR/patches"

  # Vendored-in-repo fork: tracker_dir points at a committed, already-patched
  # plain source tree (no .git inside it) instead of a gitignored external
  # clone. No network clone, no git am — build-fork reads straight from here.
  # patches/ stays as historical record only; bump pinned_tag and delete $dest
  # to force the clone+patch path below and re-vendor a newer upstream tag.
  #
  # Without this the clone below fails with "destination path already exists
  # and is not an empty directory" — and worse, the reset --hard / clean -fdx
  # that follows would run `git -C` inside a directory belonging to the OUTER
  # repo, resetting the whole checkout to an upstream tag.
  if [ -d "$dest" ] && [ ! -d "$dest/.git" ]; then
    log "materialize-fork[$key]: using vendored in-repo source at $tracker (no clone, no git am)"
    return 0
  fi

  if [ ! -d "$dest/.git" ]; then
    log "materialize-fork[$key]: cloning $repo → $tracker (tag $tag)"
    # tracker_dir may be nested (ac_upstreams-sources/<name>); the parent is
    # gitignored workspace and won't exist on a fresh CI checkout.
    mkdir -p "$(dirname "$dest")"
    prefer_host git clone --filter=blob:none "$repo" "$dest"
  fi
  log "materialize-fork[$key]: reset to pinned tag $tag"
  prefer_host git -C "$dest" fetch --tags origin
  prefer_host git -C "$dest" reset --hard "$tag"
  prefer_host git -C "$dest" clean -fdx

  # Apply the committed patch series in lexical order. Empty series = a pure
  # upstream checkout (valid during early scaffolding).
  shopt -s nullglob
  local patches=("$patch_dir"/*.patch)
  shopt -u nullglob
  if [ "${#patches[@]}" -eq 0 ]; then
    log "materialize-fork[$key]: no patches yet — left at clean upstream $tag"
  else
    log "materialize-fork[$key]: applying ${#patches[@]} patch(es)"
    local p
    for p in "${patches[@]}"; do
      log "  git am $(basename "$p")"
      # Explicit ident: CI runners have no git identity; the applied commits
      # are reproducible-engine output, not authored work.
      prefer_host git -C "$dest" \
        -c user.name="cloud-comms-engine" \
        -c user.email="engine@diegonmarcos.com" \
        am "$p"
    done
  fi
  log "materialize-fork[$key]: ✓ $tracker ready (build with: ./build.sh build-fork $key)"
}

# ── build-fork <key> ───────────────────────────────────────────────────
# Build a materialized fork's APK with the fork's OWN gradle wrapper (each
# upstream pins its own Gradle/AGP — never our devShell gradle). Everything
# is data-driven from build.json::forks.<key>.build. Ported verbatim (same
# semantics) from ac_cloud-mail's cloud-mail-engine.sh::step_build_fork.
step_build_fork() {
  local key="${2:-}"
  [ -n "$key" ] || { errlog "usage: build.sh build-fork <vault>"; exit 1; }
  local tracker dest task apk_glob signing
  tracker="$(_fork_json "$key" ".tracker_dir")"
  task="$(_fork_json "$key" ".build.gradle_task_by_abi[\"${COMMS_BUNDLE_ABI:-arm64-v8a}\"]")"
  [ -n "$task" ] || task="$(_fork_json "$key" ".build.gradle_task")"
  apk_glob="$(_fork_json "$key" ".build.apk_glob")"
  signing="$(_fork_json "$key" ".build.signing")"
  dest="$SCRIPT_DIR/../$tracker"

  # ── Upstream-APK fork (no gradle_task AND no build.command): ships the
  #    pinned upstream release APK re-signed with the ONE shared
  #    constellation key. Needs no materialized source.
  local bcmd_gate; bcmd_gate="$(_fork_json "$key" ".build.command")"
  if { [ -z "$task" ] || [ "$task" = "null" ]; } && { [ -z "$bcmd_gate" ] || [ "$bcmd_gate" = "null" ]; }; then
    local up_url up_sha up_resign bundle_abi v_url v_sha
    up_url="$(_fork_json "$key" ".upstream_apk.url")"
    up_sha="$(_fork_json "$key" ".upstream_apk.sha256")"
    up_resign="$(_fork_json "$key" ".upstream_apk.resign")"
    bundle_abi="${COMMS_BUNDLE_ABI:-arm64-v8a}"
    v_url="$(_fork_json "$key" ".upstream_apk.abi_variants[\"$bundle_abi\"].url")"
    v_sha="$(_fork_json "$key" ".upstream_apk.abi_variants[\"$bundle_abi\"].sha256")"
    if [ -n "$v_url" ] && [ "$v_url" != "null" ]; then up_url="$v_url"; up_sha="$v_sha"; fi
    [ -n "$up_url" ] && [ "$up_url" != "null" ] \
      || { errlog "fork '$key' has neither build.gradle_task nor upstream_apk.url"; exit 1; }
    mkdir -p "$DIST_DIR"
    _fetch_upstream_apk "$key" "$up_url" "$up_sha" "$up_resign" "$DIST_DIR/cloud-vault-${key}.apk" \
      || { errlog "build-fork[$key]: upstream APK fetch/resign failed"; exit 1; }
    _enforce_signature "$DIST_DIR/cloud-vault-${key}.apk"
    local up_pkg; up_pkg="$(_fork_json "$key" ".upstream_apk.package")"
    if [ -z "$up_pkg" ] || [ "$up_pkg" = "null" ]; then up_pkg=""; fi
    _assert_apk_identity "$key" "$DIST_DIR/cloud-vault-${key}.apk" "$up_pkg"
    log "build-fork[$key]: upstream-APK fork ($bundle_abi) → $DIST_DIR/cloud-vault-${key}.apk ($(wc -c <"$DIST_DIR/cloud-vault-${key}.apk") B)"
    return 0
  fi

  [ -d "$dest" ] || { errlog "fork '$key' not materialized — run: ./build.sh materialize-fork $key"; exit 1; }

  if [ "$signing" = "keystore_properties" ]; then
    _resolve_signing
    printf 'storeFile=%s\nstorePassword=%s\nkeyAlias=%s\nkeyPassword=%s\n' \
      "$ANDROID_KEYSTORE_FILE" "$ANDROID_KEYSTORE_PASSWORD" \
      "$ANDROID_KEY_ALIAS" "${ANDROID_KEY_PASSWORD:-$ANDROID_KEYSTORE_PASSWORD}" \
      > "$dest/keystore.properties"
    log "build-fork[$key]: keystore.properties → ONE shared constellation key"
  fi

  if [ "$signing" = "vault_jks_env" ]; then
    _resolve_signing
    local ks_dest; ks_dest="$(_fork_json "$key" ".build.keystore_dest")"
    [ -n "$ks_dest" ] || { errlog "build-fork[$key]: signing=vault_jks_env requires .build.keystore_dest in build.json"; exit 1; }
    mkdir -p "$(dirname "$dest/$ks_dest")"
    cp -f "$ANDROID_KEYSTORE_FILE" "$dest/$ks_dest"
    log "build-fork[$key]: shared constellation keystore → $ks_dest"
    local sv_name sv_token
    while IFS=$'\t' read -r sv_name sv_token; do
      [ -n "$sv_name" ] || continue
      case "$sv_token" in
        store_password) export "$sv_name=$ANDROID_KEYSTORE_PASSWORD" ;;
        key_password)   export "$sv_name=${ANDROID_KEY_PASSWORD:-$ANDROID_KEYSTORE_PASSWORD}" ;;
        key_alias)      export "$sv_name=$ANDROID_KEY_ALIAS" ;;
        keystore_path)  export "$sv_name=$dest/$ks_dest" ;;
        *) errlog "build-fork[$key]: unknown signing_env token '$sv_token' for \$$sv_name (want store_password|key_password|key_alias|keystore_path)"; exit 1 ;;
      esac
      log "build-fork[$key]: exported \$$sv_name ($sv_token)"
    done < <(prefer_host jq -r --arg k "$key" '.forks[$k].build.signing_env // {} | to_entries[] | select(.key | startswith("_") | not) | "\(.key)\t\(.value)"' "$SCRIPT_DIR/build.json")
  fi

  # Data-driven PRE-BUILD steps (build.json::forks.<key>.build.prepare[]).
  while IFS= read -r pcmd; do
    [ -n "$pcmd" ] || continue
    log "build-fork[$key]: prepare → $pcmd"
    ( cd "$dest" && in_nix bash -lc "$pcmd" ) || { errlog "build-fork[$key]: prepare failed: $pcmd"; exit 1; }
  done < <(prefer_host jq -r --arg k "$key" '.forks[$k].build.prepare // [] | .[]' "$SCRIPT_DIR/build.json")

  # Data-driven gradle -P properties from build.json::forks.<key>.build.gradle_props.
  local -a gprops=()
  while IFS=$'\t' read -r gp_key gp_val; do
    [ -n "$gp_key" ] || continue
    if [[ "$gp_val" == '$ENV:'* ]]; then
      local env_var="${gp_val#'$ENV:'}"
      gp_val="${!env_var:-dev}"
    fi
    gprops+=("-P${gp_key}=${gp_val}")
  done < <(prefer_host jq -r --arg k "$key" '.forks[$k].build.gradle_props // {} | to_entries[] | select(.key | startswith("_") | not) | "\(.key)\t\(.value)"' "$SCRIPT_DIR/build.json")

  # Build command is data-driven: build.command overrides the default
  # gradlew invocation.
  local bcmd; bcmd="$(_fork_json "$key" ".build.command")"
  if [ -n "$bcmd" ] && [ "$bcmd" != "null" ]; then
    log "build-fork[$key]: $tracker → $bcmd (upstream build wrapper)"
    ( cd "$dest" && in_nix bash -lc "$bcmd" )
  else
    log "build-fork[$key]: $tracker ./gradlew $task ${gprops[*]:-(no -P props)} (upstream-pinned toolchain)"
    ( cd "$dest" && chmod +x gradlew && in_nix ./gradlew --no-daemon "$task" "${gprops[@]}" )
  fi

  mkdir -p "$DIST_DIR"
  shopt -s nullglob globstar
  local apks=("$dest"/$apk_glob)
  shopt -u nullglob globstar
  [ "${#apks[@]}" -ge 1 ] || { errlog "build-fork[$key]: no APK matched $apk_glob"; exit 1; }
  cp "${apks[0]}" "$DIST_DIR/cloud-vault-${key}.apk"
  if [ "$(_fork_json "$key" ".build.resign_unsigned")" = "true" ]; then
    log "build-fork[$key]: resign unsigned build with constellation key"
    _resign_apk "$DIST_DIR/cloud-vault-${key}.apk" "$DIST_DIR/cloud-vault-${key}.apk.signed" \
      && mv "$DIST_DIR/cloud-vault-${key}.apk.signed" "$DIST_DIR/cloud-vault-${key}.apk" \
      || { errlog "build-fork[$key]: resign failed"; exit 1; }
  fi
  _enforce_signature "$DIST_DIR/cloud-vault-${key}.apk"
  _assert_apk_identity "$key" "$DIST_DIR/cloud-vault-${key}.apk"
  log "→ $DIST_DIR/cloud-vault-${key}.apk ($(wc -c <"$DIST_DIR/cloud-vault-${key}.apk") B)"
}

step_build() {
  log "Build: $(_release_var '.name') (debug APK)"
  _resolve_signing
  _export_variant_abis
  in_nix gradle :app:assembleDebug
  mkdir -p "$DIST_DIR"
  local out="$DIST_DIR/$(_variant_artifact)"
  cp "$SCRIPT_DIR/app/build/outputs/apk/debug/app-debug.apk" "$out"
  _enforce_signature "$out"
  log "→ $out"
}

step_release() {
  log "Build: $(_release_var '.name') (release APK)"
  _resolve_signing
  in_nix gradle :app:assembleRelease
  mkdir -p "$DIST_DIR"
  local out="$DIST_DIR/$(_release_var '.release.artifact.release')"
  cp "$SCRIPT_DIR/app/build/outputs/apk/release/app-release.apk" "$out" 2>/dev/null \
    || cp "$SCRIPT_DIR/app/build/outputs/apk/release/app-release-unsigned.apk" "${out%.apk}-unsigned.apk"
  if [ -f "$out" ]; then _enforce_signature "$out"; else _enforce_signature "${out%.apk}-unsigned.apk"; fi
  log "→ $DIST_DIR/"
}

step_dev() {
  log "Dev: launching on connected device (adb)"
  command -v adb >/dev/null || in_nix adb devices
  in_nix gradle :app:installDebug
  in_nix adb shell am start -n "$(_release_var '.android.application_id')/$APP_MAIN"
}

step_test()       { log "Test: JVM unit tests"; in_nix gradle test; }
step_instrument() { log "Test: instrumented (needs device)"; in_nix gradle connectedAndroidTest; }
step_lint()       { log "Lint"; in_nix gradle lint; }
step_clean()      { log "Clean"; in_nix gradle clean; rm -rf "$DIST_DIR"; }
step_shell()      { log "Entering Nix devShell"; exec nix develop "$SCRIPT_DIR"; }

step_ship() {
  step_build
  log "Ship: side-loading via adb"
  in_nix adb install -r "$DIST_DIR/$(_variant_artifact)"
}

step_waydroid_install() {
  # Build + install the APK into a running Waydroid session on THIS host.
  step_build
  local apk app_id
  apk="$DIST_DIR/$(_variant_artifact)"
  app_id="$(_release_var '.android.application_id')"

  command -v waydroid >/dev/null 2>&1 || {
    errlog "waydroid not on PATH — enable it in the NixOS host flake"; exit 1; }
  if ! waydroid status 2>/dev/null | grep -q "Session.*RUNNING"; then
    errlog "no running Waydroid session — start one first: waydroid-launch"; exit 1
  fi
  [ -f "$apk" ] || { errlog "APK not found: $apk (step_build failed?)"; exit 1; }

  log "Waydroid: installing $apk"
  waydroid app install "$apk"
  log "✓ installed → launch with: waydroid app launch $app_id"
}

step_emulator() {
  # Boot an arm64 AVD for full-fidelity testing. Data-driven from
  # build.json::emulator. Once up it registers as an adb device, so
  # `./build.sh ship` installs straight into it.
  local avd img device
  avd="$(_release_var '.emulator.avd_name')"
  img="$(_release_var '.emulator.system_image')"
  device="$(_release_var '.emulator.device')"
  [ -n "$avd" ] || { errlog "build.json .emulator.avd_name missing"; exit 1; }
  [ -n "$img" ] || { errlog "build.json .emulator.system_image missing"; exit 1; }

  if ! in_nix_emulator avdmanager list avd 2>/dev/null | grep -q "Name: $avd"; then
    log "Creating AVD '$avd' ($img${device:+, device=$device})"
    if [ -n "$device" ]; then
      printf 'no\n' | in_nix_emulator avdmanager create avd -n "$avd" -k "$img" --device "$device" --force
    else
      printf 'no\n' | in_nix_emulator avdmanager create avd -n "$avd" -k "$img" --force
    fi
  fi

  local boot_args=()
  mapfile -t boot_args < <(prefer_host jq -r '.emulator.boot_args[]? // empty' "$SCRIPT_DIR/build.json")

  log "Booting emulator '$avd' (arm64 — software-emulated; first boot is slow)"
  log "  → in another shell: ./build.sh ship   (build + adb install into it)"
  in_nix_emulator emulator -avd "$avd" "${boot_args[@]}" "$@"
}

# ── data-driven release helpers ────────────────────────────────────────
_release_var() {
  prefer_host jq -r "$1 // empty" "$SCRIPT_DIR/build.json"
}

# ── ABI variant helpers ────────────────────────────────────────────────
# CLOUDVAULT_VARIANT (env) selects a release.variants[] entry. Unset = arm64
# default → every helper falls back to the legacy single-variant keys.
_variant_field() {
  local v="${CLOUDVAULT_VARIANT:-}"
  [ -z "$v" ] && return 0
  prefer_host jq -r --arg v "$v" \
    '(.release.variants[]? | select(.id==$v) | '"$1"') // empty' "$SCRIPT_DIR/build.json"
}

_variant_artifact() {
  local n; n="$(_variant_field '.artifact_debug')"
  [ -n "$n" ] && { echo "$n"; return; }
  _release_var '.release.artifact.debug'
}

_variant_gh_asset() {
  local n; n="$(_variant_field '.gh_asset')"
  [ -n "$n" ] && { echo "$n"; return; }
  _resolve_template "$(_release_var '.release.gh_release.asset_name')"
}

_variant_tag_suffix() { _variant_field '.ghcr_tag_suffix'; }

# Export CLOUDVAULT_ABIS (CSV) for gradle from the active variant. No-op when
# unset → gradle reads build.json::android.abi_filters.
_export_variant_abis() {
  local csv; csv="$(_variant_field '.abis | join(",")')"
  if [ -n "$csv" ]; then
    export CLOUDVAULT_ABIS="$csv"
    log "Variant ${CLOUDVAULT_VARIANT:-}: ABIs=$csv"
  fi
  return 0
}

_resolve_template() {
  local tmpl="$1"
  local sha="${GITHUB_SHA:-$(prefer_host git -C "$SCRIPT_DIR" rev-parse --short=8 HEAD 2>/dev/null || echo unknown)}"
  local ver="$(_release_var '.android.version_name')"
  echo "${tmpl//\{sha\}/${sha:0:8}}" | sed "s|{version_name}|$ver|g"
}

# Anonymous-pull probe + auto-delete gate. Call after EVERY successful GHCR
# push, in the SAME run. The GH Release is the only REQUIRED distribution
# channel for the store — it is public by construction, since a repo's
# release assets follow the repo's own visibility. GHCR is an OPTIONAL
# MIRROR the store's updater falls back off of on a clean 404. GitHub
# creates every brand-new user-owned package PRIVATE regardless of the
# repo, and there is no API to flip that after the fact — so a private
# mirror cannot self-heal. Worse than missing: it looks present (an
# authenticated HEAD succeeds) but 401s anonymously, so the store waits on
# it instead of falling through to the release. Delete it in the same run
# rather than leave that trap for the next check to discover. NEVER fails
# the build for this — the release already succeeded, and that is what
# actually matters; a failed delete only warns.
_ghcr_gate_public() {
  local namespace="$1" image="$2" tag="$3" registry="${4:-ghcr.io}"
  local scope="repository:${namespace}/${image}:pull"
  local token status
  # curl in CI/dev environments here can silently inject an ambient
  # Authorization header — strip it explicitly so this probe is truly
  # anonymous, not accidentally authenticated.
  local reply
  reply="$(curl -H "Authorization:" -sS --max-time 30 \
    "https://${registry}/token?scope=${scope}&service=${registry}" 2>/dev/null || true)"
  # #1477 a token endpoint that answers something that is not JSON (an error page while the registry
  # is refusing streams) decides nothing: under `set -e -o pipefail` the parse error used to fail the
  # publish AFTER both tags were pushed. Undecided keeps the mirror and says so; it never deletes.
  if ! token="$(printf '%s' "$reply" | jq -r '.token // empty' 2>/dev/null)"; then
    errlog "GHCR mirror ${namespace}/${image}:${tag}: the anonymous token endpoint answered no JSON (${reply:0:60}) - visibility not checked this run, the mirror is kept."
    return 0
  fi
  if [ -n "$token" ]; then
    status="$(curl -H "Authorization: Bearer $token" -sS --max-time 30 \
      -H "Accept: application/vnd.oci.image.manifest.v1+json,application/vnd.oci.image.index.v1+json,application/vnd.docker.distribution.manifest.v2+json" \
      -o /dev/null -w '%{http_code}' \
      "https://${registry}/v2/${namespace}/${image}/manifests/${tag}" 2>/dev/null)"
  fi
  [ -n "$token" ] && [ "$status" = "200" ] && return 0
  errlog "GHCR mirror ${namespace}/${image}:${tag} is NOT anonymously pullable (token=${token:+present}${token:-absent}, manifest=${status:-none}) — deleting it now."
  errlog "  The GH Release is the REQUIRED channel and is public by construction; a private GHCR package looks present-but-unreachable and blinds the store's updater instead of a clean 404 fallthrough."
  errlog "  A private mirror must not outlive the run that created it."
  command -v gh >/dev/null 2>&1 || { errlog "  gh CLI not found — cannot auto-delete; fix visibility manually at https://github.com/users/diegonmarcos/packages/container/${image}/settings"; return 0; }
  if gh api -X DELETE "/user/packages/container/${image}" >/dev/null 2>&1; then
    errlog "  deleted /user/packages/container/${image} — store will now see a clean 404 and fall through to the release."
  else
    errlog "  auto-delete FAILED for ${image} — package may still be private. Not failing the build: the release already succeeded and is what matters. Fix manually: https://github.com/users/diegonmarcos/packages/container/${image}/settings"
  fi
  return 0
}

step_oras_push() {
  local enabled registry namespace image media_type artifact
  enabled="$(_release_var '.release.ghcr.enabled')"
  [ "$enabled" = "true" ] || { log "oras-push: release.ghcr.enabled=false — skip"; return 0; }

  registry="$(_release_var '.release.ghcr.registry')"
  namespace="$(_release_var '.release.ghcr.namespace')"
  image="$(_release_var '.release.ghcr.image')"
  media_type="$(_release_var '.release.ghcr.media_type')"

  if   [ -f "$DIST_DIR/$(_variant_artifact)" ]; then
    artifact="$DIST_DIR/$(_variant_artifact)"
  elif [ -f "$DIST_DIR/$(_release_var '.release.artifact.release')" ]; then
    artifact="$DIST_DIR/$(_release_var '.release.artifact.release')"
  elif [ -f "$DIST_DIR/$(_release_var '.release.artifact.debug')" ]; then
    artifact="$DIST_DIR/$(_release_var '.release.artifact.debug')"
  else
    errlog "oras-push: no APK found in $DIST_DIR — run build/release first"; exit 1
  fi

  # #2104 the built APK's merged manifest against its Perms page (fails the publish on a mismatch)
  sh "$(dirname "${BASH_SOURCE[0]}")/../1_cicd/src/scripts/cloud-android-apk-perms-check.sh" "$artifact" || exit 1
  local artifact_dir artifact_name
  artifact_dir="$(dirname "$artifact")"
  artifact_name="$(basename "$artifact")"

  # Code-identity stamp on the manifest: the short git sha (matches the app's
  # BuildConfig.GIT_SHORT_SHA). The in-app updater compares this to its own sha
  # and SKIPS the download when they match — so a non-reproducible rebuild of
  # identical code never prompts a spurious update.
  local rev
  rev="${GITHUB_SHA:-$(prefer_host git -C "$SCRIPT_DIR" rev-parse HEAD 2>/dev/null || echo unknown)}"
  rev="${rev:0:8}"

  # CREATE WITH GITHUB_TOKEN, UPDATE WITH THE AMBIENT PAT LOGIN. A GHCR
  # package's visibility is decided by the token that CREATES it and can never
  # be changed afterwards — there is no visibility API (PATCH/PUT/POST on
  # /user/packages/container/{pkg}[/visibility] all 404). A repo-scoped
  # GITHUB_TOKEN creates the package linked to this repo and inheriting its
  # PUBLIC visibility; the user-scoped PAT creates it unlinked and PRIVATE
  # forever. But GITHUB_TOKEN cannot UPDATE a package that is not linked to
  # this repo, so the token is chosen per PACKAGE, not per repo.
  #
  # This changes NOTHING for this app today: its package already exists and is
  # already public, so the branch below is never taken and the ambient login
  # keeps updating it. It matters the day the package is deleted and recreated
  # — which is exactly how cloud-camera and then cloud-me were each created
  # private, one app at a time, because the guarantee lived in whichever script
  # had last been fixed rather than in all of them.
  local creds=()
  if [ -n "${GHCR_CREATE_TOKEN:-}" ] && command -v gh >/dev/null 2>&1 \
     && ! gh api "/user/packages/container/${image}" >/dev/null 2>&1; then
    log "ghcr: ${image} does not exist — creating it with GITHUB_TOKEN so it inherits the repo"
    creds=(--username "${GITHUB_ACTOR:-diegonmarcos}" --password "${GHCR_CREATE_TOKEN}")
  fi

  local tags
  tags="$(prefer_host jq -r '.release.ghcr.tags[]' "$SCRIPT_DIR/build.json")"
  local suffix; suffix="$(_variant_tag_suffix)"
  while IFS= read -r tmpl; do
    [ -z "$tmpl" ] && continue
    local tag ref
    tag="$(_resolve_template "$tmpl")${suffix}"
    ref="$registry/$namespace/$image:$tag"
    log "oras push $ref ← $artifact_name (rev $rev)"
    ( cd "$artifact_dir" && in_nix oras push "${creds[@]}" "$ref" "$artifact_name:$media_type" \
        --artifact-type "$media_type" \
        --annotation "org.opencontainers.image.revision=$rev" \
        --annotation "org.opencontainers.image.source=$(_ghcr_source)" )
  done <<< "$tags"
  _ghcr_gate_public "$namespace" "$image" "$tag" "$registry"
}

step_oras_pull() {
  local registry namespace image tag
  registry="$(_release_var '.release.ghcr.registry')"
  namespace="$(_release_var '.release.ghcr.namespace')"
  image="$(_release_var '.release.ghcr.image')"
  tag="${2:-$(_release_var '.release.phone_install.default_tag')}"
  tag="${tag:-latest}"

  local repo="$namespace/$image"
  local token manifest digest size asset_title
  log "oras-pull: $registry/$repo:$tag (via OCI HTTP API)"

  token="$(curl -sf "https://$registry/token?service=$registry&scope=repository:$repo:pull" | jq -r .token)"
  [ -n "$token" ] && [ "$token" != "null" ] || { errlog "no bearer token"; exit 1; }

  mkdir -p "$DIST_DIR"
  manifest="$(curl -sfL \
    -H "Authorization: Bearer $token" \
    -H "Accept: application/vnd.oci.image.manifest.v1+json" \
    "https://$registry/v2/$repo/manifests/$tag")"
  digest="$(jq -r '.layers[0].digest' <<<"$manifest")"
  size="$(jq -r '.layers[0].size' <<<"$manifest")"
  asset_title="$(jq -r '.layers[0].annotations["org.opencontainers.image.title"] // "cloud-vault.apk"' <<<"$manifest")"
  [ -n "$digest" ] && [ "$digest" != "null" ] || { errlog "manifest has no layers"; exit 1; }

  local out="$DIST_DIR/$asset_title"
  log "  pulling $digest ($size bytes) → $out"
  curl -sfL -H "Authorization: Bearer $token" \
    "https://$registry/v2/$repo/blobs/$digest" -o "$out"

  local got_sha
  got_sha="$(sha256sum "$out" | cut -d' ' -f1)"
  if [ "sha256:$got_sha" != "$digest" ]; then
    errlog "digest mismatch — got sha256:$got_sha, expected $digest"
    exit 1
  fi
  log "  ✓ $out (sha256:$got_sha)"
}

step_phone_install() {
  step_oras_pull "$@"

  local target_dir asset_name src
  target_dir="${PHONE_TARGET:-$(_release_var '.release.phone_install.target_dir')}"
  target_dir="${target_dir/#\~/$HOME}"
  asset_name="$(_release_var '.release.phone_install.asset_name')"

  src="$(ls -1t "$DIST_DIR"/*.apk 2>/dev/null | head -1)"
  [ -f "$src" ] || { errlog "no APK in $DIST_DIR — oras-pull failed silently"; exit 1; }

  if [ ! -d "$target_dir" ]; then
    errlog "phone-install: $target_dir does not exist"
    errlog "  Termux: run 'termux-setup-storage' on the phone and accept the prompt"
    errlog "  Other:  set PHONE_TARGET=/path/to/dir env var"
    exit 1
  fi

  cp "$src" "$target_dir/$asset_name"
  log "✓ $target_dir/$asset_name"
  log "  Open Files app → Download → tap APK → install"
}

# SHA256 sidecar next to every published APK, hard-verified after upload —
# see aa_cloud-superapp/build.sh for the full "why" (2026-08-30 same-size
# collision that hid a real update from the store; Fleet.kt's releaseSha256
# reads this sidecar).
# Guard against publishing an ABI-specific APK under an UNSUFFIXED name —
# the name every per-app registration and the store's default install URL
# point at, which is a promise the APK installs everywhere. 2026-08-31:
# media-center's x86_64 matrix job clobbered the arm64 asset under the
# unsuffixed name this way, leaving phones failing
# INSTALL_FAILED_NO_MATCHING_ABIS. Applies to every app, forever — this
# runs in the one place the sha256 sidecar is emitted, right before
# upload, so nothing can skip it.
_verify_asset_abi_neutral() {
  local f="$1" name; name="$(basename "$f")"
  # An explicitly ABI-suffixed name is a deliberate non-default variant —
  # ABI-specific content there is the point, not a bug.
  case "$name" in
    *-x86_64.apk|*-x86.apk|*-armeabi-v7a.apk|*-arm64-v8a.apk|*-arm64.apk) return 0 ;;
  esac
  # ABI listing without unzip: GitHub runners do not reliably ship it, and the
  # original "skip when unzip is missing" escape hatch is what let an
  # x86_64-only media-center APK publish under the unsuffixed name on
  # 2026-08-31 — the gate ran, found no unzip, warned, and returned success.
  # A safety gate that disables itself on the machine it must run on is not a
  # gate. python3 is present on every runner, so try it first and only fall
  # back to unzip; if NEITHER exists, fail rather than wave the asset through.
  local libs=""
  if command -v python3 >/dev/null 2>&1; then
    libs="$(python3 -c "import sys,zipfile
print(chr(10).join(n for n in zipfile.ZipFile(sys.argv[1]).namelist() if n.startswith('lib/')))" "$f" 2>/dev/null)"
  elif command -v unzip >/dev/null 2>&1; then
    libs="$(unzip -l "$f" 2>/dev/null | awk '{print $NF}' | grep '^lib/' || true)"
  else
    errlog "gh-release: neither python3 nor unzip available — cannot verify ABI neutrality of $name, refusing to publish it unsuffixed"
    exit 1
  fi
  if [ -n "$libs" ] && ! printf '%s\n' "$libs" | grep -q '^lib/arm64-v8a/'; then
    errlog "gh-release: $name carries native libs with none under lib/arm64-v8a/ — refusing to publish an ABI-specific APK under an unsuffixed/universal name (would break install on arm64 phones, INSTALL_FAILED_NO_MATCHING_ABIS)"
    errlog "  ABIs present: $(printf '%s\n' "$libs" | cut -d/ -f2 | sort -u | tr '\n' ' ')"
    exit 1
  fi
}
_sha256_sidecar() {
  _verify_asset_abi_neutral "$1"
  sha256sum "$1" | awk '{print $1}' > "$1.sha256"
}
_verify_release_asset() {
  local tag="$1" f="$2" name; name="$(basename "$f")"
  local list; list="$(in_nix gh release view "$tag" --json assets --jq '.assets[] | "\(.name) \(.size)"')"
  local remote_size local_size
  remote_size="$(awk -v n="$name" '$1==n{print $2}' <<<"$list")"
  local_size="$(wc -c <"$f")"
  if [ -z "$remote_size" ] || [ "$remote_size" != "$local_size" ] \
     || ! awk -v n="$name.sha256" '$1==n{f=1} END{exit !f}' <<<"$list"; then
    errlog "gh-release: publish verify failed for $name on $tag (remote_size=${remote_size:-missing} local_size=$local_size)"
    exit 1
  fi
}
_publish_release_asset() {
  local tag="$1" f="$2"
  _sha256_sidecar "$f"
  in_nix sh "${GITHUB_WORKSPACE:-$(git -C "$SCRIPT_DIR" rev-parse --show-toplevel)}/1_cicd/dist/scripts/cloud-android-release-swap.sh" "$tag" "$f" "$f.sha256"
  _verify_release_asset "$tag" "$f"
}

step_gh_release() {
  local enabled draft prerelease notes asset rolling_tag
  enabled="$(_release_var '.release.gh_release.enabled')"
  [ "$enabled" = "true" ] || { log "gh-release: enabled=false — skip"; return 0; }

  draft="$(_release_var '.release.gh_release.draft')"
  prerelease="$(_release_var '.release.gh_release.prerelease')"
  notes="$(_release_var '.release.gh_release.generate_release_notes')"
  asset="$(_variant_gh_asset)"
  rolling_tag="$(_release_var '.release.gh_release.rolling_tag')"

  local src_variant="$DIST_DIR/$(_variant_artifact)"
  local src_release="$DIST_DIR/$(_release_var '.release.artifact.release')"
  local src_debug="$DIST_DIR/$(_release_var '.release.artifact.debug')"
  local dst="$DIST_DIR/$asset"
  if   [ -f "$src_variant" ] && [ "$src_variant" != "$dst" ]; then cp "$src_variant" "$dst"
  elif [ -f "$src_release" ] && [ "$src_release" != "$dst" ]; then cp "$src_release" "$dst"
  elif [ -f "$src_debug"   ] && [ "$src_debug"   != "$dst" ]; then cp "$src_debug"   "$dst"
  fi
  [ -f "$dst" ] || { errlog "gh-release: staged asset $dst missing — no APK in $DIST_DIR?"; exit 1; }

  if [ -n "$rolling_tag" ] && [ "$rolling_tag" != "null" ]; then
    log "gh-release: rolling mode — tag=$rolling_tag ← $asset"
    if ! in_nix gh release view "$rolling_tag" >/dev/null 2>&1; then
      local create_flags=("$rolling_tag" --title "$rolling_tag" --target "${GITHUB_SHA:-main}" --notes "Rolling release — overwritten on every main push." --latest)
      [ "$draft" = "true" ]      && create_flags+=(--draft)
      [ "$prerelease" = "true" ] && create_flags+=(--prerelease)
      in_nix gh release create "${create_flags[@]}"
    fi
    _publish_release_asset "$rolling_tag" "$DIST_DIR/$asset"
    in_nix gh release edit "$rolling_tag" --latest >/dev/null 2>&1 || true
  fi

  local is_tag_push=0
  case "${GITHUB_REF:-}" in refs/tags/*) is_tag_push=1 ;; esac
  if [ "$is_tag_push" = "1" ] && [ -n "${GITHUB_REF_NAME:-}" ]; then
    _sha256_sidecar "$DIST_DIR/$asset"
    # --latest=false IS LOAD-BEARING, NOT TIDINESS.
    # Without it `gh release create` lets GitHub recompute which release is
    # "latest", and a per-app tagged release published now becomes it. That
    # hijacks /releases/latest/download/<asset> for EVERY app in the fleet,
    # because our rolling release is tagged the literal word `latest` and the
    # magic route resolves by recency, not by tag. The rolling branch above
    # re-pins it on the next main push, so the breakage flaps rather than
    # sticking — which is why it read as an intermittent phone fault for days.
    # Measured 2026-09-10: firestack-aar-20260910.114222 held the pointer at
    # 11:57:46Z and cloud-nixdroid.apk answered 404 through it; three minutes
    # later a rolling publish took it back and the same URL served 200.
    # A tagged release is an immutable per-tag artifact. It is never "latest".
    local flags=("$GITHUB_REF_NAME" "$DIST_DIR/$asset" "$DIST_DIR/$asset.sha256" --title "$GITHUB_REF_NAME" --latest=false)
    [ "$draft" = "true" ]      && flags+=(--draft)
    [ "$prerelease" = "true" ] && flags+=(--prerelease)
    [ "$notes" = "true" ]      && flags+=(--generate-notes)
    log "gh release create $GITHUB_REF_NAME ← $asset"
    in_nix gh release create "${flags[@]}"
    _verify_release_asset "$GITHUB_REF_NAME" "$DIST_DIR/$asset"
  elif [ -z "$rolling_tag" ] || [ "$rolling_tag" = "null" ]; then
    errlog "gh-release: neither rolling_tag set nor under a tag push — nothing to publish"
    exit 1
  fi
}

case "$CMD" in
  build)      step_build ;;
  release)    step_release ;;
  dev)        step_dev ;;
  test)       step_test ;;
  instrument) step_instrument ;;
  lint)       step_lint ;;
  clean)      step_clean ;;
  shell)      step_shell ;;
  ship)       step_ship ;;
  oras-push)    step_oras_push ;;
  oras-pull)    step_oras_pull "$@" ;;
  phone-install) step_phone_install "$@" ;;
  waydroid-install) step_waydroid_install "$@" ;;
  emulator)     step_emulator "$@" ;;
  gh-release)   step_gh_release ;;
  materialize-fork) step_materialize_fork "$@" ;;
  build-fork)       step_build_fork "$@" ;;
  help|*)
    sed -n '2,/^set -euo/p' "$0" | sed 's/^# *//; /^set/d; /^$/d'
    ;;
esac
