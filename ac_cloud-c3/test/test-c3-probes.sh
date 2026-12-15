#!/usr/bin/env bash
# #2119 Obsv > Health > Probes | Checks: declaration, dispatch, route, and field parity of the pages.
#   P1  Health declares Uptime | Tests | Probes (was Health, id kept) | Ping URL | Ping IP | Probe service | Probe API | Checks | Metrics; each mode page declares `probe` = its id suffix
#   P2  OpsFragment dispatches every probe page to ProbesFragment (one arm per mode) and Checks to ChecksFragment
#   P3  every field of an answer (Probes.RESULT_FIELDS) and of a check (Checks.ROW_FIELDS) is drawn by the pages (field("<name>") in ProbesScreens.kt)
#   P4  the request goes to POST /tests/probe/run and the pages read /tests/probe/targets and /tests/checks, the routes cloudy-c3-api serves and the hierarchy owns
#   P5  the pages draw with libs:ops components and no hand-set colour
#   P6  nothing of the old Health page is lost: the `health` alias still resolves to ops_health_health, which still dispatches the old fragment
# Every check is proven red by its own planted mutation.
set -uo pipefail
A="$(cd "$(dirname "$0")/.." && pwd)"
P=app/src/main/java/com/diegonmarcos/cloudc3

check() {  # $1 = root holding build.json and the three sources
python3 - "$1" <<'PY'
import json, re, sys, os
root = sys.argv[1]
bad = []
b = json.load(open(os.path.join(root, "build.json")))
ops = [s for s in b["ui"]["sections"] if s["id"] == "ops"][0]
h = [p for p in ops["pages"] if p["id"] == "ops_health"][0]
want = ["ops_health_uptime", "ops_health_tests", "ops_health_health", "ops_health_probe_url", "ops_health_probe_ip", "ops_health_probe_svc", "ops_health_probe_api", "ops_health_checks", "ops_health_metrics"]
if [p["id"] for p in h["pages"]] != want or h["pages"][2]["label"] != "Probes":
    bad.append("P1 Health does not declare Uptime | Tests | Probes | Ping URL | Ping IP | Probe service | Probe API | Checks | Metrics")
for p in h["pages"]:
    if p["id"].startswith("ops_health_probe_") and p.get("probe") != {"svc": "service"}.get(p["id"].removeprefix("ops_health_probe_"), p["id"].removeprefix("ops_health_probe_")):
        bad.append("P1 %s does not declare its probe mode" % p["id"])
tf = open(os.path.join(root, "TabFragments.kt")).read()
sc = open(os.path.join(root, "ProbesScreens.kt")).read()
pm = open(os.path.join(root, "Probes.kt")).read()
for k, m in (("url", "URL"), ("ip", "IP"), ("svc", "SERVICE"), ("api", "API")):
    if not re.search(r'^\s*"probe_%s" -> ProbesFragment\.newInstance\(Probes\.%s\)$' % (k, m), tf, re.M): bad.append("P2 probe_%s is not dispatched to ProbesFragment" % k)
if not re.search(r'^\s*"checks" -> ChecksFragment\.newInstance\(\)$', tf, re.M): bad.append("P2 checks is not dispatched to ChecksFragment")
if not re.search(r'^\s*"health" -> HealthDebugFragment\.newInstance\(\)$', tf, re.M): bad.append("P6 the old Health page lost its fragment")
res = re.search(r"RESULT_FIELDS = listOf\(([^)]*)\)", pm).group(1)
row = re.search(r"ROW_FIELDS = listOf\(([^)]*)\)", pm).group(1)
for f in re.findall(r'"(\w+)"', res):
    if f == "checks": ok = 'ProbesTags.field("checks")' in sc
    else: ok = ('field("%s"' % f) in sc
    if not ok: bad.append("P3 answer field %s is not drawn" % f)
for f in re.findall(r'"(\w+)"', row):
    if ('field("%s"' % f) not in sc: bad.append("P3 check field %s is not drawn" % f)
oc = open(os.path.join(root, "OpsClient.kt")).read()
if 'post("/tests/probe/run"' not in oc or 'TARGETS_PATH = "/tests/probe/targets"' not in pm or 'PATH = "/tests/checks"' not in pm:
    bad.append("P4 the probe, targets or checks route is not the one cloudy-c3-api serves")
if not all(k in sc for k in ("OpsDataTable(", "OpsKpiCard(", "OpsPanel(", "OpsDonut(", "OpsBarList(")) or re.search(r"Color\(0x|FontFamily\.Monospace", sc):
    bad.append("P5 the pages do not draw with libs:ops components only")
al = b["ui"]["aliases"]["pages"]
if al.get("health") != "ops/ops_health_health": bad.append("P6 the health alias no longer resolves to Probes")
for x in bad: print("  FAIL  " + x)
sys.exit(1 if bad else 0)
PY
}

fails=0
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
stage() { rm -rf "$T/r" && mkdir -p "$T/r" && cp "$A/build.json" "$T/r/" && cp "$A/$P/pages/TabFragments.kt" "$A/$P/pages/ProbesScreens.kt" "$A/$P/pages/Probes.kt" "$A/$P/cloud/OpsClient.kt" "$T/r/"; }
stage
if check "$T/r"; then echo "  PASS  P1-P6 probes: declaration, dispatch, fields, routes, components, old Health kept"; else fails=$((fails+1)); fi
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
mutate "Probes goes back to Health" 'wr("build.json", rd("build.json").replace("\"label\": \"Probes\"", "\"label\": \"Health\""))'
mutate "the Ping IP page is dropped" 'b=json.loads(rd("build.json")); o=[s for s in b["ui"]["sections"] if s["id"]=="ops"][0]; h=o["pages"][0]; h["pages"]=[p for p in h["pages"] if p["id"]!="ops_health_probe_ip"]; wr("build.json", json.dumps(b))'
mutate "a mode page loses its probe" 'wr("build.json", rd("build.json").replace("\"probe\": \"api\",", ""))'
mutate "the API mode loses its dispatch" 'wr("TabFragments.kt", rd("TabFragments.kt").replace("\"probe_api\" -> ProbesFragment.newInstance(Probes.API)", "\"probe_api\" -> null"))'
mutate "Checks loses its dispatch" 'wr("TabFragments.kt", rd("TabFragments.kt").replace("\"checks\" -> ChecksFragment.newInstance()", "\"checks\" -> null"))'
mutate "the old Health fragment is unhooked" 'wr("TabFragments.kt", rd("TabFragments.kt").replace("\"health\" -> HealthDebugFragment.newInstance()", "\"health\" -> null"))'
mutate "the answer stops drawing TLS days" 'wr("ProbesScreens.kt", rd("ProbesScreens.kt").replace("field(\"tls_days\"", "field(\"x_days\""))'
mutate "a check stops drawing its error" 'wr("ProbesScreens.kt", rd("ProbesScreens.kt").replace("field(\"error\"", "field(\"x_error\""))'
mutate "the request goes to another route" 'wr("OpsClient.kt", rd("OpsClient.kt").replace("post(\"/tests/probe/run\"", "post(\"/probe/run\""))'
mutate "the checks page draws its own table" 'wr("ProbesScreens.kt", rd("ProbesScreens.kt").replace("OpsDataTable(", "MyTable("))'
mutate "the health alias is lost" 'wr("build.json", rd("build.json").replace("\"health\": \"ops/ops_health_health\"", "\"health\": \"ops/ops_health\""))'

[ "$fails" -eq 0 ] && { echo "PASS  test-c3-probes"; exit 0; } || { echo "FAIL  test-c3-probes: $fails"; exit 1; }
