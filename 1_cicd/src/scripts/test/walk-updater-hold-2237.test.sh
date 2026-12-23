#!/usr/bin/env bash
# Guard (#2237): no emulator walk can have the in-app updater replace its APK under test.
#   G1 every unattended self-installer consults the emulator hold (libs:updater BackgroundGate.mayRun -> EmulatorHold; a fork's own UpdateWorker names the marker)
#   G2 every workflow that boots a device and installs an APK either boots it with android-emulator-runner (ranchu: the hold applies) or sources walk-no-autoupdate.sh
#   G3 a walk that arms the marker (the updater is its subject) says why ("# walk-autoupdate-kept: <reason>") or sources walk-no-autoupdate.sh
# Each rule has a mutant on the real files that must be refused.
set -eu
cd "$(dirname "$0")/../../../.."
python3 - <<'PY'
import glob, os, re, subprocess, sys
MARKER = "cloud-updater-on-emulator"
GATE = "ab_cloud-libs-shared/libs/updater/src/main/java/com/diegonmarcos/superapp/updater/BackgroundGate.kt"
INSTALL = re.compile(r"^[^#\n]*(\badb\b[^\n|;]*\binstall(-multiple)?\b|\bpm install\b)", re.M)
SOURCED = re.compile(r"^[^#\n]*\. .*walk-no-autoupdate\.sh\"?; *no_autoupdate", re.M)
KEPT = re.compile(r"^\s*# walk-autoupdate-kept: .+", re.M)

BOOT = re.compile(r"^[^#\n]*(android-emulator-runner|redroid/redroid|\bemulator\s+(-avd\b|@)|avdmanager\s+create)", re.M)

def read(p):
    with open(p, encoding="utf-8", errors="replace") as f: return f.read()

workers = subprocess.check_output(["git", "ls-files", "*/UpdateWorker.kt"], text=True).split()
scripts = [p for p in subprocess.check_output(["git", "ls-files", "*.sh", "*.py"], text=True).split() if os.path.isfile(p)]
files = {p: read(p) for p in workers + [GATE]}
walks = {}   # workflow -> the files it runs that install an APK
for wf in sorted(glob.glob("1_cicd/src/cicd/*.yml")):
    text = read(wf)
    refs = {r.lstrip("./") for r in re.findall(r"[\w./-]+\.(?:sh|py)\b", text)}
    ran = set()
    for r in refs:
        hit = [r] if os.path.isfile(r) else [s for s in scripts if s.endswith("/" + os.path.basename(r)) and "/test" in s]
        if len(hit) == 1 and os.path.basename(hit[0]) != "build.sh": ran.add(hit[0])   # an app's build.sh is its command library: its adb/emulator verbs are not run by naming it
    runs = [p for p in [wf] + sorted(ran) if INSTALL.search(read(p))]
    if runs and any(BOOT.search(read(p)) for p in [wf] + sorted(ran)):
        walks[wf] = sorted({wf, *ran})
        for p in walks[wf]: files[p] = read(p)

def violations(files):
    bad = []
    if "EmulatorHold.held()" not in files[GATE]: bad.append("G1 BackgroundGate.mayRun does not consult EmulatorHold")
    for w in workers:
        if "BackgroundGate.mayRun" not in files[w] and MARKER not in files[w]: bad.append("G1 " + w + " installs unattended without the emulator hold")
    for wf, ps in walks.items():
        text = "\n".join(files[p] for p in ps)
        sourced = any(SOURCED.search(files[p]) for p in ps)
        if "android-emulator-runner" not in files[wf] and not sourced: bad.append("G2 " + wf + " installs outside android-emulator-runner without no_autoupdate")
        if MARKER in text and not sourced and not KEPT.search(text): bad.append("G3 " + wf + " arms the updater on the emulator without saying why")
    return bad

fail = 0
def ok(c, msg):
    global fail
    print(("  PASS: " if c else "  FAIL: ") + msg)
    fail += 0 if c else 1

real = violations(files)
ok(len(walks) >= 100, "%d installing workflows were judged" % len(walks))
ok(not real, "the real tree: " + ("; ".join(real) or "no violation"))
def refused(rule, path, text):
    return any(v.startswith(rule) for v in violations({**files, path: text}))
ok(refused("G1", GATE, files[GATE].replace("EmulatorHold.held()", "false")), "mutant: the gate without the hold is refused")
ok(workers and refused("G1", workers[0], "class UpdateWorker"), "mutant: a self-installer without the hold is refused")
runner = next(w for w in walks if "android-emulator-runner" in files[w] and MARKER not in "".join(files[p] for p in walks[w]) and not any(SOURCED.search(files[p]) for p in walks[w]))
ok(refused("G2", runner, files[runner].replace("uses: reactivecircus/android-emulator-runner@v2", "run: docker run -d redroid/redroid:14")), "mutant: a walk off the emulator runner without no_autoupdate is refused")
ok(refused("G3", runner, files[runner] + "\n          adb shell touch /data/local/tmp/" + MARKER + "\n"), "mutant: a walk arming the marker without a reason is refused")
sys.exit(1 if fail else 0)
PY
