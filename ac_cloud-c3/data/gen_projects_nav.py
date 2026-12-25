#!/usr/bin/env python3
"""#2047 Generate the page tree of Cloud C3's Projects tab (build.json ui.sections[id=projects].pages) from ONE source.

The top two rows ARE Cloud Me > Proj, since #2048 the Projects row of Cloud Me > Lnktree: ../ac_cloud-me/build.json
ui.sections[id=lnktree] group `projects`, its pj-* pages (Home | Repos | Unix | CG | Capital | Hardtech | Wiki |
Projects | 42 and every project leaf, same order, labels, emoji, separators), read here and never retyped; only the ids take the
`id_prefix` so they do not collide with the Containers tab's own project page ids (pj-*). Each project's README entry is Cloud Me's own page
file (../ac_cloud-me/data/ui/lnktree/<group>/<leaf>.json, data/ui/proj before #2048: url, repo, views; the #1932 viewer). Under each project the pages of
ui.projects_nav.project_pages (README | Docs | Services); under Services one page per service: the services ui.projects_nav.declared_services
lists for a project (Cloudy: the former Services tab, same ids), else one service per cloudy-u-containers stack (containers_declared.json `dir`)
of the project's containers (data/container_projects.json rules); every service has ui.projects_nav.service_pages (Docs | Containers ->
Table | Graphic), and ui.projects_nav.attach adds declared pages to a service (Mail: Mail-Topo, the former Ops > Mail).

  python3 data/gen_projects_nav.py          rewrite the generated `pages` of the projects section in build.json
  python3 data/gen_projects_nav.py --check  exit 1 when build.json differs from what the sources produce (test/test-c3-projects-2047.sh)

Deterministic; no network; reads only the files named above.
"""
import json, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.dirname(HERE)
BUILD = os.path.join(APP, "build.json")
BEGIN = '"pages_generated_by": "data/gen_projects_nav.py",'


def load(p):
    with open(p, encoding="utf-8") as f:
        return json.load(f)


def project_of(cp, c):
    """data/container_projects.json: name_overrides, then the first folder_prefix / name_prefix match, then `default`."""
    o = (cp.get("name_overrides") or {}).get(c["name"])
    if o:
        return o
    for p in cp["projects"]:
        if any((c.get("dir") or "").startswith(f) for f in p.get("folder_prefix") or []) or any(c["name"].startswith(n) for n in p.get("name_prefix") or []):
            return p["id"]
    return cp["default"]


def stack_label(d):
    return d.split("_", 1)[1] if "_" in d else d


def source_pages(me_build, tpl):
    """The Cloud Me pages the Projects tree mirrors: ui.projects_nav.source names the section and, since #2048 moved Proj into Lnktree,
    the group (row) of that section whose pages are taken, in the group's order, keeping only the project pages (ids with the
    id_prefix `from`, pj-: the row's registry area trees lt-area-* were never Proj pages). Without a group: every page of the section."""
    s = tpl["source"]
    sec = next(x for x in me_build["ui"]["sections"] if x["id"] == s["section"])
    if not s.get("group"):
        return [override(p, tpl) for p in sec["pages"]]
    by = {p["id"]: p for p in sec["pages"]}
    ids = next(g for g in sec.get("groups") or [] if g["id"] == s["group"])["pages"]
    frm = tpl["id_prefix"]["from"]
    return [override(by[i], tpl) for i in ids if i.startswith(frm)]


def override(area, tpl):
    """#2276 ui.projects_nav.area_overrides: an area's projects in the declared order, each entry overlaid on Cloud Me's page of that
    id (or added), then every Cloud Me project the declaration does not list."""
    decl = (tpl.get("area_overrides") or {}).get(area["id"])
    if not decl:
        return area
    have = {p["id"]: p for p in area.get("pages") or []}
    listed = [dict(have.get(e["id"], {}), **e) for e in decl]
    ids = {e["id"] for e in decl}
    return dict(area, pages=listed + [p for p in area.get("pages") or [] if p["id"] not in ids])


def build(app=APP, me=None):
    me = me or os.path.normpath(os.path.join(app, "..", "ac_cloud-me"))
    bj = load(os.path.join(app, "build.json"))
    tpl = bj["ui"]["projects_nav"]
    src = source_pages(load(os.path.join(me, "build.json")), tpl)
    cp = load(os.path.join(app, "data", "container_projects.json"))
    cd = load(os.path.join(app, "data", "containers_declared.json"))["containers"]
    frm, to = tpl["id_prefix"]["from"], tpl["id_prefix"]["to"]
    rid = lambda i: to + i[len(frm):] if i.startswith(frm) else to + i
    stacks = {}
    for c in cd:
        stacks.setdefault(project_of(cp, c), {}).setdefault(c.get("dir") or c["name"], []).append(c["name"])
    keep = tpl.get("keep_keys") or ["label", "icon", "separator_before", "emoji_only"]
    # #2182 Projects > Docs > Home is Cloud Me's Projects Home (libs:proj-home): the Linktree banner of each main category is read from Cloud Me's own table
    # (data/web/me-proj-emoji.json) and declared on that page as `banner_url` (#2436 the files themselves ride in the APK, app/build.gradle; the url is the fallback)
    banners = (load(os.path.join(me, "data", "web", "me-proj-emoji.json")).get("banners") or {})
    banner = lambda pid: {"banner_url": banners[pid]["url"]} if pid in banners and banners[pid].get("url") else {}

    def pages_of(spec, base, extra=None):
        out = []
        for q in spec:
            pid = f"{base}_{q['id']}"
            n = {"id": pid, "label": q["label"], "icon": q["icon"]}
            if q.get("kind"):
                n["kind"] = q["kind"]
            n.update(extra or {})
            if q.get("pages"):
                n["pages"] = pages_of(q["pages"], pid, extra)
            out.append(n)
        return out

    def service(proj, s):
        n = {"id": s["id"], "label": s["label"], "icon": s.get("icon") or tpl["service_icon"], "project": proj}
        for k in ("nav_view", "names", "link", "stack", "group", "separator_before", "select"):
            if k in s:
                n[k] = s[k]
        if "tile_icon" in s:
            n["tile_icon"] = s["tile_icon"]
        sel = {k: s[k] for k in ("nav_view", "names") if k in s}
        kids = [] if s.get("link") and not s.get("nav_view") and not s.get("names") else pages_of(tpl["service_pages"], s["id"], dict(sel, project=proj))
        if s.get("link"):
            kids.append({"id": s["id"] + "_link", "label": s.get("link_label") or tpl["link_label"], "icon": n["icon"], "kind": "link", "link": s["link"]})
        kids += [dict(a) for a in (tpl.get("attach") or {}).get(s["id"], [])]
        # #2436 `services`: a service declared UNDER this one (Notify under Obsv), with its own row icon; `select` as above
        for c in s.get("services", []):
            c = dict(c, tile_icon=tpl["row_icons"].get(c["id"], tpl["row_icons"]["default"]))
            kids.append(service(proj, selected(proj, c)))
        n["pages"] = kids
        return n

    def selected(proj, s):
        """#2219 a service that selects its containers by what they declare (never a name list typed here): the project's containers of that category (or folder)."""
        s = dict(s)
        sel = s.pop("select", None)
        if sel:
            s["names"] = sorted(c["name"] for c in cd if project_of(cp, c) == proj and all(c.get(k) == v for k, v in sel.items()))
            s["select"] = sel
        return s

    def services(proj, leaf_id):
        decl = (tpl.get("declared_services") or {}).get(proj)
        if decl is not None:
            return [service(proj, selected(proj, s)) for s in decl]
        out = [service(proj, s) for s in (tpl.get("extra_services") or {}).get(proj, [])]   # #2270 declared before the stacks
        for d, names in sorted((stacks.get(proj) or {}).items()):
            sid = f"{leaf_id}_svc_{re.sub(r'[^A-Za-z0-9-]+', '-', d).strip('-').lower()}"
            node = service(proj, {"id": sid, "label": stack_label(d), "names": sorted(names), "stack": d})
            short = (tpl.get("service_labels") or {}).get(sid)
            if short:   # #2270 the name under the Home icon; the page keeps its own label
                node["short_label"] = short
            out.append(node)
        return out

    def leaf(path, p):
        pid = rid(p["id"])
        n = {"id": pid}
        n.update({k: p[k] for k in keep if k in p})
        if not path:   # a top page with no project under it: Home, Repos
            n["kind"] = (tpl.get("top_kinds") or {}).get(p["id"], "")
            n.update(banner(p["id"]))
            return n
        proj = p["id"]
        pf = os.path.join(me, tpl["source"]["page_files"], *path, p["id"] + ".json")
        readme = p.get("readme") or {}
        if os.path.exists(pf):
            b = load(pf)[0]
            readme = {k: b[k] for k in ("url", "repo", "views", "link") if k in b}
        n["project"] = proj
        # #2219 a project is `Docs | <its services listed directly>`: Docs holds the README, the Declaration, Topology, Table and the declaration of every service (and,
        # for a service that is not in the row, all of its pages); a service in the row keeps only its Containers (Table | Graphic)
        svcs = services(proj, pid)
        row_ids = (tpl.get("row_services") or {}).get(proj)
        row_nodes, docs_services = [], []
        for sv in svcs:
            if row_ids is None or sv["id"] in row_ids:
                d = next((k for k in sv["pages"] if k["id"] == sv["id"] + "_docs"), None)
                if d is not None:
                    docs_services.append(dict(d, label=sv["label"], icon=sv["icon"]))
                ri = tpl["row_icons"]   # #2320 the declared icon of the row entry
                row_nodes.append(dict(sv, tile_icon=ri.get(sv["id"], ri["default"]), pages=[k for k in sv["pages"] if d is None or k["id"] != d["id"]]))
            else:
                docs_services.append(sv)
        if row_ids is not None:   # the row lists the declared ones in the template's order
            row_nodes.sort(key=lambda x: row_ids.index(x["id"]))
        docs = tpl["docs_page"]
        did = f"{pid}_{docs['id']}"
        dkids = []
        for q in docs["pages"]:
            qid = f"{pid}_{q['top_id']}" if q.get("top_id") else f"{did}_{q['id']}"
            k = {"id": qid, "label": q["label"], "icon": q["icon"], "project": proj}
            if q.get("kind"):
                k["kind"] = q["kind"]
            if q.get("kind") == "readme":
                k["readme"] = readme
            if q.get("kind") == "services":
                k.pop("kind")
                k["id"] = f"{did}_services"
                k["pages"] = docs_services if docs_services else [{"id": k["id"] + "_none", "label": tpl["no_services_label"], "icon": q["icon"], "kind": "no_services", "project": proj}]
            dkids.append(k)
        n["pages"] = [{"id": did, "label": docs["label"], "icon": docs["icon"], "project": proj, "pages": dkids}] + row_nodes
        return n

    # #2219 the rows: Docs (Home | Repos | Table), then ONE ROW PER AREA (Unix, CG, Capital, Hardtech, Wiki, Projects, 42) whose pages are that area's projects; an area is no page of its own
    # any more. The row definitions are kept on build.groups for render() (the `groups` of the section), the pages are flat.
    pages, groups, top = [], [], []
    for p in src:
        if p.get("pages"):
            g = {"id": rid(p["id"])}
            g.update({k: p[k] for k in keep if k in p if k not in ("separator_before",)})
            g.update(banner(p["id"]))
            kids = [leaf(path, q) for path in [[p["id"]]] for q in p["pages"]]
            for q in kids:
                q["area"] = g["id"]
            g["pages"] = [q["id"] for q in kids]
            groups.append(g)
            pages += kids
        else:
            top.append(leaf([], p))
    row = tpl["docs_row"]   # #2250 the first row is Docs: Cloud Me's Home | Repos, then the pages the template adds (Table)
    top += [dict(x) for x in row["extra"]]
    build.groups = [{"id": "home", "label": row["label"], "icon": "ic_link_tile", "pages": [q["id"] for q in top]}] + groups
    # #2219 the Apps pages (the former Containers tab) are the hidden `apps` section's own declaration (Obsv > Health hosts them), not this tree's
    return top + pages


def emit(nodes, ind):
    """One node per line, children nested, so a diff of the generated tree reads page by page."""
    out = []
    for i, n in enumerate(nodes):
        tail = "," if i < len(nodes) - 1 else ""
        flat = {k: v for k, v in n.items() if k != "pages"}
        head = json.dumps(flat, ensure_ascii=False)
        if n.get("pages"):
            out.append(" " * ind + head[:-1] + ', "pages": [')
            out += emit(n["pages"], ind + 2)
            out.append(" " * ind + "]}" + tail)
        else:
            out.append(" " * ind + head + tail)
    return out


def docs_group(text, i, pages):
    """#2219 the Docs rows of the section's `groups` are GENERATED, one per row (Home, then one per area): the lines marked `"gen": "projects"` (the first run replaces the former
    single Docs row), so a project can never be missing from its row. The Apps rows (`apps_proj`, `apps_host`) are declared, not generated."""
    lines = text[:i].split("\n")
    idx = [k for k, l in enumerate(lines) if '"gen": "projects"' in l or l.lstrip().startswith('{"id": "docs", "label": "Docs"')]
    if not idx:
        return text
    ind = lines[idx[0]][:len(lines[idx[0]]) - len(lines[idx[0]].lstrip())]
    new = []
    for n, g in enumerate(build.groups):
        o = {k: g[k] for k in ("id", "label", "icon", "emoji_only", "banner_url") if k in g}
        o["gen"] = "projects"
        o["pages"] = g["pages"]
        new.append(ind + json.dumps(o, ensure_ascii=False) + ("," if n < len(build.groups) - 1 else ""))
    return "\n".join(lines[:idx[0]] + new + lines[idx[-1] + 1:]) + text[i:]


def render(text, pages):
    """Replace the generated `pages` of the projects section (the array after BEGIN) in build.json's text, and the Docs row of its `groups`."""
    text = docs_group(text, text.index(BEGIN), pages)
    i = text.index(BEGIN)
    j = text.index('"pages": [', i)
    line_start = text.rfind("\n", 0, j) + 1
    ind = j - line_start
    # the generated array ends at the first line that is exactly `<ind spaces>]` after j
    end = text.index("\n" + " " * ind + "]", j)
    body = "\n".join(emit(pages, ind + 2))
    return text[:j] + '"pages": [\n' + body + text[end:]


def main():
    pages = build()
    text = open(BUILD, encoding="utf-8").read()
    new = render(text, pages)
    json.loads(new)
    if "--check" in sys.argv:
        if new != text:
            print("build.json ui.sections[projects].pages is stale against ac_cloud-me/build.json ui.sections[proj] / the C3 declarations: run python3 data/gen_projects_nav.py")
            sys.exit(1)
        print("projects nav: current (%d top pages)" % len(pages))
        return
    open(BUILD, "w", encoding="utf-8").write(new)
    print("wrote build.json ui.sections[projects].pages (%d top pages)" % len(pages))


if __name__ == "__main__":
    main()
