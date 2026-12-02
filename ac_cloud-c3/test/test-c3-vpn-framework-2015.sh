#!/usr/bin/env bash
# #2015 Network > VPN as the console of the 3-tier VPN framework: the generated declaration is current and resolves, nothing the pages
# render is spelled in Kotlin, a row with no reading can never be green, no key material is declared, and FIELD PARITY with the
# previous version of the pages holds (rule 16: add-only; test/fixtures/vpn-2015-before.json). Own-source only: python3.
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
command -v python3 >/dev/null 2>&1 || { echo "ERROR python3 absent - unrun, not passing"; exit 1; }
if python3 -I "$HERE/test_vpn_framework.py" 2>&1; then
    echo "  PASS  V1 vpn framework: declaration, declarative rendering, status honesty, no secrets, field parity"
    exit 0
fi
echo "  FAIL  V1 vpn framework guard"
exit 1
