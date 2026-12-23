#!/usr/bin/env bash
# #2207 the wasm page's document bundle (web/build.gradle.kts genDocs) carries every C3Doc the shared pages read by name, from files that exist,
# and the Android source (PlatformDataSource.kt) answers the same set: one name list, two targets.
set -u
. "$(dirname "${BASH_SOURCE[0]}")/c3src.sh"
A="$(cd "$(dirname "$0")/.." && pwd)"
python3 - "$A" <<'PY'
from c3src import at
import json, os, re, sys
a = sys.argv[1]
enum = open(at(a + "/app/src/main/java/com/diegonmarcos/cloudc3/cloud/C3DataSource.kt")).read()
names = re.findall(r"^\s+([A-Z0-9_]+),?\s*$", enum[enum.index("enum class C3Doc"):], re.M)
web = open(a + "/web/build.gradle.kts").read()
android = open(at(a + "/app/src/main/java/com/diegonmarcos/cloudc3/cloud/PlatformDataSource.kt")).read()
bad = []
for n in names:
    if '"%s" to' % n not in web: bad.append("genDocs has no entry for C3Doc.%s" % n)
    if "C3Doc.%s ->" % n not in android: bad.append("the Android source has no arm for C3Doc.%s" % n)
for f in re.findall(r'(?:text|obj)\("([a-z_0-9]+\.json)"\)', web):
    if not os.path.isfile(a + "/data/" + f): bad.append("genDocs reads data/%s which is absent" % f)
if len(names) < 32: bad.append("C3Doc lost documents: %d" % len(names))
for b in bad: print("  FAIL  " + b)
print(("FAIL" if bad else "PASS") + "  test-c3-web-docs: %d documents" % len(names))
sys.exit(1 if bad else 0)
PY
