#!/usr/bin/env bash
# Tester (Ship SuperApp job 149748752610): the Notify card composables load off the main thread and RESUME ON IT.
# A composition effect that does withContext(Dispatchers.IO) is resumed from the IO worker; under the Compose test
# environment that resume sends the snapshot apply notifications on the worker and runs a frame there beside the main
# thread's measure: "performMeasureAndLayout called during measure layout" (NotifyPage1672Test 1, x86_64). Static contract,
# each check proven red by a mutation of an in-memory copy:
#   R1 helper     launcher/OffMain.kt runs the block on the IO executor and resumes through a post to the main looper
#   R2 callers    AppGlyph (icon), RowAvatar (avatar) and DayTimelinesSource (the Weather badge's timelines) use loadOffMain
#   R3 no_hop     no Notify card renderer resumes a composition effect from an IO thread (no withContext(Dispatchers.*))
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
export ROOT="$APP"
exec python3 -I - <<'PY'
import os, re, sys
ROOT = os.environ["ROOT"]; M = "app/src/main/java/com/diegonmarcos/superapp/"; L = M + "launcher/"
FILES = {"off": L + "OffMain.kt", "notify": L + "AggregatorNotify.kt", "badges": L + "BadgeCards.kt", "bg": L + "BackgroundAppsPanel.kt",
         "alarms": L + "LiveAlarmCards.kt", "shade": L + "ShadeCard.kt", "day": M + "daytimelines/DayTimelinesCard.kt"}
def load(): return {k: open(os.path.join(ROOT, p), encoding="utf-8").read() for k, p in FILES.items()}
def code(t): return re.sub(r"(?<![:\"])//[^\n]*|/\*.*?\*/", "", t, flags=re.S)
def need(where, text, toks): return ["%s lacks: %s" % (where, t) for t in toks if t not in text]

def r1(f):
    o = code(f["off"])
    bad = need("OffMain.kt", o, ["internal suspend fun <T> loadOffMain(block: () -> T): T = suspendCancellableCoroutine", "Handler(Looper.getMainLooper())",
        "Dispatchers.IO.asExecutor().execute", "main.post { if (c.isActive) c.resumeWith(r) }"])
    if re.search(r"execute \{[^}]*c\.resume", o.replace("main.post { if (c.isActive) c.resumeWith(r) }", "")): bad.append("resumes on the IO thread")
    return bad

def r2(f):
    n = code(f["notify"]); d = code(f["day"])
    bad = need("AppGlyph", n, ["icon = loadOffMain { AppIconCache.load(ctx, pkg) }"])
    bad += need("RowAvatar", n, ["img = loadOffMain {"])
    bad += need("DayTimelinesSource", d, ["com.diegonmarcos.superapp.launcher.loadOffMain { runCatching { DayRepo.snapshot(ctx, allowFetch = allowFetch) }"])
    return bad

def r3(f):
    return ["%s resumes an effect from an IO thread: %s" % (FILES[k], m.group(0)) for k in ("notify", "badges", "bg", "alarms", "shade", "day")
            for m in re.finditer(r"withContext\(Dispatchers\.\w+\)", code(f[k]))]

TESTS = [("R1 helper", r1), ("R2 callers", r2), ("R3 no_hop", r3)]
MUT = [
    ("the helper resumes on the worker", "R1 helper", "off", "main.post { if (c.isActive) c.resumeWith(r) }", "c.resumeWith(r)"),
    ("the helper runs the block on main", "R1 helper", "off", "Dispatchers.IO.asExecutor().execute", "main.post"),
    ("the icon load back on withContext", "R2 callers", "notify", "icon = loadOffMain { AppIconCache.load(ctx, pkg) }", "icon = withContext(Dispatchers.IO) { AppIconCache.load(ctx, pkg) }"),
    ("the avatar load back on withContext", "R3 no_hop", "notify", "img = loadOffMain {", "img = withContext(Dispatchers.IO) {"),
    ("the timelines load back on withContext", "R2 callers", "day", "com.diegonmarcos.superapp.launcher.loadOffMain { runCatching", "withContext(Dispatchers.IO) { runCatching"),
    ("a background card hops to IO", "R3 no_hop", "bg", "    val tint = appTint(pkg, c.decl.label)\n", "    val tint = appTint(pkg, c.decl.label)\n    LaunchedEffect(pkg) { withContext(Dispatchers.Default) { } }\n"),
]
def run(f): return {n: fn(f) for n, fn in TESTS}
base = load(); fails = 0
for n, r in run(base).items():
    print(("  PASS: " if not r else "  FAIL: ") + n + ("" if not r else " -- " + "; ".join(r))); fails += bool(r)
for name, target, key, old, new in MUT:
    f = dict(base)
    if old not in f[key]: print("  FAIL: mutation anchor missing: " + name); fails += 1; continue
    f[key] = f[key].replace(old, new, 1)
    red = [n for n, r in run(f).items() if r]
    if target in red: print("  PASS: mutation red: %s (%s)" % (name, target))
    else: print("  FAIL: mutation stayed green: %s (red: %s)" % (name, red)); fails += 1
print("%d passed, %d failed" % (len(TESTS) + len(MUT) - fails, fails))
sys.exit(1 if fails else 0)
PY
