# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-bgnet-guard.py ───
#!/usr/bin/env python3
"""#2029 C / #2039 BackgroundNet guard: every background network job of every app and lib goes through libs:core BackgroundNet.

Usage: cloud-android-bgnet-guard.py [ROOT] [--mode=report|fail]
Policy: 1_cicd/src/data/bgnet-guard.json (mode, exemptions with reasons). Rules:
  G1 no WorkManager network constraint (setRequiredNetworkType / NetworkType.CONNECTED|UNMETERED|METERED|NOT_ROAMING|
     TEMPORARILY_UNMETERED) and no JobInfo network type outside BackgroundNet: the statement must take its value from BackgroundNet
     (or libs:updater BackgroundGate, its thin caller). NetworkType.NOT_REQUIRED (no network) is not a network job.
  G2 a Worker, Service, JobService or BroadcastReceiver file that opens a connection (openConnection, HttpURLConnection, OkHttpClient,
     newCall) references BackgroundNet.
  G3 every job id the code names (a string literal in a BackgroundNet call, or a `const val JOB_*` in a file that calls BackgroundNet or
     BackgroundGate) is declared (the app's build.json::background_network.jobs[] or libs/core/bgnet-jobs.json); every declared job is
     used (an app job in the app's sources, a lib job in the libs); a declaration is well formed (unique id, metered one of never /
     user_only / budget / allowed, a budget job has metered_budget_mb_per_day > 0, a why).
  G4 a job's store names a store the app declares (background_network.stores[]), and that store is not under cache, code_cache or
     external_cache (content that costs data to fetch again is not left to Android's cache purge); no job or store carries a
     "version" key (a version bump that deletes a whole store).
  G5 every exemption names a file that still has a finding of that rule (a stale exemption is a finding).
mode report prints the findings as warnings and exits 0; mode fail exits 1 on any finding.
"""
import json
import os
import re
import sys

ARGS = [a for a in sys.argv[1:] if not a.startswith("--")]
ROOT = os.path.abspath(ARGS[0] if ARGS else ".")
MODE_ARG = next((a.split("=", 1)[1] for a in sys.argv[1:] if a.startswith("--mode=")), None)
POLICY = os.path.join(ROOT, "1_cicd/src/data/bgnet-guard.json")
LIBS = "ab_cloud-libs-shared/libs"
CORE_JOBS = os.path.join(LIBS, "core/bgnet-jobs.json")
SKIP = {"build", "node_modules", ".git", ".gradle", "z_archive", "intermediates", "test", "androidTest", "testDebug", "testRelease"}
APP_DIR = re.compile(r"^(aa|ac|ad)_")
METERED = {"never", "user_only", "budget", "allowed"}
ID = re.compile(r"^[a-z0-9][a-z0-9._-]*$")
NET = re.compile(r"setRequiredNetworkType\s*\(|setRequiredNetwork\s*\(|NetworkType\.(CONNECTED|UNMETERED|METERED|NOT_ROAMING|TEMPORARILY_UNMETERED)\b|JobInfo\.NETWORK_TYPE_[A-Z_]+")
NET_VALUE = re.compile(r"NetworkType\.(CONNECTED|UNMETERED|METERED|NOT_ROAMING|TEMPORARILY_UNMETERED)\b|JobInfo\.NETWORK_TYPE_")
OK_SOURCE = re.compile(r"BackgroundNet|BackgroundGate\.")
COMPONENT = re.compile(r"(:\s*|extends\s+)(CoroutineWorker|Worker|ListenableWorker|RxWorker|JobService|Service|LifecycleService|IntentService|BroadcastReceiver)\b")
CONNECT = re.compile(r"openConnection\s*\(|HttpURLConnection|OkHttpClient|\.newCall\s*\(")
CALL = re.compile(r"BackgroundNet\.(?:admit|open|session|http|engine|webViewGate|workNetworkType|jobInfoNetwork|unmeteredOnly|maxAttempts|job|storeRefreshed)\s*\(([^()]*(?:\([^()]*\)[^()]*)*)\)")
CONST = re.compile(r"const\s+val\s+(?:BG_)?JOB(?:_[A-Z0-9_]*)?\s*(?::\s*String)?\s*=\s*\"([^\"]+)\"")
LITERAL = re.compile(r"\"([a-z0-9][a-z0-9._-]*)\"")


def strip_comments(t):
    t = re.sub(r"/\*.*?\*/", lambda m: "\n" * m.group(0).count("\n"), t, flags=re.S)
    return re.sub(r"(?m)(^|[^:\"])//[^\n]*", r"\1", t)


def sources(top):
    base = os.path.join(ROOT, top)
    for d, dirs, files in os.walk(base):
        dirs[:] = [x for x in dirs if x not in SKIP]
        for f in files:
            if f.endswith((".kt", ".java")):
                p = os.path.relpath(os.path.join(d, f), ROOT).replace(os.sep, "/")
                if "/src/" in p and "/src/test" not in p and "/src/androidTest" not in p:
                    yield p


def read(p):
    try:
        with open(os.path.join(ROOT, p), encoding="utf-8", errors="replace") as f:
            return f.read()
    except OSError:
        return ""


def load_json(p):
    try:
        with open(os.path.join(ROOT, p), encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return None


def is_core_impl(p):
    return p.startswith(LIBS + "/core/") and os.path.basename(p).startswith("BackgroundNet")


def scan_file(p):
    """(g1 line numbers, g2 hit, ids named)"""
    t = strip_comments(read(p))
    lines = t.split("\n")
    g1 = []
    if not is_core_impl(p):
        for i, line in enumerate(lines):
            if line.lstrip().startswith("import "):
                continue
            if NET.search(line):
                window = "\n".join(lines[max(0, i - 1): i + 3])
                if not OK_SOURCE.search(window) and not (not NET_VALUE.search(line) and "NetworkType.NOT_REQUIRED" in window):
                    g1.append(i + 1)
    g2 = bool(COMPONENT.search(t) and CONNECT.search(t) and "BackgroundNet" not in t)
    ids = set()
    if not is_core_impl(p):
        for m in CALL.finditer(t):
            ids.update(LITERAL.findall(m.group(1)))
        if OK_SOURCE.search(t):
            ids.update(CONST.findall(t))
    return g1, g2, ids


def main():
    policy = load_json("1_cicd/src/data/bgnet-guard.json") or {}
    mode = MODE_ARG or policy.get("mode", "report")
    ex1 = {k: v for k, v in (policy.get("g1_exempt") or {}).items() if not k.startswith("_")}
    ex2 = {k: v for k, v in (policy.get("g2_exempt") or {}).items() if not k.startswith("_")}
    findings = []
    hit1, hit2 = set(), set()

    core = load_json(CORE_JOBS)
    lib_jobs = (core or {}).get("jobs") if isinstance(core, dict) else None
    if not isinstance(lib_jobs, list):
        findings.append("G3 %s: missing or has no jobs[]" % CORE_JOBS)
        lib_jobs = []

    def check_decl(where, jobs, stores):
        seen = set()
        for j in jobs:
            if not isinstance(j, dict):
                findings.append("G3 %s: a job is not an object" % where); continue
            jid = j.get("id", "")
            if not ID.match(str(jid)):
                findings.append("G3 %s: job id %r is not [a-z0-9][a-z0-9._-]*" % (where, jid)); continue
            if jid in seen:
                findings.append("G3 %s: job %s declared twice" % (where, jid))
            seen.add(jid)
            if j.get("metered") not in METERED:
                findings.append("G3 %s: job %s metered %r is not one of %s" % (where, jid, j.get("metered"), "/".join(sorted(METERED))))
            if j.get("metered") == "budget" and not (isinstance(j.get("metered_budget_mb_per_day"), (int, float)) and j["metered_budget_mb_per_day"] > 0):
                findings.append("G3 %s: budget job %s has no metered_budget_mb_per_day > 0" % (where, jid))
            if not str(j.get("why", "")).strip():
                findings.append("G3 %s: job %s says no why" % (where, jid))
            if "version" in j:
                findings.append("G4 %s: job %s carries a version key" % (where, jid))
            st = j.get("store", "")
            if st and stores is not None:
                s = next((x for x in stores if isinstance(x, dict) and x.get("id") == st), None)
                if s is None:
                    findings.append("G4 %s: job %s fills store %r, which background_network.stores does not declare" % (where, jid, st))
                elif str(s.get("path", "")).strip("/").split("/")[0] in ("cache", "code_cache", "external_cache"):
                    findings.append("G4 %s: job %s fills store %s under %s: a store that costs data to refetch is not left to the cache purge" % (where, jid, st, s.get("path")))
            elif st and stores is None:
                findings.append("G4 %s: lib job %s names a store; stores are an app's (declare it in the app)" % (where, jid))
        return seen

    lib_ids = check_decl(CORE_JOBS, lib_jobs, None)

    apps = sorted(d for d in os.listdir(ROOT) if APP_DIR.match(d) and os.path.isfile(os.path.join(ROOT, d, "build.json")))
    used_in_libs = set()
    for p in sources(LIBS):
        g1, g2, ids = scan_file(p)
        if g1: hit1.add(p); findings += ["G1 %s:%d network constraint not from BackgroundNet" % (p, n) for n in g1 if p not in ex1]
        if g2: hit2.add(p); findings += ["G2 %s: a worker/service/receiver opens a connection without BackgroundNet" % p] if p not in ex2 else []
        used_in_libs |= ids
    all_app_ids = set()
    per_app = {}
    for a in apps:
        bj = load_json(a + "/build.json") or {}
        bn = bj.get("background_network") if isinstance(bj, dict) else None
        bn = bn if isinstance(bn, dict) else {}
        stores = bn.get("stores") if isinstance(bn.get("stores"), list) else []
        for s in stores:
            if isinstance(s, dict) and "version" in s:
                findings.append("G4 %s/build.json: store %s carries a version key (a whole-store wipe)" % (a, s.get("id")))
        jobs = bn.get("jobs", [])
        if not isinstance(jobs, list):
            findings.append("G3 %s/build.json: background_network.jobs is not a list" % a); jobs = []
        ids = check_decl(a + "/build.json", jobs, stores)
        all_app_ids |= ids
        used = set()
        for p in sources(a):
            g1, g2, named = scan_file(p)
            if g1: hit1.add(p); findings += ["G1 %s:%d network constraint not from BackgroundNet" % (p, n) for n in g1 if p not in ex1]
            if g2: hit2.add(p); findings += ["G2 %s: a worker/service/receiver opens a connection without BackgroundNet" % p] if p not in ex2 else []
            used |= named
        per_app[a] = (ids, used)
    for a, (ids, used) in per_app.items():
        for jid in sorted(used - ids - lib_ids):
            findings.append("G3 %s: job id %s is used in the code but declared neither in its build.json nor in %s" % (a, jid, CORE_JOBS))
        for jid in sorted(ids - used - lib_ids):
            findings.append("G3 %s/build.json: job %s is declared but no source of the app names it" % (a, jid))
    for jid in sorted(used_in_libs - lib_ids - all_app_ids):
        findings.append("G3 %s: job id %s is used in a lib but declared nowhere" % (LIBS, jid))
    for jid in sorted(lib_ids - used_in_libs):
        findings.append("G3 %s: lib job %s is declared but no lib source names it" % (CORE_JOBS, jid))
    for p in sorted(ex1):
        if p not in hit1: findings.append("G5 bgnet-guard.json g1_exempt %s: stale (no G1 finding there any more), drop it" % p)
    for p in sorted(ex2):
        if p not in hit2: findings.append("G5 bgnet-guard.json g2_exempt %s: stale (no G2 finding there any more), drop it" % p)
    for p, why in list(ex1.items()) + list(ex2.items()):
        if not str(why).strip(): findings.append("G5 bgnet-guard.json exemption %s has no reason" % p)

    for f in findings:
        print(("::error::" if mode == "fail" else "::warning::") + f)
    print("── bgnet guard (mode %s): %d app(s), %d finding(s) ──" % (mode, len(apps), len(findings)))
    return 1 if (findings and mode == "fail") else 0


if __name__ == "__main__":
    sys.exit(main())
