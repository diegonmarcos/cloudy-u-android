# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-prebuild-js-lint.sh ───
#!/bin/sh
# cloud-android-prebuild-js-lint <app-dir> — #2208 P1c: the JS/TS lint stack for the apps whose build is not a plain compile
# (code: biome, chat: eslint). Declaration: 1_cicd/src/data/lint-js.json::js[<app>] {tool, version, install?}. The tool is pinned (the
# version its own package.json pins), its findings are counted per rule and compared with the shrink-only baseline
# 1_cicd/src/data/lint-js-baseline.json ({"<app>|<rule>": count}) by the coverage guard's findings mode: a count above is new (red),
# a count below is stale (red: lower it), a tool that crashes is red.
#   --print   print the counts as the baseline JSON instead of comparing (how a baseline is learned from a CI run)
set -eu
APP="${1:?usage: cloud-android-prebuild-js-lint.sh <app-dir> [--print]}"
MODE="${2:-}"
ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
DATA="$ROOT/1_cicd/src/data/lint-js.json"
q() { jq -r --arg a "$APP" ".js[\$a].$1 // empty" "$DATA"; }
tool="$(q tool)"; ver="$(q version)"; inst="$(q install)"
OUT="${RUNNER_TEMP:-/tmp}/js-lint-$(basename "$APP")"
mkdir -p "$OUT"
cd "$ROOT/$APP"
[ -z "$inst" ] || sh -c "$inst"
case "$tool" in
    biome)  npx --yes "@biomejs/biome@$ver" lint --max-diagnostics=none --colors=off . > "$OUT/raw.txt" 2>&1 || true ;;
    eslint) npx --no-install eslint --ignore-pattern node_modules --format json . > "$OUT/raw.json" 2> "$OUT/err.txt" || true ;;
    oxlint) yarn oxlint -f json . > "$OUT/raw.json" 2> "$OUT/err.txt" || true ;;
    *) echo "::error::$APP: unknown js lint tool '$tool'"; exit 1 ;;
esac
python3 - "$tool" "$OUT" "$APP" <<'PY'
import json, re, sys
tool, out, app = sys.argv[1:4]
found = []
if tool == "biome":
    txt = open(out + "/raw.txt").read()
    if "Checked " not in txt:   # biome ends with "Checked N files in Xms"
        print("::error::biome did not complete\n" + txt[-1500:]); sys.exit(1)
    found = re.findall(r":\d+:\d+ (lint/[\w/]+)", txt)
elif tool == "oxlint":
    try:
        res = json.load(open(out + "/raw.json"))
    except Exception:
        print("::error::oxlint did not produce JSON\n" + open(out + "/err.txt").read()[-1500:]); sys.exit(1)
    for d in (res.get("diagnostics", []) if isinstance(res, dict) else res):
        found.append(d.get("code") or "unnamed")
elif tool == "eslint":
    try:
        res = json.load(open(out + "/raw.json"))
    except Exception:
        print("::error::eslint did not produce JSON\n" + open(out + "/err.txt").read()[-1500:]); sys.exit(1)
    for f in res:
        for m in f.get("messages", []):
            found.append(m.get("ruleId") or "parse-error")
json.dump([{"file": app, "code": c} for c in found], open(out + "/findings.json", "w"))
print("%s findings: %d" % (tool, len(found)))
PY
if [ "$MODE" = "--print" ]; then
    python3 - "$OUT/findings.json" <<'PY'
import collections, json, sys
c = collections.Counter("%s|%s" % (f["file"], f["code"]) for f in json.load(open(sys.argv[1])))
print("BASELINE " + json.dumps(dict(sorted(c.items()))))
PY
    exit 0
fi
# the shared baseline file holds every app; this run only has this app's findings, so compare against this app's slice
python3 - "$ROOT/1_cicd/src/data/lint-js-baseline.json" "$OUT/baseline.json" "$APP" <<'PY'
import json, sys
b = json.load(open(sys.argv[1]))
json.dump({k: v for k, v in b.items() if k.startswith(sys.argv[3] + "|")}, open(sys.argv[2], "w"))
PY
python3 "$ROOT/1_cicd/src/scripts/cloud-android-lint-coverage-guard.py" hadolint --findings "$OUT/findings.json" \
    --baseline "$OUT/baseline.json" --data "$ROOT/1_cicd/src/data/lint-fleet.json"
