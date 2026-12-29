#!/usr/bin/env python3
"""#2167 Network is two rows (VPN, Routing) on the fleet's shared navbar, and nothing of the former pages is lost.

  N1 NAV SHAPE   ui.sections[network] declares `nav_mode: horizontal_two_rows` and its groups, in order (#2218): Home = ReadMe | Topo | Health, VPN = T0 | T1 | T2 | T3 | Peers | Keys,
                 Reverse Proxy = Public Routes | Private Routes | HTTPS/TLS | Caddy, DNS = Public Layers | Private Layers | Hickory, SSO = Protocols | Factors | Tools | Products | Redis; the page list is exactly those pages (Topo nests Repos | Containers | Hub | VPN Tiers | Mesh | Routes | Security, Health nests VPN | Containers | Public Routes | Private Routes);
                 #2468 VPN = Status | VPN Tunnels (Summary, T0-T4) | Peers | Keys | Magic DNS.
                 there is no Probes, C3, DNS & Caddy, Public Auth or Public Open page and no Routing Topo page
  N2 NO CUSTOM ROWS  the Kotlin of the new pages draws no tab or page strip of its own (no NavBarTopSecondRow(s), PageTabs or TabRow outside PagedFragment)
  N3 ALIASES     every id of the baseline (test/fixtures/network-2167-before.json) is declared or resolves through ui.aliases.pages to a declared page; the six
                 named ones resolve where the owner put them
  N4 PARITY      every page binding, layer and action of the VPN framework is still declared; Probes is a section of Health (include) with its Run and Clear kept;
                 every public service, every c3 endpoint and the net_dns graph and table of the baseline are still carried by a page that draws them
  N5 MUTATION    each guard above is proven red by a planted fault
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
    ("home", "Home", [("net_readme", "ReadMe"), ("net", "Topo"), ("net_health", "Health")]),
    ("vpn", "VPN", [("vpn_status", "Status"), ("vpn_tunnels", "VPN Tunnels"), ("vpn_peers", "Peers"), ("vpn_keys", "Keys"), ("vpn_magicdns", "Magic DNS")]),
    ("routing", "Reverse Proxy", [("rt_public", "Public Routes"), ("rt_private", "Private Routes"), ("rt_tls", "HTTPS/TLS"), ("rt_caddy", "Caddy")]),
    ("dns", "DNS", [("dns_public", "Public Layers"), ("dns_private", "Private Layers"), ("rt_dns", "Hickory")]),
    ("sso", "SSO", [("sso_protocols", "Protocols"), ("sso_factors", "Factors"), ("sso_tools", "Tools"), ("sso_products", "Products"), ("sso_redis", "Redis")]),
]
# #2218 the nested pages: Home > Topo and Home > Health (the former VPN > Health, VPN > Tiers and Topo pages keep their ids)
WANT_NESTED = {"vpn_tunnels": ["vpn_summary", "vpn_t0", "vpn_t1", "vpn_t2", "vpn_t3", "vpn_t4"],   # #2468
               "net": ["net_repos", "net_containers", "net_hub", "vpn_tiers", "net_wgmesh", "net_network", "net_security"],
               "net_health": ["vpn_health", "net_health_containers", "net_health_public", "net_health_private"]}
WANT_ALIAS = {"vpn": "network/vpn_health", "vpn_probes": "network/vpn_health", "net_public_auth": "network/rt_public", "net_public_open": "network/rt_public",
              "net_c3": "network/rt_private", "net_dns": "network/rt_dns"}
STRIP_WORDS = ("NavBarTopSecondRow", "NavBarTopSecondRows", "PageTabs", "TabRow", "ScrollableTabRow")


def flat(pages):
    for p in pages:
        yield p
        yield from flat(p.get("pages", []))


def nav_problems(bj):
    bad = []
    net = next((s for s in bj["ui"]["sections"] if s["id"] == "network"), None)
    if net is None:
        return ["N1 the network section is gone"]
    if net.get("nav_mode") != "horizontal_two_rows":
        bad.append("N1 nav_mode is %r, not horizontal_two_rows" % net.get("nav_mode"))
    groups = net.get("groups", [])
    if [(g["id"], g["label"], g["pages"]) for g in groups] != [(i, l, [p for p, _ in ps]) for i, l, ps in WANT_GROUPS]:
        bad.append("N1 the groups are not Home (ReadMe Topo Health), VPN (Status, VPN Tunnels, Peers, Keys, Magic DNS), Reverse Proxy (Public Routes Private Routes HTTPS/TLS Caddy), DNS (Public Layers Private Layers Hickory), SSO (Protocols Factors Tools Products Redis)")
    top = {p["id"]: p for p in net["pages"]}
    if list(top) != [p for _, _, ps in WANT_GROUPS for p, _ in ps]:
        bad.append("N1 the flat page list is %s" % list(top))
    for _, _, ps in WANT_GROUPS:
        for pid, label in ps:
            if pid in top and top[pid]["label"] != label:
                bad.append("N1 page %s is labelled %r, not %r" % (pid, top[pid]["label"], label))
    for pid, p in top.items():
        if pid not in WANT_NESTED and p.get("pages"):
            bad.append("N1 page %s nests pages: only Topo, Health and VPN Tunnels do" % pid)
    for pid, want in WANT_NESTED.items():
        got = [p["id"] for p in top.get(pid, {}).get("pages", [])]
        if got != want:
            bad.append("N1 page %s nests %s, not %s" % (pid, got, want))
    gone = {"vpn_probes", "net_c3", "net_dns", "net_public_auth", "net_public_open", "vpn"}
    for p in flat(net["pages"]):
        if p["id"] in gone:
            bad.append("N1 the removed page %s is still declared" % p["id"])
        if p["label"] in ("Probes", "C3", "DNS & Caddy", "Public Auth", "Public Open"):
            bad.append("N1 a page is still labelled %s" % p["label"])
    return bad


RENAMED_2218 = {"rt_public": "Public Routes", "rt_private": "Private Routes", "rt_dns": "Hickory", "vpn_tiers": "VPN Tiers", "vpn_health": "VPN", "net_wgmesh": "Mesh"}


def reorg_problems(bj, before2218):
    """N6 #2218 reorganise only: every page of the previous Network tree is still declared with the same id and icon (nested pages included), its label changed only
    where the owner renamed it, and it is still reachable from a group row (directly, or through the page that now nests it)."""
    bad = []
    net = next(s for s in bj["ui"]["sections"] if s["id"] == "network")
    now = {p["id"]: p for p in flat(net["pages"])}
    for p in flat(before2218["pages"]):
        n = now.get(p["id"])
        if n is None:
            bad.append("N6 the page %s of the previous Network tree is gone" % p["id"])
            continue
        if n.get("icon") != p.get("icon"):
            bad.append("N6 the page %s changed its icon" % p["id"])
        if n["label"] != RENAMED_2218.get(p["id"], p["label"]):
            bad.append("N6 the page %s is labelled %r, not %r" % (p["id"], n["label"], RENAMED_2218.get(p["id"], p["label"])))
    rows = {pid for g in net["groups"] for pid in g["pages"]}
    reach = set(rows)
    for pid in list(rows):
        reach.update(q["id"] for q in flat(now[pid].get("pages", []))) if pid in now else None
    for p in flat(before2218["pages"]):
        if p["id"] not in reach:
            bad.append("N6 the page %s is no longer reachable from a group row" % p["id"])
    return bad


def source_problems(srcs):
    bad = []
    for name, t in srcs.items():
        for w in STRIP_WORDS:
            if re.search(r"\b%s\b" % w, t):
                bad.append("N2 %s draws a strip of its own (%s)" % (name, w))
    return bad


def alias_problems(bj, before):
    bad = []
    ids = {p["id"] for s in bj["ui"]["sections"] for p in flat(s.get("pages", []))} | {s["id"] for s in bj["ui"]["sections"]}
    al = bj["ui"]["aliases"]["pages"]
    for p in flat(before["nav"]):
        if p["id"] in ids:
            continue
        dest = al.get(p["id"])
        if not dest or dest.split("/", 1)[-1] not in ids:
            bad.append("N3 the old page %s (%s) is neither declared nor aliased to a declared page" % (p["id"], p["label"]))
    for k, v in WANT_ALIAS.items():
        if al.get(k) != v:
            bad.append("N3 alias %s is %r, not %r" % (k, al.get(k), v))
    return bad


def parity_problems(bj, decl, fw, before, srcs, services_public, endpoints, opsmaps):
    bad = []
    pages = decl["pages"]
    for k, p in before["vpn_pages"].items():
        if k.startswith("_"):
            continue
        now = pages.get(k)
        if now is None or any(b not in now["blocks"] for b in p["blocks"]) or any(l not in now["layers"] for l in p["layers"]) or (p.get("secure") and not now.get("secure")):
            bad.append("N4 the VPN page binding %s lost a block, a layer or its screenshot block" % k)
    if "vpn_probes" not in pages.get("vpn_health", {}).get("include", []):
        bad.append("N4 Probes is not a section of Health (vpn_health.include)")
    if "vpn_probes" not in fw["pages"]["vpn_health"].get("include", []):
        bad.append("N4 the generated framework does not include Probes in Health: rerun data/gen_vpn_framework.py")
    acts = {a["id"]: a for a in decl["actions"]}
    ids = {p["id"] for s in bj["ui"]["sections"] for p in flat(s.get("pages", []))}
    al = bj["ui"]["aliases"]["pages"]
    for a in before["vpn_actions"]:
        now = acts.get(a["id"])
        if now is None or now["effect"] != a["effect"] or now["backing"] != a["backing"]:
            bad.append("N4 the VPN action %s was removed or changed" % a["id"])
            continue
        m = re.match(r"^page:network/(.+)$", a["backing"])
        if m and m.group(1) not in ids and al.get(m.group(1), "").split("/")[-1] not in ids:
            bad.append("N4 the action %s opens %s, which resolves to no page" % (a["id"], m.group(1)))
    health = srcs["VpnPages.kt"]
    if not re.search(r'VpnTags\.RUN', health) or not re.search(r'VpnTags\.CLEAR', health) or '"vpn_probes"' not in health:
        bad.append("N4 the Probes section of Health lost its Run, its Clear or its include")
    if opsmaps["vpn"]["probes"] != before["vpn_probes"]:
        bad.append("N4 the probe suite changed")
    names = {s["name"]: s for s in services_public}
    mv = before["moves_2178"]  # the declarations moved on (#2178): renamed or retired rows, new field values; nothing else may change
    for r in before["public_rows"]:
        n = names.get(r["name"])
        if r["name"] in mv["renamed"] or r["name"] in mv["retired"]:
            if n is not None:
                bad.append("N4 the public service %s is declared moved/retired but is still in data/services_public.json" % r["name"])
            if r["name"] in mv["renamed"] and mv["renamed"][r["name"]] not in names:
                bad.append("N4 the public service %s was renamed to %s, which is not in data/services_public.json" % (r["name"], mv["renamed"][r["name"]]))
            continue
        want = dict(r, **mv["fields"].get(r["name"], {}))
        if n is None or n["auth"] != want["auth"] or n["public_url"] != want["public_url"] or n["vm"] != want["vm"] or n["private_dns"] != want["private_dns"] or n["category"] != want["category"]:
            bad.append("N4 the public service %s changed or is gone from data/services_public.json" % r["name"])
    eps = {e["id"]: e for e in endpoints}
    for e in before["c3_endpoints"]:
        n = eps.get(e["id"])
        if n is None or any(n.get(k) != e.get(k) for k in ("public_url", "mesh_url", "kind", "policy", "health", "auth", "source")):
            bad.append("N4 the c3 endpoint %s changed or is gone" % e["id"])
    page = srcs["RoutingPages.kt"] + srcs.get("RoutingReport.kt", "")  # the page and the report build the rows through RoutingReport (the one place)
    for token, why in (('NetViewerScreen("net_dns"', "the DNS & Caddy graph and table"), ("OpsMapBody(", "the DNS & Caddy table"), ("NetGraphHost(", "the DNS & Caddy graph")):
        if token not in page:
            bad.append("N4 Routing no longer carries %s" % why)
    if "net_dns" not in opsmaps["viewers"]["fit_all_pages"] and "net_dns" not in opsmaps["viewers"]["pages"]:
        bad.append("N4 the net_dns viewer declaration is gone")
    for needle, why in (("RoutingModel.publicRows", "Public"), ("RoutingModel.privateRows", "Private")):
        if needle not in page:
            bad.append("N4 the %s page does not build its rows from the declarations" % why)
    return bad


def all_problems(bj, decl, fw, before, srcs, sp, ep, om, before2218=None):
    return reorg_problems(bj, before2218 or load("test/fixtures/network-2218-before.json")) + nav_problems(bj) + source_problems({k: v for k, v in srcs.items() if k in ("RoutingPages.kt", "RoutingKit.kt", "RoutingTopo.kt")}) + alias_problems(bj, before) + parity_problems(bj, decl, fw, before, srcs, sp, ep, om)


def main():
    bj = load("build.json")
    decl = load("data/vpn_framework_decl.json")
    fw = load("data/vpn_framework.json")
    before = load("test/fixtures/network-2167-before.json")
    om = load("data/ops_maps.json")
    sp = load("data/services_public.json")
    ep = load("data/api_providers.json")["fleet_endpoints"]["services"]
    srcs = {f: text(os.path.join(KT, f)) for f in ("RoutingPages.kt", "RoutingKit.kt", "RoutingTopo.kt", "RoutingReport.kt", "VpnPages.kt", "TabFragments.kt")}
    bad = all_problems(bj, decl, fw, before, srcs, sp, ep, om)
    if bad:
        print("\n".join("  " + b for b in bad))
        return 1
    # N5 mutations
    def net(b):
        return next(s for s in b["ui"]["sections"] if s["id"] == "network")
    muts = []
    b = copy.deepcopy(bj); n_ = net(b); n_["pages"] = [p for p in n_["pages"] if p["id"] != "vpn_keys"]; n_["groups"][1]["pages"].remove("vpn_keys"); muts.append(("the Keys page dropped", (b, decl, fw, srcs, sp, ep)))
    b = copy.deepcopy(bj); next(p for p in net(b)["pages"] if p["id"] == "net")["pages"] = [q for q in next(p for p in net(b)["pages"] if p["id"] == "net")["pages"] if q["id"] != "vpn_tiers"]; muts.append(("VPN Tiers dropped from Topo", (b, decl, fw, srcs, sp, ep)))
    b = copy.deepcopy(bj); next(p for p in net(b)["pages"] if p["id"] == "rt_caddy")["label"] = "Proxy"; muts.append(("a page renamed without the owner's word", (b, decl, fw, srcs, sp, ep)))
    b = copy.deepcopy(bj); net(b)["groups"][1]["pages"].remove("vpn_keys"); muts.append(("Keys dropped from the VPN row", (b, decl, fw, srcs, sp, ep)))
    b = copy.deepcopy(bj); net(b)["groups"].reverse(); muts.append(("rows swapped", (b, decl, fw, srcs, sp, ep)))
    b = copy.deepcopy(bj); net(b)["nav_mode"] = "horizontal_one_row"; muts.append(("one row", (b, decl, fw, srcs, sp, ep)))
    b = copy.deepcopy(bj)
    next(p for p in net(b)["pages"] if p["id"] == "rt_dns")["pages"] = [{"id": "x", "label": "X", "icon": "ic_wg"}]; muts.append(("a custom sub row under DNS", (b, decl, fw, srcs, sp, ep)))
    b = copy.deepcopy(bj); b["ui"]["aliases"]["pages"]["net_public_auth"] = "network/rt_dns"; muts.append(("an alias pointed elsewhere", (b, decl, fw, srcs, sp, ep)))
    b = copy.deepcopy(bj); del b["ui"]["aliases"]["pages"]["net_c3"]; muts.append(("an alias removed", (b, decl, fw, srcs, sp, ep)))
    b = copy.deepcopy(bj); net(b)["pages"].append({"id": "net_c3", "label": "C3", "icon": "ic_wg"}); muts.append(("the C3 page back", (b, decl, fw, srcs, sp, ep)))
    d = copy.deepcopy(decl); d["pages"]["vpn_health"]["include"] = []; muts.append(("Probes not included in Health", (bj, d, fw, srcs, sp, ep)))
    d = copy.deepcopy(decl); d["actions"] = [a for a in d["actions"] if a["id"] != "clear"]; muts.append(("the Clear action dropped", (bj, d, fw, srcs, sp, ep)))
    s2 = dict(srcs); s2["RoutingPages.kt"] = srcs["RoutingPages.kt"] + "\nfun x() { NavBarTopSecondRow(pages = listOf(), selectedId = \"\", onSelect = {}) }\n"; muts.append(("a custom strip in a Routing page", (bj, decl, fw, s2, sp, ep)))
    s2 = dict(srcs); s2["VpnPages.kt"] = srcs["VpnPages.kt"].replace("VpnTags.CLEAR", "VpnTags.CLR"); muts.append(("Clear tag dropped from Probes", (bj, decl, fw, s2, sp, ep)))
    s2 = dict(srcs); s2["RoutingPages.kt"] = srcs["RoutingPages.kt"].replace('NetViewerScreen("net_dns"', 'NetViewerScreen("net_x"'); muts.append(("the DNS & Caddy map no longer carried", (bj, decl, fw, s2, sp, ep)))
    sp2 = [x for x in sp if x["name"] != sp[0]["name"]]; muts.append(("a public service dropped", (bj, decl, fw, srcs, sp2, ep)))
    ep2 = [x for x in ep if x["id"] != ep[0]["id"]]; muts.append(("a c3 endpoint dropped", (bj, decl, fw, srcs, sp, ep2)))
    for name, (b_, d_, f_, s_, sp_, ep_) in muts:
        if not all_problems(b_, d_, f_, before, s_, sp_, ep_, om):
            print("  N5 mutation not caught: %s" % name)
            return 1
    print("  nav shape, no custom rows, aliases, parity; %d mutations caught" % len(muts))
    return 0


if __name__ == "__main__":
    sys.exit(main())
