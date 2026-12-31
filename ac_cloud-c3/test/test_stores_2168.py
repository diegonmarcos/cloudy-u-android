#!/usr/bin/env python3
"""#2168 Stores is two rows (Workflows | Releases | Deployments) on the fleet's shared navbar, every page is cache first, and nothing of the former pages is lost.

  S1 NAV SHAPE      ui.sections[stores] declares `nav_mode: horizontal_two_rows` and exactly three groups, in order: Workflows = Workflows | Commits | Queues | Builds | Containers,
                    Releases = Releases | Images | Topology, Deployments = Deployments | History; the flat page list is exactly those ten pages and none nests pages
  S2 NO CUSTOM ROWS the Kotlin of the Stores pages draws no tab strip, page strip or chip row of its own (no NavBarTopSecondRow(s), PageTabs, TabRow, FilterChips, ViewerSwitch);
                    StoresFragment dispatches every declared page and nothing else, to the board fragments
  S3 ALIASES        every page id of the baseline (test/fixtures/stores-2168-before.json) is declared or resolves through ui.aliases.pages to a declared Stores page; the three
                    owner-deleted pages (Apps, Home, Agents) are aliases and not declared
  S4 PARITY         every data field of the baseline is carried by the page that is named for it (its source marker is in the Kotlin of the boards) and every dataset is declared
  S5 CACHE FIRST    StoresStore keeps every answer with its time and primes before it refreshes, a failed refresh keeps the copy (StoresBoard.keep), every board page primes first and
                    prints "as of"
  S6 EMPTY HISTORY  the build history is derived from the jobs when no job log was read (the root cause of the empty history), never from logs alone
  S7 MUTATION       each guard above is proven red by a planted fault
Own-source only: python3.
"""
import copy, json, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.dont_write_bytecode = True
sys.path.insert(0, HERE)
from c3src import at, walk as c3walk  # noqa: E402  #2216 sources live in src/main or src/commonMain
APP = os.path.dirname(HERE)
KT = os.path.join(APP, "app", "src", "main", "java", "com", "diegonmarcos", "cloudc3", "pages")


def load(p):
    with open(os.path.join(APP, p), encoding="utf-8") as f:
        return json.load(f)


def text(p):
    with open(at(p), encoding="utf-8") as f:
        return f.read()


WANT_GROUPS = [
    ("roadmaps", "RoadMaps", [("stores_roadmap_items", "Items"), ("stores_roadmap_project", "By project"), ("stores_roadmap_repo", "By repo"), ("stores_roadmap_category", "By category"), ("stores_roadmap_family", "By family"), ("stores_roadmap_scope", "By scope"), ("stores_roadmap_priority", "By priority"), ("stores_roadmap_timeline", "Timeline")]),   # #2509
    ("tickets", "Tickets", [("stores_tickets_summary", "Summary"), ("stores_tickets_hold", "On Hold"), ("stores_tickets_backlog", "Backlog"), ("stores_tickets_history", "History")]),   # #2219 #2509
    ("agents", "Agents", [("stores_agents_active", "Active"), ("stores_agents_idle", "Idle"), ("stores_agents_history", "History")]),   # #2219
    ("workflows", "Pipeline", [("stores_commits", "Commits"), ("stores_workflows", "Actions"), ("stores_queues", "Queue"), ("stores_builds", "Builds")]),
    ("releases", "Releases", [("stores_releases", "All"), ("stores_images", "Images"), ("stores_bin", "Bin")]),
    ("deployments", "Deploys", [("stores_deploy_actions", "Actions"), ("stores_deployments", "Containers"), ("stores_js", "Webapps-Js"), ("stores_wasm", "Webapps-Wasm"), ("stores_bin_apk", "Bin-Apk"), ("stores_bin_deb", "Bin-Deb")]),   # #2481
]
# #2509 the rows follow the groups (RoadMaps above Tickets), the flat list starts with the Tickets pages: its first page is where Stores opens
WANT_FLAT = [WANT_GROUPS[1], WANT_GROUPS[0]] + WANT_GROUPS[2:]
BOARD_FILES = ["StoresBoard.kt", "StoresBoardScreen.kt", "StoresBoardFragment.kt", "StoresStore.kt", "StoresFeeds.kt"]
STRIP_WORDS = ("NavBarTopSecondRow", "NavBarTopSecondRows", "PageTabs", "TabRow", "ScrollableTabRow", "FilterChips(", "ViewerSwitch(", "TabLayout")
DELETED = ("stores_workflow_apps", "stores_home", "stores_agents")
# #2208 pages that left Stores, and where their content is one tap away (section, page); their ids are aliases to it
MOVED_OUT = {"stores_workflow_apps": ("ops", "ops_health_containers"), "stores_containers": ("ops", "ops_health_containers"), "stores_release_topology": ("topology", "topo_infra_release")}
MOVED_OUT_DATASETS = {"release_topology"}


def blank(src):
    return re.sub(r"//[^\n]*", "", re.sub(r"/\*.*?\*/", "", src, flags=re.S))


def flat(pages):
    for p in pages:
        yield p
        yield from flat(p.get("pages", []))


def stores(bj):
    return next((s for s in bj["ui"]["sections"] if s["id"] == "stores"), None)


def nav_problems(bj):
    bad = []
    st = stores(bj)
    if st is None:
        return ["S1 the stores section is gone"]
    if st.get("nav_mode") != "horizontal_two_rows":
        bad.append("S1 nav_mode is %r, not horizontal_two_rows" % st.get("nav_mode"))
    if [(g["id"], g["label"], g["pages"]) for g in st.get("groups", [])] != [(i, l, [p for p, _ in ps]) for i, l, ps in WANT_GROUPS]:
        bad.append("S1 the groups are not Pipeline (Commits Actions Queue Builds), Releases (All Images Bin), Deployments (Deployments History)")
    top = {p["id"]: p for p in st.get("pages", [])}
    if list(top) != [p for _, _, ps in WANT_FLAT for p, _ in ps]:
        bad.append("S1 the flat page list is %s" % list(top))
    for _, _, ps in WANT_GROUPS:
        for pid, label in ps:
            if pid in top and top[pid]["label"] != label:
                bad.append("S1 page %s is labelled %r, not %r" % (pid, top[pid]["label"], label))
    for pid, p in top.items():
        if p.get("pages"):
            bad.append("S1 page %s nests pages: the groups are the rows" % pid)
    for d in DELETED:
        if d in top:
            bad.append("S1 the deleted page %s is declared again" % d)
    for p in st.get("pages", []):
        if p.get("label") in ("Apps", "Home", "Agents", "Dagu", "Workflow"):
            bad.append("S1 a page is labelled %s" % p["label"])
    return bad


def source_problems(srcs, dispatch):
    bad = []
    for name, src in srcs.items():
        code = blank(src)
        for w in STRIP_WORDS:
            if w in code:
                bad.append("S2 %s draws %s" % (name, w))
    declared = [p for _, _, ps in WANT_FLAT for p, _ in ps]
    got = re.findall(r'"(stores_[a-z_]+)"\s*->', dispatch)
    if got != declared:
        bad.append("S2 StoresFragment dispatches %s, not the declared pages" % got)
    if "override fun section()" not in dispatch:
        bad.append("S2 StoresFragment does not draw the declared groups")
    if re.search(r"Stores(Commits|Queue|Apps|Binaries|Drift|Builds|Installs)Fragment|OrchHomeFragment|OrchWorkflowsFragment|OrchDeploysFragment|AgentsFragment|DaguFragment|OrchRegistryFragment|GhReleasesViewerFragment", dispatch):
        bad.append("S2 StoresFragment still dispatches a former page body")
    return bad


def alias_problems(bj, before):
    bad = []
    st = stores(bj)
    declared = {p["id"] for p in st["pages"]}
    al = bj["ui"]["aliases"]["pages"]
    for p in before["pages"]:
        pid = p["id"]
        if pid in declared:
            continue
        if pid in MOVED_OUT:
            sec, page = MOVED_OUT[pid]
            if al.get(pid) != "%s/%s" % (sec, page) or not any(q["id"] == page for s2 in bj["ui"]["sections"] if s2["id"] == sec for q in flat(s2.get("pages", []))):
                bad.append("S3 %s left Stores: its alias is %r, not a declared %s/%s" % (pid, al.get(pid), sec, page))
            continue
        tgt = al.get(pid)
        if tgt is None:
            bad.append("S3 %s is neither declared nor an alias" % pid)
        elif tgt.split("/", 1)[0] != "stores" or tgt.split("/", 1)[-1] not in declared:
            bad.append("S3 alias %s -> %s is not a declared Stores page" % (pid, tgt))
    for d in before["deleted_by_owner"]:
        if d in declared:
            bad.append("S3 %s was deleted by owner order but is declared" % d)
        if d not in al:
            bad.append("S3 the deleted page %s has no alias" % d)
    want = {"stores_workflow_apps": "ops/ops_health_containers", "stores_home": "stores/stores_builds", "stores_agents": "stores/stores_builds", "stores_dagu": "stores/stores_workflows",
            "stores_workflow": "stores/stores_workflows", "stores_workflow_queue": "stores/stores_queues", "stores_installs": "stores/stores_deployments", "stores_deploys": "stores/stores_deployments"}
    for k, v in want.items():
        if al.get(k) != v:
            bad.append("S3 alias %s is %r, not %s" % (k, al.get(k), v))
    return bad


def parity_problems(bj, before, kt_text):
    bad = []
    st = stores(bj)
    pages = {p["id"]: p for p in st["pages"]}
    for f in before["fields"]:
        if f["home"] in MOVED_OUT:
            sec, page = MOVED_OUT[f["home"]]
            if not any(q["id"] == page for s2 in bj["ui"]["sections"] if s2["id"] == sec for q in flat(s2.get("pages", []))):
                bad.append("S4 field %r of %s: its new place %s/%s is not declared" % (f["field"], f["page"], sec, page))
        elif f["home"] not in pages:
            bad.append("S4 field %r of %s: its page %s is not declared" % (f["field"], f["page"], f["home"]))
        if f["marker"] not in kt_text:
            bad.append("S4 field %r of %s (%s) is no longer carried: %r is gone from the boards" % (f["field"], f["page"], f["home"], f["marker"]))
    have = {d for p in st["pages"] for d in p.get("datasets", [])}
    for p in before["pages"]:
        for d in p["datasets"]:
            if d not in MOVED_OUT_DATASETS and not any(n in have for n in before["dataset_map"][d]):
                bad.append("S4 the dataset %s of %s is declared nowhere" % (d, p["id"]))
    seen = {}
    for p in st["pages"]:
        for d in p.get("datasets", []):
            if d in seen:
                bad.append("S4 the dataset %s is on two pages (%s, %s)" % (d, seen[d], p["id"]))
            seen[d] = p["id"]
    return bad


def cache_problems(store, board, screen, frag, model):
    bad = []
    if "fun prime(" not in store or "SharedPreferences" in store and "getSharedPreferences" not in store:
        bad.append("S5 StoresStore has no prime from the kept copy")
    if "StoresBoard.keep(" not in store:
        bad.append("S5 StoresStore does not apply the keep rule on a refresh")
    if "putString(\"b:$key\"" not in store or "putLong(\"t:$key\"" not in store:
        bad.append("S5 StoresStore does not persist the answer with its time")
    if "StoresStore.prime(" not in frag or frag.index("StoresStore.prime(") > frag.index("StoresStore.refresh("):
        bad.append("S5 a Stores page does not prime the cache before it refreshes")
    if "fun stampText(" not in model or "as of " not in model:
        bad.append("S5 the as-of stamp is gone")
    if "StoresBoard.stampText(" not in screen:
        bad.append("S5 the header does not print the as-of stamp")
    if "refresh failed, " not in screen:
        bad.append("S5 the header does not print the real refresh error")
    if "else -> Read(prev?.body, prev?.at ?: 0L, error ?: \"not read\")" not in model:
        bad.append("S5 a failed refresh no longer keeps the previous copy")
    for live in ("ShipLiveState.shared", "HostLiveState.shared", "StoresNetState.shared"):
        if live in frag:
            bad.append("S5 a Stores page reads %s: an in-memory read that is not cache first" % live)
    return bad


def history_problems(model):
    bad = []
    if "fun buildEvents(" not in model or "if (l != null && l.services.isNotEmpty())" not in model:
        bad.append("S6 the history no longer falls back to the job when the log has no services")
    if "val st = jobBuildState(j.state)" not in model:
        bad.append("S6 a job without a log is no longer an entry")
    if "fun logCause(" not in model or "holds no GitHub token" not in model:
        bad.append("S6 the root cause (no job log without a GitHub token) is no longer named on the page")
    if "fun olderRuns(" not in model:
        bad.append("S6 Load more has no older runs")
    return bad


def read_sources():
    srcs = {n: text(os.path.join(KT, n)) for n in BOARD_FILES}
    tabs = text(os.path.join(KT, "TabFragments.kt"))
    dispatch = tabs.split("class StoresFragment", 1)[1].split("\n}\n", 1)[0]
    return srcs, dispatch


def planted(real, a, b):
    assert a in real, a
    return real.replace(a, b, 1)


def main():
    bj, before = load("build.json"), load("test/fixtures/stores-2168-before.json")
    srcs, dispatch = read_sources()
    allkt = "\n".join(srcs.values())
    bad = []
    for fn in (lambda: nav_problems(bj), lambda: source_problems(srcs, dispatch), lambda: alias_problems(bj, before), lambda: parity_problems(bj, before, allkt),
               lambda: cache_problems(srcs["StoresStore.kt"], None, srcs["StoresBoardScreen.kt"], srcs["StoresBoardFragment.kt"], srcs["StoresBoard.kt"]),
               lambda: history_problems(srcs["StoresBoard.kt"])):
        bad += fn()
    for b in bad:
        print("  RED " + b)
    if bad:
        return 1
    # ── S7 mutations: each is applied to a copy and must turn its guard red
    muts = []
    def m_bj(fn, guard, name):
        c = copy.deepcopy(bj); fn(stores(c), c); muts.append((name, guard, nav_problems(c) if guard == "nav" else alias_problems(c, before) if guard == "alias" else parity_problems(c, before, allkt)))
    m_bj(lambda s, c: s.__setitem__("nav_mode", "horizontal"), "nav", "the two-row mode is dropped")
    m_bj(lambda s, c: s["groups"].reverse(), "nav", "the top row order changes")
    m_bj(lambda s, c: s["groups"][0]["pages"].reverse(), "nav", "the second row order changes")
    m_bj(lambda s, c: next(q for q in s["pages"] if q["id"] == "stores_queues").__setitem__("label", "Waiting"), "nav", "Queue is labelled Waiting")
    m_bj(lambda s, c: s["pages"].append({"id": "stores_home", "label": "Home", "icon": "ic_home", "datasets": ["x"]}), "nav", "the deleted Home page is declared again")
    m_bj(lambda s, c: next(q for q in s["pages"] if q["id"] == "stores_commits").__setitem__("pages", [{"id": "x", "label": "X"}]), "nav", "a page nests pages")
    m_bj(lambda s, c: c["ui"]["aliases"]["pages"].pop("stores_home"), "alias", "the Home alias is dropped")
    m_bj(lambda s, c: c["ui"]["aliases"]["pages"].__setitem__("stores_agents", "stores/stores_commits"), "alias", "Agents aliases to the wrong page")
    m_bj(lambda s, c: next(q for q in s["pages"] if q["id"] == "stores_commits").__setitem__("datasets", []), "parity", "Workflows drops its datasets")
    m_bj(lambda s, c: s["pages"].remove(next(q for q in s["pages"] if q["id"] == "stores_deployments")), "parity", "the Deployments page is dropped")
    muts.append(("a field marker is removed from the boards", "parity", parity_problems(bj, before, allkt.replace('Section("Refusals"', 'Section("x"'))))
    muts.append(("FilterChips is planted in a board screen", "rows", source_problems({**srcs, "StoresBoardScreen.kt": srcs["StoresBoardScreen.kt"] + "\nval x = { FilterChips(a, b, c) {} }"}, dispatch)))
    muts.append(("NavBarTopSecondRow is planted in a board screen", "rows", source_problems({**srcs, "StoresBoardScreen.kt": srcs["StoresBoardScreen.kt"] + "\nval x = { NavBarTopSecondRow(p) }"}, dispatch)))
    muts.append(("a former page body is dispatched", "rows", source_problems(srcs, dispatch.replace("StoresBoardFragment.newInstance(\"commits\")", "StoresCommitsFragment.newInstance()"))))
    muts.append(("the section() override is dropped", "rows", source_problems(srcs, dispatch.replace("override fun section()", "fun sec()"))))
    muts.append(("the store stops applying keep", "cache", cache_problems(srcs["StoresStore.kt"].replace("StoresBoard.keep(", "StoresBoard.kept("), None, srcs["StoresBoardScreen.kt"], srcs["StoresBoardFragment.kt"], srcs["StoresBoard.kt"])))
    muts.append(("a failed refresh blanks the copy", "cache", cache_problems(srcs["StoresStore.kt"], None, srcs["StoresBoardScreen.kt"], srcs["StoresBoardFragment.kt"], srcs["StoresBoard.kt"].replace("else -> Read(prev?.body, prev?.at ?: 0L, error ?: \"not read\")", "else -> Read(null, 0L, error)"))))
    muts.append(("the header stops printing as of", "cache", cache_problems(srcs["StoresStore.kt"], None, srcs["StoresBoardScreen.kt"].replace("StoresBoard.stampText(", "StoresBoard.x("), srcs["StoresBoardFragment.kt"], srcs["StoresBoard.kt"])))
    muts.append(("a page reads an in-memory live state", "cache", cache_problems(srcs["StoresStore.kt"], None, srcs["StoresBoardScreen.kt"], srcs["StoresBoardFragment.kt"] + "\nval s = ShipLiveState.shared", srcs["StoresBoard.kt"])))
    muts.append(("the page refreshes before it primes", "cache", cache_problems(srcs["StoresStore.kt"], None, srcs["StoresBoardScreen.kt"], srcs["StoresBoardFragment.kt"].replace("StoresStore.prime(", "StoresStore.late("), srcs["StoresBoard.kt"])))
    muts.append(("a job without a log is no longer an entry", "history", history_problems(srcs["StoresBoard.kt"].replace("val st = jobBuildState(j.state)", "val st = x"))))
    muts.append(("the history is log-only again", "history", history_problems(srcs["StoresBoard.kt"].replace("if (l != null && l.services.isNotEmpty())", "if (l != null)"))))
    muts.append(("the root cause is no longer named", "history", history_problems(srcs["StoresBoard.kt"].replace("holds no GitHub token", "x"))))
    unproven = [n for n, g, p in muts if not p]
    for n in unproven:
        print("  UNPROVEN mutation: %s" % n)
    if unproven:
        return 1
    print("  nav shape, no custom rows, aliases, parity (%d fields), cache first, empty-history root cause; %d mutations caught" % (len(before["fields"]), len(muts)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
