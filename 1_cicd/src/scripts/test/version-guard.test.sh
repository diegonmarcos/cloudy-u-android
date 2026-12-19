#!/usr/bin/env bash
# #2049 the fleet version guard goes red on each way a published version can be wrong: undeclared, off the rule, or not
# above the published build. Builds real (unsigned) APK zips with a binary AndroidManifest.xml, no SDK tool, no network.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
G="$ROOT/1_cicd/src/scripts/cloud-android-version-guard.py"
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
python3 -I - "$G" "$ROOT/1_cicd/src/data/version-floor.json" "$W" <<'PY'
import importlib.util, io, json, struct, sys, zipfile
g_path, data, w = sys.argv[1:4]
spec = importlib.util.spec_from_file_location("vg", g_path); vg = importlib.util.module_from_spec(spec); spec.loader.exec_module(vg)
cfg = json.load(open(data))
fails = 0
def ok(c, m):
    global fails
    print(("ok     " if c else "FAIL   ") + m); fails += 0 if c else 1

def axml(pkg, code, name, utf8=True):
    """A minimal binary AndroidManifest.xml: string pool, resource map, <manifest package versionCode versionName>."""
    strs = ["versionCode", "versionName", "package", "manifest", pkg, name]
    if utf8:
        body = b"".join(bytes([len(s), len(s.encode())]) + s.encode() + b"\0" for s in strs)
    else:
        body = b"".join(struct.pack("<H", len(s)) + s.encode("utf-16-le") + b"\0\0" for s in strs)
    body += b"\0" * (-len(body) % 4)
    offs, o = [], 0
    for s in strs:
        offs.append(o); o += (2 + len(s.encode()) + 1) if utf8 else (2 + 2 * len(s) + 2)
    hsize = 28
    sp = struct.pack("<HHIIIIII", 1, hsize, hsize + 4 * len(strs) + len(body), len(strs), 0, 0x100 if utf8 else 0, hsize + 4 * len(strs), 0) + struct.pack("<%dI" % len(strs), *offs) + body
    rm = struct.pack("<HHI", 0x180, 8, 8 + 8) + struct.pack("<II", 0x0101021B, 0x0101021C)
    attrs = struct.pack("<IIIHBBI", 0xFFFFFFFF, 0, 0xFFFFFFFF, 8, 0, 0x10, code) \
          + struct.pack("<IIIHBBI", 0xFFFFFFFF, 1, 5, 8, 0, 0x03, 5) \
          + struct.pack("<IIIHBBI", 0xFFFFFFFF, 2, 4, 8, 0, 0x03, 4)
    el = struct.pack("<HHIII", 0x102, 16, 36 + len(attrs), 1, 0xFFFFFFFF) + struct.pack("<IIHHHHHH", 0xFFFFFFFF, 3, 20, 20, 3, 0, 0, 0) + attrs
    doc = sp + rm + el
    return struct.pack("<HHI", 3, 8, 8 + len(doc)) + doc

def apk(path, *a, **k):
    with zipfile.ZipFile(path, "w") as z: z.writestr("AndroidManifest.xml", axml(*a, **k))
    return path

# the reader
for utf8 in (True, False):
    p = apk(w + "/r.apk", "com.x.y", 3484474, "0.1.484474 (sha-abcd1234)", utf8=utf8)
    ok(vg.read_apk(p) == ("com.x.y", 3484474, "0.1.484474 (sha-abcd1234)"), "reads package, versionCode, versionName (%s pool)" % ("utf-8" if utf8 else "utf-16"))

minute = 484474
want = vg.expected(cfg, "0.1.0-dev", None, minute)
ok(want == (3484474, "0.1.484474"), "the rule: 0.1.0-dev at minute %d -> code 3484474, name 0.1.484474" % minute)
ok(vg.expected(cfg, "26.6.2", 210000000, minute) == (210484474, "26.6.484474"), "a declared base keeps a fork above its old codes")
ok(vg.expected(cfg, "93", None, minute)[1] == "93.0.484474", "a bare MAJOR reads as MAJOR.0")
pub = ("com.x.y", 3484000, "0.1.484000 (sha-1)")
good = ("com.x.y", 3484474, "0.1.484474 (sha-abcd1234)")
ok(vg.judge(cfg, "ac_cloud-x", good, want, pub, False) == [], "baseline: on the rule and above the published build is green")
ok(vg.judge(cfg, "ac_cloud-x", good, want, None, False) == [], "a first publish only has to be on the rule")
ok(vg.judge(cfg, "ac_cloud-x", ("p", 3484474, "0.1.484474 (sha-a)-debug"), want, pub, False) == [], "a build-type suffix after the sha is fine")
# mutations
def red(got, w_, p_, same, m, app="ac_cloud-x"):
    ok(vg.judge(cfg, app, got, w_, p_, same) != [], m + " goes red")
red(("p", 3484474, "0.1.0-dev (sha-a)"), want, pub, False, "M1 a static declared versionName (v0.1.0-dev forever)")
red(("p", 3484474, None), want, pub, False, "M2 no versionName at all (version not declared)")
red(good, vg.expected(cfg, None, None, minute), pub, False, "M3 build.json declares no version_name")
red(("p", 1, "0.1.484474 (sha-a)"), want, None, False, "M4 a versionCode off the rule (apk build 1)")
red(("p", 3484474, "0.1.484475 (sha-a)"), want, pub, False, "M5 a versionName patch that is not the source minute")
red(good, want, ("p", 3484474, "x"), False, "M6 a versionCode equal to the published one from another commit")
red(good, want, ("p", 3490000, "x"), False, "M7 a versionCode below the published one")
red(("p", 3484474, "0.1.484474 (sha-a)"), want, ("p", 34838674, "x"), False, "M8 a fork code below its old x10 codes")
ok(vg.judge(cfg, "ac_cloud-x", good, want, ("p", 3484474, "x"), True) == [], "the same source commit rebuilt may publish an equal code")
pend = next(iter(cfg["rule"]["pending"]))
ok(vg.judge(cfg, pend, ("p", 5, "upstream 1.2"), (None, "undeclared"), ("p", 4, "x"), False) == [], "a pending app is held to goes-up only")
red(("p", 3, "upstream 1.2"), (None, "undeclared"), ("p", 4, "x"), False, "M9 a pending app whose code goes down", app=pend)
# #2049 follow-up: two commits made in the same MINUTE (Ship Cloud Me 47320615640: 5ad248429 and 200513228, both 10:56 UTC,
# both versionCode 3485925, the second refused as "not greater than the published"). The rule counts rule.tick_seconds.
D = vg.datetime.datetime
tick = vg.tick_seconds(cfg)
ok(tick == 1, "C0 the rule counts seconds (rule.tick_seconds = 1)")
def code_at(c, t_, base=None, tk=None):
    return vg.expected(c, "0.1", base, vg.minute_of(t_, c["floor"], tk if tk is not None else vg.tick_seconds(c)))
t1, t2 = D(2026, 12, 4, 10, 56, 10), D(2026, 12, 4, 10, 56, 40)
w1, w2 = code_at(cfg, t1), code_at(cfg, t2)
ok(w2[0] > w1[0], "C1 two commits 30 s apart in the same minute get different codes, the later one higher (%d > %d)" % (w2[0], w1[0]))
g2 = ("p", w2[0], w2[1] + " (sha-b)")
ok(vg.judge(cfg, "ac_cloud-x", g2, w2, ("p", w1[0], w1[1] + " (sha-a)"), False) == [], "C2 the second commit of the minute publishes over the first")
m1, m2 = code_at(cfg, t1, tk=60), code_at(cfg, t2, tk=60)
ok(m1[0] == m2[0] and vg.judge(cfg, "ac_cloud-x", ("p", m2[0], m2[1] + " (sha-b)"), m2, ("p", m1[0], "x"), False) != [],
   "M11 a 60-second tick goes red: the second commit of the minute cannot publish")
c60 = json.loads(json.dumps(cfg)); c60["rule"].pop("tick_seconds", None)
ok(vg.tick_seconds(c60) == 60 and code_at(c60, t1)[0] == code_at(c60, t2)[0], "M12 an undeclared tick falls back to the minute, which collides (so the declaration is what fixes it)")
for later in (D(2026, 12, 4, 11, 0), D(2027, 6, 1), D(2030, 1, 1)):
    ok(code_at(cfg, later)[0] >= code_at(cfg, later, tk=60)[0], "C3 every code goes up across the switch (%s: seconds >= minutes)" % later.date())
ok(code_at(cfg, D(2026, 12, 4, 10, 56, 10))[0] > 3485925, "C4 the first code after the switch is above Cloud Me's published 3485925")
ok(code_at(cfg, D(2086, 12, 31), base=210000000)[0] < 2147483647, "C5 the highest base (Cloud Matrix 210000000) stays in Android's int range through 2086")
ok(code_at(cfg, D(2088, 1, 1), base=210000000)[0] > 2147483647, "C5 (and the bound is real: it leaves it by 2088)")
# #2049 follow-up: the same commit's other ABI already published the asset (Ship Cloud Matrix 47340043892: x86_64 checked against
# the arm64 build of the same run, 239159688 '26.6.29159688 (sha-7dd01322)', while the .source asset still named an older commit)
H = "7dd013229aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
ok(vg.same_source(None, ("p", 239159688, "26.6.29159688 (sha-7dd01322)"), H), "S1 the published name's sha is this commit: same source")
ok(vg.same_source(H, ("p", 1, "x"), H), "S2 the .source naming this commit is still enough")
ok(not vg.same_source("200513228", ("p", 239159688, "26.6.29159688 (sha-20051322)"), H), "S3 mutation goes red: another commit's build is not the same source")
ok(not vg.same_source(None, ("p", 1, "26.6.1 (sha-7dd0132)"), "1dd013229"), "S4 mutation goes red: a short sha that is not a prefix of HEAD")
ok(not vg.same_source(None, ("p", 1, "26.6.1"), H), "S5 mutation goes red: no sha in the name and no .source")
ok(not vg.same_source(None, ("p", 1, "26.6.1 (sha-7dd01322)"), ""), "S6 mutation goes red: no HEAD known")
# end to end through the CLI on a fixture repo (no release: first publish)
import os, subprocess
r = w + "/repo"; os.makedirs(r + "/1_cicd/src/data"); os.makedirs(r + "/ac_cloud-x")
json.dump(cfg, open(r + "/1_cicd/src/data/version-floor.json", "w"))
json.dump({"android": {"version_name": "0.1.0-dev"}, "release": {"gh_release": {"asset_name": "X.apk"}}}, open(r + "/ac_cloud-x/build.json", "w"))
stub = w + "/gh-stub"
open(stub, "w").write("#!/bin/sh\necho \"${GH_STUB_ERR:-release not found}\" >&2\nexit 1\n"); os.chmod(stub, 0o755)
env = dict(os.environ, FLEET_SOURCE_TIME="20261204.103400", VERSION_GUARD_GH=stub)
env.pop("COMMS_BUILD_TIMESTAMP", None)
m = vg.minute_of(vg.datetime.datetime(2026, 12, 4, 10, 34), cfg["floor"], vg.tick_seconds(cfg))
okapk = apk(w + "/ok.apk", "p", 3000000 + m, "0.1.%d (sha-abc)" % m)
badapk = apk(w + "/bad.apk", "p", 1, "0.1.0-dev (sha-abc)")
run = lambda a: subprocess.run([sys.executable, "-I", g_path, "--root", r, "apk", "ac_cloud-x", "", "", a], env=env, capture_output=True, text=True, cwd=w)
ok(run(okapk).returncode == 0, "CLI: an APK on the rule passes (no release yet: a first publish)")
ok(run(badapk).returncode == 1, "CLI: M10 an off-rule APK fails the ship")
env["GH_STUB_ERR"] = "HTTP 502"
o = run(okapk); ok(o.returncode == 0 and "::warning::" in o.stdout, "CLI: an unreadable release warns and still checks the rule")
# rule.pending only shrinks, and an app that left it builds with the rule: Cloud Code (Cordova) applies fleet-version.gradle in
# build-extras.gradle and no longer ships the hand-bumped build.json::android.version_code (Ship Cloud Code 47298262015:
# "versionCode 9 is not greater than the published 9", the goes-up-only hold on a rebuild without a bump).
import re
root = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(data))))
WAS_PENDING = {"ac_cloud-office", "ac_cloud-code", "ac_cloud-termux", "ac_cloud-nix-on-droid", "ab_cloud-libs-shared/lib-apks", "a_solutions/ae-tool_termux-boot"}
def pending_ok(c):
    return set(c["rule"]["pending"]) <= WAS_PENDING
def code_on_rule(c, extras):
    return ("ac_cloud-code" not in c["rule"]["pending"]
            and re.search(r"apply from: new File\(rootProject\.projectDir, '\.\./\.\./\.\./1_cicd/src/gradle/fleet-version\.gradle'\)", extras) is not None
            and "output.versionCode.set(fleetVersionCode as Integer)" in extras
            and 'output.versionName.set("${fleetVersionName} (sha-${shortSha})")' in extras
            and "android.version_code as Integer" not in extras)
extras = open(os.path.join(root, "ac_cloud-code/build-extras.gradle")).read()
ok(pending_ok(cfg), "F1 rule.pending only shrinks (no app joins it)")
ok(code_on_rule(cfg, extras), "F2 Cloud Code builds with the fleet rule and is not pending")
c2 = json.loads(json.dumps(cfg)); c2["rule"]["pending"]["ac_cloud-new"] = "x"
ok(not pending_ok(c2), "F1 mutation goes red: an app added to rule.pending")
c2 = json.loads(json.dumps(cfg)); c2["rule"]["pending"]["ac_cloud-code"] = "x"
ok(not code_on_rule(c2, extras), "F2 mutation goes red: Cloud Code back in rule.pending")
ok(not code_on_rule(cfg, extras.replace("output.versionCode.set(fleetVersionCode as Integer)", "output.versionCode.set(cloudBuildJson.android.version_code as Integer)")),
   "F2 mutation goes red: Cloud Code ships the hand-bumped version_code again")
ok(not code_on_rule(cfg, extras.replace("apply from: new File(rootProject.projectDir, '../../../1_cicd/src/gradle/fleet-version.gradle')", "")),
   "F2 mutation goes red: the rule script is not applied")
ok(not code_on_rule(cfg, extras.replace('output.versionName.set("${fleetVersionName} (sha-${shortSha})")', 'output.versionName.set("${cloudBuildJson.android.version_name} (sha-${shortSha})")')),
   "F2 mutation goes red: the versionName is the static declared one")
# #2050 Cloud Unix Termux Boot is the fleet's own build (every value from build.json), not upstream's: it applies
# fleet-version.gradle and left rule.pending. Its pinned android.version_code 1 failed Ship 47426652755 ("versionCode 1 is
# not greater than the published 1") on the first rebuild after #2049. The APK file name keeps the space-free fleetVersionName
# because the ship loops over $(find ... -name '*.apk') unquoted.
boot = open(os.path.join(root, "a_solutions/ae-tool_termux-boot/app/build.gradle")).read()
def boot_on_rule(c, g):
    return ("a_solutions/ae-tool_termux-boot" not in c["rule"]["pending"]
            and "1_cicd/src/gradle/fleet-version.gradle" in g and re.search(r"^apply from: \{", g, re.M) is not None
            and re.search(r"^\s*versionCode fleetVersionCode\s*$", g, re.M) is not None
            and 'versionName "${fleetVersionName} (sha-${shortSha})"' in g
            and "cfg.version_code" not in g and "cfg.version_name" not in g
            and '"cloud-unix-termux-boot_v" + fleetVersionName' in g)
ok(boot_on_rule(cfg, boot), "F3 Termux Boot builds with the fleet rule and is not pending")
c2 = json.loads(json.dumps(cfg)); c2["rule"]["pending"]["a_solutions/ae-tool_termux-boot"] = "x"
ok(not boot_on_rule(c2, boot), "F3 mutation goes red: Termux Boot back in rule.pending")
ok(not boot_on_rule(cfg, boot.replace("versionCode fleetVersionCode", "versionCode cfg.version_code")),
   "F3 mutation goes red: Termux Boot ships the pinned version_code again")
ok(not boot_on_rule(cfg, boot.replace('versionName "${fleetVersionName} (sha-${shortSha})"', "versionName cfg.version_name")),
   "F3 mutation goes red: the versionName is the static declared one")
ok(not boot_on_rule(cfg, re.sub(r"^apply from: \{.*?\}\(\)\n", "", boot, count=1, flags=re.M | re.S)),
   "F3 mutation goes red: the rule script is not applied")
ok(not boot_on_rule(cfg, boot.replace('"cloud-unix-termux-boot_v" + fleetVersionName', '"cloud-unix-termux-boot_v" + variant.versionName')),
   "F3 mutation goes red: the APK file name carries the versionName's space")
# #2178 Cloud Terminal and Cloud Nix-on-Droid computed versionCode in MINUTES (their own cloudVersionCode) while the rule counts
# rule.tick_seconds: the second commit of a minute got the published code and Ship Cloud Terminal 50475559888 failed "versionCode
# 3507499 is not greater than the published 3507499". Both now count the rule's ticks, read from version-floor.json.
def fork_on_rule(g):
    return ("FLEET_SOURCE_TIME" in g and "COMMS_BUILD_TIMESTAMP" in g and "version-floor.json" in g and "tick_seconds" in g
            and "floorDiv(java.time.Duration.between(base, built).getSeconds(), tick)" in g and "toMinutes" not in g)
for app in ("ac_cloud-termux", "ac_cloud-nix-on-droid"):
    g = open(os.path.join(root, app, "build.gradle")).read()
    ok(fork_on_rule(g), "G1 %s counts the fleet rule's ticks (seconds), never minutes" % app)
    ok(not fork_on_rule(g.replace("getSeconds(), tick)", "toMinutes(), tick)")), "G1 mutation goes red: %s counts minutes again" % app)
    ok(not fork_on_rule(g.replace("tick_seconds", "tick_minutes")), "G1 mutation goes red: %s ignores the declared tick" % app)
    ok(not fork_on_rule(g.replace("FLEET_SOURCE_TIME", "X_TIME")), "G1 mutation goes red: %s ignores the source commit time" % app)
# the arithmetic of that gradle, for two commits of one minute (the failing case of Ship 50475559888)
t1, t2 = D(2026, 12, 19, 10, 19, 7), D(2026, 12, 19, 10, 19, 55)
ok(code_at(cfg, t2)[0] > code_at(cfg, t1)[0], "G2 two commits of one minute (10:19:07, 10:19:55) get rising codes under the rule the forks now apply")
ok(code_at(cfg, t1)[0] > 3507499, "G2 the first code of the new rule is above the 3507499 the minute rule published")
print()
print("== RESULT(#2049 fleet version guard): %s ==" % ("held" if fails == 0 else "%d check(s) failed" % fails))
sys.exit(1 if fails else 0)
PY
