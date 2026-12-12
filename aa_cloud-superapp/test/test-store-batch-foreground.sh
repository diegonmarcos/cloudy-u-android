#!/usr/bin/env bash
# #903 / #2101 Store batch: A RUNNING BATCH KEEPS THE STORE ALIVE, WITHOUT A FOREGROUND SERVICE OR A NOTIFICATION OF ITS OWN.
#
# MEASURED 2026-10-07 (Android 14, One UI): "Download all → Install all" ran on a plain background thread; the moment the user
# left the Store, Android cached the process and Samsung's FreecessController froze it; netpolicy blocked its network. #903
# answered with a dataSync foreground service, but Android draws a card for EVERY foreground service (a NONE / MIN channel is
# raised to LOW by NotificationManagerService), so the Store's own card sat beside the SuperApp's (#2101, phone 2026-12-12).
# Now the SuperApp binds the Store's process (libs:fleet-notify FleetHost) and shows the Store card.
#
#   F1  BatchForegroundService is only the card's Stop: it never enters the foreground, posts nothing, and acts only in a
#       Store-posting package; libs:updater builds no foreground notification at all
#   F2  begin() asks the SuperApp to host the process (FleetHost.request, key store.batch) and end() releases it; without the
#       SuperApp the batch runs unhosted (the fallback); the host side binds with BIND_AUTO_CREATE | BIND_IMPORTANT | BIND_ABOVE_CLIENT
#   F3  the batch start/stop paths hold it: downloadAll / updateAll (not a dry run), the auto chain (StoreAuto.run, begin in
#       the try, end in its finally), and a single verb (StoreStages.named) — refcounted
#   F4  the card text IS the Store bar line: StoreStages wires BatchForeground.text / statusLines / cardFields / launch, and
#       progress re-publishes are throttled to >= 1 s; end() publishes the idle card
#   F5  the workers that download or install hold the host (holdHost) only where allowed and never setForeground
#   F6  the fleet-alerts guard no longer lists BatchForegroundService.kt (it calls no notify())
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
ROOT="$(cd "$APP/.." && pwd)"
LIBS="$ROOT/ab_cloud-libs-shared/libs"
UPD="$LIBS/updater/src/main/java/com/diegonmarcos/superapp/updater"
STORE="$LIBS/appstore/src/main/java/com/diegonmarcos/superapp/appstore"
SVC="$UPD/BatchForegroundService.kt"
STAGES="$STORE/StoreStages.kt"
AUTO="$STORE/StoreAuto.kt"
CW="$STORE/ConstellationWorker.kt"
UW="$UPD/UpdateWorker.kt"
AIW="$UPD/ApkInstallWorker.kt"
LIBMAN="$LIBS/updater/src/main/AndroidManifest.xml"
STOREMAN="$ROOT/ac_cloud-store/app/src/main/AndroidManifest.xml"
SUPERMAN="$APP/app/src/main/AndroidManifest.xml"
POLICY="$ROOT/1_cicd/src/data/fleet-alerts-guard.json"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
for f in "$SVC" "$STAGES" "$AUTO" "$CW" "$UW" "$AIW" "$SUPERMAN" "$POLICY"; do
  [ -f "$f" ] || { echo "ERROR: missing $f" >&2; exit 2; }
done

FN="$LIBS/fleet-notify/src/main/java/com/diegonmarcos/superapp/core/FleetHost.kt"
echo "== F1: the Stop service never enters the foreground and posts nothing =="
grep -q 'class BatchForegroundService : Service()' "$SVC" \
  && ok "BatchForegroundService is a Service in libs:updater (the card's Stop)" || bad "no BatchForegroundService"
! grep -qE 'startForeground|startKeepAlive|setForeground|ForegroundInfo|\.notify\(|keepAliveNotification\(' "$SVC" \
  && ok "libs:updater BatchForeground starts no foreground and posts no notification (#2101)" || bad "BatchForeground enters a foreground or posts a notification again"
grep -q 'if (BatchForeground.allowed(this) && intent?.action == BatchForeground.ACTION_STOP) UpdateProgress.requestCancel()' "$SVC" \
  && ok "Stop cancels the batch, only in a Store-posting package" || bad "the Stop service does not cancel, or acts in the SuperApp"

echo "== F2: the SuperApp hosts the batch =="
grep -q 'hostRequested = FleetHost.request(app, HOST_KEY)' "$SVC" && grep -q 'runCatching { FleetHost.release(app, HOST_KEY) }' "$SVC" \
  && grep -q 'const val HOST_KEY = "store.batch"' "$SVC" \
  && ok "begin() asks the SuperApp to host the process, end() releases it" || bad "the batch is not hosted"
grep -q 'const val BIND_FLAGS = Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT or Context.BIND_ABOVE_CLIENT' "$FN" \
  && ok "the host binds with BIND_AUTO_CREATE | BIND_IMPORTANT | BIND_ABOVE_CLIENT" || bad "the host binding flags changed"
grep -q 'com.diegonmarcos.superapp.core.FleetHost\$Receiver' "$SUPERMAN" \
  && ok "the SuperApp declares the FleetHost receiver" || bad "the SuperApp has no FleetHost receiver"

echo "== F3: the batch paths hold the service, refcounted =="
grep -q 'private val held = AtomicInteger(0)' "$SVC" \
  && grep -q 'if (held.incrementAndGet() != 1) return' "$SVC" \
  && grep -q 'if (held.get() <= 0 || held.decrementAndGet() != 0) return' "$SVC" \
  && ok "begin/end are refcounted: the first begin starts, the last end stops" || bad "begin/end are not refcounted"
grep -q 'inline fun <T> hold(ctx: Context, on: Boolean = true, body: () -> T): T' "$SVC" \
  && grep -q 'try { return body() } finally { if (on) end(ctx) }' "$SVC" \
  && ok "hold() ends on every exit (done, failed, cancelled, thrown)" || bad "hold() can leak the service"
grep -q 'BatchForeground.hold(ctx, !dryRun) { downloadAllRun(ctx, apps, online, dryRun) }' "$STAGES" \
  && grep -q 'BatchForeground.hold(ctx, !dryRun) { updateAllRun(ctx, apps, online, dryRun) }' "$STAGES" \
  && ok "downloadAll / updateAll hold it for the whole batch (never for a dry run)" || bad "a batch does not hold the service"
grep -q 'private fun named(ctx: Context, app: Fleet.App, stage: String, version: String, verb: () -> Stage): Stage = BatchForeground.hold(ctx) {' "$STAGES" \
  && ok "a single verb (a row's Install, /api/store/<op>) holds it through StoreStages.named" || bad "a single install chain does not hold the service"
# #889 aa3727925 gave named() a ctx and missed clear(): libs:appstore stopped compiling and no Store APK shipped.
left=$(grep -nE '\bnamed\(' "$STAGES" | grep -v 'fun named(' | grep -vE 'named\(ctx, app, ' || true)
[ -z "$left" ] && ok "every StoreStages.named call passes ctx (the hold needs it)" || bad "a named() call without ctx: $left"
awk '/fun run\(ctx: Context, apps: List<Fleet.App>, trigger: String/,/^    }$/' "$AUTO" > /tmp/.store-auto-run.$$
grep -q 'com.diegonmarcos.superapp.updater.BatchForeground.begin(ctx)' /tmp/.store-auto-run.$$ \
  && awk '/} finally {/,/^        }$/' /tmp/.store-auto-run.$$ | grep -q 'com.diegonmarcos.superapp.updater.BatchForeground.end(ctx)' \
  && ok "the auto chain (StoreAuto.run) begins in its try and ends in its finally" || bad "the auto chain does not hold the service"
rm -f /tmp/.store-auto-run.$$
echo "== F4: the card text is the Store bar line, re-published at most once a second =="
grep -q 'BatchForeground.text = { progress()?.text }' "$STAGES" \
  && ok "StoreStages wires the text to StoreStages.progress()?.text — the /api/store/progress line" \
  || bad "the notification text is not the progress line"
grep -q 'AppStoreHost.launchActivity?.let { Intent(ctx, it)' "$STAGES" \
  && ok "the host's icon and launch target (AppStoreHost) are reused" || bad "the host's icon / launch target are not reused"
grep -q 'statusLines(ctx)' "$SVC" && grep -q 'runCatching { text() }.getOrNull() ?: "working…"' "$SVC" \
  && ok "the card draws that line" || bad "the card does not draw the line"
grep -q 'const val THROTTLE_MS = 1_000L' "$SVC" && grep -q 'now - lastAt >= THROTTLE_MS' "$SVC" \
  && grep -q 'UpdateProgress.addObserver(observer)' "$SVC" && grep -q 'UpdateProgress.removeObserver(observer)' "$SVC" \
  && grep -q 'runCatching { FleetNotify.publishCard(ctx, ID, card(ctx)) }' "$SVC" && grep -q 'runCatching { publishIdle(app) }' "$SVC" \
  && ok "progress re-publishes ride UpdateProgress's observer, throttled to >= 1 s, removed at end; the end publishes the idle card" \
  || bad "progress updates are not throttled / not unsubscribed"

echo "== F5: the workers hold the host where allowed and never draw a foreground line =="
for w in "$CW" "$UW" "$AIW"; do
  grep -q 'hosted = holdHost(userInitiated = ' "$w" \
    && grep -q 'finally { if (hosted) BatchForeground.end(applicationContext); hosted = false }' "$w" \
    && ! grep -qE 'setForeground|getForegroundInfo|ForegroundInfo' "$w" \
    && ok "$(basename "$w"): holdHost / BatchForeground.end, no foreground" \
    || bad "$(basename "$w"): a foreground line, or the host hold leaks"
done

echo "== F6: the fleet-alerts guard has no entry for the batch (no notify left) =="
python3 - "$POLICY" <<'EOF' && ok "fleet-alerts-guard.json has no BatchForegroundService.kt poster" || bad "fleet-alerts-guard.json still lists BatchForegroundService.kt"
import json, sys
d = json.load(open(sys.argv[1]))
sys.exit(1 if [p for p in d["posters"] if p["path"].endswith("updater/BatchForegroundService.kt")] else 0)
EOF

echo "== RESULT(#903/#2101 store batch, hosted): $PASS passed, $FAIL failed =="
[ "$FAIL" -eq 0 ]
