#!/usr/bin/env bash
# #2039 (audit #2029 B5) Cloud Mail's background offline fill on a metered link. Static (no build, no device, no network). The
# rules are pure and tested on the JVM (MailData2039Test, OfflineSyncWorker2039Test) and broken on purpose in
# .github/workflows/mail-data-2039-mutation.yml; this tester holds the WIRING and the declaration:
#   W1 the IMAP fill (OfflineSync) takes the device conditions: nothing offline or on battery saver, text only and the per-run
#      count on a metered link, capped by the day's metered budget; a pass that turns metered stops
#   W2 the JMAP full sync caps a metered run's bodies by the day (meteredDayCapped before the run)
#   W3 the worker passes the conditions and the day to both paths, counts what a metered run fetched, saves the day and
#      queues no continuation once the day is spent
#   W4 the day's budget is declared once (build.json::mail_cache.bodies.metered_per_day) and equals the code; the JVM suites
#      and the mutation workflow exist
# Then each planted defect must turn it red.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
D="ac_cloud-mail/core/data/src/main/kotlin/app/sterna/core/data/mail"
WK="ac_cloud-mail/app/src/main/kotlin/app/sterna/mail/OfflineSyncWorker.kt"
BJ="ac_cloud-mail/build.json"
T1="ac_cloud-mail/core/data/src/test/kotlin/app/sterna/core/data/mail/MailData2039Test.kt"
T2="ac_cloud-mail/app/src/test/kotlin/app/sterna/mail/OfflineSyncWorker2039Test.kt"
WF=".github/workflows/mail-data-2039-mutation.yml"
FILES="$D/OfflineCache.kt $D/FullSync.kt $D/MailRepository.kt $WK $BJ $T1 $T2 $WF"

check() {
  python3 - "$1" "$D" "$WK" "$BJ" "$T1" "$T2" "$WF" <<'PY'
import json, os, re, sys
R, D, WK, BJ, T1, T2, WF = sys.argv[1:8]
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
def body(src, head):
    i = src.find(head)
    if i < 0: return ""
    j = src.find("{", i); d = 0
    for k in range(j, len(src)):
        if src[k] == "{": d += 1
        elif src[k] == "}":
            d -= 1
            if d == 0: return src[i:k + 1]
    return src[i:]
oc = strip(rd(D + "/OfflineCache.kt")); fs = strip(rd(D + "/FullSync.kt")); repo = strip(rd(D + "/MailRepository.kt"))
wk = strip(rd(WK)); t1 = rd(T1); t2 = rd(T2); wf = rd(WF)
# W1
b = body(oc, "fun imapOfflineBudget(")
ok("!c.connected || c.batterySaver -> ImapOfflineBudget(0, 0L)" in b, "W1 offline or battery saver: the IMAP fill fetches nothing")
ok("!c.unmetered -> ImapOfflineBudget(minOf(FULL_SYNC_METERED_TEXT_PER_RUN, meteredLeft.coerceAtLeast(0)), 0L)" in b,
   "W1 metered: text only, the per-run count, never more than the day has left")
r = body(oc, "class OfflineSync(")
ok("imapOfflineBudget(c0, limit, meteredLeft)" in r and "missing.take(budget.maxMessages)" in r and "if (budget.maxMessages <= 0) return" in r,
   "W1 the pass takes no more than its budget")
ok("val c = conditions()" in r and "if (!c.connected || c.batterySaver) break" in r and "if (!metered && !c.unmetered) break" in r,
   "W1 the conditions are read again before every batch; a pass that turns metered stops")
ok("if (metered) 0L else budget.attachmentMaxBytes" in r, "W1 no attachment on a metered link")
ok("OfflineSync(offlinePort(credentials)).run(window, limit, nowMillis, conditions, meteredLeft)" in repo, "W1 the repository passes conditions and day to the IMAP fill")
# W2
ok("val budget = meteredDayCapped(fullSyncBodyBudget(c0), c0, meteredBodiesLeft)" in fs, "W2 the JMAP run's body budget is capped by the day")
ok("if (c.connected && !c.unmetered) budget.copy(maxIds = minOf(budget.maxIds, meteredLeft.coerceAtLeast(0)))" in body(fs, "fun meteredDayCapped(") or
   "if (c.connected && !c.unmetered) budget.copy(maxIds = minOf(budget.maxIds, meteredLeft.coerceAtLeast(0)))" in fs,
   "W2 meteredDayCapped caps only a metered run")
ok("meteredBodiesLeft = meteredBodiesLeft).run(window, nowMillis)" in repo, "W2 the repository passes the day to the full sync")
# W3
ok("syncOffline(credentials, window, limit, conditions = conditions, meteredLeft = meteredLeft)" in wk, "W3 the worker gives the IMAP fill the conditions and the day")
ok("meteredBodiesLeft = meteredLeft," in wk, "W3 the worker gives the JMAP run the day")
ok("if (it.metered) { meteredRun = true; meteredFetched += it.fetched" in wk and "if (metered) { meteredRun = true; meteredFetched += it.bodies" in wk,
   "W3 both paths count what a metered run fetched")
ok("settings.setMeteredBodies(today, MeteredDayBudget.after(storedDay, storedUsed, today, meteredFetched))" in wk, "W3 the day's usage is saved")
ok("if (shouldContinue(pending, isStopped, meteredRun, meteredLeft)) continueSoon(applicationContext)" in wk
   and "pending && !stopped && !(meteredRun && meteredLeft <= 0)" in wk and "if (pending && !isStopped) continueSoon" not in wk,
   "W3 a metered run that spent the day queues no continuation")
# W4
try: bj = json.loads(rd(BJ))
except ValueError: bj = {}
declared = bj.get("mail_cache", {}).get("bodies", {}).get("metered_per_day")
code = re.search(r'const val BODIES_PER_DAY = (\d+)', oc)
ok(declared is not None and code is not None and int(code.group(1)) == declared, "W4 metered_per_day is declared and equals MeteredDayBudget.BODIES_PER_DAY")
ok("(perDay - (if (storedDay == today) storedUsed else 0))" in oc, "W4 the budget resets each local day")
for name in ["imapBudgetFollowsTheDeviceConditions", "aPassThatTurnsMeteredStops", "dayBudgetCountsPerLocalDay", "jmapMeteredRunIsCappedByTheDay"]:
    ok(("fun " + name + "()") in t1, "W4 MailData2039Test holds " + name)
ok("fun aMeteredRunThatSpentTheDayQueuesNoContinuation()" in t2, "W4 OfflineSyncWorker2039Test holds the continuation rule")
legs = re.search(r'name: \[([^\]]*)\]', wf)
legs = [x.strip() for x in legs.group(1).split(",")] if legs else []
ok(len(legs) >= 6 and all(('"%s": (' % l) in wf for l in legs), "W4 the mutation workflow has %d legs, each with its mutation" % len(legs))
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
mutate "IMAP fills on battery saver" "$D/OfflineCache.kt" '!c.connected || c.batterySaver -> ImapOfflineBudget(0, 0L)' '!c.connected -> ImapOfflineBudget(0, 0L)'
mutate "IMAP metered is unbounded" "$D/OfflineCache.kt" '!c.unmetered -> ImapOfflineBudget(minOf(FULL_SYNC_METERED_TEXT_PER_RUN, meteredLeft.coerceAtLeast(0)), 0L)' '!c.unmetered -> ImapOfflineBudget(Int.MAX_VALUE, limit.bytes)'
mutate "the pass takes everything" "$D/OfflineCache.kt" 'missing.take(budget.maxMessages)' 'missing'
mutate "no mid-pass stop" "$D/OfflineCache.kt" 'if (!metered && !c.unmetered) break' ''
mutate "attachments on metered" "$D/OfflineCache.kt" 'if (metered) 0L else budget.attachmentMaxBytes' 'budget.attachmentMaxBytes'
mutate "the day never resets" "$D/OfflineCache.kt" '(perDay - (if (storedDay == today) storedUsed else 0))' '(perDay - storedUsed)'
mutate "JMAP ignores the day" "$D/FullSync.kt" 'val budget = meteredDayCapped(fullSyncBodyBudget(c0), c0, meteredBodiesLeft)' 'val budget = fullSyncBodyBudget(c0)'
mutate "the repository drops the IMAP conditions" "$D/MailRepository.kt" '.run(window, limit, nowMillis, conditions, meteredLeft)' '.run(window, limit, nowMillis)'
mutate "the worker counts no JMAP bodies" "$WK" 'if (metered) { meteredRun = true; meteredFetched += it.bodies' 'if (false) { meteredRun = true; meteredFetched += it.bodies'
mutate "the day is not saved" "$WK" 'settings.setMeteredBodies(today, MeteredDayBudget.after(storedDay, storedUsed, today, meteredFetched))' 'Unit'
mutate "the continuation ignores the day" "$WK" 'pending && !stopped && !(meteredRun && meteredLeft <= 0)' 'pending && !stopped'
mutate "the declaration drifts" "$BJ" '"metered_per_day": 1000' '"metered_per_day": 5000'
mutate "a JVM test is gone" "$T1" 'fun aPassThatTurnsMeteredStops()' 'fun renamed()'
mutate "a mutation leg has no mutation" "$WF" '"jmap-uncapped": (' '"jmap-uncappedx": ('
[ $M -eq 0 ] && echo "all planted defects caught" || { echo "$M defect(s) not caught"; FAILN=$((FAILN+M)); }
[ $FAILN -eq 0 ] && { echo "test-mail-data-2039: PASS"; exit 0; } || { echo "test-mail-data-2039: FAIL ($FAILN)"; exit 1; }
