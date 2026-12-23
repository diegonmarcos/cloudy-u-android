#!/usr/bin/env bash
# #2171 Containers is merged into Projects (Docs | Apps by Proj | Apps by Host) and Topology takes Containers' bottom-nav slot with every map of
# Cloud C3 in its own rows. The checks are test/test_c3_nav_2171.py (nav shape, field parity against the frozen baseline fixture, aliases, the
# discovery guard that fails when a map component is missing from Topology); each is proven red by a mutation of a COPY. Own-source: python3.
set -u
export PYTHONDONTWRITEBYTECODE=1
APP="$(cd "$(dirname "$0")/.." && pwd)"
command -v python3 >/dev/null 2>&1 || { echo "ERROR python3 absent - unrun, not passing"; exit 1; }
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS  $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL  $1"; }
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
T="$APP/test/test_c3_nav_2171.py"

copy() {  # copy <dest>: the files the checks read
    mkdir -p "$1/data" "$1/test/fixtures" "$1/app/src/main/java/com/diegonmarcos"; cp "$APP/data/gen_topology_psvc.py" "$1/data/"
    cp "$APP/build.json" "$1/"; cp "$APP/data/container_projects.json" "$1/data/"
    cp "$APP/test/fixtures/containers-projects-2171-before.json" "$1/test/fixtures/"
    cp -r "$APP/app/src/main/java/com/diegonmarcos/cloudc3" "$1/app/src/main/java/com/diegonmarcos/"
    # #2216 step 6: the files the wasm page compiles too keep their commonMain place in the copy
    if [ -d "$APP/app/src/commonMain" ]; then cp -r "$APP/app/src/commonMain" "$1/app/src/"; fi
}

if python3 -I "$T" "$APP"; then ok "N1-N6 nav shape, parity, aliases, Topology rows and the discovery guard hold on the real tree"; else bad "N1-N6 on the real tree"; fi

mutant() {  # mutant <name> <python editing $D>
    local D="$WORK/m$RANDOM"; copy "$D"
    D="$D" H="$APP/test" python3 -I -B -c "$2" || { bad "mutation '$1' did not apply"; return; }
    if python3 -I "$T" "$D" >/dev/null 2>&1; then bad "mutation '$1' stays green"; else ok "mutation goes red: $1"; fi
}
BJ='import os,json;p=os.environ["D"]+"/build.json";d=json.load(open(p));S=lambda i:[s for s in d["ui"]["sections"] if s["id"]==i][0];'
SV='open(p,"w").write(json.dumps(d))'
mutant "the bottom nav keeps Containers" "$BJ"'d["ui"]["bottom_nav"][4]="containers";'"$SV"
mutant "Topology is a bar tab again" "$BJ"'d["ui"]["bottom_nav"].insert(4,"topology");'"$SV"
mutant "Diagrams draws no Topology" "$BJ"'S("infra")["parents"][2]["hosts"]="";'"$SV"
mutant "Apps by Proj is called Projects again" "$BJ"'S("containers")["groups"][0]["label"]="Projects";'"$SV"
mutant "the Docs row loses a page" "$BJ"'S("projects")["groups"][0]["pages"].pop();'"$SV"
mutant "the Docs row is reordered" "$BJ"'g=S("projects")["groups"][0]["pages"];g[0],g[1]=g[1],g[0];'"$SV"
mutant "Apps by Host loses a host" "$BJ"'S("containers")["groups"][1]["pages"].pop();'"$SV"
mutant "a fourth row appears" "$BJ"'S("projects")["groups"].append({"id":"x","label":"X","icon":"ic_link_tile","pages":[]});'"$SV"
mutant "a baseline page field changes (kind)" "$BJ"'[q for q in S("projects")["pages"] if q["id"]=="prj-home"][0]["kind"]="repos";'"$SV"
mutant "a Containers page loses its Table view" "$BJ"'a=[q for q in S("containers")["pages"] if q["id"]=="all"][0];a["pages"].pop();'"$SV"
mutant "the containers section becomes an alias of Projects again" "$BJ"'d["ui"]["aliases"]["sections"]["containers"]="projects";'"$SV"
mutant "an old page alias points at a gone page" "$BJ"'d["ui"]["aliases"]["pages"]["public"]="projects/nope";'"$SV"
mutant "an old page alias is dropped" "$BJ"'del d["ui"]["aliases"]["pages"]["lib_table"];'"$SV"
mutant "the vm_view mode label is Projects again" 'import os,json;p=os.environ["D"]+"/data/container_projects.json";d=json.load(open(p));d["vm_view"]["modes"][0]["label"]="Projects";open(p,"w").write(json.dumps(d))'
mutant "a Topology row loses its All" "$BJ"'g=S("topology")["groups"][1];g["pages"].pop(0);'"$SV"
mutant "two Topology rows swap" "$BJ"'g=S("topology")["groups"];g[0],g[1]=g[1],g[0];'"$SV"
mutant "a Topology map is in two rows" "$BJ"'g=S("topology")["groups"];g[0]["pages"].append("topo_rt_dns");'"$SV"
mutant "a Topology map page is in no row" "$BJ"'S("topology")["groups"][1]["pages"].remove("topo_rt_caddy");'"$SV"
mutant "a Topology map page is renamed in the row" "$BJ"'g=S("topology")["groups"][0]["pages"];g[1],g[2]=g[2],g[1];'"$SV"
mutant "the Topology host maps lose a host" "$BJ"'g=S("topology")["groups"][4];x=g["pages"].pop();S("topology")["pages"]=[q for q in S("topology")["pages"] if q["id"]!=x];'"$SV"
mutant "a project service graph is missing from Topology" "$BJ"'g=S("topology")["groups"][6]["pages"];x=g.pop();S("topology")["pages"]=[q for q in S("topology")["pages"] if q["id"]!=x];'"$SV"
mutant "a NEW project service graph is not in Topology" "$BJ"'s=S("projects");[q for q in s["pages"] if q["id"]=="prj-cg-omniverse"][0]["pages"][0]["pages"].append({"id":"x_svc_new_containers_graphic","label":"G","icon":"ic_p_c3_stack","kind":"svc_graphic"});'"$SV"
mutant "AppsFragment loses the Topology filters" 'import os,sys;sys.path.insert(0,os.environ["H"]);from c3src import at;p=at(os.environ["D"]+"/app/src/main/java/com/diegonmarcos/cloudc3/pages/ProjectsPages.kt");t=open(p).read();assert "TopologyFilters(" in t;open(p,"w").write(t.replace("TopologyFilters(","TopologyFilt(",1))'
mutant "Obsv > Health stops hosting Apps by Host" 'import os,sys;sys.path.insert(0,os.environ["H"]);from c3src import at;p=at(os.environ["D"]+"/app/src/main/java/com/diegonmarcos/cloudc3/pages/TabFragments.kt");t=open(p).read();assert "AppsFragment.newInstance(\"host\")" in t;open(p,"w").write(t.replace("AppsFragment.newInstance(\"host\")","null",1))'
mutant "the Projects tab draws the Apps rows again" 'import os,sys;sys.path.insert(0,os.environ["H"]);from c3src import at;p=at(os.environ["D"]+"/app/src/main/java/com/diegonmarcos/cloudc3/pages/ProjectsPages.kt");t=open(p).read();assert "class ProjectsFragment : PagedFragment() {" in t;open(p,"w").write(t.replace("class ProjectsFragment : PagedFragment() {","class ProjectsFragment : PagedFragment() {\n    private var catSel = 0",1))'
mutant "TopologyPages stops drawing the Ops maps" 'import os,sys;sys.path.insert(0,os.environ["H"]);from c3src import at;p=at(os.environ["D"]+"/app/src/main/java/com/diegonmarcos/cloudc3/pages/TopologyPages.kt");t=open(p).read();assert "OpsMapFragment" in t;open(p,"w").write(t.replace("OpsMapFragment","NoMapHere"))'
mutant "TopologyPages stops drawing the mail maps" 'import os,sys;sys.path.insert(0,os.environ["H"]);from c3src import at;p=at(os.environ["D"]+"/app/src/main/java/com/diegonmarcos/cloudc3/pages/TopologyPages.kt");t=open(p).read();assert "MailStackFragment" in t;open(p,"w").write(t.replace("MailStackFragment","NoMailHere"))'
mutant "TopologyPages stops calling the VPN topo leaf" 'import os,sys;sys.path.insert(0,os.environ["H"]);from c3src import at;p=at(os.environ["D"]+"/app/src/main/java/com/diegonmarcos/cloudc3/pages/TopologyPages.kt");t=open(p).read();assert "networkTopoLeaf" in t;open(p,"w").write(t.replace("networkTopoLeaf","noLeaf"))'
mutant "the routing topology section is not drawn" 'import os,sys;sys.path.insert(0,os.environ["H"]);from c3src import at;p=at(os.environ["D"]+"/app/src/main/java/com/diegonmarcos/cloudc3/pages/TopologyPages.kt");t=open(p).read();assert "RoutingFragment" in t;open(p,"w").write(t.replace("RoutingFragment","NoRouting"))'
mutant "a NEW map fragment appears in the app" 'import os;p=os.environ["D"]+"/app/src/main/java/com/diegonmarcos/cloudc3/pages/NewMapFragment.kt";open(p,"w").write("package x\nclass ShinyMapFragment : KitComposeFragment() {}\n")'
mutant "a NEW topology composable appears in the app" 'import os;p=os.environ["D"]+"/app/src/main/java/com/diegonmarcos/cloudc3/pages/NewTopo.kt";open(p,"w").write("package x\n@Composable\nfun ShinyTopologyBoard() {}\n")'
mutant "a Topology page loses its component arm" 'import os,sys;sys.path.insert(0,os.environ["H"]);from c3src import at;p=at(os.environ["D"]+"/app/src/main/java/com/diegonmarcos/cloudc3/pages/TopologyPages.kt");t=open(p).read();assert "\"topo_infra_flow\"" in t;open(p,"w").write(t.replace("\"topo_infra_flow\"","\"topo_infra_nope\""))'

echo "test-c3-nav-2171: $PASS passed, $FAIL failed"
[ "$FAIL" -eq 0 ]
