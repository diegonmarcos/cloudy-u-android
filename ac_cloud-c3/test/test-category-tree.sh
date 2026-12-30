#!/usr/bin/env bash
# #2482 the category tree copy and its coverage. Needs the network (raw.githubusercontent.com, public repo): unreachable is unrun, never a pass.
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export PYTHONDONTWRITEBYTECODE=1
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
python3 "$HERE/../1_cicd/src/scripts/cloud_ci_fetch.py" "https://raw.githubusercontent.com/diegonmarcos/cloudy-u-containers/main/_shared/category-tree.json" -o "$W/tree.json" \
    || { echo "ERROR the source tree could not be fetched - unrun, not passing"; exit 1; }
python3 "$HERE/test/test_category_tree.py" "$HERE" "$W/tree.json"
