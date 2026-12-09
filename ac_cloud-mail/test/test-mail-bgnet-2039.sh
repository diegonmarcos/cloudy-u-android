#!/usr/bin/env bash
# #2039 (audit #2029 B5, STEP 3) Cloud Mail's background jobs go through libs:core BackgroundNet. Static (no build, no device,
# no network). The JVM half is MailBackgroundNet2039Test; this tester holds the wiring and the declaration:
#   B1 every WorkManager network constraint of the nine sites comes from MailBackgroundNet.network(<its own job>), none is a
#      literal NetworkType
#   B2 MailBackgroundNet names nine job ids, build.json::background_network.jobs declares exactly those, each `allowed` (mail on
#      mobile data, the behaviour of before) with a why
#   B3 the workers that are not pinned by older wiring tests run as counted BackgroundNet runs of their own job
#   B4 the offline fill keeps its own metered limits on top (the day's body budget, the continuation rule)
#   B5 no Cloud Mail exemption is left in 1_cicd/src/data/bgnet-guard.json
# Then each planted defect must turn it red.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
K="ac_cloud-mail/app/src/main/kotlin/app/sterna"
H="$K/bgnet/MailBackgroundNet.kt"
BJ="ac_cloud-mail/build.json"
GJ="1_cicd/src/data/bgnet-guard.json"
SITES="mail/MailCoreSyncWorker.kt mail/OfflineSyncWorker.kt push/MailFetchWorker.kt push/PushFetchWorker.kt send/Outbox.kt send/ScheduledSends.kt drafts/LocalDraftUploads.kt folders/FolderDeleteWorker.kt mail/MessageDestroyWorker.kt mail/PendingOpsWorker.kt mail/MailVerifyWorker.kt"
FILES="$H $BJ $GJ"
for s in $SITES; do FILES="$FILES $K/$s"; done

check() {
  python3 - "$1" "$K" "$H" "$BJ" "$GJ" <<'PY'
import json, os, re, sys
R, K, H, BJ, GJ = sys.argv[1:6]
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
SITES = {"mail/MailCoreSyncWorker.kt": "JOB_MAIL_CORE_SYNC", "mail/OfflineSyncWorker.kt": "JOB_OFFLINE_FILL",
         "push/MailFetchWorker.kt": "JOB_MAIL_FETCH", "push/PushFetchWorker.kt": "JOB_PUSH_FETCH", "send/Outbox.kt": "JOB_OUTBOX",
         "send/ScheduledSends.kt": "JOB_SCHEDULED_SEND", "drafts/LocalDraftUploads.kt": "JOB_DRAFT_UPLOAD",
         "folders/FolderDeleteWorker.kt": "JOB_FOLDER_DELETE", "mail/MessageDestroyWorker.kt": "JOB_MESSAGE_DESTROY",
         "mail/PendingOpsWorker.kt": "JOB_PENDING_OPS", "mail/MailVerifyWorker.kt": "JOB_MAIL_VERIFY"}
COUNTED = ["mail/MailCoreSyncWorker.kt", "mail/OfflineSyncWorker.kt", "push/PushFetchWorker.kt", "folders/FolderDeleteWorker.kt"]  # the other five keep doWork bodies older wiring tests pin
h = strip(rd(H))
consts = dict(re.findall(r'const val (JOB_[A-Z_]+) = "([a-z0-9-]+)"', h))
# B1
for f, j in SITES.items():
    s = strip(rd(K + "/" + f))
    n = s.count("setRequiredNetworkType(")
    ok(n > 0 and s.count("setRequiredNetworkType(MailBackgroundNet.network(MailBackgroundNet.%s))" % j) == n, "B1 %s: every constraint (%d) is %s's" % (f, n, j))
    ok(not re.search(r'NetworkType\.(CONNECTED|UNMETERED|METERED|NOT_ROAMING)', s), "B1 %s: no literal NetworkType" % f)
ok("NetworkType.valueOf(BackgroundNet.workNetworkType(jobId, userInitiated))" in h, "B1 the constraint is BackgroundNet's")
# B2
ok(len(consts) == 11 and set(SITES.values()) <= set(consts), "B2 eleven job ids named, pending-ops and mail-verify of #2064 included (%d)" % len(consts))
try:
    jobs = json.loads(rd(BJ))["background_network"]["jobs"]
except Exception:
    jobs = []
ids = [j.get("id") for j in jobs if isinstance(j, dict)]
ok(sorted(ids) == sorted(consts.values()), "B2 build.json declares exactly the code's jobs: %s" % ids)
ok(all(j.get("metered") == {"offline-fill": "budget", "mail-verify": "never"}.get(j.get("id"), "allowed") and str(j.get("why", "")).strip() for j in jobs if isinstance(j, dict)) and jobs, "B2 each job is allowed (offline-fill: budget, #2064) and says why")
# B3
for f in COUNTED:
    s = strip(rd(K + "/" + f))
    ok("override suspend fun doWork(): Result = MailBackgroundNet.counted(applicationContext, MailBackgroundNet.%s) { work() }" % SITES[f] in s
       and "private suspend fun work(): Result {" in s, "B3 %s is a counted run of its job" % f)
ok("val s = BackgroundNet.open(ctx, jobId, userInitiated = false)" in h and "s.close(err)" in h, "B3 the run is opened and closed (ledger row)")
# B4
w = strip(rd(K + "/mail/OfflineSyncWorker.kt"))
ok("meteredBodiesLeft = meteredLeft," in w and "pending && !stopped && !(meteredRun && meteredLeft <= 0)" in w, "B4 the offline fill keeps its day budget and continuation rule")
# B5
try:
    g = json.loads(rd(GJ))
    left = [k for sec in ("g1_exempt", "g2_exempt") for k in (g.get(sec) or {}) if k.startswith("ac_cloud-mail/")]
except Exception:
    left = ["unreadable"]
ok(not left, "B5 no Cloud Mail exemption left in bgnet-guard.json %s" % left)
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
mutate "outbox back to a literal constraint" "$K/send/Outbox.kt" 'setRequiredNetworkType(MailBackgroundNet.network(MailBackgroundNet.JOB_OUTBOX))' 'setRequiredNetworkType(NetworkType.CONNECTED)'
mutate "a site borrows another job" "$K/push/MailFetchWorker.kt" 'MailBackgroundNet.network(MailBackgroundNet.JOB_MAIL_FETCH)' 'MailBackgroundNet.network(MailBackgroundNet.JOB_OUTBOX)'
mutate "the expedited offline fill keeps a literal" "$K/mail/OfflineSyncWorker.kt" '        private fun expeditedConstraints() = Constraints.Builder()
            .setRequiredNetworkType(MailBackgroundNet.network(MailBackgroundNet.JOB_OFFLINE_FILL))' '        private fun expeditedConstraints() = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)'
mutate "the helper's constraint is hard-coded" "$H" 'NetworkType.valueOf(BackgroundNet.workNetworkType(jobId, userInitiated))' 'NetworkType.CONNECTED'
mutate "a job turns never on metered" "$BJ" '{"id": "outbox", "metered": "allowed"' '{"id": "outbox", "metered": "never"'
mutate "a job is not declared" "$BJ" '{"id": "draft-upload", "metered": "allowed"' '{"id": "draft-uploads", "metered": "allowed"'
mutate "a run is not counted" "$K/mail/MailCoreSyncWorker.kt" 'override suspend fun doWork(): Result = MailBackgroundNet.counted(applicationContext, MailBackgroundNet.JOB_MAIL_CORE_SYNC) { work() }' 'override suspend fun doWork(): Result = work()'
mutate "the run row is never written" "$H" 'runCatching { s.close(err) }' 'Unit'
mutate "the offline fill loses its day budget" "$K/mail/OfflineSyncWorker.kt" 'pending && !stopped && !(meteredRun && meteredLeft <= 0)' 'pending && !stopped'
mutate "a Mail exemption comes back" "$GJ" '"g2_exempt": {' '"g2_exempt": {
    "ac_cloud-mail/app/src/main/kotlin/app/sterna/send/Outbox.kt": "back",'
[ $M -eq 0 ] && echo "all planted defects caught" || { echo "$M defect(s) not caught"; FAILN=$((FAILN+M)); }
[ $FAILN -eq 0 ] && { echo "test-mail-bgnet-2039: PASS"; exit 0; } || { echo "test-mail-bgnet-2039: FAIL ($FAILN)"; exit 1; }
