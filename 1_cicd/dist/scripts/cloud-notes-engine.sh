# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-notes-engine.sh ───
#!/usr/bin/env bash
# ╔══════════════════════════════════════════════════════════════════╗
# ║ cloud-notes-engine — Cloud Notes from the vendored tree           ║
# ║                                                                  ║
# ║ Cloud Notes is vendored at the app root (ac_cloud-notes/, no .git).  ║
# ║ This engine builds the Android APK from that committed source:   ║
# ║   web bundle (rspack via the Cloud Notes CLI) → cap sync → Gradle     ║
# ║   (which cross-compiles the Rust store crate through the         ║
# ║   mozilla-rust-android-gradle plugin) → shared-constellation     ║
# ║   re-sign → dist/Cloud-Notes.apk.                                ║
# ║                                                                  ║
# ║ Vendored as ac_cloud-notes/build.sh (build.json::vendored_engine)║
# ║ and CI runs THAT copy (parity is enforced by the generator).     ║
# ║                                                                  ║
# ║ DE-CLOUDED (#469): the tree has no packages/backend, no          ║
# ║ packages/common/native, no :service Apollo module, no Firebase.  ║
# ║ The app is local-first: it never contacts a Cloud Notes server.      ║
# ║                                                                  ║
# ║ Commands:                                                        ║
# ║   materialize-fork <key>  no-op — the tree is VENDORED (no .git) ║
# ║   build-fork <key>        yarn bundle → cap sync → gradle → sign ║
# ║   publish-fork <key>      oras push dist APK → ghcr image        ║
# ║   gh-release-fork <key>   attach dist APK + sha256 to rolling    ║
# ║                           GitHub Release                          ║
# ║   asset-path              print dist APK path                    ║
# ║   clean                   rm -rf dist/                           ║
# ║   help                    this message                            ║
# ╚══════════════════════════════════════════════════════════════════╝
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
APP_ROOT="$SCRIPT_DIR"
BUILD_JSON="$SCRIPT_DIR/build.json"
DIST_DIR="$SCRIPT_DIR/dist"

log()    { printf '[%s] %s\n' "$(date '+%H:%M:%S')" "$1"; }
errlog() { printf '\033[0;31m[%s] ERROR: %s\033[0m\n' "$(date '+%H:%M:%S')" "$1" >&2; }
die()    { errlog "$1"; exit 1; }
_json()  { jq -r "$1 // empty" "$BUILD_JSON" 2>/dev/null || printf ''; }

command -v jq >/dev/null 2>&1 || die "jq is not on PATH"
[ -f "$BUILD_JSON" ] || die "no build.json at $BUILD_JSON"

APP_NAME="$(_json '.name')"
[ -n "$APP_NAME" ] || APP_NAME="cloud-notes"
APP_ID="$(_json '.android.application_id')"
[ -n "$APP_ID" ] || APP_ID="com.diegonmarcos.cloudnotes"
ASSET="$(_json '.release.artifact.release')"
[ -n "$ASSET" ] || ASSET="Cloud-Notes.apk"
IMG="$(_json '.release.ghcr.image')"
[ -n "$IMG" ] || IMG="cloud-notes"
FLAVOR="$(_json '.android.flavor')"
[ -n "$FLAVOR" ] || FLAVOR="stable"

# ── signing-key resolver (build.json::signing → vault → env) ──────────
# The ONE shared Cloud-constellation key. No fallback: every APK this fleet
# signs must be installable over every other (the updater keys off signature).
_resolve_signing() {
  local ks_rel sec_rel vault ks store_pw key_pw alias_
  ks_rel="$(_json '.signing.vault_keystore')"
  sec_rel="$(_json '.signing.vault_secrets')"
  [ -n "$ks_rel" ] && [ -n "$sec_rel" ] \
    || die "FATAL signing: .signing.vault_keystore/.vault_secrets empty in build.json — ALL constellation apps sign with the ONE shared key"
  vault="${VAULT_DIR:-$HOME/git/cloud-vault}"
  ks="$vault/$ks_rel"
  [ -f "$ks" ] || die "FATAL signing: the ONE shared constellation keystore is missing at $ks (set VAULT_DIR). NO fallback key allowed."
  command -v sops >/dev/null 2>&1 || die "FATAL signing: sops not on PATH; cannot decrypt the shared key."
  store_pw="$(sops --config /dev/null -d --extract '["keystore_password"]' "$vault/$sec_rel" 2>/dev/null || true)"
  key_pw="$(sops --config /dev/null -d --extract '["key_password"]' "$vault/$sec_rel" 2>/dev/null || true)"
  alias_="$(sops --config /dev/null -d --extract '["key_alias"]' "$vault/$sec_rel" 2>/dev/null || true)"
  [ -n "$store_pw" ] && [ -n "$alias_" ] \
    || die "FATAL signing: cannot decrypt $sec_rel (need SOPS_AGE_KEY). Refusing any other key."
  export ANDROID_KEYSTORE_FILE="$ks" ANDROID_KEYSTORE_PASSWORD="$store_pw" \
         ANDROID_KEY_PASSWORD="$key_pw" ANDROID_KEY_ALIAS="$alias_"
  log "signing: ONE shared constellation key (alias $alias_)"
}

# Re-sign whatever gradle produced (debug/unsigned) with the shared key and
# prove the result. Mirrors cloud-chat-fork-engine.sh::_enforce_signature.
_enforce_signature() {
  local apk="$1" bt zipalign apksigner
  [ -f "$apk" ] || die "sign-enforce: missing APK $apk"
  _resolve_signing
  [ -n "${ANDROID_HOME:-}" ] || die "ANDROID_HOME is not set"
  bt="$(ls -d "$ANDROID_HOME"/build-tools/* 2>/dev/null | sort -V | tail -1)"
  zipalign="$bt/zipalign"; apksigner="$bt/apksigner"
  [ -x "$apksigner" ] || die "sign-enforce: apksigner missing (bt=$bt)"
  "$zipalign" -f -p 4 "$apk" "${apk}.aln" 2>/dev/null && mv -f "${apk}.aln" "$apk" || rm -f "${apk}.aln"
  "$apksigner" sign --ks "$ANDROID_KEYSTORE_FILE" --ks-pass "pass:$ANDROID_KEYSTORE_PASSWORD" \
    --ks-key-alias "$ANDROID_KEY_ALIAS" --key-pass "pass:${ANDROID_KEY_PASSWORD:-$ANDROID_KEYSTORE_PASSWORD}" \
    "$apk" || die "sign-enforce: re-sign with shared key failed for $apk"
  rm -f "${apk}.idsig"
  "$apksigner" verify "$apk" >/dev/null 2>&1 \
    || die "sign-enforce: FATAL $(basename "$apk") not validly signed after shared-key re-sign"
  log "sign-enforce: OK $(basename "$apk") signed by the ONE shared constellation key"
}

# Prove the built APK really is OUR application id (a de-clouding regression
# guard: upstream appId must never leak back in).
_assert_apk_identity() {
  local apk="$1"
  local bt dump
  [ -n "${ANDROID_HOME:-}" ] || die "ANDROID_HOME is not set"
  bt="$(ls -d "$ANDROID_HOME"/build-tools/* 2>/dev/null | sort -V | tail -1)"
  dump="$("$bt/aapt" dump badging "$apk" 2>/dev/null | grep -E "^package: name=" || true)"
  echo "$dump" | grep -q "name='$APP_ID'" \
    || die "identity: FATAL $(basename "$apk") has package $(echo "$dump" | head -1) — expected $APP_ID"
  log "identity: OK $(basename "$apk") is $APP_ID"
}

# Prove the built APK actually CARRIES AN APPLICATION (#513).
#
# The white-page outage shipped green: `yarn bundle` → `cap sync` → gradle is a
# chain in which every link succeeds on an empty payload. cap sync copies
# whatever dist/ holds, including nothing; gradle wraps that in a structurally
# perfect APK; apksigner signs it; aapt confirms the package id; the release
# uploads. Every gate in this engine passed on an app that could not boot,
# because not one of them looked INSIDE the zip.
#
# So look inside the zip. Floors are declared in build.json::release
# .artifact_assert — bytes and presence of the real payload, never a filename in
# a manifest, because an empty index.html has the right filename too.
_assert_apk_payload() {
  local apk="$1"
  [ -f "$apk" ] || die "payload: missing APK $apk"
  command -v python3 >/dev/null 2>&1 \
    || die "payload: python3 not on PATH — cannot read the APK's own table of contents, and an unread APK must never be called proven"
  jq -e '.release.artifact_assert' "$BUILD_JSON" >/dev/null 2>&1 \
    || die "payload: build.json has no release.artifact_assert — the floors this asserts against are DATA and there is no default worth trusting"
  python3 - "$apk" "$BUILD_JSON" <<'PY' || die "payload: FATAL the APK does not carry a bootable web bundle — see the lines above"
import json, sys, zipfile

apk, build_json = sys.argv[1], sys.argv[2]
cfg = json.load(open(build_json))['release']['artifact_assert']
zf = zipfile.ZipFile(apk)
sizes = {i.filename: i.file_size for i in zf.infolist()}
bad = []

entry = cfg['web_entry']
got = sizes.get(entry)
if got is None:
    bad.append('%s is ABSENT — the WebView has no document to load' % entry)
elif got < cfg['web_entry_min_bytes']:
    bad.append('%s is %d bytes, floor is %d' % (entry, got, cfg['web_entry_min_bytes']))

chunks = {n: s for n, s in sizes.items()
          if n.startswith(cfg['js_prefix']) and n.endswith('.js')}
total = sum(chunks.values())
if len(chunks) < cfg['js_min_chunks']:
    bad.append('%s holds %d .js chunks, floor is %d'
               % (cfg['js_prefix'], len(chunks), cfg['js_min_chunks']))
if total < cfg['js_min_total_bytes']:
    bad.append('%s holds %d bytes of JS, floor is %d'
               % (cfg['js_prefix'], total, cfg['js_min_total_bytes']))

for lib in cfg['native_libs']:
    got = sizes.get(lib)
    if got is None:
        bad.append('%s is ABSENT — the Rust document store cannot load' % lib)
    elif got < cfg['native_lib_min_bytes']:
        bad.append('%s is %d bytes, floor is %d'
                   % (lib, got, cfg['native_lib_min_bytes']))

for line in bad:
    print('  payload FAIL  %s' % line)
if bad:
    raise SystemExit(1)
print('  payload OK    %s %d B · %d js chunks / %d B · %s'
      % (entry, sizes[entry], len(chunks), total,
         ' '.join('%s %d B' % (l, sizes[l]) for l in cfg['native_libs'])))
PY
  log "payload: OK $(basename "$apk") carries the web bundle and the native libraries"
}

# ── materialize-fork: the source is VENDORED, nothing to clone ────────
step_materialize_fork() {
  log "materialize-fork: no-op — Cloud Notes is vendored at the app root (no .git); revision pinned in build.json"
}

# ── build-fork: the full three-stage build ────────────────────────────
step_build_fork() {
  cd "$APP_ROOT"

  [ -f yarn.lock ] || die "no yarn.lock at the app root — this is not the Cloud Notes tree"
  [ -f packages/frontend/apps/android/package.json ] || die "android workspace missing — incomplete tree"

  # Node engines require >=22.12.0 <23.0.0; fail loudly rather than build
  # with the wrong interpreter.
  if command -v node >/dev/null 2>&1; then
    node -e 'const v=process.versions.node; if (!(v>="22.12.0" && v<"23.0.0")) { console.error("node "+v+" not in engines range"); process.exit(1); }' \
      || die "node version outside the tree's engines range (>=22.12.0 <23.0.0)"
  fi

  log "build-fork: yarn install (Cloud Notes monorepo, Yarn 4.18.0)"
  # --immutable and nothing else: on CI, Yarn 4 treats CI=true as immutable
  # anyway, so a fallback would fail equally — and silently regenerating the
  # lock on CI is drift. The committed yarn.lock already reflects the PRUNED
  # workspaces (packages/backend, packages/common/native); if it ever stops
  # matching the tree, regenerate it locally and commit it.
  yarn install --immutable

  log "build-fork: web bundle (rspack) → packages/frontend/apps/android/dist"
  yarn cloud-notes @cloud-notes/android build

  log "build-fork: cap sync → App android assets"
  yarn workspace @cloud-notes/android sync

  log "build-fork: rust cross toolchain (aarch64-linux-android)"
  # Gradle's mozilla-rust-android-gradle plugin shells out to cargo-ndk and
  # needs the target std present, so make both true here (idempotently) —
  # upstream CI relies on the same pair.
  rustup target list --installed 2>/dev/null | grep -q '^aarch64-linux-android$' \
    || rustup target add aarch64-linux-android
  command -v cargo-ndk >/dev/null 2>&1 || cargo install cargo-ndk --locked

  log "build-fork: gradle assemble (${FLAVOR}Release)"
  cd "$APP_ROOT/packages/frontend/apps/android/App"
  # Upstream's gradle/gradle-daemon-jvm.properties pins the Gradle daemon to a
  # JetBrains JDK 21 that Gradle then fetches from api.foojay.io; the runner's
  # JDK 21 (setup-java) is another vendor, so every build went to the network
  # and died when foojay answered HTTP 400. The daemon needs a JDK 21, not that
  # vendor: drop the criteria and run on the JDK the workflow provisioned.
  jv="$(java -XshowSettings:properties -version 2>&1 | sed -n 's/^ *java.specification.version = //p')"
  [ "$jv" = 21 ] || die "build-fork: the daemon needs JDK 21, java on PATH is '${jv:-unknown}'"
  rm -f gradle/gradle-daemon-jvm.properties
  # --stacktrace: AGP 8 hides package-level failures in problems-report.html;
  # the fleet needs the CAUSE in the log, not in a file nobody reads.
  ./gradlew --no-daemon --stacktrace ":app:assemble${FLAVOR^}Release"

  APK="$(find "$APP_ROOT/packages/frontend/apps/android/App/app/build/outputs/apk/${FLAVOR}/release" -name '*.apk' | head -1)"
  [ -n "$APK" ] || die "build-fork: no APK under outputs/apk/${FLAVOR}/release"

  mkdir -p "$DIST_DIR"
  _enforce_signature "$APK"
  _assert_apk_identity "$APK"
  _assert_apk_payload "$APK"

  cp "$APK" "$DIST_DIR/$ASSET"
  log "build-fork: OK $DIST_DIR/$ASSET"
}

# ── publish-fork: oras push to GHCR ───────────────────────────────────
step_publish_fork() {
  local ref media
  ref="$(_json '.release.ghcr.registry')/$(_json '.release.ghcr.namespace')/$IMG"
  media="$(_json '.release.ghcr.media_type')"
  [ -n "$ref" ] || die "publish-fork: .release.ghcr.registry/namespace empty"
  [ -f "$DIST_DIR/$ASSET" ] || die "publish-fork: $DIST_DIR/$ASSET missing — run build-fork first"
  command -v oras >/dev/null 2>&1 || die "publish-fork: oras not on PATH"
  local creds=()
  [ -n "${GH_TOKEN:-}" ] && creds=(--username diegonmarcos --password "$GH_TOKEN")
  ( cd "$DIST_DIR" && oras push "${creds[@]}" "$ref" "$ASSET:$media" --artifact-type "$media" ) \
    || die "publish-fork: oras push failed"
  log "publish-fork: OK $ref ← $ASSET"
}

# ── gh-release-fork: rolling GitHub Release ───────────────────────────
step_gh_release_fork() {
  local tag aname
  tag="$(_json '.release.gh_release.rolling_tag')"
  [ -n "$tag" ] || tag="latest"
  [ -f "$DIST_DIR/$ASSET" ] || die "gh-release-fork: $DIST_DIR/$ASSET missing — run build-fork first"
  command -v gh >/dev/null 2>&1 || die "gh-release-fork: gh not on PATH"
  ( cd "$DIST_DIR" && sha256sum "$ASSET" | awk '{print $1}' > "$ASSET.sha256" )
  if ! gh release view "$tag" >/dev/null 2>&1; then
    # --latest: this IS the rolling head every /releases/latest/download/ URL
    # resolves through. Unflagged, gh recomputes the pointer by recency, and
    # cloud-android-release-latest-audit.sh fails the call as a hijacker.
    gh release create "$tag" --title "$tag" --generate-notes --latest >/dev/null 2>&1 || true
  fi
  sh "${GITHUB_WORKSPACE:-$(git -C "$SCRIPT_DIR" rev-parse --show-toplevel)}/1_cicd/dist/scripts/cloud-android-release-swap.sh" "$tag" "$DIST_DIR/$ASSET" "$DIST_DIR/$ASSET.sha256" \
    || die "gh-release-fork: upload failed"
  # Re-pin: a per-tag release created since may hold the pointer; take it back.
  gh release edit "$tag" --latest >/dev/null 2>&1 || true
  log "gh-release-fork: OK $ASSET + .sha256 on release $tag"
}

step_asset_path() { printf '%s\n' "$DIST_DIR/$ASSET"; }

step_clean() { rm -rf "$DIST_DIR"; }

usage() { sed -n '5,28p' "$0" | sed 's/^# \?//'; }

CMD="${1:-help}"
case "$CMD" in
  materialize-fork) step_materialize_fork "$@" ;;
  build-fork)       step_build_fork "$@" ;;
  publish-fork)     step_publish_fork "$@" ;;
  gh-release-fork)  step_gh_release_fork "$@" ;;
  asset-path)       step_asset_path ;;
  clean)            step_clean ;;
  help|--help|-h)   usage ;;
  *) die "unknown command: $CMD (see ./build.sh help)" ;;
esac