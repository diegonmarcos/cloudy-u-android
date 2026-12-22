# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-wip-patch-apply.sh ───
#!/bin/sh
# cloud-android-wip-patch-apply <patch_path> — #2216 PROBE (main only, no branch): apply a wip patch committed under 1_cicd/src/data/wip/ on top of
# the checked-out commit, in the runner only (nothing is committed back). A patch is `git diff -M` text, or gzip + base64 as <name>.patch.gz.b64.
# Used by every job of wasm-platform-compile.yml and of _ship-wasm.yml when it is called as a probe (patch_path set). wip-patch-guard.yml fails when
# a wip patch is older than 7 days.
set -eu
P="${1:?usage: cloud-android-wip-patch-apply.sh <1_cicd/src/data/wip/...>}"
case "$P" in 1_cicd/src/data/wip/*) ;; *) echo "::error::patch_path must sit under 1_cicd/src/data/wip/ (got $P)"; exit 1 ;; esac
case "$P" in *..*) echo "::error::patch_path must not climb out of 1_cicd/src/data/wip/ (got $P)"; exit 1 ;; esac
test -f "$P" || { echo "::error::$P is not on main"; exit 1; }
T="${RUNNER_TEMP:-/tmp}/probe.patch"
case "$P" in
    *.gz.b64) base64 -d "$P" | gunzip > "$T" ;;
    *) cp "$P" "$T" ;;
esac
git apply --whitespace=nowarn --stat "$T" | tail -3
git apply --whitespace=nowarn "$T"
echo "applied $P"
