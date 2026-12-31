#!/usr/bin/env bash
# #2155 / #2206 Obsv > Health is exactly nine declared sub-pages: Summary | Infra | Network | Stores | Webs | Apps | Containers | Sec | Engines. Declaration, dispatch, aliases, sources.
#   H1  Health declares the five pages in that order with those labels, only the #2248 Infra and Network views nested under them, and no page of the old report (Checks, Uptime, Probes, Tests, Metrics, Ping/Probe tools)
#   H2  OpsFragment dispatches each of the five to HealthPageFragment (one fragment, the page picks the view) and dispatches none of the deleted fragments
#   H3  every old Health page id stays in ui.aliases.pages and resolves to one of the five; `health` opens Summary
#   H4  the four area pages declare their `sources` and the model (HealthBoard.kt) reads exactly those routes; Summary declares none (it reads the four areas); the store reads
#       through ApiFleetLive and keeps the last answer (cache first)
#   H5  the deleted Health sources are gone from the tree
#   H6  a missing token is never a blind state: OpsClient names the mesh error, not NO_TOKEN
# Every check is proven red by its own planted mutation.
set -uo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/c3src.sh"
A="$(cd "$(dirname "$0")/.." && pwd)"
P=app/src/main/java/com/diegonmarcos/cloudc3

check() {  # $1 = root holding build.json and the sources, $2 = the pages directory to look for deleted files in
python3 - "$1" "$2" <<'PY'
import json, re, sys, os
root, pages = sys.argv[1:]
bad = []
b = json.load(open(os.path.join(root, "build.json")))
ops = [s for s in b["ui"]["sections"] if s["id"] == "ops"][0]
h = [p for p in ops["pages"] if p["id"] == "ops_health"][0]
views = ["summary", "infra", "network", "stores", "webs", "apps", "containers", "sec", "engines"]
# #2219 Apps by Proj and Apps by Host (the former Containers rows of the Projects tab) are the last two Health pages: they host AppsFragment, they are no health board
moved = ["ops_health_apps_proj", "ops_health_apps_host"]
if [p["id"] for p in h["pages"]] != ["ops_health_" + v for v in views] + moved or [p["label"] for p in h["pages"]] != ["Summary", "Infra", "Network", "Stores", "Webs", "Apps", "Containers", "Sec", "Engines", "Apps by Proj", "Apps by Host"]:
    bad.append("H1 Health does not declare Summary | Infra | Network | Stores | Webs | Apps | Containers | Sec | Engines | Apps by Proj | Apps by Host, in that order")
# #2248 only Infra and Network have second-row views, exactly these
want = {"ops_health_infra": ["overview", "host", "consumers", "profiler"], "ops_health_network": ["topology", "paths", "layers", "profiler"]}
if {p["id"]: [q["id"][len(p["id"]) + 1:] for q in p["pages"]] for p in h["pages"] if p.get("pages")} != want: bad.append("H1 a page is nested under a Health sub-page other than the Infra and Network views")
h = dict(h, pages=[p for p in h["pages"] if p["id"] not in moved])   # the checks below are the nine board pages'
tf0 = open(os.path.join(root, "TabFragments.kt")).read()
if not re.search(r'"apps_proj" -> .*AppsFragment\.newInstance\("proj"\)', tf0) or not re.search(r'"apps_host" -> .*AppsFragment\.newInstance\("host"\)', tf0): bad.append("H2 Apps by Proj / Apps by Host are not dispatched to AppsFragment")
tf = open(os.path.join(root, "TabFragments.kt")).read()
for v in views:
    if not re.search(r'^\s*"%s" -> .*HealthPageFragment\.newInstance\(HealthBoard\.%s\)' % (v, v.upper()), tf, re.M): bad.append("H2 %s is not dispatched to HealthPageFragment" % v)
if re.search(r'HealthDebugFragment|UptimeFragment|ProbeRunsFragment|XrayFragment|"probe_(url|ip|svc|api)"', tf): bad.append("H2 a deleted Health fragment is still dispatched")
al = b["ui"]["aliases"]["pages"]
now = ["ops/ops_health_" + v for v in views]
old = ["health", "obs_metrics", "ops_health_checks", "ops_health_uptime", "ops_health_health", "ops_health_tests", "ops_health_metrics",
       "ops_health_probe_url", "ops_health_probe_ip", "ops_health_probe_svc", "ops_health_probe_api", "ops_health_services"] + \
      ["ops_health_checks_" + x for x in ("summary", "table", "lights", "containers", "vms", "mesh", "more", "profile", "cause")] + \
      ["ops_health_tests_" + x for x in ("declared", "engines", "full", "vms", "services", "suites")]
for o in old:
    if al.get(o) not in now: bad.append("H3 %s does not resolve to one of the nine Health pages" % o)
if al.get("health") != "ops/ops_health_summary": bad.append("H3 the health alias does not open Summary")
hb = open(os.path.join(root, "HealthBoard.kt")).read()
code = re.sub(r"/\*.*?\*/", "", hb, flags=re.S)
for p in h["pages"]:
    src = p.get("sources")
    if p["id"] == "ops_health_summary":
        if src: bad.append("H4 Summary declares sources of its own")
        continue
    if src is None: bad.append("H4 %s declares no sources" % p["id"]); continue
    for s in src:
        lit = s.split("{")[0]
        if lit.startswith("github:"):
            lit = lit[len("github:"):]
            if 'GITHUB = "github:"' not in code: bad.append("H4 the model has no GitHub source")
        if ('"%s' % lit) not in code and ('}%s' % lit) not in code: bad.append("H4 the model does not read %s (declared by %s)" % (s, p["id"]))
if "SUMMARY -> AREAS.flatMap { sources(it, vmIds) }" not in code: bad.append("H4 Summary does not read the four areas' sources")
hs = open(os.path.join(root, "HealthStore.kt")).read()
if "ApiFleetLive(ctx)" not in hs or 'getString("b:$path"' not in hs or "fun prime(" not in hs: bad.append("H4 the store does not read through ApiFleetLive or keeps no copy")
for f in ("HealthScreens.kt", "HealthFragments.kt", "HealthReport.kt", "XrayScreens.kt", "EnginesScreens.kt", "ProbesScreens.kt"):
    if os.path.exists(os.path.join(pages, f)): bad.append("H5 the deleted source %s is back" % f)
oc = open(os.path.join(root, "OpsClient.kt")).read()
if "it.kind != OpsKind.NO_TOKEN" not in oc: bad.append("H6 OpsClient reports NO_TOKEN over the mesh's real error")
for x in bad: print("  FAIL  " + x)
sys.exit(1 if bad else 0)
PY
}

fails=0
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
stage() {
  rm -rf "$T/r" "$T/pages" && mkdir -p "$T/r" "$T/pages" && cp "$A/build.json" "$T/r/" \
    && cp "$A/$P/pages/TabFragments.kt" "$(at "$A/$P/pages/HealthBoard.kt")" "$A/$P/pages/HealthStore.kt" "$(at "$A/$P/pages/HealthPages.kt")" "$A/$P/cloud/OpsClient.kt" "$T/r/" \
    && for f in "$A/"{$P,app/src/commonMain/kotlin/com/diegonmarcos/cloudc3}/pages/{Health,Xray,Engines,Probes}*.kt; do [ -e "$f" ] && : > "$T/pages/$(basename "$f")"; done; true
}
stage
if check "$T/r" "$T/pages"; then echo "  PASS  H1-H6 health: five declared pages, dispatch, aliases, declared sources read by the model, deleted sources gone, no token blindness"; else fails=$((fails+1)); fi
mutate() {  # name, python edit over $T/r (R) and $T/pages (G)
  stage
  python3 - "$T/r" "$T/pages" <<PY
import json, sys
R, G = sys.argv[1:]
def rd(p): return open(R + "/" + p).read()
def wr(p, s): open(R + "/" + p, "w").write(s)
def health(b): return [p for p in [s for s in b["ui"]["sections"] if s["id"]=="ops"][0]["pages"] if p["id"]=="ops_health"][0]
$2
PY
  if check "$T/r" "$T/pages" >/dev/null; then echo "  HOLLOW  $1 (stayed green)"; fails=$((fails+1)); else echo "  RED     $1"; fi
}
mutate "Infra and Network swap places" 'b=json.loads(rd("build.json")); h=health(b); h["pages"][1],h["pages"][2]=h["pages"][2],h["pages"][1]; wr("build.json", json.dumps(b))'
mutate "a sixth page (Metrics) comes back" 'b=json.loads(rd("build.json")); health(b)["pages"].append({"id":"ops_health_metrics","label":"Metrics"}); wr("build.json", json.dumps(b))'
mutate "a Ping page comes back" 'b=json.loads(rd("build.json")); health(b)["pages"].append({"id":"ops_health_probe_ip","label":"Ping IP"}); wr("build.json", json.dumps(b))'
mutate "a page is renamed" 'b=json.loads(rd("build.json")); health(b)["pages"][0]["label"]="Overview"; wr("build.json", json.dumps(b))'
mutate "views are nested under Engines" 'b=json.loads(rd("build.json")); health(b)["pages"][8]["pages"]=[{"id":"ops_health_engines_suites","label":"Suites"}]; wr("build.json", json.dumps(b))'
mutate "Summary loses its dispatch" 'wr("TabFragments.kt", rd("TabFragments.kt").replace("\"summary\" -> HealthPageFragment.newInstance(HealthBoard.SUMMARY)", "\"summary\" -> null"))'
mutate "Infra is dispatched to the Alerts page only" 'wr("TabFragments.kt", rd("TabFragments.kt").replace("if (parentId == HealthBoard.PARENT) HealthPageFragment.newInstance(HealthBoard.INFRA) else alertsPage(leafId)", "alertsPage(leafId)"))'
mutate "a deleted fragment is dispatched again" 'wr("TabFragments.kt", rd("TabFragments.kt").replace("        \"logs\" -> OpsLogsFragment()", "        \"uptime\" -> UptimeFragment.newInstance()\n        \"logs\" -> OpsLogsFragment()"))'
mutate "the health alias is lost" 'wr("build.json", rd("build.json").replace("\"health\": \"ops/ops_health_summary\"", "\"health\": \"ops/ops_health\""))'
mutate "an old page id loses its alias" 'b=json.loads(rd("build.json")); del b["ui"]["aliases"]["pages"]["ops_health_tests"]; wr("build.json", json.dumps(b))'
mutate "an old page id resolves outside Health" 'b=json.loads(rd("build.json")); b["ui"]["aliases"]["pages"]["ops_health_uptime"]="ops/obs_logs"; wr("build.json", json.dumps(b))'
mutate "Infra reads another route" 'wr("HealthBoard.kt", rd("HealthBoard.kt").replace("\"/v2/health/snapshot\"", "\"/x/snapshot\""))'
mutate "Webs reads another route" 'wr("HealthBoard.kt", rd("HealthBoard.kt").replace("\"/alerts/channels?posts=0\"", "\"/x/channels\""))'
mutate "Containers stops reading docker ps" 'wr("HealthBoard.kt", rd("HealthBoard.kt").replace("\"/health/deployed/$vmId\"", "\"/x/$vmId\""))'
mutate "a page declares no sources" 'b=json.loads(rd("build.json")); del health(b)["pages"][3]["sources"]; wr("build.json", json.dumps(b))'
mutate "Summary declares a source of its own" 'b=json.loads(rd("build.json")); health(b)["pages"][0]["sources"]=["/health"]; wr("build.json", json.dumps(b))'
mutate "the store keeps no copy" 'wr("HealthStore.kt", rd("HealthStore.kt").replace("getString(\"b:$path\"", "getString(\"x\""))'
mutate "a deleted source is back" 'open(G + "/HealthScreens.kt", "w").write("")'
mutate "OpsClient reports NO_TOKEN again" 'wr("OpsClient.kt", rd("OpsClient.kt").replace("it.kind != OpsKind.NO_TOKEN", "true"))'

[ "$fails" -eq 0 ] && { echo "PASS  test-c3-health"; exit 0; } || { echo "FAIL  test-c3-health: $fails"; exit 1; }
