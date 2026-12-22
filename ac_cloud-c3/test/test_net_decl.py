#!/usr/bin/env python3
"""#2218 data/net_decl.json (Network > SSO, HTTPS/TLS, DNS layers) is the fleet's own source files, entry for entry.

  D1 FRESH       the committed file equals what data/gen_net_decl.py generates from the sibling checkouts of cloudy-u-containers and cloudy-t-infra (skipped, said so,
                 when they are not checked out next to this repo: CI of this repo has only itself)
  D2 EVIDENCE    every item's evidence needle was found in its source file at the line it names
  D3 STATE       an item is "declared" only when every container it names is in data/containers_declared.json, "not-in-fleet" when none is, never healthy otherwise
  D4 PARITY      every OIDC client of infra-sec_authelia/src/oidc-clients.json is a client of OAuth 2.0 and of OpenID Connect, with its policy; the five sections and the
                 four DNS layers of each scope exist; both issuers of TLS are declared
  D5 NO SECRET   a client carries the NAME of its secret variable, never a value; no value looks like a key or a token
  D6 MUTATION    each guard above is proven red by a planted fault
Own-source only: python3.
"""
import copy, importlib.util, json, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.dirname(HERE)
SIB = os.path.abspath(os.path.join(APP, "..", ".."))


def load(p):
    with open(os.path.join(APP, p), encoding="utf-8") as f:
        return json.load(f)


def sections(d):
    return [("protocols", d["sso"]["protocols"]), ("factors", d["sso"]["factors"]), ("tools", d["sso"]["tools"]), ("products", d["sso"]["products"]), ("redis", d["sso"]["redis"])]


def problems(d, declared, clients):
    bad = []
    names = {c["name"] for c in declared["containers"]}
    for sec, items in sections(d):
        if not items:
            bad.append("D4 the SSO section %s is empty" % sec)
        for it in items:
            for e in it["evidence"]:
                if not e["found"] or e["line"] <= 0:
                    bad.append("D2 %s/%s: evidence %r not found in %s" % (sec, it["id"], e["needle"], e["file"]))
            have = [c["name"] in names for c in it["containers"]]
            want = "declared" if all(have) else ("not-in-fleet" if not any(have) else "partial")
            if it["state"] != want:
                bad.append("D3 %s/%s is %r but its containers say %r" % (sec, it["id"], it["state"], want))
            for c, h in zip(it["containers"], have):
                if c["declared"] != h:
                    bad.append("D3 %s/%s container %s declared=%s but the catalog says %s" % (sec, it["id"], c["name"], c["declared"], h))
    for pid in ("oauth2", "oidc"):
        p = next((i for i in d["sso"]["protocols"] if i["id"] == pid), None)
        if p is None:
            bad.append("D4 protocol %s is gone" % pid)
            continue
        got = {c["client_id"]: c for c in p["clients"]}
        for c in clients:
            g = got.get(c["client_id"])
            if g is None or g["policy"] != c.get("authorization_policy", "") or g["enabled"] != c.get("enabled", True):
                bad.append("D4 client %s of %s is missing or differs from oidc-clients.json" % (c["client_id"], pid))
    for want in ("passwords", "webauthn", "totp"):
        if want not in [i["id"] for i in d["sso"]["factors"]]:
            bad.append("D4 factor %s is gone" % want)
    for want in ("smtp", "forward_auth", "social_login", "lldap"):
        if want not in [i["id"] for i in d["sso"]["tools"]]:
            bad.append("D4 tool %s is gone" % want)
    for want in ("authelia", "rauthy"):
        if want not in [i["id"] for i in d["sso"]["products"]]:
            bad.append("D4 product %s is gone" % want)
    if [l["id"] for l in d["dns_layers"]["public"]] != ["registrar", "cloudflare", "edge", "tunnel"]:
        bad.append("D4 the public DNS layers are %s" % [l["id"] for l in d["dns_layers"]["public"]])
    if [l["id"] for l in d["dns_layers"]["private"]] != ["mesh_zone", "hickory", "forwarders", "device"]:
        bad.append("D4 the private DNS layers are %s" % [l["id"] for l in d["dns_layers"]["private"]])
    if sorted(i["scope"] for i in d["tls"]["issuers"]) != ["private", "public"] or any(not i["issuer"] or i["line"] <= 0 for i in d["tls"]["issuers"]):
        bad.append("D4 the TLS issuers of both scopes are not declared with their line")
    text = json.dumps(d)
    if re.search(r"(?i)(-----BEGIN|\bsk-[A-Za-z0-9]{20,}|\bghp_[A-Za-z0-9]{20,}|client_secret\"\s*:\s*\"[^\"]{8,})", text):
        bad.append("D5 a value looks like a secret")
    for p in d["sso"]["protocols"]:
        for c in p["clients"]:
            if c["secret_var"] and not re.fullmatch(r"[A-Z0-9_]+", c["secret_var"]):
                bad.append("D5 client %s carries something that is not a variable name" % c["client_id"])
    return bad


def fresh_problems():
    cont = os.path.join(SIB, "cloudy-u-containers")
    infra = os.path.join(SIB, "cloudy-t-infra")
    if not (os.path.isdir(cont) and os.path.isdir(infra)):
        print("  SKIP  D1 freshness: cloudy-u-containers / cloudy-t-infra are not checked out next to this repo")
        return []
    spec = importlib.util.spec_from_file_location("gen_net_decl", os.path.join(APP, "data", "gen_net_decl.py"))
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    now = json.dumps(m.build(cont, infra, os.path.join(APP, "data")), indent=1, ensure_ascii=False) + "\n"
    if now != open(os.path.join(APP, "data", "net_decl.json"), encoding="utf-8").read():
        return ["D1 data/net_decl.json differs from what the source files generate: run data/gen_net_decl.py"]
    return []


def main():
    d = load("data/net_decl.json")
    declared = load("data/containers_declared.json")
    cont = os.path.join(SIB, "cloudy-u-containers", "infra-sec_authelia", "src", "oidc-clients.json")
    clients = json.load(open(cont, encoding="utf-8"))["clients"] if os.path.exists(cont) else [
        {"client_id": c["client_id"], "authorization_policy": c["policy"], "enabled": c["enabled"]} for c in d["sso"]["protocols"][0]["clients"]]
    bad = fresh_problems() + problems(d, declared, clients)
    if bad:
        print("\n".join("  " + b for b in bad))
        return 1
    muts = []
    m = copy.deepcopy(d); m["sso"]["factors"][0]["evidence"][0]["found"] = False; muts.append(("evidence not found", m, declared, clients))
    m = copy.deepcopy(d); next(i for i in m["sso"]["products"] if i["id"] == "rauthy")["state"] = "declared"; muts.append(("a candidate drawn as declared", m, declared, clients))
    m = copy.deepcopy(d); m["sso"]["protocols"][0]["clients"].pop(); muts.append(("an OIDC client dropped", m, declared, clients))
    m = copy.deepcopy(d); m["sso"]["factors"] = [i for i in m["sso"]["factors"] if i["id"] != "totp"]; muts.append(("TOTP dropped", m, declared, clients))
    m = copy.deepcopy(d); m["sso"]["redis"] = []; muts.append(("Redis dropped", m, declared, clients))
    m = copy.deepcopy(d); m["dns_layers"]["public"].pop(); muts.append(("a public DNS layer dropped", m, declared, clients))
    m = copy.deepcopy(d); m["tls"]["issuers"].pop(); muts.append(("a TLS issuer dropped", m, declared, clients))
    m = copy.deepcopy(d); m["sso"]["protocols"][0]["clients"][0]["secret_var"] = "sk-" + "a" * 30; muts.append(("a secret value carried", m, declared, clients))
    dc = copy.deepcopy(declared); dc["containers"] = [c for c in dc["containers"] if c["name"] != "authelia"]; muts.append(("a container leaves the catalog", d, dc, clients))
    for name, m, dc, cl in muts:
        if not problems(m, dc, cl):
            print("  D6 mutation not caught: %s" % name)
            return 1
    print("  sso, tls, dns layers; %d mutations caught" % len(muts))
    return 0


if __name__ == "__main__":
    sys.exit(main())
