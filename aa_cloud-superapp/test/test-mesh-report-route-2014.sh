#!/usr/bin/env bash
# Tester #2014: the tunnel holder's READ-ONLY mesh report route, fleet IPC `net/mesh/report`. Static, no device.
#  R1 the op is registered in the `net` group beside dns/overview, and the registry, the device access model and the spec list it
#  R2 read-only: the route's file calls no write of the tunnel, the prefs, Always-on or the keys; `net` serves exactly two ops
#  R3 no secret: the file reads no private key, pre-shared key or token; the relay key's value goes into a Secret and nowhere else
#  R4 every field of the payload is declared, documented and held by the unit test, with the no-secret tests
#  M  mutations: each must turn its check red
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"; ROOT="$(cd "$APP/.." && pwd)"
KT="$APP/app/src/main/java/com/diegonmarcos/superapp/network"
RT="$KT/mesh/MeshReportRoute.kt"; PO="$KT/mesh/MeshPosture.kt"; OV="$KT/DnsOverview.kt"
UT="$APP/app/src/test/java/com/diegonmarcos/superapp/network/mesh/MeshReportRouteTest.kt"
REG="$APP/data/ipc-mesh.json"; ACC="$ROOT/data/fleet/device-access.json"; DOC="$ROOT/a0_docs/eng-specs/fleet-ipc.md"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
command -v python3 >/dev/null || { echo "FATAL: python3 missing"; exit 2; }
for f in "$RT" "$PO" "$OV" "$UT" "$REG" "$ACC" "$DOC"; do [ -s "$f" ] || { echo "FATAL: $f missing"; exit 2; }; done

check() { # <route.kt> <posture.kt> <overview.kt> <unit test> <registry> <access> <doc> -> one line per problem, or OK
python3 -I - "$@" <<'PY'
import json, re, sys
rt, po, ov, ut, reg, acc, doc = [open(p, encoding='utf-8').read() for p in sys.argv[1:8]]
def code(s):  # comments and KDoc out: only what runs is checked
    s = re.sub(r'/\*.*?\*/', '', s, flags=re.S)
    return '\n'.join(l for l in s.split('\n') if not l.strip().startswith('//'))
rtc, poc, ovc = code(rt), code(po), code(ov)
probs = []
# R1
if 'const val OP = "mesh/report"' not in rtc or 'const val ROUTE = "net/mesh/report"' not in rtc: probs.append('R1 the route is not named net/mesh/report')
m = re.search(r'AppDebugServer\.route\("net",(.*?)\n        \}', ovc, re.S)
net = m.group(1) if m else ''
ops = re.findall(r'AppDebugServer\.Op\("([^"]+)"', net)
if ops != ['dns/overview', 'mesh/report']: probs.append('R1/R2 the net group serves %r, not exactly dns/overview and mesh/report' % ops)
if 'MeshReportRoute.OP) com.diegonmarcos.superapp.network.mesh.MeshReportRoute.collect(app, q)' not in net: probs.append('R1 the net handler does not serve the report')
r = json.loads(reg)
sa = next((x for x in r['members'] if x.get('id') == 'aa_cloud-superapp' or x.get('root') == 'aa_cloud-superapp'), None) if isinstance(r.get('members'), list) else None
entries = [e for e in re.findall(r'\{[^{}]*"id": "op:net/mesh/report"[^{}]*\}', reg)]
if len(entries) != 1: probs.append('R1 the IPC registry lists the op %d times' % len(entries))
else:
    e = json.loads(entries[0])
    if e.get('level') != 'signature' or e.get('method') != 'fleet.ipc.v1' or not e.get('source', '').endswith('network/DnsOverview.kt'): probs.append('R1 the registry entry is not a signature-guarded fleet IPC op: %r' % e)
if '"net/mesh/report"' not in acc: probs.append('R1 the device access model does not list the route')
if '`net/mesh/report`' not in doc: probs.append('R1 the fleet IPC spec does not document the route')
# R2
WRITES = ['setState(', 'setRelay(', 'setIdleTunnel(', 'AlwaysOnVpn.write', 'writeAndroid(', '.edit()', 'savePeers(', 'saveProfiles(', 'activateProfile(', 'applyCloudPreset(',
          'generateInterfaceKeyPair(', 'MeshTransport.connect(', 'MeshTransport.release(', 'setWanted(', 'syncAndCheck(', 'Prefs(app).preset =', '.exec(']
for w in WRITES:
    if w in rtc or w in poc: probs.append('R2 the route calls a write: ' + w)
if re.search(r'\bprefs\.\w+\s*=[^=]', rtc): probs.append('R2 the route assigns a stored preference')
if '.put("read_only", true)' not in rtc: probs.append('R2 the payload does not say it is read-only')
# R3
for w in ['interfacePrivateKey', 'presharedKey', 'FleetToken', 'CfKeyStore', 'toWgQuickString', 'toTunnelConfig', 'accessToken', 'prefs.relayKey']:
    if w in rtc or w in poc: probs.append('R3 the route reads a secret source: ' + w)
uses = re.findall(r'rk\.value[^\n]*', rtc)
if not uses or any(not (u.startswith('rk.value.isBlank()') or u.startswith('rk.value), origin, rk.source)')) for u in uses) or 'MeshPosture.Secret(rk.value)' not in rtc:
    probs.append('R3 the relay key value is used outside a Secret: %r' % uses)
if 'private val v = value.trim()' not in poc: probs.append('R3 the Secret no longer holds its value privately')
if 'return if (i.relayKey.leakedIn(text)) refusal() else text' not in rtc: probs.append('R3 the payload is no longer withheld when it carries the secret')
if 'fun collect(ctx: Context, query: Map<String, String> = emptyMap()): String =\n        payload(' not in rtc: probs.append('R3 the route does not answer through the guarded payload()')
# R4
m = re.search(r'val FIELDS = listOf\((.*?)\)', rtc, re.S)
fields = re.findall(r'"([a-z_]+)"', m.group(1)) if m else []
WANT = ['always_on', 'lockdown', 'vpn_slot', 'battery_exempt', 'active_profile', 'meshes', 'carrying_tier', 'relay_key', 'device_public_key', 'handshake', 'mtu']
if fields != WANT: probs.append('R4 the declared fields are %r' % fields)
built = re.findall(r'^        "([a-z_]+)" to ', rtc, re.M)
if built != WANT: probs.append('R4 facts() builds %r, not the declared fields' % built)
for f in WANT:
    if '| `%s` |' % f not in doc: probs.append('R4 the spec does not document field ' + f)
for k in ('"state"', '"known"', '"value"', '"source"', '"detail"'):
    if '.put(%s' % k not in poc: probs.append('R4 a field no longer carries ' + k)
for t in ('no private key, relay key, pre-shared key or token value can be in the payload', 'a payload that still carries the secret is withheld, not sent',
          "the report's inputs have no place for a private key, a pre-shared key or a token", 'what the platform and the engine did not give is known false with a null value, never PASS',
          'the payload names the route, is read-only, and every field carries a state of the six, a source and a detail'):
    if '@Test fun `%s`' % t not in ut: probs.append('R4 the unit test lost: ' + t)
print('\n'.join(probs) or 'OK')
PY
}

echo "== R1-R4: the route as shipped =="
r="$(check "$RT" "$PO" "$OV" "$UT" "$REG" "$ACC" "$DOC")"
if [ "$r" = OK ]; then ok "net/mesh/report: registered beside dns/overview, catalogued, read-only, no secret source, fields declared, documented and tested"; else bad "the route:"; printf '%s\n' "$r" | sed 's/^/      /'; fi

echo "== M: mutations =="
T="$(mktemp -d)"
mut() { # <name> <which: rt|po|ov|ut|reg|acc|doc> <python expr on s>
  local n="$1" w="$2" e="$3" a=("$RT" "$PO" "$OV" "$UT" "$REG" "$ACC" "$DOC") i=0
  case "$w" in rt) i=0;; po) i=1;; ov) i=2;; ut) i=3;; reg) i=4;; acc) i=5;; doc) i=6;; esac
  python3 -I - "${a[$i]}" "$T/m" "$e" <<'PY'
import sys
s = open(sys.argv[1], encoding='utf-8').read(); t = eval(sys.argv[3], {'s': s})
if t == s: print('NOCHANGE')
open(sys.argv[2], 'w', encoding='utf-8').write(t)
PY
  a[$i]="$T/m"
  if [ "$(check "${a[@]}")" = OK ]; then bad "mutation stayed green: $n"; else ok "mutation red: $n"; fi
}
mut "the route renamed"                        rt "s.replace('const val ROUTE = \"net/mesh/report\"', 'const val ROUTE = \"net/mesh/status\"')"
mut "a write op added to the net group"        ov "s.replace('AppDebugServer.Op(\"mesh/report\"', 'AppDebugServer.Op(\"mesh/set\", \"\", \"x\"), AppDebugServer.Op(\"mesh/report\"')"
mut "the handler no longer serves the report"  ov "s.replace('MeshReportRoute.OP) com.diegonmarcos.superapp.network.mesh.MeshReportRoute.collect(app, q)', 'MeshReportRoute.OP) null')"
mut "the op left the IPC registry"             reg "s.replace('op:net/mesh/report', 'op:net/mesh/gone')"
mut "the op left the device access model"      acc "s.replace('\"net/mesh/report\"', '\"net/mesh/gone\"')"
mut "the spec no longer documents the route"   doc "s.replace('\`net/mesh/report\`', '\`net/mesh\`')"
mut "the route reconnects the tunnel"          rt "s.replace('val posture = readPosture(app)', 'val posture = readPosture(app); backend.setState(WgState.tunnel, Tunnel.State.UP, null)')"
mut "the route stores a preference"            rt "s.replace('val posture = readPosture(app)', 'val posture = readPosture(app); prefs.transportMode = \"relay\"')"
mut "the route reads the private key"          rt "s.replace('prefs.derivedInterfacePublicKey()', 'prefs.interfacePrivateKey')"
mut "the relay key value put in the note"      rt "s.replace('return Triple(MeshPosture.Secret(rk.value), origin, rk.source)', 'return Triple(MeshPosture.Secret(rk.value), origin, rk.value)')"
mut "the withholding guard removed"            rt "s.replace('return if (i.relayKey.leakedIn(text)) refusal() else text', 'return text')"
mut "the Secret exposes its value"             po "s.replace('private val v = value.trim()', 'val v = value.trim()')"
mut "a field dropped"                          rt "s.replace('        \"vpn_slot\" to MeshPosture.vpnSlot(i.posture),\n', '')"
mut "a field no longer carries its source"     po "s.replace('.put(\"source\", source)', '')"
mut "the no-secret unit test removed"          ut "s.replace('@Test fun \`no private key, relay key, pre-shared key or token value can be in the payload\`', 'fun gone')"
rm -rf "$T"
echo "passed=$PASS failed=$FAIL"; [ "$FAIL" = 0 ]
