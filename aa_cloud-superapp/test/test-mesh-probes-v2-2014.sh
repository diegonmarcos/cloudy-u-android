#!/usr/bin/env bash
# Tester #2014: VPN > Status > Probes, the probes report v2 (tier x layer). Static, no device.
#  V1 the Probes subpage draws `probes_report` right above the legacy `prober` row, and nothing that was on it left
#  V2 six row states and only FAIL is red; BLOCKED names its prerequisite; EPERM / EACCES is the prober's failure
#  V3 the device DNS row reads the VPN network's own resolvers; the dump gains its section beside the A-F one
#  V4 a profile that routes a mesh CIDR carries fleet-only DNS (FleetDns.vpnServers meshRouted)
#  V5 no hex colour in the new files (the page's colours come from the kit and the status lights)
#  M  mutations: each must turn its check red
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
BJ="$APP/build.json"; KT="$APP/app/src/main/java/com/diegonmarcos/superapp/network"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
command -v python3 >/dev/null || { echo "FATAL: python3 missing"; exit 2; }
for f in "$BJ" "$KT/mesh/MeshProbeV2.kt" "$KT/mesh/MeshProbeV2Rows.kt" "$KT/mesh/MeshStore.kt" "$KT/mesh/MeshReport.kt" "$KT/FleetDns.kt"; do [ -s "$f" ] || { echo "FATAL: $f missing"; exit 2; }; done

v1() {
python3 -I - "$1" <<'PY'
import json, sys
m = json.load(open(sys.argv[1]))['ui']['mesh_page']
probes = next(s for s in m['status_sections'] if s['id'] == 'probes')['rows']
status = next(p for p in m['pages'] if p['id'] == 'status')
probs = []
if 'probes_report' not in probes or 'prober' not in probes or probes.index('probes_report') + 1 != probes.index('prober'): probs.append('probes rows are %r' % probes)
for r in ('lights', 'meshes', 'fallbacks', 'profiler', 'reachability', 'prober', 'log'):
    if r not in probes: probs.append('row %s left the Probes subpage' % r)
if 'probes_report' not in status['rows']: probs.append('the status page does not list probes_report')
drawn = [r for s in m['status_sections'] for r in s['rows']]
for r in status['rows']:
    if drawn.count(r) != 1: probs.append('row %s is drawn %d times' % (r, drawn.count(r)))
for c in ('status_prober_run', 'status_prober_cancel'):
    if c not in [x['id'] for x in status['controls']]: probs.append('control %s is gone' % c)
print('; '.join(probs) or 'OK')
PY
}
has() { if grep -qF -- "$2" "$1"; then ok "$3"; else bad "$3"; fi; }
hasnt() { if grep -qF -- "$2" "$1"; then bad "$3"; else ok "$3"; fi; }
# src <file> <needle> -> OK / MISSING (for the mutation runs)
src() { if grep -qF -- "$2" "$1"; then echo OK; else echo MISSING; fi; }

echo "== V1: the Probes subpage =="
r="$(v1 "$BJ")"; if [ "$r" = OK ]; then ok "probes_report sits right above the legacy prober row; every row is drawn once; the Run / Cancel controls stay"; else bad "V1 -> $r"; fi
has "$KT/mesh/MeshStatusPage.kt" '"probes_report" -> MeshProbeV2Row(store, tag)' "the status page draws the report row"
has "$KT/mesh/MeshStatusPage.kt" '"prober" -> MeshProberRow(store, tag)' "the legacy A-F row is still drawn"

echo "== V2: states =="
STATES='enum class State { PASS, FAIL, WARN, NA, BLOCKED, PROBE_ERROR }'
has "$KT/mesh/MeshProbeV2.kt" "$STATES" "six row states"
RED='ProbeV2.State.FAIL -> StatusLight.State.OFF'
has "$KT/mesh/MeshProbeV2Rows.kt" "$RED" "FAIL wears the red light"
if [ "$(grep -c 'StatusLight.State.OFF' "$KT/mesh/MeshProbeV2Rows.kt")" = 2 ]; then ok "the red light is used twice only: a FAIL row and a DOWN verdict"; else bad "the red light is used $(grep -c 'StatusLight.State.OFF' "$KT/mesh/MeshProbeV2Rows.kt") times in MeshProbeV2Rows.kt"; fi
has "$KT/mesh/MeshProbeV2.kt" 'State.BLOCKED -> if (dep.isBlank()) "BLOCKED" else "BLOCKED($dep)"' "a blocked row names its prerequisite"
PERM='Regex("EPERM|EACCES|Operation not permitted|Permission denied"'
has "$KT/mesh/MeshProbeV2.kt" "$PERM" "EPERM / EACCES classify as PROBE-ERROR"

echo "== V3: device DNS and the dump =="
VPN='hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)'
has "$KT/mesh/AndroidMeshPort.kt" "$VPN" "the resolvers are read from the VPN network itself"
has "$KT/mesh/MeshStore.kt" 'proberActiveSet = ProbeV2.activeSet(ctx.up, vpnDns, ipLiterals(snapshot?.cfg?.dns.orEmpty()))' "a run compares them with the profile's fleet resolvers"
has "$KT/mesh/MeshReport.kt" 'line("== Probes v2")' "the dump has the v2 section"
has "$KT/mesh/MeshReport.kt" 'line("== Prober")' "the dump keeps the A-F section"

echo "== V4: fleet-only DNS on a mesh-routed profile =="
FORCE='KIND_PUBLIC -> if (meshRouted && meshHealthy && fleetResolvers.isNotEmpty()) fleetResolvers else own'
has "$KT/FleetDns.kt" "$FORCE" "a Public preset carries the fleet resolvers when the profile routes a mesh CIDR"
has "$KT/FleetDns.kt" 'health.healthy, failover.publicMode, meshRouted(ctx))' "the tunnel config and the DNS verdict both ask whether the profile routes a mesh"

echo "== V5: no hex colour =="
for f in MeshProbeV2.kt MeshProbeV2Rows.kt; do hasnt "$KT/mesh/$f" 'Color(0x' "no hex colour in $f"; done

echo "== M: mutations =="
M="$(mktemp)"
python3 -I - "$BJ" "$M" <<'PY'
import json, sys
b = json.load(open(sys.argv[1])); rows = next(s for s in b['ui']['mesh_page']['status_sections'] if s['id'] == 'probes')['rows']
rows.remove('prober'); json.dump(b, open(sys.argv[2], 'w'))
PY
if [ "$(v1 "$M")" = OK ]; then bad "mutation stayed green: the legacy prober row dropped"; else ok "mutation red: the legacy prober row dropped"; fi
python3 -I - "$BJ" "$M" <<'PY'
import json, sys
b = json.load(open(sys.argv[1])); rows = next(s for s in b['ui']['mesh_page']['status_sections'] if s['id'] == 'probes')['rows']
rows.remove('probes_report'); rows.append('probes_report'); json.dump(b, open(sys.argv[2], 'w'))
PY
if [ "$(v1 "$M")" = OK ]; then bad "mutation stayed green: the report below the legacy view"; else ok "mutation red: the report below the legacy view"; fi
mutsrc() { # <file> <sed expression> <needle> <name>
  sed "$2" "$1" > "$M"
  if [ "$(src "$M" "$3")" = OK ]; then bad "mutation stayed green: $4"; else ok "mutation red: $4"; fi
}
mutsrc "$KT/mesh/MeshProbeV2Rows.kt" 's/ProbeV2.State.FAIL -> StatusLight.State.OFF/ProbeV2.State.BLOCKED -> StatusLight.State.OFF/' "$RED" "a blocked row painted red"
mutsrc "$KT/mesh/MeshProbeV2.kt" 's/PASS, FAIL, WARN, NA, BLOCKED, PROBE_ERROR/PASS, FAIL/' "$STATES" "the states cut back to PASS / FAIL"
mutsrc "$KT/FleetDns.kt" 's/KIND_PUBLIC -> if (meshRouted \&\& meshHealthy \&\& fleetResolvers.isNotEmpty()) fleetResolvers else own/KIND_PUBLIC -> own/' "$FORCE" "the Public preset no longer forced on a mesh profile"
mutsrc "$KT/mesh/AndroidMeshPort.kt" 's/TRANSPORT_VPN/TRANSPORT_WIFI/' "$VPN" "the resolvers read from another network"
rm -f "$M"
echo "passed=$PASS failed=$FAIL"; [ "$FAIL" = 0 ]
