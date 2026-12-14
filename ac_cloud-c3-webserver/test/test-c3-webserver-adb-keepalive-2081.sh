#!/bin/sh
# test-c3-webserver-adb-keepalive-2081.sh — #2081 the ADB keep-alive gate is wired in EVERY process of the owner, and the gate's legacy
# store can never hold a different value than the switch. Without this, a process started without MainActivity (a shell-broker call
# from another app, a WorkManager keeper tick, the keeper service, boot) read adb_shell/auto_arm (possibly ON from before #1833) and
# re-armed Wireless debugging: the Wi-Fi trust prompt with every keep-alive OFF.
#   K1 the manifest names WebserverApp as the Application; WebserverApp.onCreate calls AdbOwnerSide.install.
#   K2 the owner's AdbOwnerSide.install calls AdbReadinessOwner.installAtProcessStart(ctx).
#   K3 installAtProcessStart runs install(), the #2118 migration of stale armed prefs, and brings the keepers in line (apply).
#   K4 WirelessDebugKeeper.Prefs keeps no store of its own (#2118): it reads ChannelAutoArm.keepAlive and writes ChannelAutoArm.set.
#   K5 ChannelAutoArm.storeOwn writes the gate's own store (PREFS/KEY) unconditionally, never through hostSet.
# Each check is proven red by a planted defect on a copy of the sources (mutation self-test below).
set -eu
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
python3 - "$ROOT" <<'PY'
import os, re, sys
root = sys.argv[1]
W = "ac_cloud-c3-webserver/src-tauri/gen/android/app/src/"
L = "ab_cloud-libs-shared/libs/"
F = {
    "man": W + "main/AndroidManifest.xml",
    "app": W + "main/java/com/diegonmarcos/cloudwebserver/WebserverApp.kt",
    "side": W + "owner/java/com/diegonmarcos/cloudwebserver/owner/AdbOwnerSide.kt",
    "owner": L + "adb-shell-core/src/main/java/com/diegonmarcos/superapp/system/AdbReadinessOwner.kt",
    "keeper": L + "adb-shell-core/src/main/java/com/diegonmarcos/superapp/system/WirelessDebugKeeper.kt",
    "arm": L + "shizuku-adb-debug-tools/src/main/java/com/diegonmarcos/superapp/adbdebug/ChannelAutoArm.kt",
}
def body(src, sig):
    i = src.find(sig)
    if i < 0: return None
    j = src.find("{", i); depth = 0
    for k in range(j, len(src)):
        depth += {"{": 1, "}": -1}.get(src[k], 0)
        if depth == 0: return src[j:k + 1]
    return None
def check(t):
    e = []
    m = re.search(r"<application\b[^>]*>", t["man"], re.S)
    if not (m and 'android:name=".WebserverApp"' in m.group(0)): e.append("K1 the manifest's <application> does not name .WebserverApp")
    b = body(t["app"], "override fun onCreate()")
    if not (b and "AdbOwnerSide.install(this)" in b): e.append("K1 WebserverApp.onCreate does not call AdbOwnerSide.install(this)")
    b = body(t["side"], "fun install(ctx: Context)")
    if not (b and "AdbReadinessOwner.installAtProcessStart(ctx)" in b): e.append("K2 AdbOwnerSide.install does not call installAtProcessStart(ctx)")
    b = body(t["owner"], "fun installAtProcessStart(")
    if not (b and re.search(r"\binstall\(\)", b) and "ChannelAutoArm.migrate(ctx)" in b and "ChannelAutoArm.apply(ctx)" in b):
        e.append("K3 installAtProcessStart does not install(), migrate the stale prefs and apply the gate")
    b = body(t["keeper"], "fun setEnabled(")
    if not (b and "ChannelAutoArm.set(ctx, on)" in b): e.append("K4 WirelessDebugKeeper.Prefs.setEnabled does not write the one store (ChannelAutoArm.set)")
    m = re.search(r"fun enabled\(ctx: Context\): Boolean = ([^\n]+)", t["keeper"])
    if not (m and m.group(1).strip() == "ChannelAutoArm.keepAlive(ctx)"): e.append("K4 WirelessDebugKeeper.Prefs.enabled reads a store of its own")
    b = body(t["arm"], "fun storeOwn(")
    if not (b and "getSharedPreferences(PREFS" in b and "putBoolean(KEY, on)" in b and "hostSet" not in b): e.append("K5 ChannelAutoArm.storeOwn does not write the gate's own store directly")
    return e
real = {k: open(os.path.join(root, p), encoding="utf-8").read() for k, p in F.items()}
errors = check(real)
# mutation self-test: every planted defect must turn exactly its check red
MUT = [
    ("K1", "man", 'android:name=".WebserverApp"', 'android:name=".OtherApp"'),
    ("K1", "app", "AdbOwnerSide.install(this)", "Unit"),
    ("K2", "side", "AdbReadinessOwner.installAtProcessStart(ctx)", "AdbReadinessOwner.install()"),
    ("K3", "owner", "ChannelAutoArm.migrate(ctx)", "Unit"),
    ("K4", "keeper", "ChannelAutoArm.set(ctx, on)", "Unit"),
    ("K4", "keeper", "fun enabled(ctx: Context): Boolean = ChannelAutoArm.keepAlive(ctx)", 'fun enabled(ctx: Context): Boolean = ctx.getSharedPreferences("wd_keepalive", 0).getBoolean("enabled", false)'),
    ("K5", "arm", "putBoolean(KEY, on)", "putBoolean(KEY, true)"),
]
for tag, key, a, b in MUT:
    if a not in real[key]: errors.append("self-test: %s anchor missing in %s" % (tag, F[key])); continue
    t = dict(real); t[key] = real[key].replace(a, b, 1)
    if not any(x.startswith(tag) for x in check(t)): errors.append("self-test: planted %s defect in %s was not caught" % (tag, F[key]))
    else: print("ok     planted %s defect fails" % tag)
if errors:
    for x in errors: print("FAIL " + x)
    sys.exit(1)
print("test-c3-webserver-adb-keepalive-2081: K1-K5 green, %d planted defects caught" % len(MUT))
PY
