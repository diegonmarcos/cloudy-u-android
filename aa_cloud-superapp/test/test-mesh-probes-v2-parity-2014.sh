#!/usr/bin/env bash
# Tester #2014 (rule 16, add-only): FIELD PARITY of the VPN probes report against revision afc3872bf9, the tree before the
# follow-up. Static, no device. Nothing that revision had may be gone: no row state, tier, layer, verdict, row id, item field,
# header line, test tag, label, dump section, A-F group, page, status row, control, probed target, string, IPC op, port method.
#  P1 every fact extracted from the old tree is still in this tree (the fixture is test/data/mesh-probes-v2-parity-afc3872bf9.json)
#  P2 the three v1 testers (ProbeV2Test, MeshProbeV2PageTest, test-mesh-probes-v2-2014.sh) are byte-identical: the v1 behaviour is
#     held by the same assertions as before, not by edited ones
#  P3 when the old revision is in this clone, the fixture is exactly what the extractor reads from it (it was not typed by hand)
#  M  mutations: each removal must turn P1 red
#  --regen rewrites the fixture from the old revision (needs it in the clone).
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"; ROOT="$(cd "$APP/.." && pwd)"
REV=afc3872bf9
FIX="$APP/test/data/mesh-probes-v2-parity-$REV.json"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
command -v python3 >/dev/null || { echo "FATAL: python3 missing"; exit 2; }
M=app/src/main/java/com/diegonmarcos/superapp/network
T=app/src/test/java/com/diegonmarcos/superapp/network/mesh
FILES="$M/mesh/MeshProbeV2.kt $M/mesh/MeshProbeV2Rows.kt $M/mesh/MeshProber.kt $M/mesh/MeshReport.kt $M/mesh/MeshPort.kt $M/mesh/MeshStore.kt $M/DnsOverview.kt
build.json app/src/main/res/values/strings.xml app/src/main/res/values-es/strings.xml $T/ProbeV2Test.kt $T/MeshProbeV2PageTest.kt test/test-mesh-probes-v2-2014.sh"

extract() { # <tree root> -> the facts of that tree, as JSON on stdout
python3 -I - "$1" <<'PY'
import hashlib, json, re, sys
root = sys.argv[1]
M = 'app/src/main/java/com/diegonmarcos/superapp/network'
T = 'app/src/test/java/com/diegonmarcos/superapp/network/mesh'
def rd(p): return open(root + '/' + p, encoding='utf-8').read()
def body(src, head):  # the brace block that follows `head`
    i = src.index(head); j = src.index('{', i); d = 0
    for k in range(j, len(src)):
        d += (src[k] == '{') - (src[k] == '}')
        if d == 0: return src[j + 1:k]
    return ''
v2, rows, prober, report, port, store = (rd(M + '/mesh/' + f) for f in ('MeshProbeV2.kt', 'MeshProbeV2Rows.kt', 'MeshProber.kt', 'MeshReport.kt', 'MeshPort.kt', 'MeshStore.kt'))
ov = rd(M + '/DnsOverview.kt')
out = {}
out['states'] = re.search(r'enum class State \{([^}]*)\}', v2).group(1).replace(' ', '').split(',')
out['state_words'] = sorted(set(re.findall(r'State\.\w+ -> (?:if \(dep\.isBlank\(\)\) )?"([^"$]+)"', body(v2, 'fun word(s: State'))))
out['tiers'] = re.findall(r'"(T\d)"', re.search(r'val TIERS = listOf\(([^)]*)\)', v2).group(1))
out['layers'] = re.findall(r'"(\w+)"', re.search(r'val LAYERS = listOf\(([^)]*)\)', v2).group(1))
out['constants'] = sorted('%s=%s' % c for c in re.findall(r'const val (\w+) = "([^"]*)"', v2))
out['verdicts'] = ['%s|%s|%s' % v for v in re.findall(r'^\s+(\w+)\("([^"]*)", (true|false)\),', body(v2, 'enum class Verdict'), re.M)]
out['item_fields'] = re.findall(r'val (\w+):', re.search(r'data class Item\((.*?)\) \{', v2, re.S).group(1))
out['facts_fields'] = re.findall(r'val (\w+):', re.search(r'data class Facts\((.*?)\n    \)', v2, re.S).group(1))
out['header_lines'] = re.findall(r'^\s+"([^"]+)" to ', body(v2, 'fun headerFacts('), re.M) or re.findall(r'"([A-Z][^"]*)" to ', v2[v2.index('fun headerFacts('):v2.index('fun headerFacts(') + 1200])
out['row_id_shapes'] = sorted(set(re.findall(r'Triple\(("[^"]*"|[A-Z_]+),', body(v2, 'internal fun place('))))
out['v2_functions'] = sorted(set(re.findall(r'^    (?:internal )?fun (\w+)\(', v2, re.M)))
out['severity'] = re.findall(r'State\.(\w+)', re.search(r'val SEVERITY = listOf\(([^)]*)\)', v2).group(1))
out['tags'] = sorted(set(re.findall(r'const val (\w+) = "(mesh:pv2:[^"]*)"', rows)) | set(re.findall(r'fun (\w+)\([^)]*\) = "(mesh:pv2:[^"]*)"', rows)))
out['tags'] = ['%s=%s' % t for t in out['tags']]
out['labels'] = sorted(set('%s/%s' % l for l in re.findall(r'declLabel\("(\w+)", "(\w+)"', rows)))
out['label_kinds'] = sorted(set(re.findall(r'declLabel\("(\w+)", [a-z]', rows)))
out['groups'] = re.findall(r'"(\w+)"', re.search(r'val GROUPS = listOf\(([^)]*)\)', prober).group(1))
out['group_letters'] = sorted('%s=%s' % x for x in re.findall(r'"(\w+)" to "([A-F])"', prober))
out['group_titles'] = sorted(re.findall(r'"(\w+)" to "[^"]{3,}"', re.search(r'val TITLES = mapOf\((.*?)\)\n', prober, re.S).group(1)))
out['probe_kinds'] = sorted(set(re.findall(r'^\s+"(\w+)" -> \{', body(prober, 'fun probeOne('), re.M)))
out['dump_sections'] = re.findall(r'line\("== ([^"(]+?)(?: \(|")', report)
out['port_methods'] = sorted(set(re.findall(r'fun (\w+)\(', port)))
out['store_probe_api'] = sorted(set(re.findall(r'^    (?:fun|var|val) (prob\w+|activeTier|reportText|startProber|cancelProber)\b', store, re.M)))
out['engine_ids'] = sorted(set(re.findall(r'^\s+"([\w.]+)" to \{', store, re.M)))
out['ipc_ops'] = re.findall(r'AppDebugServer\.Op\("([^"]+)"', ov)
out['dns_overview_keys'] = sorted(set(re.findall(r'\.put\("(\w+)"', body(ov, 'fun collect('))))
b = json.loads(rd('build.json'))['ui']['mesh_page']
out['status_sections'] = ['%s:%s' % (s['id'], ','.join(s['rows'])) for s in b['status_sections']]
out['pages'] = sorted(p['id'] for p in b['pages'])
out['page_rows'] = sorted('%s/%s' % (p['id'], r) for p in b['pages'] for r in p.get('rows', []))
out['page_controls'] = sorted('%s/%s' % (p['id'], c['id']) for p in b['pages'] for c in p.get('controls', []))
out['tabs'] = sorted('%s:%s' % (t['id'], ','.join(t.get('sections', []))) for t in b['tabs'])
pr = b['prober']
out['probed_private'] = sorted('%s=%s' % (n['id'], n.get('host', '')) for n in pr['private_names'])
out['probed_public'] = sorted('%s=%s' % (n['id'], n.get('url', '')) for n in pr['public_urls'])
out['probed_ips'] = sorted('%s=%s:%s' % (n['id'], n['ip'], n.get('port', 443)) for n in pr['ip_targets'])
out['meshes'] = sorted('%s|%s|%s|%s|%s' % (m['id'], m['cidr'], m['cidr6'], m['resolver'], m['name']) for m in b['meshes'])
out['reach_hosts'] = sorted(b['reach_hosts'])
out['mtu_probe_sizes'] = [str(x) for x in b['mtu_probe_sizes']]
for k, f in (('strings_en', 'app/src/main/res/values/strings.xml'), ('strings_es', 'app/src/main/res/values-es/strings.xml')):
    out[k] = sorted(set(re.findall(r'<string name="(mesh_[a-z0-9_]+)"', rd(f))))
for k, f in (('v1_unit_tests', T + '/ProbeV2Test.kt'), ('v1_page_tests', T + '/MeshProbeV2PageTest.kt')):
    out[k] = re.findall(r'@Test fun `([^`]+)`', rd(f))
out['v1_tester_sha256'] = ['%s=%s' % (f, hashlib.sha256(rd(f).encode('utf-8')).hexdigest()) for f in (T + '/ProbeV2Test.kt', T + '/MeshProbeV2PageTest.kt', 'test/test-mesh-probes-v2-2014.sh')]
for k, v in out.items():
    if not v: raise SystemExit('extractor read nothing for %s: the source moved, fix the extractor' % k)
json.dump(out, sys.stdout, indent=1, sort_keys=True, ensure_ascii=False)
PY
}

old_tree() { # <dir>: the files of $REV, or non-zero when this clone does not hold it
  git -C "$ROOT" cat-file -e "$REV^{commit}" 2>/dev/null || return 1
  local f
  for f in $FILES; do mkdir -p "$1/$(dirname "$f")"; git -C "$ROOT" show "$REV:aa_cloud-superapp/$f" > "$1/$f" 2>/dev/null || return 1; done
}

compare() { # <fixture json> <now json> -> one line per fact that is gone, or OK
python3 -I - "$1" "$2" <<'PY'
import json, sys
old, new = json.load(open(sys.argv[1], encoding='utf-8')), json.load(open(sys.argv[2], encoding='utf-8'))
gone = []
for k, v in old.items():
    have = new.get(k, [])
    for x in v:
        if x not in have: gone.append('%s: %s' % (k, x))
    # order is part of the fact where it is drawn in order
    if k in ('states', 'tiers', 'layers', 'groups', 'header_lines', 'item_fields', 'facts_fields', 'dump_sections', 'severity'):
        kept = [x for x in have if x in v]
        if kept != v and not [g for g in gone if g.startswith(k + ':')]: gone.append('%s: the order changed, %r -> %r' % (k, v, kept))
    if k == 'verdicts' and have[:len(v)] != v and not [g for g in gone if g.startswith('verdicts:')]: gone.append('verdicts: an entry of before moved')
print('\n'.join(gone) or 'OK')
PY
}

W="$(mktemp -d)"
if [ "${1:-}" = "--regen" ]; then
  old_tree "$W/old" || { echo "FATAL: revision $REV is not in this clone"; rm -rf "$W"; exit 2; }
  extract "$W/old" > "$FIX" || { echo "FATAL: extractor failed on $REV"; rm -rf "$W"; exit 2; }
  echo "wrote $FIX from $REV"; rm -rf "$W"; exit 0
fi
[ -s "$FIX" ] || { echo "FATAL: $FIX missing (run with --regen in a clone that holds $REV)"; rm -rf "$W"; exit 2; }

echo "== P1: nothing revision $REV had is gone =="
if extract "$APP" > "$W/now.json" 2> "$W/err"; then
  r="$(compare "$FIX" "$W/now.json")"
  n="$(python3 -I -c 'import json,sys; print(sum(len(v) for v in json.load(open(sys.argv[1], encoding="utf-8")).values()))' "$FIX")"
  if [ "$r" = OK ]; then ok "all $n facts of $REV are still here (states, tiers, layers, verdicts, row ids, fields, header, tags, labels, dump, groups, pages, rows, controls, targets, strings, ops, port)"
  else bad "gone since $REV:"; printf '%s\n' "$r" | sed 's/^/      /'; fi
else bad "the extractor could not read this tree: $(cat "$W/err")"; fi

echo "== P2: the v1 testers are byte-identical =="
r="$(python3 -I - "$FIX" "$W/now.json" <<'PY'
import json, sys
o, n = json.load(open(sys.argv[1])), json.load(open(sys.argv[2]))
d = [x.split('=')[0] for x in o['v1_tester_sha256'] if x not in n.get('v1_tester_sha256', [])]
print('; '.join(d) or 'OK')
PY
)"
if [ "$r" = OK ]; then ok "ProbeV2Test.kt, MeshProbeV2PageTest.kt and test-mesh-probes-v2-2014.sh are the files of $REV"; else bad "edited since $REV: $r"; fi

echo "== P3: the fixture is the old revision's own facts =="
if old_tree "$W/old"; then
  if extract "$W/old" > "$W/old.json" 2> "$W/err" && cmp -s "$W/old.json" "$FIX"; then ok "the fixture equals a fresh extraction of $REV"
  else bad "the fixture differs from what the extractor reads at $REV (run --regen) $(cat "$W/err" 2>/dev/null)"; fi
else echo "  SKIP: revision $REV is not in this clone (shallow checkout); P1 and P2 compare against the committed fixture"; fi

echo "== M: mutations (a removal must be red) =="
mut() { # <name> <file relative to the app> <python expr on s>
  local n="$1" f="$2" e="$3" x
  rm -rf "$W/m"; mkdir -p "$W/m"
  for x in $FILES; do mkdir -p "$W/m/$(dirname "$x")"; cp "$APP/$x" "$W/m/$x"; done
  python3 -I - "$W/m/$f" "$e" <<'PY'
import sys
s = open(sys.argv[1], encoding='utf-8').read(); t = eval(sys.argv[2], {'s': s})
if t == s: sys.exit(3)
open(sys.argv[1], 'w', encoding='utf-8').write(t)
PY
  [ $? = 0 ] || { bad "mutation did not apply: $n"; return; }
  if extract "$W/m" > "$W/m.json" 2>/dev/null && [ "$(compare "$FIX" "$W/m.json")" = OK ]; then bad "mutation stayed green: $n"; else ok "mutation red: $n"; fi
}
mut "a row state removed"              "$M/mesh/MeshProbeV2.kt"     "s.replace('PASS, FAIL, WARN, NA, BLOCKED, PROBE_ERROR', 'PASS, FAIL, WARN, NA, BLOCKED')"
mut "a verdict removed"                "$M/mesh/MeshProbeV2.kt"     "s.replace('        UP_REDUCED_RESILIENCE(\"UP — REDUCED RESILIENCE (no fallback T2)\", true),\n', '')"
mut "a verdict's meaning reworded"     "$M/mesh/MeshProbeV2.kt"     "s.replace('DEGRADED_HUB_DNS(\"DEGRADED (hub DNS)\", false)', 'DEGRADED_HUB_DNS(\"DEGRADED\", true)')"
mut "a layer removed"                  "$M/mesh/MeshProbeV2.kt"     "s.replace('\"L5\", \"L6\", \"POSTURE\"', '\"L5\", \"POSTURE\"')"
mut "an item field removed"            "$M/mesh/MeshProbeV2.kt"     "s.replace('val dep: String = \"\", val detail: String = \"\", val legacy: String = \"\",', 'val dep: String = \"\", val detail: String = \"\",')"
mut "a header line removed"            "$M/mesh/MeshProbeV2.kt"     "s.replace('        \"Always-on\" to when (alwaysOn) { true -> \"on\"; false -> \"off\"; null -> \"unknown\" },\n', '')"
mut "a row id shape removed"           "$M/mesh/MeshProbeV2.kt"     "s.replace('Triple(\"t3.l1.cf_edge\", \"T3\", \"L1\")', 'Triple(\"t3.l1.edge\", \"T3\", \"L1\")')"
mut "a test tag removed"               "$M/mesh/MeshProbeV2Rows.kt" "s.replace('    const val DIFF = \"mesh:pv2:diff\"\n', '')"
mut "an A-F group removed"             "$M/mesh/MeshProber.kt"      "s.replace('\"fallbacks\", \"ipv4\", \"ipv6\")', '\"fallbacks\", \"ipv4\")', 1)"
mut "the A-F dump section removed"     "$M/mesh/MeshReport.kt"      "s.replace('line(\"== Prober\")', 'line(\"\")')"
mut "the legacy prober row dropped"    "build.json"                 "__import__('re').sub(r'(\"probes_report\",\\s*)\"prober\",?', r'\\1', s, 1)"
mut "a probed private name removed"    "build.json"                 "__import__('re').sub(r'\\{ *\"id\": \"caddy\"[^}]*\\},\\s*', '', s, 1)"
mut "a string removed"                 "app/src/main/res/values/strings.xml" "__import__('re').sub(r'    <string name=\"mesh_cause_device_dns\">[^\\n]*\\n', '', s, 1)"
mut "the DNS overview op removed"      "$M/DnsOverview.kt"          "s.replace('AppDebugServer.Op(\"dns/overview\"', 'AppDebugServer.Op(\"dns/gone\"')"
mut "a port method removed"            "$M/mesh/MeshPort.kt"        "s.replace('    fun vpnDnsServers(): List<String>? = null\n', '')"
mut "a v1 unit test removed"           "$T/ProbeV2Test.kt"          "s.replace('@Test fun \`only FAIL is red, and the six states have their words\`', 'fun gone')"
rm -rf "$W"
echo "passed=$PASS failed=$FAIL"; [ "$FAIL" = 0 ]
