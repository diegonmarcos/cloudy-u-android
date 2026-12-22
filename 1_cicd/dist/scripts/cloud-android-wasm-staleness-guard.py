# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-wasm-staleness-guard.py ───
#!/usr/bin/env python3
"""cloud-android-wasm-staleness-guard -- #2203: a published Cloud-<App>.wasm.zip is never older than its sources.

Each declared wasm page (build.json web.kind wasm, or a web block with a dir and no kind) ships by
1_cicd/src/cicd/ship-<name>-wasm.yml, which runs when its trigger paths change and stamps the release
asset's <asset>.source sidecar with the 40-hex commit the bytes were built from (line 2).

  S1  the sidecar exists for every declared wasm page (a page never published is stale)
  S2  its commit is a commit of this repository
  S3  the newest commit touching the workflow's trigger paths (#2216: for a shared app, the inputs its own ship builds the wasm from,
      cloud-android-web-root.py inputs) is the sidecar commit or one of its
      ancestors; otherwise the page trails the app. A commit younger than --grace-minutes is given
      the time its own ship run needs.

USAGE  cloud-android-wasm-staleness-guard.py [--root R] [--sidecars DIR] [--grace-minutes N] [--tag latest]
       --sidecars DIR reads DIR/<asset>.source instead of the release (the test uses it)
EXIT   0 fresh - 1 stale
"""
import argparse, glob, json, os, re, subprocess, sys, time


def git(root, *a):
    return subprocess.run(["git", "-C", root, *a], capture_output=True, text=True)


def trigger_paths(text):
    m = re.search(r"^  push:\n(?:.*\n)*?    paths:\n((?:      - .*\n)+)", text, re.M)
    return [re.sub(r'^\s*-\s*"?(.*?)"?\s*$', r"\1", l) for l in m.group(1).splitlines()] if m else []


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=os.getcwd())
    ap.add_argument("--sidecars")
    ap.add_argument("--grace-minutes", type=int, default=90)
    ap.add_argument("--tag", default="latest")
    a = ap.parse_args()
    root = os.path.abspath(a.root)
    sidecars = a.sidecars
    if not sidecars:
        sidecars = os.path.join(os.environ.get("RUNNER_TEMP", "/tmp"), "wasm-sidecars")
        os.makedirs(sidecars, exist_ok=True)
        r = subprocess.run(["gh", "release", "download", a.tag, "--pattern", "*.wasm.zip.source", "--dir", sidecars, "--clobber"], cwd=root)
        if r.returncode:
            print("FAIL S1 cannot download the sidecars of release %s" % a.tag); return 1
    bad, n = [], 0
    for bj in sorted(glob.glob(os.path.join(root, "*", "build.json"))):
        cfg = json.load(open(bj)); web = cfg.get("web")
        if not isinstance(web, dict) or (web.get("kind") or ("wasm" if web.get("dir") else None)) != "wasm":
            continue
        app, name = os.path.basename(os.path.dirname(bj)), cfg["name"]
        wf = os.path.join(root, "1_cicd/src/cicd/ship-%s-wasm.yml" % name)
        if web.get("shared") is True:
            # #2216 a shared app's wasm is built by its own ship (WASM-MANAGED) from what cloud-android-web-root.py inputs lists: the same
            # paths its publish gate hashes, so "newer than the sidecar" means exactly "the wasm trails the commit its APK was built from".
            r = subprocess.run([sys.executable, os.path.join(root, "1_cicd/src/scripts/cloud-android-web-root.py"), "inputs", app], capture_output=True, text=True)
            paths = r.stdout.split() if r.returncode == 0 else []
            wf = os.path.join(root, "1_cicd/src/cicd/ship-%s.yml" % name)
        else:
            paths = trigger_paths(open(wf).read()) if os.path.isfile(wf) else []
        if not paths:
            bad.append("S3 %s: no trigger paths in %s" % (app, os.path.relpath(wf, root))); continue
        n += 1
        side = os.path.join(sidecars, web["gh_asset"] + ".source")
        if not os.path.isfile(side):
            bad.append("S1 %s: %s.source is not on the release (never published)" % (app, web["gh_asset"])); continue
        lines = open(side).read().split("\n")
        built = lines[1].strip() if len(lines) > 1 else ""
        if not re.fullmatch(r"[0-9a-f]{40}", built) or git(root, "cat-file", "-e", built + "^{commit}").returncode:
            bad.append("S2 %s: sidecar line 2 %r is not a commit of this repository" % (app, built)); continue
        last = git(root, "log", "-1", "--format=%H %ct", "--", *[":(glob)" + p for p in paths]).stdout.split()
        if not last:
            continue
        sha, ct = last[0], int(last[1])
        if git(root, "merge-base", "--is-ancestor", sha, built).returncode == 0:
            continue
        if time.time() - ct < a.grace_minutes * 60:
            print("wait   %s: %s is younger than %d min, its ship run is due" % (app, sha[:10], a.grace_minutes)); continue
        bad.append("S3 %s: published from %s, but %s touched its trigger paths after it" % (app, built[:10], sha[:10]))
    for b in bad:
        print("FAIL " + b)
    print("wasm staleness: %d page(s) checked, %d stale" % (n, len(bad)))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
