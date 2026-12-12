#!/usr/bin/env bash
# #2039 Cloud Store: the torrent engine's data rule. Static (no build, no device, no network). The behaviour itself is tested on the
# JVM (libs:torrent TorrentDataRuleTest, the Store's TorrentServiceTest / TorrentPagesTest) and each rule is broken on purpose in
# .github/workflows/store-torrent-2039-mutation.yml; this tester holds the WIRING those tests cannot see from inside one class:
#   D1 a process start touches no torrent: App.kt neither starts the engine, nor polls it, nor starts or syncs the torrent service;
#      it only names the service the engine asks for on a user action
#   D2 the service never opens a session by itself (its poll only reads), halts the engine whenever its notification goes
#      (finish, a start Android refused) and its notification carries Pause all and Stop and says waiting / seeding in words
#   D3 the engine is fail-closed (not unmetered until told), opens a session only for a torrent that is meant to run on an
#      unmetered network, loads the list with every running torrent paused, and closes the session when nothing is meant to run
#   D4 seeding is off by default under a NEW preference key (the old default-on key is not an opt-in), with a default ratio limit
#      of 1 and a default time limit of 60 minutes, and an older list's `seed` flag is ignored
#   D5 the process-wide engine reads the phone's network (TorrentNet.read: NOT_METERED and not isActiveNetworkMetered) and keeps
#      its byte counters in a file
#   D6 Configs > Torrent shows the seeding switch, the ratio and the time limit, the network rule and the byte counters with a
#      reset; the Torrent page states the rule and says when torrents wait
#   D7 every torrent string the code uses exists in values/ AND values-es/ with the same placeholders, and the app is declared
#      in the i18n policy with the English locale filter
#   D8 the JVM suite and the mutation workflow that hold the behaviour exist, and the workflow breaks the rules this ticket names
# Then each planted defect must turn it red.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
CS="ac_cloud-store/app/src/main/java/com/diegonmarcos/cloudstore"
RES="ac_cloud-store/app/src/main/res"
TLK="ab_cloud-libs-shared/libs/torrent/src/main/java/com/diegonmarcos/superapp/torrent"
TLT="ab_cloud-libs-shared/libs/torrent/src/test/java/com/diegonmarcos/superapp/torrent"
WF=".github/workflows/store-torrent-2039-mutation.yml"
FILES="$CS/App.kt $CS/TorrentService.kt $CS/TorrentPage.kt $CS/TorrentConfigPage.kt $RES/values/strings.xml $RES/values-es/strings.xml
$TLK/TorrentEngine.kt $TLK/TorrentEngines.kt $TLK/TorrentSettings.kt $TLK/TorrentStore.kt $TLK/TorrentNet.kt $TLK/TorrentActivity.kt
$TLT/TorrentDataRuleTest.kt ac_cloud-store/app/src/test/java/com/diegonmarcos/cloudstore/TorrentServiceTest.kt $WF
ac_cloud-store/app/build.gradle 1_cicd/src/i18n-policy.json"

check() {
  python3 - "$1" "$CS" "$RES" "$TLK" "$TLT" "$WF" <<'PY'
import json, os, re, sys
import xml.etree.ElementTree as ET
R, CS, RES, TLK, TLT, WF = sys.argv[1:7]
fails = 0
def rd(p):
    try: return open(os.path.join(R, p), encoding='utf-8').read()
    except OSError: return None
def strip(s):
    s = re.sub(r'/\*.*?\*/', lambda m: re.sub(r'[^\n]', ' ', m.group(0)), s or "", flags=re.S)
    return re.sub(r'(?<![:"])//[^\n]*', '', s)
def ok(c, good, bad):
    global fails
    print(("  PASS: " if c else "  FAIL: ") + (good if c else bad))
    if not c: fails += 1
def body(src, head):
    """The text of the function / block that starts at `head`, up to its matching brace."""
    i = src.find(head)
    if i < 0: return ""
    j = src.find("{", i); d = 0
    for k in range(j, len(src)):
        if src[k] == "{": d += 1
        elif src[k] == "}":
            d -= 1
            if d == 0: return src[i:k + 1]
    return src[i:]

# D1
app = strip(rd(CS + "/App.kt"))
bad = [x for x in ("engine.start()", ".start()\n", "startPolling", "TorrentService.sync", "torrent-start", ".resumeAll(", ".refresh(", ".activity(") if x in app]
ok(not bad and "TorrentEngines.get(this).onDownloadStarted = { TorrentService.start(this) }" in app,
   "D1 a process start touches no torrent: App.kt only names the service the engine asks for on a user action",
   "D1 App.kt starts, polls or syncs the torrent engine at process start: %s" % bad)

# D2
svc = strip(rd(CS + "/TorrentService.kt"))
poll = body(svc, "private fun poll()"); fin = body(svc, "private fun finish()"); st = body(svc, "fun start(ctx: Context)"); note = body(svc, "private fun rows(")
ok(poll and ".start()" not in poll and "startPolling" not in poll and ".resume" not in poll and ".activity()" in poll,
   "D2 the service poll only reads the engine: it opens no session", "D2 the service poll starts or resumes the engine")
ok("e.halt()" in fin and "stopSelf()" in fin and "engineOf(ctx).halt()" in st and svc.count(".halt()") >= 2 and "retractCard(this, NOTE_ID)" in fin,
   "D2 the engine is halted whenever the card goes (finish, a refused start; #2101 no foreground start left to refuse)",
   "D2 a path lets the notification go without halting the engine")
ok('BackgroundApps.Button(BackgroundCards.OTHER, "Pause all", action(ACTION_PAUSE_ALL))' in svc and 'BackgroundApps.Button(BackgroundCards.STOP, "Stop", action(ACTION_STOP))' in svc
   and "R.string.torrent_note_waiting" in note and "R.string.torrent_note_seeding" in note and "a.seeding > 0" in svc,
   "D2 the torrent card (#2101 the SuperApp's) has Pause all and Stop and says waiting / seeding", "D2 the card lost an action or the waiting / seeding words")

# D3
eng = strip(rd(TLK + "/TorrentEngine.kt"))
ok("var network: NetClass = NetClass.METERED" in eng and "val allowed: Boolean get() = network == NetClass.UNMETERED" in eng,
   "D3 the engine is fail-closed: not unmetered until a host says so", "D3 the engine does not start from a closed network state")
start = body(eng, "fun start(): EngineState"); opens = body(eng, "private fun openSession()"); load = body(eng, "private fun loadOnce()")
setn = body(eng, "fun setNetwork("); ref = body(eng, "fun refresh()")
ok("if (!allowed || entries.values.none(::wants)) return state" in start and "if (!allowed) return state" in opens and eng.count("backend.start()") == 1 and "backend.start()" in opens,
   "D3 the session opens in ONE place, only on an unmetered network, and start() opens it only for a torrent meant to run",
   "D3 the session can open on another network, or without a torrent meant to run")
ok("if (wants(e0))" in load and "e0.copy(paused = true)" in load and "if (!allowed) closeSession()" in setn
   and "entries.values.none(::wants)) closeSession()" in ref and "probe()" in ref,
   "D3 a process start loads running torrents paused; leaving unmetered and an idle list close the session; every poll re-reads the network",
   "D3 the process-start pause, the metered close, the idle close or the per-poll network read is gone")

# D4
ts = strip(rd(TLK + "/TorrentSettings.kt")); sto = strip(rd(TLK + "/TorrentStore.kt"))
ok('p.getBoolean(KEY_SEED, false)' in ts and 'KEY_SEED = "seed_opt_in"' in ts and "override var seedAfterComplete: Boolean = false" in ts
   and "DEFAULT_SEED_RATIO = 1f" in ts and "DEFAULT_SEED_MINUTES = 60" in ts and "p.getFloat(KEY_RATIO, TorrentSettings.DEFAULT_SEED_RATIO)" in ts
   and "p.getInt(KEY_TIME, TorrentSettings.DEFAULT_SEED_MINUTES)" in ts,
   "D4 seeding is off by default under a new key, with ratio 1 and 60 minutes as the default limits", "D4 a seeding default changed")
ok('o.optBoolean("seed_opt", false)' in sto and 'optBoolean("seed"' not in sto and "timeReached(id)" in eng and "ratioReached(r)" in eng,
   "D4 an older list's default-on seed flag is ignored; both limits stop seeding", "D4 the old seed flag is read again, or a limit is not applied")

# D5
tes = strip(rd(TLK + "/TorrentEngines.kt")); net = strip(rd(TLK + "/TorrentNet.kt"))
ok("it.networkProbe = { TorrentNet.read(app) }" in tes and 'FileByteLedger(File(dir, "bytes.json"))' in tes,
   "D5 the process-wide engine reads the phone's network and keeps its byte counters in a file", "D5 the engine has no network probe or no byte file")
ok("NET_CAPABILITY_NOT_METERED" in net and "isActiveNetworkMetered" in net and "notMetered && !activeMetered -> NetClass.UNMETERED" in net
   and ".getOrDefault(NetClass.METERED)" in net and "?: return NetClass.METERED" in net,
   "D5 unmetered needs NOT_METERED and a not-metered active network; anything unreadable is metered", "D5 the network reading is no longer fail-closed")

# D6
cfg = strip(rd(CS + "/TorrentConfigPage.kt")); page = strip(rd(CS + "/TorrentPage.kt"))
ok(all(x in cfg for x in ("TorrentConfigTags.SEED)", 'tag = "torrent_cfg:ratio"', 'tag = "torrent_cfg:seed-time"', "settings.seedTimeLimitMin = minutes", "TorrentConfigTags.NETWORK",
        "TorrentConfigTags.DATA_UNMETERED", "TorrentConfigTags.DATA_OTHER", "TorrentConfigTags.DATA_SINCE", "engine.resetBytes()", "bytes.down", "bytes.up", "bytes.otherDown", "bytes.otherUp")),
   "D6 Configs > Torrent shows the seeding switch, both limits, the network rule and the byte counters with a reset",
   "D6 Configs > Torrent lost a seeding limit, the network rule or a byte counter")
ok(all(x in page for x in ("TorrentTags.RULE", "TorrentTags.WAITING", "torrents.waitingOn()", "t.held", "R.string.torrent_row_waiting")),
   "D6 the Torrent page states the rule and says when torrents wait", "D6 the Torrent page lost the rule or the waiting state")

# D7
def strings(p):
    t = rd(p)
    if t is None: return None
    return {e.get("name"): "".join(e.itertext()) for e in ET.fromstring(t).iter("string")}
en, es = strings(RES + "/values/strings.xml"), strings(RES + "/values-es/strings.xml")
used = set()
for f in ("App.kt", "TorrentService.kt", "TorrentPage.kt", "TorrentConfigPage.kt"):
    used |= set(re.findall(r'R\.string\.(torrent_\w+)', rd(CS + "/" + f) or ""))
spec = lambda s: sorted(re.findall(r'%\d+\$[a-zA-Z]', s))
ok(en is not None and es is not None and used and used <= set(en) and set(en) == set(es) and all(spec(en[k]) == spec(es[k]) for k in en) and all(es[k] != en[k] or re.fullmatch(r'[\d\s\w]{1,8}', en[k]) for k in en),
   "D7 the %d torrent strings the code uses are in values/ and values-es/, same keys, same placeholders" % len(used),
   "D7 a string is missing from values/ or values-es/, or its placeholders differ: used-not-declared %s, en-es %s" % (sorted(used - set(en or {})), sorted(set(en or {}) ^ set(es or {}))))
pol = json.loads(rd("1_cicd/src/i18n-policy.json") or "{}").get("modules", {})
ok(pol.get("ac_cloud-store/app", {}).get("base_language") == "en" and re.search(r'resConfigs\s+"en"', rd("ac_cloud-store/app/build.gradle") or ""),
   "D7 the app is declared English-based in the i18n policy and filters locales at package time", "D7 the app has strings but no i18n declaration / locale filter")

# D8
rule = rd(TLT + "/TorrentDataRuleTest.kt") or ""; wf = rd(WF) or ""; sv = rd("ac_cloud-store/app/src/test/java/com/diegonmarcos/cloudstore/TorrentServiceTest.kt") or ""
need = ("aProcessStartOpensNoSessionAndMovesNoByteEvenWithDownloadsAndSeedsLeftRunning", "aNetworkThatStopsBeingUnmeteredClosesTheSessionAndItReopensOnUnmetered",
        "seedingIsOffByDefaultAndAFinishedDownloadClosesTheSession", "bytesAreCountedByNetworkAndSurviveARestart", "optedInSeedingStopsAtTheTimeLimit")
ok(all(n in rule for n in need) and "onAMeteredNetworkTheNotificationSaysWaitingAndNoSessionExistsUntilUnmeteredWifi" in sv and "stopHaltsTheEngineEverythingPausedAndTheSessionClosed" in sv,
   "D8 the JVM suites hold process start = 0 bytes, metered = closed, no seeding by default, the limits, the byte counters and Stop",
   "D8 a behaviour test of the data rule is missing")
legs = re.search(r'name:\s*\[([^\]]+)\]', wf)
legs = [x.strip() for x in legs.group(1).split(",")] if legs else []
ok(len(legs) >= 12 and all(('"%s":' % l) in wf for l in legs) and "MUTANT SURVIVED" in wf,
   "D8 the mutation workflow breaks %d rules, one leg each" % len(legs), "D8 the mutation workflow is missing or a leg has no mutation")
sys.exit(fails)
PY
}

FAILN=0
out="$(check "$ROOT")"; rc=$?
printf '%s\n' "$out"
[ $rc -eq 0 ] && echo "real tree: all checks pass" || { echo "real tree: $rc failure(s)"; FAILN=$((FAILN+rc)); }

# ── mutation: each planted defect must turn a check red ──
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
mutate "App starts the engine at process start" "$CS/App.kt" 'TorrentEngines.get(this).onDownloadStarted = { TorrentService.start(this) }' 'TorrentEngines.get(this).also { it.onDownloadStarted = { TorrentService.start(this) }; it.resumeAll() }'
mutate "App syncs the service at process start" "$CS/App.kt" '}.onFailure { Log.w(TAG, "torrent host not set", it) }' '}.onFailure { Log.w(TAG, "torrent host not set", it) }; TorrentService.sync(this)'
mutate "the service poll starts the engine" "$CS/TorrentService.kt" 'runCatching { engineOf(this).activity() }' 'runCatching { engineOf(this).also { it.start() }.activity() }'
mutate "finish no longer halts" "$CS/TorrentService.kt" 'worker.execute { runCatching { e.halt() } }
        runCatching { FleetNotify.retractCard' 'runCatching { FleetNotify.retractCard'
mutate "a refused start leaves the engine running" "$CS/TorrentService.kt" '.onFailure { runCatching { engineOf(ctx).halt() } }' ''
mutate "the card loses Stop" "$CS/TorrentService.kt" 'BackgroundApps.Button(BackgroundCards.STOP, "Stop", action(ACTION_STOP)),' ''
mutate "the engine starts open" "$TLK/TorrentEngine.kt" 'var network: NetClass = NetClass.METERED' 'var network: NetClass = NetClass.UNMETERED'
mutate "start() opens on any network" "$TLK/TorrentEngine.kt" 'if (!allowed || entries.values.none(::wants)) return state' 'if (entries.values.none(::wants)) return state'
mutate "the session opens on metered" "$TLK/TorrentEngine.kt" '        if (!allowed) return state
        try {' '        try {'
mutate "running torrents come back running" "$TLK/TorrentEngine.kt" 'e0.copy(paused = true)' 'e0'
mutate "metered no longer closes the session" "$TLK/TorrentEngine.kt" 'if (!allowed) closeSession()' 'if (false) closeSession()'
mutate "an idle session is left open" "$TLK/TorrentEngine.kt" 'entries.values.none(::wants)) closeSession()' 'entries.values.none(::wants)) Unit'
mutate "seeding on by default" "$TLK/TorrentSettings.kt" 'p.getBoolean(KEY_SEED, false)' 'p.getBoolean(KEY_SEED, true)'
mutate "the old default-on key is the opt-in" "$TLK/TorrentSettings.kt" 'KEY_SEED = "seed_opt_in"' 'KEY_SEED = "seed_after_complete"'
mutate "no default ratio limit" "$TLK/TorrentSettings.kt" 'DEFAULT_SEED_RATIO = 1f' 'DEFAULT_SEED_RATIO = 0f'
mutate "an older list seeds again" "$TLK/TorrentStore.kt" 'o.optBoolean("seed_opt", false)' 'o.optBoolean("seed", true)'
mutate "the time limit is not applied" "$TLK/TorrentEngine.kt" '(ratioReached(r) || timeReached(id))' '(ratioReached(r))'
mutate "the engine has no network probe" "$TLK/TorrentEngines.kt" 'it.networkProbe = { TorrentNet.read(app) }' 'it.networkProbe = null'
mutate "an unreadable network counts as unmetered" "$TLK/TorrentNet.kt" '.getOrDefault(NetClass.METERED)' '.getOrDefault(NetClass.UNMETERED)'
mutate "a metered Wi-Fi counts as unmetered" "$TLK/TorrentNet.kt" 'notMetered && !activeMetered -> NetClass.UNMETERED' '!activeMetered -> NetClass.UNMETERED'
mutate "Configs drops the byte counters" "$CS/TorrentConfigPage.kt" 'bytes.otherDown' 'bytes.down'
mutate "Configs drops the time limit" "$CS/TorrentConfigPage.kt" 'settings.seedTimeLimitMin = minutes' 'Unit'
mutate "the Torrent page hides the waiting state" "$CS/TorrentPage.kt" 'torrents.waitingOn()' 'null'
mutate "a string is missing from values-es" "$RES/values-es/strings.xml" '<string name="torrent_row_waiting">' '<string name="torrent_row_waitingx">'
mutate "a placeholder differs in values-es" "$RES/values-es/strings.xml" '%1$d compartiendo' 'compartiendo'
mutate "the app leaves the i18n policy" 1_cicd/src/i18n-policy.json '"ac_cloud-store/app"' '"ac_cloud-storex/app"'
mutate "a mutation leg has no mutation" "$WF" '"stop-no-halt": (' '"stop-no-haltx": ('
mutate "the process-start test is gone" "$TLT/TorrentDataRuleTest.kt" 'aProcessStartOpensNoSessionAndMovesNoByteEvenWithDownloadsAndSeedsLeftRunning' 'renamed'
[ $M -eq 0 ] && echo "all planted defects caught" || { echo "$M defect(s) not caught"; FAILN=$((FAILN+M)); }
[ $FAILN -eq 0 ] && { echo "test-store-torrent-data-2039: PASS"; exit 0; } || { echo "test-store-torrent-data-2039: FAIL ($FAILN)"; exit 1; }
