# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-lint-libs-ceiling.py ───
#!/usr/bin/env python3
"""#2208 P1c: merge the `LIBCEILING <lib> <n>` lines of a lint-libs generation log into lint-libs-ceiling.json."""
import json, sys

p = "1_cicd/src/data/lint-libs-ceiling.json"
d = json.load(open(p))
for line in open(sys.argv[1]):
    if line.startswith("LIBCEILING "):
        _, lib, n = line.split()
        d[lib] = int(n)
json.dump(dict(sorted(d.items(), key=lambda x: (x[0] != "_doc", x[0]))), open(p, "w"), indent=1)
