#!/usr/bin/env python3
"""Derive data/repos_declared.json (every owner git REPO as a Containers-page entity: kind Repos) from the fleet registry.
NOTHING here is typed: repos, areas, projects and families are READ from git-repos-master 0_registry/projects-repos.json,
Pages URLs from front-html pages.json, the project of a repo from the registry code: data/container_projects.json declares
each project's registry `code` (1.1, 1.2, 2, ...); a repo belongs to the project whose code is the longest prefix of the repo's
registry code, else to the declared default (Others). The Archived area is skipped.

  python3 data/gen_repos_slice.py [--registry F] [--pages F] [--check]   (default: git-repos-master / front-html main, raw)

Output: {_meta, projects: {<id>: {families: [registry top-level family names]}}, repos: [{name, project, group, category, code,
visibility pub|pvt, default_branch, pages_url, github_url, lfs, role repo|hub, github, attached: [{project, path, via}]}]}.
#1953: a registry `hub` node (and the root _git-repos-master) is emitted too, role "hub", group "Hub", category its node label; a hub
at code X.0 is attached (via "hub") to every declared project whose code is X or starts with X.; the root goes to cp["root_project"] (#1968: Lib became Wiki).
container_projects.json `project_repos` attaches a repo (with a path) to a project the registry cannot place (via "declared").
`lfs` is the registry flag (the declaration of a git-lfs repo); `github` is the registry `github` name (else `name`) and
github_url is built from it. group = the repo's top-level registry family, except a project that
declares `repo_group` in container_projects.json (Cloudy keeps its own macro groups) where every repo sits in that group and the
family is its category. default_branch is read from the Pages source when the repo has one; the registry carries no other branch.
"""
import argparse, json, os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
REG = "https://raw.githubusercontent.com/diegonmarcos/_git-repos-master/main/0_registry/projects-repos.json"
PAGES = "https://raw.githubusercontent.com/diegonmarcos/front-html/main/pages.json"
OUT = os.path.join(HERE, "repos_declared.json")
OWNER = "diegonmarcos"
SKIP_AREAS = {"Archived"}


def _ci_get(url):
    sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "1_cicd", "src", "scripts"))
    from cloud_ci_fetch import ci_fetch
    return ci_fetch(url)


def load(src, url):
    return json.load(open(src)) if src else json.loads(_ci_get(url))


def project_of(code, projects, default):
    best = max((p for p in projects if p.get("code") and (code == p["code"] or code.startswith(p["code"] + "."))),
               key=lambda p: len(p["code"]), default=None)
    return best["id"] if best else default


def derive(reg, pages, cp):
    projects, default = cp["projects"], cp["default"]
    pg = {p["repo"]: p for p in pages.get("pages", [])}
    fam = {p["id"]: [] for p in projects}
    repos, hubs = [], []

    def entry(n, pid, group, cat, role):
        p = pg.get(n["name"]) or {}
        gh = n.get("github") or n["name"]
        return {
            "name": n["name"], "project": pid, "group": group, "category": cat, "code": n["code"],
            "visibility": "pvt" if n.get("visibility") == "private" else "pub",
            "default_branch": (p.get("source") or {}).get("branch", ""),
            "pages_url": p.get("url", ""),
            "github_url": "https://github.com/%s/%s" % (OWNER, gh),
            "lfs": bool(n.get("lfs", False)), "role": role, "github": gh,
            "attached": [{"project": pid, "path": "", "via": "code"}],
        }

    def walk(n, area, trail):
        k = n.get("kind")
        if k == "family" and not any(t.get("kind") == "family" for t in trail):
            pid = project_of(n["code"], projects, default)
            if n["name"] not in fam[pid]:
                fam[pid].append(n["name"])
        if k == "repo":
            fams = [t for t in trail if t.get("kind") == "family"]
            sub = [t for t in trail if t.get("kind") == "subcategory"]
            pid = project_of(n["code"], projects, default)
            decl = next(p for p in projects if p["id"] == pid)
            top = fams[0]["name"] if fams else ""
            cat = (sub[0]["name"] if sub else (fams[-1]["name"] if len(fams) > 1 else top))
            group = decl.get("repo_group") or top
            if decl.get("repo_group"):
                cat = top
            repos.append(entry(n, pid, group, cat, "repo"))
        if n.get("hub") and k != "repo":
            hubs.append((n["hub"], n.get("label") or n["name"]))
        for c in n.get("children", []):
            walk(c, area, trail + [n])

    for a in reg["tree"]:
        if a["name"] in SKIP_AREAS or a.get("kind") != "area":
            continue
        walk(a, a["name"], [])
    for h, label in hubs:
        x = h["code"][:-2] if h["code"].endswith(".0") else h["code"]
        under = [p["id"] for p in projects if p.get("code") and (p["code"] == x or p["code"].startswith(x + "."))]
        by_code = project_of(h["code"], projects, default)
        lowest = min(under, key=lambda i: tuple(int(c) for c in next(p["code"] for p in projects if p["id"] == i).split("."))) if under else None  # the primary stays the lowest code (numeric), the attached order the declared one
        primary = by_code if by_code != default or not under else lowest
        e = entry(h, primary, "Hub", label, "hub")
        if primary != by_code:
            e["attached"][0]["via"] = "hub"
        e["attached"] += [{"project": q, "path": "", "via": "hub"} for q in under if q != primary]
        repos.append(e)
    root = reg.get("root") or {}
    if root.get("name"):
        repos.append(entry(dict(root, code=root.get("code", "0")), cp.get("root_project", "pj-wiki-projects"), "Hub", root.get("label") or root["name"], "hub"))
        repos[-1]["attached"][0]["via"] = "hub"
    byname = {r["name"]: r for r in repos}
    for pid, items in (cp.get("project_repos") or {}).items():
        for it in items:
            r = byname[it["repo"]]  # a KeyError here is a project_repos entry naming no registry repo: fail the generation
            a = next((x for x in r["attached"] if x["project"] == pid), None)
            if a: a["path"] = a["path"] or it.get("path", "")
            else: r["attached"].append({"project": pid, "path": it.get("path", ""), "via": "declared"})
    # #2496 the repos whose release workflows publish Linux binaries (data/gen_linux_release_repos.py): Deploys > Bin-Deb reads their releases
    linux = json.load(open(os.path.join(HERE, "linux_release_repos.json"), encoding="utf-8"))["repos"]
    for r in repos:
        if r["github"] in linux:
            r["linux_release"] = True
    return {"_meta": {"generated_by": "data/gen_repos_slice.py", "source": "git-repos-master 0_registry/projects-repos.json + front-html pages.json"},
            "projects": {k: {"families": v} for k, v in fam.items()}, "repos": repos}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--registry"); ap.add_argument("--pages"); ap.add_argument("--check", action="store_true")
    a = ap.parse_args()
    cp = json.load(open(os.path.join(HERE, "container_projects.json")))
    out = derive(load(a.registry, REG), load(a.pages, PAGES), cp)
    text = json.dumps(out, indent=1, ensure_ascii=False) + "\n"
    if a.check:
        if open(OUT).read() != text:
            print("DRIFT: data/repos_declared.json differs from the registry; run data/gen_repos_slice.py"); sys.exit(1)
        print("ok: repos_declared.json matches the registry"); return
    open(os.path.join(HERE, "repos_declared.json"), "w").write(text)  # noqa
    print("wrote %d repos" % len(out["repos"]))


if __name__ == "__main__":
    main()
