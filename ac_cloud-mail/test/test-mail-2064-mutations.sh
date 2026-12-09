#!/bin/sh
# #2064: every planted defect of test/mutations-2064.json still finds its target exactly once in the source, so the
# mutation workflow (mail-2064-mutation.yml) can never pass because a mutation silently stopped applying.
# Self-test: a target that is absent, or present twice, must make this script fail.
set -eu
here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../.." && pwd)"
check() {
python3 -I - "$1" "$2" <<'PY'
import json, sys
spec, root = sys.argv[1], sys.argv[2]
bad = 0
m = json.load(open(spec))["mutations"]
assert m, "no mutations declared"
for name, x in m.items():
    try:
        s = open(f"{root}/{x['file']}", encoding="utf-8").read()
    except OSError:
        print(f"FAIL {name}: {x['file']} missing"); bad += 1; continue
    n = s.count(x["from"])
    if n != 1:
        print(f"FAIL {name}: target found {n} times in {x['file']}"); bad += 1
    elif x["from"] == x["to"]:
        print(f"FAIL {name}: the mutation changes nothing"); bad += 1
    else:
        print(f"ok   {name}")
sys.exit(1 if bad else 0)
PY
}
check "$here/mutations-2064.json" "$root"
# self-test: a spec whose target is absent must fail
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
python3 -I - "$here/mutations-2064.json" "$tmp/bad.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
k = next(iter(d["mutations"]))
d["mutations"][k]["from"] = "#2064-this-text-is-not-in-the-source#"
json.dump(d, open(sys.argv[2], "w"))
PY
if check "$tmp/bad.json" "$root" >/dev/null 2>&1; then echo "FAIL self-test: an absent target passed"; exit 1; fi
echo "self-test ok: an absent target is caught"
