# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-pages-catalogue.py ───
#!/usr/bin/env python3
"""#2402 The catalogue of the owner's published GitHub Pages sites: Cloud Browser > Cloudy > GH Pages reads it at runtime and bakes
the same file as its fallback (ac_cloud-browser/data/pages-catalogue.json).

PUBLIC REPOSITORIES ONLY: the listing is the public one, no private token is used, and the catalogue names no repository the public
listing does not name (the free plan publishes Pages from public repositories only). Every public repository with Pages is one entry;
the curated lists (diegonmarcos.github.io's front-topology.json, front-html's repos-pages.json and pages.json, the app's
gh_site.extra / folder_repo / topology_labels, the declared repos, the repos registry's project and family) add published folders,
titles and categories. The run fails when the catalogue does not hold every public Pages repository, or names a non-public one.

Usage: cloud-android-pages-catalogue.py ROOT OUT.json    (GH_TOKEN optional: only raises the API rate limit)
       cloud-android-pages-catalogue.py --selftest       (no network)
"""
import json, os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from cloud_ci_fetch import ci_fetch

OWNER = "diegonmarcos"
RAW = "https://raw.githubusercontent.com/" + OWNER + "/"
TOPOLOGY = RAW + "diegonmarcos.github.io/main/1_front-configs/dist/front-topology.json"
REPOS_PAGES = RAW + "_front-html___/main/repos-pages.json"
LISTED = RAW + "_front-html___/main/pages.json"
OTHER = "Other"


def public_only(repos):
    """The listing's public repositories, by name. Anything not explicitly public is dropped."""
    return {r["name"]: r for r in repos if r.get("private") is False}


def merge(public, pages, topology, repos_pages, listed, site, registry, declared_repos):
    """public: names of the public repositories; pages: [{repo, url}] of those with Pages. One site per address, first source titles it."""
    base = site["base"].rstrip("/")
    categories = {r["name"]: " ".join(dict.fromkeys(x for x in (r.get("project"), r.get("family")) if x and x != "\u2014"))
                  for r in registry["repos"] if r["name"] in public}
    declared, labels = site.get("folder_repo", {}), site.get("topology_labels", {})
    folder_of = lambda u: u[len(base):].strip("/") if u.startswith(base) else None
    own_url = {p["url"].rstrip("/"): p["repo"] for p in pages}
    hidden = private_names(public, repos_pages, registry, declared_repos)
    owner = {}
    for r in repos_pages.get("repos", []):
        for o in r.get("overlay_pages", []):
            owner[o.get("folder", "")] = r["name"]
    out = {}

    def add(url, name, repo="", topology_category=""):
        key = (url or "").rstrip("/")
        if not key.startswith("http") or key in out:
            return
        folder = folder_of(key)
        r = own_url.get(key) or ((declared.get(folder) or owner.get(folder) or "") if folder is not None else "") or repo
        r = r if r in public else ""
        if not name or name in hidden:
            name = r or key.rsplit("/", 1)[-1]
        if name in hidden:
            return
        category = categories.get(r) or labels.get(topology_category) or topology_category or OTHER
        out[key] = {"url": key, "name": name, "repo": r, "category": category, "repo_site": key in own_url}

    for p in topology.get("projects", []):
        dn = (p.get("deploy_name") or "").strip("/")
        if dn:
            add("%s/%s" % (base, dn), p.get("name") or dn, topology_category=p.get("category") or "")
    for r in repos_pages.get("repos", []):
        for o in r.get("overlay_pages", []):
            add(o.get("url"), o.get("folder"), r["name"])
        if r["name"] in public:
            add(r.get("pages_url"), r["name"], r["name"])
    for e in site.get("extra", []):
        add("%s/%s" % (base, e.get("folder", "")), e.get("name"))
    for p in listed.get("pages", []):
        if p.get("public", True) and p.get("repo") in public:
            add(p.get("url"), p.get("repo"), p.get("repo"))
    for r in declared_repos.get("repos", []):
        if r.get("name") in public:
            add(r.get("pages_url"), r.get("name"), r.get("name"))
    for p in pages:
        add(p["url"], p["repo"], p["repo"])
    return sorted(out.values(), key=lambda s: (s["category"].lower(), s["name"].lower(), s["url"]))


def private_names(public, repos_pages, registry, declared_repos):
    """Every repository name a curated list mentions that the public listing does not."""
    mentioned = [r.get("name") for src in (repos_pages, registry, declared_repos) for r in src.get("repos", [])]
    return {n for n in mentioned if n and n not in public}


def check(public, pages, sites, hidden=()):
    """Every public Pages repository is in the catalogue under its own address, and no non-public repository name is in it."""
    have = {s["url"] for s in sites if s["repo_site"]}
    missing = sorted(p["repo"] for p in pages if p["url"].rstrip("/") not in have)
    if missing or len(have) != len(pages):
        raise SystemExit("pages catalogue: %d public Pages repositories, %d in the catalogue; missing: %s" % (len(pages), len(have), missing))
    leaked = [s["url"] for s in sites if (s["repo"] and s["repo"] not in public) or s["name"] in hidden or s["repo"] in hidden]
    if leaked:
        raise SystemExit("pages catalogue: %d entries name a repository that is not public; nothing written" % len(leaked))


def get(url, token=None):
    headers = {"User-Agent": "pages-catalogue"}
    if token:
        headers.update({"Authorization": "Bearer " + token, "Accept": "application/vnd.github+json"})
    return json.loads(ci_fetch(url, headers))


def default_url(name):
    """Where GitHub serves a repository's Pages (a custom domain answers this address with a redirect)."""
    root = OWNER + ".github.io"
    return "https://%s/" % root if name.lower() == root else "https://%s/%s/" % (root, name)


def api_public(token):
    repos, page = [], 1
    while True:
        batch = get("https://api.github.com/users/%s/repos?type=owner&per_page=100&page=%d" % (OWNER, page), token)
        repos += batch
        if len(batch) < 100:
            break
        page += 1
    public = public_only(repos)
    pages = []
    for name, r in sorted(public.items()):
        if not r.get("has_pages"):
            continue
        try:
            url = get("https://api.github.com/repos/%s/%s/pages" % (OWNER, name), token)["html_url"]
        except SystemExit:  # cloud_ci_fetch.FetchError
            url = default_url(name)   # another repository's Pages settings are not readable with this token
        pages.append({"repo": name, "url": url})
    return set(public), pages


def selftest():
    listing = [{"name": "me.github.io", "private": False}, {"name": "lib", "private": False}, {"name": "secret", "private": True}, {"name": "unsaid"}]
    public = set(public_only(listing))
    assert public == {"me.github.io", "lib"}, "a repository not marked public entered the listing"
    pages = [{"repo": "me.github.io", "url": "https://me.github.io/"}, {"repo": "lib", "url": "https://me.github.io/lib/"}]
    site = {"base": "https://me.github.io/", "extra": [{"folder": "x", "name": "X"}], "folder_repo": {"x": "lib", "s": "secret"}, "topology_labels": {"c": "Label"}}
    registry = {"repos": [{"name": "lib", "project": "P", "family": "F"}, {"name": "secret", "project": "Hidden", "family": "H"}]}
    topology = {"projects": [{"name": "Topo", "deploy_name": "t", "category": "c"}, {"name": "secret", "deploy_name": "s", "category": "c"}, {"name": "unpublished"}]}
    repos_pages = {"repos": [{"name": "lib", "overlay_pages": [{"folder": "o", "url": "https://me.github.io/o/"}]},
                             {"name": "secret", "pages_url": "https://me.github.io/secret/"}]}
    listed = {"pages": [{"repo": "lib", "url": "https://me.github.io/l/"}, {"repo": "secret", "url": "https://me.github.io/z/"},
                        {"repo": "lib", "url": "https://me.github.io/no/", "public": False}]}
    declared = {"repos": [{"name": "secret", "pages_url": "https://me.github.io/d/"}]}
    hidden = private_names(public, repos_pages, registry, declared)
    sites = merge(public, pages, topology, repos_pages, listed, site, registry, declared)
    by = {s["url"]: s for s in sites}
    assert sorted(by) == ["https://me.github.io" + p for p in ("", "/l", "/lib", "/o", "/s", "/t", "/x")], sorted(by)
    assert by["https://me.github.io/t"]["category"] == "Label" and by["https://me.github.io/x"]["category"] == "P F"
    assert by["https://me.github.io/s"]["name"] == "s" and by["https://me.github.io/s"]["repo"] == ""
    assert "secret" not in json.dumps(sites) and "Hidden" not in json.dumps(sites), sites
    check(public, pages, sites, hidden)
    mutants = [([s for s in sites if not (s["repo"] == "lib" and s["repo_site"])], "a dropped Pages repository"),
               (sites + [dict(by["https://me.github.io/o"], repo="secret")], "a private repository as owner"),
               (sites + [dict(by["https://me.github.io/o"], name="secret")], "a private repository as title")]
    for broken, what in mutants:
        try:
            check(public, pages, broken, hidden)
        except SystemExit:
            continue
        raise AssertionError(what + " went unnoticed")
    print("pages-catalogue selftest: ok")


if __name__ == "__main__":
    if sys.argv[1:] == ["--selftest"]:
        selftest()
        sys.exit(0)
    root, out = sys.argv[1], sys.argv[2]
    load = lambda p: json.load(open(os.path.join(root, p), encoding="utf-8"))
    public, pages = api_public(os.environ.get("GH_TOKEN", ""))
    repos_pages, registry, declared = get(REPOS_PAGES), load("ab_cloud-libs-shared/libs/repos/repos-github.sot.json"), load("ac_cloud-c3/data/repos_declared.json")
    sites = merge(public, pages, get(TOPOLOGY), repos_pages, get(LISTED), load("ac_cloud-browser/build.json")["ui"]["cloudy"]["gh_site"], registry, declared)
    check(public, pages, sites, private_names(public, repos_pages, registry, declared))
    os.makedirs(os.path.dirname(out), exist_ok=True)
    with open(out, "w", encoding="utf-8") as f:
        json.dump({"_warning": "GENERATED by .github/workflows/pages-catalogue.yml - do not hand-edit. Public repositories only.",
                   "pages_repos": len(pages), "sites": sites}, f, indent=1, ensure_ascii=False)
        f.write("\n")
    print("pages catalogue: %d sites, %d public Pages repositories" % (len(sites), len(pages)))
