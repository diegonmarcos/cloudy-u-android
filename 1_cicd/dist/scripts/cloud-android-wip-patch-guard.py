# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-wip-patch-guard.py ───
#!/usr/bin/env python3
"""cloud-android-wip-patch-guard -- #2216: no probe patch is left behind on main.

A lib batch is compiled on both targets before the ONE push that ships it by committing it as a patch under 1_cicd/src/data/wip/ (a path no
ship watches) and dispatching wasm-platform-compile.yml with patch_path (the probe applies it in the runner, commits nothing back). The real
push removes the patch in the same commit. This guard fails when a file under that directory was first committed more than MAX_DAYS ago.

  W1  every file under 1_cicd/src/data/wip/ was first added to git at most MAX_DAYS (7) days ago (a file git does not know yet is new)
  W2  every file there is a probe patch: *.patch or *.patch.gz.b64 (nothing else is parked there; README.md documents the directory)

USAGE  cloud-android-wip-patch-guard.py [ROOT]      env WIP_GUARD_NOW (epoch seconds) overrides the clock, for the test
EXIT   0 pass - 1 fail
"""
import os, subprocess, sys, time

WIP = "1_cicd/src/data/wip"
MAX_DAYS = 7


def first_added(root, rel):
    out = subprocess.run(["git", "-C", root, "log", "--diff-filter=A", "--follow", "--format=%ct", "--", rel],
                         capture_output=True, text=True).stdout.split()
    return int(out[-1]) if out else None


def main(root):
    now = int(os.environ.get("WIP_GUARD_NOW") or time.time())
    base = os.path.join(root, WIP)
    fails, n = [], 0
    if os.path.isdir(base):
        for d, _, files in os.walk(base):
            for f in sorted(files):
                if d == base and f == "README.md":
                    continue
                n += 1
                rel = os.path.relpath(os.path.join(d, f), root)
                if not (f.endswith(".patch") or f.endswith(".patch.gz.b64")):
                    fails.append("FAIL W2 %s is not a probe patch (*.patch or *.patch.gz.b64): nothing else is parked in %s" % (rel, WIP))
                t = first_added(root, rel)
                if t is not None and now - t > MAX_DAYS * 86400:
                    fails.append("FAIL W1 %s was committed %.1f days ago (max %d): push the batch it probes (removing the patch in that commit) or delete it"
                                 % (rel, (now - t) / 86400.0, MAX_DAYS))
    print("wip patches: %d file(s) under %s, max age %d days" % (n, WIP, MAX_DAYS))
    for f in fails:
        print(f)
    print("wip patches: %s" % ("HELD" if not fails else "%d failure(s)" % len(fails)))
    return 1 if fails else 0


if __name__ == "__main__":
    sys.dont_write_bytecode = True
    r = sys.argv[1] if len(sys.argv) > 1 else os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../.."))
    sys.exit(main(r))
