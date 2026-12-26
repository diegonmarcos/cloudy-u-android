#!/usr/bin/env bash
# #2207 the web build's document bundle (build.json::web.docs, #2358) carries every C3Doc the shared pages read by name, from sources that exist,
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
cfg = json.load(open(a + "/build.json"))
docs = cfg["web"]["docs"]
android = open(at(a + "/app/src/main/java/com/diegonmarcos/cloudc3/cloud/PlatformDataSource.kt")).read()
bad = []
for n in names:
    if n not in docs: bad.append("web.docs has no entry for C3Doc.%s" % n)
    if "C3Doc.%s ->" % n not in android: bad.append("the Android source has no arm for C3Doc.%s" % n)
for n, src in docs.items():
    if src.startswith("build.json::"):
        v = cfg
        for k in src[len("build.json::"):].split("."):
            v = v.get(k) if isinstance(v, dict) else None
        if v is None: bad.append("web.docs.%s names %s, which is absent" % (n, src))
    elif not os.path.isfile(os.path.join(a, src)): bad.append("web.docs.%s reads %s which is absent" % (n, src))
if len(names) < 32: bad.append("C3Doc lost documents: %d" % len(names))
for b in bad: print("  FAIL  " + b)
print(("FAIL" if bad else "PASS") + "  test-c3-web-docs: %d documents" % len(names))
sys.exit(1 if bad else 0)
PY
