#!/usr/bin/env bash
# #2168 Stores > two rows (Workflows | Releases | Deployments): the nav shape on the shared navbar, no custom rows, every old id an alias, field parity with the former
# pages, cache-first pages, the empty-history root cause. Each guard is proven red by its own planted faults. Own-source only: python3.
set -uo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
command -v python3 >/dev/null 2>&1 || { echo "ERROR python3 absent - unrun, not passing"; exit 1; }
if python3 -I "$HERE/test_stores_2168.py" 2>&1; then
    echo "  PASS  S1-S7 stores nav shape, no custom rows, aliases, parity, cache first, empty-history root cause, mutations"
else
    echo "  FAIL  stores 2168 nav and parity guard"; exit 1
fi
