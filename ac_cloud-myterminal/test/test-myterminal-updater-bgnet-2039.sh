#!/usr/bin/env bash
# #2039 (audit #2029 B10) MyTerminal's private self-updater goes through libs:core BackgroundNet with ledger counting. Static (no build, no
# device, no network). Checks:
#   U1 the periodic constraint is the stricter of AU_REQUIRE_UNMETERED and the job's BackgroundNet rule; Check now takes the
#      user-started rule of its own job; each request names its job in the worker's input
#   U2 the worker runs one BackgroundNet session of that job: refused = nothing downloaded; the token, manifest and APK streams
#      are read through the session (counted into the ledger); the session is closed on every exit
#   U3 build.json declares hub-self-update never on metered and hub-update-now user_only, each with a why
#   U4 no exemption of this app is left in 1_cicd/src/data/bgnet-guard.json
# Then each planted defect must turn it red.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
APP="ac_cloud-myterminal"
D="ac_cloud-myterminal/hub/src/main/java/com/diegonmarcos/ide/update"
FILES="$D/Updater.kt $D/UpdateWorker.kt $D/GhcrClient.kt $D/UpdateChecker.kt $APP/build.json 1_cicd/src/data/bgnet-guard.json"
PFX="hub"

check() {
  python3 - "$1" "$APP" "$D" "$PFX" <<'PY'
import json, os, re, sys
R, APP, D, PFX = sys.argv[1:5]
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
u = strip(rd(D + "/Updater.kt")); w = strip(rd(D + "/UpdateWorker.kt")); g = strip(rd(D + "/GhcrClient.kt")); c = strip(rd(D + "/UpdateChecker.kt"))
ok("setRequiredNetworkType(if (" in u and "AU_REQUIRE_UNMETERED) NetworkType.UNMETERED else NetworkType.valueOf(BackgroundNet.workNetworkType(JOB_SELF_UPDATE)))" in u, "U1 periodic: the stricter rule")
ok("NetworkType.valueOf(BackgroundNet.workNetworkType(JOB_UPDATE_NOW, userInitiated = true))" in u, "U1 Check now: the user-started rule")
ok("NetworkType.CONNECTED" not in u, "U1 no literal CONNECTED")
ok("workDataOf(KEY_JOB to JOB_SELF_UPDATE)" in u and "workDataOf(KEY_JOB to JOB_UPDATE_NOW)" in u, "U1 each request names its job")
ok('const val JOB_SELF_UPDATE = "%s-self-update"' % PFX in u and 'const val JOB_UPDATE_NOW = "%s-update-now"' % PFX in u, "U1 the job ids")
ok("BackgroundNet.open(applicationContext, job, userInitiated = job == Updater.JOB_UPDATE_NOW)" in w, "U2 one session of the run's job")
ok("if (!s.admit.allowed) { s.close();" in w and "return@withContext Result.success() }" in w, "U2 a refused run downloads nothing")
ok("meter = { s.input(it) }" in w, "U2 the streams are read through the session")
ok(re.search(r"finally \{\s*s\.close\(\)\s*\}", w) is not None, "U2 the session is closed on every exit")
ok("meter(conn.inputStream).use { input ->" in g, "U2 the APK blob is counted")
ok(".inputStream.let(meter)" in g or "meter(inputStream)" in g, "U2 token and manifest are counted")
ok("GhcrClient(" in c and "meter = meter)" in c, "U2 the checker hands the meter to the client")
try: jobs = {j["id"]: j for j in json.loads(rd(APP + "/build.json"))["background_network"]["jobs"]}
except Exception: jobs = {}
ok(jobs.get(PFX + "-self-update", {}).get("metered") == "never" and jobs.get(PFX + "-update-now", {}).get("metered") == "user_only"
   and all(str(j.get("why", "")).strip() for j in jobs.values()), "U3 the declaration: %s" % {k: v.get("metered") for k, v in jobs.items()})
try:
    gj = json.loads(rd("1_cicd/src/data/bgnet-guard.json")); left = [k for s in ("g1_exempt", "g2_exempt") for k in (gj.get(s) or {}) if k.startswith(APP + "/")]
except Exception: left = ["unreadable"]
ok(not left, "U4 no exemption left %s" % left)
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
mutate "the periodic pass ignores BackgroundNet" "$D/Updater.kt" 'NetworkType.valueOf(BackgroundNet.workNetworkType(JOB_SELF_UPDATE))' 'NetworkType.CONNECTED'
mutate "Check now waits for Wi-Fi" "$D/Updater.kt" 'BackgroundNet.workNetworkType(JOB_UPDATE_NOW, userInitiated = true)' 'BackgroundNet.workNetworkType(JOB_UPDATE_NOW)'
mutate "the periodic run counts as a tap" "$D/Updater.kt" 'workDataOf(KEY_JOB to JOB_SELF_UPDATE)' 'workDataOf(KEY_JOB to JOB_UPDATE_NOW)'
mutate "a refused run downloads anyway" "$D/UpdateWorker.kt" 'if (!s.admit.allowed) { s.close();' 'if (false) { s.close();'
mutate "the bytes bypass the session" "$D/UpdateWorker.kt" 'meter = { s.input(it) }' 'meter = { it }'
mutate "the blob is read raw" "$D/GhcrClient.kt" 'meter(conn.inputStream).use { input ->' 'conn.inputStream.use { input ->'
mutate "the session is never closed" "$D/UpdateWorker.kt" '        } finally {
            s.close()
        }' '        }'
mutate "the self-update is allowed on metered" "$APP/build.json" '"id": "hub-self-update", "metered": "never"' '"id": "hub-self-update", "metered": "allowed"'
mutate "an exemption comes back" "1_cicd/src/data/bgnet-guard.json" '"g2_exempt": {' '"g2_exempt": {
    "ac_cloud-myterminal/x.kt": "back",'
[ $M -eq 0 ] && echo "all planted defects caught" || { echo "$M defect(s) not caught"; FAILN=$((FAILN+M)); }
[ $FAILN -eq 0 ] && { echo "test-myterminal-updater-bgnet-2039.sh: PASS"; exit 0; } || { echo "test-myterminal-updater-bgnet-2039.sh: FAIL ($FAILN)"; exit 1; }
