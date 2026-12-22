#!/usr/bin/env bash
# #2218 Network > SSO, Reverse Proxy > HTTPS/TLS and DNS > Public Layers | Private Layers: every value is read from the fleet's own source files (data/gen_net_decl.py
# into data/net_decl.json), nothing is typed into the app; an item no container declares is "not-in-fleet", never healthy. Mutations prove each guard red. Own-source: python3.
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
command -v python3 >/dev/null 2>&1 || { echo "ERROR python3 absent - unrun, not passing"; exit 1; }
if python3 -I "$HERE/test_net_decl.py" 2>&1; then
    echo "  PASS  D1-D6 net declaration: sso, tls and dns layers from the source files, honest state, no secret, mutations"
    exit 0
fi
echo "  FAIL  net declaration guard"
exit 1
