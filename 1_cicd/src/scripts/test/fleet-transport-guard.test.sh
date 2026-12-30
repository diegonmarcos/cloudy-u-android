#!/usr/bin/env bash
# cloud-android-fleet-transport-guard: green on a correct tree, red on every mutant. Synthetic apps; no build, no network.
set -u
HERE="$(cd "$(dirname "$0")/.." && pwd)"; G="$HERE/cloud-android-fleet-transport-guard.py"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
FAILS=0
fixture() {
  rm -rf "$T/r"; mkdir -p "$T/r/1_cicd/src/data" "$T/r/ac_wired/app/src/main/java" "$T/r/ac_fork/app/src/main/java"
  cat > "$T/r/1_cicd/src/data/fleet-transport.json" <<'J'
{"excluded":{"ac_fork":"third-party fork"},"own_registration":{},"pending":{}}
J
  for a in wired fork; do echo "implementation project(':libs:core')" > "$T/r/ac_$a/app/build.gradle"; done
  echo '{"perms":{"grants":["fleet.endpoints","fleet.bearer"]}}' > "$T/r/ac_wired/build.json"
  echo '{"perms":{"grants":[]}}' > "$T/r/ac_fork/build.json"
  echo 'class A { fun onCreate() { FleetBoot.start(this) } }' > "$T/r/ac_wired/app/src/main/java/A.kt"
}
expect() { # <want exit> <name>
  python3 "$G" "$T/r" >"$T/out" 2>&1; got=$?
  if [ "$got" = "$1" ]; then echo "  PASS: $2"; else echo "  FAIL: $2 (exit $got)"; cat "$T/out"; FAILS=$((FAILS + 1)); fi
}
fixture; expect 0 "a wired app and an excluded fork are green"
fixture; echo 'class A' > "$T/r/ac_wired/app/src/main/java/A.kt"; expect 1 "mutant: an app links libs:core and never starts the transport"
fixture; echo '// FleetBoot.start(this)' > "$T/r/ac_wired/app/src/main/java/A.kt"; expect 1 "mutant: the start is only a comment"
fixture; echo '{"perms":{"grants":["fleet.endpoints"]}}' > "$T/r/ac_wired/build.json"; expect 1 "mutant: a started app without the bearer grant"
fixture; echo '{"perms":{"grants":["fleet.bearer"]}}' > "$T/r/ac_fork/build.json"; expect 1 "mutant: an excluded app is granted fleet.bearer"
fixture; sed -i 's/"third-party fork"/""/' "$T/r/1_cicd/src/data/fleet-transport.json"; expect 1 "mutant: an exclusion with no reason"
fixture; sed -i 's/"pending":{}/"pending":{"ac_wired":"later"}/' "$T/r/1_cicd/src/data/fleet-transport.json"; expect 1 "mutant: a wired app left in pending"
ROOT="$(cd "$HERE/../../.." && pwd)"
python3 - "$ROOT" "$HERE" <<'P' || FAILS=$((FAILS + 1))
import json, sys
cfg = json.load(open(sys.argv[1] + "/1_cicd/src/data/fleet-transport.json"))
must = {"ac_cloud-termux", "ac_cloud-nix-on-droid", "ac_cloud-matrix", "ac_cloud-keyboard", "ac_cloud-gallery", "ac_cloud-dialer", "ac_cloud-contacts"}
missing = must - set(cfg["excluded"])
print("  %s: the decided exclusions are declared %s" % ("FAIL" if missing else "PASS", sorted(missing) or ""))
sys.exit(1 if missing else 0)
P
[ "$FAILS" -eq 0 ] && echo "RESULT: PASS" || { echo "RESULT: FAIL ($FAILS)"; exit 1; }
