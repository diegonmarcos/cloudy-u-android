#!/usr/bin/env bash
# #2167 Network > two rows (VPN, Routing): the nav shape on the shared navbar, no custom rows, every old id an alias, field parity with the former
# pages (VPN, Public Auth, Public Open, C3, DNS & Caddy), and the DNS and Caddy declarations read entry for entry from the fleet's own source files.
# Each guard is proven red by its own planted faults. Own-source only: python3.
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
command -v python3 >/dev/null 2>&1 || { echo "ERROR python3 absent - unrun, not passing"; exit 1; }
rc=0
if python3 -I "$HERE/test_network_2167.py" 2>&1; then
    echo "  PASS  N1-N5 network nav shape, no custom rows, aliases, parity, mutations"
else
    echo "  FAIL  network 2167 nav and parity guard"; rc=1
fi
if python3 -I "$HERE/test_routing_decl.py" 2>&1; then
    echo "  PASS  R1-R6 routing declarations: DNS and Caddy entries from the real source files, mutations"
else
    echo "  FAIL  routing declaration guard"; rc=1
fi
exit $rc
