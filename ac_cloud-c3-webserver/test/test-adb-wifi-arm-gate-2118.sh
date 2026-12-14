#!/bin/sh
# test-adb-wifi-arm-gate-2118.sh — #2118 (reopens #2081) the fleet guard: nothing turns Wireless debugging on behind the owner's back.
# Android shows "Allow wireless debugging on this network?" whenever something sets Settings.Global adb_wifi_enabled=1 on a network it
# does not trust, so a keeper that re-arms it on a Wi-Fi change raises the dialog on every new network. Every check reads the sources:
#   W1 nothing in any app or lib (main sources) writes adb_wifi_enabled except libs/perms AdbWifiWrite (putInt / putString / setGlobal
#      with the key, or a `settings put global` shell write of it).
#   W2 AdbWifiWrite's rule: a 1 for Why.KEEPER only with the gate on; a 0, an owner's tap or an owner-state restore always.
#   W3 every Why.KEEPER write asks the ONE gate (ChannelAutoArm.enabled on the owner, keeperEffective over the broker on a client);
#      OWNER_STATE_RESTORE appears only in BankingMode (it puts back the owner's own captured value).
#   W4 the keepers start only behind the gate and stop + unregister everything when it is off: WdKeeper (start / stop / unhook /
#      Wi-Fi callback / service beat / backstop worker), WirelessDebugKeeper (sync / kick / unregisterCallbacks), PrivilegedPlane
#      (boot + package-replaced receiver, the write), and no keeper keeps an armed / enabled pref of its own.
#   W5 the gate is parent service ON AND Keep alive ON, default OFF; the webserver's parent is its Server switch, watched for changes.
#   W6 nothing arms the keep-alive implicitly: the SuperApp's Wireless debugging switch, the webserver's Keep Alive All, and the
#      FleetHost binding (SuperApp WebserverHosting, webserver HostedServer, libs FleetHost) never start or arm ADB.
#   W7 the upgrade migration turns the stale armed prefs OFF once, at the owner's process start.
# Each check is proven red by planted defects on copies of the sources (mutation self-test below).
set -eu
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
python3 - "$ROOT" <<'PY'
import os, re, sys
root = sys.argv[1]
L = "ab_cloud-libs-shared/libs/"
A = L + "shizuku-adb-debug-tools/src/main/java/com/diegonmarcos/superapp/adbdebug/"
K = L + "adb-shell-core/src/main/java/com/diegonmarcos/superapp/system/"
S = "aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp/"
W = "ac_cloud-c3-webserver/src-tauri/gen/android/app/src/"
HELPER = L + "perms/src/main/java/com/diegonmarcos/superapp/shellclient/AdbWifiWrite.kt"
F = {
    "helper": HELPER,
    "arm": A + "ChannelAutoArm.kt", "wd": A + "WdKeeper.kt", "wdsvc": A + "WdKeeperService.kt", "core": A + "WdKeeperCore.kt",
    "host": A + "HostShell.kt", "wdbg": A + "WirelessDebugging.kt", "dev": A + "ChannelDevice.kt",
    "keeper": K + "WirelessDebugKeeper.kt", "ppw": K + "PrivilegedPlaneWorker.kt", "boot": K + "PrivilegedPlaneBootReceiver.kt",
    "owner": K + "AdbReadinessOwner.kt", "kman": L + "adb-shell-core/src/main/AndroidManifest.xml",
    "controls": S + "configs/DeviceControls.kt", "switch": S + "system/WirelessDebuggingSwitch.kt", "banking": S + "system/BankingMode.kt",
    "side": W + "owner/java/com/diegonmarcos/cloudwebserver/owner/AdbOwnerSide.kt",
    "status": W + "main/java/com/diegonmarcos/cloudwebserver/ui/StatusPage.kt",
    "hosted": W + "main/java/com/diegonmarcos/cloudwebserver/HostedServer.kt",
    "fhsuper": S + "fleethost/WebserverHosting.kt",
    "fhlib": L + "fleet-notify/src/main/java/com/diegonmarcos/superapp/core/FleetHost.kt",
}
SKIP_DIRS = {"test", "androidTest", "build", ".gradle", "node_modules", "target", ".git", "testFixtures"}

def strip(src):
    src = re.sub(r"/\*.*?\*/", lambda m: "\n" * m.group(0).count("\n"), src, flags=re.S)
    return re.sub(r"(?m)//.*$", "", src)

def body(src, sig):
    i = src.find(sig)
    if i < 0: return None
    j = src.find("{", i + len(sig)); depth = 0
    for k in range(j, len(src)):
        depth += {"{": 1, "}": -1}.get(src[k], 0)
        if depth == 0: return src[j:k + 1]
    return None

def args_at(src, i):
    """the argument text of the call whose '(' is at src[i]"""
    depth = 0
    for k in range(i, len(src)):
        depth += {"(": 1, ")": -1}.get(src[k], 0)
        if depth == 0: return src[i + 1:k]
    return src[i + 1:]

# The only calls the bare key may be handed to: reads (Settings getters, the observer URI, a probe) and plain lists of keys.
READ_CALLS = {"getInt", "getString", "getLong", "getFloat", "getUriFor", "flag", "global", "listOf", "setOf", "arrayOf"}

def top_args(a):
    out, depth, cur, q = [], 0, "", False
    for ch in a:
        if ch == '"': q = not q
        if not q: depth += {"(": 1, "[": 1, "{": 1, ")": -1, "]": -1, "}": -1}.get(ch, 0)
        if ch == "," and depth == 0 and not q: out.append(cur.strip()); cur = ""
        else: cur += ch
    if cur.strip(): out.append(cur.strip())
    return out

def writes(src):
    """W1: the write sites of adb_wifi_enabled in one (comment-stripped) source: the key handed to anything but a read, or a shell write."""
    s = strip(src)
    names = set(re.findall(r'\bval\s+(\w+)\s*(?::\s*String)?\s*=\s*"adb_wifi_enabled"', s))
    keys = {'"adb_wifi_enabled"', "Settings.Global.ADB_WIFI_ENABLED", "android.provider.Settings.Global.ADB_WIFI_ENABLED"} | names
    out = []
    for m in re.finditer(r"\b(\w+)\s*\(", s):
        callee = m.group(1)
        if callee in ("fun", "if", "when", "while", "for", "catch"): continue
        args = top_args(args_at(s, m.end() - 1))
        if not any(a in keys for a in args): continue
        if callee in READ_CALLS and not (callee == "global" and len(args) > 2): continue
        out.append("%s(...adb_wifi_enabled...)" % callee)
    for m in re.finditer(r"settings\s+put\s+global\s+(\$\{?(\w+)\}?|adb_wifi_enabled\b)", s):
        if m.group(2) is None or m.group(2) in names: out.append("shell: " + m.group(0))
    return out

def scan(tree):
    """tree: {relpath: source} of every main Kotlin/Java/Rust source in the apps and libs."""
    return {p: w for p, src in tree.items() if p != HELPER for w in [writes(src)] if w}

def load_tree():
    tree = {}
    for top in sorted(os.listdir(root)):
        if not re.match(r"a[a-d]_", top): continue
        for d, dirs, files in os.walk(os.path.join(root, top)):
            dirs[:] = [x for x in dirs if x not in SKIP_DIRS]
            for f in files:
                if f.endswith((".kt", ".java", ".rs")):
                    p = os.path.join(d, f)
                    try: src = open(p, encoding="utf-8", errors="replace").read()
                    except OSError: continue
                    if "adb_wifi_enabled" in src or "ADB_WIFI_ENABLED" in src or "AdbWifiWrite" in src:
                        tree[os.path.relpath(p, root)] = src
    return tree

def has(src, *needles): return src is not None and all(n in src for n in needles)

def check(t, tree):
    e = []
    # W1
    for p, w in sorted(scan(tree).items()): e.append("W1 %s writes adb_wifi_enabled outside AdbWifiWrite: %s" % (p, "; ".join(w)))
    # W2
    m = re.search(r"fun allowed\(on: Boolean, why: Why, gateOn: Boolean\): Boolean = ([^\n]+)", t["helper"])
    if not (m and m.group(1).strip() == "!on || why != Why.KEEPER || gateOn"): e.append("W2 AdbWifiWrite.allowed is not `!on || why != Why.KEEPER || gateOn`")
    if not has(body(t["helper"], "fun put("), "if (!allowed(on, why, gateOn))"): e.append("W2 AdbWifiWrite.put writes without asking allowed()")
    if not re.search(r"if \(allowed\(on, why, gateOn\)\) \"settings put global", t["helper"]): e.append("W2 AdbWifiWrite.command builds the shell write without asking allowed()")
    # W3
    for p, src in tree.items():
        s = strip(src)
        for m in re.finditer(r"AdbWifiWrite\.(put|command)\(", s):
            if "Why.KEEPER" in args_at(s, m.end() - 1) and p != HELPER and not ("ChannelAutoArm.enabled(" in s or "keeperEffective(" in s):
                e.append("W3 %s writes with Why.KEEPER but never asks the gate" % p)
        if "Why.OWNER_STATE_RESTORE)" in s and p != F["banking"]: e.append("W3 %s uses OWNER_STATE_RESTORE (only BankingMode's restore may)" % p)
    if not has(body(t["host"], "fun keepWirelessDebuggingOn("), "ChannelAutoArm.enabled(ctx)", "AdbWifiWrite.Why.KEEPER, gate)"):
        e.append("W3 HostShell.keepWirelessDebuggingOn writes without the gate")
    if not has(body(t["ppw"], "private fun enableWirelessDebugging("), "if (!com.diegonmarcos.superapp.adbdebug.ChannelAutoArm.enabled(ctx))", "AdbWifiWrite.Why.KEEPER"):
        e.append("W3 PrivilegedPlaneWorker writes without the gate")
    if not has(body(t["wdbg"], "fun set("), "why != AdbWifiWrite.Why.KEEPER || !on || ChannelAutoArm.enabled(ctx)", "if (!AdbWifiWrite.allowed(on, why, gate))"):
        e.append("W3 WirelessDebugging.set lets a keeper write past the gate")
    if not has(body(t["switch"], "gateOn: () -> Boolean = { false }): Result"), "why != AdbWifiWrite.Why.KEEPER || !on || gateOn()", "if (!AdbWifiWrite.allowed(on, why, gate))"):
        e.append("W3 WirelessDebuggingSwitch.set lets a keeper write past the gate")
    if not has(t["dev"], "else com.diegonmarcos.superapp.shellclient.AdbWifiWrite.Why.KEEPER"): e.append("W3 the implicit connect run (DeviceConnectExecutor explicit=false) writes as an owner's tap")
    if not has(t["keeper"], "WirelessDebugging.set(ctx, true, why = com.diegonmarcos.superapp.shellclient.AdbWifiWrite.Why.KEEPER)"): e.append("W3 WirelessDebugKeeper's re-arm writes as an owner's tap")
    # W4
    b = body(t["wd"], "fun start(ctx: Context)")
    if not (b and "if (!armed(app)) { stop(app); return }" in b and b.find("if (!armed(app))") < b.find("hook(app)")): e.append("W4 WdKeeper.start hooks without the gate")
    m = re.search(r"fun armed\(ctx: Context\): Boolean = ([^\n]+)", t["wd"])
    if not (m and "ChannelAutoArm.enabled(ctx)" in m.group(1)): e.append("W4 WdKeeper.armed does not ask ChannelAutoArm.enabled")
    if not has(body(t["wd"], "fun stop(ctx: Context)"), "unhook(app)", "cancelUniqueWork(WORK)", "WdKeeperService.stop(app)"): e.append("W4 WdKeeper.stop leaves the callbacks, the job or the service running")
    if not has(body(t["wd"], "private fun unhook("), "unregisterContentObserver", "unregisterNetworkCallback", "hooked = false"): e.append("W4 WdKeeper.unhook does not unregister both callbacks")
    if not re.search(r"override fun onAvailable\(network: Network\) \{[^\n]*if \(armed\(app\)\) kick\(app, \"wifi-available\"\)", t["wd"]): e.append("W4 WdKeeper's Wi-Fi callback kicks without the gate")
    if re.search(r"p\(\w+\)(\.edit\(\))?\.(put|get)Boolean\(KEY_ARMED", t["wd"]): e.append("W4 WdKeeper keeps an armed pref of its own")
    if not has(t["wdsvc"], "if (!WdKeeper.armed(ctx)) { WdKeeper.stop(ctx); stopSelf(); return }"): e.append("W4 WdKeeperService's beat does not stop everything when the gate goes off")
    if not has(t["wd"], "WdKeeper.start(applicationContext) else WdKeeper.stop(applicationContext)"): e.append("W4 WdKeeperWorker leaves the keeper running when the gate is off")
    b = body(t["keeper"], "fun sync(")
    i = b.find("if (!ChannelAutoArm.enabled(app))") if b else -1
    seg = b[i:b.find("return@profile", i)] if i >= 0 else ""
    if not (seg and all(n in seg for n in ["cancelUniqueWork(UNIQUE_NAME)", "cancelUniqueWork(TICK_NAME)", "unregisterCallbacks(app)", "WdKeeper.stop(app)"]) and i < b.find("registerCallbacks(app)") and i < b.find("WdKeeper.start(app)")):
        e.append("W4 WirelessDebugKeeper.sync starts before the gate or its OFF branch leaves something running")
    if not has(body(t["keeper"], "private fun kick("), "if (!ChannelAutoArm.enabled(ctx)) return"): e.append("W4 WirelessDebugKeeper.kick ticks without the gate")
    if not has(body(t["keeper"], "private fun unregisterCallbacks("), "unregisterNetworkCallback", "unregisterContentObserver", "callbacksRegistered = false"): e.append("W4 WirelessDebugKeeper.unregisterCallbacks does not unregister both")
    if not has(body(t["keeper"], "fun doWork()"), "val gate = { ChannelAutoArm.enabled(ctx) }"): e.append("W4 WirelessDebugKeeper ticks on something other than the gate")
    if re.search(r'getSharedPreferences\("wd_keepalive"|FILE = "wd_keepalive"', strip(t["keeper"])): e.append("W4 WirelessDebugKeeper keeps a pref of its own")
    b = body(t["boot"], "override fun onReceive(")
    if not has(b, "ChannelAutoArm.enabled(context)) WorkManager", "ACTION_MY_PACKAGE_REPLACED"): e.append("W4 the boot / package-replaced receiver arms the plane without the gate")
    if "android.intent.action.MY_PACKAGE_REPLACED" not in t["kman"]: e.append("W4 the owner's receiver does not hear MY_PACKAGE_REPLACED (an update leaves the keepers out of line)")
    # W5
    if not re.search(r"fun enabled\(ctx: Context\): Boolean = effective\(parentOn\(ctx\), keepAlive\(ctx\)\)", t["arm"]): e.append("W5 ChannelAutoArm.enabled is not parent ON AND Keep alive ON")
    if not re.search(r"fun effective\(parentOn: Boolean, keepAliveOn: Boolean\): Boolean = parentOn && keepAliveOn\n", t["arm"]): e.append("W5 ChannelAutoArm.effective is not parentOn && keepAliveOn")
    i = t["arm"].find("fun declaredDefault(")
    dd = t["arm"][i:t["arm"].find("\n\n", i)] if i >= 0 else None
    if not has(dd, "isNullOrBlank()) false", 'optBoolean("default_on", false)', "getOrDefault(false)"): e.append("W5 the declared default is not OFF")
    if not has(body(t["arm"], "fun parentOn("), "getOrDefault(false)"): e.append("W5 an unreadable parent counts as ON")
    b = body(t["side"], "fun install(ctx: Context)")
    if not (b and "ChannelAutoArm.parentSwitch = { c -> com.diegonmarcos.cloudwebserver.PowerState.serverOn(c) }" in b and "watchParent(" in b
            and b.find("parentSwitch") < b.find("installAtProcessStart")): e.append("W5 the webserver does not make its Server switch the parent (before the gate is read)")
    if not has(body(t["side"], "private fun watchParent("), "onParentChanged(app)"): e.append("W5 a Server flip does not bring the keepers in line")
    if not has(body(t["side"], "fun onParentChanged("), "ChannelAutoArm.apply(ctx)"): e.append("W5 onParentChanged does not apply the gate")
    # W6
    m = re.search(r"\"wireless_debugging\" to Control\((.*?)\n        \),", strip(t["controls"]), re.S)
    if not (m and "if (!on) AdbSide.setKeeper(ctx, false)" in m.group(1) and "setKeeper(ctx, on)" not in m.group(1) and "setKeeper(ctx, true)" not in m.group(1)):
        e.append("W6 the SuperApp's Wireless debugging switch arms the keep-alive")
    b = body(strip(t["status"]), 'DActMsg(if (allKa) "Keep Alive All: turn OFF"')
    if b is None or "setKeepAlive(ctx, true)" in b or "setKeepAlive(ctx, !allKa)" in b or "setKeepAlive(ctx, false)" not in b:
        e.append("W6 Keep Alive All turns the ADB keep-alive ON")
    bad = re.compile(r"ChannelAutoArm|WdKeeper|WirelessDebugKeeper|PrivilegedPlane|HostShell|AdbWifiWrite|WirelessDebugging\b|LocalServerAutoStart|"
                     r"EmbeddedAdbChannel|AdbOwnerSide\.(setKeepAlive|startServer|install)|AdbSide\.(setKeeper|armPlane)|ShellClient\.arm")
    for k in ("hosted", "fhsuper", "fhlib"):
        hit = bad.search(strip(t[k]))
        if hit: e.append("W6 the FleetHost binding (%s) touches ADB: %s" % (F[k], hit.group(0)))
    # W7
    b = body(t["arm"], "fun migrate(ctx: Context)")
    if not has(b, 'getSharedPreferences("wd_keepalive"', 'remove("enabled")', 'getSharedPreferences("wd_keeper"', 'remove("armed")', "putBoolean(KEY_MIGRATED, true)"):
        e.append("W7 the migration does not clear every stale armed pref once")
    m = re.search(r"fun migrated\(alreadyDone: Boolean, explicitAt: Long, storedOn: Boolean\?\): Boolean\? =\s*([^\n]+)", t["arm"])
    if not (m and m.group(1).strip() == "if (alreadyDone) null else explicitAt > 0L && storedOn == true"): e.append("W7 the migration keeps an ON that nobody set explicitly")
    if not has(body(t["owner"], "fun installAtProcessStart("), "ChannelAutoArm.migrate(ctx)"): e.append("W7 the owner's process start does not migrate")
    if not has(body(t["arm"], "fun keepAlive("), "migrate(ctx)"): e.append("W7 a read before the owner's process start skips the migration")
    return e

real = {k: open(os.path.join(root, p), encoding="utf-8").read() for k, p in F.items()}
tree = load_tree()
for k, p in F.items():
    if p.endswith(".kt") and ("adb_wifi_enabled" in real[k] or "AdbWifiWrite" in real[k]): tree[p] = real[k]
errors = check(real, tree)
if not errors: print("ok     W1-W7 green on the real tree (%d sources name the key or the writer)" % len(tree))

# mutation self-test: every planted defect must turn its own check red
PLANT_WRITE = '\n    fun x(c: android.content.Context) { android.provider.Settings.Global.putInt(c.contentResolver, "adb_wifi_enabled", 1) }\n}'
MUT = [
    ("W1", "fhsuper", None, PLANT_WRITE),
    ("W1", "keeper", None, '\n    private const val K = "adb_wifi_enabled"\n    fun y() = "settings put global $K 1"\n}'),
    ("W1", "banking", 'wireless(ctx, item, on)', 'global(ctx, item, "adb_wifi_enabled", on) { null }'),
    ("W2", "helper", "!on || why != Why.KEEPER || gateOn", "!on || gateOn || true"),
    ("W2", "helper", "if (!allowed(on, why, gateOn)) { refused", "if (false) { refused"),
    ("W3", "host", "val gate = ChannelAutoArm.enabled(ctx)", "val gate = true"),
    ("W3", "ppw", "Keep alive ON.\n        if (!com.diegonmarcos.superapp.adbdebug.ChannelAutoArm.enabled(ctx)) {", "Keep alive ON.\n        if (false) {"),
    ("W3", "wdbg", "why != AdbWifiWrite.Why.KEEPER || !on || ChannelAutoArm.enabled(ctx)", "true"),
    ("W3", "switch", "why != AdbWifiWrite.Why.KEEPER || !on || gateOn()", "true"),
    ("W3", "dev", "else com.diegonmarcos.superapp.shellclient.AdbWifiWrite.Why.KEEPER", "else com.diegonmarcos.superapp.shellclient.AdbWifiWrite.Why.OWNER_TAP"),
    ("W3", "keeper", "why = com.diegonmarcos.superapp.shellclient.AdbWifiWrite.Why.KEEPER)", "why = com.diegonmarcos.superapp.shellclient.AdbWifiWrite.Why.OWNER_STATE_RESTORE)"),
    ("W4", "wd", "if (!armed(app)) { stop(app); return }", "if (false) { stop(app); return }"),
    ("W4", "wd", "        unhook(app)\n", "\n"),
    ("W4", "wd", "if (armed(app)) kick(app, \"wifi-available\")", "kick(app, \"wifi-available\")"),
    ("W4", "wd", "unregisterNetworkCallback(c)", "hashCode()"),
    ("W4", "wdsvc", "{ WdKeeper.stop(ctx); stopSelf(); return }", "{ stopSelf(); return }"),
    ("W4", "wd", "WdKeeper.start(applicationContext) else WdKeeper.stop(applicationContext)", "WdKeeper.start(applicationContext)"),
    ("W4", "keeper", "                unregisterCallbacks(app)\n", "\n"),
    ("W4", "keeper", "if (!ChannelAutoArm.enabled(ctx)) return", "if (false) return"),
    ("W4", "keeper", "val gate = { ChannelAutoArm.enabled(ctx) }", "val gate = { true }"),
    ("W4", "boot", "ACTION_MY_PACKAGE_REPLACED", "ACTION_PACKAGE_ADDED"),
    ("W4", "kman", "android.intent.action.MY_PACKAGE_REPLACED", "android.intent.action.X"),
    ("W4", "wd", "        heartbeat(app)\n        hook(app)", "        p(app).edit().putBoolean(KEY_ARMED, true).apply()\n        heartbeat(app)\n        hook(app)"),
    ("W5", "arm", "= effective(parentOn(ctx), keepAlive(ctx))", "= keepAlive(ctx)"),
    ("W5", "arm", "Boolean = parentOn && keepAliveOn\n", "Boolean = keepAliveOn\n"),
    ("W5", "arm", 'optBoolean("default_on", false)', 'optBoolean("default_on", true)'),
    ("W5", "side", "ChannelAutoArm.parentSwitch = { c -> com.diegonmarcos.cloudwebserver.PowerState.serverOn(c) }", "Unit"),
    ("W5", "side", "if (now != last) { last = now; onParentChanged(app) }", "if (now != last) { last = now }"),
    ("W6", "controls", "if (!on) AdbSide.setKeeper(ctx, false)", "AdbSide.setKeeper(ctx, on)"),
    ("W6", "status", 'if (allKa) { runCatching { AdbOwnerSide.setKeepAlive(ctx, false) }', 'if (allKa || true) { runCatching { AdbOwnerSide.setKeepAlive(ctx, !allKa) }'),
    ("W6", "hosted", None, "\nfun z(c: android.content.Context) = com.diegonmarcos.superapp.adbdebug.ChannelAutoArm.set(c, true)\n"),
    ("W6", "fhsuper", None, "\nfun z(c: android.content.Context) = com.diegonmarcos.superapp.adbside.AdbSide.setKeeper(c, true)\n"),
    ("W7", "arm", 'remove("armed")', 'remove("x")'),
    ("W7", "arm", "if (alreadyDone) null else explicitAt > 0L && storedOn == true", "if (alreadyDone) null else storedOn == true"),
    ("W7", "owner", "runCatching { com.diegonmarcos.superapp.adbdebug.ChannelAutoArm.migrate(ctx) }", "Unit"),
]
caught = 0
for tag, key, a, b in MUT:
    t = dict(real)
    if a is None:
        src = real[key]
        t[key] = (src.rstrip()[:-1] + b) if b.endswith("}") and src.rstrip().endswith("}") else src + b
    else:
        if a not in real[key]: errors.append("self-test: %s anchor missing in %s: %s" % (tag, F[key], a[:60])); continue
        t[key] = real[key].replace(a, b, 1)
    tr = dict(tree); tr[F[key]] = t[key]
    if not any(x.startswith(tag) for x in check(t, tr)): errors.append("self-test: planted %s defect in %s was not caught (%s)" % (tag, F[key], (a or "append")[:50]))
    else: caught += 1
if errors:
    for x in errors: print("FAIL " + x)
    sys.exit(1)
print("test-adb-wifi-arm-gate-2118: W1-W7 green, %d planted defects caught" % caught)
PY
