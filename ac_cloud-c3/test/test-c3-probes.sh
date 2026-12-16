#!/usr/bin/env bash
# #2152 Obsv > Health is a REPORT ONLY: Checks | Uptime | Probes | Tests (then Metrics, data only). Declaration, dispatch, aliases, sources, declared tests.
#   P1  Health declares Checks | Uptime | Probes (id ops_health_health) | Tests | Metrics, and no interactive probe page (Ping URL / Ping IP / Probe service / Probe API)
#   P2  OpsFragment dispatches checks, uptime, health, tests to the report fragments (HealthDebugFragment, UptimeFragment, ProbeRunsFragment, XrayFragment) and no probe_* arm
#   P3  the removed probe ids stay in ui.aliases.pages and resolve to Probes; `health` still resolves to ops_health_health
#   P4  the report pages read the routes cloudy-c3-api serves: /tests/checks, /v2/health/uptime, /v2/health/services/uptime, /v2/health/snapshot, /reports/status
#   P5  data/tests_declared.json lists scripts, workflows and API suites with a covers line and a path, and is baked (TESTS_DECLARED_B64)
#   P6  a missing token is never a blind state: the vantage token check is OK, and OpsClient names the mesh error, not NO_TOKEN
# Every check is proven red by its own planted mutation.
set -uo pipefail
A="$(cd "$(dirname "$0")/.." && pwd)"
P=app/src/main/java/com/diegonmarcos/cloudc3

check() {  # $1 = root holding build.json, tests_declared.json, build.gradle and the sources
python3 - "$1" <<'PY'
import json, re, sys, os
root = sys.argv[1]
bad = []
b = json.load(open(os.path.join(root, "build.json")))
ops = [s for s in b["ui"]["sections"] if s["id"] == "ops"][0]
h = [p for p in ops["pages"] if p["id"] == "ops_health"][0]
want = ["ops_health_checks", "ops_health_uptime", "ops_health_health", "ops_health_tests", "ops_health_metrics"]
if [p["id"] for p in h["pages"]] != want or [p["label"] for p in h["pages"]][:4] != ["Checks", "Uptime", "Probes", "Tests"]:
    bad.append("P1 Health does not declare Checks | Uptime | Probes | Tests | Metrics")
tf = open(os.path.join(root, "TabFragments.kt")).read()
for k, f in (("checks", "HealthDebugFragment"), ("uptime", "UptimeFragment"), ("health", "ProbeRunsFragment"), ("tests", "XrayFragment")):
    if not re.search(r'^\s*"%s" -> %s\.newInstance\(\)$' % (k, f), tf, re.M): bad.append("P2 %s is not dispatched to %s" % (k, f))
if re.search(r'"probe_(url|ip|svc|api)"', tf): bad.append("P2 a probe tool page is still dispatched")
al = b["ui"]["aliases"]["pages"]
for old in ("ops_health_probe_url", "ops_health_probe_ip", "ops_health_probe_svc", "ops_health_probe_api"):
    if al.get(old) != "ops/ops_health_health": bad.append("P3 %s does not resolve to Probes" % old)
if al.get("health") != "ops/ops_health_health": bad.append("P3 the health alias no longer resolves to Probes")
rp = open(os.path.join(root, "HealthReport.kt")).read() + open(os.path.join(root, "HealthFragments.kt")).read() + open(os.path.join(root, "Probes.kt")).read()
for route in ("/v2/health/uptime", "/v2/health/services/uptime", "/v2/health/snapshot", "OpsLive.REPORTS_PATH", 'PATH = "/tests/checks"'):
    if route not in rp: bad.append("P4 the report pages do not read %s" % route)
td = json.load(open(os.path.join(root, "tests_declared.json")))
kinds = {t["kind"] for t in td["tests"]}
if not {"script", "workflow", "api-suite"} <= kinds or not all(t["path"] for t in td["tests"]) or sum(1 for t in td["tests"] if t["covers"]) < 0.9 * len(td["tests"]):
    bad.append("P5 tests_declared.json lacks a kind, a path or a covers line")
if not any(t["id"] == "workflow:health_mail_full.yml" for t in td["tests"]) or not any(t["id"] == "workflow:alerts-synthetic-check.yml" for t in td["tests"]):
    bad.append("P5 the mail full-chain or the synthetic alert test is not declared")
if "TESTS_DECLARED_B64" not in open(os.path.join(root, "build.gradle")).read(): bad.append("P5 tests_declared.json is not baked")
hm = open(os.path.join(root, "HealthModel.kt")).read()
if re.search(r'false -> Check\("vantage.token"[^\n]*St\.BLIND', hm): bad.append("P6 a missing token is a blind state again")
oc = open(os.path.join(root, "OpsClient.kt")).read()
if "it.kind != Kind.NO_TOKEN" not in oc: bad.append("P6 OpsClient reports NO_TOKEN over the mesh's real error")
for x in bad: print("  FAIL  " + x)
sys.exit(1 if bad else 0)
PY
}

fails=0
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
stage() { rm -rf "$T/r" && mkdir -p "$T/r" && cp "$A/build.json" "$A/data/tests_declared.json" "$A/app/build.gradle" "$T/r/" && cp "$A/$P/pages/TabFragments.kt" "$A/$P/pages/HealthReport.kt" "$A/$P/pages/HealthFragments.kt" "$A/$P/pages/Probes.kt" "$A/$P/pages/HealthModel.kt" "$A/$P/cloud/OpsClient.kt" "$T/r/"; }
stage
if check "$T/r"; then echo "  PASS  P1-P6 health report: declaration, dispatch, aliases, routes, declared tests, no token blindness"; else fails=$((fails+1)); fi
mutate() {  # name, python edit over $T/r
  stage
  python3 - "$T/r" <<PY
import json, sys
R = sys.argv[1]
def rd(p): return open(R + "/" + p).read()
def wr(p, s): open(R + "/" + p, "w").write(s)
$2
PY
  if check "$T/r" >/dev/null; then echo "  HOLLOW  $1 (stayed green)"; fails=$((fails+1)); else echo "  RED     $1"; fi
}
mutate "Uptime and Checks swap places" 'b=json.loads(rd("build.json")); o=[s for s in b["ui"]["sections"] if s["id"]=="ops"][0]; h=o["pages"][0]; h["pages"][0],h["pages"][1]=h["pages"][1],h["pages"][0]; wr("build.json", json.dumps(b))'
mutate "a Ping page comes back" 'b=json.loads(rd("build.json")); o=[s for s in b["ui"]["sections"] if s["id"]=="ops"][0]; h=o["pages"][0]; h["pages"].append({"id":"ops_health_probe_ip","label":"Ping IP"}); wr("build.json", json.dumps(b))'
mutate "Uptime loses its dispatch" 'wr("TabFragments.kt", rd("TabFragments.kt").replace("\"uptime\" -> UptimeFragment.newInstance()", "\"uptime\" -> null"))'
mutate "Probes loses its dispatch" 'wr("TabFragments.kt", rd("TabFragments.kt").replace("\"health\" -> ProbeRunsFragment.newInstance()", "\"health\" -> null"))'
mutate "a probe arm returns" 'wr("TabFragments.kt", rd("TabFragments.kt").replace("\"checks\" -> HealthDebugFragment", "\"probe_ip\" -> null\n        \"checks\" -> HealthDebugFragment"))'
mutate "an old probe id loses its alias" 'wr("build.json", rd("build.json").replace("\"ops_health_probe_api\": \"ops/ops_health_health\"", "\"ops_health_probe_api\": \"ops/ops_health\""))'
mutate "the health alias is lost" 'wr("build.json", rd("build.json").replace("\"health\": \"ops/ops_health_health\"", "\"health\": \"ops/ops_health\""))'
mutate "Uptime reads another route" 'wr("HealthReport.kt", rd("HealthReport.kt").replace("/v2/health/services/uptime", "/x/services"))'
mutate "the mail full-chain test is dropped" 'd=json.loads(rd("tests_declared.json")); d["tests"]=[t for t in d["tests"] if t["id"]!="workflow:health_mail_full.yml"]; wr("tests_declared.json", json.dumps(d))'
mutate "the tests lose their paths" 'd=json.loads(rd("tests_declared.json")); d["tests"][0]["path"]=""; wr("tests_declared.json", json.dumps(d))'
mutate "the declared tests are not baked" 'wr("build.gradle", rd("build.gradle").replace("TESTS_DECLARED_B64", "X_B64"))'
mutate "a missing token is blind again" 'wr("HealthModel.kt", rd("HealthModel.kt").replace("false -> Check(\"vantage.token\", \"vantage\", \"C3 token (public API leg only)\", St.OK", "false -> Check(\"vantage.token\", \"vantage\", \"C3 token\", St.BLIND"))'
mutate "OpsClient reports NO_TOKEN again" 'wr("OpsClient.kt", rd("OpsClient.kt").replace("it.kind != Kind.NO_TOKEN", "true"))'

[ "$fails" -eq 0 ] && { echo "PASS  test-c3-probes"; exit 0; } || { echo "FAIL  test-c3-probes: $fails"; exit 1; }
