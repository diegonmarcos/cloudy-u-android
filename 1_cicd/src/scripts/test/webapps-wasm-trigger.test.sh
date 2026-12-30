#!/usr/bin/env bash
# webapps-wasm-trigger.test.sh (#2441) — every workflow that publishes a <slug>.wasm.zip is in webapps-nav-sync.yml's workflow_run list,
# so its publish reaches the live WebApps pages. Offline; the mutant (one workflow dropped from the list) must go red.
# The list holds filter patterns: `+` is an operator there, so a full name with "build + push" matches nothing; such a name is listed as its part before " (" plus `*`.
# `--write` (run by the workflow engine, sh build.sh workflow) rewrites the list from 1_cicd/src/cicd, so a Ship that gains a wasm job is added by the regeneration.
set -euo pipefail
cd "$(dirname "$0")/../../../.."
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
# check <webapps-nav-sync.yml> <workflow dir> [write]
check() {
  python3 - "$@" <<'PY'
import glob, re, sys
text = open(sys.argv[1], encoding="utf-8").read()
listed = set(re.findall(r'^      - "(Ship → .*)"$', text, re.M))
want = set()
for f in glob.glob(sys.argv[2] + "/[!_]*.yml"):
    t = open(f, encoding="utf-8").read()
    n = re.search(r'^name: "(Ship → .*)"$', t, re.M)
    if n and (".wasm.zip" in t or "uses: ./.github/workflows/_ship-wasm.yml" in t):
        name = n.group(1)
        want.add(name.split(" (")[0] + "*" if re.search(r"[*?+\[\]!]", name) else name)
if want and sys.argv[3:]:
    block = "    workflows:\n" + "".join(f'      - "{n}"\n' for n in sorted(want))
    open(sys.argv[1], "w", encoding="utf-8").write(re.sub(r'    workflows:\n(      - .*\n)*', lambda _: block, text, count=1))
elif not want or want != listed:
    sys.exit(f"missing from the list: {sorted(want - listed)}; listed but no publisher: {sorted(listed - want)}")
PY
}
if [ "${1:-}" = --write ]; then check 1_cicd/src/cicd/webapps-nav-sync.yml 1_cicd/src/cicd write; exit 0; fi
wf=.github/workflows/webapps-nav-sync.yml
check "$wf" .github/workflows || { echo "FAIL webapps wasm trigger"; exit 1; }
awk '/^      - "Ship / && !d {d=1; next} {print}' "$wf" > "$tmp/m.yml"
if check "$tmp/m.yml" .github/workflows 2>/dev/null; then echo "FAIL mutant survived: a publisher dropped from the list"; exit 1; fi
echo "ok: every web-build publisher triggers the WebApps regenerate (mutant red)"
