#!/usr/bin/env bash
# Tester (#2032 point 5): the Data Usage page's Estimations table reads the plan size from Cloud Dialer and its plan-size
# field writes there, over the fleet IPC door: ONE store (Cloud Dialer's SimManualStore dataAllowance), no copy here.
# Both sides are checked against each other (op names, the signature-guarded door, no ICCID crossing); the arithmetic is
# pinned by DataPlanEstimatesTest and SimAllowanceApiTest. Each check is proven red by a mutation of a copy.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
ROOT="$(cd "$APP/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
SA=aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp
DI=ac_cloud-dialer/app/src/main
FILES="$SA/devcontrol/DataPlanEstimations.kt $SA/devcontrol/DataPlanEstimates.kt $SA/App.kt $DI/kotlin/org/fossify/phone/sim/SimAllowanceApi.kt $DI/AndroidManifest.xml $DI/kotlin/org/fossify/phone/sim/SimPages.kt $DI/kotlin/org/fossify/phone/activities/MainActivity.kt"
check() { python3 - "$1" <<'PY'
import os, re, sys
root = sys.argv[1]
SA = "aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp"
DI = "ac_cloud-dialer/app/src/main"
rd = lambda p: open(os.path.join(root, p)).read()
est, app = rd(SA + "/devcontrol/DataPlanEstimations.kt"), rd(SA + "/App.kt")
api, man, pages, main = rd(DI + "/kotlin/org/fossify/phone/sim/SimAllowanceApi.kt"), rd(DI + "/AndroidManifest.xml"), rd(DI + "/kotlin/org/fossify/phone/sim/SimPages.kt"), rd(DI + "/kotlin/org/fossify/phone/activities/MainActivity.kt")
# E1 the ops the SuperApp calls are the ops Cloud Dialer registers
grp = re.search(r'const val GROUP = "([a-z]+)"', api)
ops = set(re.findall(r'AppDebugServer\.Op\("([a-z-]+)"', api))
calls = set(re.findall(r'const val OP_[A-Z]+ = "([a-z]+)/([a-z-]+)"', est))
if not grp or not calls or any(g != grp.group(1) or o not in ops for g, o in calls): print("E1 the SuperApp calls ops Cloud Dialer does not register: %s vs %s/%s" % (calls, grp and grp.group(1), ops))
# E2 the route is registered from a non-exported provider; the door itself is FleetTokenProvider (signature)
if not re.search(r'android:name="\.sim\.SimAllowanceApiProvider"\s*\n\s*android:authorities="\$\{applicationId\}\.simallowanceapi"\s*\n\s*android:exported="false"', man):
    print("E2 SimAllowanceApiProvider is not declared (non-exported)")
# E3 one store: the write goes to SimManualStore's dataAllowance through the op; the SuperApp keeps no plan store
if 'FIELD = "dataAllowance"' not in api or "SimManualStore(ctx, it)" not in api: print("E3 the op does not write Cloud Dialer's SimManualStore")
if re.search(r"getSharedPreferences|SharedPreferences", est): print("E3 the SuperApp keeps its own plan store")
if "DialerPlans.write(ctx, plan.key, text)" not in est or "OP_SET" not in est: print("E3 the plan field does not write through Cloud Dialer")
# E4 no fallback to loopback HTTP, no ICCID crossing
if est.count("httpFallback = false") < 2: print("E4 a plan call may fall back to HTTP")
if '.put("key", opaque(key))' not in api or re.search(r'put\("(iccid|number|pin|puk)"', api): print("E4 a SIM identifier crosses the door")
# E5 the table is installed under every host of the page
if "DataPlanEstimations.install()" not in app or "estimationsSlot = { f -> Table(f) }" not in est: print("E5 the Estimations table is not installed")
# E6 the links between the two pages
if "superAppDataUsage(ctx)" not in pages or 'SUPERAPP_PAGE = "data-usage"' not in pages: print("E6 Cloud Dialer's Usage page does not link back")
if "DialerConfigsActivity.EXTRA_PAGE" not in main: print("E6 Cloud Dialer does not open the linked Configs page")
PY
}
out=$(check "$ROOT"); if [ -z "$out" ]; then ok "E1-E6 ops match, guarded door, one store, no HTTP, no ICCID, table installed, links both ways"; else bad "$out"; fi
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mut() { rm -rf "$T/r"; for f in $FILES; do mkdir -p "$T/r/$(dirname "$f")"; cp "$ROOT/$f" "$T/r/$f"; done
  python3 -c "$3" "$T/r/$2"; r=$(check "$T/r"); if [ -n "$r" ]; then ok "mutation red: $1"; else bad "mutation stayed green: $1"; fi; }
rep() { echo "import sys;p=sys.argv[1];s=open(p).read();assert '$1' in s, 'anchor';open(p,'w').write(s.replace('$1','$2',1))"; }
mut "the SuperApp calls an op the Dialer does not serve" "$SA/devcontrol/DataPlanEstimations.kt" "$(rep 'OP_SET = \"sim/allowance-set\"' 'OP_SET = \"sim/plan-set\"')"
mut "the provider exported" "$DI/AndroidManifest.xml" "import sys,re;p=sys.argv[1];s=open(p).read();t=re.sub(r'(simallowanceapi\"\s*\n\s*android:exported=\")false','\\g<1>true',s);assert t!=s;open(p,'w').write(t)"
mut "a second plan store in the SuperApp" "$SA/devcontrol/DataPlanEstimations.kt" "$(rep 'object DataPlanTags {' 'private fun x(c: Context) = c.getSharedPreferences(\"plans\", 0)\nobject DataPlanTags {')"
mut "HTTP fallback on a plan call" "$SA/devcontrol/DataPlanEstimations.kt" "$(rep 'httpFallback = false' 'httpFallback = true')"
mut "the raw store key (ICCID) crosses" "$DI/kotlin/org/fossify/phone/sim/SimAllowanceApi.kt" "$(rep '.put(\"key\", opaque(key))' '.put(\"key\", key)')"
mut "the table not installed" "$SA/App.kt" "$(rep 'DataPlanEstimations.install()' 'DataPlanEstimations.hashCode()')"
mut "no link back from the Dialer" "$DI/kotlin/org/fossify/phone/sim/SimPages.kt" "$(rep 'SimPages.superAppDataUsage(ctx)?' 'null?')"
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
