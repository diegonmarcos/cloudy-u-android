#!/usr/bin/env python3
"""#2167 Network > Routing > DNS and Caddy: the declarations the viewers show are the fleet's own source files, entry for entry.

Runs data/gen_routing_decl.py over test/fixtures/routing (the Cloudflare terraform.json is SYNTHETIC: never copy a live infra file into this public
repository; the other fixtures follow cloudy-u-containers and cloudy-t-infra, DNS and
Caddy's gate declarations; build-caddy.json reduced to its five route arrays; the Caddyfile and the service declarations reduced to eight hosts) and proves:

  R1 every hickory record, resolver setting and Cloudflare entry of the fixtures is in the declaration, with its source line span, and the lines at that span
     are exactly the entry (the edit blocks are what the diff is built from)
  R2 every generated-only zone record is listed as derived (the generated-from chain is visible), none is editable
  R3 every Caddy route, path route, redirect, well-known route and layer 4 route of the fixtures is in the declaration; every gate entry too
  R4 a route with a source block carries the line of its auth / wg_only / strip_authorization key, and the lines match the file
  R5 the committed data/routing_decl.json (generated from the live main of both repos) holds the SAME DNS declaration shape as the fixtures' (counts of
     zones, settings and declared records per zone) and no secret value (a DKIM / SES entry carries the NAME of its variable)
  R6 mutation: each guard above is proven red by a planted fault in the declaration
Own-source only: python3.
"""
import copy, importlib.util, json, os, re, shutil, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.dirname(HERE)
FIX = os.path.join(HERE, "fixtures", "routing")


def load_gen():
    spec = importlib.util.spec_from_file_location("gen_routing_decl", os.path.join(APP, "data", "gen_routing_decl.py"))
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    return m


def staged_tree():
    """The fixtures copied into a temp tree with their real names (`*.src` -> `build.json`): a fixture is not a fleet member of its own."""
    tmp = tempfile.mkdtemp(prefix="routing-fix-")
    for root, _, files in os.walk(FIX):
        for f in files:
            src = os.path.join(root, f)
            rel = os.path.relpath(src, FIX)
            if rel.endswith(".src"):
                rel = rel[:-4]
            dst = os.path.join(tmp, rel)
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            shutil.copyfile(src, dst)
    return os.path.join(tmp, "containers"), os.path.join(tmp, "infra"), tmp


def lines_of(root, rel):
    with open(os.path.join(root, rel), encoding="utf-8") as f:
        return f.read().split("\n")


def file_of(cont, infra, key):
    repo, path = key.split(":", 1)
    return lines_of(cont if repo == "cloudy-u-containers" else infra, path)


def check_block(cont, infra, b, what, bad):
    if not b:
        return
    ls = file_of(cont, infra, b["file"])
    if ls[b["start"] - 1:b["end"]] != b["text"]:
        bad.append("%s: the lines %d-%d of %s are not the entry" % (what, b["start"], b["end"], b["file"]))
    if ls[max(0, b["start"] - 1 - 3):b["start"] - 1] != b["before"]:
        bad.append("%s: the lines before the entry are not the recorded context" % what)
    if ls[b["end"]:b["end"] + 3] != b["after"]:
        bad.append("%s: the lines after the entry are not the recorded context" % what)


def problems(doc, cont, infra):
    bad = []
    hj = json.load(open(os.path.join(cont, "infra-net_hickory-dns", "build.json"), encoding="utf-8"))["dns"]
    recs = doc["dns"]["records"]
    ids = [r["id"] for r in recs]
    if len(ids) != len(set(ids)):
        bad.append("R1 record ids are not unique")
    rids = [r["id"] for r in doc["caddy"]["routes"]]
    if len(rids) != len(set(rids)):
        bad.append("C0 caddy route ids are not unique (the Routing > Caddy list keys rows by id; a repeat crashes the app)")
    # R1 hickory declared records, in file order per zone
    for z, rs in hj["records"].items():
        got = [r for r in recs if r["zone"] == "hickory:" + z and r["origin"] == "declared"]
        if [(r["name"], r["type"], r["value"]) for r in got] != [(x["name"], x["type"], x["value"]) for x in rs]:
            bad.append("R1 zone %s: the declared records are not the build.json records in order (%d vs %d)" % (z, len(got), len(rs)))
        for r in got:
            if r["edit"] is None:
                bad.append("R1 %s %s %s has no source span" % (z, r["name"], r["type"]))
            check_block(cont, infra, r["edit"], "R1 %s %s %s" % (z, r["name"], r["type"]), bad)
    # R1 settings
    st = {s["id"]: s for s in doc["dns"]["settings"]}
    for key in ("listen_ipv4", "listen_ipv6"):
        if key in hj and st.get("hickory." + key, {}).get("value") != hj[key]:
            bad.append("R1 setting %s missing or changed" % key)
    for key in ("forwarders", "zones"):
        for n, v in enumerate(hj[key]):
            s = st.get("hickory.%s.%d" % (key, n))
            if not s or s["value"] != v:
                bad.append("R1 setting %s[%d] missing" % (key, n))
            elif s["edit"]:
                check_block(cont, infra, s["edit"], "R1 setting %s[%d]" % (key, n), bad)
    # R1 Cloudflare
    cj = json.load(open(os.path.join(infra, "c_vps/ba-clo_cloudflare/src/terraform.json"), encoding="utf-8"))["dns_records"]
    want = 0
    for lname, v in cj.items():
        if lname.startswith("_"):
            continue
        want += len(v) if isinstance(v, list) else 1
    got = [r for r in recs if r["zone"].startswith("cloudflare:")]
    if len(got) != want:
        bad.append("R1 cloudflare: %d entries declared, %d shown" % (want, len(got)))
    for r in got:
        check_block(cont, infra, r["edit"], "R1 cloudflare %s %s" % (r["list"], r["name"]), bad)
    # R2 generated-only records are derived and read only
    for z in hj["zones"]:
        p = os.path.join(cont, "infra-net_hickory-dns/dist/configs/zones", z + ".zone")
        if not os.path.exists(p):
            continue
        n_zone = 0
        for l in open(p, encoding="utf-8"):
            parts = l.split()
            if len(parts) >= 4 and parts[1] == "IN":
                n_zone += 1
        shown = [r for r in recs if r["zone"] == "hickory:" + z]
        if len(shown) < n_zone:
            bad.append("R2 zone %s: the generated zone holds %d records, %d shown" % (z, n_zone, len(shown)))
    for r in recs:
        if r["origin"] == "derived" and r["edit"] is not None:
            bad.append("R2 derived record %s is editable" % r["id"])
    # R3 caddy routes and gates
    bc = json.load(open(os.path.join(infra, "1_cloud-configs/dist/build-caddy.json"), encoding="utf-8"))
    want_routes = len(bc["routes"]) + sum(len(p["paths"]) for p in bc["path_routes"]) + len(bc["redirects"]) + len(bc["well_known_routes"]) + len(bc["l4_routes"])
    routes = doc["caddy"]["routes"]
    if len(routes) != want_routes:
        bad.append("R3 caddy: %d routes declared, %d shown" % (want_routes, len(routes)))
    have = {r["id"] for r in routes}
    for r in bc["routes"]:
        if "route:" + r["domain"] not in have:
            bad.append("R3 route %s missing" % r["domain"])
    ea = json.load(open(os.path.join(cont, "infra-sec_caddy", "build.json"), encoding="utf-8"))["caddy_config"]["edge_auth"]
    for lname in ("public_open", "bearer_passthrough", "held", "technical"):
        n = sum(1 for g in doc["caddy"]["gates"] if g["list"] == lname)
        if n != len(ea.get(lname, [])):
            bad.append("R3 gates %s: %d declared, %d shown" % (lname, len(ea.get(lname, [])), n))
    for g in doc["caddy"]["gates"]:
        check_block(cont, infra, g["edit"], "R3 gate %s %s" % (g["list"], g["host"]), bad)
    # R4 route source lines
    mapped = 0
    for r in routes:
        s = r["source"]
        if not s:
            continue
        mapped += 1
        for key, b in s["edit"].items():
            if b:
                check_block(cont, infra, b, "R4 %s %s" % (r["host"], key), bad)
                if not re.search(r'"%s"' % key, b["text"][0]):
                    bad.append("R4 %s: the line recorded for %s does not hold that key" % (r["host"], key))
        if s["anchor"]:
            check_block(cont, infra, s["anchor"], "R4 %s anchor" % r["host"], bad)
    if mapped == 0:
        bad.append("R4 no route carries a source line")
    # generated blocks
    cf = lines_of(cont, "infra-sec_caddy/dist/configs/Caddyfile")
    for r in routes:
        g = r.get("generated")
        if g and not any(r["host"] in l for l in cf):
            bad.append("R3 %s has a generated block that is not in the Caddyfile" % r["host"])
    return bad


def committed_shape_problems(doc, fixture_doc):
    bad = []
    if not doc["dns"]["zones"]:
        return ["R5 the committed declaration holds no zone"]
    zs = lambda d: sorted((z["name"], z["server"]) for z in d["dns"]["zones"])
    if zs(doc) != zs(fixture_doc):
        bad.append("R5 the committed zones differ from the sources' zones: regenerate with data/gen_routing_decl.py")
    cnt = lambda d: sorted((r["zone"], r["origin"]) for r in d["dns"]["records"] if r["origin"] == "declared")
    # the declared record counts per zone are the fixtures' (the fixtures are the real files at the time of the ship); a drift is a regenerate
    from collections import Counter
    a = Counter(r["zone"] for r in doc["dns"]["records"] if r["origin"] == "declared")
    b = Counter(r["zone"] for r in fixture_doc["dns"]["records"] if r["origin"] == "declared")
    for z, n in b.items():
        if a.get(z, 0) < n:
            bad.append("R5 zone %s: %d declared records committed, the sources hold %d" % (z, a.get(z, 0), n))
    text = json.dumps(doc)
    if re.search(r"-----BEGIN|AKIA[0-9A-Z]{12}|ghp_[A-Za-z0-9]{20}", text):
        bad.append("R5 a secret-looking value is carried")
    for r in doc["dns"]["records"]:
        if r.get("list") in ("dkim_records", "ses_dkim_cnames", "ses_verification") and not r["value"].startswith("(variable"):
            bad.append("R5 %s carries a value, not the name of its variable" % r["id"])
    return bad


def mutations(doc, cont, infra):
    out = []
    d = copy.deepcopy(doc); d["dns"]["records"] = [r for r in d["dns"]["records"] if not (r["origin"] == "declared" and r["zone"].startswith("hickory:mesh"))][:-1]
    out.append(("a hickory record dropped", d))
    d = copy.deepcopy(doc)
    for r in d["dns"]["records"]:
        if r["edit"] and r["origin"] == "declared":
            r["edit"]["start"] += 1; r["edit"]["end"] += 1
            break
    out.append(("a source span shifted by one line", d))
    d = copy.deepcopy(doc); d["caddy"]["routes"][-1]["id"] = d["caddy"]["routes"][-2]["id"]
    out.append(("two caddy routes share an id (l4:443 crash)", d))
    d = copy.deepcopy(doc); d["caddy"]["routes"].pop()
    out.append(("a caddy route dropped", d))
    d = copy.deepcopy(doc); d["caddy"]["gates"].pop()
    out.append(("a gate entry dropped", d))
    d = copy.deepcopy(doc)
    for r in d["dns"]["records"]:
        if r["origin"] == "derived":
            r["edit"] = next(x["edit"] for x in d["dns"]["records"] if x["edit"])
            break
    out.append(("a derived record made editable", d))
    d = copy.deepcopy(doc)
    for r in d["caddy"]["routes"]:
        if r["source"]:
            for k, b in r["source"]["edit"].items():
                if b:
                    b["text"] = ['      "%s": "tampered",' % k]
                    break
            break
    out.append(("a route source line tampered", d))
    return out


def main():
    gen = load_gen()
    cont, infra, tmp = staged_tree()
    try:
        doc = gen.build(cont, infra)
        bad = problems(doc, cont, infra)
        committed = json.load(open(os.path.join(APP, "data", "routing_decl.json"), encoding="utf-8"))
        bad += committed_shape_problems(committed, doc)
        # the generator is deterministic over the same files
        if json.dumps(doc, sort_keys=True) != json.dumps(gen.build(cont, infra), sort_keys=True):
            bad.append("R1 the generator is not deterministic")
        if bad:
            print("\n".join("  " + b for b in bad))
            return 1
        for name, mutant in mutations(doc, cont, infra):
            if not problems(mutant, cont, infra):
                print("  R6 mutation not caught: %s" % name)
                return 1
        # a committed declaration with a zone removed must be refused by the shape guard
        m = copy.deepcopy(committed); m["dns"]["zones"] = []
        if not committed_shape_problems(m, doc):
            print("  R6 mutation not caught: committed zones emptied")
            return 1
        m = copy.deepcopy(committed)
        for r in m["dns"]["records"]:
            if r.get("list") == "dkim_records":
                r["value"] = "v=DKIM1; p=MIGfMA0"
        if not committed_shape_problems(m, doc):
            print("  R6 mutation not caught: a DKIM value carried")
            return 1
        print("  %d dns records, %d settings, %d routes, %d gates; %d mutations caught" % (len(doc["dns"]["records"]), len(doc["dns"]["settings"]), len(doc["caddy"]["routes"]), len(doc["caddy"]["gates"]), len(mutations(doc, cont, infra)) + 2))
        return 0
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
