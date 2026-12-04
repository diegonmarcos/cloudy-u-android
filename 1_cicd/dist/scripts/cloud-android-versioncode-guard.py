# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-versioncode-guard.py ───
#!/usr/bin/env python3
"""cloud-android-versioncode-guard -- #1783 P5: versionCode and BuildConfig stamps are deterministic and never go down.

  check            every app gradle file with `def codeFinal` is either on the deterministic block (reads
                   FLEET_SOURCE_TIME / the HEAD commit time, floored at version-floor.json::floor, no wall clock in
                   versionCode, BUILD_TIMESTAMP or STACK_GRADLE_CONFIG_MS) or listed in `pending`; `pending` may only
                   shrink (a file that is migrated must be removed from it: progress is written down) and may name
                   no file that is already migrated. The block's floor constant equals the data file's.
                   Monotonic: the block's formula, evaluated on a time series, never yields a value below the floor
                   and never decreases.
  apply <file>...  rewrite the old wall-clock block of those gradle files to the deterministic block and drop them
                   from `pending`; a file already on the deterministic block is brought to the current block (#2049: the
                   fleet versionName) in place.
  #2049 the fleet version rule (version-floor.json::rule): versionName = "<build.json android.version_name MAJOR.MINOR>.
                   <the source minute the versionCode counts>", so every published build bumps it; check holds every
                   migrated file to `def fleetVersionName` and `versionName "${fleetVersionName(...)}..."`.
USAGE  cloud-android-versioncode-guard.py [--root R] check | apply FILE...
"""
import json, os, re, subprocess, sys

DATA = "1_cicd/src/data/version-floor.json"
OLD_CODE = re.compile(r"def codeFinal = \{ ->.*?\n\}\(\)\n", re.S)
NEW_MARK = "FLEET_SOURCE_TIME"
NAME_MARK = "def fleetVersionName"
CUR_BLOCK = re.compile(r"// #1783 P5: deterministic version\..*?\ndef codeFinal = \{ ->.*?\n\}\(\)\n(?:// #2049 the fleet version rule.*?\ndef fleetVersionName = \{.*?\n\}\n)?", re.S)
NAME_LINE = re.compile(r'(versionName\s+)"\$\{([\w.]+)\.version_name\} \(sha-\$\{shortSha\}\)"')
BARE_NAME_LINE = re.compile(r'(versionName\s+)([\w.]+\.version_name)\s*$', re.M)
USES_NAME = re.compile(r'^\s*versionName\s+"?\$?\{?fleetVersionName\(', re.M)


def block(floor, tick=60):
    return f'''// #1783 P5: deterministic version. The SOURCE commit time (FLEET_SOURCE_TIME 'yyyyMMdd.HHmmss' UTC, else COMMS_BUILD_TIMESTAMP,
// else the HEAD commit's committer time, else the wall clock for a local build): the same commit always builds the same code,
// floored at {floor} (1_cicd/src/data/version-floor.json, above every code published before) so an installed app is never offered a lower one.
def fleetSourceTime = {{ ->
    def fmt = java.time.format.DateTimeFormatter.ofPattern('yyyyMMdd.HHmmss')
    def stamp = System.getenv('FLEET_SOURCE_TIME') ?: System.getenv('COMMS_BUILD_TIMESTAMP')
    if (stamp) {{
        try {{ return java.time.LocalDateTime.parse(stamp, fmt) }} catch (ignored) {{ }}
    }}
    try {{
        def ct = providers.exec {{
            commandLine 'git', 'show', '-s', '--format=%ct', 'HEAD'
            ignoreExitValue = true
        }}.standardOutput.asText.get().trim()
        if (ct) return java.time.LocalDateTime.ofEpochSecond(Long.parseLong(ct), 0, java.time.ZoneOffset.UTC)
    }} catch (ignored) {{ }}
    return java.time.LocalDateTime.now(java.time.ZoneOffset.UTC)
}}()
// #2049 counted in {tick}-second ticks (version-floor.json::rule.tick_seconds): two commits made in the same tick share a code.
def codeFinal = {{ ->
    def base = java.time.LocalDateTime.of(2026, 1, 1, 0, 0)
    long mins = Math.floorDiv(java.time.Duration.between(base, fleetSourceTime).getSeconds(), {tick}L)
    return (int) Math.max({floor}L, 3000000L + mins)
}}()
// #2049 the fleet version rule (1_cicd/src/data/version-floor.json::rule): versionName = "<declared MAJOR.MINOR>.<minute>", the minute
// being the one versionCode counts (codeFinal - 3000000), so every published build bumps it. An undeclared version fails the build.
def fleetVersionName = {{ declared ->
    def m = ((declared ?: '') as String) =~ /^v?(\d+)(?:\.(\d+))?/
    if (!m.find()) throw new GradleException("#2049 build.json::android.version_name is not declared (semantic MAJOR.MINOR[.PATCH]): '${{declared}}'")
    return "${{m.group(1)}}.${{m.group(2) ?: '0'}}.${{codeFinal - 3000000}}"
}}
'''


def tick_of(cfg):
    """#2049 version-floor.json::rule.tick_seconds (60 when undeclared: the first rule's minute)."""
    v = (cfg or {}).get("rule", {}).get("tick_seconds", 60)
    return v if isinstance(v, int) and v > 0 else 60


def code(root, f):
    p = os.path.join(root, f)
    if os.path.exists(p):
        return open(p).read()
    return subprocess.run(["git", "-C", root, "show", ":" + f], capture_output=True, text=True).stdout   # sparse checkout: read the index


def migrated(t):
    return NEW_MARK in t and "def codeFinal" in t


def named(t):
    """#2049 on the fleet version rule: the block defines fleetVersionName and the versionName line uses it."""
    return NAME_MARK in t and bool(USES_NAME.search(t))


def upgrade(t, floor, tick=60):
    """A migrated file brought to the current block (fleetVersionName) and its versionName line onto the rule."""
    assert CUR_BLOCK.search(t), "deterministic block not found"
    t = CUR_BLOCK.sub(lambda m: block(floor, tick), t, count=1)
    t = NAME_LINE.sub(lambda m: '%s"${fleetVersionName(%s.version_name)} (sha-${shortSha})"' % (m.group(1), m.group(2)), t)
    return BARE_NAME_LINE.sub(lambda m: '%sfleetVersionName(%s)' % (m.group(1), m.group(2)), t)


def apply(root, files):
    cfg = json.load(open(os.path.join(root, DATA)))
    for f in files:
        t = code(root, f)
        if migrated(t):
            u = upgrade(t, cfg["floor"], tick_of(cfg))
            if u != t:
                open(os.path.join(root, f), "w").write(u)
                print("upgraded", f)
            else:
                print("already migrated", f)
        else:
            assert OLD_CODE.search(t), f"{f}: old codeFinal block not found"
            t = OLD_CODE.sub(lambda m: block(cfg["floor"], tick_of(cfg)), t, count=1)
            n = t.count('def buildTimestamp = new java.text.SimpleDateFormat')
            t = re.sub(r"def buildTimestamp = new java\.text\.SimpleDateFormat\((.*?)\)\.with \{\n\s*setTimeZone\(.*?\)\n\s*format\(new java\.util\.Date\(\)\)\n\}",
                       lambda m: "def buildTimestamp = new java.text.SimpleDateFormat(%s).with {\n    setTimeZone(java.util.TimeZone.getTimeZone('UTC'))\n    format(java.util.Date.from(fleetSourceTime.toInstant(java.time.ZoneOffset.UTC)))\n}" % m.group(1), t, flags=re.S)
            t = t.replace('"${System.currentTimeMillis() - gradleScriptStartMs}L"', '"0L"')
            t = upgrade(t, cfg["floor"], tick_of(cfg))
            open(os.path.join(root, f), "w").write(t)
            print("migrated", f)
        if f in cfg["pending"]:
            cfg["pending"].remove(f)
    json.dump(cfg, open(os.path.join(root, DATA), "w"), indent=2, ensure_ascii=False)
    open(os.path.join(root, DATA), "a").write("\n")
    return 0


def tracked(root):
    out = subprocess.run(["git", "-C", root, "grep", "--cached", "-l", "def codeFinal", "--", "*.gradle", "*.gradle.kts"], capture_output=True, text=True).stdout
    return [l for l in out.split() if l]


def evaluate(floor, minutes):
    return max(floor, 3000000 + minutes)


def check(root):
    cfg = json.load(open(os.path.join(root, DATA)))
    floor, pending, bad = cfg["floor"], set(cfg["pending"]), []
    for f in tracked(root):
        t = code(root, f)
        if f in pending:
            if migrated(t):
                bad.append(f"{f} is migrated but still in version-floor.json::pending: remove it (progress is written down)")
            continue
        if not migrated(t):
            bad.append(f"{f} still derives versionCode from the wall clock and is not in pending (a new app takes the deterministic block: cloud-android-versioncode-guard.py apply {f})")
            continue
        seg = t[t.index("def fleetSourceTime"):t.index("}()", t.index("def codeFinal")) + 3] if "def fleetSourceTime" in t else ""
        if f"Math.max({floor}L," not in seg:
            bad.append(f"{f}: versionCode is not floored at {floor}")
        body = re.sub(r"//.*", "", seg)
        if re.search(r"currentTimeMillis|new java\.util\.Date\(\)", body):
            bad.append(f"{f}: a wall clock call inside the versionCode block")
        if re.search(r"format\(new java\.util\.Date\(\)\)", t) or "currentTimeMillis() - gradleScriptStartMs" in t:
            bad.append(f"{f}: BUILD_TIMESTAMP / STACK_GRADLE_CONFIG_MS still read the wall clock")
        if not named(t):
            bad.append(f"{f}: versionName is not on the #2049 fleet version rule (def fleetVersionName + versionName \"${{fleetVersionName(...)}}\"): cloud-android-versioncode-guard.py apply {f}")
        elif block(floor, tick_of(cfg)) not in t:
            bad.append(f"{f}: the version block differs from the engine's (cloud-android-versioncode-guard.py apply {f})")
    tr = set(tracked(root))
    for f in pending:
        if f not in tr:
            bad.append(f"pending names {f}, which has no codeFinal block any more: remove it")
    # monotonic + floor on a time series (the block's own formula)
    prev = 0
    for m in range(-100000, 400000, 997):
        v = evaluate(floor, 462240 + m)
        if v < floor or v < prev:
            bad.append(f"formula not monotonic/floored at minute offset {m}: {v}")
            break
        prev = v
    # the floor is above any code the old scheme could have published before floor_utc
    import datetime
    t0 = datetime.datetime.strptime(cfg["floor_utc"], "%Y-%m-%dT%H:%M:%SZ")
    mins = int((t0 - datetime.datetime(2026, 1, 1)).total_seconds() // 60)
    if floor != 3000000 + mins:
        bad.append(f"floor {floor} != 3000000 + minutes to {cfg['floor_utc']} ({3000000 + mins})")
    print(f"version codes: {len(tracked(root)) - len(pending)} deterministic, {len(pending)} pending, floor {floor}")
    for m in bad:
        print("VIOLATION " + m)
    print("version code guard: %s" % ("HELD" if not bad else f"{len(bad)} violation(s)"))
    return 1 if bad else 0


def main(a):
    root = "."
    if a[:1] == ["--root"]:
        root, a = a[1], a[2:]
    if a[:1] == ["check"]:
        return check(root)
    if a[:1] == ["apply"] and len(a) > 1:
        return apply(root, a[1:])
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
