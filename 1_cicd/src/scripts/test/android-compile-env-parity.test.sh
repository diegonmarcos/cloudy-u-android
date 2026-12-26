#!/usr/bin/env bash
# #2208 P1c stage B: the toolchain pins the lint job's compile environment uses for an app (the action's defaults overlaid by
# 1_cicd/src/data/lint-compile.json::compile.android[app].env) are pins that app's ship workflow carries, so a compile that
# passes in lint is the compile the ship runs; and the compile-stage coverage rule (every rolled-out ship workflow compiles or is
# on the shrink-only compile_pending) is proven red by mutants.
# python3 (pyyaml), bash only; no network.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
S="$ROOT/1_cicd/src"
G="$S/scripts/cloud-android-lint-coverage-guard.py"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT

# ── parity: the effective pin of every compiling app is a pin its ship workflow sets up ──
OUT="$(python3 - "$S" <<'PY'
import glob, json, re, sys, yaml
S = sys.argv[1]
act = yaml.safe_load(open(S + "/actions/android-compile-env/action.yml"))
script = act["runs"]["steps"][0]["run"]
default = {"java": "17", "gradle": "8.10.2",
           "sdk": re.search(r"\.sdk // \"([^\"]*)\"", script).group(1)}
_c = json.load(open(S + "/data/lint-compile.json"))["compile"]; comp = {**_c["android"], **_c.get("proving", {})}
bad = 0; n = 0
for f in sorted(glob.glob(S + "/cicd/ship-*.yml")):
    t = open(f).read()
    m = re.search(r"^  WORK_DIR: (\S+)", t, re.M)
    if not m or m.group(1) not in comp:
        continue
    env = comp[m.group(1)].get("env", {})
    eff = {k: " ".join(str(env.get(k, default[k])).split()) if k == "java" else str(env.get(k, default[k])) for k in default}
    seen = {"java": set(), "sdk": set(), "gradle": set()}
    for job in (yaml.safe_load(t).get("jobs") or {}).values():
        for st in job.get("steps") or []:
            u, w = st.get("uses", ""), st.get("with") or {}
            if u.startswith("actions/setup-java") and "java-version" in w:
                seen["java"].add(" ".join(str(w["java-version"]).split()))
            if u.startswith("android-actions/setup-android") and "packages" in w:
                seen["sdk"].add(str(w["packages"]).strip())
            if u.startswith("gradle/actions/setup-gradle") and "gradle-version" in w:
                seen["gradle"].add(str(w["gradle-version"]))
    for k, v in eff.items():
        n += 1
        # the sdk pin may be a SUBSET of the ship's package list (lint compiles sources: no NDK/CMake needed, a shorter install)
        ok_sub = k == "sdk" and any(set(v.split()) <= set(x.split()) for x in seen[k])
        # a ship pin that is an EXPRESSION (${{ steps.tc.outputs.sdk_packages }}) is derived from build.json at run time (compile_sdk + NDK): not comparable here
        if any("${{" in x for x in seen[k]):
            continue
        if seen[k] and v not in seen[k] and not ok_sub:
            bad += 1
            print("DIFF %s %s: lint uses %r, the ship sets up %r" % (f.split("/")[-1], k, v, sorted(seen[k])))
print("checked %d pins, %d differ" % (n, bad))
sys.exit(1 if bad else 0)
PY
)"; RC=$?
echo "$OUT" | tail -4
[ "$RC" -eq 0 ] && ok "every compiling app's JDK, SDK packages and build tool are pins its ship workflow sets up" || fail "P1 a compile-env pin differs from the ship workflow's"

# the check workflow's matrix is the declaration
python3 - "$S" <<'PY' && ok "prebuild-compile-check.yml compiles exactly the apps compile.android declares" || fail "P2 the check workflow's matrix differs from compile.android"
import json, sys, yaml
S = sys.argv[1]
m = yaml.safe_load(open(S + "/cicd/prebuild-compile-check.yml"))["jobs"]["compile"]["strategy"]["matrix"]["app"]
_c = json.load(open(S + "/data/lint-compile.json"))["compile"]; sys.exit(0 if sorted(m) == sorted(list(_c["android"]) + list(_c.get("proving", {}))) else 1)
PY

# the per-app cap override declared once, mirrored in the check workflow's timeout expression, never above 15 and never for another app
python3 - "$S" <<'PY' && ok "P3 the check workflow's per-app timeout equals compile_timeout_minutes (matrix and chat 15, the rest 8)" || fail "P3 the compile cap override differs between lint-compile.json and the check workflow"
import json, re, sys, yaml
S = sys.argv[1]
t = yaml.safe_load(open(S + "/cicd/prebuild-compile-check.yml"))["jobs"]["compile"]["timeout-minutes"]
d = {k: v for k, v in json.load(open(S + "/data/lint-compile.json"))["compile_timeout_minutes"].items() if not k.startswith("_")}
w = json.loads(re.search(r"fromJSON\('(.*?)'\)", t).group(1))
sys.exit(0 if w == d and d == {"ac_cloud-matrix": 15, "ac_cloud-chat": 15} and t.endswith("|| 8 }}") else 1)
PY

# the override is temporary (Fable 2026-12-22): never above 15, a review entry for every override but matrix's, and it must come off once
# the last three warm runs are all inside 420 s (under 8 minutes with a minute of margin)
python3 - "$S" <<'PY' && ok "P4 compile cap overrides: at most 15 minutes, reviewed, and removed once three warm runs fit" || fail "P4 a compile cap override is above 15, unreviewed, or overdue for removal"
import json, sys
S = sys.argv[1]
c = json.load(open(S + "/data/lint-compile.json"))
ov = {k: v for k, v in c["compile_timeout_minutes"].items() if not k.startswith("_")}
rv = {k: v for k, v in c.get("compile_timeout_review", {}).items() if not k.startswith("_")}
bad = []
for a, m in ov.items():
    cap = rv.get(a, {}).get("ceiling_minutes", 15)
    if m > min(cap, 15): bad.append("%s: %d minutes is above its ceiling (%d, never above 15)" % (a, m, cap))
    if a != "ac_cloud-matrix" and a not in rv: bad.append("%s: an override with no compile_timeout_review entry" % a)
for a, r in rv.items():
    w = r.get("warm_seconds", [])
    if a in ov and len(w) >= 3 and all(x <= 420 for x in w[-3:]):
        bad.append("%s: the last three warm runs %s fit in 8 minutes with a minute of margin: remove the override" % (a, w[-3:]))
# every prepared-tree cache declares paths and files, and the files exist in the app
import os
for a, v in list(c["compile"]["android"].items()) + list(c["compile"].get("proving", {}).items()):
    pc = v.get("prep_cache")
    if not pc: continue
    if not pc.get("paths") or not (pc.get("files") or pc.get("key_jq")): bad.append("%s: prep_cache needs paths and files (or key_jq)" % a)
    for f in pc.get("files", []):
        if not os.path.exists(os.path.join(S, "..", "..", a, f)): bad.append("%s: prep_cache file %s does not exist" % (a, f))
for b in bad: print("       " + b)
sys.exit(1 if bad else 0)
PY

# the compile jobs resolve dependencies with Gradle's own retry and backoff (a Maven Central 429 must not fail a compile), and cache them
A="$S/actions/android-compile-env/action.yml"
{ grep -q "org.gradle.internal.repository.max.retries=10" "$A" && grep -q "org.gradle.internal.repository.initial.backoff" "$A" && grep -q "gradle/actions/setup-gradle" "$A"; } \
    && ok "P5 the compile environment retries dependency resolution with backoff and restores the Gradle cache" || fail "P5 the compile environment lost its resolution retry or its Gradle cache"

# the prepared tree is saved by the env action right after `prepare`, so before the compile step of every job and whatever it ends as
python3 - "$S" <<'PY' && ok "P6 the prepared tree is restored, prepared and saved inside the env action, before any compile step" || fail "P6 the prepared-tree save is missing, late, or depends on the compile"
import glob, sys, yaml
S = sys.argv[1]
st = yaml.safe_load(open(S + "/actions/android-compile-env/action.yml"))["runs"]["steps"]
def at(pred): return [i for i, s in enumerate(st) if pred(s)]
r = at(lambda s: s.get("id") == "prepcache" and s.get("uses", "").startswith("actions/cache/restore@"))
p = at(lambda s: "cloud-android-prebuild-compile.sh" in s.get("run", "") and "--prepare" in s["run"])
v = at(lambda s: s.get("uses", "").startswith("actions/cache/save@"))
bad = []
if not (len(r) == len(p) == len(v) == 1 and r[0] < p[0] < v[0]): bad.append("need restore < prepare < save, got %s %s %s" % (r, p, v))
if at(lambda s: s.get("uses", "").startswith("actions/cache@")): bad.append("actions/cache saves on a green job only")
for f in glob.glob(S + "/cicd/*.yml"):
    for j, job in (yaml.safe_load(open(f)).get("jobs") or {}).items():
        steps = job.get("steps") or []
        env = [i for i, s in enumerate(steps) if s.get("uses") == "./.github/actions/android-compile-env"]
        comp = [i for i, s in enumerate(steps) if "cloud-android-prebuild-compile.sh" in s.get("run", "")]
        if comp and not (env and env[0] < comp[0]): bad.append("%s %s: compiles before the env action" % (f.split("/")[-1], j))
for b in bad: print("       " + b)
sys.exit(1 if bad else 0)
PY

# and by behaviour: --prepare runs the prepare commands only; a compile that then fails does not run them again
F="$T/prep"; mkdir -p "$F/1_cicd/src/scripts" "$F/1_cicd/src/data" "$F/app" "$F/bin"
cp "$S/scripts/cloud-android-prebuild-compile.sh" "$F/1_cicd/src/scripts/"
echo '{"compile":{"android":{"app":{"prepare":["echo p >> prepared"],"task":"x"}}}}' > "$F/1_cicd/src/data/lint-compile.json"
printf '#!/bin/sh\necho g >> "%s/gradle-ran"\nexit 1\n' "$F" > "$F/bin/gradle"; chmod +x "$F/bin/gradle"
PATH="$F/bin:$PATH" GITHUB_ENV="$F/env" sh "$F/1_cicd/src/scripts/cloud-android-prebuild-compile.sh" app --prepare >/dev/null 2>&1; a=$?
{ [ "$a" -eq 0 ] && [ -f "$F/app/prepared" ] && [ ! -f "$F/gradle-ran" ] && grep -qx COMPILE_PREPARED=1 "$F/env"; } \
    && ok "P7 --prepare prepares and stops before the compile" || fail "P7 --prepare compiled, or did not prepare"
PATH="$F/bin:$PATH" COMPILE_PREPARED=1 sh "$F/1_cicd/src/scripts/cloud-android-prebuild-compile.sh" app >/dev/null 2>&1; a=$?
{ [ "$a" -ne 0 ] && [ -f "$F/gradle-ran" ] && [ "$(wc -l < "$F/app/prepared")" -eq 1 ]; } \
    && ok "P8 the compile step does not prepare again, and a failing compile still fails" || fail "P8 the compile re-prepared or hid its failure"

# lint and check jobs never WRITE the Gradle home caches (the repository's 10 GB thrashed); they restore the ship's keys
python3 - "$S" <<'PY' && ok "P9 no lint or check job writes a Gradle home cache" || fail "P9 a lint or check job writes a Gradle home cache"
import glob, sys, yaml
S = sys.argv[1]
def writes(where, steps):
    for s in steps:
        u, w = s.get("uses", ""), s.get("with") or {}
        if u.startswith("actions/setup-java@") and "cache" in w: yield "%s: setup-java cache saves the Gradle home" % where
        if u.startswith("gradle/actions/setup-gradle@") and w.get("cache-read-only") not in (True, "${{ inputs.seed != 'true' }}"): yield "%s: setup-gradle without cache-read-only: true" % where
        if (u.startswith("actions/cache@") or u.startswith("actions/cache/save@")) and ".gradle" in str(w): yield "%s: saves ~/.gradle" % where
bad = list(writes("android-compile-env", yaml.safe_load(open(S + "/actions/android-compile-env/action.yml"))["runs"]["steps"]))
for f in glob.glob(S + "/cicd/*.yml"):
    n = f.split("/")[-1]
    for j, job in (yaml.safe_load(open(f)).get("jobs") or {}).items():
        steps = job.get("steps") or []
        if j.startswith("lint") or n.startswith(("lint-", "prebuild-")) or any(s.get("uses") == "./.github/actions/android-compile-env" for s in steps):
            bad += writes("%s %s" % (n, j), steps)
# the action writes only when a caller passes seed: off by default, and only the seed workflow may pass it
act = yaml.safe_load(open(S + "/actions/android-compile-env/action.yml"))
if str(act["inputs"].get("seed", {}).get("default")) != "false": bad.append("the env action's seed input does not default to false")
for f in glob.glob(S + "/cicd/*.yml"):
    for j, job in (yaml.safe_load(open(f)).get("jobs") or {}).items():
        for s in job.get("steps") or []:
            if s.get("uses") == "./.github/actions/android-compile-env" and "seed" in (s.get("with") or {}) and f.split("/")[-1] != "gradle-cache-seed.yml":
                bad.append("%s %s: only gradle-cache-seed.yml may seed" % (f.split("/")[-1], j))
for b in bad: print("       " + b)
sys.exit(1 if bad else 0)
PY

python3 - "$S" <<'PY' && ok "P11 every declared cache reader writes no Gradle home cache and restores a key the seed writes" || fail "P11 a cache reader writes, or restores a key nothing seeds"
import json, sys, yaml
S = sys.argv[1]
d = json.load(open(S + "/data/gradle-cache-seed.json"))
seed = yaml.safe_load(open(S + "/cicd/gradle-cache-seed.yml"))["jobs"]
bad = []
if sorted(seed["apps"]["strategy"]["matrix"]["app"]) != sorted(d["roots"]): bad.append("the seed matrix differs from roots")
written = {"seed-" + a for a in d["roots"]} | {(s.get("env") or {}).get("GRADLE_BUILD_ACTION_CACHE_KEY_JOB") for s in seed["wasm"]["steps"]}
for wf, key in d["readers"].items():
    n = 0
    for j, job in yaml.safe_load(open(S + "/cicd/" + wf))["jobs"].items():
        if j.startswith("lint"): continue
        for s in job.get("steps") or []:
            if not s.get("uses", "").startswith("gradle/actions/setup-gradle@"): continue
            n += 1
            if (s.get("with") or {}).get("cache-read-only") is not True: bad.append("%s %s: a setup-gradle step writes" % (wf, j))
            k = (s.get("env") or {}).get("GRADLE_BUILD_ACTION_CACHE_KEY_JOB")
            if j != "ui-baseline" and k != key: bad.append("%s %s: restores %s, declared %s" % (wf, j, k, key))
    if not n: bad.append("%s: no setup-gradle step" % wf)
    if key not in written: bad.append("%s: %s is seeded by nothing" % (wf, key))
for b in bad: print("       " + b)
sys.exit(1 if bad else 0)
PY

python3 - "$S" <<'PY' && ok "P10 every app restores the Gradle cache its own ship writes (env.gradle_cache)" || fail "P10 env.gradle_cache differs from how the app's ship caches"
import glob, json, re, sys, yaml
S = sys.argv[1]
c = json.load(open(S + "/data/lint-compile.json"))["compile"]; apps = {**c["android"], **c.get("proving", {})}
bad = []
for f in glob.glob(S + "/cicd/ship-*.yml"):
    t = open(f).read(); m = re.search(r"^  WORK_DIR: (\S+)", t, re.M)
    if not m or m.group(1) not in apps: continue
    st = [s for j, job in yaml.safe_load(t)["jobs"].items() if not j.startswith("lint") for s in job.get("steps") or []]
    sj = not any(s.get("uses", "").startswith("gradle/actions/setup-gradle") for s in st) and any(s.get("uses", "").startswith("actions/setup-java") and (s.get("with") or {}).get("cache") == "gradle" for s in st)
    want = "setup-java" if sj else "setup-gradle"
    got = apps[m.group(1)].get("env", {}).get("gradle_cache", "setup-gradle")
    if got != want: bad.append("%s: declares %s, its ship caches through %s" % (m.group(1), got, want))
for b in bad: print("       " + b)
sys.exit(1 if bad else 0)
PY

# ── coverage of the compile stage ──
mk() { # $1 dir, $2 rollout json, $3 pending json, $4 ceiling, $5 declared apps json, $6 whether the source has the compile step
    mkdir -p "$T/$1/1_cicd/src/cicd" "$T/$1/1_cicd/src/data"
    printf 'env:\n  WORK_DIR: ac_cloud-a\n%s' "$([ "$6" = yes ] && echo '# cloud-android-prebuild-compile.sh ac_cloud-a')" > "$T/$1/1_cicd/src/cicd/ship-a.yml"
    python3 - "$S/data/lint-fleet.json" "$T/$1/1_cicd/src/data/lint-fleet.json" "$T/$1/1_cicd/src/data/lint-compile.json" "$2" "$3" "$4" "$5" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
d["rollout"] = {"android": json.loads(sys.argv[4])}
json.dump(d, open(sys.argv[2], "w"))
json.dump({"compile": {"android": {a: {} for a in json.loads(sys.argv[7])}},
           "compile_pending": {"android": json.loads(sys.argv[5])},
           "compile_pending_ceiling": {"android": int(sys.argv[6])}}, open(sys.argv[3], "w"))
PY
}
chk() { python3 "$G" compile --root "$T/$1" --data "$T/$1/1_cicd/src/data/lint-fleet.json" >/dev/null 2>&1; }
mk c1 '["ship-a.yml"]' '[]' 0 '["ac_cloud-a"]' yes;  chk c1 && ok "a declared app with its compile step is green" || fail "C0 a compiled app went red"
mk c2 '["ship-a.yml"]' '[]' 0 '["ac_cloud-a"]' no;   chk c2 && fail "C1 a declared app without the injected step stayed green" || ok "C1 a declared app whose lint job has no compile step goes red"
mk c3 '["ship-a.yml"]' '[]' 0 '[]' no;              chk c3 && fail "C2 a rolled-out app with no compile and not pending stayed green" || ok "C2 a rolled-out app with no compile stage and not on compile_pending goes red"
mk c4 '["ship-a.yml"]' '["ship-a.yml"]' 1 '[]' no;  chk c4 && ok "a pending app is green" || fail "pending went red"
mk c5 '["ship-a.yml"]' '["ship-a.yml"]' 1 '["ac_cloud-a"]' yes; chk c5 && fail "C3 a compiling app left on compile_pending stayed green" || ok "C3 a stale compile_pending entry goes red"
mk c6 '["ship-a.yml"]' '["ship-a.yml"]' 4 '[]' no;  chk c6 && fail "C4 a raised ceiling stayed green" || ok "C4 a compile_pending ceiling that differs from the list goes red"
chk_real() { python3 "$G" compile --root "$ROOT" >/dev/null 2>&1; }
chk_real && ok "the real tree: every rolled-out ship workflow compiles or is on compile_pending" || fail "C5 the real tree is red"
# #2451 the cut-off report and the build cache of the fork apps
bash "$(dirname "${BASH_SOURCE[0]}")/prebuild-compile-cut.test.sh" || FAILURES=$((FAILURES + 1))
[ "$FAILURES" -eq 0 ] || { echo "$FAILURES failure(s)"; exit 1; }
echo "all ok"
