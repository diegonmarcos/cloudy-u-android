# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-prebuild-lint.py ───
#!/usr/bin/env python3
"""cloud-android-prebuild-lint -- #2208 P1c stage A for the Android ship workflows: ktlint + detekt over the app and the shared
libs its workflow watches, in seconds, BEFORE the 20-60 minute build.

  prebuild-lint.py android --workflow 1_cicd/src/cicd/ship-cloud-mail.yml [--root R] [--update] [--ktlint BIN] [--detekt BIN]
  prebuild-lint.py dirs    --workflow W   (prints the directories a workflow scans)
  prebuild-lint.py all     every directory of every rolled-out ship workflow, strict (the daily ratchet: .github/workflows/prebuild-lint-ratchet.yml)
  --warn-stale  a stale baseline is a warning, not red (the ship lint job: a fix must not block a ship; the ratchet catches it)

WHAT IT CATCHES (what the compiler is too slow or too blind to say): Kotlin that does not parse, unused imports, and the
detekt rules of 1_cicd/src/data/lint/detekt.yml (coroutines, exceptions, potential bugs; no type resolution, so no gradle).
SCOPE the app's WORK_DIR plus every ab_cloud-libs-shared/libs/<lib> its `on: push: paths` watches (the lib-usage fan-out map
reaches the same set), main source sets only (build/, test/, androidTest/, testApp/ are skipped).
BASELINE 1_cicd/src/data/lint-baselines.json::android[<dir>][<tool:rule>] = count. Shrink-only: a count above its baseline
is a new finding (red); a count below it is stale (red: run --update and commit, so the ceiling follows the fix); a tool
that crashes is red. --update rewrites the entries of the scanned directories.
EXIT 0 ok - 1 findings or stale baseline or a crashed tool - 2 usage
"""
import json, os, re, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.join(HERE, "..", "data")
BASE = os.path.join(DATA, "lint-baselines.json")
EXCL_RE = re.compile(r"(^|/)(build|test|androidTest|testApp|\.gradle)(/|$)")
LIB = "ab_cloud-libs-shared/libs/"


def workflow_dirs(root, wf):
    if not os.path.isfile(os.path.join(root, wf)):
        raise SystemExit("FAIL: %s does not exist: a lint input (lint-fleet.json::rollout.android) names a deleted workflow, remove it there" % wf)
    txt = open(os.path.join(root, wf)).read()
    m = re.search(r"^  WORK_DIR: (\S+)", txt, re.M)
    dirs = [m.group(1)] if m else []
    for p in re.findall(r'^      - "([^"!][^"]*)"', txt, re.M):
        if p.startswith(LIB):
            d = LIB + p[len(LIB):].split("/")[0]
            if d not in dirs and os.path.isdir(os.path.join(root, d)):
                dirs.append(d)
    return [d for d in dirs if os.path.isdir(os.path.join(root, d))]


def kt_files(root, d):
    out = []
    for base, ds, fs in os.walk(os.path.join(root, d)):
        rel = os.path.relpath(base, root)
        ds[:] = [x for x in ds if not EXCL_RE.search(os.path.join(rel, x))]
        out += [os.path.join(rel, f) for f in fs if f.endswith((".kt", ".kts"))]
    return sorted(out)


def run_ktlint(root, d, files, binp):
    if not files:
        return {}
    cmd = [binp, "--editorconfig=" + os.path.join(DATA, "lint", "ktlint.editorconfig"), "--relative", "--reporter=plain"] + files
    r = subprocess.run(cmd, cwd=root, capture_output=True, text=True)
    if r.returncode not in (0, 1):
        raise SystemExit("ktlint crashed on %s (exit %d): %s" % (d, r.returncode, r.stderr[-400:]))
    cnt = {}
    for l in r.stdout.splitlines():
        m = re.match(r"^\S+:\d+:\d+: .*\((\S+)\)$", l)
        if m:
            k = "ktlint:" + m.group(1).replace("standard:", "")
        elif re.match(r"^\S+:\d+:\d+: ", l) or "Internal Error" in l or "Parse error" in l:
            k = "ktlint:parse-or-internal-error"
        else:
            continue
        cnt[k] = cnt.get(k, 0) + 1
    return cnt


def run_detekt(root, d, binp):
    rep = os.path.join(root, ".detekt-%s.txt" % os.path.basename(d))
    cmd = [binp, "--input", os.path.join(root, d), "--config", os.path.join(DATA, "lint", "detekt.yml"),
           "--excludes", "**/build/**,**/test/**,**/androidTest/**,**/testApp/**", "--report", "txt:" + rep]
    r = subprocess.run(cmd, cwd=root, capture_output=True, text=True)
    if r.returncode not in (0, 1) or not os.path.exists(rep):
        raise SystemExit("detekt crashed on %s (exit %d): %s" % (d, r.returncode, (r.stdout + r.stderr)[-400:]))
    cnt = {}
    for l in open(rep).read().splitlines():
        m = re.match(r"^(\w+) - ", l)
        if m:
            cnt["detekt:" + m.group(1)] = cnt.get("detekt:" + m.group(1), 0) + 1
    os.remove(rep)
    return cnt


def main(a):
    if not a or a[0] not in ("android", "dirs", "all"):
        print(__doc__)
        return 2
    opt = {}
    flags = set()
    i = 1
    while i < len(a):
        if a[i] in ("--update", "--warn-stale"):
            flags.add(a[i][2:]); i += 1
        else:
            opt[a[i]] = a[i + 1]; i += 2
    root = os.path.abspath(opt.get("--root", "."))
    wf = opt.get("--workflow")
    if a[0] == "all":
        # every directory of every rolled-out ship workflow, once (the daily ratchet)
        dirs = []
        for w in json.load(open(os.path.join(DATA, "lint-fleet.json")))["rollout"]["android"]:
            dirs += [d for d in workflow_dirs(root, "1_cicd/src/cicd/" + w) if d not in dirs]
    elif not wf:
        print(__doc__); return 2
    else:
        dirs = workflow_dirs(root, wf)
    if a[0] == "dirs":
        print("\n".join(dirs)); return 0
    base = json.load(open(BASE)) if os.path.exists(BASE) else {"android": {}}
    bad = []
    for d in dirs:
        files = kt_files(root, d)
        cnt = run_ktlint(root, d, files, opt.get("--ktlint", "ktlint"))
        cnt.update(run_detekt(root, d, opt.get("--detekt", "detekt")))
        if "update" in flags:
            base["android"][d] = dict(sorted(cnt.items()))
            continue
        b = base["android"].get(d)
        if b is None:
            bad.append("%s: no baseline entry (run --update and commit lint-baselines.json)" % d)
            continue
        for k in sorted(set(cnt) | set(b)):
            n, c = cnt.get(k, 0), b.get(k, 0)
            if n > c:
                bad.append("%s: %d new %s finding(s) over the baseline %d" % (d, n - c, k, c))
            elif n < c and "warn-stale" in flags:
                print("::warning::%s: baseline %d for %s is stale, now %d: run --update (the daily ratchet fails on it)" % (d, c, k, n))
            elif n < c:
                bad.append("%s: baseline %d for %s is stale, now %d: run --update (baselines only shrink)" % (d, c, k, n))
        print("scanned %s: %d kotlin files, %d findings, baseline %d" % (d, len(files), sum(cnt.values()), sum(b.values())))
    if "update" in flags:
        json.dump(base, open(BASE, "w"), indent=1, sort_keys=True)
        open(BASE, "a").write("\n")
        print("baseline updated for %d director(ies)" % len(dirs)); return 0
    for b in bad:
        print("FAIL", b)
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
