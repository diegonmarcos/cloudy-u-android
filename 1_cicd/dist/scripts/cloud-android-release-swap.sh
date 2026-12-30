# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-release-swap.sh ───
#!/bin/sh
# cloud-android-release-swap -- #1783 P4: replace GitHub release assets without a missing-asset window.
#
# `gh release upload --clobber` DELETES the old asset first and then uploads: for the whole transfer
# (minutes for a 200 MB APK) the release has no asset and the Store falls back to GHCR (HTTP 403 for a
# private package: "not published"), or reads a sha256 sidecar that names bytes not yet there.
# This sends the new bytes first, under a temporary name, and only then swaps the names with two
# metadata-only API calls (no transfer in between):
#   1. upload   <name>.swap-<pid>             (the live <name> is untouched for the whole transfer)
#      and verify its sha256 (#2343): a mismatch deletes the upload and leaves <name> as it was
#   2. rename   <name>      -> <name>.old-<pid>
#   3. rename   <name>.swap-<pid> -> <name>   (step 3 failing renames the old asset back)
#   4. delete   <name>.old-<pid>
# A Ship cancelled between steps 1 and 4 leaves a <name>.swap-<pid> or <name>.old-<pid> behind: before each upload the run
# deletes the exact-name siblings (<name>.swap-<digits> / <name>.old-<digits>) of a pid other than its own and logs each.
# However this run itself ends (failure, cancel signal), its own temporaries go with it: the live name gets the old asset back
# if it was freed and not refilled, and this run's .swap-<pid> is deleted. Only a killed runner leaves one to the sweeps.
# GitHub has no atomic asset swap; the remaining gap is steps 2-3, two API round trips.
# Sidecars (<name>.sha256) are swapped the same way, the APK first and the sidecar last.
# #1783 P5 EQUAL CONTENT IS NOT A NEW VERSION: a file whose sha256 equals the `digest` GitHub reports for the asset of that
# name already on the release is not uploaded at all (the asset's updated_at does not move, so no phone is offered an update).
# Fail-open: no digest on the old asset (or the lookup failing) means upload as before. SWAP_FORCE=1 uploads regardless.
#
# USAGE  cloud-android-release-swap.sh <tag> <file>...      (GH_TOKEN / gh auth as for `gh release upload`)
# ENV    SWAP_REPO=<owner/repo> (default: the cwd repo)   SWAP_SFX=<digits> (tests only: this run's suffix instead of the pid)
set -eu
TAG="${1:?usage: cloud-android-release-swap.sh <tag> <file>...}"; shift
[ $# -gt 0 ] || { echo "release-swap: no files" >&2; exit 2; }
REPO="${SWAP_REPO:-${GITHUB_REPOSITORY:-$(gh repo view --json nameWithOwner --jq .nameWithOwner)}}"
TMP="$(mktemp -d)"; name=""; tmpn=""; oldn=""; pending=""
cleanup() {
    rc=$?; trap - EXIT; set +e
    if [ -n "$pending" ]; then
        back="$(_id "$oldn")"
        if [ -n "$back" ] && [ -z "$(_id "$name")" ]; then _rename "$back" "$name" && echo "release-swap: restored the old $name" >&2; fi
        left="$(_id "$tmpn")"
        [ -z "$left" ] || { gh api -X DELETE "repos/$REPO/releases/assets/$left" >/dev/null && echo "release-swap: removed own $tmpn" >&2; }
    fi
    rm -rf "$TMP"; exit "$rc"
}
trap cleanup EXIT; trap 'exit 130' INT; trap 'exit 143' TERM
SFX="${SWAP_SFX:-$$}"

# The id of the asset named $1; empty when the release has none. A lookup that FAILS is not "no asset": piped into head it was
# read as one, the new upload was then renamed onto the live name and GitHub refused with 422 (run 52843932512). So it is
# retried and, still failing, stops the swap with the live asset untouched.
_id() {
    for _n in 1 2 3; do
        if _out="$(gh api "repos/$REPO/releases/tags/$TAG" --jq ".assets[] | select(.name==\"$1\") | .id")"; then
            printf '%s\n' "$_out" | head -n1; return 0
        fi
        [ "$_n" = 3 ] || sleep "$_n"
    done
    echo "release-swap: cannot read the assets of $TAG" >&2; return 1
}
_digest() { gh api "repos/$REPO/releases/tags/$TAG" --jq ".assets[] | select(.name==\"$1\") | .digest // empty" 2>/dev/null | head -n1 || true; }
_list() { gh api "repos/$REPO/releases/tags/$TAG" --jq '.assets[] | "\(.id) \(.name)"' 2>/dev/null || true; }
_rename() { gh api -X PATCH "repos/$REPO/releases/assets/$1" -f name="$2" >/dev/null; }

for f in "$@"; do
    name="$(basename "$f")"; tmpn="$name.swap-$SFX"; oldn="$name.old-$SFX"
    [ -f "$f" ] || { echo "release-swap: no such file $f" >&2; exit 2; }
    # sweep leftovers of cancelled runs: strictly <name>.swap-<digits> / <name>.old-<digits>, never this run's $SFX
    _list | while read -r sid sn; do
        case "$sn" in "$name".swap-*|"$name".old-*) ;; *) continue ;; esac
        sx="${sn##*-}"
        case "$sx" in ''|*[!0-9]*) continue ;; esac
        { [ "$sn" = "$name.swap-$sx" ] || [ "$sn" = "$name.old-$sx" ]; } && [ "$sx" != "$SFX" ] || continue
        if gh api -X DELETE "repos/$REPO/releases/assets/$sid" >/dev/null; then echo "release-swap: swept stale $sn from $TAG"; else echo "release-swap: could not sweep $sn (harmless)" >&2; fi
    done
    if [ "${SWAP_FORCE:-0}" != 1 ]; then
        want="sha256:$(sha256sum "$f" | cut -d' ' -f1)"; have="$(_digest "$name")"
        if [ -n "$have" ] && [ "$have" = "$want" ]; then
            echo "release-swap: $name is unchanged on $TAG (same sha256): not uploaded"
            continue
        fi
    fi
    cp "$f" "$TMP/$tmpn"
    pending=1
    gh release upload "$TAG" "$TMP/$tmpn" -R "$REPO"
    new_id="$(_id "$tmpn")"
    [ -n "$new_id" ] || { echo "release-swap: uploaded $tmpn but it is not on $TAG" >&2; exit 1; }
    # #2343 the uploaded bytes are verified BEFORE the live asset is touched: GitHub's own digest, else the asset downloaded back
    want="sha256:$(sha256sum "$f" | cut -d' ' -f1)"; got="$(_digest "$tmpn")"
    [ -n "$got" ] || got="sha256:$(gh api -H 'Accept: application/octet-stream' "repos/$REPO/releases/assets/$new_id" | sha256sum | cut -d' ' -f1)"
    if [ "$got" != "$want" ]; then
        gh api -X DELETE "repos/$REPO/releases/assets/$new_id" >/dev/null || true
        echo "release-swap: checksum mismatch on the uploaded $tmpn (want $want, got $got); $name left as it was" >&2; exit 1
    fi
    old_id="$(_id "$name")"
    if [ -n "$old_id" ]; then
        _rename "$old_id" "$oldn"
        _rename "$new_id" "$name" || { _rename "$old_id" "$name"; echo "release-swap: could not rename $tmpn to $name; old asset restored" >&2; exit 1; }
        gh api -X DELETE "repos/$REPO/releases/assets/$old_id" >/dev/null || echo "release-swap: leftover $oldn on $TAG (harmless)" >&2
    else
        _rename "$new_id" "$name"
    fi
    pending=""
    rm -f "$TMP/$tmpn"
done
