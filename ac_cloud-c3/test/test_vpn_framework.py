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
P7 FIELD PARITY of the mesh report binding (rule 16): everything the console held at the revision before its rows were bound to
   the tunnel app's net/mesh/report (test/fixtures/vpn-2015-afc3872b.json, recorded from afc3872bf9 with `git show`) is still
   here: every literal and declared name of the four console files, every row (an evaluator may only go from `none` to a bound
   one), source, state, layer, tier, strip, verdict input and rung, cause, action, effect, key field and action, page block and
   layer, owner, mesh, peer, profile, and every test by name.
P8 THE BINDING: the fields the declaration reads are exactly the fields the tunnel app's route writes (its Kotlin source, read
   only), every own / list key it reads is one that source writes, every bound row names a declared field, no report field name
   is spelled in the Kotlin that renders it, a not-given field can never be mapped to green, the four fixtures have the shape
   the route writes, and the automatic query skips the path MTU.
P9 THE HUB FINGERPRINTS (#2015 follow-up 1): the hub's wg read (GET /security/wireguard, cloudy-u-containers f1208e49) carries
   public_key_fp per peer and interface_keys per VM; the declaration holds 'matches hub' of this phone's key against the hub peer of
   its own address (with hub_peer) and each declared node key against the hub's peer entry and its own interface key (with
   hub_nodes), the hub_fingerprints source is provisioned, the parser reads both fields and keeps only the short form, a mismatch is
   red, and the relay key (another form of another key) is still said not compared, with the reason.
Each property is mutated once to prove it can go red.
"""
import copy, json, os, re, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.dont_write_bytecode = True
sys.path.insert(0, HERE)
from c3src import at, walk as c3walk  # noqa: E402  #2216 sources live in src/main or src/commonMain
APP = os.path.dirname(HERE)
ROOT = os.path.dirname(APP)
PAGES = os.path.join(APP, "app/src/main/java/com/diegonmarcos/cloudc3/pages")


def load(p):
    with open(os.path.join(APP, p), encoding="utf-8") as f:
        return json.load(f)


def text(p):
    with open(at(p), encoding="utf-8") as f:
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
    if tiers != ["T0", "T1", "T2", "T3", "T4"] or layers != ["L0", "L1", "L2", "L3", "L4", "L5", "L6", "POSTURE"]:
        bad.append("tiers or layers are not the framework's")
    if [s["id"] for s in d["states"]] != ["PASS", "FAIL", "WARN", "NA", "BLOCKED", "PROBE_ERROR", "UNTESTED", "NOT_PROVISIONED", "STANDBY"]:
        bad.append("the nine row states are not declared in order")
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
        if a["backing"].startswith("page:") and a["backing"][5:].split("/")[1] not in page_ids(bj) and bj["ui"]["aliases"]["pages"].get(a["backing"][5:].split("/")[1], "").split("/")[-1] not in page_ids(bj):
            bad.append(f"action {a['id']}: {a['backing']} is not a declared page")
    net = next(s for s in bj["ui"]["sections"] if s["id"] == "network")
    # #2047 Topo (the former Ops > Network, a group of its own pages) opens VPN; the framework pages are the VPN pillars
    # #2167 the pillar pages are flat pages of the VPN row; Probes is a section INCLUDED in Health (it keeps its own binding)
    vpn = [p["id"] for p in flat_pages(net["pages"]) if p["id"].startswith("vpn_") and not p.get("pages")] + [i for q in pages.values() for i in q.get("include", [])]
    if sorted(pages) != sorted(vpn):
        bad.append(f"pages {sorted(pages)} are not the Network > VPN pages {sorted(vpn)}")
    blocks = {"strip", "selector", "tier_cards", "matrix", "rows", "verdict", "causes", "diff", "actions", "peers", "keys", "legacy", "tier_rows", "status", "summary", "magic_dns"}
    for k, p in pages.items():
        # #2468 Status, Summary and Magic DNS are new pages: they never had a legacy view
        if "legacy" not in p["blocks"] and not p.get("tier") and k not in ("vpn_status", "vpn_summary", "vpn_magicdns"):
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


def flat_pages(ps):
    """#2218 every page of a section, nested ones included (Home > Topo > VPN Tiers, Home > Health > VPN)."""
    for p in ps:
        yield p
        yield from flat_pages(p.get("pages", []))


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
    ids = [p["id"] for p in flat_pages(net["pages"])]
    al = bj["ui"]["aliases"]["pages"]
    # #2167 Network is two rows (VPN, Routing): the flat page list holds the pillar pages; a former page (the VPN group, Probes, Public Auth/Open, C3, DNS & Caddy)
    # is declared OR an alias that resolves to a declared page
    def kept(pid):
        return pid in ids or al.get(pid, "").split("/")[-1] in ids
    for p in before["nav"]["network_pages"]:
        if not kept(p):
            bad.append(f"nav: Network page {p} removed and not aliased")
    vpn = {p["id"]: p for p in flat_pages(net["pages"])}
    renamed = {"vpn_tiers": "VPN Tiers", "vpn_health": "VPN"}  # #2218 the page keeps its id and moves under Home (Topo, Health): only the label says where
    for p in before["nav"]["pages"]:
        if not kept(p["id"]):
            bad.append(f"nav: VPN page {p['id']} removed and not aliased")
        elif p["id"] in vpn and any(vpn[p["id"]].get(k) != renamed.get(p["id"], p[k]) if k == "label" else vpn[p["id"]].get(k) != p[k] for k in ("label", "icon")):
            bad.append(f"nav: VPN page {p['id']} changed")
    # the declared pillar pages keep their relative order (Probes folded into Health, #2167)
    # (Health moved to the front of the row by the owner's order, #2167: the others keep their order)
    kept_ids = [p["id"] for p in before["nav"]["pages"] if p["id"] in vpn and p["id"] != "vpn_health"]
    if [i for i in vpn if i in kept_ids] != kept_ids:
        bad.append("nav: the VPN pages changed order")
    for k, v in before["ops_maps_vpn"].items():
        if ops["vpn"].get(k) != v:
            bad.append(f"ops_maps.vpn.{k} removed or changed")
    tabs = ops["nav_views"]["net_wgmesh"]["tabs"]
    for t in before["ops_maps_nav_views_vpn_tabs"]:
        if t not in tabs:
            bad.append(f"ops_maps nav_views tier section {t['id']} removed")
    return bad


def parity2(before, cur_files, d, cur_tests):
    """Everything of the fixture revision is still in the current sources and declaration."""
    bad = []
    for f, was in before["files"].items():
        now = cur_files[f]
        nowc = code(now)
        for lit in was["literals"]:
            if '"' + lit + '"' not in now and lit not in now:
                bad.append(f"{f}: literal removed: {lit!r}")
        for name in was["declarations"]:
            if not re.search(r"(?<![\w.])" + re.escape(name) + (r"" if name.endswith("(") else r"\b"), nowc):
                bad.append(f"{f}: declaration removed: {name}")
    b = before["declaration"]
    obj = lambda x: {k: v for k, v in x.items() if isinstance(v, dict)}
    if d["version"] < b["version"]:
        bad.append("the declaration version went back")
    if d["tunnel_app"]["package"] != b["tunnel_app"]["package"]:
        bad.append("the tunnel app changed")
    for k, v in b["tunnel_app"]["routes"].items():
        if d["tunnel_app"]["routes"].get(k) != v:
            bad.append(f"tunnel app route {k} removed or changed")
    for k in b["tunnel_app"]["keys"]:
        if k not in d["tunnel_app"]:
            bad.append(f"tunnel_app.{k} removed")
    for k, keys in b["sources"].items():
        if k not in obj(d["sources"]) or any(x not in d["sources"][k] for x in keys):
            bad.append(f"source {k} removed or lost a key")
    for k in ("states", "tier_states", "layers", "tiers", "fallback_order", "effects"):
        if d[k][: len(b[k])] != b[k]:
            bad.append(f"{k} changed")
    for k, v in b["posture"].items():
        if d["posture"].get(k) != v:
            bad.append(f"posture.{k} removed or changed")
    rows = {r["id"]: r for r in d["rows"]}
    order = [r["id"] for r in d["rows"]]
    was_order = [r["id"] for r in b["rows"]]
    if [i for i in order if i in was_order] != was_order:
        bad.append("the rows of the previous version changed order or one was removed")
    for r in b["rows"]:
        now = rows.get(r["id"])
        if now is None:
            bad.append(f"row {r['id']} removed")
            continue
        for k, v in r.items():
            if k in ("eval", "source"):
                continue
            if now.get(k) != v:
                bad.append(f"row {r['id']}: {k} removed or changed")
        if now["eval"] != r["eval"] and r["eval"] != "none":
            bad.append(f"row {r['id']}: evaluator changed from {r['eval']}")
        if now["eval"] == "none" and r["eval"] != "none":
            bad.append(f"row {r['id']}: lost its evaluator")
        if now["source"] != r["source"]:
            bad.append(f"row {r['id']}: source changed")
    strips = d["matrix"]["strips"]
    if strips[: len(b["strips"])] != b["strips"]:
        bad.append("a matrix strip was removed or changed")
    v = d["verdict"]
    for k in ("inputs", "ladder"):
        if v[k] != b["verdict"][k]:
            bad.append(f"verdict.{k} changed: the meaning of the existing verdict cases must not move")
    for k in ("untested", "unverified", "up"):
        if v[k] != b["verdict"][k]:
            bad.append(f"verdict.{k} changed")
    for kind in ("causes", "actions"):
        now = {x["id"]: x for x in d[kind]}
        for x in b[kind]:
            n = now.get(x["id"])
            # #2218 an action may be offered on more pages (the tier pages): the page list only grows
            if n is not None and kind == "actions" and all(q in n.get("pages", []) for q in x.get("pages", [])):
                n = dict(n, pages=x.get("pages", []))
            if n != x:
                bad.append(f"{kind[:-1]} {x['id']} removed or changed")
    keys = {k["id"]: k for k in d["keys"]}
    for k in b["keys"]:
        now = keys.get(k["id"])
        if now is None:
            bad.append(f"key {k['id']} removed")
            continue
        for name in ("label", "kind", "source", "unread", "match_source"):
            if now.get(name) != k.get(name):
                bad.append(f"key {k['id']}: {name} changed")
        if k.get("row") and now.get("row") != k["row"]:
            bad.append(f"key {k['id']}: bound row changed")
        for name in ("fields", "actions"):
            if any(x not in now.get(name, []) for x in k.get(name, [])):
                bad.append(f"key {k['id']}: lost one of its {name}")
        if not now.get("what", "").startswith(k["what"].rstrip(".")):
            bad.append(f"key {k['id']}: its description was cut")
    pages = obj(d["pages"])
    for k, p in b["pages"].items():
        now = pages.get(k)
        if now is None or any(x not in now["blocks"] for x in p["blocks"]) or any(x not in now["layers"] for x in p["layers"]) or (p.get("secure") and not now.get("secure")):
            bad.append(f"page {k} removed, or lost a block, a layer or its screenshot block")
    for k, o in b["owners"].items():
        if d["owners"].get(k) != o:
            bad.append(f"owner {k} removed or changed")
    for k in b["fleet_keys"]:
        if k not in d["fleet"]:
            bad.append(f"fleet.{k} removed")
    meshes = {m["id"]: m for m in d["fleet"]["meshes"]}
    for m in b["fleet_meshes"]:
        now = meshes.get(m["id"])
        # #2166 gcp-proxy is a STANDBY member since the hub move: named in `standby`, never drawn as a peer
        if now is None or any(k not in now for k in m["keys"]) or any(p not in [x["name"] for x in now["peers"]] + [x["name"] for x in now.get("standby", [])] + [x["name"] for x in now.get("retired", [])] for p in m["peers"]):
            bad.append(f"mesh {m['id']} removed, or lost a key or a peer")
    for pid in b["fleet_profiles"]:
        if pid not in [p["id"] for p in d["fleet"]["profiles"]]:
            bad.append(f"profile {pid} removed")
    for f, names in before["tests"].items():
        for n in names:
            if "`" + n + "`" not in cur_tests[f]:
                bad.append(f"{f}: test removed: {n}")
    return bad


GENERIC = ["state", "known", "value", "source", "detail", "row", "label"]


def route_source(text):
    """What the tunnel app's route writes, from its Kotlin (read only): the field names in order and every key it puts."""
    m = re.search(r"val FIELDS = listOf\(([^)]*)\)", text, re.S)
    fields = re.findall(r'"([a-z_0-9]+)"', m.group(1)) if m else []
    keys = set(re.findall(r'"([a-z_0-9]+)" to ', text)) | set(re.findall(r'\.put\("([a-z_0-9]+)"', text))
    return fields, keys


def binding(d, kotlin, route_text, posture_text, fixtures, held):
    bad = []
    rep = d["tunnel_app"].get("mesh_report") or {}
    fields, keys = route_source(route_text)
    keys |= route_source(posture_text)[1]
    m = re.search(r'const val ROUTE = "([^"]+)"', route_text)
    if not m or d["tunnel_app"]["routes"].get("mesh_report") != m.group(1):
        bad.append("routes.mesh_report is not the route the tunnel app serves")
    m = re.search(r'const val SCHEMA = "([^"]+)"', route_text)
    if not m or rep.get("schema") != m.group(1):
        bad.append("mesh_report.schema is not the schema the tunnel app writes")
    declared = {k: v for k, v in rep.get("fields", {}).items() if isinstance(v, dict)}
    if list(declared) != fields:
        bad.append(f"the declared report fields {list(declared)} are not the route's {fields}")
    for name, f in declared.items():
        for k in f.get("own", []) + list(f.get("lists", {})) + [x for l in f.get("lists", {}).values() for x in l]:
            if k not in keys:
                bad.append(f"report field {name}: reads the key {k}, which the route does not write")
    for k in ("tier_field", "meshes_field"):
        if rep.get(k) not in declared:
            bad.append(f"mesh_report.{k} is not a declared field")
    for x in rep.get("facts", []):
        if x["field"] not in declared:
            bad.append(f"fact {x['label']}: unknown field")
    states = [s["id"] for s in d["states"]]
    words = rep.get("state_words", {})
    for w in re.findall(r'State\.[A-Z_]+ -> (?:if \(dep\.isBlank\(\)\) )?"([A-Z/\-]+)"', route_text + posture_text):
        if w not in words:
            bad.append(f"the route's state word {w} is not mapped")
    if any(v not in states for v in words.values()) or sorted(words) != ["BLOCKED", "FAIL", "N/A", "PASS", "PROBE-ERROR", "WARN"]:
        bad.append("state_words does not map the six words of the report onto declared states")
    if words.get("PASS") != "PASS" or [w for w, s in words.items() if s == "PASS"] != ["PASS"]:
        bad.append("only the report's PASS may read PASS")
    if rep.get("not_given") not in ("PROBE_ERROR", "UNTESTED"):
        bad.append("a not-given field must read PROBE_ERROR or UNTESTED")
    if rep.get("query", {}).get("auto", {}).get("path_mtu") != "0" or "path_mtu" in rep.get("query", {}).get("run", {"path_mtu": 1}):
        bad.append("the automatic query must skip the path MTU and the Run query must not")
    if 404 not in rep.get("op_unknown_status", []) or "does not expose net/mesh/report (update the SuperApp)" not in rep.get("op_unknown", ""):
        bad.append("an older tunnel app is not told apart, or the sentence is not the agreed one")
    if d["tunnel_app"].get("min_interval_s", 0) < 60 or rep.get("auto_min_interval_s", 0) < 60:
        bad.append("the tunnel app may be asked automatically more than once per 60 s")
    if not 1 <= rep.get("run_debounce_s", 0) <= 10:
        bad.append("the debounce of a Run is not declared, or is long enough to refuse a Run")
    model0 = kotlin["VpnFramework.kt"]
    if "d.report.autoMinIntervalMs" not in model0 or "d.report.runDebounceMs" not in model0 or re.search(r"since\s*<\s*\d", model0):
        bad.append("the limits of the report calls are not the declaration's in the reader")
    if "else -> ReportAsk(true, true, 0L, ReportDo.CALL)" not in model0:
        bad.append("an explicit Run does not always call with the path MTU")
    bound = [r for r in d["rows"] if r["eval"] == "report_field"]
    used = set()
    for r in bound:
        f = declared.get(r.get("field"))
        if f is None:
            bad.append(f"row {r['id']}: bound to an undeclared report field")
            continue
        used.add(r["field"])
        if r["source"] != "tunnel_report":
            bad.append(f"row {r['id']}: a report row with another source")
        if r.get("list") and (r["list"] not in f.get("lists", {}) or r.get("key") not in f["lists"][r["list"]] or r["mesh"] != "each"):
            bad.append(f"row {r['id']}: its list or key is not declared for the field, or the row is not per mesh")
    if used != set(declared):
        bad.append(f"report fields with no row: {sorted(set(declared) - used)}")
    for r in d["rows"]:
        if r["source"] == "tunnel_report" and r["eval"] != "report_field":
            bad.append(f"row {r['id']}: still waits for a mesh report route")
    rowids = {r["id"]: r for r in d["rows"]}
    for k in d["keys"]:
        f = declared.get(rowids.get(k.get("row"), {}).get("field"))
        for label, key in k.get("report", {}).items():
            if label not in k["fields"] or f is None or (key != "value" and key not in f.get("own", [])):
                bad.append(f"key {k['id']}: field {label} reads {key}, which its bound report field does not declare")
        for label, c in k.get("compare", {}).items():
            if label not in k["fields"] or c.get("with") not in ("decl_nodes", "none", "hub_peer", "hub_nodes") or ((c["with"] in ("hub_peer", "hub_nodes")) and not (c.get("how") and d["sources"].get(c.get("source"), {}).get("provisioned"))) or (c["with"] == "decl_nodes" and "phone is not a node" not in c.get("why", "")) or (c["with"] == "none" and not (c.get("why") or d["sources"].get(c.get("source"), {}).get("missing"))):
                bad.append(f"key {k['id']}: comparison {label} is not declared whole")
        if k.get("fingerprint") and (f is None or k["fingerprint"] not in f.get("own", [])):
            bad.append(f"key {k['id']}: its fingerprint key is not declared")
    names = set(declared) | {k for f in declared.values() for k in f.get("own", []) + list(f.get("lists", {})) + [x for l in f.get("lists", {}).values() for x in l]}
    # the common keys are the generic reader's; a literal the file already held before the binding names another declaration's key
    names -= set(GENERIC)
    for name, t in kotlin.items():
        lits = set(re.findall(r'"((?:\\.|[^"\\\n])*)"', code(t))) - set(held.get(name, []))
        for w in sorted(names):
            if w in lits:
                bad.append(f"{name} spells the report key {w}")
    model = kotlin["VpnFramework.kt"]
    if "!known -> notGiven to" not in model or "it != St.PASS && it != St.NA" not in model:
        bad.append("a not-given field is not held out of green in the reader")
    for name, fx in fixtures.items():
        body = fx.get("body")
        if name in ("full", "not-given"):
            if fx["status"] != 200 or body.get("schema") != rep.get("schema") or list(body["fields"]) != fields:
                bad.append(f"fixture {name}: not the shape the route writes")
                continue
            for fname, f in body["fields"].items():
                if list(f)[:5] != GENERIC[:5] or list(f)[-2:] != GENERIC[-2:]:
                    bad.append(f"fixture {name}.{fname}: the common keys are not the route's")
                if any(k not in keys for k in f):
                    bad.append(f"fixture {name}.{fname}: a key the route does not write")
                if f["known"] != (f["state"] != "PROBE-ERROR") or (not f["known"] and f["value"] is not None):
                    bad.append(f"fixture {name}.{fname}: known / state / value disagree with the route's rule")
                if f["state"].split("(")[0] not in words:
                    bad.append(f"fixture {name}.{fname}: unknown state word")
            if (body["fields"]["mtu"]["path"] is not None) != fx["path_mtu"]:
                bad.append(f"fixture {name}: path MTU presence and the query disagree")
            if secrets(d, json.dumps(body)):
                bad.append(f"fixture {name}: carries key material")
        elif name == "op-unknown":
            if fx["status"] not in rep.get("op_unknown_status", []) or fx["expect"] != rep.get("op_unknown"):
                bad.append("fixture op-unknown: not the declared status or sentence")
        elif name == "absent":
            if fx["installed"] or fx["body"] is not None or fx["expect_contains"] not in kotlin["VpnDevice.kt"]:
                bad.append("fixture absent: not what the device reader says")
    if not any(not f["known"] for f in fixtures["not-given"]["body"]["fields"].values()):
        bad.append("fixture not-given has no not-given field")
    return bad


def hub_fingerprints(d, netlive, model):
    """P9: the hub-side key fingerprints are bound, parsed and compared; nothing of the read is guessed."""
    bad = []
    keys = {k["id"]: k for k in d["keys"]}
    src = d["sources"].get("hub_fingerprints", {})
    if not src.get("provisioned") or "/security/wireguard" not in src.get("read", ""):
        bad.append("source hub_fingerprints is not the provisioned hub wg read")
    dev = keys["wg_device"].get("compare", {}).get("matches hub", {})
    if dev.get("with") != "hub_peer" or dev.get("source") != "hub_fingerprints":
        bad.append("wg_device 'matches hub' is not held against the hub peer of this phone's address")
    peers = keys["wg_peers"]
    cmp = peers.get("compare", {}).get("matches declaration", {})
    if cmp.get("with") != "hub_nodes" or cmp.get("source") != "hub_fingerprints":
        bad.append("wg_peers 'matches declaration' is not held against the hub's readings")
    if any(f not in peers["fields"] for f in ("fingerprint", "matches declaration", "held by the hub", "held by the node")):
        bad.append("wg_peers lost a field or does not show both hub-side readings")
    relay = keys["relay_key"]["compare"].get("matches hub fingerprint", {})
    if relay.get("with") != "none" or "another form" not in relay.get("why", ""):
        bad.append("the relay key is compared with WireGuard key fingerprints, or its reason is not said")
    for lit in ('p.s("public_key_fp")', 'o["interface_keys"]', 'k.s("public_key_fp")', 'p.s("interface")', "shortFpOnly("):
        if lit not in netlive:
            bad.append(f"NetLive.kt does not read {lit}")
    if 'SHORT_FP.matches(' not in netlive:
        bad.append("NetLive.kt keeps a fingerprint that is not in the short form")
    for lit in ('const val HUB_PEER = "hub_peer"', 'const val HUB_NODES = "hub_nodes"', 'cmp.with == HUB_PEER -> phoneOnHub(', 'if (mismatch != null) St.FAIL else state',
                'h.held.all { it.second == fp } -> St.PASS; else -> St.FAIL', 'h.held.isEmpty() -> unread'):
        if lit not in model:
            bad.append(f"VpnFramework.kt lost: {lit}")
    return bad


def main():
    fails = []
    kotlin = {f: text(os.path.join(PAGES, f)) for f in ("VpnFramework.kt", "VpnConsole.kt", "VpnDevice.kt", "VpnModel.kt", "VpnPages.kt", "VpnProbes.kt")}
    d, bj, ops = load("data/vpn_framework.json"), load("build.json"), load("data/ops_maps.json")
    before = load("test/fixtures/vpn-2015-before.json")
    manifest = text(os.path.join(ROOT, "ab_cloud-libs-shared/libs/devtools/src/main/AndroidManifest.xml"))
    generated = text(os.path.join(APP, "data/vpn_framework.json"))
    new = {k: kotlin[k] for k in ("VpnFramework.kt", "VpnConsole.kt", "VpnDevice.kt")}
    before2 = load("test/fixtures/vpn-2015-afc3872b.json")
    tests = {f: text(os.path.join(APP, "app/src/test/java/com/diegonmarcos/cloudc3", f)) for f in before2["tests"]}
    route = text(os.path.join(ROOT, "aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp/network/mesh/MeshReportRoute.kt"))
    posture = text(os.path.join(ROOT, "aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp/network/mesh/MeshPosture.kt")) + \
        text(os.path.join(ROOT, "aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp/network/mesh/MeshProbeV2.kt"))
    fixtures = {n: load(f"test/fixtures/mesh-report-2015-{n}.json") for n in ("full", "not-given", "op-unknown", "absent")}
    allk = {f: kotlin[f] for f in before2["files"]}
    held = {f: v["literals"] for f, v in before2["files"].items()}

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
    prop("P7 field parity of the mesh report binding with the revision before it: literals, names, rows, sources, verdict, causes, actions, keys, pages, tests (%s)" % before2["revision"][:9],
         parity2(before2, {f: kotlin[f] for f in before2["files"]}, d, tests))
    prop("P8 the mesh report binding: the route's fields and keys, bound rows, state words, not-given never green, fixtures, throttle", binding(d, allk, route, posture, fixtures, held))
    netlive = text(os.path.join(PAGES, "NetLive.kt"))
    prop("P9 the hub key fingerprints: hub peer and interface keys parsed in short form, phone and node keys compared, mismatch red, relay key not compared", hub_fingerprints(d, netlive, kotlin["VpnFramework.kt"]))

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
    b2 = copy.deepcopy(bj); n = next(s for s in b2["ui"]["sections"] if s["id"] == "network"); n["pages"] = [p for p in n["pages"] if p["id"] != "vpn_keys"]
    mutant("a removed VPN page", parity(before, {f: kotlin[f] for f in before["files"]}, b2, ops))
    b3 = copy.deepcopy(bj); n = next(s for s in b3["ui"]["sections"] if s["id"] == "network"); ix = {p["id"]: i for i, p in enumerate(n["pages"])}; n["pages"][ix["vpn_peers"]], n["pages"][ix["vpn_keys"]] = n["pages"][ix["vpn_keys"]], n["pages"][ix["vpn_peers"]]
    mutant("#2047 two VPN pillar pages swapped", parity(before, {f: kotlin[f] for f in before["files"]}, b3, ops))
    o2 = copy.deepcopy(ops); o2["vpn"]["probes"].remove("doh"); mutant("a removed probe", parity(before, {f: kotlin[f] for f in before["files"]}, bj, o2))

    # the binding and its parity
    def p2(dd=None, files=None, tt=None):
        return parity2(before2, files or {f: kotlin[f] for f in before2["files"]}, dd or d, tt or tests)
    m = copy.deepcopy(d); m["rows"] = [r for r in m["rows"] if r["id"] != "posture.always_on"]; mutant("a row of the previous version removed", p2(m))
    m = copy.deepcopy(d); next(r for r in m["rows"] if r["id"] == "l4.dns.active_set")["eval"] = "report_field"; mutant("an evaluated row rebound to another evaluator", p2(m))
    m = copy.deepcopy(d); next(r for r in m["rows"] if r["id"] == "posture.lockdown")["label"] = "Lockdown"; mutant("a row label cut", p2(m))
    m = copy.deepcopy(d); m["verdict"]["inputs"][-1]["rows"].append("posture.always_on"); mutant("an existing verdict input changed", p2(m))
    m = copy.deepcopy(d); next(k for k in m["keys"] if k["id"] == "relay_key")["fields"].remove("loaded at"); mutant("a key field removed", p2(m))
    m = copy.deepcopy(d); m["actions"] = [a for a in m["actions"] if a["id"] != "clear_relay_key"]; mutant("an action removed", p2(m))
    m = copy.deepcopy(d); m["pages"]["vpn_health"]["blocks"].remove("diff"); mutant("a page block removed", p2(m))
    m = copy.deepcopy(d); del m["tunnel_app"]["routes"]["dns"]; mutant("the DNS route of the tunnel app removed", p2(m))
    cut = {f: kotlin[f] for f in before2["files"]}; cut["VpnFramework.kt"] = cut["VpnFramework.kt"].replace("fun parseTunnelDns(", "fun parseDns(")
    mutant("a console function removed", p2(files=cut))
    cut = {f: kotlin[f] for f in before2["files"]}; cut["VpnConsole.kt"] = cut["VpnConsole.kt"].replace("Since last OK: no run without a red row recorded yet", "No baseline")
    mutant("a console literal removed", p2(files=cut))
    t2 = dict(tests); t2["VpnFrameworkTest.kt"] = t2["VpnFrameworkTest.kt"].replace("`addresses are matched without any lookup`", "`addresses`")
    mutant("a test removed", p2(tt=t2))

    def b2(dd=None, kk=None, fx=None):
        return binding(dd or d, kk or allk, route, posture, fx or fixtures, held)
    m = copy.deepcopy(d); m["tunnel_app"]["mesh_report"]["fields"].pop("mtu"); mutant("a report field the console does not read", b2(m))
    m = copy.deepcopy(d); m["tunnel_app"]["mesh_report"]["fields"]["relay_key"]["own"].append("key"); mutant("a key the route does not write (the key itself)", b2(m))
    m = copy.deepcopy(d); m["tunnel_app"]["mesh_report"]["state_words"]["PROBE-ERROR"] = "PASS"; mutant("PROBE-ERROR mapped to green", b2(m))
    m = copy.deepcopy(d); m["tunnel_app"]["mesh_report"]["not_given"] = "PASS"; mutant("a not-given field declared green", b2(m))
    m = copy.deepcopy(d); m["tunnel_app"]["mesh_report"]["query"]["auto"] = {}; mutant("the automatic refresh sizes the path MTU", b2(m))
    m = copy.deepcopy(d); m["tunnel_app"]["min_interval_s"] = 5; mutant("the tunnel app asked every 5 s", b2(m))
    m = copy.deepcopy(d); m["tunnel_app"]["mesh_report"]["auto_min_interval_s"] = 5; mutant("the report refreshed automatically every 5 s", b2(m))
    m = copy.deepcopy(d); m["tunnel_app"]["mesh_report"]["run_debounce_s"] = 60; mutant("a Run refused for a minute", b2(m))
    m = copy.deepcopy(d); next(k for k in m["keys"] if k["id"] == "wg_device")["compare"]["matches declaration"].pop("why"); mutant("an unmatched phone key read as a mismatch", b2(m))
    k2 = dict(allk); k2["VpnFramework.kt"] = k2["VpnFramework.kt"].replace("since < d.report.runDebounceMs", "since < 5000"); mutant("the debounce typed into Kotlin", b2(kk=k2))
    k2 = dict(allk); k2["VpnFramework.kt"] = k2["VpnFramework.kt"].replace("else -> ReportAsk(true, true, 0L, ReportDo.CALL)", "else -> ReportAsk(false, true, 0L, ReportDo.WAIT)"); mutant("a Run that does not call", b2(kk=k2))
    m = copy.deepcopy(d); next(r for r in m["rows"] if r["id"] == "posture.vpn_slot")["field"] = "slot"; mutant("a row bound to an undeclared field", b2(m))
    m = copy.deepcopy(d); next(r for r in m["rows"] if r["id"] == "posture.always_on").update(eval="none"); mutant("a row left waiting for the route", b2(m))
    m = copy.deepcopy(d); m["tunnel_app"]["mesh_report"]["op_unknown"] = "error"; mutant("an older tunnel app not named", b2(m))
    k2 = dict(allk); k2["VpnFramework.kt"] += '\nval x = "battery_exempt"\n'; mutant("a report field name spelled in Kotlin", b2(kk=k2))
    k2 = dict(allk); k2["VpnFramework.kt"] = k2["VpnFramework.kt"].replace("!known -> notGiven to", "!known && false -> notGiven to"); mutant("the not-given guard removed from the reader", b2(kk=k2))
    f2 = copy.deepcopy(fixtures); f2["full"]["body"]["fields"]["relay_key"]["key"] = "x"; mutant("a fixture with a key the route does not write", b2(fx=f2))
    f2 = copy.deepcopy(fixtures); f2["not-given"]["body"]["fields"]["always_on"]["state"] = "PASS"; mutant("a fixture whose not-given field says PASS", b2(fx=f2))

    # the hub fingerprints (P9)
    def h9(dd=None, nl=None, km=None):
        return hub_fingerprints(dd or d, nl or netlive, km or kotlin["VpnFramework.kt"])
    m = copy.deepcopy(d); next(k for k in m["keys"] if k["id"] == "wg_device")["compare"]["matches hub"]["with"] = "none"; mutant("the phone key not held against the hub again", h9(m))
    m = copy.deepcopy(d); next(k for k in m["keys"] if k["id"] == "wg_peers")["fields"].remove("held by the node"); mutant("a node's own interface key not shown", h9(m))
    m = copy.deepcopy(d); m["sources"]["hub_fingerprints"]["provisioned"] = False; mutant("the hub fingerprint source declared absent", h9(m))
    m = copy.deepcopy(d); next(k for k in m["keys"] if k["id"] == "relay_key")["compare"]["matches hub fingerprint"]["with"] = "hub_peer"; mutant("the relay key compared with WireGuard keys", h9(m))
    mutant("the interface keys not parsed", h9(nl=netlive.replace('o["interface_keys"]', 'o["iface_keys"]')))
    mutant("a full key kept as a fingerprint", h9(nl=netlive.replace("SHORT_FP.matches(", "SHORT_FP.containsMatchIn(")))
    mutant("a hub mismatch not red", h9(km=kotlin["VpnFramework.kt"].replace("if (mismatch != null) St.FAIL else state", "state")))
    mutant("a node mismatch read green", h9(km=kotlin["VpnFramework.kt"].replace("h.held.all { it.second == fp } -> St.PASS; else -> St.FAIL", "else -> St.PASS")))
    m = copy.deepcopy(d); next(k for k in m["keys"] if k["id"] == "wg_device")["compare"]["matches hub"].pop("how"); mutant("a hub comparison declared without how it is held", b2(m))

    if fails:
        print(f"test_vpn_framework: {len(fails)} FAILED")
        return 1
    print("test_vpn_framework: 9 properties asserted, 54 mutations each proved able to go red")
    return 0


if __name__ == "__main__":
    sys.exit(main())
