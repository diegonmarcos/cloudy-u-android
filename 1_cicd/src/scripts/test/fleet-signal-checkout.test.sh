#!/usr/bin/env bash
# #2220 #2221: an action of cloudy-t-infra is used from a CHECKOUT, never as `uses: diegonmarcos/cloudy-t-infra/...@ref`. The runner copies a remote
# action's whole repository tarball and dies in "Set up job" on the first dangling symlink, and that tree has links into a sibling repository by design.
# Each job that uses ./.fleet-t-infra/... must check the repository out to that path first, with the action and its script in the sparse set.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT

check() { # check <dir of workflow yml>
  python3 - "$1" <<'PY'
import glob, sys, yaml
bad = []
for f in sorted(glob.glob(sys.argv[1] + "/*.yml")):
    text = open(f).read()
    if "cloudy-t-infra" not in text and ".fleet-t-infra" not in text:
        continue
    for job, j in (yaml.safe_load(text).get("jobs") or {}).items():
        have = set()
        for s in j.get("steps") or []:
            uses, w = str(s.get("uses", "")), s.get("with") or {}
            if uses.startswith("diegonmarcos/cloudy-t-infra/"):
                bad.append(f"{f}:{job}: remote action {uses}")
            if uses.startswith("actions/checkout@") and w.get("repository") == "diegonmarcos/cloudy-t-infra" and w.get("path") == ".fleet-t-infra":
                have = set(str(w.get("sparse-checkout", "")).split())
            if uses.startswith("./.fleet-t-infra/"):
                need = {uses[len("./.fleet-t-infra/"):], "1_cicd/dist/scripts"}
                if not need <= have:
                    bad.append(f"{f}:{job}: {uses} without a prior checkout of {sorted(need)}")
print("\n".join(bad))
sys.exit(1 if bad else 0)
PY
}

for d in "$ROOT/1_cicd/src/cicd" "$ROOT/.github/workflows"; do
  if out="$(check "$d")"; then ok "${d#"$ROOT"/}: every cloudy-t-infra action is used from its checkout"; else fail "${d#"$ROOT"/}: $out"; fi
done

SRC="$ROOT/1_cicd/src/cicd/_ship-wasm.yml"
mutant() { # mutant <name> <sed expression>
  mkdir -p "$W/$1"; sed "$2" "$SRC" > "$W/$1/_ship-wasm.yml"
  cmp -s "$SRC" "$W/$1/_ship-wasm.yml" && { fail "mutant $1 changed nothing"; return; }
  if check "$W/$1" >/dev/null; then fail "mutant $1 passes the guard"; else ok "mutant $1 is red"; fi
}
mutant remote-action 's|uses: ./.fleet-t-infra/.github/actions/fleet-signal|uses: diegonmarcos/cloudy-t-infra/.github/actions/fleet-signal@main|'
mutant no-checkout 's|repository: diegonmarcos/cloudy-t-infra|repository: diegonmarcos/other|'
mutant no-script '/^ *1_cicd\/dist\/scripts$/d'

[ "$FAILURES" = 0 ]
