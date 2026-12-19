#!/usr/bin/env bash
# #2178 the emulator-image action retries a truncated system-image download and still fails when the image never arrives.
# Ship Cloud Nix-on-Droid 50499275108 attempt 1: sdkmanager said "Premature EOF" and exited 0, the AVD had no image.
# A fake sdkmanager (no network) stands in for Google's repository.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
python3 -I - "$ROOT" "$W" <<'PY'
import os, re, subprocess, sys, stat
root, w = sys.argv[1:3]
fails = 0
def ok(c, m):
    global fails
    print("%-6s %s" % ("ok" if c else "FAIL", m))
    if not c: fails += 1
act = open(os.path.join(root, "1_cicd/src/actions/emulator-image/action.yml")).read()
body = act.split("      run: |\n", 1)[1]
script = "\n".join(l[8:] if l.startswith("        ") else l for l in body.splitlines()) + "\n"
open(os.path.join(w, "step.sh"), "w").write(script)

def run(fail_first, mode="eof", attempts="3", s=script):
    sdk = os.path.join(w, "sdk-%s-%s-%s" % (fail_first, mode, attempts)); os.makedirs(sdk + "/bin", exist_ok=True)
    cnt = os.path.join(sdk, "count")
    fake = r'''#!/bin/bash
d="$ANDROID_HOME/system-images/android-34/google_apis/x86_64"
case "$1" in
  --list_installed) [ -s "$d/system.img" ] && echo "system-images;android-34;google_apis;x86_64 | 1 |" ; exit 0 ;;
  --install)
    n=$(( $(cat "%(cnt)s" 2>/dev/null || echo 0) + 1 )); echo $n > "%(cnt)s"
    mkdir -p "$d"
    if [ $n -le %(ff)d ]; then
      case "%(mode)s" in
        eof) echo "Warning: An error occurred while preparing SDK package Google APIs Intel x86_64 Atom System Image: Premature EOF." >&2; : > "$d/system.img"; exit 0 ;;
        rc) exit 1 ;;
        empty) mkdir -p "$d"; exit 0 ;;
      esac
    fi
    echo img > "$d/system.img"; echo p=1 > "$d/source.properties"; exit 0 ;;
esac''' % dict(cnt=cnt, ff=fail_first, mode=mode)
    p = sdk + "/bin/sdkmanager"; open(p, "w").write(fake); os.chmod(p, 0o755)
    env = dict(os.environ, ANDROID_HOME=sdk, PATH=sdk + "/bin:" + os.environ["PATH"], API="34", ARCH="x86_64", TARGET="google_apis",
               ATTEMPTS=attempts, SDK_RETRY_PAUSE="0", RUNNER_TEMP=sdk)
    r = subprocess.run(["bash", "-e", "-o", "pipefail", "-c", s], env=env, capture_output=True, text=True)
    n = int(open(cnt).read()) if os.path.exists(cnt) else 0
    return r.returncode, n, r.stdout + r.stderr
rc, n, _ = run(0); ok(rc == 0 and n == 1, "E1 a whole image installs on the first try (1 install)")
rc, n, _ = run(2); ok(rc == 0 and n == 3, "E2 two truncated downloads (Premature EOF, exit 0) are retried and the third wins (the 50499275108 case)")
rc, n, out = run(9); ok(rc == 1 and n == 3 and "could not be installed after 3 attempts" in out, "E3 mutant: an image that never arrives is still RED after the declared attempts")
rc, n, _ = run(1, "rc"); ok(rc == 0 and n == 2, "E4 a failing sdkmanager exit is retried")
rc, n, out = run(9, "empty"); ok(rc == 1, "E5 mutant: sdkmanager exits 0 with no image on disk is red, not trusted")
rc, n, out = run(9, "eof", "1"); ok(rc == 1 and n == 1, "E6 mutant: one attempt means one try, then red")
# wiring: every terminal emulator test installs the image first, from src, dist and the live workflow
for f in ("test-terminal-upgrade-unpack", "test-terminal-target-sdk", "test-terminal-fresh-install"):
    for p in ("1_cicd/src/cicd/%s.yml" % f, "1_cicd/dist/cicd/%s.yml" % f, ".github/workflows/%s.yml" % f):
        s = open(os.path.join(root, p)).read()
        i, j = s.find("uses: ./.ci-actions/.github/actions/emulator-image"), s.find("uses: reactivecircus/android-emulator-runner")
        ok(0 < i < j, "W1 %s installs the image before the emulator" % p)
        c = s.find("path: .ci-actions")
        ok(0 < c < i, "W2 %s fetches the action (sparse checkout beside the workspace) before using it: a reusable test workflow has no checkout" % p)
print("== RESULT(#2178 emulator image): %s ==" % ("held" if fails == 0 else "%d check(s) failed" % fails))
sys.exit(1 if fails else 0)
PY
