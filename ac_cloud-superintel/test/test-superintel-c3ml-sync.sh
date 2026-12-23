#!/usr/bin/env bash
# #2217 A3 Cloud SI's tiny specialists are held to the C3 ML Routing gateway by ONE golden file. This tester keeps the
# phone's copies equal to the gateway's sources in cloudy-u-containers (public), so SpecialistsRouteCasesTest runs the
# gateway's own cases on the gateway's own inputs:
#   C1 test/fixtures/c3ml/route-cases.json is byte-for-byte infra-ai_c3-ml-routing-api/src/crate/data/route-cases.json
#   C2 test/fixtures/c3ml/device-bundle.json is what the gateway serves at GET /v1/experts/device: version 1, its
#      prompt-guard.json, the `patterns` of _shared/jev-gate/jev-gate.json::redact and build.json's meta_gate (no _doc keys)
#   C3 WhatlangData.kt names the whatlang version the gateway's Cargo.lock pins (the tables are that crate's)
#   C4 the e5-small tokenizer fixtures are byte-for-byte the gateway's: test/fixtures/c3ml/e5-tokenizer-canary.json and
#      e5-tokenizer-parity-digest.json (src/crate/data, both proved HF output by tests/g4.rs) and
#      e5-tokenizer-parity-sample.jsonl (tests/data, the fixed sample of g4.rs parity_inputs)
#   C5 GraphemeData.kt names the unicode-segmentation version the gateway's Cargo.lock pins (HF tokenizers walks its clusters)
#   C6 E5CanaryData.kt (the canary the phone checks at every e5-small load) holds the fixture canary's sha256 and cases
#   C7 SpecialistsE5TokenizerTest downloads the tokenizer.json the gateway declares for e5-small (data/models.json url and sha256)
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
           _shared/jev-gate/jev-gate.json infra-ai_c3-ml-routing-api/build.json infra-ai_c3-ml-routing-api/src/crate/Cargo.lock \
           infra-ai_c3-ml-routing-api/src/crate/data/e5-tokenizer-canary.json infra-ai_c3-ml-routing-api/src/crate/data/e5-tokenizer-parity-digest.json \
           infra-ai_c3-ml-routing-api/src/crate/c3-ml-routing-api/tests/data/e5-tokenizer-parity-sample.jsonl infra-ai_c3-ml-routing-api/src/crate/data/models.json; do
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
for name, rel in (("e5-tokenizer-canary.json", "src/crate/data/e5-tokenizer-canary.json"), ("e5-tokenizer-parity-digest.json", "src/crate/data/e5-tokenizer-parity-digest.json"),
                  ("e5-tokenizer-parity-sample.jsonl", "src/crate/c3-ml-routing-api/tests/data/e5-tokenizer-parity-sample.jsonl")):
    try: same = open(fx + name, "rb").read() == open(g + rel, "rb").read()
    except OSError: same = False
    if not same: print("C4 %s differs from the gateway's %s" % (name, rel))
sp = app + "/app/src/main/java/com/diegonmarcos/cloudsuperintel/specialists/"
m = re.search(r'name = "unicode-segmentation"\nversion = "([^"]+)"', lock)
gd = open(sp + "GraphemeData.kt", encoding="utf-8").read()
if not m or ('const val SOURCE = "unicode-segmentation-%s"' % m.group(1)) not in gd:
    print("C5 GraphemeData.kt is not generated from the unicode-segmentation version the gateway locks (%s)" % (m.group(1) if m else "none"))
canary = json.load(open(fx + "e5-tokenizer-canary.json", encoding="utf-8"))
kt = open(sp + "E5CanaryData.kt", encoding="utf-8").read()
lit = re.search(r'const val JSON = "((?:[^"\\]|\\.)*)"', kt)
sha = re.search(r'const val TOKENIZER_SHA256 = "([0-9a-f]{64})"', kt)
try: baked = json.loads(re.sub(r"\\(.)", r"\1", lit.group(1)))
except Exception: baked = None
if not baked or not sha or sha.group(1) != canary["tokenizer_sha256"] or baked != {"tokenizer_sha256": canary["tokenizer_sha256"], "cases": canary["cases"]}:
    print("C6 E5CanaryData.kt does not hold the fixture canary (regenerate: tools/gen-e5-canary-kt.py)")
e5 = [x for x in json.load(open(g + "src/crate/data/models.json"))["models"] if x["id"] == "e5-small"]
tf = [f for f in e5[0]["files"] if f["name"] == "tokenizer.json"] if e5 else []
tt = open(app + "/app/src/test/java/com/diegonmarcos/cloudsuperintel/specialists/SpecialistsE5TokenizerTest.kt", encoding="utf-8").read()
if not tf or ('TOKENIZER_URL = "%s"' % tf[0]["url"]) not in tt or ('TOKENIZER_SHA256 = "%s"' % tf[0]["sha256"]) not in tt or tf[0]["sha256"] != canary["tokenizer_sha256"]:
    print("C7 SpecialistsE5TokenizerTest does not pin the tokenizer.json the gateway declares for e5-small")
PY
}
out="$(check "$APP" "$T/src")"
if [ -z "$out" ]; then echo "  PASS: the phone's golden file and bundle are the gateway's"; else echo "$out" | sed 's/^/  FAIL: /'; FAIL=1; fi
mutant() {   # mutant NAME SHELL-EDIT EXPECTED (the edit runs on a copy of the gateway sources, $S)
  rm -rf "$T/m"; mkdir -p "$T/m"; cp -r "$APP/test" "$T/m/test"; mkdir -p "$T/m/app/src/main/java/com/diegonmarcos/cloudsuperintel"
  cp -r "$APP/app/src/main/java/com/diegonmarcos/cloudsuperintel/specialists" "$T/m/app/src/main/java/com/diegonmarcos/cloudsuperintel/"
  mkdir -p "$T/m/app/src/test/java/com/diegonmarcos/cloudsuperintel"
  cp -r "$APP/app/src/test/java/com/diegonmarcos/cloudsuperintel/specialists" "$T/m/app/src/test/java/com/diegonmarcos/cloudsuperintel/"
  rm -rf "$T/s"; cp -r "$T/src" "$T/s"
  ( S="$T/s"; M="$T/m"; K="$T/m/app/src/main/java/com/diegonmarcos/cloudsuperintel/specialists"; eval "$2" )
  if check "$T/m" "$T/s" | grep -q "$3"; then echo "  PASS: mutant '$1' is red ($3)"; else echo "  FAIL: mutant '$1' stayed green"; FAIL=1; fi
}
mutant "the gateway adds a case"        'sed -i "s/\"lang-en\"/\"lang-en-x\"/" "$S/infra-ai_c3-ml-routing-api/src/crate/data/route-cases.json"' "C1"
mutant "a fleet secret pattern is new"  'python3 -c "import json,sys;p=sys.argv[1];d=json.load(open(p));d[\"redact\"][\"patterns\"].append({\"re\":\"x\",\"sub\":\"y\"});json.dump(d,open(p,\"w\"))" "$S/_shared/jev-gate/jev-gate.json"' "C2"
mutant "a threshold moves"              'python3 -c "import json,sys;p=sys.argv[1];d=json.load(open(p));d[\"runtime\"][\"gateway\"][\"meta_gate\"][\"min_margin\"]=0.3;json.dump(d,open(p,\"w\"))" "$S/infra-ai_c3-ml-routing-api/build.json"' "C2"
mutant "the crate is bumped"            'sed -i "/name = \"whatlang\"/{n;s/version = \".*\"/version = \"9.9.9\"/}" "$S/infra-ai_c3-ml-routing-api/src/crate/Cargo.lock"' "C3"
mutant "the gateway re-baselines a canary"  'sed -i "0,/\"ids\": \[/s//\"ids\": [ 7,/" "$S/infra-ai_c3-ml-routing-api/src/crate/data/e5-tokenizer-canary.json"' "C4 e5-tokenizer-canary.json"
mutant "a parity digest moves"          'sed -i "0,/\"ids_sha256\": \"./s//\"ids_sha256\": \"0/" "$S/infra-ai_c3-ml-routing-api/src/crate/data/e5-tokenizer-parity-digest.json"' "C4 e5-tokenizer-parity-digest.json"
mutant "the fixed sample gains a text"  'echo "\"x\"" >> "$S/infra-ai_c3-ml-routing-api/src/crate/c3-ml-routing-api/tests/data/e5-tokenizer-parity-sample.jsonl"' "C4 e5-tokenizer-parity-sample.jsonl"
mutant "unicode-segmentation is bumped" 'sed -i "/name = \"unicode-segmentation\"/{n;s/version = \".*\"/version = \"9.9.9\"/}" "$S/infra-ai_c3-ml-routing-api/src/crate/Cargo.lock"' "C5"
mutant "a baked canary id is edited"    'sed -i "s/:\[0,/:[0,1,/" "$K/E5CanaryData.kt"' "C6"
mutant "the baked canary is another tokenizer" 'sed -i "s/const val TOKENIZER_SHA256 = \"0/const val TOKENIZER_SHA256 = \"1/" "$K/E5CanaryData.kt"' "C6"
mutant "the gateway pins a new tokenizer" 'sed -i "s#/761b726dd34fb83930e26aab4e9ac3899aa1fa78/tokenizer.json#/0000000000000000000000000000000000000000/tokenizer.json#" "$S/infra-ai_c3-ml-routing-api/src/crate/data/models.json"' "C7"
[ "$FAIL" -eq 0 ] && echo "ALL GREEN" || { echo "RED"; exit 1; }
