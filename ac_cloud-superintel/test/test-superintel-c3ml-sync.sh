#!/usr/bin/env bash
# #2217 A3 Cloud SI's tiny specialists are held to the C3 ML Routing gateway by ONE golden file. This tester keeps the
# phone's copies equal to the gateway's sources in cloudy-u-containers (public), so SpecialistsRouteCasesTest runs the
# gateway's own cases on the gateway's own inputs:
#   C1 test/fixtures/c3ml/route-cases.json is byte-for-byte infra-ai_c3-ml-routing-api/src/crate/data/route-cases.json
#   C2 test/fixtures/c3ml/device-bundle.json is what the gateway serves at GET /v1/experts/device: version 1, its
#      prompt-guard.json, the `patterns` of _shared/jev-gate/jev-gate.json::redact and build.json's meta_gate (no _doc keys)
#   C3 WhatlangData.kt names the whatlang version the gateway's Cargo.lock pins (the tables are that crate's)
# Sources: $C3ML_SRC (a cloudy-u-containers checkout) when set, else the public repository's main over HTTPS (3 tries;
# an unreachable source is RED, never a silent pass).
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
FAIL=0
fetch() {   # fetch REL OUT
  if [ -n "${C3ML_SRC:-}" ]; then cp "$C3ML_SRC/$1" "$2"; return; fi
  python3 - "$1" "$2" <<'PY'
import sys, time, urllib.request
url = "https://raw.githubusercontent.com/diegonmarcos/cloudy-u-containers/main/" + sys.argv[1]
for i in range(3):
    try:
        open(sys.argv[2], "wb").write(urllib.request.urlopen(url, timeout=30).read()); sys.exit(0)
    except Exception as e:
        err = e; time.sleep(3 * (i + 1))
print("unreachable: %s (%s)" % (url, err), file=sys.stderr); sys.exit(1)
PY
}
mkdir -p "$T/src"
for rel in infra-ai_c3-ml-routing-api/src/crate/data/route-cases.json infra-ai_c3-ml-routing-api/src/crate/data/prompt-guard.json \
           _shared/jev-gate/jev-gate.json infra-ai_c3-ml-routing-api/build.json infra-ai_c3-ml-routing-api/src/crate/Cargo.lock; do
  mkdir -p "$T/src/$(dirname "$rel")"
  fetch "$rel" "$T/src/$rel" || { echo "  FAIL: the gateway source $rel is unreachable"; exit 1; }
done
check() {   # check APPDIR SRC
  python3 - "$1" "$2" <<'PY'
import json, re, sys
app, src = sys.argv[1], sys.argv[2]
fx = app + "/test/fixtures/c3ml/"
g = src + "/infra-ai_c3-ml-routing-api/"
if open(fx + "route-cases.json", "rb").read() != open(g + "src/crate/data/route-cases.json", "rb").read():
    print("C1 route-cases.json differs from the gateway's golden file")
jev = json.load(open(src + "/_shared/jev-gate/jev-gate.json"))["redact"]
meta = {k: v for k, v in json.load(open(g + "build.json"))["runtime"]["gateway"]["meta_gate"].items() if not k.startswith("_")}
want = {"version": 1, "prompt_guard": json.load(open(g + "src/crate/data/prompt-guard.json")), "redact": {"patterns": jev["patterns"]}, "meta_gate": meta}
if json.load(open(fx + "device-bundle.json")) != want:
    print("C2 device-bundle.json is not the gateway's /v1/experts/device bundle")
lock = open(g + "src/crate/Cargo.lock").read()
m = re.search(r'name = "whatlang"\nversion = "([^"]+)"', lock)
kt = open(app + "/app/src/main/java/com/diegonmarcos/cloudsuperintel/specialists/WhatlangData.kt").read()
if not m or ('const val SOURCE = "whatlang-%s"' % m.group(1)) not in kt:
    print("C3 WhatlangData.kt is not generated from the whatlang version the gateway locks (%s)" % (m.group(1) if m else "none"))
PY
}
out="$(check "$APP" "$T/src")"
if [ -z "$out" ]; then echo "  PASS: the phone's golden file and bundle are the gateway's"; else echo "$out" | sed 's/^/  FAIL: /'; FAIL=1; fi
mutant() {   # mutant NAME SHELL-EDIT EXPECTED (the edit runs on a copy of the gateway sources, $S)
  rm -rf "$T/m"; mkdir -p "$T/m"; cp -r "$APP/test" "$T/m/test"; mkdir -p "$T/m/app/src/main/java/com/diegonmarcos/cloudsuperintel"
  cp -r "$APP/app/src/main/java/com/diegonmarcos/cloudsuperintel/specialists" "$T/m/app/src/main/java/com/diegonmarcos/cloudsuperintel/"
  rm -rf "$T/s"; cp -r "$T/src" "$T/s"
  ( S="$T/s"; eval "$2" )
  if check "$T/m" "$T/s" | grep -q "$3"; then echo "  PASS: mutant '$1' is red ($3)"; else echo "  FAIL: mutant '$1' stayed green"; FAIL=1; fi
}
mutant "the gateway adds a case"        'sed -i "s/\"lang-en\"/\"lang-en-x\"/" "$S/infra-ai_c3-ml-routing-api/src/crate/data/route-cases.json"' "C1"
mutant "a fleet secret pattern is new"  'python3 -c "import json,sys;p=sys.argv[1];d=json.load(open(p));d[\"redact\"][\"patterns\"].append({\"re\":\"x\",\"sub\":\"y\"});json.dump(d,open(p,\"w\"))" "$S/_shared/jev-gate/jev-gate.json"' "C2"
mutant "a threshold moves"              'python3 -c "import json,sys;p=sys.argv[1];d=json.load(open(p));d[\"runtime\"][\"gateway\"][\"meta_gate\"][\"min_margin\"]=0.3;json.dump(d,open(p,\"w\"))" "$S/infra-ai_c3-ml-routing-api/build.json"' "C2"
mutant "the crate is bumped"            'sed -i "/name = \"whatlang\"/{n;s/version = \".*\"/version = \"9.9.9\"/}" "$S/infra-ai_c3-ml-routing-api/src/crate/Cargo.lock"' "C3"
[ "$FAIL" -eq 0 ] && echo "ALL GREEN" || { echo "RED"; exit 1; }
