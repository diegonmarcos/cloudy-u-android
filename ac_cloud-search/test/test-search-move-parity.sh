#!/usr/bin/env bash
# #2502 field parity of the move to commonMain: every string, drawable, colour, composable, function and literal the screens named before
# the move (app/src/test/resources/ui-before-move-2502.json) is still named by the app's sources, whichever root now holds it; every one of
# those names a resource is still declared. A dropped one is planted and must go red. python3 only, no network, no build.
set -uo pipefail
APP="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
python3 - "$APP" <<'PY'
import glob, json, os, re, sys

app = sys.argv[1]
was = json.load(open(os.path.join(app, "app/src/test/resources/ui-before-move-2502.json"), encoding="utf-8"))
roots = [os.path.join(app, "app/src", r) for r in ("main/java", "commonMain/kotlin", "assistant/kotlin", "androidMain/kotlin")]
now = "\n".join(
    "\n".join(l for l in open(p, encoding="utf-8").read().split("\n") if not re.match(r"\s*(\*|//|/\*|import )", l))
    for r in roots for p in sorted(glob.glob(os.path.join(r, "**", "*.kt"), recursive=True)))
res = lambda f: set(re.findall(r'name="(\w+)"', open(os.path.join(app, "app/src/main/res/values", f), encoding="utf-8").read()))
renamed = was["renamed"]

def lost(src):
    literals = {m for l in src.split("\n") for m in re.findall(r'"((?:[^"\\]|\\.)*)"', l)}
    names = set(re.findall(r"\bfun (?:<[\w, ]+> )?(?:[\w.]+\.)?(\w+)\(", src))
    bad = []
    for kind in ("strings", "drawables", "colors"):
        bad += ["%s %s is no longer named" % (kind[:-1], n) for n in was[kind] if renamed.get(n, n) not in literals and "R.%s.%s" % (kind[:-1], n) not in src]
    bad += ["composable %s is gone" % n for n in was["composables"] if was["replaced"].get(n, n) not in names]
    bad += ["function %s is gone" % n for n in was["functions"] if was["replaced"].get(n, n) not in names]
    bad += ["literal %r is gone" % n for n in was["literals"] if renamed.get(n, n) not in literals]
    return bad

bad = lost(now)
for n in was["strings"]:
    if n != "app_name" and renamed.get(n, n) not in res("strings.xml"):   # app_name is build.gradle's resValue
        bad.append("string %s is not declared" % n)
for n in was["colors"]:
    if n not in res("colors.xml"):
        bad.append("colour %s is not declared" % n)
for n in was["drawables"]:
    if not os.path.isfile(os.path.join(app, "app/src/main/res/drawable", n + ".xml")):
        bad.append("drawable %s is not there" % n)
if not lost(now.replace('"agents_copy"', '"x"')):
    bad.append("MUT a dropped string passed")
for b in bad:
    print("  FAIL  " + b)
print("test-search-move-parity: %d failure(s)" % len(bad))
sys.exit(1 if bad else 0)
PY
