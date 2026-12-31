# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-release-orphan-sweep.sh ───
#!/bin/sh
# cloud-android-release-orphan-sweep -- delete the temporary assets a cancelled release swap left on a release.
#
# cloud-android-release-swap.sh uploads <name>.swap-<pid> and renames the live asset to <name>.old-<pid>; a Ship cancelled
# between those steps leaves one of them behind. The swap script settles the siblings of the files it ships, but an app that
# rarely ships keeps its leftover for weeks: this sweeps the whole release, by the swap's own rule. It touches ONLY names
# matching ^.+\.(swap|old)-[0-9]+$ and never any other name (myswap.apk, app.apk, app.apk.sha256 are untouched):
#   <name>.swap-N  deleted
#   <name>.old-N   renamed back to <name> when that is missing (it may be the only copy), deleted when <name> is there
# An asset whose updated_at (the rename time) is younger than SWEEP_MIN_AGE_MIN minutes (default 10) is skipped: it may
# belong to a Ship still swapping. A missing updated_at or a failed lookup touches nothing.
#
# USAGE  cloud-android-release-orphan-sweep.sh <tag>      (GH_TOKEN / gh auth)
# ENV    SWAP_REPO=<owner/repo> (default: the cwd repo)   SWEEP_MIN_AGE_MIN=10
set -eu
TAG="${1:?usage: cloud-android-release-orphan-sweep.sh <tag>}"
REPO="${SWAP_REPO:-$(gh repo view --json nameWithOwner --jq .nameWithOwner)}"
MIN="${SWEEP_MIN_AGE_MIN:-10}"; NOW="$(date +%s)"
LIST="$(gh api "repos/$REPO/releases/tags/$TAG" --jq '.assets[] | "\(.id) \(.name) \(.updated_at)"')"
# newest first: of several .old copies of one missing name, the latest takes the name back
printf '%s\n' "$LIST" | sort -k3r | while read -r id name at; do
    [ -n "$id" ] || continue
    printf '%s\n' "$name" | grep -Eq '^.+\.(swap|old)-[0-9]+$' || continue
    if ! { [ -n "${at:-}" ] && ts="$(date -d "$at" +%s 2>/dev/null)" && [ $((NOW - ts)) -ge $((MIN * 60)) ]; }; then
        echo "orphan-sweep: keeping $name (not known to be older than ${MIN} min)"; continue
    fi
    case "${name##*.}" in
        old-*)
            live="${name%.old-*}"
            # read now, not from LIST: an earlier iteration or a Ship may have filled the name
            if ! have="$(gh api "repos/$REPO/releases/tags/$TAG" --jq ".assets[] | select(.name==\"$live\") | .id")"; then
                echo "orphan-sweep: cannot read $TAG; $name left as it is" >&2; continue
            fi
            if [ -z "$have" ]; then
                if gh api -X PATCH "repos/$REPO/releases/assets/$id" -f name="$live" >/dev/null; then echo "orphan-sweep: restored $live from $name on $TAG"; else echo "orphan-sweep: could not restore $live from $name" >&2; fi
                continue
            fi ;;
    esac
    if gh api -X DELETE "repos/$REPO/releases/assets/$id" >/dev/null; then echo "orphan-sweep: deleted $name from $TAG"; else echo "orphan-sweep: could not delete $name" >&2; fi
done
echo "orphan-sweep: done on $TAG"
