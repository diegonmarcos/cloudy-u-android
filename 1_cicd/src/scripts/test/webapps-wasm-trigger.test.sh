#!/usr/bin/env bash
# webapps-wasm-trigger.test.sh (#2441) — every workflow that publishes a <slug>.wasm.zip is in webapps-nav-sync.yml's workflow_run list,
# so its publish reaches the live WebApps pages. Offline; the mutant (one workflow dropped from the list) must go red.
set -euo pipefail
cd "$(dirname "$0")/../../../.."
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
check() {
  python3 - "$1" <<'PY'
import glob, re, sys
listed = set(re.findall(r'^      - "(Ship → .*)"$', open(sys.argv[1], encoding="utf-8").read(), re.M))
want = set()
for f in glob.glob(".github/workflows/[!_]*.yml"):
    t = open(f, encoding="utf-8").read()
    n = re.search(r'^name: "(Ship → .*)"$', t, re.M)
    if n and (".wasm.zip" in t or "uses: ./.github/workflows/_ship-wasm.yml" in t):
        want.add(n.group(1))
if not want or want != listed:
    sys.exit(f"missing from the list: {sorted(want - listed)}; listed but no publisher: {sorted(listed - want)}")
PY
}
wf=.github/workflows/webapps-nav-sync.yml
check "$wf" || { echo "FAIL webapps wasm trigger"; exit 1; }
awk '/^      - "Ship / && !d {d=1; next} {print}' "$wf" > "$tmp/m.yml"
if check "$tmp/m.yml" 2>/dev/null; then echo "FAIL mutant survived: a publisher dropped from the list"; exit 1; fi
echo "ok: every web-build publisher triggers the WebApps regenerate (mutant red)"
