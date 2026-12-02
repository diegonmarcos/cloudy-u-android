#!/usr/bin/env python3
"""#2015 The VPN framework declaration and the field parity of the VPN pages against the previous version.

P1 generated: data/vpn_framework.json is what data/gen_vpn_framework.py writes from its sources (--check).
P2 declaration: every reference resolves (tiers, layers, sources, deps, verdict rows, causes, actions, pages), the pages are exactly
   the Network > VPN pages of build.json and each keeps the legacy block, every legacy probe is the legacy of exactly one row, a row
   with no evaluator has no source and a row with an evaluator has one, the tunnel app is a package the fleet IPC library can see.
P3 declarative: no row id, tier id, layer id or mesh id is spelled in the Kotlin that renders them.
P4 status honesty: the engine can never colour a row without a reading green (no state but UNTESTED / NOT_PROVISIONED for `none`).
P5 no secret: the generated file carries no key material, and the keys page is declared secure once it shows key rows.
P6 FIELD PARITY (rule 16): every string literal, declaration, nav page, config key and probe of the previous version
   (test/fixtures/vpn-2015-before.json, recorded from the revision before #2015) is still in the current sources.
Each property is mutated once to prove it can go red.
"""
import copy, json, os, re, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.dirname(HERE)
ROOT = os.path.dirname(APP)
PAGES = os.path.join(APP, "app/src/main/java/com/diegonmarcos/cloudc3/pages")


def load(p):
    with open(os.path.join(APP, p), encoding="utf-8") as f:
        return json.load(f)


def text(p):
    with open(p, encoding="utf-8") as f:
        return f.read()


def code(t):
    t = re.sub(r"/\*.*?\*/", "", t, flags=re.S)
    return "\n".join(l for l in t.split("\n") if not l.strip().startswith("//"))


def expand(pattern, meshes):
    return [pattern.replace("{mesh}", m) for m in meshes] if "{mesh}" in pattern else [pattern]


def declaration(d, bj, ops, devtools_manifest):
    bad = []
    meshes = [m["id"] for m in d["fleet"]["meshes"]]
    tiers = [t["id"] for t in d["tiers"]]
    layers = [l["id"] for l in d["layers"]]
    sources = {k: v for k, v in d["sources"].items() if isinstance(v, dict)}
    ids = [i for r in d["rows"] for i in (expand(r["id"], meshes) if r["mesh"] == "each" else [r["id"]])]
    if len(ids) != len(set(ids)):
        bad.append("duplicate row ids")
    if sorted(meshes) != ["wg-public", "wg0"]:
        bad.append(f"the two meshes are not declared: {meshes}")
    if tiers != ["T0", "T1", "T2", "T3"] or layers != ["L0", "L1", "L2", "L3", "L4", "L5", "L6", "POSTURE"]:
        bad.append("tiers or layers are not the framework's")
    if [s["id"] for s in d["states"]] != ["PASS", "FAIL", "WARN", "NA", "BLOCKED", "PROBE_ERROR", "UNTESTED", "NOT_PROVISIONED"]:
        bad.append("the eight row states are not declared in order")
    if [s["id"] for s in d["states"] if s["ink"] == "bad"] != ["FAIL"] or [s["id"] for s in d["states"] if s["ink"] == "up"] != ["PASS"]:
        bad.append("only FAIL may be red and only PASS green")
    for r in d["rows"]:
        if r["tier"] not in tiers + ["", "ACTIVE"]:
            bad.append(f"row {r['id']}: unknown tier {r['tier']}")
        if r["layer"] not in layers:
            bad.append(f"row {r['id']}: unknown layer {r['layer']}")
        if r["source"] not in sources:
            bad.append(f"row {r['id']}: undeclared source {r['source']}")
            continue
        if ("{mesh}" in r["id"]) != (r["mesh"] == "each"):
            bad.append(f"row {r['id']}: per-mesh id and mesh scope disagree")
        prov = sources[r["source"]]["provisioned"]
        if r["eval"] == "none" and prov:
            bad.append(f"row {r['id']}: has a provisioned source and no evaluator")
        if r["eval"] != "none" and not prov:
            bad.append(f"row {r['id']}: is evaluated from a source that does not exist")
        if not prov and not sources[r["source"]].get("missing"):
            bad.append(f"source {r['source']}: not provisioned and does not say what is missing")
        for dep in r.get("deps", []):
            if any(x not in ids for x in expand(dep, meshes)):
                bad.append(f"row {r['id']}: dependency {dep} is not a row")
        if r.get("auto") and r.get("probe") != "udp":
            bad.append(f"row {r['id']}: auto is only for the probe that is a pure function of the hub read")
    for i in d["verdict"]["inputs"]:
        for p in i["rows"]:
            if any(x not in ids for x in expand(p, meshes)):
                bad.append(f"verdict input {i['id']}: {p} is not a row")
    if [r["input"] for r in d["verdict"]["ladder"]] != [i["id"] for i in d["verdict"]["inputs"]]:
        bad.append("the verdict ladder does not walk the inputs bottom-up")
    actions = {a["id"]: a for a in d["actions"]}
    effects = [e["id"] for e in d["effects"]]
    pages = {k: v for k, v in d["pages"].items() if isinstance(v, dict)}
    causes = [c["id"] for c in d["causes"]]
    for c in d["causes"]:
        if c["action"] not in actions:
            bad.append(f"cause {c['id']}: unknown action {c['action']}")
    for r in d["rows"]:
        if r.get("cause") and r["cause"] not in causes:
            bad.append(f"row {r['id']}: undeclared cause {r['cause']}")
    for a in d["actions"]:
        if a["effect"] not in effects:
            bad.append(f"action {a['id']}: unknown effect {a['effect']}")
        if any(p not in pages for p in a["pages"]):
            bad.append(f"action {a['id']}: unknown page")
        if a.get("source") and a["source"] not in sources:
            bad.append(f"action {a['id']}: undeclared source")
        if a["effect"] == "HUB" and a["backing"]:
            bad.append(f"action {a['id']}: a hub write has no endpoint yet and must not be wired")
        if a["backing"].startswith("page:") and a["backing"][5:].split("/")[1] not in page_ids(bj):
            bad.append(f"action {a['id']}: {a['backing']} is not a declared page")
    net = next(s for s in bj["ui"]["sections"] if s["id"] == "network")
    vpn = [p["id"] for p in next(p for p in net["pages"] if p["id"] == "vpn")["pages"]]
    if sorted(pages) != sorted(vpn):
        bad.append(f"pages {sorted(pages)} are not the Network > VPN pages {sorted(vpn)}")
    blocks = {"strip", "selector", "tier_cards", "matrix", "rows", "verdict", "causes", "diff", "actions", "peers", "keys", "legacy"}
    for k, p in pages.items():
        if "legacy" not in p["blocks"]:
            bad.append(f"page {k} dropped the legacy view")
        if not set(p["blocks"]) <= blocks or not set(p["layers"]) <= set(layers):
            bad.append(f"page {k} binds an unknown block or layer")
        if "keys" in p["blocks"] and not p.get("secure"):
            bad.append(f"page {k} shows key rows and does not block screenshots")
    for probe in ops["vpn"]["probes"]:
        n = [r["id"] for r in d["rows"] if r.get("legacy") == probe and r.get("probe") == probe]
        if len(n) != 1:
            bad.append(f"legacy probe {probe} is the legacy of {len(n)} rows")
    for k in d["keys"]:
        if k["source"] not in sources or k.get("unread") not in ("UNTESTED", "NOT_PROVISIONED"):
            bad.append(f"key {k['id']}: source or unread state is not declared")
        if any(a not in actions for a in k.get("actions", [])):
            bad.append(f"key {k['id']}: unknown action")
    pkg = d["tunnel_app"]["package"]
    if f'android:name="{pkg}"' not in devtools_manifest:
        bad.append(f"tunnel app {pkg} is not visible to the fleet IPC library")
    return bad


def page_ids(bj):
    out = set()
    for s in bj["ui"]["sections"]:
        for p in s.get("pages", []):
            out.add(p["id"])
            out.update(q["id"] for q in p.get("pages", []))
    return out


def declarative(d, kotlin):
    bad = []
    meshes = [m["id"] for m in d["fleet"]["meshes"]]
    words = [t["id"] for t in d["tiers"]] + [l["id"] for l in d["layers"]] + meshes + [c["id"] for c in d["causes"]] + [a["id"] for a in d["actions"]]
    for name, t in kotlin.items():
        lits = re.findall(r'"((?:\\.|[^"\\\n])*)"', code(t))
        for w in words:
            if w in lits:
                bad.append(f"{name} spells the declared id {w}")
        for r in d["rows"]:
            stem = r["id"].replace(".{mesh}", "")
            if any(stem == l or l.startswith(stem + ".") for l in lits):
                bad.append(f"{name} spells the declared row {stem}")
    return bad


def honesty(model):
    bad = []
    m = re.search(r'row\.eval == "none" -> Raw\(St\.(\w+)', model)
    if not m or m.group(1) != "UNTESTED":
        bad.append("a row with no evaluator is not UNTESTED")
    if "x.state != St.PASS) x = Raw(St.NOT_PROVISIONED" not in model:
        bad.append("a row of a tier that is not provisioned is not NOT_PROVISIONED")
    sev = re.search(r"SEVERITY = listOf\(([^)]*)\)", model)
    order = [x.strip().replace("St.", "") for x in sev.group(1).split(",")] if sev else []
    if not order or order.index("UNTESTED") > order.index("PASS") or order.index("NOT_PROVISIONED") > order.index("PASS"):
        bad.append("a matrix cell can be green over an unread row")
    if re.search(r"else\s*->\s*(Raw\()?St\.PASS", model):
        bad.append("an evaluator falls back to PASS")
    return bad


def secrets(d, generated):
    bad = [f"the generated declaration carries {w}" for w in ("private_key", "preshared", "PrivateKey", "PresharedKey", "password", "Bearer ") if w.lower() in generated.lower()]
    if re.search(r"[A-Za-z0-9+/]{43}=", generated):
        bad.append("the generated declaration carries what looks like a WireGuard key")
    return bad


def parity(before, cur_files, bj, ops):
    bad = []
    for f, was in before["files"].items():
        now = cur_files[f]
        nowc = re.sub(r"\s+", " ", code(now))
        for lit in was["literals"]:
            if '"' + lit + '"' not in now and lit not in now:
                bad.append(f"{f}: literal removed: {lit!r}")
        for decl in was["declarations"]:
            if decl not in nowc:
                bad.append(f"{f}: declaration removed: {decl}")
    net = next(s for s in bj["ui"]["sections"] if s["id"] == before["nav"]["section"])
    ids = [p["id"] for p in net["pages"]]
    for p in before["nav"]["network_pages"]:
        if p not in ids:
            bad.append(f"nav: Network page {p} removed")
    vpn = {p["id"]: p for p in next(p for p in net["pages"] if p["id"] == before["nav"]["group"])["pages"]}
    for p in before["nav"]["pages"]:
        if p["id"] not in vpn or any(vpn[p["id"]].get(k) != p[k] for k in ("label", "icon")):
            bad.append(f"nav: VPN page {p['id']} removed or changed")
    if list(vpn)[: len(before["nav"]["pages"])] != [p["id"] for p in before["nav"]["pages"]]:
        bad.append("nav: the VPN pages changed order")
    for k, v in before["ops_maps_vpn"].items():
        if ops["vpn"].get(k) != v:
            bad.append(f"ops_maps.vpn.{k} removed or changed")
    tabs = ops["nav_views"]["net_wgmesh"]["tabs"]
    for t in before["ops_maps_nav_views_vpn_tabs"]:
        if t not in tabs:
            bad.append(f"ops_maps nav_views tier section {t['id']} removed")
    return bad


def main():
    fails = []
    kotlin = {f: text(os.path.join(PAGES, f)) for f in ("VpnFramework.kt", "VpnConsole.kt", "VpnDevice.kt", "VpnModel.kt", "VpnPages.kt", "VpnProbes.kt")}
    d, bj, ops = load("data/vpn_framework.json"), load("build.json"), load("data/ops_maps.json")
    before = load("test/fixtures/vpn-2015-before.json")
    manifest = text(os.path.join(ROOT, "ab_cloud-libs-shared/libs/devtools/src/main/AndroidManifest.xml"))
    generated = text(os.path.join(APP, "data/vpn_framework.json"))
    new = {k: kotlin[k] for k in ("VpnFramework.kt", "VpnConsole.kt", "VpnDevice.kt")}

    def prop(name, bad):
        print(("  PASS  " if not bad else "  FAIL  ") + name)
        for b in bad[:12]:
            print("        " + b)
        if bad:
            fails.append(name)

    def mutant(name, bad):
        if bad:
            print(f"  PASS  mutation goes red: {name}")
        else:
            print(f"  FAIL  mutation stayed green: {name}")
            fails.append("mutation " + name)

    gen = subprocess.run([sys.executable, "-I", os.path.join(APP, "data/gen_vpn_framework.py"), "--check"], capture_output=True, text=True)
    prop("P1 data/vpn_framework.json is what its generator writes", [] if gen.returncode == 0 else [gen.stderr.strip() or "stale"])
    prop("P2 the declaration resolves: tiers, layers, states, sources, deps, verdict, causes, actions, pages, legacy probes, tunnel app", declaration(d, bj, ops, manifest))
    prop("P3 no declared row, tier, layer, mesh, cause or action id is spelled in the Kotlin that renders them", declarative(d, new))
    prop("P4 no reading is never green: UNTESTED / NOT_PROVISIONED, matrix severity, no PASS fallback", honesty(kotlin["VpnFramework.kt"]))
    prop("P5 no key material in the declaration", secrets(d, generated))
    prop("P6 field parity with the previous version: literals, declarations, nav pages, config, probes (%s)" % before["revision"][:9],
         parity(before, {f: kotlin[f] for f in before["files"]}, bj, ops))

    # ── mutations ──
    m = copy.deepcopy(d); m["rows"][0]["source"] = "nowhere"; mutant("a row with an undeclared source", declaration(m, bj, ops, manifest))
    m = copy.deepcopy(d); next(r for r in m["rows"] if r["eval"] == "none")["source"] = "hub_wg"; mutant("a row with a source and no evaluator", declaration(m, bj, ops, manifest))
    m = copy.deepcopy(d); m["pages"]["vpn_tiers"]["blocks"].remove("legacy"); mutant("a page that drops the legacy view", declaration(m, bj, ops, manifest))
    m = copy.deepcopy(d); m["rows"] = [r for r in m["rows"] if r.get("legacy") != "relay"]; mutant("a legacy probe with no row", declaration(m, bj, ops, manifest))
    m = copy.deepcopy(d); m["pages"]["vpn_keys"]["blocks"].append("keys"); m["pages"]["vpn_keys"].pop("secure", None); mutant("a keys page that allows screenshots", declaration(m, bj, ops, manifest))
    m = copy.deepcopy(d); next(s for s in m["states"] if s["id"] == "UNTESTED")["ink"] = "up"; mutant("UNTESTED drawn green", declaration(m, bj, ops, manifest))
    m = copy.deepcopy(d); next(a for a in m["actions"] if a["effect"] == "HUB")["backing"] = "intent:x"; mutant("a hub write wired with no endpoint", declaration(m, bj, ops, manifest))
    mutant("a row id spelled in Kotlin", declarative(d, {"X.kt": 'val x = "l4.dns.active_set"'}))
    mutant("a tier id spelled in Kotlin", declarative(d, {"X.kt": 'if (t == "T2") 1'}))
    mutant("no evaluator reads PASS", honesty(kotlin["VpnFramework.kt"].replace('row.eval == "none" -> Raw(St.UNTESTED', 'row.eval == "none" -> Raw(St.PASS')))
    mutant("PASS outranks UNTESTED in a cell", honesty(kotlin["VpnFramework.kt"].replace("St.WARN, St.UNTESTED, St.NOT_PROVISIONED, St.PASS", "St.WARN, St.PASS, St.UNTESTED, St.NOT_PROVISIONED")))
    mutant("a key in the declaration", secrets(d, generated + '"private_key": "x"'))
    cut = dict(kotlin); cut["VpnPages.kt"] = cut["VpnPages.kt"].replace("Peers carried by the relay", "Relay peers")
    mutant("a removed legacy literal", parity(before, {f: cut[f] for f in before["files"]}, bj, ops))
    cut = dict(kotlin); cut["VpnModel.kt"] = cut["VpnModel.kt"].replace("fun activePath(", "fun path(")
    mutant("a removed legacy function", parity(before, {f: cut[f] for f in before["files"]}, bj, ops))
    b2 = copy.deepcopy(bj); n = next(s for s in b2["ui"]["sections"] if s["id"] == "network"); v = next(p for p in n["pages"] if p["id"] == "vpn"); v["pages"] = v["pages"][:-1]
    mutant("a removed VPN page", parity(before, {f: kotlin[f] for f in before["files"]}, b2, ops))
    o2 = copy.deepcopy(ops); o2["vpn"]["probes"].remove("doh"); mutant("a removed probe", parity(before, {f: kotlin[f] for f in before["files"]}, bj, o2))

    if fails:
        print(f"test_vpn_framework: {len(fails)} FAILED")
        return 1
    print("test_vpn_framework: 6 properties asserted, 16 mutations each proved able to go red")
    return 0


if __name__ == "__main__":
    sys.exit(main())
