#!/usr/bin/env python3
"""#1562 Cloud Drive's declarations are SERVED datasets (Cloud Store, app/com.diegonmarcos.clouddrive/decl-*), not BuildConfig base64.

build.json stays the source. This derives, with the exact rules app/build.gradle used to bake them (top-level `_` keys dropped, order kept),
each declaration and writes it twice, byte-identical:
  data/fleet/app/com.diegonmarcos.clouddrive/<dataset>.json   the served dataset (schemaVersion 1 added)
  ac_cloud-drive/app/src/main/assets/seed/<dataset>.json      the cold-start seed (the served one always overrides it; DeclSeedTest pins the pair)
Usage: gen-decl-seeds.py write|check   (run from anywhere; check exits 1 when a copy is missing or differs)
"""
import json, os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.dirname(HERE)
ROOT = os.path.dirname(APP)
PKG = "com.diegonmarcos.clouddrive"
SERVED = os.path.join(ROOT, "data", "fleet", "app", PKG)
SEED = os.path.join(APP, "app", "src", "main", "assets", "seed")

def public(o): return {k: v for k, v in (o or {}).items() if not k.startswith("_")}

def derive(b):
    ui = b["ui"]
    return {
        "decl-sync": public(ui["sync"]),
        "decl-files": public(ui["files"]),
        "decl-manage": public(ui.get("manage")),
        "decl-general": public(ui.get("general")),
        "decl-legacy-routes": {"routes": ui.get("legacy_routes") or []},
        "decl-mount-keeper": public(b.get("mount_keeper")),
        "decl-auth-applies": b["auth"]["applies"],
    }

def text(body): return json.dumps({"schemaVersion": 1, **body}, indent=2, ensure_ascii=False) + "\n"

def main(mode):
    want = {n: text(v) for n, v in derive(json.load(open(os.path.join(APP, "build.json"), encoding="utf-8"))).items()}
    bad = 0
    for n, t in want.items():
        for d in (SERVED, SEED):
            p = os.path.join(d, n + ".json")
            if mode == "write":
                os.makedirs(d, exist_ok=True); open(p, "w", encoding="utf-8").write(t)
            elif not os.path.exists(p) or open(p, encoding="utf-8").read() != t:
                print("FAIL %s is not what build.json derives (run tools/gen-decl-seeds.py write)" % os.path.relpath(p, ROOT)); bad += 1
    return 1 if bad else 0

if __name__ == "__main__":
    if len(sys.argv) != 2 or sys.argv[1] not in ("write", "check"): sys.exit(__doc__)
    sys.exit(main(sys.argv[1]))
