#!/usr/bin/env bash
# #2039 (with #2028) Cloud Me's background page-cache jobs go through libs:core BackgroundNet. Static (no build, no device, no
# network); the JVM half is CloudMeBackgroundNet2039Test. Checks:
#   C1 both WorkManager constraints of the scheduler take withBackgroundNet(net, <own job>) and the periodic request is tagged
#      lnktree-refresh (so its runs count under that job)
#   C2 withBackgroundNet is the stricter of the two rules (UNMETERED if either says so)
#   C3 the worker is one counted BackgroundNet run: refused = nothing fetched, the page-cache ledger's bytes go to the session
#   C4 build.json declares lnktree-prefetch and lnktree-refresh, both never on metered, with a why
#   C5 no Cloud Me exemption is left in 1_cicd/src/data/bgnet-guard.json
# Then each planted defect must turn it red.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
WEB="ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/LnktreeWeb.kt"
BJ="ac_cloud-me/build.json"
GJ="1_cicd/src/data/bgnet-guard.json"
FILES="$WEB $BJ $GJ"

check() {
  python3 - "$1" "$WEB" "$BJ" "$GJ" <<'PY'
import json, os, re, sys
R, WEB, BJ, GJ = sys.argv[1:5]
fails = 0
def rd(p):
    try: return open(os.path.join(R, p), encoding='utf-8').read()
    except OSError: return ""
def strip(s):
    s = re.sub(r'/\*.*?\*/', ' ', s, flags=re.S)
    return re.sub(r'(?<![:"])//[^\n]*', '', s)
def ok(c, msg):
    global fails
    print(("  PASS: " if c else "  FAIL: ") + msg)
    if not c: fails += 1
w = strip(rd(WEB))
sch = w.split("object LnktreePrefetchScheduler", 1)[-1].split("class LnktreeUpdateReceiver", 1)[0]
wk = w.split("class LnktreePrefetchWorker", 1)[-1].split("private suspend fun work()", 1)[0]
n = sch.count("setRequiredNetworkType(")
ok(n == 2 and "setRequiredNetworkType(withBackgroundNet(net, JOB_PREFETCH))" in sch and "setRequiredNetworkType(withBackgroundNet(net, JOB_REFRESH))" in sch,
   "C1 both constraints (%d) come from their own job" % n)
ok(".addTag(JOB_REFRESH)" in sch, "C1 the periodic request carries its job's tag")
ok('const val JOB_PREFETCH = "lnktree-prefetch"' in sch and 'const val JOB_REFRESH = "lnktree-refresh"' in sch, "C1 the job ids")
ok("if (net == NetworkType.UNMETERED || BackgroundNet.unmeteredOnly(jobId)) NetworkType.UNMETERED else net" in sch, "C2 the stricter rule")
ok("BackgroundNet.open(applicationContext, job, userInitiated = false)" in wk and "if (!s.admit.allowed) {" in wk and "return Result.success()" in wk,
   "C3 a refused run fetches nothing")
ok("s.count(((ledger?.spentToday() ?: 0L) - before).coerceAtLeast(0L), 0L); s.close(err)" in wk, "C3 the run's bytes reach the ledger")
ok("if (LnktreePrefetchScheduler.JOB_REFRESH in tags)" in wk, "C3 the periodic run counts under lnktree-refresh")
try: jobs = {j["id"]: j for j in json.loads(rd(BJ))["background_network"]["jobs"]}
except Exception: jobs = {}
ok(set(jobs) == {"lnktree-prefetch", "lnktree-refresh"} and all(j.get("metered") == "never" and str(j.get("why", "")).strip() for j in jobs.values()),
   "C4 both jobs declared never on metered: %s" % {k: v.get("metered") for k, v in jobs.items()})
try:
    g = json.loads(rd(GJ)); left = [k for sec in ("g1_exempt", "g2_exempt") for k in (g.get(sec) or {}) if k.startswith("ac_cloud-me/")]
except Exception: left = ["unreadable"]
ok(not left, "C5 no Cloud Me exemption left %s" % left)
sys.exit(fails)
PY
}

FAILN=0
out="$(check "$ROOT")"; rc=$?
printf '%s\n' "$out"
[ $rc -eq 0 ] && echo "real tree: all checks pass" || { echo "real tree: $rc failure(s)"; FAILN=$((FAILN+rc)); }

W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
base="$W/base"; mkdir -p "$base"
for f in $FILES; do [ -f "$ROOT/$f" ] && mkdir -p "$base/$(dirname "$f")" && cp "$ROOT/$f" "$base/$f"; done
M=0
mutate() {  # mutate <name> <file> <from> <to>
  local name="$1" file="$2" from="$3" to="$4" mt="$W/m"
  rm -rf "$mt"; cp -r "$base" "$mt"
  python3 - "$mt/$file" "$from" "$to" <<'PY' || { echo "  MUTANT-ERROR: $name (pattern not found)"; M=$((M+1)); return; }
import sys
p, a, b = sys.argv[1:4]
s = open(p, encoding='utf-8').read()
if a not in s: sys.exit(1)
open(p, 'w', encoding='utf-8').write(s.replace(a, b, 1))
PY
  if check "$mt" >/dev/null 2>&1; then echo "  MUTANT SURVIVED: $name"; M=$((M+1)); else echo "  mutation caught: $name"; fi
}
mutate "the fill takes the page declaration only" "$WEB" 'setRequiredNetworkType(withBackgroundNet(net, JOB_PREFETCH))' 'setRequiredNetworkType(net)'
mutate "the re-check borrows the fill's job" "$WEB" 'setRequiredNetworkType(withBackgroundNet(net, JOB_REFRESH))' 'setRequiredNetworkType(withBackgroundNet(net, JOB_PREFETCH))'
mutate "the stricter rule loosens" "$WEB" 'if (net == NetworkType.UNMETERED || BackgroundNet.unmeteredOnly(jobId)) NetworkType.UNMETERED else net' 'net'
mutate "a refused run fetches anyway" "$WEB" 'if (!s.admit.allowed) {' 'if (false) {'
mutate "the bytes are not counted" "$WEB" 's.count(((ledger?.spentToday() ?: 0L) - before).coerceAtLeast(0L), 0L); s.close(err)' 's.close(err)'
mutate "the periodic run is untagged" "$WEB" '.addTag(JOB_REFRESH)' ''
mutate "the fill is allowed on metered" "$BJ" '{"id": "lnktree-prefetch", "metered": "never"' '{"id": "lnktree-prefetch", "metered": "allowed"'
mutate "the re-check is not declared" "$BJ" '{"id": "lnktree-refresh"' '{"id": "lnktree-refreshes"'
mutate "the exemption comes back" "$GJ" '"g2_exempt": {' '"g2_exempt": {
    "ac_cloud-me/app/src/main/java/com/diegonmarcos/cloudme/LnktreeWeb.kt": "back",'
[ $M -eq 0 ] && echo "all planted defects caught" || { echo "$M defect(s) not caught"; FAILN=$((FAILN+M)); }
[ $FAILN -eq 0 ] && { echo "test-me-bgnet-2039: PASS"; exit 0; } || { echo "test-me-bgnet-2039: FAIL ($FAILN)"; exit 1; }
