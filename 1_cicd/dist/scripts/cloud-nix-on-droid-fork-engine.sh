# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-nix-on-droid-fork-engine.sh ───
#!/usr/bin/env bash
# ╔══════════════════════════════════════════════════════════════════╗
# ║ Cloud Nix-on-Droid — Build Dispatcher                                    ║
# ║ Constellation of forked comms APKs + a thin hub APK. The hub is   ║
# ║ an in-tree gradle module; the three forks are pinned-upstream +   ║
# ║ patch-series, materialized into gitignored tracker clones.        ║
# ║ All toolchain comes from flake.nix — never assume host has it.    ║
# ║                                                                  ║
# ║ Commands:                                                        ║
# ║   build            gradle :hub:assembleDebug → dist/<artifact>    ║
# ║   release          gradle :hub:assembleRelease                    ║
# ║   dev              install hub on connected device (adb)          ║
# ║   test             gradle :hub:test (JVM unit)                    ║
# ║   instrument       gradle :hub:connectedAndroidTest (needs device)║
# ║   lint             gradle :hub:lint                               ║
# ║   clean            gradle clean + rm -rf dist/                    ║
# ║   shell            enter Nix devShell                            ║
# ║   ship             build + side-load hub via adb                 ║
# ║   verify-contract  validate contract/comms-ipc-v1.json vs schema  ║
# ║   bundle-forks     embed published fork APKs into hub assets/      ║
# ║   materialize-fork <key>  clone upstream@pin → tracker + patches  ║
# ║   build-fork <key>        fork's own gradlew + constellation sign ║
# ║   publish-fork <key>      oras push fork APK → ghcr fork image    ║
# ║   oras-push / oras-pull / phone-install   GHCR distribution (hub) ║
# ║   gh-release       publish hub APK to a rolling GitHub Release    ║
# ║   gh-release-fork <key>   fork APK → same rolling GitHub Release   ║
# ║                                                                  ║
# ║ NEVER bypass this script for build operations.                    ║
# ╚══════════════════════════════════════════════════════════════════╝
#
# GENERAL-PURPOSE NOTE (2026-07-26): this engine now serves TWO app shapes,
# selected purely from build.json data (never from app name):
#   - hub+forks constellations (mail/chat/dialer/matrix): build.json has NO
#     top-level "mode" key → all steps take the original hub-coupled path
#     (gradle :hub:*, hub/build/outputs/apk/..., bundle-forks, verify-contract)
#     unchanged.
#   - hub-less single-fork apps (media-center, and future ones): build.json
#     sets top-level "mode": "single-app". The single entry under
#     build.json::forks.<key> is built directly via the existing
#     step_build_fork machinery — no hub module, no bundle-forks, no IPC
#     contract.
#
# SPLIT (2026-07-30): this used to be one shared cloud-comms-fork-engine.sh
# symlinked from all 4 ac_cloud-* build.sh entrypoints. Per-app copies now —
# no more consolidated filename. Logic is identical across the 4 copies
# (still 100% data-driven from each app's own build.json); only this
# header + the invoking symlink differ.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
DIST_DIR="$SCRIPT_DIR/dist"
CMD="${1:-help}"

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

# Every gradle call goes through `nix develop` for a reproducible toolchain.
# BYPASS_NIX=1 uses host tools (IDE / dev only — never CI).
in_nix() {
  if [ "${BYPASS_NIX:-0}" = "1" ]; then
    "$@"
  else
    command -v nix >/dev/null 2>&1 || { errlog "nix not on PATH; install nix or set BYPASS_NIX=1"; exit 1; }
    nix develop "$SCRIPT_DIR" --command "$@"
  fi
}

# Lightweight metadata tools (jq/git) don't need the Android devShell — prefer
# the host binary when present, fall back to nix.
prefer_host() {
  if command -v "$1" >/dev/null 2>&1; then "$@"; else in_nix "$@"; fi
}

_json() { prefer_host jq -r "$1 // empty" "$SCRIPT_DIR/build.json"; }

# Fork-scoped read. ALWAYS use this rather than interpolating the fork key
# into a jq path via _json —
# a fork key containing a hyphen (e.g. "media-center") is parsed by jq as
# subtraction when interpolated into a path, yielding
#     jq: error: center/0 is not defined
# Passing the key as DATA (--arg) and indexing with brackets makes any key
# safe, and closes a shell->jq injection path.
#   _fork_json "$key" '.build.gradle_task'
#   _fork_json "$key" ''                    # the whole fork object
# ── ABI variant helpers ────────────────────────────────────────────────
# Ported VERBATIM from the standard app engine (ac_c3-watchdog/build.sh),
# contract and key names unchanged. The forks are built per ABI like every
# other app in the constellation, and release.variants[] is how every other app
# already declares that — so this engine learns to read the existing shape
# rather than gaining a vocabulary of its own.
#
# CLOUDNAV_VARIANT (env) selects a release.variants[] entry. Unset → every
# helper falls back to the single-variant keys, so a fork that declares no
# variants behaves exactly as before.
_variant_field() {
  local v="${CLOUDNAV_VARIANT:-}"
  [ -z "$v" ] && return 0
  prefer_host jq -r --arg v "$v" \
    '(.release.variants[]? | select(.id==$v) | '"$1"') // empty' "$SCRIPT_DIR/build.json"
}

_variant_gh_asset() {
  local n; n="$(_variant_field '.gh_asset')"
  [ -n "$n" ] && { echo "$n"; return; }
  _json '.release.gh_release.asset_name'
}

# Export CLOUDNAV_ABIS (CSV) for gradle from the active variant. No-op when
# unset → gradle reads whatever the fork's own build.gradle defaults to.
_export_variant_abis() {
  local csv; csv="$(_variant_field '.abis | join(",")')"
  if [ -n "$csv" ]; then
    export CLOUDNAV_ABIS="$csv"
    log "Variant ${CLOUDNAV_VARIANT:-}: ABIs=$csv"
  fi
  return 0
}

# ── Companion assets (#628) ─────────────────────────────────────────────
# A companion is a SECOND APK this app publishes BESIDE its own, declared in
# build.json::release.companions[].
#
# WHY.  A payload a SIBLING app consumes at runtime — the two terminals' ~400 MB
# root filesystems — was published by #618 as a bare release asset. That fixed
# the real problem (a one-line app fix no longer shipped 400 MB) and created a
# new one: a bare asset has no package, no versionCode and no signature, so the
# constellation store could show a row for it and nothing more. #624 made the
# row; #628 makes it INSTALLABLE, by giving the payload its own signed,
# versioned APK that installs and updates through exactly the path every other
# fleet library uses. This is the engine half: one app, two published APKs.
#
# THE WHOLE POINT IS THE INDEPENDENT GATE.  A companion carrying 437 MB must NOT
# be rebuilt and re-uploaded because somebody fixed a line of app code — that
# regression is precisely what #618 removed, and reintroducing it here would
# undo the ticket that made this design necessary. So each companion is gated on
# ITS OWN declared inputs through cloud-android-publish-gate.sh's
# --asset/--paths-from mode: the same per-asset gating ab_cloud-libs-shared/
# lib-apks already uses for its 24 APKs, and the reason that mode exists. A
# companion whose declared inputs did not move is neither built nor published,
# while the app's own APK ships as usual.
#
# Declared shape — every field is data; this engine names none of it:
#   id          the companion's key (logs, and the gate's sidecar identity)
#   gradle_task the task that builds it, run in the fork's OWN tracker
#   apk_glob    where its APK lands inside that tracker
#   asset       published asset name; assets{<variant-id>} overrides per ABI
#   module_dir  the wrapper module whose gradle/manifest are the APK's own bytes;
#               the gate inputs are DERIVED: identity_files + module_dir (#796)
#   package     applicationId to assert on the built APK, when declared
#
# ZERO companions are declared today, so every loop below iterates nothing and
# both engines behave byte-for-byte as they did. That is deliberate (#628 Slice
# 1): the capability lands and is PROVEN first, and the payload moves into it
# in one reviewable commit afterwards. The proof is
# 1_cicd/src/scripts/test/test-fork-companion-assets.sh, registered by
# fork-engine-guard.yml — an inert capability with no tester is how #198 and
# #436 became fixes that never ran.
_companion_ids() {
  prefer_host jq -r '(.release.companions // [])[] | .id // empty' "$SCRIPT_DIR/build.json"
}

# Companion-scoped read. Same discipline as _fork_json and for the same reason
# (#368): the id travels as DATA (--arg) and is matched with ==, never
# interpolated into a jq path — `.companions.rootfs-termux` is arithmetic on two
# undefined functions, not a lookup, and jq exits 0 having resolved nothing.
_companion_json() {
  local id="$1" sub="${2:-}"
  prefer_host jq -r --arg i "$id" \
    "((.release.companions // [])[] | select(.id==\$i))${sub} // empty" "$SCRIPT_DIR/build.json"
}

# The published name for the ACTIVE variant: assets{<variant>} first, then the
# variant-neutral .asset. Mirrors _variant_gh_asset exactly, so the two ABI jobs
# of a per-ABI app cannot overwrite each other's companion on the release.
_companion_asset() {
  local id="$1" v="${CLOUDNAV_VARIANT:-}" n=""
  [ -n "$v" ] && n="$(prefer_host jq -r --arg i "$id" --arg v "$v" \
      '((.release.companions // [])[] | select(.id==$i) | .assets[$v]) // empty' \
      "$SCRIPT_DIR/build.json")"
  [ -n "$n" ] || n="$(_companion_json "$id" '.asset')"
  printf '%s' "$n"
}

# The gate's inputs, written to $1 — DERIVED, never declared a second time
# (#796). A companion's bytes are a function of exactly two things: the
# content-address declaration the fleet row is versioned by (fleet-lib.json's
# declared_in/at pointer → artifact.identity_files) and the APK wrapper module
# that packages them (module_dir: its gradle and manifest are bytes of the lib).
# The gate therefore reads those two and nothing else. The hand-kept paths_from
# this replaces was a second statement of the first half, and it drifted both
# ways: on 2026-10-03 termux gated on the whole of rootfs/, so ten edits to
# verify-rootfs.sh in thirty days each republished 437 MB that had not changed,
# and nixdroid gated on the whole of ab_cloud-terminal-store/. #786's guard rule
# ("paths_from covers identity_files") could only ever catch the narrow side.
# A declared paths_from is refused for the same reason a missing one used to be:
# a second declaration is one that can be wrong while the other is right.
_companion_paths_file() {
  local id="$1" out="$2"
  if [ -n "$(_companion_json "$id" '.paths_from')" ]; then
    errlog "companion[$id] declares release.companions[].paths_from — the gate's inputs are DERIVED from the content address (fleet-lib.json::declared_in/at → artifact.identity_files) plus module_dir; a hand-kept list is a second declaration of the same fact and it drifts (#796)"
    return 1
  fi
  local module_dir; module_dir="$(_companion_json "$id" '.module_dir')"
  if [ -z "$module_dir" ] || [ ! -d "$SCRIPT_DIR/$module_dir" ]; then
    errlog "companion[$id] declares no release.companions[].module_dir that exists under $SCRIPT_DIR — the wrapper module's gradle and manifest are bytes of the library APK, so they must gate it"
    return 1
  fi
  python3 - "$SCRIPT_DIR" "$id" "$module_dir" > "$out" <<'COMPANIONPATHS' || { errlog "companion[$id]: could not derive the gate's inputs (see above)"; return 1; }
import json, os, sys
app, cid, module_dir = sys.argv[1:4]
root = os.path.dirname(app)
decl_path = os.path.join(app, "fleet-lib.json")
try:
    decl = json.load(open(decl_path, encoding="utf-8"))
except (OSError, ValueError) as e:
    sys.exit("%s: unreadable (%s) — the companion's content address is reached through it" % (decl_path, e))
if decl.get("companion") != cid:
    sys.exit("%s names companion %r, not %r — no content address points at this companion" % (decl_path, decl.get("companion"), cid))
pointed = os.path.join(app, decl.get("declared_in") or "build.json")
blob = json.load(open(pointed, encoding="utf-8"))
for part in (decl.get("at") or "").split("."):
    blob = blob.get(part) if isinstance(blob, dict) else None
files = (blob or {}).get("identity_files") if isinstance(blob, dict) else None
if not files:
    sys.exit("%s::%s resolves to no artifact with identity_files — nothing addresses this companion's bytes" % (pointed, decl.get("at")))
paths = {os.path.relpath(os.path.normpath(os.path.join(app, rel)), root) for rel in files}
paths.add(os.path.relpath(os.path.join(app, module_dir), root))
print("\n".join(sorted(paths)))
COMPANIONPATHS
  [ -s "$out" ] || { errlog "companion[$id]: derived an empty input set — an identity of nothing never moves"; return 1; }
  return 0
}

# Did THIS companion's declared inputs move? 0 = build and publish it, 1 = skip.
# Delegates to the ONE publish gate; its answer is a step output, so it is read
# back from the file the gate writes. No gate on disk (a local checkout) means
# there is nothing to compare against and the answer is "build it".
_companion_should_publish() {
  local id="$1" asset="$2"
  local paths; paths="$(mktemp)"
  _companion_paths_file "$id" "$paths" || { rm -f "$paths"; exit 1; }
  local gate="$SCRIPT_DIR/../1_cicd/dist/scripts/cloud-android-publish-gate.sh"
  if [ ! -f "$gate" ]; then
    rm -f "$paths"
    log "companion[$id]: no publish gate at $gate — building"
    return 0
  fi
  local args=(check "$(basename "$SCRIPT_DIR")")
  [ -n "${CLOUDNAV_VARIANT:-}" ] && args+=("$CLOUDNAV_VARIANT")
  args+=(--asset "$asset" --paths-from "$paths")
  local out; out="$(mktemp)"
  ( cd "$SCRIPT_DIR/.." && GITHUB_OUTPUT="$out" sh "$gate" "${args[@]}" >&2 ) || true
  local skip; skip="$(awk -F= '$1=="skip"{print $2}' "$out" | tail -1)"
  rm -f "$paths" "$out"
  [ "$skip" = "true" ] && return 1
  return 0
}

# The identity sidecar that lets the NEXT run answer "unchanged". Without it the
# gate can never say skip and every run republishes — which is the regression,
# not a missing optimisation, so a failure to stamp is shouted about.
_companion_stamp() {
  local id="$1" asset="$2"
  local gate="$SCRIPT_DIR/../1_cicd/dist/scripts/cloud-android-publish-gate.sh"
  [ -f "$gate" ] || return 0
  local paths; paths="$(mktemp)"
  _companion_paths_file "$id" "$paths" || { rm -f "$paths"; exit 1; }
  local args=(stamp "$(basename "$SCRIPT_DIR")")
  [ -n "${CLOUDNAV_VARIANT:-}" ] && args+=("$CLOUDNAV_VARIANT")
  args+=(--asset "$asset" --paths-from "$paths")
  ( cd "$SCRIPT_DIR/.." && sh "$gate" "${args[@]}" ) \
    || errlog "companion[$id]: could not stamp $asset.source — the next run will republish it"
  rm -f "$paths"
}

# Build every declared companion whose inputs moved. Called from build-fork, so
# a companion is built by the same job, toolchain and keystore as the app's own
# APK and needs no second signing path.
_build_companions() {
  local key="$1" tracker dest id asset task glob pkg
  tracker="$(_fork_json "$key" ".tracker_dir")"
  dest="$SCRIPT_DIR/../$tracker"
  while IFS= read -r id; do
    [ -n "$id" ] || continue
    asset="$(_companion_asset "$id")"
    [ -n "$asset" ] || { errlog "companion[$id]: no asset name declared for variant ${CLOUDNAV_VARIANT:-<none>} (need .asset or .assets[\"${CLOUDNAV_VARIANT:-}\"])"; exit 1; }
    if ! _companion_should_publish "$id" "$asset"; then
      log "companion[$id]: $asset — declared inputs unchanged, NOT rebuilt (an app-code change must not republish it)"
      continue
    fi
    task="$(_companion_json "$id" '.gradle_task')"
    glob="$(_companion_json "$id" '.apk_glob')"
    [ -n "$task" ] || { errlog "companion[$id]: declares no .gradle_task — nothing builds it"; exit 1; }
    [ -n "$glob" ] || { errlog "companion[$id]: declares no .apk_glob — its APK could not be found"; exit 1; }
    [ -d "$dest" ] || { errlog "companion[$id]: fork '$key' not materialized at $dest"; exit 1; }
    _export_variant_abis
    log "companion[$id]: $tracker ./gradlew $task → $asset"
    ( cd "$dest" && chmod +x gradlew && in_nix ./gradlew --no-daemon "$task" )
    shopt -s nullglob globstar
    local apks=("$dest"/$glob)
    shopt -u nullglob globstar
    [ "${#apks[@]}" -ge 1 ] || { errlog "companion[$id]: no APK matched $glob"; exit 1; }
    mkdir -p "$DIST_DIR"
    cp "${apks[0]}" "$DIST_DIR/$asset"
    _enforce_signature "$DIST_DIR/$asset"
    pkg="$(_companion_json "$id" '.package')"
    [ -z "$pkg" ] || _assert_apk_identity "$key" "$DIST_DIR/$asset" "$pkg"
    log "companion[$id] → $DIST_DIR/$asset ($(wc -c <"$DIST_DIR/$asset") B)"
  done < <(_companion_ids)
}

# Publish every companion this job actually built. A companion missing from
# dist/ was skipped by its own gate, which is the mechanism working, so it is
# reported and stepped over rather than treated as a failure.
# #2178 (owner rule: every artifact built from a PUBLIC repo is PUBLIC on ghcr.io): the companion APK (cloud-lib-<id>) was
# only a release asset, so its fleet-declared GHCR image never existed and an anonymous registry fetch got 403. Push it to
# ghcr.io/<namespace>/cloud-lib-<id>, created with GITHUB_TOKEN (GHCR_CREATE_TOKEN) so the package links to THIS public repo
# and is born public, then _ghcr_gate_public proves an anonymous pull. The release asset above is the required channel, so a
# registry failure is reported loudly (anonymous-fetch tester + this log) and never fails the publish of the owner's APK.
_ghcr_push_companion() {
  local id="$1" asset="$2" registry namespace media_type image abi suffix ref
  registry="$(_json '.release.ghcr.registry')"; namespace="$(_json '.release.ghcr.namespace')"
  media_type="$(_json '.release.ghcr.media_type')"
  if [ -z "$registry" ] || [ -z "$namespace" ] || ! command -v oras >/dev/null 2>&1; then
    errlog "companion[$id]: GHCR push skipped (registry/namespace unset or oras not on PATH) - the registry channel stays empty"; return 0
  fi
  image="cloud-lib-$id"
  abi="${COMMS_BUNDLE_ABI:-arm64-v8a}"; suffix=""; [ "$abi" = "arm64-v8a" ] || suffix="-$abi"
  local creds=()
  if [ -n "${GHCR_CREATE_TOKEN:-}" ] && command -v gh >/dev/null 2>&1 \
     && ! gh api "/user/packages/container/${image}" >/dev/null 2>&1; then
    log "ghcr: ${image} does not exist - creating it with GITHUB_TOKEN so it inherits the repo"
    creds=(--username "${GITHUB_ACTOR:-diegonmarcos}" --password "${GHCR_CREATE_TOKEN}")
  fi
  ref="$registry/$namespace/$image:latest${suffix}"
  log "companion[$id]: oras push $ref"
  if ( cd "$DIST_DIR" && in_nix oras push "${creds[@]}" "$ref" "$asset:$media_type" --artifact-type "$media_type" ); then
    _ghcr_gate_public "$namespace" "$image" "latest${suffix}" "$registry"
  else
    errlog "companion[$id]: oras push $ref FAILED - the release asset is published, the registry channel is not"
  fi
  return 0
}

_publish_companions() {
  local key="$1" tag="$2" id asset
  while IFS= read -r id; do
    [ -n "$id" ] || continue
    asset="$(_companion_asset "$id")"
    [ -n "$asset" ] || continue
    if [ ! -f "$DIST_DIR/$asset" ]; then
      log "companion[$id]: $asset not in $DIST_DIR — its declared inputs did not move, nothing to publish"
      continue
    fi
    log "gh-release-fork[$key]: upload companion $asset → $tag"
    _publish_release_asset "$tag" "$DIST_DIR/$asset"
    _ghcr_push_companion "$id" "$asset"
    _companion_stamp "$id" "$asset"
  done < <(_companion_ids)
}

_fork_json() {
  local k="$1" sub="${2:-}"
  prefer_host jq -r --arg k "$k" ".forks[\$k]${sub} // empty" "$SCRIPT_DIR/build.json"
}

# ── hub-less single-fork detection ──────────────────────────────────────
# Purely data-driven: build.json::mode=="single-app" opts an app OUT of the
# hub+bundle-forks+IPC-contract model. Absent (the default for every existing
# hub-based consumer's build.json) → old hub-coupled behavior, unchanged.
_is_hubless() { [ "$(_json '.mode')" = "single-app" ]; }

# The one fork key declared under forks.<key> for a hub-less app.
_single_fork_key() { _json '.forks | keys[0]'; }

# Launcher activity is read from build.json; the historical hub literal is
# kept only as the fallback default for pre-existing hub consumers that don't
# declare it, so their behavior is byte-for-byte unchanged.
_launcher_activity() {
  local a; a="$(_json '.launcher_activity')"
  if [ -z "$a" ]; then
    local key; key="$(_single_fork_key)"
    a="$(_fork_json "$key" ".launcher_activity")"
  fi
  echo "${a:-com.diegonmarcos.comms.MainActivity}"
}

# ── bundle-forks ───────────────────────────────────────────────────────
# Embedded-installer model: seed hub/src/main/assets/forks/<domain>.apk with
# each fork's PUBLISHED GHCR apk so the single hub APK carries the forks inside
# it and installs them on first launch (BundledForkInstaller). Data-driven from
# build.json::forks. A fork that's blocked or whose image isn't published yet
# (404) is skipped — the bundle is best-effort and NEVER fails the build (forks
# ship independently; the hub bundles whatever exists at build time). The .apk
# assets are gitignored — populated at build time, never committed.
step_bundle_forks() {
  local assets="$SCRIPT_DIR/hub/src/main/assets/forks"
  mkdir -p "$assets"
  rm -f "$assets"/*.apk
  local key image blocked tag up_url up_sha up_resign
  tag="$(_json '.release.auto_update.tag')"; tag="${tag:-latest}"
  while IFS= read -r key; do
    [ -z "$key" ] && continue
    image="$(_fork_json "$key" ".image")"
    blocked="$(_fork_json "$key" ".blocked_on")"
    up_url="$(_fork_json "$key" ".upstream_apk.url")"
    up_sha="$(_fork_json "$key" ".upstream_apk.sha256")"
    up_resign="$(_fork_json "$key" ".upstream_apk.resign")"
    # Per-ABI upstream variant (COMMS_BUNDLE_ABI, default arm64-v8a — the
    # device target). x86_64 builds the Waydroid-debuggable bundle.
    local bundle_abi="${COMMS_BUNDLE_ABI:-arm64-v8a}"
    if [ "$bundle_abi" != "arm64-v8a" ]; then
      local v_url v_sha
      v_url="$(_fork_json "$key" ".upstream_apk.abi_variants[\"$bundle_abi\"].url")"
      v_sha="$(_fork_json "$key" ".upstream_apk.abi_variants[\"$bundle_abi\"].sha256")"
      if [ -n "$v_url" ]; then
        up_url="$v_url"; up_sha="$v_sha"
        log "bundle-forks: $key using $bundle_abi upstream variant"
      fi
    fi

    # 1st choice: OUR fork image from GHCR (patched + constellation-signed).
    # blocked_on gates the FORK BUILD, not the bundle — a blocked fork can
    # still ship its pinned upstream release APK below.
    if { [ -z "$blocked" ] || [ "$blocked" = "null" ]; } \
       && _oci_pull_blob "$image" "$tag" "$assets/${key}.apk"; then
      _enforce_signature "$assets/${key}.apk"
      log "bundle-forks: embedded $key ← $image:$tag ($(wc -c <"$assets/${key}.apk") B)"
      continue
    fi
    rm -f "$assets/${key}.apk"

    # 2nd choice: the pinned, sha256-verified UPSTREAM release APK (owner
    # directive 2026-06-12: ALL apps ship inside the hub NOW; patched forks
    # replace these as their CI lands). resign=true re-signs with the
    # constellation key (Mattermost publishes unsigned APKs).
    if [ -n "$up_url" ]; then
      if _fetch_upstream_apk "$key" "$up_url" "$up_sha" "$up_resign" "$assets/${key}.apk"; then
        _enforce_signature "$assets/${key}.apk"
        log "bundle-forks: embedded $key ← upstream release ($(wc -c <"$assets/${key}.apk") B)"
      else
        rm -f "$assets/${key}.apk"
        log "bundle-forks: $key upstream fetch/sign failed — skip"
      fi
      continue
    fi

    if [ -n "$blocked" ] && [ "$blocked" != "null" ]; then
      log "bundle-forks: $key blocked ($blocked), no upstream_apk — skip"
    else
      log "bundle-forks: $key not published yet ($image:$tag) — skip"
    fi
  done < <(prefer_host jq -r '.forks | to_entries[] | select(.key|startswith("_")|not) | .key' "$SCRIPT_DIR/build.json")
  # Count embedded apks glob-safely — `ls *.apk | wc -l` trips set -o pipefail
  # when the glob matches nothing (empty bundle = the normal pre-fork state).
  shopt -s nullglob
  local apks=("$assets"/*.apk)
  shopt -u nullglob
  log "bundle-forks: ${#apks[@]} fork(s) embedded in the hub bundle"
}

# ── signing-key resolver (build.json::signing → vault → env) ──────────
# Resolves the SHARED Cloud-constellation key from vault and exports the
# ANDROID_KEYSTORE_* env the gradle signingConfig reads, so local + CI sign
# identically (and the fleet updater can install updates). Graceful no-op
# (gradle falls back to the legacy comms keystore) when the vault key / sops
# / age key isn't available. CI sets VAULT_DIR + SOPS_AGE_KEY.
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
  ks_rel="$(_json '.signing.vault_keystore')"
  sec_rel="$(_json '.signing.vault_secrets')"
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

# Guard against shipping an APK with the wrong package identity.
# $1=key, $2=apk path, $3=expected package id (defaults to .forks.<key>.app_id).
# Source-built forks pass app_id; upstream-APK forks pass upstream_apk.package when set.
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

# ── hub build/test ─────────────────────────────────────────────────────
# Hub-less single-fork apps (build.json::mode=="single-app") reuse the
# existing, already-generic step_build_fork machinery for their one
# forks.<key> entry — no hub module, no bundle-forks, no embedded APKs.
_step_build_single_app() {
  local variant="$1" key; key="$(_single_fork_key)"
  [ -n "$key" ] || { errlog "single-app mode but build.json::forks has no entries"; exit 1; }
  log "Build: hub-less single-fork app ($key, $variant)"
  step_build_fork "" "$key"
  mkdir -p "$DIST_DIR"
  local out="$DIST_DIR/$(_json ".release.artifact.${variant}")"
  [ "$DIST_DIR/$(_variant_gh_asset)" = "$out" ] || cp "$DIST_DIR/$(_variant_gh_asset)" "$out"
  log "→ $out"
}

step_build() {
  if _is_hubless; then _step_build_single_app debug; return; fi
  step_bundle_forks
  _resolve_signing
  log "Build: cloud-comms bundle (hub + embedded forks, debug APK)"
  in_nix gradle :hub:assembleDebug
  mkdir -p "$DIST_DIR"
  local out="$DIST_DIR/$(_json '.release.artifact.debug')"
  cp "$SCRIPT_DIR/hub/build/outputs/apk/debug/hub-debug.apk" "$out"
  _enforce_signature "$out"
  log "→ $out"
}

step_release() {
  if _is_hubless; then _step_build_single_app release; return; fi
  step_bundle_forks
  _resolve_signing
  log "Build: cloud-comms bundle (hub + embedded forks, release APK)"
  in_nix gradle :hub:assembleRelease
  mkdir -p "$DIST_DIR"
  local out="$DIST_DIR/$(_json '.release.artifact.release')"
  cp "$SCRIPT_DIR/hub/build/outputs/apk/release/hub-release.apk" "$out" 2>/dev/null \
    || cp "$SCRIPT_DIR/hub/build/outputs/apk/release/hub-release-unsigned.apk" "${out%.apk}-unsigned.apk"
  if [ -f "$out" ]; then _enforce_signature "$out"; else _enforce_signature "${out%.apk}-unsigned.apk"; fi
  log "→ $DIST_DIR/"
}

step_dev() {
  if _is_hubless; then
    local key; key="$(_single_fork_key)"
    step_build
    log "Dev: installing $key on connected device (adb)"
    in_nix adb install -r "$DIST_DIR/$(_json '.release.artifact.debug')"
    in_nix adb shell am start -n "$(_json '.android.application_id')/$(_launcher_activity)"
    return
  fi
  log "Dev: installing hub on connected device (adb)"
  in_nix gradle :hub:installDebug
  in_nix adb shell am start -n "$(_json '.android.application_id')/$(_launcher_activity)"
}

step_test()       { log "Test: hub JVM unit tests"; in_nix gradle :hub:test; }
step_instrument() { log "Test: hub instrumented (needs device)"; in_nix gradle :hub:connectedAndroidTest; }
step_lint()       { log "Lint: hub"; in_nix gradle :hub:lint; }
step_clean()      { log "Clean"; in_nix gradle clean; rm -rf "$DIST_DIR"; }
step_shell()      { log "Entering Nix devShell"; exec nix develop "$SCRIPT_DIR"; }

step_ship() {
  step_build
  log "Ship: side-loading hub via adb"
  in_nix adb install -r "$DIST_DIR/$(_json '.release.artifact.debug')"
}

# ── verify-contract ────────────────────────────────────────────────────
# Validate the IPC contract against its JSON Schema, and assert build.json::ipc
# stays consistent with it. This is the Phase-0 tester gate — no scaffold is
# "done" until the contract validates (FIRE rule 5).
step_verify_contract() {
  if _is_hubless; then
    log "verify-contract: hub-less single-app mode (build.json::mode=single-app) — no IPC contract, skipping"
    return 0
  fi
  local contract="$SCRIPT_DIR/contract/comms-ipc-v1.json"
  local schema="$SCRIPT_DIR/contract/comms-ipc-v1.schema.json"
  [ -f "$contract" ] || { errlog "missing $contract"; exit 1; }
  [ -f "$schema" ]   || { errlog "missing $schema"; exit 1; }

  log "verify-contract: schema validation"
  if command -v check-jsonschema >/dev/null 2>&1; then
    check-jsonschema --schemafile "$schema" "$contract"
  else
    in_nix check-jsonschema --schemafile "$schema" "$contract"
  fi

  log "verify-contract: build.json::ipc ↔ contract cross-check"
  local c_auth c_perm c_ver c_svc c_act b_auth b_perm b_ver b_svc b_act
  c_auth="$(prefer_host jq -r '.authority' "$contract")"
  c_perm="$(prefer_host jq -r '.permission' "$contract")"
  c_ver="$(prefer_host jq -r '.version' "$contract")"
  c_svc="$(prefer_host jq -r '.aidl.service_interface' "$contract")"
  c_act="$(prefer_host jq -r '.launch_action' "$contract")"
  b_auth="$(_json '.ipc.authority')"; b_perm="$(_json '.ipc.permission')"
  b_ver="$(_json '.ipc.version')";    b_svc="$(_json '.ipc.aidl_service')"
  b_act="$(_json '.ipc.launch_action')"
  local ok=1
  [ "$c_auth" = "$b_auth" ] || { errlog "authority mismatch: contract=$c_auth build.json=$b_auth"; ok=0; }
  [ "$c_perm" = "$b_perm" ] || { errlog "permission mismatch: contract=$c_perm build.json=$b_perm"; ok=0; }
  [ "$c_ver"  = "$b_ver"  ] || { errlog "version mismatch: contract=$c_ver build.json=$b_ver"; ok=0; }
  [ "$c_svc"  = "$b_svc"  ] || { errlog "aidl_service mismatch: contract=$c_svc build.json=$b_svc"; ok=0; }
  [ "$c_act"  = "$b_act"  ] || { errlog "launch_action mismatch: contract=$c_act build.json=$b_act"; ok=0; }
  [ "$ok" = "1" ] || exit 1
  log "verify-contract: ✓ contract valid + consistent with build.json (v$c_ver)"
}

# ── materialize-fork <key> ─────────────────────────────────────────────
# Declaratively reconstruct a fork: clone the upstream at the pinned tag into
# its (gitignored) tracker dir, then apply the committed patch series. Same
# input → same working tree. NEVER produces a long-lived divergent clone.
step_materialize_fork() {
  local key="${2:-}"
  [ -n "$key" ] || { errlog "usage: build.sh materialize-fork <mail|chat|matrix>"; exit 1; }

  local repo tracker tag blocked mtask
  repo="$(_fork_json "$key" ".upstream_repo")"
  tracker="$(_fork_json "$key" ".tracker_dir")"
  tag="$(_fork_json "$key" ".pinned_tag")"
  blocked="$(_fork_json "$key" ".blocked_on")"
  [ -n "$repo" ] && [ -n "$tracker" ] || { errlog "unknown fork '$key' in build.json::forks"; exit 1; }

  # Upstream-APK forks (no gradle_task AND no build.command) build from the
  # pinned release APK, not source — nothing to clone/patch. build-fork fetches +
  # resigns it directly. A fork with EITHER a gradle_task OR a build.command
  # (RN wrapper) is a from-source fork → clone + patch below.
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
  # Per-app model: patches always live beside the build.sh/engine symlink
  # (ac_cloud-<fork>/patches/). SCRIPT_DIR resolves to the invocation dir.
  local patch_dir="$SCRIPT_DIR/patches"

  # Vendored-in-repo fork (2026-08-19): tracker_dir points at a committed,
  # already-fully-patched plain source tree (no .git inside it) instead of a
  # gitignored external clone. No network clone, no git am — build-fork reads
  # straight from here. patches/ stays as historical record only; bump
  # pinned_tag and delete $dest to force the clone+patch path below and
  # re-vendor a newer upstream tag.
  if [ -d "$dest" ] && [ ! -d "$dest/.git" ]; then
    log "materialize-fork[$key]: using vendored in-repo source at $tracker (no clone, no git am — see $patch_dir for historical patch series)"
    return 0
  fi

  if [ ! -d "$dest/.git" ]; then
    log "materialize-fork[$key]: cloning $repo → $tracker (tag $tag)"
    # tracker_dir may be nested (ac_upstreams-sources/<name> — the canonical
    # upstream home since 2026-06-12); the parent is gitignored workspace and
    # won't exist on a fresh CI checkout.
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
      # Explicit ident: CI runners have no git identity (run 27418737089
      # "empty ident name"); the applied commits are reproducible-engine
      # output, not authored work.
      prefer_host git -C "$dest" \
        -c user.name="cloud-nixdroid-engine" \
        -c user.email="engine@diegonmarcos.com" \
        am "$p"
    done
  fi
  log "materialize-fork[$key]: ✓ $tracker ready (build with: ./build.sh build-fork $key)"
}

# ── build-fork <key> ───────────────────────────────────────────────────
# Build a materialized fork's APK with the fork's OWN gradle wrapper (each
# upstream pins its own Gradle/AGP — never our devShell gradle). Everything is
# data-driven from build.json::forks.<key>.build:
#   gradle_task — the exact variant task (e.g. assembleGithubRelease)
#   apk_glob    — where the output APK lands inside the tracker
#   signing     — 'keystore_properties' writes keystore.properties at the fork
#                 root from the ONE shared constellation key so the upstream's
#                 own signingConfigs.release picks it up (no signing patch needed).
# Keystore resolution: _resolve_signing exports the vault key env
# (ANDROID_KEYSTORE_*) from vault/Shared/Providers/D_TOOLS-DEVICES/d2-android/release.jks — the
# SAME key every constellation APK signs with (signature IPC + updater install
# chain). NO legacy/random fallback: _resolve_signing fails loud if absent.
step_build_fork() {
  local key="${2:-}"
  [ -n "$key" ] || { errlog "usage: build.sh build-fork <nix-on-droid>"; exit 1; }
  local tracker dest task apk_glob signing
  tracker="$(_fork_json "$key" ".tracker_dir")"
  # Gradle task may be ABI-specific. A fork whose upstream dimensions its
  # productFlavors by ABI (ReFra: flavorDimensions abi x ml) has a DIFFERENT
  # assemble task per ABI, so one fixed string cannot serve a multi-ABI build
  # matrix. Resolution order, all from build.json (never hardcoded):
  #   1. .build.gradle_task_by_abi["$COMMS_BUNDLE_ABI"]   (ABI-dimensioned forks)
  #   2. .build.gradle_task                                (single-task forks)
  # Existing hub consumers declare only (2), so their behavior is unchanged.
  task="$(_fork_json "$key" ".build.gradle_task_by_abi[\"${COMMS_BUNDLE_ABI:-arm64-v8a}\"]")"
  [ -n "$task" ] || task="$(_fork_json "$key" ".build.gradle_task")"
  apk_glob="$(_fork_json "$key" ".build.apk_glob")"
  signing="$(_fork_json "$key" ".build.signing")"
  dest="$SCRIPT_DIR/../$tracker"

  # ── Upstream-APK fork (no gradle_task AND no build.command): matrix (Element)
  #    ships the pinned upstream release APK re-signed with the ONE shared
  #    constellation key — same _fetch_upstream_apk the hub's bundle-forks uses,
  #    but here the resigned APK becomes cloud-nixdroid.apk so publish-fork
  #    can oras-push it as a STANDALONE GHCR image (Constellation AppStore).
  #    Needs no materialized source. ABI variant mirrors bundle-forks. A fork
  #    with a build.command (RN: chat) falls through to the from-source path.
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
    _fetch_upstream_apk "$key" "$up_url" "$up_sha" "$up_resign" "$DIST_DIR/$(_variant_gh_asset)" \
      || { errlog "build-fork[$key]: upstream APK fetch/resign failed"; exit 1; }
    _enforce_signature "$DIST_DIR/$(_variant_gh_asset)"
    # upstream_apk.package: the actual package in the re-signed upstream APK (may differ
    # from app_id which is aspirational for a future source fork)
    local up_pkg; up_pkg="$(_fork_json "$key" ".upstream_apk.package")"
    if [ -z "$up_pkg" ] || [ "$up_pkg" = "null" ]; then up_pkg=""; fi
    _assert_apk_identity "$key" "$DIST_DIR/$(_variant_gh_asset)" "$up_pkg"
    log "build-fork[$key]: upstream-APK fork ($bundle_abi) → $DIST_DIR/$(_variant_gh_asset) ($(wc -c <"$DIST_DIR/$(_variant_gh_asset)") B)"
    _build_companions "$key"
    return 0
  fi

  # A fork is ready when its source tree is present - either a CLONE (.git, the
  # pinned-tag + `git am` path) or a VENDORED in-repo tree (no .git; since
  # 2026-08-19 materialize-fork returns early for those and uses the committed
  # source as-is). Demanding .git here contradicted that and rejected every
  # vendored fork, which is what broke ship-cloud-mail and ship-cloud-dialer on
  # the day their trees were vendored.
  [ -d "$dest" ] || { errlog "fork '$key' not materialized — run: ./build.sh materialize-fork $key"; exit 1; }

  if [ "$signing" = "keystore_properties" ]; then
    # Resolve the ONE shared constellation key (fails loud if unavailable —
    # no legacy/random fallback). Upstream signingConfigs.release reads
    # rootProject keystore.properties; we write it from the resolved env.
    _resolve_signing
    printf 'storeFile=%s\nstorePassword=%s\nkeyAlias=%s\nkeyPassword=%s\n' \
      "$ANDROID_KEYSTORE_FILE" "$ANDROID_KEYSTORE_PASSWORD" \
      "$ANDROID_KEY_ALIAS" "${ANDROID_KEY_PASSWORD:-$ANDROID_KEYSTORE_PASSWORD}" \
      > "$dest/keystore.properties"
    log "build-fork[$key]: keystore.properties → ONE shared constellation key"
  fi

  # Upstreams that read the keystore from a FILE AT A FIXED PATH plus env vars
  # instead of a keystore.properties. ReFra:
  #   signingConfigs.release { storeFile = file("release_key.jks")
  #                            storePassword = System.getenv("SIGNING_STORE_PASSWORD")
  #                            keyAlias      = System.getenv("SIGNING_KEY_ALIAS")
  #                            keyPassword   = System.getenv("SIGNING_KEY_PASSWORD") }
  # storeFile is resolved at CONFIGURE time, so the file must exist before the
  # task graph is built or gradle fails with "specifies file ... which doesn't
  # exist" (GHA 30538571570). Both the destination path and the env-var NAMES
  # are data (upstreams pick their own names) — nothing here is hardcoded.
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

  # Data-driven PRE-BUILD steps (build.json::forks.<key>.build.prepare[]). Run
  # in the tracker with the fork's toolchain — host in CI (BYPASS_NIX=1, node/
  # ruby provisioned by the workflow), devShell locally. React-Native forks use
  # this for `npm ci` (→ patch-package postinstall) + `bundle install` (fastlane)
  # before the actual assemble. NEVER hardcode per-fork — build.json drives it.
  while IFS= read -r pcmd; do
    [ -n "$pcmd" ] || continue
    log "build-fork[$key]: prepare → $pcmd"
    ( cd "$dest" && in_nix bash -lc "$pcmd" ) || { errlog "build-fork[$key]: prepare failed: $pcmd"; exit 1; }
  done < <(prefer_host jq -r --arg k "$key" '.forks[$k].build.prepare // [] | .[]' "$SCRIPT_DIR/build.json")

  # Data-driven gradle -P properties from build.json::forks.<key>.build.gradle_props
  # (object key→value). The fork's build.gradle(.kts) reads these via
  # project.findProperty(...) — e.g. APPLICATION_ID (unique package id) + the
  # self-contained updater's GHCR/auto-update BuildConfig fields. NEVER hardcode
  # these here — a new key in build.json flows through with no engine change.
  local -a gprops=()
  while IFS=$'\t' read -r gp_key gp_val; do
    [ -n "$gp_key" ] || continue
    # $ENV:VAR_NAME → substitute from environment (dynamic CI values like BUILD_TIMESTAMP)
    if [[ "$gp_val" == '$ENV:'* ]]; then
      local env_var="${gp_val#'$ENV:'}"
      gp_val="${!env_var:-dev}"
    fi
    gprops+=("-P${gp_key}=${gp_val}")
  done < <(prefer_host jq -r --arg k "$key" '.forks[$k].build.gradle_props // {} | to_entries[] | select(.key | startswith("_") | not) | "\(.key)\t\(.value)"' "$SCRIPT_DIR/build.json")

  # Build command is data-driven: build.command overrides the default gradlew
  # invocation. RN forks build via their OWN wrapper (e.g.
  # `npm run build:android-unsigned` → fastlane → gradle assembleUnsigned); the
  # default keeps the fork's gradle wrapper + -P props (mail/dialer unchanged).
  local bcmd; bcmd="$(_fork_json "$key" ".build.command")"
  if [ -n "$bcmd" ] && [ "$bcmd" != "null" ]; then
    log "build-fork[$key]: $tracker → $bcmd (upstream build wrapper)"
    ( cd "$dest" && in_nix bash -lc "$bcmd" )
  else
    # The active variant's ABIs reach gradle as CLOUDNAV_ABIS, which the
    # fork's own build.gradle reads into ndk.abiFilters — the same hook every
    # other app in the constellation uses. Unset (no variants declared) leaves
    # the fork's own default alone.
    _export_variant_abis
    log "build-fork[$key]: $tracker ./gradlew $task ${gprops[*]:-(no -P props)} (upstream-pinned toolchain)"
    ( cd "$dest" && chmod +x gradlew && in_nix ./gradlew --no-daemon "$task" "${gprops[@]}" )
  fi

  mkdir -p "$DIST_DIR"
  # globstar is REQUIRED for the "**" in apk_glob to cross more than one
  # directory. Without it bash treats "**" as a plain "*" (single level), so
  # app/build/outputs/apk/**/*.apk never matches AGP's real two-level layout
  # app/build/outputs/apk/<abiFlavor><ml>/<buildType>/*.apk — which is how
  # GHA 30539856374 compiled and signed an APK and then reported
  # "no APK matched". Existing single-level consumers still match, since
  # globstar's "**" also matches zero directories.
  shopt -s nullglob globstar
  local apks=("$dest"/$apk_glob)
  shopt -u nullglob globstar
  [ "${#apks[@]}" -ge 1 ] || { errlog "build-fork[$key]: no APK matched $apk_glob"; exit 1; }
  cp "${apks[0]}" "$DIST_DIR/$(_variant_gh_asset)"
  # Forks whose upstream emits an UNSIGNED apk (build.json::forks.<key>.build.
  # resign_unsigned) get resigned with the ONE shared constellation key here —
  # same key the stock-resign path uses (signature IPC + updater install chain).
  if [ "$(_fork_json "$key" ".build.resign_unsigned")" = "true" ]; then
    log "build-fork[$key]: resign unsigned build with constellation key"
    _resign_apk "$DIST_DIR/$(_variant_gh_asset)" "$DIST_DIR/$(_variant_gh_asset).signed" \
      && mv "$DIST_DIR/$(_variant_gh_asset).signed" "$DIST_DIR/$(_variant_gh_asset)" \
      || { errlog "build-fork[$key]: resign failed"; exit 1; }
  fi
  _enforce_signature "$DIST_DIR/$(_variant_gh_asset)"
  _assert_apk_identity "$key" "$DIST_DIR/$(_variant_gh_asset)"
  log "→ $DIST_DIR/$(_variant_gh_asset) ($(wc -c <"$DIST_DIR/$(_variant_gh_asset)") B)"
  _build_companions "$key"
}

# ── publish-fork <key> ─────────────────────────────────────────────────
# Push a built fork APK to GHCR as an OCI artifact (image from
# build.json::forks.<key>.image; registry/namespace shared with release.ghcr).
# Tags: latest + sha-{sha}. The hub's bundle-forks + FleetUpdater consume this.
step_publish_fork() {
  local key="${2:-}"
  [ -n "$key" ] || { errlog "usage: build.sh publish-fork <mail|chat|matrix>"; exit 1; }
  local image registry namespace media_type artifact sha
  image="$(_fork_json "$key" ".image")"
  registry="$(_json '.release.ghcr.registry')"
  namespace="$(_json '.release.ghcr.namespace')"
  media_type="$(_json '.release.ghcr.media_type')"
  artifact="$DIST_DIR/$(_variant_gh_asset)"
  [ -f "$artifact" ] || { errlog "publish-fork[$key]: $artifact missing — run build-fork first"; exit 1; }
  sha="${GITHUB_SHA:-$(prefer_host git -C "$SCRIPT_DIR" rev-parse --short=8 HEAD 2>/dev/null || echo unknown)}"
  # ABI-aware tag suffix — mirrors build-fork's COMMS_BUNDLE_ABI. The default
  # arm64-v8a publishes the bare tags (latest, sha-x); a non-default abi (e.g.
  # x86_64, resigned from .forks.<key>.upstream_apk.abi_variants.x86_64)
  # publishes latest-<abi> — the exact tag the in-app fleet updater tries first
  # on that device before falling back to the universal `latest`.
  local abi="${COMMS_BUNDLE_ABI:-arm64-v8a}" suffix=""
  [ "$abi" = "arm64-v8a" ] || suffix="-$abi"
  # CREATE WITH GITHUB_TOKEN, UPDATE WITH THE AMBIENT PAT LOGIN. Visibility is
  # fixed when a GHCR package is CREATED and no API can change it later, so the
  # token is chosen per PACKAGE: absent package -> GITHUB_TOKEN, which links it
  # to this public repo and inherits that visibility. Inert once the package
  # exists, which is the case for every image these forks publish today.
  local creds=()
  if [ -n "${GHCR_CREATE_TOKEN:-}" ] && command -v gh >/dev/null 2>&1 \
     && ! gh api "/user/packages/container/${image}" >/dev/null 2>&1; then
    log "ghcr: ${image} does not exist — creating it with GITHUB_TOKEN so it inherits the repo"
    creds=(--username "${GITHUB_ACTOR:-diegonmarcos}" --password "${GHCR_CREATE_TOKEN}")
  fi
  local tag ref
  for tag in latest "sha-${sha:0:8}"; do
    ref="$registry/$namespace/$image:${tag}${suffix}"
    log "publish-fork[$key]: oras push $ref"
    ( cd "$DIST_DIR" && in_nix oras push "${creds[@]}" "$ref" "$(_variant_gh_asset):$media_type" \
        --artifact-type "$media_type" )
  done
  _ghcr_gate_public "$namespace" "$image" "${tag}${suffix}" "$registry"
}

# ── GHCR distribution (hub APK) ─────────────────────────────────────────
# Same OCI HTTP flow as aa_cloud-superapp; the hub's in-app updater drives the
# on-device fleet. Registry/tags are data-driven from build.json::release.ghcr.

# Pull an APK blob from GHCR by <image>:<tag> into <outfile>. Returns non-zero on
# 404 / any error so callers (bundle-forks) can skip gracefully. Shared OCI HTTP
# flow; registry/namespace from build.json::release.ghcr.
_oci_pull_blob() {
  local image="$1" tag="$2" out="$3"
  local registry namespace repo token manifest digest
  registry="$(_json '.release.ghcr.registry')"
  namespace="$(_json '.release.ghcr.namespace')"
  repo="$namespace/$image"
  token="$(curl -sf "https://$registry/token?service=$registry&scope=repository:$repo:pull" 2>/dev/null | jq -r .token 2>/dev/null)" || return 1
  [ -n "$token" ] && [ "$token" != "null" ] || return 1
  manifest="$(curl -sfL -H "Authorization: Bearer $token" \
    -H "Accept: application/vnd.oci.image.manifest.v1+json" \
    "https://$registry/v2/$repo/manifests/$tag" 2>/dev/null)" || return 1
  digest="$(jq -r '.layers[0].digest' <<<"$manifest" 2>/dev/null)"
  [ -n "$digest" ] && [ "$digest" != "null" ] || return 1
  curl -sfL -H "Authorization: Bearer $token" \
    "https://$registry/v2/$repo/blobs/$digest" -o "$out" 2>/dev/null || return 1
  [ -s "$out" ] || return 1
  return 0
}

# Fetch a pinned upstream release APK: curl + sha256 verify (+ optional
# constellation re-sign for upstreams that publish unsigned APKs). Tools:
# zipalign/apksigner from $ANDROID_HOME/build-tools (present in the hub CI via
# setup-android; locally requires the devShell). Returns non-zero on any
# mismatch/missing-tool so the caller skips gracefully — never embeds an
# unverified or unsigned APK.
_fetch_upstream_apk() {
  local key="$1" url="$2" sha="$3" resign="$4" out="$5"
  local tmp="${out}.dl"
  curl -sfL --retry 3 -o "$tmp" "$url" || { errlog "upstream[$key]: download failed"; rm -f "$tmp"; return 1; }
  local got; got="$(sha256sum "$tmp" | cut -d' ' -f1)"
  if [ "$got" != "$sha" ]; then
    errlog "upstream[$key]: sha256 mismatch (got $got, pinned $sha)"; rm -f "$tmp"; return 1
  fi
  if [ "$resign" = "true" ]; then
    # Resign with the ONE shared constellation key (fails loud if unavailable).
    _resign_apk "$tmp" "$out" || { rm -f "$tmp"; return 1; }
    rm -f "$tmp"
  else
    mv "$tmp" "$out"
  fi
  return 0
}

# Resign an APK (in-place-safe: in != out) with the ONE shared constellation
# key — zipalign + apksigner. Used by _fetch_upstream_apk (downloaded unsigned
# stock APKs) AND by from-source forks whose upstream build emits an UNSIGNED
# APK (build.json::forks.<key>.build.resign_unsigned). Tools: zipalign/apksigner
# from $ANDROID_HOME/build-tools (hub CI via setup-android). Fails loud.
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

_resolve_template() {
  local tmpl="$1"
  local sha="${GITHUB_SHA:-$(prefer_host git -C "$SCRIPT_DIR" rev-parse --short=8 HEAD 2>/dev/null || echo unknown)}"
  local ver; ver="$(_json '.android.version_name')"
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
  [ "$(_json '.release.ghcr.enabled')" = "true" ] || { log "oras-push: disabled — skip"; return 0; }
  local registry namespace image media_type artifact
  registry="$(_json '.release.ghcr.registry')"
  namespace="$(_json '.release.ghcr.namespace')"
  image="$(_json '.release.ghcr.image')"
  media_type="$(_json '.release.ghcr.media_type')"
  if   [ -f "$DIST_DIR/$(_json '.release.artifact.release')" ]; then artifact="$DIST_DIR/$(_json '.release.artifact.release')"
  elif [ -f "$DIST_DIR/$(_json '.release.artifact.debug')" ];   then artifact="$DIST_DIR/$(_json '.release.artifact.debug')"
  else errlog "oras-push: no APK in $DIST_DIR — run build/release first"; exit 1; fi
  # #2104 the built APK's merged manifest against its Perms page (fails the publish on a mismatch)
  sh "$(dirname "${BASH_SOURCE[0]}")/../1_cicd/src/scripts/cloud-android-apk-perms-check.sh" "$artifact" || exit 1
  local adir aname; adir="$(dirname "$artifact")"; aname="$(basename "$artifact")"
  # CREATE WITH GITHUB_TOKEN, UPDATE WITH THE AMBIENT PAT LOGIN. Visibility is
  # fixed when a GHCR package is CREATED and no API can change it later, so the
  # token is chosen per PACKAGE: absent package -> GITHUB_TOKEN, which links it
  # to this public repo and inherits that visibility. Inert once the package
  # exists, which is the case for every image these forks publish today.
  local creds=()
  if [ -n "${GHCR_CREATE_TOKEN:-}" ] && command -v gh >/dev/null 2>&1 \
     && ! gh api "/user/packages/container/${image}" >/dev/null 2>&1; then
    log "ghcr: ${image} does not exist — creating it with GITHUB_TOKEN so it inherits the repo"
    creds=(--username "${GITHUB_ACTOR:-diegonmarcos}" --password "${GHCR_CREATE_TOKEN}")
  fi
  local tmpl tag ref
  while IFS= read -r tmpl; do
    [ -z "$tmpl" ] && continue
    tag="$(_resolve_template "$tmpl")"; ref="$registry/$namespace/$image:$tag"
    log "oras push $ref ← $aname"
    ( cd "$adir" && in_nix oras push "${creds[@]}" "$ref" "$aname:$media_type" --artifact-type "$media_type" )
  done < <(prefer_host jq -r '.release.ghcr.tags[]' "$SCRIPT_DIR/build.json")
  _ghcr_gate_public "$namespace" "$image" "$tag" "$registry"
}

step_oras_pull() {
  local registry namespace image tag
  registry="$(_json '.release.ghcr.registry')"
  namespace="$(_json '.release.ghcr.namespace')"
  image="$(_json '.release.ghcr.image')"
  tag="${2:-$(_json '.release.phone_install.default_tag')}"; tag="${tag:-latest}"
  local repo="$namespace/$image" token manifest digest asset_title out got_sha
  log "oras-pull: $registry/$repo:$tag (OCI HTTP API)"
  token="$(curl -sf "https://$registry/token?service=$registry&scope=repository:$repo:pull" | jq -r .token)"
  [ -n "$token" ] && [ "$token" != "null" ] || { errlog "no bearer token"; exit 1; }
  mkdir -p "$DIST_DIR"
  manifest="$(curl -sfL -H "Authorization: Bearer $token" \
    -H "Accept: application/vnd.oci.image.manifest.v1+json" \
    "https://$registry/v2/$repo/manifests/$tag")"
  digest="$(jq -r '.layers[0].digest' <<<"$manifest")"
  asset_title="$(jq -r '.layers[0].annotations["org.opencontainers.image.title"] // "cloud-comms-hub.apk"' <<<"$manifest")"
  [ -n "$digest" ] && [ "$digest" != "null" ] || { errlog "manifest has no layers"; exit 1; }
  out="$DIST_DIR/$asset_title"
  curl -sfL -H "Authorization: Bearer $token" "https://$registry/v2/$repo/blobs/$digest" -o "$out"
  got_sha="$(sha256sum "$out" | cut -d' ' -f1)"
  [ "sha256:$got_sha" = "$digest" ] || { errlog "digest mismatch"; exit 1; }
  log "  ✓ $out"
}

step_phone_install() {
  step_oras_pull "$@"
  local target_dir asset_name src
  target_dir="${PHONE_TARGET:-$(_json '.release.phone_install.target_dir')}"
  target_dir="${target_dir/#\~/$HOME}"
  asset_name="$(_json '.release.phone_install.asset_name')"
  src="$(ls -1t "$DIST_DIR"/*.apk 2>/dev/null | head -1)"
  [ -f "$src" ] || { errlog "no APK in $DIST_DIR"; exit 1; }
  [ -d "$target_dir" ] || { errlog "phone-install: $target_dir does not exist (Termux: termux-setup-storage, or set PHONE_TARGET=)"; exit 1; }
  cp "$src" "$target_dir/$asset_name"
  log "✓ $target_dir/$asset_name — open Files → Download → tap APK"
}

# ── GitHub Release (engine reads build.json::release.gh_release) ────────
# Same rolling-release behaviour as aa_cloud-superapp: publish the hub APK to a
# single release (release.gh_release.rolling_tag, default `latest`), overwriting
# the asset every main push so /releases/latest/download/<asset> is a stable
# URL. Also creates an immutable per-tag release when invoked under a tag push.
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
  in_nix gh release upload "$tag" "$f" "$f.sha256" --clobber
  _verify_release_asset "$tag" "$f"
}

step_gh_release() {
  [ "$(_json '.release.gh_release.enabled')" = "true" ] || { log "gh-release: disabled — skip"; return 0; }
  local draft prerelease notes asset rolling_tag src_release src_debug dst
  draft="$(_json '.release.gh_release.draft')"
  prerelease="$(_json '.release.gh_release.prerelease')"
  notes="$(_json '.release.gh_release.generate_release_notes')"
  asset="$(_resolve_template "$(_json '.release.gh_release.asset_name')")"
  rolling_tag="$(_json '.release.gh_release.rolling_tag')"

  src_release="$DIST_DIR/$(_json '.release.artifact.release')"
  src_debug="$DIST_DIR/$(_json '.release.artifact.debug')"
  dst="$DIST_DIR/$asset"
  if   [ -f "$src_release" ] && [ "$src_release" != "$dst" ]; then cp "$src_release" "$dst"
  elif [ -f "$src_debug" ]   && [ "$src_debug"   != "$dst" ]; then cp "$src_debug"   "$dst"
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
    _publish_release_asset "$rolling_tag" "$dst"
    in_nix gh release edit "$rolling_tag" --latest >/dev/null 2>&1 || true
  fi

  # Immutable per-tag release under a tag push (refs/tags/...). Gate on
  # GITHUB_REF, not GITHUB_REF_NAME (the runner re-injects the latter as the
  # branch name on main pushes, which would falsely create a "main" release).
  local is_tag_push=0
  case "${GITHUB_REF:-}" in refs/tags/*) is_tag_push=1 ;; esac
  if [ "$is_tag_push" = "1" ] && [ -n "${GITHUB_REF_NAME:-}" ]; then
    _sha256_sidecar "$dst"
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
    local flags=("$GITHUB_REF_NAME" "$dst" "$dst.sha256" --title "$GITHUB_REF_NAME" --latest=false)
    [ "$draft" = "true" ]      && flags+=(--draft)
    [ "$prerelease" = "true" ] && flags+=(--prerelease)
    [ "$notes" = "true" ]      && flags+=(--generate-notes)
    log "gh release create $GITHUB_REF_NAME ← $asset"
    in_nix gh release create "${flags[@]}"
    _verify_release_asset "$GITHUB_REF_NAME" "$dst"
  elif [ -z "$rolling_tag" ] || [ "$rolling_tag" = "null" ]; then
    errlog "gh-release: neither rolling_tag set nor under a tag push — nothing to publish"
    exit 1
  fi
}

# ── GitHub Release for a FORK APK ───────────────────────────────────────
# AUTOMATIC for every fork — no per-fork config. Uploads the built
# dist/cloud-nixdroid.apk under its own name to the SAME rolling release
# the hub uses (release.gh_release.rolling_tag) with --clobber, so the
# release page mirrors GHCR for the whole constellation.
step_gh_release_fork() {
  local key="${2:-}"
  [ -n "$key" ] || { errlog "usage: build.sh gh-release-fork <mail|chat|matrix|dialer>"; exit 1; }
  local rolling_tag src
  rolling_tag="$(_json '.release.gh_release.rolling_tag')"
  [ -n "$rolling_tag" ] && [ "$rolling_tag" != "null" ] || { errlog "gh-release-fork[$key]: release.gh_release.rolling_tag unset"; exit 1; }
  src="$DIST_DIR/$(_variant_gh_asset)"
  [ -f "$src" ] || { errlog "gh-release-fork[$key]: $src missing — run build-fork first"; exit 1; }
  if ! in_nix gh release view "$rolling_tag" >/dev/null 2>&1; then
    in_nix gh release create "$rolling_tag" --title "$rolling_tag" \
      --target "${GITHUB_SHA:-main}" \
      --notes "Rolling release — overwritten on every main push." --latest
  fi
  log "gh-release-fork[$key]: upload $(_variant_gh_asset) → $rolling_tag"
  _publish_release_asset "$rolling_tag" "$src"
  _publish_companions "$key" "$rolling_tag"
}

# Main-guard: allow this file to be `source`d (e.g. by tests) to exercise the
# resolution helpers (_is_hubless / _single_fork_key / _launcher_activity /
# _json) without running any real gradle/adb/network command.
if [[ "${BASH_SOURCE[0]}" == "${0}" ]]; then
  case "$CMD" in
    build)            step_build ;;
    release)          step_release ;;
    dev)              step_dev ;;
    test)             step_test ;;
    instrument)       step_instrument ;;
    lint)             step_lint ;;
    clean)            step_clean ;;
    shell)            step_shell ;;
    ship)             step_ship ;;
    verify-contract)  step_verify_contract ;;
    bundle-forks)     step_bundle_forks ;;
    materialize-fork) step_materialize_fork "$@" ;;
    build-fork)       step_build_fork "$@" ;;
    publish-fork)     step_publish_fork "$@" ;;
    oras-push)        step_oras_push ;;
    oras-pull)        step_oras_pull "$@" ;;
    phone-install)    step_phone_install "$@" ;;
    gh-release)       step_gh_release ;;
    gh-release-fork)  step_gh_release_fork "$@" ;;
    # #796 the ONE answer to "which paths gate this companion" — the derived set
    # (_companion_paths_file), one per line, no gh and no gradle, so the fan-out
    # simulator (cloud_android_ci_fanout.py --builds) reads the engine's answer
    # instead of re-deriving it; the lib-apks harness exposes module-paths the
    # same way.
    companion-paths)
      [ -n "${2:-}" ] || { errlog "usage: build.sh companion-paths <companion-id>"; exit 2; }
      _cp_out="$(mktemp)"; _companion_paths_file "$2" "$_cp_out" || { rm -f "$_cp_out"; exit 1; }
      cat "$_cp_out"; rm -f "$_cp_out" ;;
    help|*)
      sed -n '2,/^set -euo/p' "$0" | sed 's/^# *//; /^set/d; /^$/d'
      ;;
  esac
fi
