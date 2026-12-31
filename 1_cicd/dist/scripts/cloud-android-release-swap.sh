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
# However this run itself ends (failure, cancel signal), its own temporaries go with it: its .old-<pid> takes the live name
# back if that is free and is deleted if not, and its .swap-<pid> is deleted. A rename whose answer is lost ("unexpected end
# of JSON input") may have happened: the release is read back before it counts as failed.
# Upload, rename and delete are each tried 3 times (GitHub HTTP 500, run 52857669237).
# A killed runner (time limit) runs no cleanup, so before each upload the run settles the exact-name siblings of a suffix other
# than its own that are older than SWAP_STALE_MIN minutes (updated_at; younger may be another run still publishing this asset:
# a push and a dispatch Ship can overlap): <name>.swap-<digits> is deleted; <name>.old-<digits> takes the live name back if
# that is missing and is deleted if not. The suffix is run id + pid, so two runners never share a temporary name.
# GitHub has no atomic asset swap; the remaining gap is steps 2-3, two API round trips.
# Sidecars (<name>.sha256) are swapped the same way, the APK first and the sidecar last.
# #1783 P5 EQUAL CONTENT IS NOT A NEW VERSION: a file whose sha256 equals the `digest` GitHub reports for the asset of that
# name already on the release is not uploaded at all (the asset's updated_at does not move, so no phone is offered an update).
# Fail-open: no digest on the old asset (or the lookup failing) means upload as before. SWAP_FORCE=1 uploads regardless.
#
# USAGE  cloud-android-release-swap.sh <tag> <file>...      (GH_TOKEN / gh auth as for `gh release upload`)
# ENV    SWAP_REPO=<owner/repo> (default: the cwd repo)   SWAP_STALE_MIN=10   SWAP_SFX=<digits> (tests only: this run's suffix)
set -eu
TAG="${1:?usage: cloud-android-release-swap.sh <tag> <file>...}"; shift
[ $# -gt 0 ] || { echo "release-swap: no files" >&2; exit 2; }
REPO="${SWAP_REPO:-${GITHUB_REPOSITORY:-$(gh repo view --json nameWithOwner --jq .nameWithOwner)}}"
TMP="$(mktemp -d)"; name=""; tmpn=""; oldn=""; pending=""
cleanup() {
    rc=$?; trap - EXIT; set +e
    if [ -n "$pending" ]; then
        back="$(_id "$oldn")"
        [ -z "$back" ] || _settle "$back" "$oldn"
        left="$(_id "$tmpn")"
        [ -z "$left" ] || { gh api -X DELETE "repos/$REPO/releases/assets/$left" >/dev/null && echo "release-swap: removed own $tmpn" >&2; }
    fi
    rm -rf "$TMP"; exit "$rc"
}
trap cleanup EXIT; trap 'exit 130' INT; trap 'exit 143' TERM
SFX="${SWAP_SFX:-${GITHUB_RUN_ID:-}$$}"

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
_list() { gh api "repos/$REPO/releases/tags/$TAG" --jq '.assets[] | "\(.id) \(.name) \(.updated_at)"' 2>/dev/null || true; }
# True when asset $1 is named $2 afterwards, whether or not GitHub's answer arrived.
_rename() {
    for _r in 1 2 3; do
        gh api -X PATCH "repos/$REPO/releases/assets/$1" -f name="$2" >/dev/null && return 0
        [ "$(_id "$2")" = "$1" ] && return 0
        [ "$_r" = 3 ] || sleep "$_r"
    done
    return 1
}
_delete() {
    for _d in 1 2 3; do
        gh api -X DELETE "repos/$REPO/releases/assets/$1" >/dev/null && return 0
        [ "$_d" = 3 ] || sleep "$_d"
    done
    return 1
}
# Finish or roll back the old copy $2 (id $1) of $name. A failed lookup touches nothing: it may be the only copy.
_settle() {
    _live="$(_id "$name")" || return 1
    if [ -z "$_live" ]; then _rename "$1" "$name" && echo "release-swap: restored $name from $2" >&2
    else _delete "$1" && echo "release-swap: removed $2" >&2; fi
}

for f in "$@"; do
    name="$(basename "$f")"; tmpn="$name.swap-$SFX"; oldn="$name.old-$SFX"
    [ -f "$f" ] || { echo "release-swap: no such file $f" >&2; exit 2; }
    # leftovers of dead runs: strictly <name>.swap-<digits> / <name>.old-<digits>, never this run's $SFX; newest first
    _list | sort -k3r | while read -r sid sn at; do
        case "$sn" in "$name".swap-*|"$name".old-*) ;; *) continue ;; esac
        sx="${sn##*-}"
        case "$sx" in ''|*[!0-9]*) continue ;; esac
        { [ "$sn" = "$name.swap-$sx" ] || [ "$sn" = "$name.old-$sx" ]; } && [ "$sx" != "$SFX" ] || continue
        { [ -n "$at" ] && ts="$(date -d "$at" +%s)" && [ $(($(date +%s) - ts)) -ge $((${SWAP_STALE_MIN:-10} * 60)) ]; } || continue
        if [ "$sn" = "$name.old-$sx" ]; then
            _settle "$sid" "$sn" || echo "release-swap: could not settle $sn" >&2
        elif _delete "$sid"; then echo "release-swap: swept stale $sn from $TAG"
        else echo "release-swap: could not sweep $sn (harmless)" >&2; fi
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
    for _u in 1 2 3; do
        gh release upload "$TAG" "$TMP/$tmpn" -R "$REPO" && break
        part="$(_id "$tmpn")"; [ -z "$part" ] || _delete "$part" || true   # a failed upload can leave its name taken
        [ "$_u" != 3 ] || { echo "release-swap: upload of $tmpn failed 3 times; $name left as it was" >&2; exit 1; }
        sleep "$_u"
    done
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
        _rename "$new_id" "$name" || { echo "release-swap: could not rename $tmpn to $name" >&2; exit 1; }   # the exit trap restores the old asset
        _delete "$old_id" || _settle "$old_id" "$oldn" || echo "release-swap: leftover $oldn on $TAG (the next swap removes it)" >&2
    else
        _rename "$new_id" "$name"
    fi
    pending=""
    rm -f "$TMP/$tmpn"
done
