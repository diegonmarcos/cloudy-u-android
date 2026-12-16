#!/usr/bin/env bash
# workflow-source-guard.test (#2132): every .github/workflows/*.yml has a source in
# 1_cicd/src/cicd (or a reasoned no_source entry), proven on the real tree and by
# planting each way of breaking it on a throwaway tree, each of which must go RED.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
G="$ROOT/1_cicd/src/scripts/cloud-android-workflow-source-guard.py"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT

mk() {  # mk DIR: a minimal green tree
  mkdir -p "$1/.github/workflows" "$1/1_cicd/src/cicd" "$1/1_cicd/src/data"
  printf 'name: a\n' > "$1/.github/workflows/a.yml"; cp "$1/.github/workflows/a.yml" "$1/1_cicd/src/cicd/a.yml"
  printf 'name: x\n' > "$1/.github/workflows/x.yml"
  printf '{"no_source":{"x.yml":"fleet-emitted"},"paths_unmanaged":{"a.yml":"narrow trigger"}}\n' > "$1/1_cicd/src/data/workflow-sources.json"
}
green() { python3 "$G" "$1" >/dev/null 2>&1; }
red()   { ! python3 "$G" "$1" >/dev/null 2>&1; }

python3 "$G" "$ROOT" >/dev/null 2>"$WORK/real.err" && ok "the real tree: every workflow has a source or a reasoned exemption" || { fail "the real tree is red"; cat "$WORK/real.err"; }
mk "$WORK/g"; green "$WORK/g" && ok "control: the fixture is green" || fail "control: the fixture is red"
mk "$WORK/m1"; printf 'name: o\n' > "$WORK/m1/.github/workflows/orphan.yml"
red "$WORK/m1" && ok "mutation: a hand-copied workflow with no source is red" || fail "mutation: an orphan workflow was not caught"
mk "$WORK/m2"; cp "$WORK/m2/.github/workflows/x.yml" "$WORK/m2/1_cicd/src/cicd/x.yml"
red "$WORK/m2" && ok "mutation: an exemption for a workflow that now has a source is red" || fail "mutation: a stale exemption was not caught"
mk "$WORK/m3"; rm "$WORK/m3/.github/workflows/x.yml"
red "$WORK/m3" && ok "mutation: an exemption for a workflow that is gone is red" || fail "mutation: a dangling exemption was not caught"
mk "$WORK/m4"; printf '{"no_source":{"x.yml":""},"paths_unmanaged":{"a.yml":"r"}}\n' > "$WORK/m4/1_cicd/src/data/workflow-sources.json"
red "$WORK/m4" && ok "mutation: an exemption without a reason is red" || fail "mutation: a reasonless exemption was not caught"
mk "$WORK/m5"; rm "$WORK/m5/1_cicd/src/cicd/a.yml"; printf '{"no_source":{"x.yml":"r"},"paths_unmanaged":{"a.yml":"r"}}\n' > "$WORK/m5/1_cicd/src/data/workflow-sources.json"
red "$WORK/m5" && ok "mutation: a paths_unmanaged entry with no source is red" || fail "mutation: a sourceless paths_unmanaged entry was not caught"
[ "$FAILURES" -eq 0 ] && { echo "workflow-source-guard.test: green"; exit 0; } || { echo "workflow-source-guard.test: $FAILURES FAILED"; exit 1; }
