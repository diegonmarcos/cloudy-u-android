#!/usr/bin/env bash
# #2216 step 6: the C3 probe leg of c3-web-compile.yml (patch_path, the wasm-platform-compile pattern) is inert without a patch and, with one,
# applies it before anything compiles in EVERY job:
#   P1  workflow_dispatch declares input patch_path, not required, default "" (a push run has no inputs: the same as empty)
#   P2  every job applies the patch through cloud-android-wip-patch-apply.sh, gated on inputs.patch_path != '', right after the checkouts
#       (before any compile, guard or test step)
#   P3  job `apk` (the APK compile from the moved files) runs only for a probe (job-level if on inputs.patch_path != '')
#   P4  job `compile` has no job-level if: every push still compiles the wasm as before
#   P5  the push trigger still watches this test
# Each rule is proven red by a mutant of the real workflow.
set -u
ROOT="$(cd "$(dirname "$0")/../../../.." && pwd)"
WF="$ROOT/1_cicd/src/cicd/c3-web-compile.yml"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
fail=0

check() {
python3 - "$1" <<'EOF'
import sys, yaml
d = yaml.safe_load(open(sys.argv[1]))
on = d.get(True, d.get("on")) or {}
bad = []
inp = ((on.get("workflow_dispatch") or {}).get("inputs") or {}).get("patch_path")
if not inp or inp.get("required") not in (False, None) or inp.get("default") != "":
    bad.append("P1 workflow_dispatch.inputs.patch_path is not optional with default \"\"")
GATE = "${{ inputs.patch_path != '' }}"
jobs = d.get("jobs") or {}
for name, j in jobs.items():
    steps = j.get("steps") or []
    idx = [i for i, s in enumerate(steps) if "cloud-android-wip-patch-apply.sh" in str(s.get("run", ""))]
    if len(idx) != 1:
        bad.append("P2 job %s applies the patch %d times (1 expected)" % (name, len(idx)))
        continue
    s = steps[idx[0]]
    if str(s.get("if", "")).strip() != GATE:
        bad.append("P2 job %s: the apply step is not gated on inputs.patch_path != ''" % name)
    if 'PATCH_PATH' not in (s.get("env") or {}) or "${{ inputs.patch_path }}" != str((s.get("env") or {}).get("PATCH_PATH")):
        bad.append("P2 job %s: the apply step does not read inputs.patch_path through env" % name)
    for k in steps[:idx[0]]:
        u, r = str(k.get("uses", "")), str(k.get("run", ""))
        if not (u.startswith("actions/checkout") or u == "./.github/actions/fleet-private" or "c3-web-compile-probe.test.sh" in r):
            bad.append("P2 job %s: step %r runs before the patch is applied" % (name, k.get("name") or u or r[:40]))
for need in ("compile", "apk"):
    if need not in jobs:
        bad.append("job %s is missing" % need)
if "apk" in jobs and str(jobs["apk"].get("if", "")).strip() != GATE:
    bad.append("P3 job apk runs without a probe patch")
if "compile" in jobs and "if" in jobs["compile"]:
    bad.append("P4 job compile has a job-level if (every push must still compile the wasm)")
paths = ((on.get("push") or {}).get("paths")) or []
if "1_cicd/src/scripts/test/c3-web-compile-probe.test.sh" not in paths:
    bad.append("P5 the push trigger does not watch c3-web-compile-probe.test.sh")
for b in bad:
    print("  " + b)
sys.exit(1 if bad else 0)
EOF
}

if out=$(check "$WF"); then echo "  ok   the real workflow holds P1-P5"; else echo "  FAIL the real workflow:"; echo "$out"; fail=1; fi

mutant() {  # <label> <python edit of the text>
  cp "$WF" "$T/m.yml"
  python3 - "$T/m.yml" "$2" <<'EOF'
import sys
p, code = sys.argv[1], sys.argv[2]
s = open(p).read(); n = s
exec(code)
assert n != s, "mutant did not change the workflow"
open(p, "w").write(n)
EOF
  if check "$T/m.yml" >/dev/null; then echo "  FAIL mutant stays green: $1"; fail=1; else echo "  ok   mutant red: $1"; fi
}
mutant "P1 patch_path required" 'n = s.replace("        required: false\n        default: \"\"", "        required: true\n        default: \"\"", 1)'
mutant "P1 no dispatch input" 'n = s.replace("      patch_path:\n", "      other_input:\n", 1)'
mutant "P2 apply step ungated in compile" 'n = s.replace("        if: ${{ inputs.patch_path != '"''"' }}\n        env:\n          PATCH_PATH", "        env:\n          PATCH_PATH", 1)'
mutant "P2 apply step missing in apk" 'i = s.rindex("      - name: Apply the probe patch"); j = s.index("      - name: Android build environment", i); n = s[:i] + s[j:]'
mutant "P2 a compile runs before the patch" 'i = s.index("      - name: Set up JDK 17"); j = s.index("      - name: Gradle cache hygiene"); blk = s[i:j]; k = s.index("      - name: Apply the probe patch"); n = s.replace(blk, "", 1); n = n[:n.index("      - name: Apply the probe patch")] + blk + n[n.index("      - name: Apply the probe patch"):]'
mutant "P3 apk job always runs" 'i = s.index("  apk:"); n = s[:i] + s[i:].replace("    if: ${{ inputs.patch_path != '"''"' }}\n", "", 1)'
mutant "P4 compile gated" 'n = s.replace("    name: \"Compile Kotlin/Wasm (ac_cloud-c3/web)\"\n", "    name: \"Compile Kotlin/Wasm (ac_cloud-c3/web)\"\n    if: ${{ inputs.patch_path != '"''"' }}\n", 1)'
mutant "P5 test not watched" 'n = s.replace("      - \"1_cicd/src/scripts/test/c3-web-compile-probe.test.sh\"\n", "", 1)'

[ $fail = 0 ] && echo "== RESULT(#2216 C3 probe leg): held ==" || echo "== RESULT(#2216 C3 probe leg): BROKEN =="
exit $fail
