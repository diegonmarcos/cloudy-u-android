#!/usr/bin/env python3
"""Snapshot of Cloud Me's WHOLE navigation for a reorg's parity test (#2050): the bar, its pages, every section with its groups,
and every page at any depth with its label, the file that holds its content and that file's sha1.

    nav-snapshot.py [APP_DIR] > test/fixtures/nav-before-<ticket>.json

Written once from the tree BEFORE a reorg; test-nav-reorg.sh then proves every page of the snapshot still resolves (through
ui.renamed, the same lookup LegacyRoutes.renamed makes) to a declared page whose file is byte-identical (a moved page keeps its
content), and every container to a declared page. It reads build.json::ui and data/ui/<section>/<page path>.json exactly as
app/build.gradle does; nothing is Cloud Me logic.
"""
import hashlib
import json
import os
import sys

APP = os.path.abspath(sys.argv[1]) if len(sys.argv) > 1 else os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))


def snapshot(app):
    ui = json.load(open(os.path.join(app, "build.json"), encoding="utf-8"))["ui"]
    pages, containers, sections = {}, [], {}

    def walk(sid, ps, rel):
        for p in ps or []:
            key = f"{sid}/{p['id']}"
            if p.get("pages"):
                containers.append(key)
                walk(sid, p["pages"], f"{rel}/{p['id']}")
                continue
            f = f"data/ui/{rel}/{p['id']}.json"
            path = os.path.join(app, f)
            sha = hashlib.sha1(open(path, "rb").read()).hexdigest() if os.path.exists(path) else None
            pages[key] = {"label": p.get("label"), "file": f, "sha1": sha}
            if p.get("action"): pages[key]["action"] = p["action"]

    for s in ui.get("sections", []):
        walk(s["id"], s.get("pages"), s["id"])
        sections[s["id"]] = {"label": s.get("label"), "groups": [[g["id"], g.get("label"), g.get("pages", [])] for g in s.get("groups", [])]}
    return {"bottom_nav": ui.get("bottom_nav", []), "bottom_nav_paging": ui.get("bottom_nav_paging", {}),
            "sections": sections, "containers": containers, "pages": pages}


if __name__ == "__main__":
    json.dump(snapshot(APP), sys.stdout, indent=1, ensure_ascii=False, sort_keys=False)
    sys.stdout.write("\n")
