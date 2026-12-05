#!/usr/bin/env bash
# Tester #2052: a peer endpoint's TCP :443 probe never ends as PROBE-ERROR because Android refused the bind. Static, no device.
#  R1 the peer row measures its endpoint through MeshProber.endpointTcp443, never a bare VIA_DIRECT connect
#  R2 endpointTcp443 tries the non-VPN network first and goes by the OS route (VIA_DEFAULT) ONLY when the bind was refused
#  R3 a fallback row names the refusal in the app's own words (BIND_REFUSED), so the raw EPERM text never marks a measured row
#  R4 a reach whose source address is the tunnel's proves nothing (ok null), from outside it is the direct reach
#  R5 the JVM test holds each case
#  M  mutations: each must turn its check red
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
KT="$APP/app/src/main/java/com/diegonmarcos/superapp/network/mesh/MeshProber.kt"
UT="$APP/app/src/test/java/com/diegonmarcos/superapp/network/mesh/MeshPeerEndpoint2052Test.kt"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
command -v python3 >/dev/null || { echo "FATAL: python3 missing"; exit 2; }
for f in "$KT" "$UT"; do [ -s "$f" ] || { echo "FATAL: $f missing"; exit 2; }; done

check() { # <MeshProber.kt> <unit test> -> one line per problem, or OK
python3 -I - "$@" <<'PY'
import re, sys
kt, ut = (open(p, encoding='utf-8').read() for p in sys.argv[1:3])
def code(s):
    s = re.sub(r'/\*.*?\*/', '', s, flags=re.S)
    return '\n'.join(l for l in s.split('\n') if not l.strip().startswith('//'))
k = code(kt)
probs = []
m = re.search(r'"peer" -> \{(.*?)\n            \}', k, re.S)
peer = m.group(1) if m else ''
if 'endpointTcp443(s.host, c, io, timeoutMs, nowMs)' not in peer: probs.append('R1 the peer row does not measure through endpointTcp443')
if 'VIA_DIRECT' in peer: probs.append('R1 the peer row still connects on VIA_DIRECT itself')
f = re.search(r'fun endpointTcp443\(.*?\n    \}\n', k, re.S)
fn = f.group(0) if f else ''
if not fn: probs.append('R2 endpointTcp443 is missing')
d = fn.find('C3MeshProbe.VIA_DIRECT'); g = fn.find('if (!ProbeV2.proberFailed(err)) return'); o = fn.find('C3MeshProbe.VIA_DEFAULT')
if not (0 <= d < g < o): probs.append('R2 the OS route is not taken only after a refused bind (direct, then the refusal check, then default)')
if 'const val BIND_REFUSED' not in k or re.search(r'BIND_REFUSED\s*=\s*"[^"]*(EPERM|EACCES|not permitted|Permission denied)', k, re.I): probs.append('R3 BIND_REFUSED is missing or carries the EPERM text')
fallback = fn[o:] if o >= 0 else ''
rows = re.findall(r'EndpointReach\((?:true|false|null),[^\n]*', fallback)
if len(rows) != 4 or any('$BIND_REFUSED' not in r for r in rows): probs.append('R3 not every one of the 4 fallback rows names the refusal (BIND_REFUSED)')
if re.search(r'\$err\b(?!2)', fallback): probs.append('R3 a fallback row carries the first (EPERM) error text')
if not re.search(r'inTunnel -> EndpointReach\(null,', fn): probs.append('R4 a reach from the tunnel is not ok=null')
if not re.search(r'c\.addresses\.any \{ it\.substringBefore\(\'/\'\) == from \}', fn): probs.append('R4 the source address is not checked against the tunnel addresses')
if 'hs && ep.ok != false' not in peer: probs.append('R4 the row verdict does not keep the handshake as the proof when the reach is inconclusive')
for t in ['a refused bind goes by the OS route', 'a reach that only crossed the tunnel proves nothing', "the endpoint's own failure by the OS route is a FAIL",
          'a second refusal keeps its EPERM text', 'a bind that works stays the direct probe']:
    if t not in ut: probs.append('R5 the unit test lacks: ' + t)
print('\n'.join(probs) if probs else 'OK')
PY
}

out="$(check "$KT" "$UT")"
[ "$out" = OK ] && ok "R1-R5 hold on the real sources" || bad "real sources: $out"

TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
mut() { # <name> <kt|ut> <python expr over s>
  cp "$KT" "$TMP/k.kt"; cp "$UT" "$TMP/u.kt"
  local f="$TMP/k.kt"; [ "$2" = ut ] && f="$TMP/u.kt"
  python3 -I - "$f" "$3" <<'PY' || { bad "mutation '$1' changed nothing"; return; }
import sys
p, e = sys.argv[1:3]
s = open(p, encoding='utf-8').read(); n = eval(e, {"s": s})
if n == s: sys.exit(1)
open(p, 'w', encoding='utf-8').write(n)
PY
  [ "$(check "$TMP/k.kt" "$TMP/u.kt")" = OK ] && bad "mutation '$1' was not caught" || ok "mutation RED: $1"
}
mut "the old bare direct connect back in the peer row" kt 's.replace("val ep = endpointTcp443(s.host, c, io, timeoutMs, nowMs)", "val ep = endpointTcp443(s.host, c, io, timeoutMs, nowMs); io.tcpFrom(s.host, 443, timeoutMs, C3MeshProbe.VIA_DIRECT)")'
mut "fallback on every error, not only a refusal" kt 's.replace("if (!ProbeV2.proberFailed(err)) return EndpointReach(false, \"direct\", \"endpoint tcp :443: $err\")\n", "")'
mut "the EPERM text in a fallback row" kt 's.replace("outside the tunnel ($ms2 ms; $BIND_REFUSED)", "outside the tunnel ($ms2 ms; $err)")'
mut "a tunnel reach counted as the endpoint reach" kt 's.replace("inTunnel -> EndpointReach(null,", "inTunnel -> EndpointReach(true,")'
mut "an inconclusive reach fails the row" kt 's.replace("hs && ep.ok != false", "hs && ep.ok == true")'
mut "the unit test case for the tunnel dropped" ut 's.replace("a reach that only crossed the tunnel proves nothing", "a reach")'

echo "test-peer-endpoint-2052: $PASS passed, $FAIL failed"
[ "$FAIL" -eq 0 ]
