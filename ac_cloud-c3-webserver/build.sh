#!/usr/bin/env bash
# ╔══════════════════════════════════════════════════════════════════╗
# ║ cloud-c3-webserver — Universal Build Dispatcher                   ║
# ║                                                                  ║
# ║ #1682 a native Kotlin / Compose app over the Rust core: core/    ║
# ║ (a cdylib, JNI) starts the server/ library in-process; the UI    ║
# ║ reads its loopback admin API. Toolchain (NDK, SDK, JDK, cargo)   ║
# ║ comes from flake.nix — never assume host has them.               ║
# ║                                                                  ║
# ║ Commands:                                                        ║
# ║   build       cargo (core, NDK) + gradle → dist/<variant artifact>║
# ║   release     same build → dist/<release artifact>                ║
# ║   dev         build + install + launch on connected device (adb)  ║
# ║   test        cargo test (the server crate, end to end)           ║
# ║   clean       rm -rf dist/ + cargo targets + gradle build dirs    ║
# ║   shell       enter Nix devShell (cargo + ndk + sdk + jdk)        ║
# ║   ship        build + side-load via adb (USB-connected device)    ║
# ║   oras-push   push APK as OCI artifact → ghcr (release.ghcr block)║
# ║   oras-pull   pull APK from ghcr → dist/  [tag=latest]            ║
# ║   phone-install pull + copy to Android shared storage Download     ║
# ║   waydroid-install build + install APK into running Waydroid       ║
# ║   emulator    boot arm64 AVD (full-fidelity test; then `ship`)     ║
# ║   gh-release  attach APK to GitHub Release (release.gh_release)   ║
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
# The launcher activity, for `build.sh phone-install` to start after pushing.
APP_MAIN="com.diegonmarcos.cloudwebserver.MainActivity"

log()    { printf "[%s] %s\n" "$(date '+%H:%M:%S')" "$1"; }
errlog() { printf "\033[0;31m[%s] ERROR: %s\033[0m\n" "$(date '+%H:%M:%S')" "$1" >&2; }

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
# ── the declared constellation ssh key ─────────────────────────────────────
# ONE key for every app that reaches a phone terminal, resolved the same way
# the ONE signing key is: from the vault, sops-decrypted, never hardcoded and
# never generated. An app that mints its own key at first run cannot be
# provisioned for — authorized_keys would have to wait for the app to exist,
# be launched, and have its key read off a screen, once per app per phone.
#
# Exported as base64 so a PEM with newlines survives a BuildConfig string.
# NO FALLBACK: without the vault the build fails rather than quietly shipping
# an app that generates a key the env has never heard of.
_resolve_ssh_key() {
  # NOT USED BY CLOUD-C3-WEBSERVER, and it returns before touching the vault.
  #
  # The shared ssh key exists so an app can reach a phone terminal. This app
  # runs its own server in its own process and ssh's nowhere, so requiring the
  # key would make every build depend on a secret it never reads.
  #
  # Kept, call sites untouched, so this build.sh stays diffable against the
  # one every other app here runs (copied from ac_c3-watchtower).
  return 0
  # shellcheck disable=SC2317
  local rel vault sec
  rel="$(_release_var '.signing.vault_ssh_key')"
  [ -z "$rel" ] || [ "$rel" = "null" ] && rel="Shared/Providers/D_TOOLS-DEVICES/d2-android/ssh.secrets.yaml"
  vault="${VAULT_DIR:-$HOME/git/cloud-vault}"
  if [ -d "$vault/Secrets" ]; then rel="${rel/#Shared\//Secrets/}"; fi   # #2517 Shared/ is becoming Secrets/
  sec="$vault/$rel"
  if [ ! -f "$sec" ]; then
    errlog "FATAL ssh key: $sec not found."
    errlog "  Every constellation app shares ONE declared key; there is no generated fallback."
    errlog "  Check out the vault (set VAULT_DIR if elsewhere)."
    return 1
  fi
  command -v sops >/dev/null 2>&1 || { errlog "FATAL ssh key: sops not on PATH"; return 1; }
  local priv
  priv="$(sops -d --extract '["private_key"]' "$sec" 2>/dev/null)" || {
    errlog "FATAL ssh key: sops could not decrypt $sec (SOPS_AGE_KEY set?)"; return 1; }
  [ -n "$priv" ] || { errlog "FATAL ssh key: private_key is empty in $sec"; return 1; }
  export CLOUD_SSH_KEY_B64="$(printf '%s' "$priv" | base64 -w0)"
  log "ssh key: resolved from vault (declared, shared)"
}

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
  # #2517 the vault's Shared/ is becoming Secrets/: read whichever the checkout has.
  if [ -d "$vault/Secrets" ]; then ks_rel="${ks_rel/#Shared\//Secrets/}"; sec_rel="${sec_rel/#Shared\//Secrets/}"; fi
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
  _resolve_ssh_key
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

# ── the app (build.json::native, #1682 P1) ───────────────────────────
# The Rust core (native.crate_dir, a cdylib that links server/) is cross-compiled
# with cargo for the active variant's ABI (native.targets maps it to the Rust
# triple and the NDK clang prefix), its .so copied into the gradle project's
# jniLibs/<abi>/ (gitignored), then the native Kotlin / Compose app is built by
# the committed gradle wrapper (assembleRelease: R8 + the optimised, stripped
# core) and _enforce_signature signs the APK with the ONE shared key. No Tauri.
#
# The native-app guard (test/test-c3-webserver-native.sh check) runs first: no
# Tauri file or dependency may come back and every Kotlin file lives where
# build.json::native.kotlin says.
NATIVE_APK=""
_native_build() {
  local abi triple clang api crate project lib ndk bin so out apks
  abi="$(_variant_field '.abis[0]')"
  [ -n "$abi" ] || abi="$(_release_var '.android.abi_filters[0]')"
  triple="$(_release_var ".native.targets[\"$abi\"].rust")"
  clang="$(_release_var ".native.targets[\"$abi\"].clang")"
  api="$(_release_var '.native.min_api')"
  crate="$(_release_var '.native.crate_dir')"
  project="$(_release_var '.native.android_project')"
  lib="$(_release_var '.native.lib_name')"
  [ -n "$triple" ] && [ -n "$clang" ] || { errlog "build.json::native.targets has no Rust triple / clang prefix for ABI $abi"; exit 1; }
  sh "$SCRIPT_DIR/test/test-c3-webserver-native.sh" check
  ndk="${NDK_HOME:-${ANDROID_NDK_HOME:-}}"
  [ -n "$ndk" ] && [ -d "$ndk" ] || { errlog "NDK_HOME is not set to an installed NDK (build.json::toolchain.ndk)"; exit 1; }
  bin="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
  [ -x "$bin/${clang}${api}-clang" ] || { errlog "no NDK clang $bin/${clang}${api}-clang"; exit 1; }
  local tvar cvar
  tvar="$(printf '%s' "$triple" | tr 'a-z-' 'A-Z_')"
  cvar="$(printf '%s' "$triple" | tr '-' '_')"
  log "native: cargo build --release --target $triple (ABI $abi, in $crate/)"
  (cd "$SCRIPT_DIR/$crate" && env \
     "CARGO_TARGET_${tvar}_LINKER=$bin/${clang}${api}-clang" \
     "CC_${cvar}=$bin/${clang}${api}-clang" \
     "AR_${cvar}=$bin/llvm-ar" \
     "CARGO_TARGET_${tvar}_RUSTFLAGS=-C link-arg=-Wl,-z,max-page-size=16384" \
     cargo build --release --target "$triple")
  so="$SCRIPT_DIR/$crate/target/$triple/release/lib${lib}.so"
  [ -f "$so" ] || { errlog "native: $so was not built"; exit 1; }
  out="$SCRIPT_DIR/$project/app/src/main/jniLibs/$abi"
  rm -rf "$SCRIPT_DIR/$project/app/src/main/jniLibs"
  mkdir -p "$out"
  cp "$so" "$out/"
  log "native: gradle assembleRelease ($project, ABI $abi)"
  (cd "$SCRIPT_DIR/$project" && chmod +x gradlew && C3_WEBSERVER_ABIS="$abi" in_nix ./gradlew --no-daemon --stacktrace assembleRelease)
  apks="$(ls "$SCRIPT_DIR/$project"/app/build/outputs/apk/release/*.apk 2>/dev/null || true)"
  [ "$(printf '%s\n' "$apks" | grep -c . || true)" = "1" ] \
    || { errlog "native: expected exactly one APK under $project/app/build/outputs/apk/release, found: ${apks:-none}"; exit 1; }
  NATIVE_APK="$apks"
}

# #1724 the app's JVM unit tests (src/test: the keep-alive start contract and Keep-alive health). gradle needs the signing env at
# configuration time like every task, so it is resolved first. The ship workflow runs this after the toolchain is set up.
step_unit() {
  local project; project="$(_release_var '.native.android_project')"
  log "Unit: gradle :app:testDebugUnitTest ($project)"
  _resolve_signing
  _resolve_ssh_key
  # #2109 UNIT_TEST_FILTER=<class pattern> narrows the run to one suite (CI: webserver-hosting-mutation), as the other apps' build.sh do.
  if [ -n "${UNIT_TEST_FILTER:-}" ]; then
    (cd "$SCRIPT_DIR/$project" && chmod +x gradlew && in_nix ./gradlew --no-daemon --stacktrace :app:testDebugUnitTest --tests "$UNIT_TEST_FILTER")
  else
    (cd "$SCRIPT_DIR/$project" && chmod +x gradlew && in_nix ./gradlew --no-daemon --stacktrace :app:testDebugUnitTest)
  fi
}

step_build() {
  log "Build: $(_release_var '.name') (native Kotlin / Compose over the Rust core, release profile)"
  _resolve_signing
  _resolve_ssh_key
  _native_build
  mkdir -p "$DIST_DIR"
  local out="$DIST_DIR/$(_variant_artifact)"
  cp "$NATIVE_APK" "$out"
  _enforce_signature "$out"
  log "→ $out ($(wc -c < "$out") B)"
}

step_release() {
  log "Build: $(_release_var '.name') (release APK)"
  _resolve_signing
  _resolve_ssh_key
  _native_build
  mkdir -p "$DIST_DIR"
  local out="$DIST_DIR/$(_release_var '.release.artifact.release')"
  cp "$NATIVE_APK" "$out"
  _enforce_signature "$out"
  log "→ $out ($(wc -c < "$out") B)"
}

step_dev() {
  log "Dev: build, install and launch on the connected device (adb)"
  step_build
  in_nix adb install -r "$DIST_DIR/$(_variant_artifact)"
  in_nix adb shell am start -n "$(_release_var '.android.application_id')/$APP_MAIN"
}

# The server crate's own suite: the route table, the About sections and the
# real server end to end over a socket. Host-native, no Android needed.
step_test()  { log "Test: cargo test (server crate)"; (cd "$SCRIPT_DIR/$(_release_var '.native.server_crate')" && in_nix cargo test); }
step_clean() {
  log "Clean"
  rm -rf "$DIST_DIR" "$SCRIPT_DIR/$(_release_var '.native.crate_dir')/target" "$SCRIPT_DIR/$(_release_var '.native.server_crate')/target"
  rm -rf "$SCRIPT_DIR/$(_release_var '.native.android_project')"/{build,app/build,buildSrc/build,.gradle}
}
step_shell() { log "Entering Nix devShell"; exec nix develop "$SCRIPT_DIR"; }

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
# CLOUDNAV_VARIANT (env) selects a release.variants[] entry. Unset = arm64
# default → every helper falls back to the legacy single-variant keys.
_variant_field() {
  local v="${CLOUDNAV_VARIANT:-}"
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
  # The registry's own title wins; the fallback is this app's DECLARED asset
  # name, never a copy-pasted literal. Inherited from the morpheus template as
  # a hardcoded "C3-Morpheus.apk", which on this app would have silently pulled
  # the right bytes into the wrong filename for any manifest missing the
  # annotation (FIRE rule 6 - data lives in build.json, not in the script).
  asset_title="$(jq -r '.layers[0].annotations["org.opencontainers.image.title"] // empty' <<<"$manifest")"
  [ -n "$asset_title" ] || asset_title="$(_variant_gh_asset)"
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
  unit)       step_unit ;;
  clean)      step_clean ;;
  shell)      step_shell ;;
  ship)       step_ship ;;
  oras-push)    step_oras_push ;;
  oras-pull)    step_oras_pull "$@" ;;
  phone-install) step_phone_install "$@" ;;
  waydroid-install) step_waydroid_install "$@" ;;
  emulator)     step_emulator "$@" ;;
  gh-release)   step_gh_release ;;
  help|*)
    sed -n '2,/^set -euo/p' "$0" | sed 's/^# *//; /^set/d; /^$/d'
    ;;
esac
