#!/usr/bin/env python3
"""#2464 Derive data/webapps_declared.json (Stores > Deploys > Webapps-Wasm and Webapps-JS) from the declarations; nothing here is typed.

wasm: every app build.json that declares a `web` block (its Kotlin/Wasm declaration, its static_dir page, or why it has none) plus every
      published build of cloudy-h-webapps-mob WebApps-Wasm/wasm-builds.json. A page's address and build are keyed by web.portal_slug (the
      folder's own slug where none is declared).
js:   every page of front-html repos-pages.json (overlay, domain and repo pages), with the framework of the web build.json that holds its
      source folder and the project / category of its repo (data/repos_declared.json).

  python3 data/gen_webapps_decl.py --pages repos-pages.json --builds wasm-builds.json --web <web repo checkout> ...
"""
import argparse, glob, json, os

HERE = os.path.dirname(os.path.abspath(__file__))
APPS = os.path.join(HERE, "..", "..")
PAGES_BASE = "diegonmarcos.github.io/cloud-web/apps/"


def load(p):
    with open(p, encoding="utf-8") as f:
        return json.load(f)


def host_of(url):
    return url.split("://", 1)[-1]


def retired_names():
    """#2495 the Store's retired list, the one declaration of retirement: a row of a retired app (its page, domain or leftover build) is not listed."""
    entries = load(os.path.join(APPS, "ab_cloud-libs-shared/libs/appstore/src/main/assets/appstore-retired-apps.json"))["apps"]
    ids = {e["external_id"] for e in entries if e.get("external_id")}
    return ids | {"cloud-" + i for i in ids} | {e["label"].lower().replace(" ", "-") for e in entries}


def wasm_rows(apps, builds, projects, repos):
    repo = next((r for r in repos if r["name"] == "cloudy-u-android"), {})
    rows, seen = [], set()
    for folder, b in sorted(apps.items()):
        web = b.get("web")
        if not isinstance(web, dict):
            continue
        name = b.get("name") or folder[3:]
        slug = folder.split("_", 1)[-1]
        page = web.get("portal_slug") or slug
        built = builds.get(page)
        if built:
            seen.add(page)
        static = bool(web.get("static_dir"))   # a shell app whose own web/ is published as its web build
        declared = static or web.get("kind") not in (None, "none", "container")
        framework = "HTML (static_dir)" if static else "Kotlin/Wasm \u00b7 Compose Multiplatform" if declared or built else ""
        rows.append({
            "name": name, "slug": slug, "repo": "cloudy-u-android", "path": folder, "project": projects.get(repo.get("project"), ""),
            "cat1": repo.get("group", ""), "cat2": repo.get("category", ""), "cat3": "",
            "framework": framework,
            "declared": declared, "kind": web.get("kind", ""), "target": web.get("target", ""), "reason": web.get("reason", ""),
            "urls": [PAGES_BASE + page + "/"] if declared or built else [],
            "sha": (built or {}).get("sha", ""), "date": (built or {}).get("date", ""),
        })
    for slug in sorted(set(builds) - seen):
        rows.append({"name": slug, "slug": slug, "repo": "cloudy-u-android", "path": "", "project": "", "cat1": "", "cat2": "", "cat3": "",
                     "framework": "Kotlin/Wasm (published)", "declared": False, "kind": "", "target": "", "reason": "no app build.json",
                     "urls": [PAGES_BASE + slug + "/"], "sha": builds[slug].get("sha", ""), "date": builds[slug].get("date", "")})
    return rows


def js_rows(pages, frameworks, projects, repos):
    by_name = {r["name"]: r for r in repos}
    rows = []
    for r in sorted(pages, key=lambda x: x["name"].lower()):
        meta = by_name.get(r["name"], {})
        found = {}
        for p in r.get("overlay_pages", []):
            found[p["folder"]] = {"path": p.get("source", ""), "urls": [host_of(p["url"])]}
        if r.get("pages_url"):
            found.setdefault(r["name"], {"path": ".", "urls": [host_of(r["pages_url"])]})
        for u in r.get("domain_pages", []):
            label = host_of(u).split(".")[0]
            row = found.setdefault(label, {"path": "", "urls": []})
            if host_of(u) not in row["urls"]:
                row["urls"].append(host_of(u))
        if r.get("custom_domain") and found:
            first = next(iter(found.values()))
            if r["custom_domain"] not in first["urls"]:
                first["urls"].append(r["custom_domain"])
        for name, p in sorted(found.items()):
            fw = frameworks.get((r["name"], os.path.basename(p["path"].rstrip("/")) or name)) or ("HTML" if r.get("sot_html") else "")
            rows.append({"name": name, "repo": r["name"], "path": p["path"], "project": projects.get(meta.get("project"), ""),
                         "cat1": meta.get("group", ""), "cat2": meta.get("category", ""), "cat3": "", "framework": fw, "urls": p["urls"]})
    return rows


def web_frameworks(checkouts):
    out = {}
    for root in checkouts:
        repo = os.path.basename(root.rstrip("/"))
        for f in glob.glob(os.path.join(root, "**", "build.json"), recursive=True):
            if "node_modules" in f:
                continue
            fw = load(f).get("framework")
            if fw and fw != "kotlin-wasm":
                out[(repo, os.path.basename(os.path.dirname(f)))] = fw
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--pages", required=True)
    ap.add_argument("--builds", required=True)
    ap.add_argument("--web", nargs="*", default=[])
    ap.add_argument("--out", default=os.path.join(HERE, "webapps_declared.json"))
    a = ap.parse_args()
    cp = load(os.path.join(HERE, "container_projects.json"))
    projects = {p["id"]: p.get("label", p["id"]) for p in cp["projects"]}
    repos = load(os.path.join(HERE, "repos_declared.json"))["repos"]
    apps = {os.path.basename(os.path.dirname(f)): load(f) for f in glob.glob(os.path.join(APPS, "a*_*", "build.json"))}
    host = next(p["label"] for p in load(os.path.join(HERE, "platforms.json"))["hosting_platforms"] if p["id"] == "github-pages")
    gone = retired_names()
    listed = lambda rows: [r for r in rows if r["name"] not in gone]
    doc = {"_warning": "DO NOT EDIT - generated by data/gen_webapps_decl.py", "host": host,
           "wasm": listed(wasm_rows(apps, load(a.builds)["builds"], projects, repos)),
           "js": listed(js_rows(load(a.pages)["repos"], web_frameworks(a.web), projects, repos))}
    with open(a.out, "w", encoding="utf-8") as f:
        json.dump(doc, f, indent=1, ensure_ascii=False)
        f.write("\n")
    print("webapps: %d wasm, %d js" % (len(doc["wasm"]), len(doc["js"])))


if __name__ == "__main__":
    main()
