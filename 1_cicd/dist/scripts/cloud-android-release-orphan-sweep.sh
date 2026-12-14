# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-release-orphan-sweep.sh ───
#!/bin/sh
# cloud-android-release-orphan-sweep -- delete the temporary assets a cancelled release swap left on a release.
#
# cloud-android-release-swap.sh uploads <name>.swap-<pid> and renames the live asset to <name>.old-<pid>; a Ship cancelled
# between those steps leaves one of them behind. The swap script sweeps the siblings of the files it ships, but an app that
# rarely ships keeps its leftover for weeks: this sweeps the whole release. It deletes ONLY names matching
# ^.+\.(swap|old)-[0-9]+$ and never any other name (myswap.apk, app.apk, app.apk.sha256 are untouched).
# An asset younger than SWEEP_MIN_AGE_MIN minutes (default 120) is skipped: it may belong to a Ship still swapping.
#
# USAGE  cloud-android-release-orphan-sweep.sh <tag>      (GH_TOKEN / gh auth)
# ENV    SWAP_REPO=<owner/repo> (default: the cwd repo)   SWEEP_MIN_AGE_MIN=120
set -eu
TAG="${1:?usage: cloud-android-release-orphan-sweep.sh <tag>}"
REPO="${SWAP_REPO:-$(gh repo view --json nameWithOwner --jq .nameWithOwner)}"
MIN="${SWEEP_MIN_AGE_MIN:-120}"; NOW="$(date +%s)"
LIST="$(gh api "repos/$REPO/releases/tags/$TAG" --jq '.assets[] | "\(.id) \(.name) \(.created_at)"')"
printf '%s\n' "$LIST" | while read -r id name created; do
    [ -n "$id" ] || continue
    printf '%s\n' "$name" | grep -Eq '^.+\.(swap|old)-[0-9]+$' || continue
    if [ -n "${created:-}" ] && ts="$(date -d "$created" +%s 2>/dev/null)" && [ $((NOW - ts)) -lt $((MIN * 60)) ]; then
        echo "orphan-sweep: keeping $name (younger than ${MIN} min)"; continue
    fi
    if gh api -X DELETE "repos/$REPO/releases/assets/$id" >/dev/null; then echo "orphan-sweep: deleted $name from $TAG"; else echo "orphan-sweep: could not delete $name" >&2; fi
done
echo "orphan-sweep: done on $TAG"
