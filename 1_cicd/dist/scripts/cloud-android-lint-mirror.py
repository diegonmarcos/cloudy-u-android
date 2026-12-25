# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-lint-mirror.py ───
#!/usr/bin/env python3
"""cloud-android-lint-mirror -- #2208 P1c: the other repos carry a COPY of the lint coverage guard, generated from here.

  cloud-android-lint-mirror.py sync  [--clones DIR]   write, into each local clone named in lint-fleet.json::mirror, the byte-equal
                                                        guard script and that repo's slice of lint-fleet.json
  cloud-android-lint-mirror.py check [--clones DIR]   exit 1 when a clone's copy differs (the repo's own CI runs the guard's
                                                        `drift` mode against cloudy-u-android main)

The slice carries the shared declaration keys (guard SHARED_KEYS) plus that repo's lint_pending, ceiling and actionlint baseline.
Never edit a mirrored copy: edit the source here and sync.
"""
import json, os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(HERE, "cloud-android-lint-coverage-guard.py")
DATA = os.path.join(HERE, "..", "data", "lint-fleet.json")
SHARED = ["gate_job_re", "not_build_workflow_re", "build_markers", "build_job_id_re", "inline_lint_markers", "stacks", "scan_include"]


def slice_for(cfg, repo):
    d = {"_doc": "MIRRORED from cloudy-u-android 1_cicd/src/data/lint-fleet.json by cloud-android-lint-mirror.py sync (#2208 P1c): the shared declaration keys plus this repo's own slice. Edit the source there, never this copy."}
    for k in SHARED:
        d[k] = cfg[k]
    d["lint_pending"] = {repo: cfg["lint_pending"].get(repo, [])}
    d["lint_pending_ceiling"] = {repo: cfg["lint_pending_ceiling"].get(repo, 0)}
    d["actionlint_baseline"] = {k: v for k, v in cfg["actionlint_baseline"].items() if k.startswith(repo + "|")}
    d["shellcheck_baseline"] = {}
    d["rollout"] = {"android": []}
    return d


def main(a):
    if not a or a[0] not in ("sync", "check"):
        print(__doc__); return 2
    clones = a[a.index("--clones") + 1] if "--clones" in a else "/home/user"
    cfg = json.load(open(DATA))
    bad = 0
    for repo, m in sorted(cfg["mirror"].items()):
        dest = m["dest"]
        base = os.path.join(clones, repo, dest)
        if not os.path.isdir(os.path.join(clones, repo)):
            print("skip %s: no clone at %s" % (repo, clones)); continue
        want = {"cloud-android-lint-coverage-guard.py": open(SRC, "rb").read(),
                "cloud_ci_fetch.py": open(os.path.join(HERE, "cloud_ci_fetch.py"), "rb").read(),
                "lint-fleet.json": (json.dumps(slice_for(cfg, repo), indent=1, sort_keys=True) + "\n").encode()}
        tmpl = open(os.path.join(HERE, "..", "templates", "meta-lint-mirror.yml.in")).read()
        tax = json.load(open(os.path.join(HERE, "..", "data", "ci-taxonomy.json")))
        sl = {"_doc": "MIRRORED slice of cloudy-u-android 1_cicd/src/data/ci-taxonomy.json by cloud-android-lint-mirror.py sync (#2210). Edit the source there, never this copy.",
              "groups": tax["groups"], "workflows": {repo: tax["workflows"].get(repo, {})}}
        if tax.get("apps", {}).get(repo):
            sl["apps"] = {repo: tax["apps"][repo]}
        if repo == "cloudy-u-containers":
            sl["dagu"] = tax["dagu"]
        want["ci-taxonomy.json"] = (json.dumps(sl, indent=1, sort_keys=True, ensure_ascii=False) + "\n").encode()
        files = {os.path.join(base, n): d for n, d in want.items()}
        files[os.path.join(clones, repo, m["workflow"])] = tmpl.replace("@@REPO@@", repo).replace("@@DEST@@", dest).encode()
        for p, data in files.items():
            name = os.path.relpath(p, os.path.join(clones, repo)); dest = ""
            cur = open(p, "rb").read() if os.path.exists(p) else None
            if cur == data:
                continue
            if a[0] == "check":
                print("DIFF %s/%s" % (repo, name)); bad = 1
            else:
                os.makedirs(os.path.dirname(p), exist_ok=True); open(p, "wb").write(data); print("wrote %s/%s" % (repo, name))
    # #2443 repos without the mirrored lint carry the fetch helper alone
    for repo, dest in sorted(cfg.get("fetch_mirror", {}).items()):
        if not os.path.isdir(os.path.join(clones, repo)):
            print("skip %s: no clone at %s" % (repo, clones)); continue
        p, data = os.path.join(clones, repo, dest, "cloud_ci_fetch.py"), open(os.path.join(HERE, "cloud_ci_fetch.py"), "rb").read()
        if os.path.exists(p) and open(p, "rb").read() == data:
            continue
        if a[0] == "check":
            print("DIFF %s/%s/cloud_ci_fetch.py" % (repo, dest)); bad = 1
        else:
            os.makedirs(os.path.dirname(p), exist_ok=True); open(p, "wb").write(data); print("wrote %s/%s/cloud_ci_fetch.py" % (repo, dest))
    return bad


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
