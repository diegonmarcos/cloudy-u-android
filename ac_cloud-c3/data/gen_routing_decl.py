#!/usr/bin/env python3
"""#2167 Generate data/routing_decl.json, the declarations Network > Routing > DNS and > Caddy show and stage edits against.

Nothing here is typed by hand: every entry is READ from the fleet's own source-of-truth files and carries where it was read
(repo, file, line span) so an edit can be staged as the exact unified diff of that file (pages/DeclEdit.kt).

DNS sources
  cloudy-u-containers infra-net_hickory-dns/build.json   dns.zones, dns.forwarders, dns.listen_*, dns.records   (mesh zone, SoT)
  cloudy-u-containers infra-net_hickory-dns/dist/configs zones/*.zone + named.toml                              (generated from the SoT)
  cloudy-t-infra      c_vps/ba-clo_cloudflare/src/terraform.json dns_records                                    (public Cloudflare zone, SoT)
Caddy sources
  cloudy-u-containers <service>/build.json proxy.primary (domain, auth, wg_only, strip_authorization)           (route SoT)
  cloudy-u-containers infra-sec_caddy/build.json caddy_config.edge_auth (public_open, bearer_passthrough)       (gate SoT)
  cloudy-t-infra      1_cloud-configs/dist/build-caddy.json                                                     (derived routes)
  cloudy-u-containers infra-sec_caddy/dist/configs/Caddyfile                                                    (generated Caddyfile)

  python3 data/gen_routing_decl.py [--containers DIR] [--infra DIR]    write data/routing_decl.json (default: shallow clones)
                                                                        and test/fixtures/routing from the same sources
  python3 data/gen_routing_decl.py --check ...                         exit 1 when the committed file differs
No secret is read or carried: a DKIM / SES entry carries the NAME of its variable, never a value.
"""
import json, os, re, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "routing_decl.json")
FIXTURES = os.path.join(HERE, "..", "test", "fixtures", "routing")
CTX = 3
REPOS = {"containers": "https://github.com/diegonmarcos/cloudy-u-containers.git",
         "infra": "https://github.com/diegonmarcos/cloudy-t-infra.git"}
REPO_NAME = {"containers": "cloudy-u-containers", "infra": "cloudy-t-infra"}

HICKORY = "infra-net_hickory-dns/build.json"
CF = "c_vps/ba-clo_cloudflare/src/terraform.json"
CADDY_BJ = "infra-sec_caddy/build.json"
CADDYFILE = "infra-sec_caddy/dist/configs/Caddyfile"
BUILD_CADDY = "1_cloud-configs/dist/build-caddy.json"
FLAKE = "infra-net_hickory-dns/src/flake.nix"


def read(root, rel):
    with open(os.path.join(root, rel), encoding="utf-8") as f:
        return f.read()


def sha(root):
    try:
        return subprocess.check_output(["git", "-C", root, "rev-parse", "HEAD"], text=True, stderr=subprocess.DEVNULL).strip()
    except Exception:
        return "unknown"


def lex_close(lines, start, open_ch="{", close_ch="}"):
    """Index of the line holding the bracket that closes the one opened on lines[start] (string-aware)."""
    depth = 0
    for i in range(start, len(lines)):
        in_s = False
        esc = False
        for ch in lines[i]:
            if in_s:
                if esc:
                    esc = False
                elif ch == "\\":
                    esc = True
                elif ch == '"':
                    in_s = False
                continue
            if ch == '"':
                in_s = True
            elif ch == open_ch:
                depth += 1
            elif ch == close_ch:
                depth -= 1
                if depth == 0:
                    return i
    raise ValueError("unbalanced at line %d" % (start + 1))


def window(lines, a, b):
    """The context lines (CTX before the first and after the last line of a span)."""
    return {"before": lines[max(0, a - CTX):a], "after": lines[b + 1:b + 1 + CTX]}


def edit_block(file_key, lines, a, b, kind):
    """An editable object block spanning lines[a..b] (0-based); kind = 'multi' | 'single'."""
    first, last = lines[a], lines[b]
    indent = len(first) - len(first.lstrip(" "))
    e = {"file": file_key, "start": a + 1, "end": b + 1, "style": kind, "indent": indent,
         "comma": last.rstrip().endswith(","), "text": lines[a:b + 1]}
    e.update(window(lines, a, b))
    return e


def edit_line(file_key, lines, i):
    """An editable single line (a scalar or list item); the whole line is replaced."""
    e = {"file": file_key, "start": i + 1, "end": i + 1, "style": "line", "indent": len(lines[i]) - len(lines[i].lstrip(" ")),
         "comma": lines[i].rstrip().endswith(","), "text": [lines[i]]}
    e.update(window(lines, i, i))
    return e


def fields_of(obj):
    return [[k, json.dumps(v, ensure_ascii=False)] for k, v in obj.items()]


# ───────────────────────── DNS ─────────────────────────

def parse_zone(text):
    """(default ttl, [ (name, ttl, type, value) ]) of a generated zone file; SOA / NS / comments are kept as records of their own type."""
    ttl = None
    out = []
    for raw in text.split("\n"):
        line = raw.strip()
        if not line or line.startswith(";"):
            continue
        m = re.match(r"^\$TTL\s+(\d+)", line)
        if m:
            ttl = int(m.group(1))
            continue
        if line.startswith("$"):
            continue
        parts = line.split()
        if len(parts) >= 4 and parts[1] == "IN":
            out.append((parts[0], ttl, parts[2], " ".join(parts[3:])))
        elif len(parts) >= 5 and parts[2] == "IN":
            out.append((parts[0], int(parts[1]) if parts[1].isdigit() else ttl, parts[3], " ".join(parts[4:])))
    return ttl, out


def hickory_lines(text):
    """Line spans of dns.records.<zone>[i] in infra-net_hickory-dns/build.json, and of the scalar settings."""
    lines = text.split("\n")
    spans = {}
    scal = {}
    i = 0
    in_dns = False
    while i < len(lines):
        l = lines[i]
        if re.match(r'^  "dns": \{', l):
            in_dns = True
        elif in_dns and re.match(r'^  \}', l):
            in_dns = False
        if in_dns:
            m = re.match(r'^    "(listen_ipv4|listen_ipv6|caddy_wg_ipv6)": ', l)
            if m:
                scal[m.group(1)] = i
            if re.match(r'^    "(zones|forwarders)": \[', l):
                key = re.match(r'^    "(\w+)"', l).group(1)
                end = lex_close(lines, i, "[", "]")
                scal[key] = (i, end)
                i = end
            if re.match(r'^    "records": \{', l):
                end = lex_close(lines, i)
                z = None
                j = i + 1
                while j < end:
                    mz = re.match(r'^      "([^"]+)": \[', lines[j])
                    if mz:
                        z = mz.group(1)
                        zend = lex_close(lines, j, "[", "]")
                        spans[z] = {"open": j, "close": zend, "entries": []}
                        k = j + 1
                        while k < zend:
                            if re.match(r'^        \{', lines[k]):
                                ke = lex_close(lines, k)
                                spans[z]["entries"].append((k, ke))
                                k = ke
                            k += 1
                        j = zend
                    j += 1
                i = end
        i += 1
    return lines, spans, scal


def dns_section(cont, infra):
    out = {"settings": [], "zones": [], "records": []}
    htext = read(cont, HICKORY)
    hj = json.loads(htext)["dns"]
    lines, spans, scal = hickory_lines(htext)
    fkey = "%s:%s" % (REPO_NAME["containers"], HICKORY)
    files = {fkey: {"repo": REPO_NAME["containers"], "path": HICKORY, "sha": sha(cont)}}
    zdir = "infra-net_hickory-dns/dist/configs/zones"
    ttl_by_zone = {}
    zone_gen = {}
    for z in hj["zones"]:
        p = os.path.join(cont, zdir, z + ".zone")
        if os.path.exists(p):
            ttl, recs = parse_zone(read(cont, zdir + "/" + z + ".zone"))
            ttl_by_zone[z] = ttl
            zone_gen[z] = recs
        else:
            zone_gen[z] = None
    named = read(cont, "infra-net_hickory-dns/dist/configs/named.toml") if os.path.exists(os.path.join(cont, "infra-net_hickory-dns/dist/configs/named.toml")) else ""
    chain_h = [
        {"step": "declaration", "what": "dns.zones / dns.records / dns.forwarders / dns.listen_* (the source of truth)", "file": "%s/%s" % (REPO_NAME["containers"], HICKORY)},
        {"step": "regen", "what": "src/flake.nix + _shared/engine.nix render the zone files and named.toml (build.sh)", "file": "%s/%s" % (REPO_NAME["containers"], FLAKE)},
        {"step": "generated", "what": "dist/configs/zones/<zone>.zone and dist/configs/named.toml (DO NOT EDIT)", "file": "%s/infra-net_hickory-dns/dist/configs" % REPO_NAME["containers"]},
        {"step": "deploy", "what": "Ship the hickory-dns container to the hub VM (workflow Ship, services=hickory-dns)", "file": "%s/.github/workflows/ship.yml" % REPO_NAME["infra"]},
    ]
    # settings
    def setting(sid, label, value, ed, note=""):
        out["settings"].append({"id": sid, "label": label, "value": value, "note": note, "source": "hickory", "file": fkey, "edit": ed})
    setting("hickory.listen_ipv4", "listen_ipv4", hj.get("listen_ipv4", ""), edit_line(fkey, lines, scal["listen_ipv4"]) if "listen_ipv4" in scal else None, "named.toml listen_addrs_ipv4")
    setting("hickory.listen_ipv6", "listen_ipv6", hj.get("listen_ipv6", ""), edit_line(fkey, lines, scal["listen_ipv6"]) if "listen_ipv6" in scal else None, "named.toml listen_addrs_ipv6")
    for key in ("forwarders", "zones"):
        a, b = scal[key]
        for n, item in enumerate(hj[key]):
            li = a + 1 + n
            setting("hickory.%s.%d" % (key, n), key[:-1] if key == "zones" else "forwarder", item, edit_line(fkey, lines, li), "dns.%s[%d]" % (key, n))
    m = re.search(r"listen_port = (\d+)", named)
    if m:
        out["settings"].append({"id": "hickory.listen_port", "label": "listen_port", "value": m.group(1), "note": "generated named.toml (not declared: the engine default)", "source": "generated", "file": "%s/infra-net_hickory-dns/dist/configs/named.toml" % REPO_NAME["containers"], "edit": None})
    # zones + records
    for z in hj["zones"]:
        kind = "internal" if z == "db" else ("mesh" if z.startswith("mesh.") else "public-split-horizon")
        out["zones"].append({"id": "hickory:" + z, "name": z, "server": "hickory", "kind": kind, "ttl": ttl_by_zone.get(z), "declared": len(hj["records"].get(z, [])),
                             "generated_file": "%s/%s/%s.zone" % (REPO_NAME["containers"], zdir, z), "source_file": "%s/%s" % (REPO_NAME["containers"], HICKORY),
                             "chain": chain_h, "has_generated": zone_gen[z] is not None})
        declared = hj["records"].get(z, [])
        gen = list(zone_gen[z] or [])
        used = set()
        sp = spans.get(z)
        for n, r in enumerate(declared):
            ed = None
            if sp and n < len(sp["entries"]):
                a, b = sp["entries"][n]
                ed = edit_block(fkey, lines, a, b, "multi")
                ed["first"] = n == 0
            live_name = r["name"]
            hit = None
            for gi, g in enumerate(gen):
                if gi in used:
                    continue
                if g[0] == live_name and g[2] == r["type"] and g[3] == r["value"]:
                    hit = gi
                    break
            if hit is not None:
                used.add(hit)
            out["records"].append({"id": "hickory:%s:%d" % (z, n), "zone": "hickory:" + z, "name": r["name"], "type": r["type"], "value": r["value"], "ttl": ttl_by_zone.get(z),
                                   "origin": "declared", "in_generated": hit is not None if zone_gen[z] is not None else None,
                                   "fqdn": (r["name"] + "." + z) if r["name"] != "@" else z, "fields": fields_of(r), "edit": ed,
                                   "zone_anchor": ({"first": edit_block(fkey, lines, sp["entries"][0][0], sp["entries"][0][1], "multi")} if sp and sp["entries"] else None) if n == 0 else None})
        for gi, g in enumerate(gen):
            if gi in used or g[2] in ("SOA", "NS"):
                continue
            out["records"].append({"id": "hickory:%s:g%d" % (z, gi), "zone": "hickory:" + z, "name": g[0], "type": g[2], "value": g[3], "ttl": g[1],
                                   "origin": "derived", "in_generated": True, "fqdn": (g[0] + "." + z) if g[0] not in ("@", "*") else ("*." + z if g[0] == "*" else z),
                                   "fields": [], "edit": None, "note": "generated by flake.nix from the service declarations (not a line of build.json)"})
        for gi, g in enumerate(gen):
            if g[2] in ("SOA", "NS"):
                out["records"].append({"id": "hickory:%s:g%d" % (z, gi), "zone": "hickory:" + z, "name": g[0], "type": g[2], "value": g[3], "ttl": g[1],
                                       "origin": "derived", "in_generated": True, "fqdn": z, "fields": [], "edit": None, "note": "zone apex record generated by the engine"})
    # the Cloudflare zone
    ctext = read(infra, CF)
    cj = json.loads(ctext)
    clines = ctext.split("\n")
    cfkey = "%s:%s" % (REPO_NAME["infra"], CF)
    files[cfkey] = {"repo": REPO_NAME["infra"], "path": CF, "sha": sha(infra)}
    domain = cj["domain"]
    chain_c = [
        {"step": "declaration", "what": "dns_records.* (the source of truth), with proxy_ip / proxy_ip6", "file": "%s/%s" % (REPO_NAME["infra"], CF)},
        {"step": "regen", "what": "build.sh copies src to dist (copy_only) and renders terraform.tfvars", "file": "%s/c_vps/ba-clo_cloudflare/build.json" % REPO_NAME["infra"]},
        {"step": "deploy", "what": "terraform apply (workflow ship-terraform)", "file": "%s/.github/workflows/ship-terraform.yml" % REPO_NAME["infra"]},
    ]
    out["zones"].append({"id": "cloudflare:" + domain, "name": domain, "server": "cloudflare", "kind": "public", "ttl": None, "declared": 0, "generated_file": "", "source_file": "%s/%s" % (REPO_NAME["infra"], CF), "chain": chain_c, "has_generated": False})
    out["settings"].append({"id": "cloudflare.proxy_ip", "label": "proxy_ip", "value": cj["proxy_ip"], "note": "public A target of every a_record", "source": "cloudflare", "file": cfkey, "edit": None})
    out["settings"].append({"id": "cloudflare.proxy_ip6", "label": "proxy_ip6", "value": cj["proxy_ip6"], "note": "public AAAA target", "source": "cloudflare", "file": cfkey, "edit": None})
    # locate "dns_records": {  ... "<list>": [ ... ]
    lists = {}
    i = 0
    base = next(n for n, l in enumerate(clines) if re.match(r'^  "dns_records": \{', l))
    end_dns = lex_close(clines, base)
    i = base + 1
    while i < end_dns:
        m = re.match(r'^    "(\w+)": ([\[{])', clines[i])
        if m:
            e = lex_close(clines, i, m.group(2), "]" if m.group(2) == "[" else "}")
            lists[m.group(1)] = (i, e, m.group(2))
            i = e
        i += 1
    dr = cj["dns_records"]
    counted = 0
    type_of = {"a_records": "A", "cname_records": "CNAME", "txt_records": "TXT", "dkim_records": "TXT", "ses_dkim_cnames": "CNAME", "caa_records": "CAA", "srv_records": "SRV"}
    for lname, (a, e, kind) in lists.items():
        if lname.startswith("_"):
            continue
        if kind == "[":
            entries = []
            k = a + 1
            while k < e:
                if re.match(r"^\s*\{", clines[k]):
                    ke = lex_close(clines, k)
                    entries.append((k, ke))
                    k = ke
                k += 1
            for n, (ka, kb) in enumerate(entries):
                r = dr[lname][n]
                style = "single" if ka == kb else "multi"
                rec_type = type_of.get(lname, lname)
                val = r.get("content") or r.get("value") or r.get("target") or ("-> %s" % cj["proxy_ip"] if lname == "a_records" else "")
                if "var" in r:
                    val = "(variable %s)" % r["var"]
                name = r.get("name") or r.get("key") or ""
                fq = domain if name in ("", "@", domain) else (name + "." + domain)
                ed = edit_block(cfkey, clines, ka, kb, style)
                ed["first"] = n == 0
                out["records"].append({"id": "cloudflare:%s:%d" % (lname, n), "zone": "cloudflare:" + domain, "name": name, "type": rec_type, "value": str(val), "ttl": r.get("ttl"),
                                       "origin": "declared", "in_generated": None, "fqdn": fq, "fields": fields_of(r), "edit": ed, "list": lname,
                                       "proxied": r.get("proxied"), "note": r.get("comment") or ""})
                counted += 1
        else:
            r = dr[lname]
            rec_type = "TXT" if lname == "ses_verification" else "MX"
            val = r.get("content") or ("(variable %s)" % r.get("var"))
            ed = edit_block(cfkey, clines, a, e, "multi")
            ed["only_change"] = True
            nm = r.get("name", "")
            out["records"].append({"id": "cloudflare:%s:0" % lname, "zone": "cloudflare:" + domain, "name": nm, "type": rec_type, "value": str(val), "ttl": r.get("ttl"),
                                   "origin": "declared", "in_generated": None, "fqdn": nm + "." + domain, "fields": fields_of(r), "edit": ed, "list": lname,
                                   "proxied": None, "note": r.get("comment") or ""})
            counted += 1
    for z in out["zones"]:
        if z["server"] == "cloudflare":
            z["declared"] = counted
    out["files"] = files
    return out


# ───────────────────────── Caddy ─────────────────────────

SITE_RE = re.compile(r"^  ([A-Za-z0-9*][A-Za-z0-9.*-]*\.[A-Za-z]{2,}(?:,\s*[A-Za-z0-9*.-]+)*)\s*\{\s*$")


def caddyfile_blocks(text):
    lines = text.split("\n")
    blocks = {}
    i = 0
    while i < len(lines):
        m = SITE_RE.match(lines[i])
        if m:
            j = i + 1
            while j < len(lines) and not re.match(r"^  \}\s*$", lines[j]):
                j += 1
            for host in [h.strip() for h in m.group(1).split(",")]:
                blocks[host] = (i + 1, j + 1, lines[i:j + 1])
            i = j
        i += 1
    return blocks


def summarise_block(block_lines):
    body = "\n".join(block_lines)
    ups = sorted(set(re.findall(r"reverse_proxy\s+(?:https?://)?([A-Za-z0-9.\-:\[\]]+)", body)))
    fa = sorted(set(re.findall(r"forward_auth\s+(\S+)", body)))
    strips = sorted(set(re.findall(r"(?:request_header|header_up|header_down|header)\s+(-[A-Za-z0-9\-]+)", body)))
    gates = []
    if "@not_wg" in body:
        gates.append("mesh_only (403 off mesh)")
    if re.search(r"@bearer\b", body) or "Bearer*" in body:
        gates.append("bearer")
    if fa:
        gates.append("forward_auth")
    if "authelia" in body.lower() or "/api/authz" in body:
        gates.append("authelia")
    keep = [l.rstrip() for l in block_lines if l.strip() and not l.strip().startswith("#")]
    return {"upstreams": ups, "forward_auth": fa, "header_strips": strips, "gates": sorted(set(gates)), "snippet": keep[:80], "snippet_total": len(keep)}


def source_lines(text, domain, base_path=None):
    """In a service build.json: (domain_line, auth_line, wg_only_line, strip_line, primary_open, primary_close) 0-based, for proxy.primary
    whose domain / parent_domain+base_path matches; None when it is not this file's primary."""
    lines = text.split("\n")
    for i, l in enumerate(lines):
        if re.match(r'^  "proxy": \{', l):
            pe = lex_close(lines, i)
            for j in range(i + 1, pe):
                if re.match(r'^    "primary": \{', lines[j]):
                    je = lex_close(lines, j)
                    found = {}
                    for k in range(j + 1, je):
                        m = re.match(r'^      "(domain|parent_domain|base_path|auth|wg_only|strip_authorization)": ', lines[k])
                        if m:
                            found[m.group(1)] = k
                    return lines, j, je, found
    return None


def caddy_section(cont, infra):
    bc = json.loads(read(infra, BUILD_CADDY))
    cb_text = read(cont, CADDY_BJ)
    cb = json.loads(cb_text)
    ea = cb["caddy_config"]["edge_auth"]
    cfile = read(cont, CADDYFILE) if os.path.exists(os.path.join(cont, CADDYFILE)) else ""
    blocks = caddyfile_blocks(cfile)
    files = {}
    sources = {}
    for d in sorted(os.listdir(cont)):
        p = os.path.join(cont, d, "build.json")
        if not os.path.isfile(p):
            continue
        try:
            j = json.load(open(p, encoding="utf-8"))
        except Exception:
            continue
        pr = (j.get("proxy") or {}).get("primary") if isinstance(j.get("proxy"), dict) else None
        if not isinstance(pr, dict):
            continue
        key = pr.get("domain") or ((pr.get("parent_domain") or "") + (pr.get("base_path") or ""))
        if key:
            sources[key] = (d, pr)
    po = {e.get("host"): e for e in ea.get("public_open", [])}
    routes = []

    def srcinfo(key):
        if key not in sources:
            return None
        d, pr = sources[key]
        rel = d + "/build.json"
        text = read(cont, rel)
        got = source_lines(text, pr.get("domain"), pr.get("base_path"))
        if not got:
            return None
        lines, a, b, found = got
        fk = "%s:%s" % (REPO_NAME["containers"], rel)
        files[fk] = {"repo": REPO_NAME["containers"], "path": rel, "sha": sha(cont)}
        ed = {}
        for f in ("auth", "wg_only", "strip_authorization"):
            ed[f] = edit_line(fk, lines, found[f]) if f in found else None
        anchor = edit_line(fk, lines, found["domain"]) if "domain" in found else (edit_line(fk, lines, found["parent_domain"]) if "parent_domain" in found else None)
        return {"container": d, "file": fk, "edit": ed, "anchor": anchor, "indent": 6}

    def add(kind, key, host, up, auth, wg, comment, extra=None):
        blk = blocks.get(host)
        # "target", not "key": gitleaks generic-api-key reads a long hyphenated host after a "key" field as a credential
        r = {"id": "%s:%s" % (kind, key), "kind": kind, "host": host, "target": key, "upstream": up, "auth": auth, "wg_only": bool(wg),
             "public_open": host in po, "comment": (comment or "")[:300], "strip_authorization": bool((extra or {}).get("strip_authorization"))}
        if blk:
            r["caddyfile"] = {"file": "%s/%s" % (REPO_NAME["containers"], CADDYFILE), "line": blk[0], "end": blk[1]}
            r["generated"] = summarise_block(blk[2])
        else:
            r["generated"] = None
        s = srcinfo(key)
        r["source"] = s
        if s and r["auth"] is None and s["edit"].get("auth"):
            m = re.search(r'"auth"\s*:\s*"([^"]*)"', s["edit"]["auth"]["text"][0])
            if m:
                r["auth"] = m.group(1)   # the derived route carries no tier of its own: the declaration's own line is the tier
        if extra:
            r["extra"] = {k: v for k, v in extra.items() if k in ("identity", "bypass_paths", "landing", "tls_skip_verify", "max_upload", "container")}
        routes.append(r)

    for r in bc["routes"]:
        add("route", r["domain"], r["domain"], r.get("upstream", ""), r.get("auth"), r.get("wg_only"), r.get("comment"), r)
    for pr in bc.get("path_routes", []):
        for p in pr.get("paths", []):
            key = pr["parent_domain"] + p["base_path"]
            host = pr["parent_domain"]
            add("path", key, host, p.get("upstream", ""), p.get("auth"), p.get("wg_only"), p.get("comment"), p)
            routes[-1]["public_paths"] = p.get("public_paths", [])
            routes[-1]["base_path"] = p["base_path"]
    for r in bc.get("redirects", []):
        add("redirect", r["domain"], r["domain"], r["target"], None, False, r.get("comment"))
    for r in bc.get("well_known_routes", []):
        add("well_known", r["target_domain"] + r["path"], r["target_domain"], r.get("upstream", ""), "public", False, r.get("comment"))
    for r in bc.get("l4_routes", []):
        add("l4", str(r["port"]), "tcp:%s" % r["port"], r.get("upstream", ""), None, False, r.get("comment"))
        # Several L4 routes share a port and differ by SNI (IMAPS and SMTPS both on :443): the row id carries the SNI
        # (or the upstream) so every id is unique. The UI keys its lists by id; a repeated id crashed Routing > Caddy.
        routes[-1]["id"] = "l4:%s:%s" % (r["port"], r.get("sni") or r.get("upstream", ""))
        if r.get("sni"):
            routes[-1]["sni"] = r["sni"]
    # gate declarations
    clines = cb_text.split("\n")
    ck = "%s:%s" % (REPO_NAME["containers"], CADDY_BJ)
    files[ck] = {"repo": REPO_NAME["containers"], "path": CADDY_BJ, "sha": sha(cont)}
    gates = []
    base = next(n for n, l in enumerate(clines) if re.match(r'^    "edge_auth": \{', l))
    end_ea = lex_close(clines, base)
    for lname in ("public_open", "bearer_passthrough", "held", "technical"):
        a = None
        for n in range(base + 1, end_ea):
            if re.match(r'^      "%s": \[' % lname, clines[n]):
                a = n
                break
        if a is None:
            continue
        e = lex_close(clines, a, "[", "]")
        ents = []
        k = a + 1
        while k < e:
            if re.match(r"^\s*\{", clines[k]):
                ke = lex_close(clines, k)
                ents.append((k, ke))
                k = ke
            k += 1
        for n, (ka, kb) in enumerate(ents):
            r = ea[lname][n]
            style = "single" if ka == kb else "multi"
            ed = edit_block(ck, clines, ka, kb, style)
            ed["first"] = n == 0
            gates.append({"id": "gate:%s:%d" % (lname, n), "list": lname, "host": r.get("host") or r.get("id") or "", "scope": r.get("scope", ""), "paths": r.get("paths", []),
                          "reason": r.get("reason", ""), "fields": fields_of(r), "edit": ed})
    _ids = [r["id"] for r in routes]
    _dup = sorted({i for i in _ids if _ids.count(i) > 1})
    if _dup:
        raise SystemExit("gen_routing_decl: route ids must be unique (the UI keys its lists by id): %s" % ", ".join(_dup))
    return {"routes": routes, "gates": gates, "files": files, "tiers": ea.get("_doc", "")[:900],
            "chain": [
                {"step": "declaration", "what": "proxy.primary (domain, auth, wg_only, strip_authorization) in each service build.json, and caddy_config.edge_auth in infra-sec_caddy/build.json", "file": "%s/<service>/build.json" % REPO_NAME["containers"]},
                {"step": "derive", "what": "the consolidator and derive step emit routes / path_routes / redirects (1_cloud-configs)", "file": "%s/%s" % (REPO_NAME["infra"], BUILD_CADDY)},
                {"step": "regen", "what": "infra-sec_caddy src/caddyfile.nix renders the Caddyfile (build.sh)", "file": "%s/infra-sec_caddy/src/caddyfile.nix" % REPO_NAME["containers"]},
                {"step": "generated", "what": "dist/configs/Caddyfile (DO NOT EDIT)", "file": "%s/%s" % (REPO_NAME["containers"], CADDYFILE)},
                {"step": "deploy", "what": "Ship the caddy / caddy-public containers (workflow Ship)", "file": "%s/.github/workflows/ship.yml" % REPO_NAME["infra"]},
            ]}


def build(cont, infra):
    dns = dns_section(cont, infra)
    caddy = caddy_section(cont, infra)
    return {
        "_doc": "#2167 GENERATED by data/gen_routing_decl.py from the fleet's own source files; never edit. Every DNS record, resolver setting, Caddy route and gate carries its source file and line span so Routing > DNS and Routing > Caddy can stage an edit as the exact unified diff of that file. A DKIM / SES entry carries the NAME of its variable, never a value.",
        "version": 1,
        "sources": {"cloudy-u-containers": sha(cont), "cloudy-t-infra": sha(infra)},
        "dns": dns,
        "caddy": caddy,
    }


# ───────────────────────── test fixtures ─────────────────────────

# test/fixtures/routing is what DeclEditTest.kt and test/test_routing_decl.py hold the declaration against. It is written from the SAME sources in the same
# run as routing_decl.json, so a change in the fleet moves both together. The services (and their Caddyfile blocks) the fixtures carry:
FIXTURE_SERVICES = ["infra-ai_languagetool", "infra-dat_gitea", "infra-net_wireguard-mesh", "infra-net_wireguard-mesh-ws-tunnel",
                    "infra-obs_dagu", "infra-obs_dbgate", "infra-sec_authelia", "infra-sec_crowdsec"]
FIXTURE_DOC = "SYNTHETIC fixture: invented values only, never a copy of the live file (this repository is public). Entry counts match data/routing_decl.json."


def synthetic_entry(r, n, domain):
    """One Cloudflare entry with the same keys as [r] and invented values only; a field with no rule of its own reads "synthetic"."""
    fake = {"name": "syn%d" % n, "key": "syn_%d" % n, "content": "target%d.example.invalid" % n, "target": "target%d.example.invalid" % n,
            "var": "synthetic_var_%d" % n, "value": "ca.example.invalid", "flags": "0", "tag": "issue", "service": "_syn", "proto": "_tcp",
            "domain": domain, "priority": 10, "weight": 1, "port": 443, "ttl": 300, "proxied": False}
    return {k: fake.get(k, "synthetic") for k in r}


def synthetic_cloudflare(cj):
    domain = cj["domain"]
    records, n = {}, 0
    for lname, v in cj["dns_records"].items():
        if lname.startswith("_"):
            continue
        out = []
        for r in (v if isinstance(v, list) else [v]):
            n += 1
            out.append(synthetic_entry(r, n, domain))
        records[lname] = out if isinstance(v, list) else out[0]
    return {"_doc": FIXTURE_DOC, "domain": domain, "proxy_ip": "203.0.113.10", "proxy_ip6": "2001:db8::10", "dns_records": records}


def fixtures(cont, infra):
    """{ path under test/fixtures/routing: text }. A service declaration is stored as `build.json.src`: a fixture is not a fleet member of its own."""
    out = {}
    for d in FIXTURE_SERVICES + ["infra-net_hickory-dns", "infra-sec_caddy"]:
        out["containers/%s/build.json.src" % d] = read(cont, d + "/build.json")
    zdir = "infra-net_hickory-dns/dist/configs/zones"
    for z in json.loads(read(cont, HICKORY))["dns"]["zones"]:
        if os.path.exists(os.path.join(cont, zdir, z + ".zone")):
            out["containers/%s/%s.zone" % (zdir, z)] = read(cont, "%s/%s.zone" % (zdir, z))
    named = "infra-net_hickory-dns/dist/configs/named.toml"
    out["containers/" + named] = read(cont, named)
    hosts = set()
    for d in FIXTURE_SERVICES:
        pr = (json.loads(read(cont, d + "/build.json")).get("proxy") or {}).get("primary") or {}
        hosts.add(pr.get("domain") or pr.get("parent_domain"))
    blocks = caddyfile_blocks(read(cont, CADDYFILE))
    kept = {b[0]: "\n".join(b[2]) for h, b in blocks.items() if h in hosts}
    out["containers/" + CADDYFILE] = "\n".join(kept[a] for a in sorted(kept)) + "\n"
    out["infra/" + CF] = json.dumps(synthetic_cloudflare(json.loads(read(infra, CF))), ensure_ascii=False, indent=2) + "\n"
    bc = json.loads(read(infra, BUILD_CADDY))
    out["infra/" + BUILD_CADDY] = json.dumps({k: bc.get(k, []) for k in ("routes", "path_routes", "l4_routes", "redirects", "well_known_routes")}, ensure_ascii=False, indent=1) + "\n"
    return out


def write_fixtures(cont, infra):
    want = fixtures(cont, infra)
    for root, _, names in os.walk(FIXTURES):
        for f in names:
            if os.path.relpath(os.path.join(root, f), FIXTURES) not in want:
                os.remove(os.path.join(root, f))
    for rel, text in want.items():
        dst = os.path.join(FIXTURES, rel)
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        with open(dst, "w", encoding="utf-8") as f:
            f.write(text)


def same_declarations(a, b):
    """Two generated documents that differ only in the commits they were read at: `sources`, and the `sha` of each entry of a
    `files` map (the repo HEAD, the base of a Commit; a base whose declaration files did not move stays good)."""
    def strip(node):
        if isinstance(node, dict):
            return {k: ({n: {f: v for f, v in e.items() if f != "sha"} for n, e in val.items()} if k == "files" else strip(val))
                    for k, val in node.items() if k != "sources"}
        return [strip(v) for v in node] if isinstance(node, list) else node
    return strip(json.loads(a)) == strip(json.loads(b))


def main(argv):
    check = "--check" in argv
    args = [a for a in argv if a not in ("--check", "--if-changed")]
    cont = infra = None
    for n, a in enumerate(args):
        if a == "--containers":
            cont = args[n + 1]
        if a == "--infra":
            infra = args[n + 1]
    tmp = None
    if not cont or not infra:
        tmp = tempfile.mkdtemp(prefix="routing-decl-")
        for k, url in REPOS.items():
            dest = os.path.join(tmp, k)
            subprocess.check_call(["git", "clone", "--depth", "1", "-q", url, dest])
        cont = cont or os.path.join(tmp, "containers")
        infra = infra or os.path.join(tmp, "infra")
    doc = build(cont, infra)
    text = json.dumps(doc, ensure_ascii=False, separators=(",", ":")) + "\n"
    if check:
        if not os.path.exists(OUT) or not same_declarations(open(OUT, encoding="utf-8").read(), text):
            print("data/routing_decl.json differs from the sources")
            return 1
        return 0
    if "--if-changed" in argv and os.path.exists(OUT) and same_declarations(open(OUT, encoding="utf-8").read(), text):
        print("declarations unchanged: %s kept" % OUT)
        return 0
    with open(OUT, "w", encoding="utf-8") as f:
        f.write(text)
    write_fixtures(cont, infra)
    print("wrote %s: %d dns records, %d routes, %d gates" % (OUT, len(doc["dns"]["records"]), len(doc["caddy"]["routes"]), len(doc["caddy"]["gates"])))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
