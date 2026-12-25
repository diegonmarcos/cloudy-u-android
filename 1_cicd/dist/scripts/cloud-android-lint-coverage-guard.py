# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-lint-coverage-guard.py ───
#!/usr/bin/env python3
"""cloud-android-lint-coverage-guard -- #2208 P1c: every build job has a gating lint job, or is on the shrink-only list.

DECLARATION  1_cicd/src/data/lint-fleet.json (stacks, build markers, gate pattern, lint_pending, baselines)

  coverage --root R --repo NAME    finds every BUILD JOB in R/.github/workflows (a job whose steps match a build marker of
                                   lint-fleet.json::build_markers, or whose id matches build_job_id_re, in a workflow not matching `not_build_workflow_re`) and
                                   fails when one has no GATING LINT JOB: a job (same workflow) whose id matches `gate_job_re`,
                                   without continue-on-error, that the build job needs (transitively). A build job on
                                   lint_pending[NAME] is exempt. The list only shrinks: an entry whose job is gated now, or no
                                   longer exists, fails; the count must equal lint_pending_ceiling[NAME] (a new entry or a
                                   forgotten ceiling both go red).
  compile --root R                 stage B: every rolled-out Android ship workflow compiles before its build or is on compile_pending (shrink-only)
  hadolint --findings F --baseline B   `hadolint -f json` output against a shrink-only {file|DLcode: count} baseline
  rust --clippy F --fmt F --baseline B   cargo clippy json lines + cargo fmt --check output against a shrink-only {clippy|code, fmt|diff-hunks: count} baseline
  taxonomy --root R --repo NAME [--taxonomy F]   every workflow (and Dagu DAG) declares one Group > Category in ci-taxonomy.json
  drift [--base URL]               a mirrored copy: this script is byte-equal to cloudy-u-android main's and the shared keys of the data match
  audit --root R --repo NAME       prints one line per build job: gate | inline-lint (linters inside the build job, not a gate) | none
  actionlint --findings F          compares `actionlint -format '{{json .}}'` output (F) with the shrink-only baseline
                                   lint-fleet.json::actionlint_baseline (key = repo|file|message with line numbers stripped)
  shellcheck --findings F          same for `shellcheck -f json1` output, key = file|SCcode, against shellcheck_baseline

Every baseline only shrinks: a finding above its count is new (red); a count above the findings is stale (red, lower it).
EXIT  0 ok - 1 a violation - 2 usage
"""
import glob, json, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.join(HERE, "..", "data", "lint-fleet.json")


def load(path=None):
    return json.load(open(path or DATA))


def need_list(v):
    return [v] if isinstance(v, str) else list(v or [])


def closure(jobs, j, seen=None):
    seen = seen if seen is not None else set()
    for n in need_list(jobs[j].get("needs")):
        if n in jobs and n not in seen:
            seen.add(n)
            closure(jobs, n, seen)
    return seen


def job_text(job):
    import yaml
    return yaml.dump(job)


def is_gate(cfg, jid, job):
    if not re.search(cfg["gate_job_re"], jid):
        return False
    if job.get("continue-on-error") in (True, "true"):
        return False
    steps = job.get("steps") or []
    # a gate whose every step is continue-on-error gates nothing
    if steps and all(s.get("continue-on-error") in (True, "true") for s in steps):
        return False
    return True


def scan(cfg, root, repo=''):
    """-> [(workflow, job, build?, gated?, inline linters)] for every build job under root."""
    import yaml
    out = []
    mark = re.compile("|".join(cfg["build_markers"]), re.I)
    inline = re.compile("|".join(cfg["inline_lint_markers"]), re.I)
    skip = re.compile(cfg["not_build_workflow_re"])
    for f in sorted(glob.glob(os.path.join(root, ".github/workflows/*.yml"))):
        wf = os.path.basename(f)
        if skip.search(wf) and wf not in cfg.get("scan_include", {}).get(repo, []):
            continue
        try:
            y = yaml.safe_load(open(f))
        except Exception as e:
            raise SystemExit("%s: unparsable workflow (%s)" % (wf, e))
        jobs = (y or {}).get("jobs") or {}
        for jid, job in jobs.items():
            txt = job_text(job)
            if not mark.search(txt) and not re.search(cfg["build_job_id_re"], jid):
                continue
            gates = [g for g in closure(jobs, jid) if is_gate(cfg, g, jobs[g])]
            lint = sorted(set(m.lower() for m in inline.findall(txt)))
            out.append((wf, jid, bool(gates), lint))
    return out


def coverage(cfg, root, repo):
    bad = []
    pend = list(cfg["lint_pending"].get(repo, []))
    ceil = cfg["lint_pending_ceiling"].get(repo, 0)
    found = {"%s::%s" % (w, j): g for w, j, g, _ in scan(cfg, root, repo)}
    for k, g in sorted(found.items()):
        if not g and k not in pend:
            bad.append("%s: build job %s has no gating lint job (job id matching %s, no continue-on-error, in its needs) and is not on lint_pending" % (repo, k, cfg["gate_job_re"]))
    for k in pend:
        if k not in found:
            bad.append("%s: lint_pending entry %s is not a build job any more: remove it" % (repo, k))
        elif found[k]:
            bad.append("%s: lint_pending entry %s is gated now: remove it (the list only shrinks)" % (repo, k))
    if len(pend) != len(set(pend)):
        bad.append("%s: lint_pending has a duplicate entry" % repo)
    if len(pend) != ceil:
        bad.append("%s: lint_pending has %d entries but lint_pending_ceiling is %d (lower the ceiling to the list, never raise it)" % (repo, len(pend), ceil))
    return bad


def compile_coverage(cfg, root):
    cfg = dict(cfg)
    cfg.update(json.load(open(os.path.join(root, "1_cicd/src/data/lint-compile.json"))))
    """#2208 stage B: every rolled-out ship workflow compiles before its build (declared app, injected step present) or sits on
    compile_pending, which only shrinks (entry that is declared now, or not rolled out, is red; count must equal the ceiling)."""
    bad = []
    decl = cfg.get("compile", {}).get("android", {})
    pend = cfg.get("compile_pending", {}).get("android", [])
    # Kotlin/Wasm pages: the build job's wasmJsBrowserDistribution IS the compile and there are no Android sources for a
    # compileDebugKotlin; the declaration names them with its reason and they must not also be pending or compiled.
    na = (cfg.get("compile_not_applicable") or {}).get("android", [])
    for w in na:
        if w not in cfg["rollout"]["android"]:
            bad_na = "compile_not_applicable lists %s, which is not rolled out" % w
            bad.append(bad_na)
        if w in pend or w in [x for x in decl]:
            bad.append("compile_not_applicable lists %s, which is also pending or declared" % w)
    for w in cfg["rollout"]["android"]:
        if w in na:
            continue
        src = os.path.join(root, "1_cicd/src/cicd", w)
        if not os.path.exists(src):
            bad.append("rollout names %s, which has no source" % w); continue
        txt = open(src).read()
        m = re.search(r"^  WORK_DIR: (\S+)", txt, re.M)
        app = m.group(1) if m else None
        has = ("cloud-android-prebuild-compile.sh %s" % app) in txt
        if app in decl:
            if not has:
                bad.append("%s declares compile for %s but the lint job has no compile step (run the workflow generator)" % (w, app))
            if w in pend:
                bad.append("compile_pending lists %s, which compiles now: remove it" % w)
        else:
            if has:
                bad.append("%s compiles but %s is not in compile.android" % (w, app))
            if w not in pend:
                bad.append("%s has no compile stage and is not on compile_pending" % w)
    for w in pend:
        if w not in cfg["rollout"]["android"]:
            bad.append("compile_pending lists %s, which is not rolled out" % w)
    if len(pend) != cfg.get("compile_pending_ceiling", {}).get("android"):
        bad.append("compile_pending has %d entries but compile_pending_ceiling is %s (lower it, never raise it)" % (len(pend), cfg.get("compile_pending_ceiling", {}).get("android")))
    return bad


# keys of lint-fleet.json that every repo's mirrored copy shares byte for byte with cloudy-u-android's (the per-repo ones
# -- lint_pending, ceilings, baselines, rollout, compile -- are that repo's own slice)
SHARED_KEYS = ["gate_job_re", "not_build_workflow_re", "build_markers", "build_job_id_re", "inline_lint_markers", "stacks", "scan_include"]
UPSTREAM = "https://raw.githubusercontent.com/diegonmarcos/cloudy-u-android/main/1_cicd/src/"


def drift(cfg, data_path, base):
    """#2208 option 1: this repo's copy of the guard script is byte-equal to cloudy-u-android's (the single source), and its
    lint-fleet.json shares the declaration keys. Fetches both from `base` (default: cloudy-u-android main on GitHub)."""
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    from cloud_ci_fetch import ci_fetch
    bad = []
    get = lambda rel: ci_fetch(base + rel, timeout=30)
    if get("scripts/cloud-android-lint-coverage-guard.py") != open(os.path.abspath(__file__), "rb").read():
        bad.append("scripts/cloud-android-lint-coverage-guard.py differs from cloudy-u-android main (regenerate with cloud-android-lint-mirror.py sync there)")
    helper = os.path.join(os.path.dirname(os.path.abspath(__file__)), "cloud_ci_fetch.py")
    if get("scripts/cloud_ci_fetch.py") != open(helper, "rb").read():
        bad.append("scripts/cloud_ci_fetch.py differs from cloudy-u-android main (regenerate with cloud-android-lint-mirror.py sync there)")
    up = json.loads(get("data/lint-fleet.json"))
    for k in SHARED_KEYS:
        if up.get(k) != cfg.get(k):
            bad.append("lint-fleet.json key %s differs from cloudy-u-android main (regenerate with cloud-android-lint-mirror.py sync there)" % k)
    tp = os.path.join(os.path.dirname(data_path or DATA), "ci-taxonomy.json")
    if os.path.exists(tp):
        loc, upt = json.load(open(tp)), json.loads(get("data/ci-taxonomy.json"))
        if loc["groups"] != upt["groups"]:
            bad.append("ci-taxonomy.json groups differ from cloudy-u-android main (regenerate with cloud-android-lint-mirror.py sync there)")
        for r, m in loc["workflows"].items():
            if upt["workflows"].get(r) != m:
                bad.append("ci-taxonomy.json workflows of %s differ from cloudy-u-android main (regenerate with cloud-android-lint-mirror.py sync there)" % r)
        for r, m in loc.get("apps", {}).items():
            if upt.get("apps", {}).get(r) != m:
                bad.append("ci-taxonomy.json apps of %s differ from cloudy-u-android main (regenerate with cloud-android-lint-mirror.py sync there)" % r)
        if "dagu" in loc and loc["dagu"] != upt.get("dagu"):
            bad.append("ci-taxonomy.json dagu block differs from cloudy-u-android main (regenerate with cloud-android-lint-mirror.py sync there)")
    return bad


def taxonomy(path, root, repo):
    """#2210: every workflow of REPO (and, where the dags dir exists, every Dagu DAG) declares exactly one Group > Category in
    ci-taxonomy.json: a missing, unknown, duplicated or stale entry is red. Nothing stays 'Other'."""
    bad, dup = [], []

    def pairs(items):
        seen = {}
        for k, v in items:
            if k in seen:
                dup.append(k)
            seen[k] = v
        return seen
    t = json.load(open(path), object_pairs_hook=pairs)
    for k in dup:
        bad.append("ci-taxonomy.json: %s is declared twice" % k)
    valid = {"%s/%s" % (g, c) for g, cs in t["groups"].items() for c in cs}
    decl = t["workflows"].get(repo, {})
    have = sorted(os.path.basename(f) for f in glob.glob(os.path.join(root, ".github/workflows/*.yml")))
    # every mirrored ci-taxonomy.json is generated: the one file to edit is cloudy-u-android's, then sync
    fix = lambda section: ' -- edit section %s of cloudy-u-android 1_cicd/src/data/ci-taxonomy.json, then run 1_cicd/src/scripts/cloud-android-lint-mirror.py sync there' % section
    wfix, dfix = fix('"workflows" > "%s"' % repo), fix('"dagu"')
    for f in have:
        if f not in decl:
            bad.append("%s: workflow %s has no Group > Category in ci-taxonomy.json" % (repo, f) + wfix)
    for f, c in sorted(decl.items()):
        if f not in have:
            bad.append("%s: ci-taxonomy.json declares %s, which is not a workflow here any more: remove it" % (repo, f) + wfix)
        if c not in valid:
            bad.append("%s: %s has unknown category %r (valid: GROUP/Category from ci-taxonomy.json::groups)" % (repo, f, c) + wfix)
    for f, a in sorted(t.get("apps", {}).get(repo, {}).items()):
        if f not in decl:
            bad.append("%s: ci-taxonomy.json::apps names %s, which is not a declared workflow" % (repo, f))
        elif not os.path.isdir(os.path.join(root, a)):
            bad.append("%s: ci-taxonomy.json::apps maps %s to %s, which is not an app folder" % (repo, f, a))
    dags = os.path.join(root, "infra-obs_dagu/src/dags")
    if os.path.isdir(dags) and repo == "cloudy-u-containers":
        dd = t.get("dagu", {})
        names = sorted(os.path.basename(f) for f in glob.glob(os.path.join(dags, "*.yaml")))
        for f in names:
            e = dd.get(f)
            if not e:
                bad.append("%s: Dagu DAG %s has no entry in ci-taxonomy.json::dagu" % (repo, f) + dfix)
            elif e.get("category") not in valid or not e.get("group"):
                bad.append("%s: Dagu DAG %s needs a valid category and its Dagu group" % (repo, f) + dfix)
        for f in dd:
            if f not in names:
                bad.append("%s: ci-taxonomy.json::dagu declares %s, which is not a DAG here any more: remove it" % (repo, f) + dfix)
    return bad


def audit(cfg, root, repo):
    rows = scan(cfg, root, repo)
    for w, j, g, lint in rows:
        pend = "%s::%s" % (w, j) in cfg["lint_pending"].get(repo, [])
        print("%s\t%s::%s\t%s\t%s" % (repo, w, j, "gate" if g else ("inline-lint" if lint else "none"), ",".join(lint)) + ("\tpending" if pend else ""))
    return []


def baseline(findings, base, what):
    bad = []
    for k in sorted(set(findings) | set(base)):
        n, b = findings.get(k, 0), base.get(k, 0)
        if n > b:
            bad.append("%s: %d new finding(s) over the baseline (%d): %s" % (what, n - b, b, k))
        elif n < b:
            bad.append("%s: baseline %d is stale, now %d: lower it (baselines only shrink): %s" % (what, b, n, k))
    return bad


def norm_actionlint(repo, f):
    msg = re.sub(r"\b(line|col)\s*\d+", "", f["message"])
    msg = re.sub(r"\d+", "N", msg) if "label" not in msg else msg
    return "%s|%s|%s" % (repo, f["filepath"], msg[:160])


def main(a):
    if len(a) < 2 or a[0] not in ("coverage", "audit", "actionlint", "shellcheck", "compile", "drift", "hadolint", "rust", "taxonomy"):
        print(__doc__)
        return 2
    cmd, opt = a[0], dict(zip(a[1::2], a[2::2]))
    cfg = load(opt.get("--data")) if cmd != "taxonomy" else None
    if cmd == "taxonomy":
        tp = opt.get("--taxonomy") or os.path.join(os.path.dirname(opt.get("--data") or DATA), "ci-taxonomy.json")
        bad = taxonomy(tp, opt.get("--root", "."), opt["--repo"])
    elif cmd == "drift":
        bad = drift(cfg, opt.get("--data"), opt.get("--base", UPSTREAM))
    elif cmd == "compile":
        bad = compile_coverage(cfg, opt.get("--root", "."))
    elif cmd in ("coverage", "audit"):
        root, repo = opt.get("--root", "."), opt["--repo"]
        bad = (coverage if cmd == "coverage" else audit)(cfg, root, repo)
    elif cmd == "hadolint":
        # hadolint -f json output against a repo-local shrink-only baseline {"<dockerfile>|<DLcode>": count}
        cnt = {}
        for f in json.load(open(opt["--findings"])) or []:
            k = "%s|%s" % (f["file"], f["code"])
            cnt[k] = cnt.get(k, 0) + 1
        base = json.load(open(opt["--baseline"]))
        bad = baseline(cnt, {k: v for k, v in base.items() if not k.startswith("_")}, "hadolint")
    elif cmd == "rust":
        # cargo clippy --message-format=json (lines) and cargo fmt --check (text) against a repo-local shrink-only baseline
        cnt = {}
        for l in open(opt["--clippy"]):
            try:
                m = json.loads(l)
            except ValueError:
                continue
            if m.get("reason") == "compiler-message" and (m["message"].get("code") or {}).get("code") and m["message"]["level"] in ("warning", "error"):
                k = "clippy|%s" % m["message"]["code"]["code"]
                cnt[k] = cnt.get(k, 0) + 1
        hunks = sum(1 for l in open(opt["--fmt"]) if l.startswith("Diff in "))
        if hunks:
            cnt["fmt|diff-hunks"] = hunks
        base = json.load(open(opt["--baseline"]))
        bad = baseline(cnt, {k: v for k, v in base.items() if not k.startswith("_")}, "rust")
    else:
        raw = json.load(open(opt["--findings"]))
        cnt = {}
        if cmd == "actionlint":
            for f in raw or []:
                k = norm_actionlint(opt.get("--repo", "cloudy-u-android"), f)
                cnt[k] = cnt.get(k, 0) + 1
            repo = opt.get("--repo", "cloudy-u-android")
            bad = baseline(cnt, {k: v for k, v in cfg["actionlint_baseline"].items() if k.startswith(repo + "|")}, "actionlint")
        else:
            for f in raw.get("comments", []):
                k = "%s|SC%s" % (f["file"], f["code"])
                cnt[k] = cnt.get(k, 0) + 1
            bad = baseline(cnt, cfg["shellcheck_baseline"], "shellcheck")
    for b in bad:
        print("FAIL", b)
    if not bad and cmd != "audit":
        print("ok", cmd)
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
