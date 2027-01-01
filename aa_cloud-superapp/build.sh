#!/usr/bin/env bash
# ╔══════════════════════════════════════════════════════════════════╗
# ║ Cloud SuperApp — Universal Build Dispatcher                      ║
# ║                                                                  ║
# ║ Modularized monolith Android app. Single APK, gradle multi-module. ║
# ║ All toolchain (AGP, gradle, kotlin, JDK, android-sdk) comes from   ║
# ║ flake.nix — never assume host has them.                            ║
# ║                                                                  ║
# ║ Commands:                                                        ║
# ║   build       gradle assembleDebug → dist/<release.artifact.debug> ║
# ║   release     gradle assembleRelease (signed if keystore present) ║
# ║   dev         open IDE / run on connected device (adb)            ║
# ║   test        gradle test (JVM unit tests)                        ║
# ║   instrument  gradle connectedAndroidTest (needs device)          ║
# ║   lint        gradle lint                                         ║
# ║   clean       gradle clean + rm -rf dist/                         ║
# ║   shell       enter Nix devShell (gradle + sdk + jdk)             ║
# ║   ship        build + side-load via adb (USB-connected device)    ║
# ║   oras-push   push APK as OCI artifact → ghcr (release.ghcr block)║
# ║   oras-pull   pull APK from ghcr → dist/  [tag=latest]            ║
# ║   phone-install pull + copy to Android shared storage Download     ║
# ║   waydroid-install build + install APK into running Waydroid session ║
# ║   emulator     boot arm64 AVD (full-fidelity test; then `ship` to it) ║
# ║   gh-release  attach APK to GitHub Release (release.gh_release)   ║
# ║   sync-qrcodes  pull qrcodes.json from front/linktree → private served copy║
# ║   sync-net      cherry-pick wireguard-android tunnel/ → libs/net/  ║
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
# Every shared library module lives in ONE place (consolidated 2026-08-30).
# The sync/vendor targets below write INTO those modules, so they resolve
# through this single root - not $SCRIPT_DIR/libs, which no longer exists.
LIBS_DIR="$SCRIPT_DIR/../ab_cloud-libs-shared/libs"
DIST_DIR="$SCRIPT_DIR/dist"
CMD="${1:-help}"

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

# Like in_nix but uses the heavy `.#emulator` devShell (emulator binary +
# arm64 system image). Only `build.sh emulator` needs it — keeping these out
# of the default shell means a plain `build.sh build` never realises the
# ~hundreds-of-MB emulator/system-image closure.
in_nix_emulator() {
  if [ "${BYPASS_NIX:-0}" = "1" ]; then
    "$@"
  else
    command -v nix >/dev/null 2>&1 || { errlog "nix not on PATH; install nix or set BYPASS_NIX=1"; exit 1; }
    nix develop "$SCRIPT_DIR#emulator" --command "$@"
  fi
}

# Lightweight metadata commands (jq for build.json, git for HEAD sha, etc.)
# don't need the Android devShell. On hosts where the devShell isn't
# usable (e.g. aarch64 Termux — the Android SDK derivation is x86-only),
# prefer the host binary when it's on PATH. Falls back to nix only if
# the tool genuinely isn't installed.
prefer_host() {
  if command -v "$1" >/dev/null 2>&1; then
    "$@"
  else
    in_nix "$@"
  fi
}

# ── signing-key resolver (build.json::signing → vault → env) ──────────
# Resolves the SHARED Cloud-constellation key from vault and exports the
# ANDROID_KEYSTORE_* env that app/build.gradle's signingConfig reads, so
# local builds + CI produce a byte-identical signature. There is NO
# fallback: if the ONE shared constellation key / sops / age key isn't
# available the build FAILS LOUD (exit 1) — it never substitutes or
# generates another key.
# CI sets VAULT_DIR (vault checkout) + SOPS_AGE_KEY so it resolves there too.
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

  # DECLARATIVE fleet token: same sops file as the signing passwords (it is the
  # android-fleet secret). Baked into BuildConfig.FLEET_TOKEN (gradle reads this
  # env) and rendered into cloud-superapp-mcp's env from the SAME vault key, so
  # phone and MCP share one stable value. Only SuperApp needs it baked; other
  # apps adopt it at runtime over the signature-guarded provider.
  if [ -z "${SUPERAPP_FLEET_TOKEN:-}" ]; then
    fleet_tok="$(sops --config /dev/null -d --extract '["fleet_token"]' "$vault/$sec_rel" 2>/dev/null || true)"
    [ -n "$fleet_tok" ] && export SUPERAPP_FLEET_TOKEN="$fleet_tok" \
      && log "fleet token: declarative value from vault/$sec_rel baked into BuildConfig.FLEET_TOKEN" \
      || errlog "fleet token: 'fleet_token' not in $sec_rel — BuildConfig.FLEET_TOKEN empty, runtime falls back to adopt/mint (add it to make the token declarative + MCP-usable)"
  fi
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

# ── keyboard media GIF API keys (build.json::keyboard_media.vault_secrets) ────
# OPTIONAL, unlike signing: exports TENOR_API_KEY / GIPHY_API_KEY that
# app/build.gradle bakes into BuildConfig for the Sticker/GIF panel. Absent keys
# NEVER fail the build — the GIF tab just shows "no API key configured"; stickers
# (WhatsApp packs, no key needed) are unaffected. CI/env-provided keys win.
_resolve_media_keys() {
  if [ -n "${TENOR_API_KEY:-}" ] || [ -n "${GIPHY_API_KEY:-}" ]; then
    log "media: using pre-set TENOR_API_KEY/GIPHY_API_KEY from env"; return 0
  fi
  local sec_rel vault sec
  sec_rel="$(_release_var '.keyboard_media.vault_secrets')"
  [ -z "$sec_rel" ] && return 0
  vault="${VAULT_DIR:-$HOME/git/cloud-vault}"
  if [ -d "$vault/Secrets" ]; then sec_rel="${sec_rel/#Shared\//Secrets/}"; fi   # #2517 Shared/ is becoming Secrets/
  sec="$vault/$sec_rel"
  [ -f "$sec" ] || { log "media: no GIF key file at vault/$sec_rel — GIF tab off (stickers unaffected)"; return 0; }
  command -v sops >/dev/null 2>&1 || { log "media: sops not on PATH — skipping GIF API keys"; return 0; }
  export TENOR_API_KEY="$(sops --config /dev/null -d --extract '["tenor_api_key"]' "$sec" 2>/dev/null || true)"
  export GIPHY_API_KEY="$(sops --config /dev/null -d --extract '["giphy_api_key"]' "$sec" 2>/dev/null || true)"
  log "media: GIF keys from vault/$sec_rel (tenor=$([ -n "$TENOR_API_KEY" ] && echo yes || echo no) giphy=$([ -n "$GIPHY_API_KEY" ] && echo yes || echo no))"
}

# :libs:firewall consumes the firestack netstack aar, so it must exist before
# any gradle configure/compile.
#
# FETCHED, NOT BUILT. This used to call build-firestack.sh, which compiled a Go
# netstack library from source on the way to every single gradle invocation — so
# a break in firestack was a break in the APK. On 2026-09-09 that cost the fleet
# a day and a half: 9a0ad74b8 broke the aar build, this call died inside it,
# `Build APK (engine)` died with it, `Publish to GitHub Releases` was skipped,
# and roughly forty commits of unrelated work never reached the owner's phone.
#
# The aar is now a prebuilt artifact, pinned by tag and per-ABI checksum in
# ab_cloud-libs-shared/build.json::firestack.artifact and published by
# ship-firestack-aar.yml on firestack's own cadence. fetch-firestack.sh
# downloads and verifies it and NEVER falls back to a source build — the long
# note at the top of that file explains why a fallback would silently rebuild
# exactly the coupling this removed.
#
# The source build still exists as `./build.sh firestack`. It is simply no
# longer on the path between a Kotlin change and the owner's phone.
_ensure_firestack() {
  in_nix bash "$LIBS_DIR/firewall/fetch-firestack.sh"
}

step_firestack() { in_nix bash "$LIBS_DIR/firewall/build-firestack.sh" --force; }

run_gradle() { _ensure_firestack; in_nix gradle "$@"; }

step_build() {
  log "Build: $(_release_var '.name') (debug APK)"
  _resolve_signing
  _resolve_media_keys
  _export_variant_abis
  run_gradle :app:assembleDebug
  mkdir -p "$DIST_DIR"
  local out="$DIST_DIR/$(_variant_artifact)"
  cp "$SCRIPT_DIR/app/build/outputs/apk/debug/app-debug.apk" "$out"
  _enforce_signature "$out"
  log "→ $out"
}

step_release() {
  log "Build: $(_release_var '.name') (release APK)"
  _resolve_signing
  _resolve_media_keys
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
  in_nix adb shell am start -n "$(_release_var '.android.application_id')/com.diegonmarcos.superapp.MainActivity"
}

# The task is build.json::tests.unit.task — the SAME field the CI test engine
# reads — so there is no second place for the task name to drift. Goes through
# _resolve_signing + run_gradle exactly like step_build: this project cannot
# even CONFIGURE without the shared key, and cannot compile without the
# firestack aar.
step_test() {
  local task; task="$(_release_var '.tests.unit.task')"
  [ -n "$task" ] || task="test"
  log "Test: JVM unit tests (gradle $task)"
  _resolve_signing
  _resolve_media_keys
  # UNIT_TEST_FILTER=<class pattern> narrows the run to classes of the app's Robolectric suite (CI: the Configs screenshot
  # workflow). The unit task is an aggregate (superappUnitTests, #1510) and Gradle refuses --tests on a task that is not a
  # Test task, so a filtered run goes to the app's own test task.
  if [ -n "${UNIT_TEST_FILTER:-}" ]; then run_gradle :app:testDebugUnitTest --tests "$UNIT_TEST_FILTER"; else run_gradle "$task"; fi
}
# Same prerequisites as step_build (this project cannot even CONFIGURE without the shared signing key or compile
# without the firestack aar) - the old bare `gradle connectedAndroidTest` could do neither. INSTRUMENT_CLASS=<fqcn>
# narrows the run to one test class (CI: the edge-overlay gesture test).
step_instrument() {
  log "Test: instrumented (needs device)"
  _resolve_signing
  _resolve_media_keys
  _export_variant_abis
  # The app grants ITSELF READ_LOGS / DUMP / WRITE_SECURE_SETTINGS / SYSTEM_ALERT_WINDOW / usage-access over an adb
  # channel at start-up, and the OS kills the process the moment a grant changes its gids - which kills the
  # instrumentation mid-test (seen on the CI emulator). Grant them from the shell BEFORE the run so the app finds
  # them held (INSTRUMENT_PREGRANT=1; gradle reinstalls with -r, which keeps grants).
  if [ "${INSTRUMENT_PREGRANT:-0}" = "1" ]; then
    local pkg; pkg="$(_release_var '.android.application_id')"
    run_gradle -PnoMinify :app:installDebug
    for p in READ_LOGS DUMP WRITE_SECURE_SETTINGS; do adb shell pm grant "$pkg" "android.permission.$p" || true; done
    adb shell appops set "$pkg" SYSTEM_ALERT_WINDOW allow || true
    adb shell appops set "$pkg" GET_USAGE_STATS allow || true
  fi
  if [ -n "${INSTRUMENT_CLASS:-}" ]; then
    run_gradle -PnoMinify :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=${INSTRUMENT_CLASS}"
  else
    run_gradle -PnoMinify :app:connectedDebugAndroidTest
  fi
}
step_lint()       { log "Lint"; in_nix gradle lint; }
step_clean()      { log "Clean"; in_nix gradle clean; rm -rf "$DIST_DIR"; }
step_shell()      { log "Entering Nix devShell"; exec nix develop "$SCRIPT_DIR"; }

step_ship() {
  step_build
  log "Ship: side-loading via adb"
  in_nix adb install -r "$DIST_DIR/$(_release_var '.release.artifact.debug')"
}

step_waydroid_install() {
  # Build + install the APK into a running Waydroid session on THIS host.
  # `waydroid` is a system command (NixOS host flake), not part of the Android
  # devShell — call it directly, not via in_nix. Artifact + app-id come from
  # build.json (data-driven), honouring SUPERAPP_VARIANT.
  #   • Default (arm64) install on x86_64 Waydroid needs the ARM bridge
  #     (libhoudini / libndk_translation) from the host's waydroid bootstrap.
  #   • SUPERAPP_VARIANT=x86_64 builds a NATIVE x86_64 APK — no bridge needed;
  #     this is the recommended path on the Surface desktop.
  step_build
  local apk app_id
  apk="$DIST_DIR/$(_variant_artifact)"
  app_id="$(_release_var '.android.application_id')"

  command -v waydroid >/dev/null 2>&1 || {
    errlog "waydroid not on PATH — enable it in the NixOS host flake (configuration_containers.nix)"; exit 1; }
  if ! waydroid status 2>/dev/null | grep -q "Session.*RUNNING"; then
    errlog "no running Waydroid session — start one first: waydroid-launch"; exit 1
  fi
  [ -f "$apk" ] || { errlog "APK not found: $apk (step_build failed?)"; exit 1; }

  log "Waydroid: installing $apk"
  waydroid app install "$apk"
  log "✓ installed → launch with: waydroid app launch $app_id"
}

step_emulator() {
  # Boot an arm64 AVD for FULL-FIDELITY testing — the emulator emulates arm64
  # wholesale (no libhoudini translation, unlike the Waydroid path). Slow on
  # first boot. Data-driven from build.json::emulator. Once up it registers as
  # an adb device, so `./build.sh ship` (or dev) installs straight into it —
  # same code path as a USB phone.
  local avd img device
  avd="$(_release_var '.emulator.avd_name')"
  img="$(_release_var '.emulator.system_image')"
  device="$(_release_var '.emulator.device')"
  [ -n "$avd" ] || { errlog "build.json .emulator.avd_name missing"; exit 1; }
  [ -n "$img" ] || { errlog "build.json .emulator.system_image missing"; exit 1; }

  # Create the AVD once (idempotent). avdmanager prompts for a custom hardware
  # profile → answer "no".
  if ! in_nix_emulator avdmanager list avd 2>/dev/null | grep -q "Name: $avd"; then
    log "Creating AVD '$avd' ($img${device:+, device=$device})"
    if [ -n "$device" ]; then
      printf 'no\n' | in_nix_emulator avdmanager create avd -n "$avd" -k "$img" --device "$device" --force
    else
      printf 'no\n' | in_nix_emulator avdmanager create avd -n "$avd" -k "$img" --force
    fi
  fi

  # boot_args are data-driven (build.json::emulator.boot_args).
  local boot_args=()
  mapfile -t boot_args < <(prefer_host jq -r '.emulator.boot_args[]? // empty' "$SCRIPT_DIR/build.json")

  log "Booting emulator '$avd' (arm64 — software-emulated; first boot is slow)"
  log "  → in another shell: ./build.sh ship   (build + adb install into it)"
  in_nix_emulator emulator -avd "$avd" "${boot_args[@]}" "$@"
}

# ── data-driven release helpers ────────────────────────────────────────
# All registry / tag / asset config lives in build.json::release. Nothing
# hardcoded here — pure interpolation. {sha} and {version_name} are the
# only template variables.
_release_var() {
  prefer_host jq -r "$1 // empty" "$SCRIPT_DIR/build.json"
}

# ── ABI variant helpers ────────────────────────────────────────────────
# SUPERAPP_VARIANT (env) selects a release.variants[] entry. Unset = arm64
# default → every helper falls back to the legacy single-variant keys, so
# the arm64 path is byte-identical to before. _variant_field reads one
# field off the selected variant (empty when unset / not found).
_variant_field() {
  local v="${SUPERAPP_VARIANT:-}"
  [ -z "$v" ] && return 0
  prefer_host jq -r --arg v "$v" \
    '(.release.variants[]? | select(.id==$v) | '"$1"') // empty' "$SCRIPT_DIR/build.json"
}

# dist/ artifact filename for the active variant (default: legacy debug key).
_variant_artifact() {
  local n; n="$(_variant_field '.artifact_debug')"
  [ -n "$n" ] && { echo "$n"; return; }
  _release_var '.release.artifact.debug'
}

# GitHub-release asset filename for the active variant.
_variant_gh_asset() {
  local n; n="$(_variant_field '.gh_asset')"
  [ -n "$n" ] && { echo "$n"; return; }
  _resolve_template "$(_release_var '.release.gh_release.asset_name')"
}

# GHCR tag suffix for the active variant ("" for arm64).
_variant_tag_suffix() { _variant_field '.ghcr_tag_suffix'; }

# Export SUPERAPP_ABIS (CSV) for gradle from the active variant. No-op when
# unset → gradle reads build.json::android.abi_filters.
_export_variant_abis() {
  # NOTE: must end with a TRUE status. Called bare in step_build under
  # `set -e`; a trailing `[ -n "$csv" ] && {…}` returns 1 on the default
  # (no-variant) path where csv is empty → aborts the build. Use an if-block.
  local csv; csv="$(_variant_field '.abis | join(",")')"
  if [ -n "$csv" ]; then
    export SUPERAPP_ABIS="$csv"
    log "Variant ${SUPERAPP_VARIANT:-}: ABIs=$csv"
  fi
  return 0
}

_resolve_template() {
  # Expand {sha} → GITHUB_SHA[:8] (or git rev-parse --short=8), {version_name} → build.json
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

  # Active-variant artifact first (x86_64 build only produces that one),
  # then release, then legacy debug.
  if   [ -f "$DIST_DIR/$(_variant_artifact)" ]; then
    artifact="$DIST_DIR/$(_variant_artifact)"
  elif [ -f "$DIST_DIR/$(_release_var '.release.artifact.release')" ]; then
    artifact="$DIST_DIR/$(_release_var '.release.artifact.release')"
  elif [ -f "$DIST_DIR/$(_release_var '.release.artifact.debug')" ]; then
    artifact="$DIST_DIR/$(_release_var '.release.artifact.debug')"
  else
    errlog "oras-push: no APK found in $DIST_DIR — run build/release first"; exit 1
  fi

  # ORAS rejects absolute file paths (artifact name = path → leaks host
  # filesystem). Push from the artifact's dir using only the basename.
  # #2104 the built APK's merged manifest against its Perms page (fails the publish on a mismatch)
  sh "$(dirname "${BASH_SOURCE[0]}")/../1_cicd/src/scripts/cloud-android-apk-perms-check.sh" "$artifact" || exit 1
  local artifact_dir artifact_name
  artifact_dir="$(dirname "$artifact")"
  artifact_name="$(basename "$artifact")"

  # Code-identity stamp (short git sha; matches BuildConfig.GIT_SHORT_SHA) so the
  # in-app updater skips an identical-code rebuild instead of prompting.
  local rev
  rev="${GITHUB_SHA:-$(prefer_host git -C "$SCRIPT_DIR" rev-parse HEAD 2>/dev/null || echo unknown)}"
  rev="${rev:0:8}"

  # Iterate templated tags from build.json (data-driven, NO hardcoded list).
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
    # Append the variant's GHCR tag suffix ("" for arm64) so x86_64 lands
    # on :latest-x86_64 / :sha-<sha>-x86_64 / :v<ver>-x86_64.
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
  # Pull APK from GHCR via curl + OCI HTTP API (no oras binary needed).
  # Public packages: anonymous bearer token from ghcr.io/token works.
  # All registry/namespace/image come from build.json::release.ghcr.
  # Optional 2nd arg: tag (default from release.phone_install.default_tag).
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
  asset_title="$(jq -r '.layers[0].annotations["org.opencontainers.image.title"] // "superapp.apk"' <<<"$manifest")"
  [ -n "$digest" ] && [ "$digest" != "null" ] || { errlog "manifest has no layers"; exit 1; }

  local out="$DIST_DIR/$asset_title"
  log "  pulling $digest ($size bytes) → $out"
  curl -sfL -H "Authorization: Bearer $token" \
    "https://$registry/v2/$repo/blobs/$digest" -o "$out"

  # Verify digest matches what the manifest claimed.
  local got_sha
  got_sha="$(sha256sum "$out" | cut -d' ' -f1)"
  if [ "sha256:$got_sha" != "$digest" ]; then
    errlog "digest mismatch — got sha256:$got_sha, expected $digest"
    exit 1
  fi
  log "  ✓ $out (sha256:$got_sha)"
}

step_phone_install() {
  # Pull APK + copy to a target dir an Android file manager can see.
  # target_dir from build.json::release.phone_install; override via PHONE_TARGET env.
  step_oras_pull "$@"

  local target_dir asset_name src
  target_dir="${PHONE_TARGET:-$(_release_var '.release.phone_install.target_dir')}"
  # Expand ~ manually — jq returns the literal "~/...".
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

# Write "<f>.sha256" next to [f] — a bare 64-char lowercase hex digest, the
# exact form Fleet.kt's releaseSha256() reads. See the "IDENTITY FIRST" note
# on Fleet.releaseStatus() for the 2026-08-30 incident this exists to close:
# several builds landed on the identical byte SIZE with different content,
# so a size-only compare told the store "no update" forever. The digest is
# the only thing that can tell two same-size builds apart.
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

# Assert release [tag] actually holds [f]'s asset AND its ".sha256" sidecar,
# and that the remote asset size matches the local file. HARD FAILS (exit 1)
# on any mismatch — the original bug survived precisely because a skipped or
# stale upload was silent. Never trust "the upload command didn't error";
# read the release back and check.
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
  # AND THE BYTES, NOT JUST HOW MANY. Size is not identity: on 2026-08-30
  # several different builds of this app all landed on exactly 32,012,393
  # bytes, which is the same reason Fleet.releaseStatus stopped trusting size.
  # The sidecar we just uploaded is what the app reads to decide "is this the
  # build I already have", so read back THAT, from the release, and hold it to
  # the file on disk. A --clobber that quietly kept the old asset now fails
  # here instead of shipping a stale APK under a fresh commit's name.
  local remote_sha local_sha
  remote_sha="$(in_nix gh release view "$tag" --json assets \
                  --jq ".assets[] | select(.name==\"$name.sha256\") | .url" \
                | xargs -r curl -fsSL | tr -d '\r' | awk '{print $1}')"
  local_sha="$(sha256sum "$f" | awk '{print $1}')"
  if [ "$remote_sha" != "$local_sha" ]; then
    errlog "gh-release: published $name on $tag is NOT what this run built (release sha256=${remote_sha:-unreadable}, local sha256=$local_sha) — refusing to report a ship that did not happen"
    exit 1
  fi
  log "gh-release: verified $name on $tag = $local_sha"
}

# Sidecar + upload + hard-verify, in one call, for uploading [f] into an
# already-existing release [tag] (`gh release upload`, which needs the
# release to exist — use _sha256_sidecar directly when the asset instead
# rides along with `gh release create`).
_publish_release_asset() {
  local tag="$1" f="$2"
  _sha256_sidecar "$f"
  in_nix sh "${GITHUB_WORKSPACE:-$(git -C "$SCRIPT_DIR" rev-parse --show-toplevel)}/1_cicd/dist/scripts/cloud-android-release-swap.sh" "$tag" "$f" "$f.sha256"
  _verify_release_asset "$tag" "$f"
}

step_gh_release() {
  local enabled draft prerelease notes asset_tmpl asset rolling_tag
  enabled="$(_release_var '.release.gh_release.enabled')"
  [ "$enabled" = "true" ] || { log "gh-release: enabled=false — skip"; return 0; }

  draft="$(_release_var '.release.gh_release.draft')"
  prerelease="$(_release_var '.release.gh_release.prerelease')"
  notes="$(_release_var '.release.gh_release.generate_release_notes')"
  asset_tmpl="$(_release_var '.release.gh_release.asset_name')"
  # Variant's asset filename (falls back to the resolved default asset_name).
  asset="$(_variant_gh_asset)"
  rolling_tag="$(_release_var '.release.gh_release.rolling_tag')"

  # Stage asset with the requested filename. Prefer the release-variant
  # APK when present; fall back to the debug variant (CI's main-push
  # build is debug). Skip the cp when source == destination — happens
  # when asset_name equals one of the artifact filenames (e.g. rolling
  # mode where we set asset_name="Cloud-SuperApp.apk" matching the debug
  # artifact name directly).
  local src_variant="$DIST_DIR/$(_variant_artifact)"
  local src_release="$DIST_DIR/$(_release_var '.release.artifact.release')"
  local src_debug="$DIST_DIR/$(_release_var '.release.artifact.debug')"
  local dst="$DIST_DIR/$asset"
  # Active-variant APK first (x86_64 only produces that), then release, then
  # legacy debug. The cp is skipped when source == destination (the common
  # case: asset_name already equals the artifact filename).
  if   [ -f "$src_variant" ] && [ "$src_variant" != "$dst" ]; then cp "$src_variant" "$dst"
  elif [ -f "$src_release" ] && [ "$src_release" != "$dst" ]; then cp "$src_release" "$dst"
  elif [ -f "$src_debug"   ] && [ "$src_debug"   != "$dst" ]; then cp "$src_debug"   "$dst"
  fi
  [ -f "$dst" ] || { errlog "gh-release: staged asset $dst missing — no APK in $DIST_DIR?"; exit 1; }

  # ─── Rolling release (mode B) ───────────────────────────────────────
  # When release.gh_release.rolling_tag is set, the engine publishes
  # the APK to a SINGLE GitHub Release with that tag, overwriting any
  # existing asset (--clobber). This is what the ship workflow runs on
  # every main push so /releases/download/<rolling_tag>/<asset_name> is a
  # permanent download URL the linktree footer can link to. Name the tag
  # explicitly like that: /releases/latest/download/<asset_name> is GitHub's
  # "whichever release is newest" route, not this release, and every per-app
  # tagged release published here steals it — see data/regen.sh.
  if [ -n "$rolling_tag" ] && [ "$rolling_tag" != "null" ]; then
    log "gh-release: rolling mode — tag=$rolling_tag ← $asset"
    # Create the release iff it doesn't exist yet (idempotent). Note
    # `gh release view` exits 1 when missing — that's our signal.
    if ! in_nix gh release view "$rolling_tag" >/dev/null 2>&1; then
      local create_flags=("$rolling_tag" --title "$rolling_tag" --target "${GITHUB_SHA:-main}" --notes "Rolling release — overwritten on every main push." --latest)
      [ "$draft" = "true" ]      && create_flags+=(--draft)
      [ "$prerelease" = "true" ] && create_flags+=(--prerelease)
      # LOSING THE CREATE RACE IS NOT A FAILURE. view-then-create is not
      # atomic, and every ship in this repo races for the same rolling tag:
      # both matrix ABIs run this step, and concurrent workflows do too. The
      # losers get "a release with the same tag name already exists: latest"
      # and — under `set -e` — died right here, BEFORE the upload below, so a
      # ship that had already built a perfectly good APK published nothing.
      #
      # The postcondition we need is "the release exists", not "we are the one
      # who made it". Re-read it; only a create failure that leaves no release
      # behind is fatal.
      if ! in_nix gh release create "${create_flags[@]}"; then
        if in_nix gh release view "$rolling_tag" >/dev/null 2>&1; then
          log "gh-release: lost the create race for $rolling_tag — it exists now, uploading into it"
        else
          errlog "gh-release: could not create $rolling_tag and it does not exist — nothing to upload into"
          exit 1
        fi
      fi
    fi
    # Overwrite the asset on every run.
    _publish_release_asset "$rolling_tag" "$DIST_DIR/$asset"
    # Re-affirm the Latest flag every run — GH unmarks it when another
    # release is published (or sometimes after a sibling release is
    # deleted), and /releases/latest/ depends on it. Idempotent.
    in_nix gh release edit "$rolling_tag" --latest >/dev/null 2>&1 || true
  fi

  # ─── Per-tag immutable release (legacy mode) ────────────────────────
  # Still publish a tag-named release when invoked under a tag push, so
  # the legacy aa_cloud-superapp-vN.N.N tags keep producing pinned
  # releases. Rolling mode above runs in addition to this, not instead.
  #
  # Gate on GITHUB_REF (full "refs/tags/..." or "refs/heads/...") rather
  # than GITHUB_REF_NAME — GitHub Actions sets GITHUB_REF_NAME as a
  # default-env var the runner re-injects even when a step's env block
  # tries to clear it with an empty string, so it would always read
  # "main" on a main-branch push and falsely trigger this branch. Once
  # we know it's a tag push from GITHUB_REF, GITHUB_REF_NAME holds the
  # short tag name we want to use.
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

# ─── Sync the QR manifest from the front/linktree project ──
# #1562 the QR manifest (personal contact data, tier 1) is NO LONGER an APK asset: Cloud Wallet reads it at runtime from Cloud Account
# (dataset personal/qrcodes). The linktree project still owns the source; this command refreshes the PRIVATE served copy,
# cloud-me-pvt-configs fleet-data/1/personal/qrcodes.json (schemaVersion added), from the local front clone. It MERGES: #2515 `ids` and
# `idFields` live only in the served copy and survive the refresh (test: 1_cicd/src/scripts/test/sync-qrcodes.test.sh).
# One knob each: FRONT_REPO and CONFIGS_REPO (default sibling paths). Idempotent; the diff is left in that repo's `git status`.
step_sync_qrcodes() {
  local src="${FRONT_REPO:-$HOME/git/front-diegonmarcos}/a-Portals/linktree/src/typescript/qrcode/qrcodes.json"
  local dst="${CONFIGS_REPO:-$HOME/git/cloud-me-pvt-configs}/fleet-data/1/personal/qrcodes.json"
  [ -f "$src" ] || { errlog "sync-qrcodes: source not found: $src (set FRONT_REPO if your front clone lives elsewhere)"; exit 1; }
  [ -d "$(dirname "$dst")" ] || { errlog "sync-qrcodes: private target dir not found: $(dirname "$dst") (set CONFIGS_REPO)"; exit 1; }
  python3 - "$src" "$dst" <<'PY'
import json, os, sys
d = json.load(open(sys.argv[1], encoding="utf-8"))
d["schemaVersion"] = 1
# a served copy that cannot be read stops here: overwriting it would lose what only it holds
old = json.load(open(sys.argv[2], encoding="utf-8")) if os.path.exists(sys.argv[2]) else {}
keep = ("ids", "idFields")
out = {k: d[k] if k in d else old[k] for k in ["schemaVersion", *old, *d] if k in d or k in keep}
open(sys.argv[2], "w", encoding="utf-8").write(json.dumps(out, indent=2, ensure_ascii=False) + "\n")
PY
  log "sync-qrcodes: $(basename "$dst") ← $src ($(wc -c < "$dst") B)"
  log "  review with: git -C \"$(dirname "$dst")\" diff -- qrcodes.json"
}

# ─── Sync the WireGuard tunnel engine from ac_net-wireguard ─────────
# Cherry-picks the embeddable `tunnel/` module of upstream
# wireguard-android (https://github.com/WireGuard/wireguard-android,
# Apache-2.0) into libs/net/. The upstream clone lives at
# ${ANDROID_REPO:-$HOME/git/cloud-u-android}/ac_net-wireguard/ (gitignored per the
# ac_*-*/ workspace-clone convention); this command copies a fixed
# include-list into the in-tree gradle module so CI can build the
# native libwg-go.so + libwg.so + libwg-quick.so without the sibling
# clone being present.
#
# Idempotent — rsync --delete on the destinations, so a fresh upstream
# pull → one `./build.sh sync-net` → clear `git diff` for review.
step_sync_net() {
  local upstream="${ANDROID_REPO:-$HOME/git/cloud-u-android}/ac_net-wireguard/tunnel"
  local dst="$LIBS_DIR/net"
  [ -d "$upstream" ] || { errlog "sync-net: upstream not found: $upstream (clone https://github.com/WireGuard/wireguard-android.git there, or set ANDROID_REPO=)"; exit 1; }
  command -v rsync >/dev/null 2>&1 || { errlog "sync-net: rsync required (in nix-shell: nix shell nixpkgs#rsync)"; exit 1; }

  mkdir -p "$dst/src/main/java" "$dst/src/main/cpp"

  # Java sources: package roots com.wireguard.{android.backend,
  # android.util, config, crypto, util}. Mirror in full EXCEPT the
  # rooted-Android backend trio:
  #   • WgQuickBackend.java — depends on the missing wireguard-tools
  #     submodule + a libwg.so we don't build.
  #   • RootShell.java      — invokes `su`; only used by WgQuickBackend.
  #   • ToolsInstaller.java — installs wg/wg-quick binaries to /system;
  #     also rooted-only.
  # SuperApp targets unrooted Android via GoBackend only.
  # Exclude rules MUST come before include rules (rsync uses
  # first-matching-rule precedence). --delete-excluded so stale copies
  # of excluded files in the destination get removed (default --delete
  # treats excluded files as protected on both sides). No local-only
  # java is kept under this tree, so wiping excluded dest paths is safe.
  rsync -a --delete --delete-excluded \
    --exclude="WgQuickBackend.java" \
    --exclude="RootShell.java" \
    --exclude="ToolsInstaller.java" \
    --include="*/" --include="*.java" --exclude="*" \
    "$upstream/src/main/java/" "$dst/src/main/java/"

  # AndroidManifest declares GoBackend\$VpnService + BIND_VPN_SERVICE.
  # Manifest-merger pulls it into the app at build time.
  cp "$upstream/src/main/AndroidManifest.xml" "$dst/src/main/AndroidManifest.xml"

  # Native build chain — only what libwg-go.so needs:
  #   libwg-go/  (Go userspace + Makefile + go.mod/go.sum)
  #   ndk-compat (compat shim the Makefile-built Go wrapper links to)
  # Excludes:
  #   wireguard-tools/ (empty upstream submodule; rooted-backend only)
  #   elf-cleaner/     (empty; post-process for libwg.so/libwg-quick.so)
  #   CMakeLists.txt   (upstream's references the missing dirs — we
  #                     ship our own slim version, kept verbatim across
  #                     resyncs, that only builds libwg-go.so).
  rsync -a --delete \
    --include="libwg-go/" --include="libwg-go/*" \
    --include="ndk-compat/" --include="ndk-compat/*" \
    --exclude="*" \
    "$upstream/tools/" "$dst/src/main/cpp/"

  log "sync-net: libs/net populated from $(realpath --relative-to="$SCRIPT_DIR" "$upstream" 2>/dev/null || echo "$upstream")"
  log "  java     : $(find "$dst/src/main/java" -name '*.java' | wc -l) file(s)"
  log "  cpp/tools: $(find "$dst/src/main/cpp" -type f | wc -l) file(s)"
  log "  review with: git -C $SCRIPT_DIR status -s -- libs/net/"
}

# REFERENCE-ONLY sync for libs:firewall. Unlike sync-net, this does NOT
# vendor or rsync any upstream code: v1's libs/firewall is original,
# clean-room code. This just materialises (or updates) the RethinkDNS
# reference clone next to the other ac_* upstream mirrors so you can
# browse and hand-cherry-pick its DNS / firestack engine into
# libs/firewall later. Registered in build.json::upstreams.firewall.
step_sync_firewall() {
  local ref="${ANDROID_REPO:-$HOME/git/cloud-u-android}/ac_net-rethinkdns"
  local url="https://github.com/celzero/rethink-app.git"
  command -v git >/dev/null 2>&1 || { errlog "sync-firewall: git is required"; exit 1; }
  if [ -d "$ref/.git" ]; then
    log "sync-firewall: updating RethinkDNS reference clone: $ref"
    git -C "$ref" fetch --depth 1 origin && git -C "$ref" reset --hard origin/HEAD
  else
    log "sync-firewall: cloning RethinkDNS reference (Apache-2.0): $ref"
    git clone --depth 1 "$url" "$ref"
  fi
  log "sync-firewall: REFERENCE ONLY — nothing vendored into libs/firewall (clean-room v1)."
  log "  cherry-pick targets: DNS (DoH/DoT/DNSCrypt), per-connection tracker, firestack WG proxy."
  log "  browse: $ref"
}

# ── firestack netstack AAR (Phase 2) ────────────────────────────────────
# `sync-firestack` USED TO BE HERE AND IS DELIBERATELY GONE.
#
# It ran `git clone --branch n2 https://github.com/celzero/firestack.git` into
# ab_cloud-libs-shared/libs/firewall/firestack, and `git reset --hard
# FETCH_HEAD` over it on every later call. The owner's ruling is that firestack
# "should not be a fork but a clone" — copied in ONCE, owned outright, edited
# directly, never tracking upstream again — which is the fleet's rule already
# applied to the keyboard and to Cloud Office. A step whose job is to overwrite
# the owned tree with somebody else's branch is the opposite of owning it, and
# `reset --hard` would have destroyed our own patches without asking. The
# `repo` and `ref` keys it read are gone from build.json with it.
#
# The tree is ours now. To change firestack, edit
# ab_cloud-libs-shared/libs/firewall/firestack/ directly, as you would any
# other source in this repository. The MPL-2.0 LICENSE and celzero's copyright
# stay exactly where they are: cloning gives us the working copy, not the
# copyright.
#
#   firestack         : build the aar from our own source (self-downloaded
#                       pinned Go → make → gomobile bind). NOT on the APK path.
#   firestack-publish : build it and publish it as the pinned artifact the APK
#                       consumes — ab_cloud-libs-shared/libs/firewall/publish-firestack.sh

# Vendor the status-bar Line 0 animated pets from KartikLabhshetwar/zoomies
# (sprites CC BY-ND 4.0 — used UNMODIFIED + credited). DATA-DRIVEN: reads which
# animal/variant each tool uses from build.json::status_pets.tools and copies
# exactly those 4-gait GIFs into app/src/main/assets/zoomies/. Adding/retuning
# a pet = edit build.json + re-run this; no hardcoded animal list in the engine.
# Upstream clone lives at ${ANDROID_REPO:-$HOME/git/cloud-u-android}/ac_zoomies-pets/
# (gitignored sibling, ac_*-* convention).
step_sync_zoomies() {
  local upstream="${ANDROID_REPO:-$HOME/git/cloud-u-android}/ac_zoomies-pets/Sources/Zoomies/Pets"
  local dst="$SCRIPT_DIR/app/src/main/assets/zoomies"
  local bj="$SCRIPT_DIR/build.json"
  [ -d "$upstream" ] || { errlog "sync-zoomies: upstream not found: $upstream (clone https://github.com/KartikLabhshetwar/zoomies to ${ANDROID_REPO:-$HOME/git/cloud-u-android}/ac_zoomies-pets, or set ANDROID_REPO=)"; exit 1; }
  command -v jq >/dev/null 2>&1 || { errlog "sync-zoomies: jq required"; exit 1; }

  rm -rf "$dst"; mkdir -p "$dst"
  local gaits; gaits=$(jq -r '.status_pets.gaits[]' "$bj")
  local n=0 miss=0
  # Unique animal/variant pairs referenced by the data — copy only those.
  while IFS=' ' read -r animal variant; do
    [ -n "$animal" ] || continue
    mkdir -p "$dst/$animal"
    local got=0
    for g in $gaits; do
      local src="$upstream/$animal/${variant}_${g}.gif"
      if [ -f "$src" ]; then
        cp -f "$src" "$dst/$animal/${variant}_${g}.gif"; n=$((n+1)); got=$((got+1))
      else
        # Not fatal — some animals ship fewer gaits (e.g. skeleton has no
        # walk_fast). The renderer (PetStrengthView.resolvePath) falls back to
        # an available gait, and bool pets only ever use idle/run.
        log "sync-zoomies: note — no '${g}' gait for $animal/$variant (renderer falls back)"
      fi
    done
    [ "$got" -gt 0 ] || { errlog "sync-zoomies: $animal/$variant has NO gait GIFs (unknown animal/variant)"; miss=$((miss+1)); }
  done < <(jq -r '.status_pets.tools | to_entries[] | "\(.value.animal) \(.value.variant)"' "$bj" | sort -u)

  # Attribution — CC BY-ND requires credit. Ship the upstream CREDITS verbatim.
  [ -f "$upstream/CREDITS.txt" ] && cp -f "$upstream/CREDITS.txt" "$dst/CREDITS.txt"

  log "sync-zoomies: $n GIF(s) → app/src/main/assets/zoomies/ ($miss missing)"
  log "  review with: git -C $SCRIPT_DIR status -s -- app/src/main/assets/zoomies/"
  [ "$miss" -eq 0 ] || { errlog "sync-zoomies: $miss unknown animal/variant pair(s) — fix build.json::status_pets or the clone"; exit 1; }
}

# Vendor keyboard dictionaries into libs/keyboard/dicts-data/. The keyboard tree
# already ships main_<locale>.dict (word suggestions); this ADDS emoji_<locale>.dict
# (emoji search) — and any other data-driven type — so each language has full
# features. DATA-DRIVEN from build.json::keyboard_dicts (locales[] × types[].{type,dir}).
# ADDITIVE (no --delete). Upstream clone:
# ${ANDROID_REPO:-$HOME/git/cloud-u-android}/ac_keyboard-dicts (codeberg.org/Helium314/aosp-dictionaries).
step_sync_keyboard_dicts() {
  local upstream="${ANDROID_REPO:-$HOME/git/cloud-u-android}/ac_keyboard-dicts"
  local dst="$LIBS_DIR/keyboard/dicts-data"  # OUT of the asset tree: only the companion bundles these; cloud-keyboard reads them at runtime
  local bj="$SCRIPT_DIR/build.json"
  [ -d "$upstream" ] || { errlog "sync-keyboard-dicts: upstream not found: $upstream (clone https://codeberg.org/Helium314/aosp-dictionaries to ${ANDROID_REPO:-$HOME/git/cloud-u-android}/ac_keyboard-dicts, or set ANDROID_REPO=)"; exit 1; }
  command -v jq >/dev/null 2>&1 || { errlog "sync-keyboard-dicts: jq required"; exit 1; }

  mkdir -p "$dst"
  local locales; locales=$(jq -r '.keyboard_dicts.locales[]' "$bj")
  local n=0 miss=0
  while IFS=' ' read -r type dir; do
    [ -n "$type" ] || continue
    for l in $locales; do
      local src="$upstream/$dir/${type}_${l}.dict"
      if [ -f "$src" ]; then
        cp -f "$src" "$dst/${type}_${l}.dict"; n=$((n+1))
      else
        errlog "sync-keyboard-dicts: missing ${type}_${l}.dict in $dir"; miss=$((miss+1))
      fi
    done
  done < <(jq -r '.keyboard_dicts.types[] | "\(.type) \(.dir)"' "$bj")

  log "sync-keyboard-dicts: $n dict(s) → libs/keyboard/dicts-data/ ($miss missing). ADDITIVE."
  log "  NOTE: ab_cloud-libs-shared/keyboard-engines bundles these via assets.srcDirs; cloud-keyboard extracts from the companion at runtime."
  log "  review with: git -C $SCRIPT_DIR status -s -- libs/keyboard/dicts-data/"
  [ "$miss" -eq 0 ] || { errlog "sync-keyboard-dicts: $miss dict(s) missing — fix build.json::keyboard_dicts or update the clone"; exit 1; }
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
  sync-qrcodes) step_sync_qrcodes ;;
  sync-net)     step_sync_net ;;
  sync-firewall) step_sync_firewall ;;
  firestack)     step_firestack ;;
  firestack-publish) in_nix bash "$LIBS_DIR/firewall/publish-firestack.sh" "$@" ;;
  sync-zoomies) step_sync_zoomies ;;
  sync-keyboard-dicts) step_sync_keyboard_dicts ;;
  help|*)
    sed -n '2,/^set -euo/p' "$0" | sed 's/^# *//; /^set/d; /^$/d'
    ;;
esac
