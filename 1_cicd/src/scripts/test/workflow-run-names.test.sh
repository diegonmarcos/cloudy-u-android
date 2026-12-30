#!/usr/bin/env bash
# workflow-run-names.test.sh — every `on.workflow_run.workflows` entry matches exactly one workflow `name:`, read as GitHub
# reads it: a filter pattern, where `+` and `?` are operators. A full name holding "build + push" matches nothing and the
# workflow never starts, with no error anywhere. Offline, python3 (+PyYAML); the two mutants must go red.
set -euo pipefail
cd "$(dirname "$0")/../../../.."
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
# check <workflow dir>
check() {
  python3 - "$1" <<'PY'
import glob, re, sys, yaml
docs = {f: yaml.safe_load(open(f, encoding="utf-8")) for f in glob.glob(sys.argv[1] + "/*.yml")}
names = [d["name"] for d in docs.values() if "name" in d]
def regex(p):
    tokens = re.findall(r"\\.|\[[^\]]*\]|\*\*|.", p)
    return "".join(".*" if t == "**" else "[^/]*" if t == "*" else t if t in ("?", "+") or len(t) > 1 else re.escape(t) for t in tokens)
bad = []
for f, d in sorted(docs.items()):
    on = d.get(True, d.get("on"))  # YAML 1.1 reads the key `on` as true
    run = on.get("workflow_run") if isinstance(on, dict) else None
    for p in (run or {}).get("workflows", []):
        n = sum(bool(re.fullmatch(regex(p), name)) for name in names)
        if n != 1:
            bad.append(f"{f}: \"{p}\" matches {n} workflow names")
sys.exit("\n".join(bad) or 0)
PY
}
check .github/workflows || { echo "FAIL workflow_run names"; exit 1; }
# mutant <label> <replacement for one trigger entry>
mutant() {
  rm -rf "$tmp/w"; cp -r .github/workflows "$tmp/w"
  sed -i "s|\"Ship → Cloud Wallet APK\*\"|\"$2\"|" "$tmp/w/webapps-nav-sync.yml"
  grep -qF "\"$2\"" "$tmp/w/webapps-nav-sync.yml" || { echo "FAIL mutant not planted: $1"; exit 1; }
  if check "$tmp/w" 2>/dev/null; then echo "FAIL mutant survived: $1"; exit 1; fi
}
mutant "a full name with a + operator" "Ship → Cloud Wallet APK (build + push to GHCR via ORAS + attach to GH Release)"
mutant "a name no workflow has" "Ship → No Such App*"
echo "ok: every workflow_run trigger name matches one workflow (mutants red)"
