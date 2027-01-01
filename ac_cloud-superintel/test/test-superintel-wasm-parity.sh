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

STRING = re.compile(r'<string name="([^"]+)"[^>]*>(.*?)</string>', re.S)
RES = "app/src/main/res/values/strings.xml"
SHARED = "app/src/commonMain/composeResources/values/strings.xml"
PALETTE = "app/src/commonMain/kotlin/com/diegonmarcos/cloudsuperintel/SiColors.kt"

def unescaped(v):   # Android writes an apostrophe \', Compose resources write it bare
    return v.replace("\\'", "'")

def resources(files):
    bad = ["%s carries Android escaping, which Compose resources would print" % n for n, v in STRING.findall(files[SHARED]) if "\\'" in v]
    here = dict(STRING.findall(files[RES]))
    bad += ["%s differs between res and composeResources" % n for n, v in STRING.findall(files[SHARED]) if n in here and unescaped(here[n]) != v]
    xml = dict(re.findall(r'<color name="(\w+)">#(\w{8})</color>', files["app/src/main/res/values/colors.xml"]))
    kt = {n: v for v, n in re.findall(r"Color\(0x(\w{8})\)\s*// (\w+)", files[PALETTE])}
    bad += ["colour %s differs between colors.xml and SiColors" % n for n in sorted(set(xml) | set(kt)) if xml.get(n) != kt.get(n)]
    return bad + ([] if xml else ["no colour read"])

def parity(files):
    every = "\n".join(files.values())
    # #2524 a page id of before that is no Kotlin literal any more is declared data: build.json's page_aliases names where it leads.
    bj = json.load(open(os.path.join(APP, "build.json"), encoding="utf-8"))
    every += "\n" + "\n".join(k for s in bj["ui"]["sections"] for k in s.get("page_aliases", {}))
    strings = {}
    for p, s in files.items():
        if p.endswith("/values/strings.xml"):   # res/values (what Android reads) and composeResources/values (the shared screens)
            strings.update((n, unescaped(v)) for n, v in STRING.findall(s))
    bad = ["composable gone: " + c for c in frozen["composables"] if not re.search(r"\bfun\s+(?:<[^>]*>\s+)?(?:[\w.]+\.)?(?:platform)?%s\b" % c, every)]
    bad += ["literal gone: " + l for l in frozen["literals"] if l not in every]
    bad += ["string resource gone or changed: " + n for n, v in frozen["strings"].items() if strings.get(n) != unescaped(v) and v not in every]
    return bad

def seams(files):
    def names(part, kind):
        return {m for p, s in files.items() if p.startswith("app/src/" + part + "/")
                for m in re.findall(r"\b%s\s+(?:inline\s+)?(?:fun|val)\s+(?:<[^>]*>\s+)?(\w+)" % kind, s)}
    want = names("commonMain", "expect")
    parts = ["main"] + (["wasmJsMain"] if os.path.isdir(os.path.join(APP, "app/src/wasmJsMain")) else [])
    return ["%s has no %s half" % (n, part) for part in parts for n in sorted(want - names(part, "actual"))] + ([] if want else ["no seam found"])

files = dict(sources(["commonMain", "main"]), **sources(["commonMain", "main"], ".xml"))
halves = dict(files, **sources(["wasmJsMain"]))   # the browser halves count for the seams only, never for parity
fails = 0
def check(name, bad):
    global fails
    print(("ok   " if not bad else "FAIL ") + name + ("" if not bad else ": " + "; ".join(bad[:8])))
    fails += bool(bad)

check("every screen and field of the previous version is kept (%d composables, %d literals, %d string resources)"
      % (len(frozen["composables"]), len(frozen["literals"]), len(frozen["strings"])), parity(files))
check("every seam has its platform halves", seams(halves))
check("the shared strings and colours match what Android reads", resources(files))

def mutated(source, needle, to):
    return {p: s.replace(needle, to) for p, s in source.items()}

check("a dropped literal turns parity red", [] if parity(mutated(files, "si-feed-live", "x")) else ["not red"])
check("an Android escape in a shared string turns it red", [] if resources(mutated(files, "SuperIntel has no", "SuperIntel\\'s no")) else ["not red"])
check("a changed colour turns it red", [] if resources(mutated(files, "Color(0xFF7EE2A8)", "Color(0xFF7EE2A9)")) else ["not red"])
check("a changed duplicate string turns it red", [] if resources({**files, RES: files[RES].replace(">Reply<", ">Answer<")}) else ["not red"])
check("a dropped screen turns parity red", [] if parity(mutated(files, "fun SiShell", "fun Shell")) else ["not red"])
check("a missing Android half turns the seams red", [] if seams(mutated(halves, "actual fun feedLive", "fun feedLive")) else ["not red"])
check("a missing browser half turns the seams red", [] if seams({p: s.replace("actual fun feedLive", "fun feedLive") if "/wasmJsMain/" in p else s for p, s in halves.items()}) else ["not red"])
print("all passed" if not fails else "%d failed" % fails)
sys.exit(1 if fails else 0)
PY
