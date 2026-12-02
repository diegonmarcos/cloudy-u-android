#!/usr/bin/env bash
# Tester #2014 follow-up: the rows measured beyond the A-F probes, the rows declared and not tested, the certificate-trust verdict.
# Static, no device; the behaviour is ProbeV2ExtraTest. Field parity with the tree before is test-mesh-probes-v2-parity-2014.sh.
#  F1 add-only: the extra rows join the END of the report, only when the port has device readers; a new run clears them
#  F2 only declared targets: the probe file names no host and no address, and asks nothing but the plan's meshes, specs and test name
#  F3 read-only: neither the probes nor the TLS reader writes the tunnel, a preference or a byte after the handshake
#  F4 what cannot be measured read-only or without a third party is declared UNTESTED with a reason, and is not an Item
#  F5 the verdict gains certificate trust after the service and before the fallback, with no reading it is the verdict of before
#  M  mutations: each must turn its check red
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
KT="$APP/app/src/main/java/com/diegonmarcos/superapp/network"
XT="$KT/mesh/MeshProbeV2Extra.kt"; V2="$KT/mesh/MeshProbeV2.kt"; ST="$KT/mesh/MeshStore.kt"; TLS="$KT/MeshTls.kt"; ROWS="$KT/mesh/MeshProbeV2Rows.kt"; AP="$KT/mesh/AndroidMeshPort.kt"
UT="$APP/app/src/test/java/com/diegonmarcos/superapp/network/mesh/ProbeV2ExtraTest.kt"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
command -v python3 >/dev/null || { echo "FATAL: python3 missing"; exit 2; }
for f in "$XT" "$V2" "$ST" "$TLS" "$ROWS" "$AP" "$UT"; do [ -s "$f" ] || { echo "FATAL: $f missing"; exit 2; }; done

check() { # <extra> <v2> <store> <tls> <rows> <android port> <unit test> -> one line per problem, or OK
python3 -I - "$@" <<'PY'
import re, sys
xt, v2, st, tls, rows, ap, ut = [open(p, encoding='utf-8').read() for p in sys.argv[1:8]]
def code(s):
    s = re.sub(r'/\*.*?\*/', '', s, flags=re.S)
    return '\n'.join(l for l in s.split('\n') if not l.strip().startswith('//'))
xc, tc = code(xt), code(tls)
P = []
# F1
if 'return rows.mapNotNull { classify(it, f) } + listOfNotNull(activeSet, alwaysOn) + extra' not in v2: P.append('F1 the extra rows do not join the end of the report')
if 'extra: List<Item> = emptyList()' not in v2: P.append('F1 items() no longer defaults to no extra row')
if 'if (readers != null && proberEpoch.get() == epoch) {' not in st: P.append('F1 the store runs the extra rows without device readers')
if 'fun probeV2Readers(): ProbeV2x.Readers? = null' not in open(sys.argv[1].replace('MeshProbeV2Extra.kt', 'MeshPort.kt'), encoding='utf-8').read(): P.append('F1 a port has device readers by default')
if 'proberExtra = emptyList(); proberUntested = emptyList(); proberPosture = null' not in st: P.append('F1 a new run does not clear the extra rows first')
if 'override fun probeV2Readers(): ProbeV2x.Readers = object : ProbeV2x.Readers {' not in ap: P.append('F1 the Android port gives no device readers')
# F2
strings = re.findall(r'"((?:[^"\\]|\\.)*)"', xc)
for s in strings:
    if re.search(r'\b\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}\b', s): P.append('F2 an IPv4 literal in the probe file: ' + s)
    if re.search(r'\b[a-z0-9-]+\.(com|org|net|io|dev|app|cloud)\b', s): P.append('F2 a host name in the probe file: ' + s)
    if re.search(r'https?://', s) and s != 'https://': P.append('F2 a URL in the probe file: ' + s)
asked = set(re.findall(r'io\.(?:query|systemResolve|tcpFrom)\(([^,)]*)', xc))
ALLOWED = {'m.resolver', 'm.hub6', 'm.hub', 'n', 'p.publicName', 'a', 'answering.first('}   # the regex stops at the first ')'
if not asked or asked - ALLOWED: P.append('F2 the probes ask something that is not a declared mesh, spec or test name: %r' % sorted(asked - ALLOWED))
if 'io.systemResolve(s.host' in xc: P.append('F2 a by-address row asks Android for the name')
# F3
for w in ['setState(', 'setRelay(', '.edit()', 'savePeers(', 'prefs.', 'AlwaysOnVpn.write', 'writeAndroid(', 'MeshTransport.connect(', 'port.connect', 'port.reconnect', 'port.disconnect', '.exec(']:
    if w in xc or w in tc: P.append('F3 a write in the probes: ' + w)
for w in ['outputStream', 'getOutputStream', '.write(', 'HttpsURLConnection.getDefaultSSLSocketFactory', 'TrustManager', 'ALLOW_ALL', 'setHostnameVerifier']:
    if w in tc: P.append('F3 the TLS reader does more than a handshake under the platform trust: ' + w)
if 'SSLSocketFactory.getDefault()' not in tc or 'getDefaultHostnameVerifier().verify(host, session)' not in tc: P.append('F3 the handshake is not the platform default trust with the name checked')
if 'TunnelBinder(ctx).bind(raw, C3MeshProbe.VIA_TUNNEL)' not in tc: P.append('F3 the handshake is not bound to the VPN network')
# F4
u = xc[xc.index('fun untested('):xc.index('data class Plan(')]
for i in ['"l4.dns.leak"', '"$SPLIT.public_nxdomain"', '"l6.auth.gate"', '"l5.expected_status"', '.l5.e2e"', '"posture.failover.t1_to_t2"', '"posture.fail_closed"', '"posture.v6_parity"', '"t3.posture.no_cidr_advert"']:
    if i not in u: P.append('F4 not declared untested: ' + i)
if 'if (t != tier) out += Declared(mtuId(t)' not in u: P.append('F4 the MTU of a tier that does not carry the tunnel is not declared untested')
if re.search(r'data class Declared\([^)]*state', xc): P.append('F4 an untested row carries a state')
if 'ProbeV2Tags.UNTESTED' not in rows or 'Light(StatusLight.State.UNKNOWN, ProbeV2x.UNTESTED)' not in rows: P.append('F4 the page does not list the untested rows under the neutral light')
if rows.count('StatusLight.State.OFF') != 2: P.append('F4 a new red light on the page')
# F5
if not re.search(r'NOT_PROBED\("not probed", false\),\s*(?:/\*\*.*?\*/\s*)?DEGRADED_CERT_TRUST\("DEGRADED \(certificate trust\)", true\),\s*\}', v2, re.S): P.append('F5 the certificate-trust verdict is not the last entry')
if 'fallback: Boolean?, trust: Boolean? = null): Verdict = when {' not in v2: P.append('F5 the verdict needs a trust reading')
m = re.search(r'serviceByIp == false -> Verdict\.DEGRADED_SERVICE_DOWN\s*\n\s*trust == false -> Verdict\.DEGRADED_CERT_TRUST\s*\n\s*resolver == null \|\| system == null -> Verdict\.NOT_PROBED\s*\n\s*fallback == false', v2)
if not m: P.append('F5 certificate trust is not judged after the service and before the fallback')
if 'State.PASS, State.WARN -> true\n        State.FAIL -> false\n        else -> null' not in v2: P.append('F5 a blocked or unmeasured L6 row decides the verdict')
for t in ('with no L6 reading every verdict is exactly the one of before', 'a healthy phone measures every row, and every target is a declared one',
          'what cannot be measured read-only or without a third party is declared untested with its reason',
          'a run with device readers adds the rows after every earlier one, and a port without readers adds none'):
    if '@Test fun `%s`' % t not in ut: P.append('the unit test lost: ' + t)
print('\n'.join(P) or 'OK')
PY
}

echo "== F1-F5: the follow-up as shipped =="
r="$(check "$XT" "$V2" "$ST" "$TLS" "$ROWS" "$AP" "$UT")"
if [ "$r" = OK ]; then ok "extra rows add-only behind device readers, declared targets only, read-only, untested rows with reasons, trust verdict add-only"; else bad "the follow-up:"; printf '%s\n' "$r" | sed 's/^/      /'; fi

echo "== M: mutations =="
W="$(mktemp -d)"
mut() { # <name> <which> <python expr on s>
  local n="$1" w="$2" e="$3" a=("$XT" "$V2" "$ST" "$TLS" "$ROWS" "$AP" "$UT") i=0
  case "$w" in xt) i=0;; v2) i=1;; st) i=2;; tls) i=3;; rows) i=4;; ap) i=5;; ut) i=6;; esac
  # the mutated copy keeps its file name: the check reads MeshPort.kt beside the probe file
  mkdir -p "$W/d"; cp "$KT/mesh/MeshPort.kt" "$W/d/MeshPort.kt"
  python3 -I - "${a[$i]}" "$W/d/$(basename "${a[$i]}")" "$e" <<'PY'
import sys
s = open(sys.argv[1], encoding='utf-8').read(); t = eval(sys.argv[3], {'s': s})
if t == s: sys.exit(3)
open(sys.argv[2], 'w', encoding='utf-8').write(t)
PY
  [ $? = 0 ] || { bad "mutation did not apply: $n"; return; }
  [ "$i" = 0 ] || cp "$XT" "$W/d/MeshProbeV2Extra.kt"
  a[0]="$W/d/MeshProbeV2Extra.kt"; [ "$i" = 0 ] || a[$i]="$W/d/$(basename "${a[$i]}")"
  if [ "$(check "${a[@]}")" = OK ]; then bad "mutation stayed green: $n"; else ok "mutation red: $n"; fi
  rm -rf "$W/d"
}
mut "the extra rows put before the A-F rows"     v2  "s.replace('return rows.mapNotNull { classify(it, f) } + listOfNotNull(activeSet, alwaysOn) + extra', 'return extra + rows.mapNotNull { classify(it, f) } + listOfNotNull(activeSet, alwaysOn)')"
mut "the extra rows run without device readers"  st  "s.replace('if (readers != null && proberEpoch.get() == epoch) {', 'if (proberEpoch.get() == epoch) {')"
mut "a public resolver asked for a mesh name"    xt  "s.replace('io.query(m.hub6, m.name, p.timeoutMs)', 'io.query(\"1.1.1.1\", m.name, p.timeoutMs)')"
mut "a by-address row resolved through Android"  xt  "s.replace('io.query(answering.first().resolver, s.host, p.timeoutMs)', 'io.systemResolve(s.host).first()')"
mut "a host typed into the probe file"           xt  "s.replace('if (!p.up) {', 'if (!p.up) { io.systemResolve(\"vault.example.com\")', 1)"
mut "a probe reconnects the tunnel"              xt  "s.replace('val postureF = start { readers.posture() }', 'val postureF = start { readers.posture() }; port.reconnect()')"
mut "the TLS reader sends a request"             tls "s.replace('s.startHandshake()', 's.startHandshake(); s.outputStream.write(1)')"
mut "the TLS reader trusts everything"           tls "s.replace('SSLSocketFactory.getDefault() as SSLSocketFactory', 'trustAll(TrustManager()) as SSLSocketFactory')"
mut "the name is not checked"                    tls "s.replace('if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, session)) throw', 'if (false) throw')"
mut "the leak row no longer declared untested"   xt  "s.replace('Declared(\"l4.dns.leak\"', 'Declared(\"l4.dns.gone\"')"
mut "the untested rows painted red"              rows "s.replace('Light(StatusLight.State.UNKNOWN, ProbeV2x.UNTESTED)', 'Light(StatusLight.State.OFF, ProbeV2x.UNTESTED)')"
mut "trust judged before the service"            v2  "s.replace('        serviceByIp == false -> Verdict.DEGRADED_SERVICE_DOWN\n        trust == false -> Verdict.DEGRADED_CERT_TRUST\n', '        trust == false -> Verdict.DEGRADED_CERT_TRUST\n        serviceByIp == false -> Verdict.DEGRADED_SERVICE_DOWN\n')"
mut "the verdict needs a trust reading"          v2  "s.replace('fallback: Boolean?, trust: Boolean? = null): Verdict = when {', 'fallback: Boolean?, trust: Boolean? = false): Verdict = when {')"
mut "a blocked L6 row counted as untrusted"      v2  "s.replace('        State.FAIL -> false\n        else -> null', '        State.FAIL, State.BLOCKED -> false\n        else -> null')"
mut "the parity unit test removed"               ut  "s.replace('@Test fun \`with no L6 reading every verdict is exactly the one of before\`', 'fun gone')"
rm -rf "$W"
echo "passed=$PASS failed=$FAIL"; [ "$FAIL" = 0 ]
