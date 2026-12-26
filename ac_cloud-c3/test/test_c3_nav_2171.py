#!/usr/bin/env python3
"""#2171 Cloud C3: Containers merged into Projects, and the Topology tab. check(app_dir) returns the problems; the shell wrapper
test-c3-nav-2171.sh runs it on the real tree and on mutated copies (each mutation must make it red).

N1 the bottom nav is Infra | Network | Projects | Home | Stores | Obsv; #2250 Topology is off the bar, drawn under Infra > Diagrams
N2 Projects has THREE rows: Docs | Apps by Proj | Apps by Host, with the exact pages; labels are the container_projects.json vm_view modes
N3 FIELD PARITY against the frozen baseline of today's Containers and Projects pages (test/fixtures/containers-projects-2171-before.json):
   every id, label, icon, kind and project field is still declared, at the same depth under its page
N4 ALIASES: every old section/page alias still resolves, every old id resolves into Projects, containers is an alias of projects
N5 Topology rows are exact (Network | Routing | Infra | Apps by Proj | Apps by Host | Services), each starts with All, every map page is in exactly one row
N6 DISCOVERY GUARD: every map/topology component of the app (fragments and public composables) is in Topology, directly or through a named host
"""
import json, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.dont_write_bytecode = True
sys.path.insert(0, HERE)
from c3src import at, walk as c3walk  # noqa: E402  #2216 sources live in src/main or src/commonMain
KT = "app/src/main/java/com/diegonmarcos/cloudc3/"

TOPO_ROWS = [
    ("topo_network", "Network", ["topo_net_all", "topo_net_hub", "topo_net_wgmesh", "topo_net_routes", "topo_net_security"]),
    ("topo_routing", "Routing", ["topo_rt_all", "topo_rt_public", "topo_rt_private", "topo_rt_dns", "topo_rt_caddy"]),
    ("topo_infra", "Infra", ["topo_infra_all", "topo_infra_service", "topo_infra_infrastructure", "topo_infra_orchestration", "topo_infra_release", "topo_infra_flow"]),
    ("topo_proj", "Apps by Proj", ["topo_proj_all", "topo_proj_containers", "topo_proj_unix", "topo_proj_cg", "topo_proj_capital", "topo_proj_hardtech", "topo_proj_wiki", "topo_proj_projects", "topo_proj_42"]),
    ("topo_host", "Apps by Host", ["topo_host_all", "topo_host_oci-apps", "topo_host_oci-analytics", "topo_host_oci-mail", "topo_host_gcp-proxy", "topo_host_surface-8-pro", "topo_host_samsung-a37", "topo_host_samsung-s21plus", "topo_host_unknown"]),
    ("topo_svc", "Services", ["topo_svc_all", "topo_svc_drive", "topo_svc_mail", "topo_svc_chat", "topo_svc_analytics", "topo_svc_others", "topo_svc_dns", "topo_svc_c3", "topo_svc_network", "topo_svc_agi", "topo_svc_mail_in", "topo_svc_mail_out", "topo_svc_mail_map"]),
    ("topo_psvc", "Project services", ["topo_psvc_all", "topo_psvc_prj-unix-superapp_svc_infra-api-cloud-superapp-mcp_containers_graphic", "topo_psvc_prj-capital-finterm_svc_infra-obs-ntfy_containers_graphic", "topo_psvc_prj-unix-cloudme_svc_infra-api-cloud-me-api_containers_graphic", "topo_psvc_prj-capital-finterm_svc_user-fin-fin-api_containers_graphic", "topo_psvc_prj-capital-finterm_svc_user-news-news-gdelt_containers_graphic"]),
]

# components that are maps because of what they draw, hosted by a component that IS a Topology page (name -> host named in TopologyPages.kt)
HOSTED = {
    "NetGraphHost": "networkTopoLeaf", "NetGraphScreen": "networkTopoLeaf",
    "TopologyMap": "networkTopoLeaf",   # #2248 drawn by VpnTopoFragment (Topology > Network > Hub)
    "OpsMapBody": "OpsMapFragment", "OpsMapScreen": "OpsMapFragment", "OpsMapPage": "OpsMapFragment",   # #2358 OpsMapBody calls the shared OpsMapPage
    "TopoDiagram": "RoutingFragment", "RoutingTopoOnly": "RoutingFragment",
    "MailTopologyCanvas": "MailStackFragment", "MailTopologyScreen": "MailStackFragment", "PlanCanvas": "MailStackFragment",
    "TopologyScreen": "TopologyViewFragment", "TopologyViewBody": "TopologyViewFragment", "TopologyViewPage": "TopologyViewFragment",
    "TopologyFilters": "C3StackFragment", "TopologyBandHeader": "C3StackFragment", "TopologyBandEmpty": "C3StackFragment", "TopologySectionBody": "C3StackFragment",
}
# fragments reached through a named function of TopologyPages.kt (the function must hold the fragment in its body)
VIA = {"NetViewerFragment": "networkTopoLeaf", "VpnTopoFragment": "networkTopoLeaf", "SubTabsFragment": "networkTopoLeaf"}
# discovered by name but not a map: why
NOT_A_MAP = {
    "TopologyFragment": "the Topology tab itself", "TopologyOverviewFragment": "the Topology All page",
}


def J(p):
    with open(p, encoding="utf-8") as f:
        return json.load(f)


# #2276 the Unix projects as the ticket renames, adds and orders them; applied to the frozen baseline, which is never regenerated
UNIX_2276 = {"superapp": "\U0001F4F1 Cloudy-Android", "cloudy": "\u2601\uFE0F Cloudy-C3", "cloudme": "\U0001F64B Cloud Me"}
ADDED_2276 = {"webapps", "linux"}
ORDER_2276 = ["webapps", "superapp", "linux", "cloudy", "cloudme"]


def declared_2276(fx):
    """The baseline with the three Unix labels renamed and the area's projects in the new order."""
    for name, pre in (("projects", "prj-unix-"), ("containers", "pj-unix-")):
        for p in flat(fx[name]["pages"]):
            key = p["id"][len(pre):] if p["id"].startswith(pre) else None
            if key in UNIX_2276:
                p["label"] = UNIX_2276[key] if name == "projects" else UNIX_2276[key].split(" ", 1)[1]
    for p in fx["projects"]["pages"]:
        if p["id"] == "prj-unix":
            p["pages"].sort(key=lambda q: ORDER_2276.index(q["id"][len("prj-unix-"):]))
    return fx


NOTIFY_2436 = "prj-capital-finterm_svc_infra-obs-ntfy"
NAMES_2436 = ["github-rss", "ntfy", "rss-gateway", "syslog-bridge"]


def declared_2436(fx):
    """The baseline with the ntfy service moved from Capital > FinTerm under Cloudy-C3 > Obsv as Notify: its label, project and containers, nothing else."""
    for p in flat(fx["projects"]["pages"]):
        if p["id"] == NOTIFY_2436 or p["id"].startswith(NOTIFY_2436 + "_"):
            p["project"] = "pj-unix-cloudy"
            if "names" in p:
                p["names"] = NAMES_2436
        if p["id"] == NOTIFY_2436:
            p.update(label="Notify", group="Infra")
        if p["id"] == NOTIFY_2436 + "_docs":   # it keeps its Docs inside itself, as Obsv > Notify
            p.update(label="Docs", icon="info")
    return fx


def without_added(ids):
    return [i for i in ids if not (i.split("-unix-")[-1] in ADDED_2276 and "-unix-" in i)]


def sections(app):
    return {s["id"]: s for s in J(os.path.join(app, "build.json"))["ui"]["sections"]}


def flat(pages):
    for p in pages or []:
        yield p
        yield from flat(p.get("pages"))


def apps_pages(sec):
    """The Apps pages in the former Containers layout: All, every project hoisted out of its category page, every host page."""
    docs = {i for g in sec["groups"] if not g["id"].startswith("apps_") for i in g["pages"]}   # #2219 Home and one row per area are the Docs rows
    out = []
    for p in sec["pages"]:
        if p["id"] in docs:
            continue
        if p["id"].startswith("cat-"):
            out += [q for q in p["pages"] if not q["id"].endswith("_all")]
        else:
            out.append(p)
    return out


def source(app, f):
    with open(at(os.path.join(app, KT, f)), encoding="utf-8") as fh:
        return fh.read()


def strip_comments(t):
    return re.sub(r"//[^\n]*", "", re.sub(r"/\*.*?\*/", "", t, flags=re.S))


def check(app):
    bad = []
    bj = J(os.path.join(app, "build.json"))
    ui = bj["ui"]
    secs = sections(app)
    fx = declared_2436(declared_2276(J(os.path.join(app, "test", "fixtures", "containers-projects-2171-before.json"))))
    cp = J(os.path.join(app, "data", "container_projects.json"))

    # N1
    want_nav = ["infra", "network", "projects", "home", "agi", "stores", "ops"]
    if ui["bottom_nav"] != want_nav:
        bad.append("N1 bottom nav is %s, not %s" % (ui["bottom_nav"], want_nav))
    if [p.get("label") for p in secs["infra"].get("parents", []) if p.get("hosts") == "topology"] != ["Diagrams"]:
        bad.append("N1 Topology is not drawn under Infra > Diagrams (#2250)")
    if "containers" in ui["bottom_nav"]:
        bad.append("N1 the Containers tab is on the bottom nav again (#2219 it is a hidden section hosted by Obsv > Health)")
    if [secs[i]["label"] for i in ui["bottom_nav"] if i in secs] != ["Infra", "Network", "Projects", "Home", "AGI", "Stores", "Obsv"]:
        bad.append("N1 bottom nav labels are %s" % [secs[i]["label"] for i in ui["bottom_nav"] if i in secs])

    # N2 (#2219) the Projects tab has the Docs rows only: Home (Home | Repos) and one row per area of today's Projects pages, each holding that area's projects. The Apps rows
    # (Apps by Proj, Apps by Host) are the hidden `containers` section's: its pages are the former Containers tab's, hosted by Obsv > Health
    pj = secs["projects"]
    cn = secs["containers"]
    for name, sec in (("Projects", pj), ("Containers", cn)):
        if sec.get("nav_mode") != "horizontal_two_rows":
            bad.append("N2 %s is not nav_mode horizontal_two_rows" % name)
    all_groups = pj.get("groups") or []
    want_rows = [("home", "Docs")] + [(p["id"], p["label"]) for p in fx["projects"]["pages"] if p.get("pages")]
    if [(g["id"], g["label"]) for g in all_groups] != want_rows:
        bad.append("N2 the Projects rows are %s, not Home and one per area %s" % ([(g["id"], g["label"]) for g in all_groups], want_rows))
    want_docs = [p["id"] for p in fx["projects"]["pages"] if not p.get("pages")] + ["prj-table"] + [q["id"] for p in fx["projects"]["pages"] if p.get("pages") for q in p["pages"]]
    if without_added([i for g in all_groups for i in g["pages"]]) != want_docs:
        bad.append("N2 the Projects rows hold %s, not today's pages %s (Home | Repos | Table, then the projects of each area)" % ([i for g in all_groups for i in g["pages"]], want_docs))
    groups = [{"id": "docs"}] + (cn.get("groups") or [])
    if [(g["id"], g.get("label")) for g in groups[1:]] != [("apps_proj", "Apps by Proj"), ("apps_host", "Apps by Host")]:
        bad.append("N2 the Containers rows are %s, not Apps by Proj | Apps by Host" % [(g["id"], g.get("label")) for g in groups[1:]])
    else:
        by = {p["id"]: p for p in cn["pages"]}
        cats = fx["categories"]
        want_proj = ["all"] + ["cat-" + c.lower() for c in cats]
        if groups[1]["pages"] != want_proj:
            bad.append("N2 Apps by Proj row is %s, not %s" % (groups[1]["pages"], want_proj))
        elif [by[i]["label"] for i in groups[1]["pages"]] != ["All"] + cats:
            bad.append("N2 Apps by Proj labels are %s, not All + the categories %s" % ([by[i]["label"] for i in groups[1]["pages"]], cats))
        want_host = [p["id"] for p in fx["containers"]["pages"] if p["id"].startswith("vm-")]
        want_host_labels = [p["label"] for p in fx["containers"]["pages"] if p["id"].startswith("vm-")]
        if groups[2]["pages"] != want_host:
            bad.append("N2 Apps by Host row is %s, not today's VM pages %s" % (groups[2]["pages"], want_host))
        elif [by[i]["label"] for i in groups[2]["pages"]] != want_host_labels:
            bad.append("N2 Apps by Host labels are %s, not %s" % ([by[i]["label"] for i in groups[2]["pages"]], want_host_labels))
        named = [i for g in groups[1:] for i in g["pages"]]
        if sorted(named) != sorted(p["id"] for p in cn["pages"]) or len(named) != len(set(named)):
            bad.append("N2 a top page of Containers is in no row or in two rows (the shared nav would invent a fourth row)")
    # the two Obsv > Health pages that host the rows
    ops = secs["ops"]
    hp = [q for q in next(p for p in ops["pages"] if p["id"] == "ops_health")["pages"] if q["id"].startswith("ops_health_apps_")]
    if [(q["id"], q["label"]) for q in hp if q["id"] != "ops_health_apps"] != [("ops_health_apps_proj", "Apps by Proj"), ("ops_health_apps_host", "Apps by Host")]:
        bad.append("N2 Obsv > Health does not carry the Apps by Proj and Apps by Host pages")
    modes = {m["id"]: m["label"] for m in cp["vm_view"]["modes"]}
    if modes != {"projects": "Apps by Proj", "vm": "Apps by Host"}:
        bad.append("N2 container_projects.json vm_view.modes labels are %s, not Apps by Proj / Apps by Host" % modes)
    if len(groups) == 3 and (groups[1]["label"] != modes.get("projects") or groups[2]["label"] != modes.get("vm")):
        bad.append("N2 the row labels differ from the vm_view modes labels")

    # N3 parity
    if len(groups) == 3:
        have = {p["id"]: p for p in flat(pj["pages"])}
        chave = {p["id"]: p for p in flat(cn["pages"])}
        # #2219 the reorganisation moves three things and nothing else: an area page becomes a row (group), `<project>_services` becomes `<project>_docs_services` (under Docs),
        # and a project's own children are now Docs | its row services; every other page keeps its id, label, icon and fields
        areas = {p["id"]: p for p in fx["projects"]["pages"] if p.get("pages")}
        rows = {g["id"]: g for g in all_groups}
        def moved(pid):
            if pid.endswith("_services_none"):
                return pid[:-len("_services_none")] + "_docs_services_none"
            if pid.startswith("prj-") and pid.endswith("_services"):
                return pid[:-len("_services")] + "_docs_services"
            return pid
        for p in flat(fx["projects"]["pages"]):
            if p["id"] in areas:
                g = rows.get(p["id"])
                if g is None or g["label"] != p["label"] or without_added(g["pages"]) != [c["id"] for c in p["pages"]]:
                    bad.append("N3 the area page %s is not a row with the same label and projects" % p["id"])
                continue
            q = have.get(moved(p["id"]))
            if q is None:
                bad.append("N3 Projects page %s is gone" % p["id"])
                continue
            # a service's Docs page now sits under Docs > Services, so it is labelled with the service (its label and icon)
            svc_doc = p.get("kind") == "svc_docs" and p["id"].endswith("_docs")
            parent_svc = have.get(p["id"][:-len("_docs")]) if svc_doc else None
            for k in ("label", "icon", "kind", "project", "separator_before", "emoji_only", "nav_view", "names", "link", "group", "readme"):
                ok = [p.get(k)] + ([(parent_svc or {}).get(k)] if (svc_doc and k in ("label", "icon") and parent_svc) else [])
                if q.get(k) not in ok:
                    bad.append("N3 Projects page %s field %s is %r, was %r" % (p["id"], k, q.get(k), p.get(k)))
            for c in p.get("pages") or []:
                if moved(c["id"]) not in have:
                    bad.append("N3 Projects page %s lost its child %s" % (p["id"], c["id"]))
        for p in flat(fx["containers"]["pages"]):
            q = chave.get(p["id"])
            if q is None:
                bad.append("N3 Containers page %s is gone" % p["id"])
                continue
            for k in ("label", "icon"):
                if p.get(k) != q.get(k):
                    bad.append("N3 Containers page %s field %s is %r, was %r" % (p["id"], k, q.get(k), p.get(k)))
            if [c["id"] for c in p.get("pages") or []] != [c["id"] for c in q.get("pages") or []]:
                bad.append("N3 Containers page %s children changed" % p["id"])
        # every category page nests All and its projects, each Topology | Table
        for g in groups[1]["pages"][1:]:
            cat = chave[g]
            if [c["id"] for c in cat["pages"]][:1] != [g + "_all"]:
                bad.append("N3 category page %s does not open on its All view" % g)

    # N4 aliases
    al = ui["aliases"]
    if "containers" in al["sections"]:
        bad.append("N4 ui.aliases.sections still maps containers (it is the hidden Apps section again, #2219)")
    if "topology" in al["sections"]:
        bad.append("N4 ui.aliases.sections still maps topology (it is a section again)")
    ids_all = {p["id"] for s in ui["sections"] for p in flat(s.get("pages"))}
    sec_ids = set(secs)
    for old, tgt in fx["aliases"]["pages"].items():
        sec, _, page = tgt.partition("/")
        now = al["pages"].get(old)
        if now is None:
            bad.append("N4 alias %s is gone" % old)
            continue
        nsec, _, npage = now.partition("/")
        if sec == "containers":
            # a Containers id lives in the hidden containers section (hosted by Obsv > Health), same page id
            if now != "containers/%s" % page:
                bad.append("N4 alias %s -> %s, baseline %s (expected containers/%s)" % (old, now, tgt, page))
        elif nsec not in sec_ids:
            bad.append("N4 alias %s points at %s, which is no section" % (old, now))
        if npage and npage not in ids_all:
            bad.append("N4 alias %s points at %s, which is no declared page" % (old, now))
    for old, tgt in fx["aliases"]["sections"].items():
        if old == "topology":
            continue
        new = tgt
        if tgt == "containers":   # #2219 the old section id `containers` is the hidden Apps section itself: no alias is needed (and none is declared)
            if old in al["sections"] or "containers" not in sec_ids:
                bad.append("N4 section id %s: the containers section is not the hidden Apps section" % old)
            continue
        if al["sections"].get(old) != new:
            bad.append("N4 section alias %s -> %s, expected %s" % (old, al["sections"].get(old), new))
        if new not in sec_ids:
            bad.append("N4 section alias %s -> %s, which is no section" % (old, new))
    cn_ids = {p["id"] for p in flat(cn["pages"])}
    for p in flat(fx["containers"]["pages"]):
        if p["id"] not in cn_ids:
            bad.append("N4 old Containers id %s is not a page of the hidden Containers section" % p["id"])

    # N5 Topology rows
    tp = secs["topology"]
    if tp.get("nav_mode") != "horizontal_two_rows":
        bad.append("N5 Topology is not nav_mode horizontal_two_rows")
    got = [(g["id"], g["label"], g["pages"]) for g in tp.get("groups") or []]
    if got != [(a, b, c) for a, b, c in TOPO_ROWS]:
        bad.append("N5 Topology rows are %s, not %s" % (got, TOPO_ROWS))
    tpages = {p["id"]: p for p in tp["pages"]}
    named = [i for _, _, ps in got for i in ps]
    if sorted(named) != sorted(tpages) or len(named) != len(set(named)):
        bad.append("N5 a Topology map page is in no row, or in two rows")
    for gid, _, ps in got:
        if not ps or not ps[0].endswith("_all") or tpages.get(ps[0], {}).get("label") != "All":
            bad.append("N5 Topology row %s does not start with All" % gid)
        if len([i for i in ps if i.endswith("_all")]) != 1:
            bad.append("N5 Topology row %s has not exactly one All" % gid)
    # the host row is derived: one page per Apps by Host page after All
    if len(groups) == 3:
        vm = [i[len("vm-"):] for i in groups[2]["pages"] if i != "vm-all"]
        have_hosts = [i[len("topo_host_"):] for i in (got[4][2] if len(got) > 4 else []) if not i.endswith("_all")]
        if vm != have_hosts:
            bad.append("N5 Topology host maps %s differ from the Apps by Host pages %s" % (have_hosts, vm))

    # N7 every service graph of every project is a Topology page (Cloudy's are the Services row, the rest the Project services row)
    sys.path.insert(0, os.path.join(app, "data"))
    import importlib
    psvc = importlib.import_module("gen_topology_psvc")
    want_g = {p["id"] for p, _ in psvc.graphics(ui)} | {p["id"] for p in flat(secs["projects"]["pages"]) if p.get("kind") == "svc_graphic" and p["id"].startswith("svc_")}
    have_g = {i[len("topo_psvc_"):] for i in tpages if i.startswith("topo_psvc_") and not i.endswith("_all")} | {"svc_" + i[len("topo_svc_"):] + "_containers_graphic" for i in tpages if i.startswith("topo_svc_") and not i.endswith(("_all", "mail_in", "mail_out", "mail_map"))}
    for miss in sorted(want_g - have_g):
        bad.append("N7 the service graph %s is in no Topology row" % miss)
    for extra in sorted(have_g - want_g):
        bad.append("N7 Topology page for %s, which is no service graph of Projects" % extra)

    # N8 (#2219) the rows moved to Obsv > Health keep every filter and view of the former Projects rows: AppsFragment draws the former body (project, category and host
    # choices filtering together, the Topology | Table views, the Topology filters) and the two Health pages host it
    try:
        pp = strip_comments(source(app, "pages/ProjectsPages.kt"))
        tfs = strip_comments(source(app, "pages/TabFragments.kt"))
        ma = strip_comments(open(at(os.path.join(app, "app", "src", "main", "java", "com", "diegonmarcos", "cloudc3", "MainActivity.kt")), encoding="utf-8").read())
    except OSError:
        return bad + ["N8 ProjectsPages.kt, TabFragments.kt or MainActivity.kt is missing"]
    m = re.search(r"class AppsFragment : PagedFragment\(\) \{.*?\n\}\n", pp, re.S)
    body = m.group(0) if m else ""
    for marker, why in (("ContainersChrome(", "the project / view chrome"), ("TopologyFilters(", "the Topology filters (host, type)"), ("catSel", "the category choice"), ("projSel", "the project choice"),
                        ("vmSel", "the host choice (AND with the others)"), ("viewSel", "the Topology | Table view"), ("RoutesTableFragment.newInstance(scope)", "the Table body"),
                        ("STACK_TOPOLOGY", "the Topology body"), ("onGroupPick", "the Apps by Host row pick"), ("groupSelectedIds", "the lit row chips"), ("ProjectIcons.chip", "the Docs chips of the rows")):
        if marker not in body:
            bad.append("N8 AppsFragment no longer carries %s (%s)" % (marker, why))
    if "class ProjectsFragment" in pp and re.search(r"class ProjectsFragment.*?\n\}\n", pp, re.S) and any(k in re.search(r"class ProjectsFragment.*?\n\}\n", pp, re.S).group(0) for k in ("catSel", "ContainersChrome(")):
        bad.append("N8 the Projects tab still draws the Apps rows")
    for leaf, rows in (("apps_proj", "proj"), ("apps_host", "host")):
        if not re.search(r'"%s" -> .*AppsFragment\.newInstance\("%s"\)' % (leaf, rows), tfs):
            bad.append("N8 Obsv > Health page %s does not host AppsFragment(%s)" % (leaf, rows))
    if not re.search(r'"containers" -> AppsFragment\(\)', ma):
        bad.append("N8 the hidden containers section is not dispatched to AppsFragment (a deep link to an old Containers id)")

    # N6 discovery guard
    try:
        tpk = strip_comments(source(app, "pages/TopologyPages.kt"))
    except OSError:
        return bad + ["N6 pages/TopologyPages.kt is missing"]
    tpk_code = tpk
    for pid in tpages:
        if pid.endswith("_all"):
            continue
        if '"%s"' % pid not in tpk_code and not any(pid.startswith(pre) for pre in ("topo_proj_", "topo_host_", "topo_svc_", "topo_psvc_")):
            bad.append("N6 Topology page %s resolves to no component in TopologyPages.kt" % pid)
    discovered = {}
    root = os.path.join(app, KT)
    for dp, _d, files in c3walk(root):
        for f in sorted(files):
            if not f.endswith(".kt"):
                continue
            code = strip_comments(open(os.path.join(dp, f), encoding="utf-8").read())
            for m in re.finditer(r"\bclass (\w+)\s*(?:\([^)]*\))?\s*:\s*(?:KitComposeFragment|PagedFragment|Fragment)\(\)", code):
                n = m.group(1)
                if re.search(r"Topo|Topology|Map|Graph|Canvas|Stack|NetViewer|Diagram", n):
                    discovered[n] = f
            for m in re.finditer(r"@Composable\s+(?:internal\s+)?fun\s+(\w+)\(", code):
                n = m.group(1)
                if re.search(r"Topo|Topology|Map|Graph|Canvas|Diagram", n):
                    discovered[n] = f
    for n, f in sorted(discovered.items()):
        if n in NOT_A_MAP:
            continue
        if re.search(r"\b%s\b" % n, tpk_code):
            continue
        if n in VIA:
            via = VIA[n]
            m = re.search(r"fun %s\(.*?\n\}" % via, "\n".join(strip_comments(open(os.path.join(dp, ff), encoding="utf-8").read()) for dp, _d, fs in c3walk(root) for ff in fs if ff.endswith(".kt")), re.S)
            if via in tpk_code and m and re.search(r"\b%s\b" % n, m.group(0)):
                continue
            bad.append("N6 %s (%s) is reached through %s, which TopologyPages.kt does not call or which does not hold it" % (n, f, via))
            continue
        host = HOSTED.get(n)
        if host and re.search(r"\b%s\b" % host, tpk_code):
            continue
        bad.append("N6 map component %s (%s) is not in Topology: add a page for it (or name its host in HOSTED)" % (n, f))
    return bad


if __name__ == "__main__":
    app = sys.argv[1] if len(sys.argv) > 1 else os.path.dirname(HERE)
    problems = check(app)
    for p in problems:
        print("    " + p)
    sys.exit(1 if problems else 0)
