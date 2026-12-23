#!/usr/bin/env bash
# ╔══════════════════════════════════════════════════════════════════════╗
# ║ debug-ports-guard.test — prove the #792 port guard FAILS on each rule ║
# ║ it holds, and passes on the real tree                                 ║
# ╚══════════════════════════════════════════════════════════════════════╝
#
# Copies the files the guard reads (plus every root's build.json and generated
# debug-api.json slice, #796), requires a pass on the copy, then breaks one
# property at a time, proves the break landed, and requires a FAIL naming that
# rule. python3 and coreutils only; no network, no build.
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
GUARD="$ROOT/1_cicd/src/scripts/cloud-android-debug-ports-guard.py"
# The guard imports the generator and the closure module from ITS OWN directory,
# so the copy under test must run from a copied scripts dir that holds all three.
GUARD_COPY_DIR=1_cicd/src/scripts
FLEET=aa_cloud-superapp/data/constellation-fleet.json
PORTS=1_cicd/src/data/debug-ports.json
GEN=1_cicd/src/scripts/cloud-android-mesh-slices-gen.py
CLOSURE=1_cicd/src/scripts/cloud_android_lib_closure.py
APPDIRS=1_cicd/src/scripts/cloud_android_app_dirs.py   # the generator imports it
GRADLE=ab_cloud-libs-shared/libs/devtools/build.gradle
SERVER=ab_cloud-libs-shared/libs/devtools/src/main/java/com/diegonmarcos/superapp/devtools/AppDebugServer.kt
PROBE=ab_cloud-libs-shared/libs/appstore/src/main/java/com/diegonmarcos/superapp/appstore/StoreMesh.kt
FLEETIPC=ab_cloud-libs-shared/libs/devtools/src/main/java/com/diegonmarcos/superapp/devtools/FleetIpc.kt
DEVCONTROL=aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp/devcontrol/DevControlServer.kt
GATEWAY=aa_cloud-superapp/app/src/main/java/com/diegonmarcos/superapp/devcontrol/MeshGateway.kt
for f in "$GUARD" "$ROOT/$FLEET" "$ROOT/$PORTS" "$ROOT/$GRADLE" "$ROOT/$SERVER" "$ROOT/$PROBE" "$ROOT/$FLEETIPC" "$ROOT/$DEVCONTROL" "$ROOT/$GATEWAY"; do
    [ -f "$f" ] || { echo "ERROR missing source: $f — this test is unrun, not passing"; exit 1; }
done

FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT

stage() {
    rm -rf "$WORK/t"; mkdir -p "$WORK/t"
    (cd "$ROOT" && cp --parents -t "$WORK/t" $(printf '%s\n' 1_cicd/src/scripts/cloud-android-debug-ports-guard.py "$FLEET" "$PORTS" "$GRADLE" "$SERVER" "$PROBE" "$FLEETIPC" "$DEVCONTROL" "$GATEWAY" "$GEN" "$CLOSURE" "$APPDIRS" \
        $(ls -d a[acd]_*/build.json ab_cloud-libs-shared/*/build.json a_solutions/*/build.json \
                a[acd]_*/debug-api.json ab_cloud-libs-shared/*/debug-api.json 2>/dev/null) \
        $(ls ab_cloud-libs-shared/libs/*/build.gradle) \
        $(find a[acd]_* ab_cloud-libs-shared/lib-apks ab_cloud-libs-shared/keyboard-engines a_solutions -maxdepth 3 \
               \( -name 'settings.gradle' -o -name 'settings.gradle.kts' -o -name 'build.gradle' -o -name 'build.gradle.kts' \) \
               -not -path '*/build/*' 2>/dev/null) | sort -u))
}

# mutate <label> <file> <python-edit-of-s> <expected-substring-in-guard-output>
mutate() {
    stage
    local before after out
    before="$(cat "$WORK/t/$2")"
    python3 -c "import re,json,sys; p=sys.argv[1]; s=open(p).read(); $3; open(p,'w').write(s)" "$WORK/t/$2"
    after="$(cat "$WORK/t/$2")"
    if [ "$before" = "$after" ]; then fail "$1: the mutation did not land — the fixture moved"; return; fi
    out="$(python3 "$WORK/t/$GUARD_COPY_DIR/cloud-android-debug-ports-guard.py" "$WORK/t")"; local rc=$?
    if [ "$rc" -eq 1 ] && grep -qF -- "$4" <<<"$out"; then ok "$1 goes red ($4)"
    else fail "$1 stayed green or named the wrong thing (rc=$rc)"; printf '%s\n' "$out" | tail -5; fi
}

stage
out="$(python3 "$WORK/t/$GUARD_COPY_DIR/cloud-android-debug-ports-guard.py" "$WORK/t")"; rc=$?
if [ "$rc" -eq 0 ]; then ok "unbroken copy passes ($(tail -1 <<<"$out"))"
else fail "unbroken copy is red (rc=$rc)"; printf '%s\n' "$out"; fi

J='d=json.loads(s); P=d["ports"]'
W='s=json.dumps(d,indent=2)'
mutate "the SuperApp loses its port" "$PORTS" \
    "$J; del P['com.diegonmarcos.superapp']; $W" \
    "P1 aa_cloud-superapp (com.diegonmarcos.superapp) has no port"
mutate "a new fleet row arrives without a port" "$FLEET" \
    "d=json.loads(s); d['apps'].append({'id':'zz-new','package':'com.example.zznew'}); s=json.dumps(d)" \
    "P1 zz-new (com.example.zznew) has no port"
mutate "two packages share a port" "$PORTS" \
    "$J; P['com.diegonmarcos.cloudmail_x']=P['com.diegonmarcos.superapp']; $W" \
    "P2 port 38140 is given to both com.diegonmarcos.superapp and com.diegonmarcos.cloudmail_x"
mutate "a port outside the range" "$PORTS" \
    "$J; P['com.diegonmarcos.superapp']=38080; $W" \
    "P2 com.diegonmarcos.superapp :38080 is outside the range"
mutate "the fallback shrinks below the member count" "$PORTS" \
    "$J; d['fallback']=[38380,38389]; $W" \
    "P3 only 10 fallback ports"
# #881: retired packages keep their number but are not members; only a package with a fleet row can fall back
stage; python3 - "$WORK/t/$PORTS" <<'PYTHON'
import json, sys
p = sys.argv[1]; d = json.load(open(p))
free = [n for n in range(d["range"][0], d["fallback"][0]) if n not in d["ports"].values()]
for i, n in enumerate(free[:70]):
    d["ports"]["com.example.retired%d" % i] = n
json.dump(d, open(p, "w"), indent=2)
PYTHON
out="$(python3 "$WORK/t/$GUARD_COPY_DIR/cloud-android-debug-ports-guard.py" "$WORK/t")"; rc=$?
# (the full-table roots' slices are then stale, P5, which is not what this case is about: only P3 is judged)
# The expected count is the real table's plus the 70 planted: a new app's port must not turn this case red.
want=$(( $(python3 -c 'import json,sys; print(len(json.load(open(sys.argv[1]))["ports"]))' "$ROOT/$PORTS") + 70 ))
if ! grep -q "^FAIL P3" <<<"$out" && grep -q "── $want ports" <<<"$out"; then ok "seventy more RETIRED numbers do not count against the fallback (P3 counts live members)"
else fail "retired numbers exhausted the fallback (rc=$rc)"; printf '%s\n' "$out" | tail -3; fi
stage; python3 - "$WORK/t/$PORTS" "$WORK/t/$FLEET" <<'PYTHON'
import json, sys
pp, fp = sys.argv[1], sys.argv[2]
d = json.load(open(pp)); f = json.load(open(fp))
free = [n for n in range(d["range"][0], d["fallback"][0]) if n not in d["ports"].values()]
for i, n in enumerate(free[:70]):
    pkg = "com.example.live%d" % i
    d["ports"][pkg] = n
    f["apps"].append({"id": "zz-live%d" % i, "package": pkg})
json.dump(d, open(pp, "w"), indent=2); json.dump(f, open(fp, "w"))
PYTHON
out="$(python3 "$WORK/t/$GUARD_COPY_DIR/cloud-android-debug-ports-guard.py" "$WORK/t")"; rc=$?
if [ "$rc" -eq 1 ] && grep -qF -- "P3 only 90 fallback ports" <<<"$out"; then ok "seventy more LIVE members exhaust the fallback (P3 live members)"
else fail "live members beyond the fallback stayed green (rc=$rc)"; printf '%s\n' "$out" | tail -3; fi
mutate "a package is assigned a port inside the fallback sub-range" "$PORTS" \
    "$J; P['com.diegonmarcos.superapp']=38300; $W" \
    "P2 com.diegonmarcos.superapp :38300 is inside the fallback sub-range"
mutate "the fallback leaves the range" "$PORTS" \
    "$J; d['fallback']=[38300,38400]; $W" \
    "P2 \`fallback\` 38300..38400 is not a sub-range"
mutate "a root's slice is stale (its port moved in the table)" "$PORTS" \
    "$J; P['com.diegonmarcos.cloudnews']=38299; $W" \
    "P5 ac_cloud-news/debug-api.json is not what the generator produces"
mutate "a root's slice was hand-edited" "ac_cloud-news/debug-api.json" \
    "d=json.loads(s); d['ports']['com.diegonmarcos.cloudnews']=38299; $W" \
    "P5 ac_cloud-news/debug-api.json is not what the generator produces"
mutate "#ipc a member binds a port of its own again" "$SERVER" \
    "s=s.replace('    fun stop() {', '    private fun listen() = java.net.ServerSocket(38154)\n\n    fun stop() {', 1)" \
    "P4 AppDebugServer binds a port again"
mutate "#ipc the gateway is undeclared" "$PORTS" \
    "d=json.loads(s); d.pop('gateway'); $W" \
    "the one mesh door is undeclared"
mutate "#ipc the gateway port moves into the per-app range" "$PORTS" \
    "d=json.loads(s); d['gateway']['port']=38200; $W" \
    "P4 the gateway port 38200 is inside the per-app range"
mutate "#ipc FleetIpc and the table disagree on the gateway" "$FLEETIPC" \
    "s=s.replace('GATEWAY_PORT = 38080', 'GATEWAY_PORT = 38081', 1)" \
    "P4 FleetIpc.GATEWAY_PKG/GATEWAY_PORT differ"
mutate "#ipc DevControlServer stops forwarding /app/" "$DEVCONTROL" \
    "s=s.replace('path.startsWith(MeshGateway.PREFIX)', 'path.startsWith(\"/nowhere/\")', 1)" \
    "P4 the SuperApp's DevControlServer no longer forwards"
mutate "devtools stops baking the root's slice" "$GRADLE" \
    "s=s.replace(\"'debug-api.json'\", \"'ports.json'\", 1)" \
    "P4 libs/devtools/build.gradle no longer bakes the root's debug-api.json"
stage; mkdir -p "$WORK/t/ab_cloud-libs-shared/libs/devtools"; cp "$ROOT/$PORTS" "$WORK/t/ab_cloud-libs-shared/libs/devtools/debug-ports.json"
out="$(python3 "$WORK/t/$GUARD_COPY_DIR/cloud-android-debug-ports-guard.py" "$WORK/t")"; rc=$?
if [ "$rc" -eq 1 ] && grep -qF -- "P5 ab_cloud-libs-shared/libs/devtools/debug-ports.json exists" <<<"$out"; then ok "a copy of the table back inside libs/devtools goes red (P5)"
else fail "a copy of the table inside libs/devtools stayed green (rc=$rc)"; fi
mutate "the probe goes back to a blind sweep" "$PROBE" \
    "s=s.replace('AppDebugServer.portOf(', 'AppDebugServer.noSuch(')" \
    "P4 the Apps Mesh probe no longer reads the port table"

echo
if [ "$FAILURES" -eq 0 ]; then echo "== RESULT(#792 debug-ports guard): every rule proven red =="; exit 0; fi
echo "== RESULT(#792 debug-ports guard): $FAILURES check(s) failed =="; exit 1
