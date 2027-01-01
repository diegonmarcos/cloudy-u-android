#!/usr/bin/env bash
# #2490 field parity while the screens move from app/src/main to app/src/commonMain (one Compose UI for the APK and the web build). Every
# composable, string literal and string resource the app held before (test/data/previous-screens-2490.json) is still in its sources, and
# every platform seam has an Android half. The browser halves are checked once app/src/wasmJsMain exists. Each check has a mutation that
# must turn it red.
# Usage: test-superintel-wasm-parity.sh
set -uo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export APP="$(cd "$here/.." && pwd)"
exec python3 -I - <<'PY'
import json, os, re, sys

APP = os.environ["APP"]

def sources(sets, ext=".kt"):
    out = {}
    for s in sets:
        for d, _, fs in os.walk(os.path.join(APP, "app/src", s)):
            for f in fs:
                if f.endswith(ext):
                    with open(os.path.join(d, f), encoding="utf-8") as h:
                        out[os.path.relpath(os.path.join(d, f), APP)] = h.read()
    return out

frozen = json.load(open(os.path.join(APP, "test/data/previous-screens-2490.json"), encoding="utf-8"))

def parity(files):
    every = "\n".join(files.values())
    strings = {}
    for p, s in files.items():
        if p.endswith("strings.xml"):
            strings.update(re.findall(r'<string name="([^"]+)"[^>]*>(.*?)</string>', s, re.S))
    bad = ["composable gone: " + c for c in frozen["composables"] if not re.search(r"\bfun\s+(?:<[^>]*>\s+)?(?:[\w.]+\.)?(?:platform)?%s\b" % c, every)]
    bad += ["literal gone: " + l for l in frozen["literals"] if l not in every]
    bad += ["string resource gone or changed: " + n for n, v in frozen["strings"].items() if strings.get(n) != v and v not in every]
    return bad

def seams(files):
    def names(part, kind):
        return {m for p, s in files.items() if p.startswith("app/src/" + part + "/")
                for m in re.findall(r"\b%s\s+(?:inline\s+)?(?:fun|val)\s+(?:<[^>]*>\s+)?(\w+)" % kind, s)}
    want = names("commonMain", "expect")
    parts = ["main"] + (["wasmJsMain"] if os.path.isdir(os.path.join(APP, "app/src/wasmJsMain")) else [])
    return ["%s has no %s half" % (n, part) for part in parts for n in sorted(want - names(part, "actual"))] + ([] if want else ["no seam found"])

files = dict(sources(["commonMain", "main"]), **sources(["main"], "strings.xml"))
fails = 0
def check(name, bad):
    global fails
    print(("ok   " if not bad else "FAIL ") + name + ("" if not bad else ": " + "; ".join(bad[:8])))
    fails += bool(bad)

check("every screen and field of the previous version is kept (%d composables, %d literals, %d string resources)"
      % (len(frozen["composables"]), len(frozen["literals"]), len(frozen["strings"])), parity(files))
check("every seam has its platform halves", seams(files))

def mutated(source, needle, to):
    return {p: s.replace(needle, to) for p, s in source.items()}

check("a dropped literal turns parity red", [] if parity(mutated(files, "si-feed-live", "x")) else ["not red"])
check("a dropped screen turns parity red", [] if parity(mutated(files, "fun SiShell", "fun Shell")) else ["not red"])
check("a missing Android half turns the seams red", [] if seams(mutated(files, "actual fun feedLive", "fun feedLive")) else ["not red"])
print("all passed" if not fails else "%d failed" % fails)
sys.exit(1 if fails else 0)
PY
