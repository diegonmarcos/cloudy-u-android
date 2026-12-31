#!/usr/bin/env bash
# #2490 field parity: the screens moved from app/src/main to app/src/commonMain (one Compose UI for the APK and the web build). Every
# composable and every string literal the screens held before (test/data/previous-screens-2490.json) is still in the app's sources, and every
# platform seam has an Android and a browser half. Each check has a mutation that must turn it red.
# Usage: test-tasks-wasm-parity.sh
set -uo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export APP="$(cd "$here/.." && pwd)"
exec python3 -I - <<'PY'
import json, os, re, sys

APP = os.environ["APP"]
# tags renamed with the move: the views draw the visitor's own tasks in a browser, so their tags no longer say what the APK's fixture is
RENAMED = lambda s: "view_" + s[len("mock_"):] if s.startswith("mock_") else s
# literals that only spelled an Android call the move replaced by a shared one
REPLACED = {"%.1f MB": "} MB\"", "%d KB": "} KB\"",
            # code the literal scan reads between two quotes, renamed with its seam
            " + NoteTime.label(card.created, now) + ": " + platformNoteLabel(card.created, now) + ",
            "Cloud Mail refused the request (${it.javaClass.simpleName})": "Cloud Mail refused the request (${it::class.simpleName})",
            "\\\"${c.name}\\\" is sample data. It is deleted with all its lists and tasks and is not seeded again.":
                "\\\"$name\\\" is sample data. It is deleted with all its lists and tasks and is not seeded again."}

def sources(sets):
    out = {}
    for s in sets:
        for d, _, fs in os.walk(os.path.join(APP, "app/src", s)):
            for f in fs:
                if f.endswith(".kt"):
                    with open(os.path.join(d, f), encoding="utf-8") as h:
                        out[os.path.relpath(os.path.join(d, f), APP)] = h.read()
    return out

frozen = json.load(open(os.path.join(APP, "test/data/previous-screens-2490.json"), encoding="utf-8"))

def parity(files):
    every = "\n".join(files.values())
    bad = ["composable gone: " + c for c in frozen["composables"] if not re.search(r"\bfun\s+(?:[\w.]+\.)?(?:platform)?%s\b" % c, every)]
    bad += ["literal gone: " + l for l in frozen["literals"] if REPLACED.get(l, RENAMED(l)) not in every]
    return bad

def seams(files):
    def names(part, kind):
        return {m for p, s in files.items() if p.startswith("app/src/" + part + "/") for m in re.findall(r"\b%s\s+fun\s+(platform\w+)" % kind, s)}
    want = names("commonMain", "expect")
    return ["%s has no %s half" % (n, part) for part in ("main", "wasmJsMain") for n in sorted(want - names(part, "actual"))] + ([] if want else ["no seam found"])

files = sources(["commonMain", "main"])
everything = dict(files, **sources(["wasmJsMain"]))
fails = 0
def check(name, bad):
    global fails
    print(("ok   " if not bad else "FAIL ") + name + ("" if not bad else ": " + "; ".join(bad[:8])))
    fails += bool(bad)

check("every screen and field of the previous version is kept (%d composables, %d literals)" % (len(frozen["composables"]), len(frozen["literals"])), parity(files))
check("every seam has an Android and a browser half", seams(everything))

def mutated(source, needle, to):
    hit = next(p for p, s in source.items() if needle in s)
    return dict(source, **{hit: source[hit].replace(needle, to)})

check("a dropped field turns parity red", [] if parity(mutated(files, "Mailboxes / labels", "Mail")) else ["not red"])
check("a dropped screen turns parity red", [] if parity(mutated(files, "fun KanbanView", "fun Kanban")) else ["not red"])
check("a missing browser half turns the seams red", [] if seams(mutated(everything, "actual fun platformLegacyWeb", "fun legacy")) else ["not red"])
print("all passed" if not fails else "%d failed" % fails)
sys.exit(1 if fails else 0)
PY
