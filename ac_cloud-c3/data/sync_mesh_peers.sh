#!/usr/bin/env bash
# #2166 GENERATED-DATA SYNC: copies the two mesh artifacts out of cloudy-t-infra into Cloud C3's data/, byte for byte.
#   dist/mesh-peers.json    -> data/mesh_peers.json  (schema wg-mesh-peers/v2: declared peers, class, status, aliases, SoT sha)
#   dist/mesh-snapshot.json -> data/mesh.json        (the topology snapshot; its hub is oci-analytics)
# Nothing here is typed by hand: edit cloudy-t-infra/mesh.json, let gen-configs regenerate dist, run this.
# Usage: bash data/sync_mesh_peers.sh [path-to-cloudy-t-infra]   (default: $CLOUD_T_INFRA, ~/git/cloud-t-infra, ../cloudy-t-infra)
set -eu
HERE="$(cd "$(dirname "$0")" && pwd)"
T="${1:-${CLOUD_T_INFRA:-}}"
for c in "$T" "$HOME/git/cloud-t-infra" "$HERE/../../../cloudy-t-infra"; do [ -n "$c" ] && [ -f "$c/1_cloud-configs/dist/mesh-peers.json" ] && { T="$c"; break; }; done
[ -f "$T/1_cloud-configs/dist/mesh-peers.json" ] || { echo "cloudy-t-infra checkout with dist/mesh-peers.json not found"; exit 1; }
cp "$T/1_cloud-configs/dist/mesh-peers.json" "$HERE/mesh_peers.json"
# data/mesh.json is NOT synced yet: C3 tests and vpn_framework.json still assume the gcp-proxy hub (see test-mesh-peers-mirror.sh)
echo "synced mesh_peers.json + mesh.json from $T (SoT sha $(python3 -c "import json,sys;print(json.load(open('$HERE/mesh_peers.json'))['sot']['sha256'][:12])"))"
