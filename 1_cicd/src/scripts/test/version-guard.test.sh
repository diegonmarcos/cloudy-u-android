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
# end to end through the CLI on a fixture repo (no release: first publish)
import os, subprocess
r = w + "/repo"; os.makedirs(r + "/1_cicd/src/data"); os.makedirs(r + "/ac_cloud-x")
json.dump(cfg, open(r + "/1_cicd/src/data/version-floor.json", "w"))
json.dump({"android": {"version_name": "0.1.0-dev"}, "release": {"gh_release": {"asset_name": "X.apk"}}}, open(r + "/ac_cloud-x/build.json", "w"))
stub = w + "/gh-stub"
open(stub, "w").write("#!/bin/sh\necho \"${GH_STUB_ERR:-release not found}\" >&2\nexit 1\n"); os.chmod(stub, 0o755)
env = dict(os.environ, FLEET_SOURCE_TIME="20261204.103400", VERSION_GUARD_GH=stub)
env.pop("COMMS_BUILD_TIMESTAMP", None)
m = vg.minute_of(vg.datetime.datetime(2026, 12, 4, 10, 34), cfg["floor"])
okapk = apk(w + "/ok.apk", "p", 3000000 + m, "0.1.%d (sha-abc)" % m)
badapk = apk(w + "/bad.apk", "p", 1, "0.1.0-dev (sha-abc)")
run = lambda a: subprocess.run([sys.executable, "-I", g_path, "--root", r, "apk", "ac_cloud-x", "", "", a], env=env, capture_output=True, text=True, cwd=w)
ok(run(okapk).returncode == 0, "CLI: an APK on the rule passes (no release yet: a first publish)")
ok(run(badapk).returncode == 1, "CLI: M10 an off-rule APK fails the ship")
env["GH_STUB_ERR"] = "HTTP 502"
o = run(okapk); ok(o.returncode == 0 and "::warning::" in o.stdout, "CLI: an unreadable release warns and still checks the rule")
print()
print("== RESULT(#2049 fleet version guard): %s ==" % ("held" if fails == 0 else "%d check(s) failed" % fails))
sys.exit(1 if fails else 0)
PY
