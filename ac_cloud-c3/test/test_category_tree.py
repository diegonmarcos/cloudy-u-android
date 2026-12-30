#!/usr/bin/env python3
"""#2482 data/category_tree.json is the copy of cloudy-u-containers _shared/category-tree.json and covers every app, webapp and VM with one leaf.
usage: test_category_tree.py <ac_cloud-c3 dir> <source tree file>"""
import json, os, sys

def errors(app, tree, source_text=None):
    errs = []
    nodes = {n["id"]: n for n in tree["nodes"]}
    parents = {n["parent"] for n in tree["nodes"]}
    if source_text is not None and open(os.path.join(app, "data", "category_tree.json"), encoding="utf-8").read() != source_text:
        errs.append("data/category_tree.json drifted from cloudy-u-containers _shared/category-tree.json: copy it again")
    def load(f):
        return json.load(open(os.path.join(app, "data", f), encoding="utf-8"))
    web = load("webapps_declared.json")
    repo = os.path.join(app, "..")
    wanted = {
        "apk": {d for d in os.listdir(repo) if d[:3] in ("aa_", "ab_", "ac_", "ad_") and os.path.isfile(os.path.join(repo, d, "build.json"))},
        "webapp": {"%s/%s" % (w.get("cat1", ""), w.get("cat2", "")) for w in web["wasm"] + web["js"]},
        "vm": {v.get("alias") or v["id"] for v in load("fleet_slice.json")["vms"]},
    }
    for kind, names in wanted.items():
        for n in sorted(names):
            node = tree["declare"][kind].get(n)
            if node not in nodes or node in parents:
                errs.append("%s %r declares no leaf category (got %r)" % (kind, n, node))
    # no consumer lists categories itself
    src = os.path.join(app, "app", "src", "commonMain")
    cats = list(tree["containers"]["map"])
    for root, _, files in os.walk(src):
        for f in files:
            if f.endswith(".kt"):
                text = open(os.path.join(root, f), encoding="utf-8").read()
                hit = [c for c in cats if '"%s"' % c in text and ("-" in c or " " in c) and c not in ("Data Apps",)]
                if len(hit) >= 3:
                    errs.append("%s embeds its own category list: %s" % (f, ", ".join(hit)))
    return errs

def main():
    app, source = sys.argv[1], sys.argv[2]
    text = open(source, encoding="utf-8").read()
    tree = json.loads(open(os.path.join(app, "data", "category_tree.json"), encoding="utf-8").read())
    errs = errors(app, tree, text)
    for e in errs:
        print("  FAIL " + e)
    if errs:
        return 1
    print("  PASS  the tree copy equals the source; every app, webapp group and VM declares one leaf")
    mutants = {
        "a drifted copy": lambda: errors(app, tree, text + " "),
        "an app with no category": lambda: errors(app, dict(tree, declare=dict(tree["declare"], apk={k: v for k, v in tree["declare"]["apk"].items() if k != "ac_cloud-c3"}))),
        "a VM on an unknown category": lambda: errors(app, dict(tree, declare=dict(tree["declare"], vm=dict(tree["declare"]["vm"], **{"oci-apps": "nope"})))),
        "a webapp group on a non-leaf": lambda: errors(app, dict(tree, declare=dict(tree["declare"], webapp={k: "infra" for k in tree["declare"]["webapp"]}))),
    }
    for name, run in mutants.items():
        if not run():
            print("  FAIL mutant not caught: " + name)
            return 1
        print("  PASS  mutation goes red: " + name)
    return 0

if __name__ == "__main__":
    sys.exit(main())
