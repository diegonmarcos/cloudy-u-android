# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-ml-catalog.py ───
#!/usr/bin/env python3
"""#2336 THE ML catalogue generator: data/fleet/ml-catalog.json, the single list of the fleet's small models, never hand-edited.

Usage: cloud-android-ml-catalog.py [ROOT] [--check]
Merged, per tier (lite, tiny), each from its own declaration:
  gateway-expert  cloudy-u-containers infra-ai_c3-ml-routing-api/src/crate/data/models.json (sibling checkout, or C3_CONTAINERS).
                  Without that checkout (an android-only CI runner) the gateway rows of the committed catalogue are kept.
  local-lib       constellation-fleet.json apps of the libs-l-ml / libs-t-ml groups (size: the pinned models of the lib)
  build-time      lib-consumers.json build_time rows with ml=true (the apps that compile each in)
  reference       the other members of those two groups
plus the two gateway endpoints (fleet-endpoints.json) in the header. --check exits 1 when the committed file differs.
"""
import json
import os
import sys

OUT = "data/fleet/ml-catalog.json"
GROUPS = (("libs-l-ml", "lite"), ("libs-t-ml", "tiny"))
MODELS = "infra-ai_c3-ml-routing-api/src/crate/data/models.json"


class Refused(Exception):
    pass


def load(root, path):
    with open(os.path.join(root, path), encoding="utf-8") as f:
        return json.load(f)


def app_name(d):
    n = d.rsplit("/", 1)[-1]
    return n[3:] if n[:1] == "a" and n[2:3] == "_" else n


def category(lib_id, categories):
    """lib-ml-l-<category>-..., ml-l-<category>-...: vision is Image."""
    parts = lib_id.split("-")
    word = parts[parts.index("ml") + 2]
    word = "image" if word == "vision" else word
    name = word.capitalize()
    if name not in categories:
        raise Refused("%s: category %s is not declared" % (lib_id, name))
    return name


def row(**kw):
    base = {"id": "", "tier": "", "category": "", "kind": "", "label": "", "description": "", "task": "", "size_bytes": None,
            "runtime": "", "licence": "", "where": "", "group": "", "role": "", "apps": [], "install": None}
    base.update(kw)
    return base


def gateway_rows(models, categories):
    out = []
    for m in models:
        cat = "Tabular" if m["task"].startswith("tabular/") else "Text" if m["task"].startswith("nlp/") else None
        if cat not in categories:
            raise Refused("gateway expert %s: no category for task %s" % (m["id"], m["task"]))
        device, runtime = bool(m.get("device")), m["runtime"]
        out.append(row(id=m["id"], tier=m["tier"], category=cat, kind="gateway-expert", label=m["label"], task=m["task"],
                       size_bytes=m.get("bytes", 0), runtime=runtime, licence=m.get("licence", ""), where="both" if device else "gateway",
                       install={"source": "gateway"} if device else None))
    return out


def build(root, models):
    decl = load(root, "1_cicd/src/data/ml-catalog.json")
    categories = decl["categories"]
    tasks = decl["tasks"]
    fleet = load(root, "aa_cloud-superapp/data/constellation-fleet.json")
    consumers = load(root, "aa_cloud-superapp/data/lib-consumers.json")
    built = [b for b in consumers["build_time"] if b.get("ml")]
    groups = {g["id"]: g for g in fleet["groups"]}
    catalogue = {c["id"]: c for c in fleet.get("catalogue", [])}
    apps = {a["id"]: a for a in fleet["apps"]}

    rows = []
    for gid, tier in GROUPS:
        for mid in groups[gid]["members"]:
            a, c = apps.get(mid), catalogue.get(mid, {})
            installable = c.get("installable", a is not None and not a.get("blocked"))
            label = c.get("label") or (a or {}).get("label", "")
            desc = c.get("description") or (a or {}).get("description", "")
            if mid not in tasks:
                raise Refused("%s has no task in 1_cicd/src/data/ml-catalog.json" % mid)
            common = dict(id=mid, tier=tier, category=category(mid, categories), label=label, description=desc, task=tasks[mid], group=gid)
            if installable and a:
                pins = os.path.join(root, "ab_cloud-libs-shared/libs", mid[len("lib-"):], "data/models.json")
                size = sum(x["bytes"] for x in load(root, pins)["models"].values()) if os.path.exists(pins) else None
                stem = a["asset"][:-len(".apk")]
                users = sorted({app_name(d) for b in built
                                if stem in b.get("engines", []) and category(b["id"], categories) == common["category"] for d in b.get("compiled_by", [])})
                rows.append(row(kind="local-lib", runtime="lib apk", where="phone", size_bytes=size, apps=users,
                                install={"source": "fleet", "package": a["package"], "asset": a["asset"], "version_name": a.get("version_name", "")}, **common))
            else:
                rows.append(row(kind="reference", runtime="reference", where="phone", **common))
    for b in sorted(built, key=lambda b: b["id"]):
        rows.append(row(id=b["id"], tier="tiny" if b["id"].startswith("ml-t-") else "lite", category=category(b["id"], categories),
                        kind="build-time", label=b["id"], description=b.get("description", ""), runtime="static", where="phone",
                        role=b.get("class", ""), apps=[app_name(d) for d in b.get("compiled_by", [])], install={"source": "compiled-in"}))
    rows = gateway_rows(models, categories) + rows

    seen = set()
    for r in rows:
        if r["id"] in seen:
            raise Refused("duplicate id %s" % r["id"])
        seen.add(r["id"])
        if r["tier"] not in ("lite", "tiny"):
            raise Refused("%s: tier %r" % (r["id"], r["tier"]))

    services = {s["id"]: s for s in load(root, "aa_cloud-superapp/data/fleet-endpoints.json")["fleet_endpoints"]["services"]}
    endpoints = []
    for eid in decl["endpoints"]:
        s = services[eid]
        mesh = "%s://%s:%s" % (s.get("mesh_scheme", "http"), s["mesh_dns"], s["mesh_port"])
        public = "%s://%s%s" % (s.get("public_scheme", "https"), s["public_domain"], s.get("public_path", "")) if s.get("public_domain") else ""
        endpoints.append({"id": eid, "mesh": mesh, "public": public, "policy": s["policy"], "health": s["health"]})
    return {"schemaVersion": 1,
            "_doc": "GENERATED by 1_cicd/src/scripts/cloud-android-ml-catalog.py (#2336) -- DO NOT EDIT. The fleet's ML catalogue: gateway experts, local ML libs, build-time ML libs and reference rows. Read by Cloud SI and Cloud C3 as the fleet dataset ml-catalog.",
            "endpoints": endpoints, "categories": categories, "rows": rows}


def render(doc):
    head = json.dumps({k: v for k, v in doc.items() if k != "rows"}, indent=2, ensure_ascii=False)[:-2]
    return head + ',\n  "rows": [\n' + ",\n".join("    " + json.dumps(r, ensure_ascii=False) for r in doc["rows"]) + "\n  ]\n}\n"


def generate(root):
    containers = os.environ.get("C3_CONTAINERS") or os.path.join(os.path.dirname(os.path.abspath(root)), "cloudy-u-containers")
    source = os.path.join(containers, MODELS)
    if os.path.exists(source):
        models = load(containers, MODELS)["models"]
    else:
        models = [{"id": r["id"], "label": r["label"], "tier": r["tier"], "task": r["task"], "runtime": r["runtime"],
                   "bytes": r["size_bytes"], "licence": r["licence"], "device": r["where"] == "both"}
                  for r in load(root, OUT)["rows"] if r["kind"] == "gateway-expert"]
    if not models:
        raise Refused("no gateway expert: neither the containers checkout nor a committed catalogue")
    return render(build(root, models))


def main(argv):
    args = [a for a in argv if not a.startswith("--")]
    root = args[0] if args else "."
    try:
        text = generate(root)
    except (Refused, KeyError, OSError, ValueError) as e:
        print("FAIL ml-catalog: %s" % e)
        return 1
    path = os.path.join(root, OUT)
    old = open(path, encoding="utf-8").read() if os.path.exists(path) else ""
    if "--check" in argv:
        print("ml-catalog is current" if old == text else "FAIL %s is stale: run python3 1_cicd/src/scripts/cloud-android-ml-catalog.py" % OUT)
        return 0 if old == text else 1
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)
    print("%s: %d rows" % (OUT, len(json.loads(text)["rows"])))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
