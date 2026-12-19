# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-prebuild-lint-workflow.py ───
#!/usr/bin/env python3
"""cloud-android-prebuild-lint-workflow -- #2208 P1c: the pre-build lint of a workflow whose build has no source language of its own
(Go/OCaml engines built from upstream, shell and nix steps, release plumbing): actionlint over the workflow file and shellcheck
over every `run:` block of it, BEFORE the long build.

  prebuild-lint-workflow.py check  --workflow 1_cicd/src/cicd/build-x.yml [--root R] [--warn-stale] [--actionlint BIN] [--shellcheck BIN]
  prebuild-lint-workflow.py update --workflow W ...            learn the baseline of W (lint-workflow-baselines.json)
  prebuild-lint-workflow.py all    [--root R] ...             every workflow of lint-fleet.json::rollout.workflow, strict (the daily ratchet)

CATCHES expression/syntax errors, unknown contexts and labels (actionlint, embedded shellcheck off: it depends on the runner image)
and shell errors in the inline scripts (shellcheck -S error, pinned shellcheck-py 0.12.0.1; ${{ }} expressions replaced by a word).
BASELINE 1_cicd/src/data/lint-workflow-baselines.json[<workflow file>][<tool|key>] = count, shrink-only like every lint baseline:
a count above it is new (red), below it is stale (red; a warning with --warn-stale, the ship job: a fix must not block a ship).
EXIT 0 ok - 1 findings, stale baseline or a crashed tool - 2 usage
"""
import json, os, re, subprocess, sys, tempfile
import yaml

HERE = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.join(HERE, "..", "data")
BASE = os.path.join(DATA, "lint-workflow-baselines.json")
EXPR = re.compile(r"\$\{\{.*?\}\}", re.S)


def actionlint(root, wf, binary):
    r = subprocess.run([binary, "-shellcheck=", "-pyflakes=", "-format", "{{json .}}", wf], cwd=root, capture_output=True, text=True)
    if r.returncode not in (0, 1) or (r.returncode == 1 and not r.stdout.strip()):
        raise SystemExit("::error::actionlint crashed on %s: %s" % (wf, r.stderr.strip()[:300]))
    cnt = {}
    for f in json.loads(r.stdout or "[]") or []:
        k = "actionlint|" + re.sub(r"\s+", " ", f["message"])[:200]
        cnt[k] = cnt.get(k, 0) + 1
    return cnt


def run_blocks(root, wf):
    d = yaml.safe_load(open(os.path.join(root, wf))) or {}
    for jid, job in (d.get("jobs") or {}).items():
        dflt = ((job.get("defaults") or {}).get("run") or {}).get("shell") or ((d.get("defaults") or {}).get("run") or {}).get("shell") or "bash"
        for i, st in enumerate(job.get("steps") or []):
            if isinstance(st, dict) and isinstance(st.get("run"), str):
                sh = st.get("shell") or dflt
                if sh.split()[0] in ("bash", "sh"):
                    yield jid, i, sh.split()[0], EXPR.sub("GHAEXPR", st["run"])


BLOCKS = [0]


def shellcheck(root, wf, binary):
    cnt = {}
    BLOCKS[0] = 0
    with tempfile.TemporaryDirectory() as t:
        names = {}
        for jid, i, sh, body in run_blocks(root, wf):
            p = os.path.join(t, "%s__%d.sh" % (re.sub(r"[^A-Za-z0-9_-]", "_", jid), i))
            open(p, "w").write("#!/usr/bin/env %s\n%s\n" % (sh, body))
            names[p] = jid
            BLOCKS[0] += 1
        if not names:
            return cnt
        r = subprocess.run([binary, "-S", "error", "-f", "json1"] + sorted(names), capture_output=True, text=True)
        if r.returncode not in (0, 1) or not r.stdout.strip():
            raise SystemExit("::error::shellcheck crashed on %s: %s" % (wf, r.stderr.strip()[:300]))
        for c in json.loads(r.stdout).get("comments", []):
            k = "shellcheck|%s|SC%s" % (names.get(c["file"], "?"), c["code"])
            cnt[k] = cnt.get(k, 0) + 1
    return cnt


def scan(root, wf, opt):
    cnt = actionlint(root, wf, opt.get("--actionlint", "actionlint"))
    cnt.update(shellcheck(root, wf, opt.get("--shellcheck", "shellcheck")))
    return cnt


def main(a):
    if not a or a[0] not in ("check", "update", "all"):
        print(__doc__); return 2
    opt, flags, i = {}, set(), 1
    while i < len(a):
        if a[i] == "--warn-stale":
            flags.add("warn-stale"); i += 1
        else:
            opt[a[i]] = a[i + 1]; i += 2
    root = os.path.abspath(opt.get("--root", "."))
    base = json.load(open(BASE)) if os.path.exists(BASE) else {}
    if a[0] == "all":
        wfs = ["1_cicd/src/cicd/" + w for w in json.load(open(os.path.join(DATA, "lint-fleet.json")))["rollout"].get("workflow", [])]
    elif opt.get("--workflow"):
        wfs = [opt["--workflow"]]
    else:
        print(__doc__); return 2
    bad = []
    for wf in wfs:
        key = os.path.basename(wf)
        cnt = scan(root, wf, opt)
        if a[0] == "update":
            base[key] = dict(sorted(cnt.items()))
            print("learned %s: %d inline script block(s) shellchecked, %d findings" % (key, BLOCKS[0], sum(cnt.values()))); continue
        b = base.get(key)
        if b is None:
            bad.append("%s: no baseline entry (run update and commit lint-workflow-baselines.json)" % key); continue
        for k in sorted(set(cnt) | set(b)):
            n, c = cnt.get(k, 0), b.get(k, 0)
            if n > c:
                bad.append("%s: %d new %s finding(s) over the baseline %d" % (key, n - c, k, c))
            elif n < c and "warn-stale" in flags:
                print("::warning::%s: baseline %d for %s is stale, now %d: run update (the daily ratchet fails on it)" % (key, c, k, n))
            elif n < c:
                bad.append("%s: baseline %d for %s is stale, now %d: run update (baselines only shrink)" % (key, c, k, n))
        print("scanned %s: %d inline script block(s) shellchecked, %d findings, baseline %d" % (key, BLOCKS[0], sum(cnt.values()), sum(b.values())))
    if a[0] == "update":
        json.dump(base, open(BASE, "w"), indent=1, sort_keys=True); open(BASE, "a").write("\n")
        print("baseline updated for %d workflow(s)" % len(wfs)); return 0
    for b in bad:
        print("FAIL", b)
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
