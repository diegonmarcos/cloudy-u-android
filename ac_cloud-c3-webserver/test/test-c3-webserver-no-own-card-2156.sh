#!/bin/bash
# test-c3-webserver-no-own-card-2156.sh -- #2156 the Webserver posts no card of its own: the Cloud SuperApp hosts it and shows the ONE card.
#   C1 KeepAliveStarter returns BEFORE startForegroundService whenever the SuperApp is installed (FleetHost.hubInstalled): no foreground service,
#      so no notification of this app; the service survives only as the fallback of a phone without the SuperApp
#   C2 HostedServer publishes the card to the hub (BackgroundApps.publish, five-dots Status field, Stop + Open buttons), through a pump that
#      never posts a notification itself, and the door's `act` stop is wired (WebserverApp.actor)
#   C3 the only foreground / notify calls in the app's main sources are the allowlisted fallback files (no-own-notify-guard)
#   C4 the fallback card sits on the minimum, silent "Background service" channel (FleetNotify keepAliveChannel), never a channel of its own
#   C5 the hosted entry of the core runs the SSH door supervisor (the service's start used to), guarded by the binding
# Each check is run against a planted defect and must go red.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"; APP="$(cd "$HERE/.." && pwd)"; REPO="$(cd "$APP/.." && pwd)"
check() { python3 - "$1" "$2" <<'PY'
import re, subprocess, sys
root, repo = sys.argv[1], sys.argv[2]
K = root + "/src-tauri/gen/android/app/src/main/"
rd = lambda p: open(p).read()
st, hs, ap, ks = rd(K + "java/com/diegonmarcos/cloudwebserver/KeepAliveStarter.kt"), rd(K + "java/com/diegonmarcos/cloudwebserver/HostedServer.kt"), rd(K + "java/com/diegonmarcos/cloudwebserver/WebserverApp.kt"), rd(K + "java/com/diegonmarcos/cloudwebserver/KeepAliveService.kt")
bad = []
i, j = st.find("FleetHost.hubInstalled(ctx)"), st.find("ctx.startForegroundService(svc)")
if i < 0 or j < 0 or i > j or "return@runCatching null" not in st[i:j]: bad.append("C1 the foreground service can start with the SuperApp installed")
for need in ("BackgroundApps.publish(", "BackgroundCards.STOP", "BackgroundCards.OPEN", "fun publishOnce(", "BackgroundApps.retract("):
    if need not in hs: bad.append("C2 HostedServer lacks " + need)
if ".notify(" in hs or "FleetNotify" in hs or "startForeground" in hs: bad.append("C2 HostedServer posts a notification itself")
if 'id == "stop"' not in ap: bad.append("C2 the door's stop action is not wired")
if "<receiver android:name=\".HostActionReceiver\" android:exported=\"false\"" not in rd(K + "AndroidManifest.xml"): bad.append("C2 the card's Stop receiver is missing or exported")
r = subprocess.run([sys.executable, repo + "/1_cicd/src/scripts/cloud-android-no-own-notify-guard.py", repo], capture_output=True, text=True) if root.rstrip("/") == (repo + "/ac_cloud-c3-webserver") else None
if r is not None and r.returncode != 0: bad.append("C3 the no-own-notify guard is red: " + (r.stdout + r.stderr)[-200:])
if "ac_cloud-c3-webserver/src-tauri" not in rd(repo + "/1_cicd/src/scripts/cloud-android-no-own-notify-guard.py"): bad.append("C3 the guard does not cover the Webserver")
if "FleetNotify.keepAliveNotification(" not in ks or "channelId" in ks.split("keepAliveNotification(")[1].split(")")[0]: bad.append("C4 the fallback card is not on the shared minimum channel")
lib = rd(root + "/core/src/lib.rs"); ent = lib.split("fn Java_com_diegonmarcos_cloudwebserver_HostedServer_nativeHostStart(")[1].split("\n}\n")[0]
if "door::sync(false, false)" not in ent: bad.append("C5 the hosted entry does not run the SSH door supervisor")
print("\n".join(bad)); sys.exit(1 if bad else 0)
PY
}
fail=0
out=$(check "$APP" "$REPO") && echo "  ok   C1-C5 hold on the real tree" || { echo "$out"; fail=1; }
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
mut() { rm -rf "$TMP/t"; mkdir -p "$TMP/t/app"; cp -R "$APP/." "$TMP/t/app/" 2>/dev/null; mkdir -p "$TMP/t/1_cicd/src/scripts"; cp "$REPO/1_cicd/src/scripts/cloud-android-no-own-notify-guard.py" "$TMP/t/1_cicd/src/scripts/"
  python3 - "$TMP/t/app/$2" "$3" "$4" <<'PY' || { echo "  FAIL mutation $1 not planted"; fail=1; return; }
import sys
import os
p, a, b = sys.argv[1:4]; s = open(p).read()
k = s.rfind(a) if os.environ.get("LAST") else s.find(a)
n = s[:k] + b + s[k + len(a):] if k >= 0 else s; assert n != s; open(p, "w").write(n)
PY
  if check "$TMP/t/app" "$TMP/t" >/dev/null 2>&1; then echo "  FAIL mutation $1 stayed green"; fail=1; else echo "  ok   mutation $1: red"; fi; }
K=src-tauri/gen/android/app/src/main
mut "foreground start before the hub check" $K/java/com/diegonmarcos/cloudwebserver/KeepAliveStarter.kt "FleetHost.hubInstalled(ctx)" "false"
mut "the published card dropped" $K/java/com/diegonmarcos/cloudwebserver/HostedServer.kt "BackgroundApps.publish(" "BackgroundApps.nothing("
mut "HostedServer posts its own notification" $K/java/com/diegonmarcos/cloudwebserver/HostedServer.kt "fun publishOnce(" "fun x() { FleetNotify.post() }
    fun publishOnce("
mut "stop action unwired" $K/java/com/diegonmarcos/cloudwebserver/WebserverApp.kt 'id == "stop"' 'id == "nope"'
LAST=1 mut "door supervisor dropped from the hosted entry" core/src/lib.rs "door::sync(false, false)" "door::nothing()"
[ $fail -eq 0 ] && echo "test-c3-webserver-no-own-card-2156: all green" || { echo "test-c3-webserver-no-own-card-2156: FAILED"; exit 1; }
