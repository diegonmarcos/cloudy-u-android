#!/usr/bin/env bash
# #2216 the committed gen_infra_slice.py outputs (infra_slice / routes / declarations) equal a fresh generation from the upstream commits
# data/infra_slice.json::_meta.upstream pins. A service or peer that changed without a regeneration is red here, not on a page.
# Needs the network (raw.githubusercontent.com, both repos public): unreachable is unrun, never a pass.
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export PYTHONDONTWRITEBYTECODE=1
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
pin() { python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["_meta"]["upstream"][sys.argv[2]])' "$HERE/data/infra_slice.json" "$1"; }
I="$(pin cloudy-t-infra)" && C="$(pin cloudy-u-containers)" || { echo "  FAIL data/infra_slice.json pins no upstream commits"; exit 1; }
get() { python3 "$HERE/../1_cicd/src/scripts/cloud_ci_fetch.py" "https://raw.githubusercontent.com/diegonmarcos/$1" -o "$W/$2"; }
get "cloudy-t-infra/$I/1_cloud-configs/dist/_cloud-data-consolidated.json" consolidated.json && get "cloudy-u-containers/$C/infra-sec_caddy/build.json" caddy.json \
    || { echo "ERROR the pinned upstream files could not be fetched - unrun, not passing"; exit 1; }
cp -r "$HERE/data" "$W/data"; cp "$HERE/build.json" "$W/build.json"
INFRA_SHA="$I" CONTAINERS_SHA="$C" python3 "$W/data/gen_infra_slice.py" "$W/consolidated.json" "$W/caddy.json" >/dev/null || { echo "  FAIL the generator failed"; exit 1; }
differs() { local f; for f in infra_slice routes declarations; do cmp -s "$W/data/$f.json" "$1/$f.json" || echo "$f.json"; done; }
d="$(differs "$HERE/data")"
[ -z "$d" ] || { echo "  FAIL not what gen_infra_slice.py writes from $I / $C: $(echo $d) - rerun it"; exit 1; }
echo "  PASS  infra_slice.json, routes.json and declarations.json are generated from $I / $C"
mkdir "$W/m"; cp "$HERE/data/infra_slice.json" "$HERE/data/routes.json" "$HERE/data/declarations.json" "$W/m/"
python3 -I -c 'import json,sys; d=json.load(open(sys.argv[1])); json.dump(d[1:], open(sys.argv[1],"w"), indent=1, ensure_ascii=False)' "$W/m/routes.json"
[ "$(differs "$W/m")" = routes.json ] && echo "  PASS  mutation goes red: a hand-edited row" || { echo "  FAIL mutation not caught"; exit 1; }
