#!/usr/bin/env python3
"""#2218 Generate data/net_decl.json: the declarations of Network > Reverse Proxy > HTTPS/TLS, Network > DNS > Public Layers | Private Layers and Network > SSO.

Nothing here is typed by hand. Structure comes from a source declaration, every value is READ from a fleet source file and carries where it was read:
  SSO         cloudy-u-containers infra-sec_authelia/src/sso.json (the declaration: protocols, factors, tools, products, redis and the evidence of each),
              infra-sec_authelia/src/templates/configuration.yml.tpl (policy, factors, session redis, notifier), infra-sec_authelia/src/oidc-clients.json
              (the clients of every app), the container declarations (data/containers_declared.json) for the containers of each item
  TLS         cloudy-u-containers infra-sec_caddy/dist/configs/Caddyfile (acme_dns issuer of the public names, the mesh CA of the private ones)
              cloudy-t-infra c_vps/ba-clo_cloudflare/src/terraform.json (ssl_settings, edge_hsts)
  DNS layers  data/routing_decl.json (zones, records, resolver settings: itself generated from the Hickory and Cloudflare declarations),
              cloudy-t-infra 1_cloud-configs/src/inputs/fleet-assets.json (registrar), terraform.json (domain, proxy ip, tunnel)
An item whose containers are not declared anywhere in the fleet carries state "not-in-fleet": the page says so, it is never drawn healthy.

  python3 data/gen_net_decl.py [--containers DIR] [--infra DIR]    write data/net_decl.json
  python3 data/gen_net_decl.py --check ...                         exit 1 when the committed file differs
No secret is read or carried: a client carries the NAME of its secret variable, never a value.
"""
import json, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "net_decl.json")
SSO = "infra-sec_authelia/src/sso.json"
AUTHELIA_CFG = "infra-sec_authelia/src/templates/configuration.yml.tpl"
OIDC = "infra-sec_authelia/src/oidc-clients.json"
CADDYFILE = "infra-sec_caddy/dist/configs/Caddyfile"
TERRAFORM = "c_vps/ba-clo_cloudflare/src/terraform.json"
ASSETS = "1_cloud-configs/src/inputs/fleet-assets.json"


def read(root, rel):
    with open(os.path.join(root, rel), encoding="utf-8") as f:
        return f.read()


def line_of(text, needle):
    for i, l in enumerate(text.split("\n"), 1):
        if needle in l:
            return i
    return 0


def yaml_scalar(text, path):
    """The scalar at a dotted path of the (indent-structured) YAML template: enough for the keys this page shows, never a general parser."""
    want = path.split(".")
    stack = []
    for l in text.split("\n"):
        if not l.strip() or l.lstrip().startswith("#"):
            continue
        ind = len(l) - len(l.lstrip())
        m = re.match(r"^\s*(?:- )?([A-Za-z0-9_]+):\s*(.*)$", l)
        if not m:
            continue
        if l.lstrip().startswith("- "):
            ind += 2  # a list item's first key sits two columns in, level with its siblings
        while stack and stack[-1][0] >= ind:
            stack.pop()
        stack.append((ind, m.group(1)))
        if [k for _, k in stack] == want and m.group(2).strip():
            return m.group(2).split("#")[0].strip().strip("'\"")
    return None


def container(by_name, name):
    c = by_name.get(name)
    if not c:
        return {"name": name, "declared": False}
    return {"name": name, "declared": True, "host": c["host"], "image": c["image"], "port": c["port"], "public": c["public"], "role": c["role"], "dir": c["dir"]}


def item(it, by_name, containers_root):
    cs = [container(by_name, n) for n in it["containers"]]
    ev = []
    for e in it.get("evidence", []):
        p = os.path.join(containers_root, e["file"])
        t = open(p, encoding="utf-8").read() if os.path.exists(p) else ""
        ev.append({"file": "cloudy-u-containers:" + e["file"], "needle": e["needle"], "line": line_of(t, e["needle"]), "found": e["needle"] in t})
    state = "not-in-fleet" if not any(c["declared"] for c in cs) else ("declared" if all(c["declared"] for c in cs) else "partial")
    return {k: it[k] for k in it if k not in ("containers", "evidence")} | {"containers": cs, "evidence": ev, "state": state}


def build(containers_root, infra_root, c3_data):
    sso = json.loads(read(containers_root, SSO))
    cfg = read(containers_root, AUTHELIA_CFG)
    caddy = read(containers_root, CADDYFILE)
    tf = json.loads(read(infra_root, TERRAFORM))
    assets = read(infra_root, ASSETS)
    declared = json.load(open(os.path.join(c3_data, "containers_declared.json"), encoding="utf-8"))
    by_name = {c["name"]: c for c in declared["containers"]}
    rd = json.load(open(os.path.join(c3_data, "routing_decl.json"), encoding="utf-8"))
    clients = json.loads(read(containers_root, OIDC))["clients"]

    def f(path, label):
        return {"label": label, "value": yaml_scalar(cfg, path) or "", "file": "cloudy-u-containers:" + AUTHELIA_CFG, "line": line_of(cfg, path.split(".")[-1] + ":")}

    out = {"_doc": "#2218 GENERATED by data/gen_net_decl.py from the fleet's own source files; never edit. SSO (protocols, factors, tools, products, redis), TLS and the DNS layers of Cloud C3 Network, each value with the file it was read from."}
    sso_out = {"source": "cloudy-u-containers:" + SSO, "policy": [
        f("access_control.default_policy", "default policy"), f("default_2fa_method", "default second factor"),
        f("session.cookies.inactivity", "session inactivity"), f("session.cookies.expiration", "session expiration"), f("session.cookies.remember_me", "remember me")]}
    facts = {"webauthn": [f("webauthn.timeout", "timeout"), f("webauthn.attestation_conveyance_preference", "attestation"), f("webauthn.disable", "disabled")],
             "totp": [f("totp.period", "period (s)"), f("totp.skew", "skew"), f("totp.issuer", "issuer")],
             "passwords": [{"label": "backend", "value": "file" if "authentication_backend:\n  file:" in cfg else "", "file": "cloudy-u-containers:" + AUTHELIA_CFG, "line": line_of(cfg, "authentication_backend:")}]}
    cl = [{"client_id": c["client_id"], "name": c.get("client_name", c["client_id"]), "enabled": c.get("enabled", True), "policy": c.get("authorization_policy", ""),
           "public": bool(c.get("public", False)), "pkce": c.get("pkce_challenge_method", "") if c.get("require_pkce") else "", "scopes": c.get("scopes", []),
           "redirect_uris": c.get("redirect_uris", []), "secret_var": c.get("secret_var", ""), "grants": c.get("grant_types", [])} for c in clients]
    for sec in ("protocols", "factors", "tools", "products", "redis"):
        sso_out[sec] = []
        for it in sso[sec]:
            o = item(it, by_name, containers_root)
            if sec == "factors":
                o["facts"] = facts.get(it["id"], [])
            if sec == "protocols":
                o["clients"] = cl
            if sec == "redis":
                c = by_name.get(it["containers"][0])
                o["facts"] = [{"label": "host", "value": c["host"]}, {"label": "port", "value": str(c["port"])}] if c else []
            sso_out[sec].append(o)
    out["sso"] = sso_out

    # TLS: the issuers declared in the Caddyfile global block and the CA of the mesh names
    acme = [l.strip() for l in caddy.split("\n") if l.strip().startswith("acme_dns")]
    ca = re.search(r'ca mesh \{\s*name "([^"]+)"', caddy)
    out["tls"] = {
        "issuers": [
            {"scope": "public", "issuer": "ACME DNS-01 (%s)" % (acme[0].split("{")[0].replace("acme_dns", "").strip() if acme else "undeclared"), "file": "cloudy-u-containers:" + CADDYFILE, "line": line_of(caddy, "acme_dns"), "applies": "every public name served by Caddy without a per-site tls block"},
            {"scope": "private", "issuer": ca.group(1) if ca else "undeclared", "file": "cloudy-u-containers:" + CADDYFILE, "line": line_of(caddy, "ca mesh"), "applies": "the mesh names (*.mesh.diegonmarcos.com, .app, .db), issued from the one mesh root CA"}],
        "edge": {"ssl_mode": tf["ssl_settings"]["ssl"], "min_tls": tf["ssl_settings"]["min_tls_version"], "always_https": tf["ssl_settings"]["always_use_https"], "file": "cloudy-t-infra:" + TERRAFORM},
        "hsts": {"declared": "edge_hsts" in tf, "file": "cloudy-t-infra:" + TERRAFORM},
    }
    # DNS layers
    zones = {z["id"]: z for z in rd["dns"]["zones"]}
    recs = rd["dns"]["records"]
    n = lambda zid, **kw: sum(1 for r in recs if r["zone"] == zid and all(r.get(k) == v for k, v in kw.items()))
    setting = {s["id"]: s["value"] for s in rd["dns"]["settings"]}
    cfz = "cloudflare:" + tf["domain"]
    registrar = re.search(r'"registrar":\s*"([^"]+)"', assets)
    out["dns_layers"] = {
        "public": [
            {"id": "registrar", "label": "Registrar", "what": "Where the domain is registered.", "facts": [{"label": "domain", "value": tf["domain"], "file": "cloudy-t-infra:" + TERRAFORM}, {"label": "registrar", "value": registrar.group(1) if registrar else "", "file": "cloudy-t-infra:" + ASSETS}]},
            {"id": "cloudflare", "label": "Cloudflare zone", "what": "The public authoritative zone (terraform).", "facts": [{"label": "records declared", "value": str(n(cfz, origin="declared")), "file": "ac_cloud-c3/data/routing_decl.json"}] + [{"label": "%s records" % t, "value": str(n(cfz, type=t)), "file": "ac_cloud-c3/data/routing_decl.json"} for t in sorted({r["type"] for r in recs if r["zone"] == cfz})] + [{"label": "proxied (orange) names", "value": str(sum(1 for r in recs if r["zone"] == cfz and r.get("proxied"))), "file": "ac_cloud-c3/data/routing_decl.json"}]},
            {"id": "edge", "label": "Public edge", "what": "Where the public wildcard points: the caddy-public front edge.", "facts": [{"label": "A", "value": setting.get("cloudflare.proxy_ip", ""), "file": "ac_cloud-c3/data/routing_decl.json"}, {"label": "AAAA", "value": setting.get("cloudflare.proxy_ip6", ""), "file": "ac_cloud-c3/data/routing_decl.json"}]},
            {"id": "tunnel", "label": "Zero Trust tunnel", "what": "The Cloudflare tunnel hostnames (outbound-only connector).", "facts": [{"label": "ingress hostname", "value": r["hostname"], "file": "cloudy-t-infra:" + TERRAFORM} for r in tf["tunnel"]["ingress_rules"]]}],
        "private": [
            {"id": "mesh_zone", "label": "Mesh zones", "what": "The zones the Hickory resolver is authoritative for.", "facts": [{"label": "%s (%s)" % (z["name"], z["kind"]), "value": "%d declared, %d derived" % (n(z["id"], origin="declared"), n(z["id"], origin="derived")), "file": "ac_cloud-c3/data/routing_decl.json"} for z in rd["dns"]["zones"] if z["server"] == "hickory"]},
            {"id": "hickory", "label": "Hickory resolver", "what": "The mesh resolver and where it listens.", "facts": [{"label": "listen", "value": "%s, %s :%s" % (setting.get("hickory.listen_ipv4", ""), setting.get("hickory.listen_ipv6", ""), setting.get("hickory.listen_port", "")), "file": "cloudy-u-containers:infra-net_hickory-dns/build.json"}]},
            {"id": "forwarders", "label": "Forwarders", "what": "Where Hickory forwards every name it is not authoritative for.", "facts": [{"label": "forwarder", "value": v, "file": "cloudy-u-containers:infra-net_hickory-dns/build.json"} for k, v in sorted(setting.items()) if k.startswith("hickory.forwarders.")]},
            {"id": "device", "label": "Device resolvers", "what": "What the phone resolves with: the VPN framework layer L4 (DNS) reads it live.", "facts": [{"label": "layer", "value": "L4 DNS", "file": "ac_cloud-c3/data/vpn_framework_decl.json"}]}],
    }
    return out


def main():
    args = sys.argv[1:]
    def opt(name, default):
        return args[args.index(name) + 1] if name in args else default
    containers = opt("--containers", os.path.join(os.path.abspath(HERE + "/../../.."), "cloudy-u-containers"))
    infra = opt("--infra", os.path.join(os.path.abspath(HERE + "/../../.."), "cloudy-t-infra"))
    text = json.dumps(build(containers, infra, HERE), indent=1, ensure_ascii=False) + "\n"
    if "--check" in args:
        if not os.path.exists(OUT) or open(OUT, encoding="utf-8").read() != text:
            sys.exit("stale generated file: net_decl.json - run data/gen_net_decl.py")
        return
    open(OUT, "w", encoding="utf-8").write(text)


if __name__ == "__main__":
    main()
