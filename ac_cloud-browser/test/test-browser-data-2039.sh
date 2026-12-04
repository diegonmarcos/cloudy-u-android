#!/usr/bin/env bash
# #2039 (audit #2029 B3) Cloud Browser's background bytes on a metered network. Static (no build, no device, no network). The
# rules themselves are pure and tested on the JVM (BrowserDataRule2039Test) and broken on purpose in
# .github/workflows/browser-data-2039-mutation.yml; this tester holds the WIRING the JVM suite cannot see:
#   W1 the pinned copy: SiteOffline hands a request to SiteMirrorStore.intercept only through PinNetRule (metered = only what
#      the copy holds, nothing recorded), and PinNetRule reads the network fail-closed (a doubt is metered)
#   W2 the unattended resume job asks for an unmetered network through needsUnmetered (the rows of the queue), not the policy alone
#   W3 the queue's pump starts a row read back from disk through mayStartUnattended, and add / addTorrent / resume mark the
#      user's own rows
#   W4 the JVM suite and the mutation workflow exist and break the rules this ticket names
# Then each planted defect must turn it red.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OFF="ac_cloud-browser/app/src/main/java/com/diegonmarcos/cloudbrowser/offline"
DL="ab_cloud-libs-shared/libs/browser/src/main/java/com/diegonmarcos/superapp/browser/download"
T="ac_cloud-browser/app/src/test/java/com/diegonmarcos/cloudbrowser/BrowserDataRule2039Test.kt"
WF=".github/workflows/browser-data-2039-mutation.yml"
FILES="$OFF/SiteOffline.kt $OFF/PinNetRule.kt $DL/DlResumeJob.kt $DL/DlQueue.kt $DL/DlScreen.kt $T $WF"

check() {
  python3 - "$1" "$OFF" "$DL" "$T" "$WF" <<'PY'
import os, re, sys
R, OFF, DL, T, WF = sys.argv[1:6]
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
def seg(src, head):
    """From `head` to the next declaration (an expression body included)."""
    i = src.find(head)
    if i < 0: return ""
    n = re.search(r'\n {4}(?:private |internal )?(?:fun|val|var|const|/\*\*) ', src[i + len(head):])
    return src[i:i + len(head) + (n.start() if n else len(src))]
so = strip(rd(OFF + "/SiteOffline.kt")); pr = strip(rd(OFF + "/PinNetRule.kt"))
rj = strip(rd(DL + "/DlResumeJob.kt")); q = strip(rd(DL + "/DlQueue.kt")); sc = strip(rd(DL + "/DlScreen.kt"))
t = rd(T); wf = rd(WF)
# W1
hook = [l for l in so.splitlines() if "BrowserHostHooks.intercept" in l]
ok(len(hook) == 1 and re.search(r'if \(handToCopy\(app, req\)\) SiteMirrorStore\.intercept\(', hook[0]) is not None,
   "W1 the browser's intercept hook goes through handToCopy before the pinned copy")
h = body(so, "private fun handToCopy(")
ok("PinNetRule.metered(app)" in h and "PinNetRule.handToCopy(metered = true, stored = stored)" in h and ".lookup(host" in h,
   "W1 handToCopy reads the network and asks the copy whether it holds the address")
ok(re.search(r'fun handToCopy\(metered: Boolean, stored: Boolean\): Boolean = !metered \|\| stored', pr) is not None,
   "W1 metered + not stored = not handed to the copy (nothing recorded)")
m = seg(pr, "fun metered(ctx: Context)")
ok("NET_CAPABILITY_NOT_METERED" in m and "isActiveNetworkMetered" in m and "}.getOrDefault(true)" in m and "?: return true" in m,
   "W1 the network read is fail-closed (unreadable = metered)")
# W2
s = body(rj, "fun schedule(")
ok("needsUnmetered(policy, jobs)" in s and "DlQueue.get(ctx).all()" in s and "BackgroundNet.jobInfoNetwork(JOB_DL_RESUME)" in s,
   "W2 the resume job's network comes from needsUnmetered over the queue's rows")
ok(re.search(r'UNATTENDED_METERED_MAX_BYTES = 50L \* 1024 \* 1024', rj) is not None, "W2 the unattended metered limit is 50 MB")
# W3
p = body(q, "fun pump()")
ok("DlResumeJob.mayStartUnattended(j, j.id in userStarted, metered)" in p and "val metered = !unmeteredNow()" in p,
   "W3 pump gates a row read back from disk through mayStartUnattended")
ok(q.count("userStarted += id") >= 3 and "userStarted += id" in body(q, "fun resume(id: String)")
   and "userStarted += id" in body(q, "fun add(") and "userStarted += id" in body(q, "fun addTorrent("),
   "W3 add, addTorrent and resume mark the user's own rows")
u = seg(q, "private fun unmeteredNow()")
ok("NET_CAPABILITY_NOT_METERED" in u and ".getOrDefault(false)" in u, "W3 unmeteredNow is fail-closed")
ok("DlResumeJob.bigForMetered(j)" in sc and "waits for unmetered Wi-Fi" in sc, "W3 the row says it waits for unmetered Wi-Fi")
# W4
for name in ["pinnedCopyRecordsOnlyOnUnmetered", "bigUnknownOrTorrentWaitsForUnmetered", "pumpStartsABigRowFromDiskOnMeteredOnlyWhenTheUserResumedIt", "theRowSaysItWaitsForWifi"]:
    ok(("fun " + name + "()") in t, "W4 the JVM suite holds " + name)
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
open(p, 'w', encoding='utf-8').write(s.replace(a, b))
PY
  if check "$mt" >/dev/null 2>&1; then echo "  MUTANT SURVIVED: $name"; M=$((M+1)); else echo "  mutation caught: $name"; fi
}
mutate "the hook bypasses the rule" "$OFF/SiteOffline.kt" 'if (handToCopy(app, req)) SiteMirrorStore.intercept(' 'if (true) SiteMirrorStore.intercept('
mutate "handToCopy never reads the network" "$OFF/SiteOffline.kt" 'if (!PinNetRule.metered(app)) return true' 'if (true) return true'
mutate "metered records again" "$OFF/PinNetRule.kt" '= !metered || stored' '= true'
mutate "an unreadable network is unmetered" "$OFF/PinNetRule.kt" '}.getOrDefault(true)' '}.getOrDefault(false)'
mutate "the job asks the policy only" "$DL/DlResumeJob.kt" 'needsUnmetered(policy, jobs)) JobInfo' 'needsUnmetered(policy, emptyList())) JobInfo'
mutate "the limit grows" "$DL/DlResumeJob.kt" '50L * 1024 * 1024' '500L * 1024 * 1024'
mutate "pump ignores the rule" "$DL/DlQueue.kt" 'if (!DlResumeJob.mayStartUnattended(j, j.id in userStarted, metered)) continue' ''
mutate "resume is not the user's" "$DL/DlQueue.kt" '        userStarted += id
        put(j.copy(state = DlState.QUEUED' '        put(j.copy(state = DlState.QUEUED'
mutate "unmeteredNow fails open" "$DL/DlQueue.kt" '}.getOrDefault(false)' '}.getOrDefault(true)'
mutate "the row stays silent" "$DL/DlScreen.kt" 'DlResumeJob.bigForMetered(j)) parts' 'false) parts'
mutate "the JVM test is gone" "$T" 'fun pinnedCopyRecordsOnlyOnUnmetered()' 'fun renamed()'
mutate "a mutation leg has no mutation" "$WF" '"pin-records-on-metered": (' '"pin-records-on-meteredx": ('
[ $M -eq 0 ] && echo "all planted defects caught" || { echo "$M defect(s) not caught"; FAILN=$((FAILN+M)); }
[ $FAILN -eq 0 ] && { echo "test-browser-data-2039: PASS"; exit 0; } || { echo "test-browser-data-2039: FAIL ($FAILN)"; exit 1; }
