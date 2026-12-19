# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-taxonomy-c3-copy.sh ───
#!/bin/sh
# cloud-android-taxonomy-c3-copy -- #2210: ac_cloud-c3/data/ci_taxonomy.json is a byte-equal DERIVED copy of
# 1_cicd/src/data/ci-taxonomy.json (Cloud C3 reads it as a bundled asset). The workflow generator calls this, so every taxonomy
# commit carries both files and Ship Cloud C3 never goes red on a stale copy.
#   cloud-android-taxonomy-c3-copy.sh [ROOT]          write the copy
#   cloud-android-taxonomy-c3-copy.sh --check [ROOT]  exit 1 when the copy differs
set -eu
mode=write
[ "${1:-}" = "--check" ] && { mode=check; shift; }
ROOT="${1:-$(cd "$(dirname "$0")/../../.." && pwd)}"
SRC="$ROOT/1_cicd/src/data/ci-taxonomy.json"; DST="$ROOT/ac_cloud-c3/data/ci_taxonomy.json"
[ -f "$SRC" ] || { echo "taxonomy copy: $SRC missing" >&2; exit 1; }
if [ "$mode" = check ]; then
    cmp -s "$SRC" "$DST" || { echo "taxonomy copy: $DST differs from $SRC (run build.sh workflow)" >&2; exit 1; }
    exit 0
fi
[ -d "$(dirname "$DST")" ] || exit 0
cmp -s "$SRC" "$DST" || { cp "$SRC" "$DST"; echo "taxonomy copy: wrote ac_cloud-c3/data/ci_taxonomy.json"; }
