#!/usr/bin/env bash
# Tester (#2129): every persistent Cloud SA card declares AND renders a graphic, and this guard is mutation-tested.
#   G1 build.json::ui.notification_center::card_graphics names every persistent system_notification producer (or the producer is in
#      card_graphics_exempt with a reason); nothing declared is not a producer
#   G2 each declared card's owner calls its declared source AND attaches it with CardGraphicNotif.attach
#   G3 the Battery, MyHealth and AI builders return a non-null Bar (a card without a figure still draws its track)
#   G4 the AI fetch tries the declared mesh origins with no bearer before the public leg
#   G5 (#2136) the Mesh card lists every declared member in declared order (hub read, direct vs via hub, gcp-vm relaunching), declares kind peer_rows, builds one PeerLine per peer with its sparkline, samples the tunnel counters in the
#      card's own refresh, and the codec, the notification renderer and the Notify card each draw the rows AND the sparkline
#   M  every mutant (a card's declaration deleted, its attach removed, its source call removed, a builder made nullable) turns G1-G4 RED
# The check is `check_root DIR`; the mutation half copies the few files it reads into a scratch dir, breaks ONE thing and requires a failure.
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
NCDIR="app/src/main/java/com/diegonmarcos/superapp"

check_root() {   # $1 = a tree holding build.json and app/src/main/...; prints one line per problem, nothing when green
python3 - "$1" <<'PY'
import json, os, sys
root = sys.argv[1]
J = os.path.join
_ui = json.load(open(J(root, 'build.json')))['ui']; nc = _ui['notification_center']; nc_mp = _ui['mesh_page'].get('fleet_peers', {})
base = J(root, 'app/src/main/java/com/diegonmarcos/superapp')
def code(rel):
    p = J(base, rel)
    if not os.path.isfile(p): return None
    return '\n'.join(l for l in open(p).read().split('\n') if not l.strip().startswith(('*', '//', '/*')))
out = []
decl = nc.get('card_graphics', {}); exempt = nc.get('card_graphics_exempt', {}); bg = nc.get('card_graphics_background', {})
persist = [p['id'] for p in nc['producers'] if p.get('persistent') and p.get('surface', '').startswith('system_notification')]
for i in persist:
    if i not in decl and i not in exempt: out.append(f'G1 {i} is persistent with no declared graphic and no exemption')
    if i in decl and i in exempt: out.append(f'G1 {i} is declared and exempt')
for i in decl:
    if i not in persist: out.append(f'G1 {i} declares a graphic but is not a persistent producer')
for i, why in exempt.items():
    if not str(why).strip(): out.append(f'G1 {i} is exempt without a reason')
for i in ('network_mesh', 'network_data', 'battery_status', 'myhealth', 'weather_today', 'ai_usage'):
    if i not in decl: out.append(f'G1 {i} must declare its graphic')
if 'cloud-store' not in bg: out.append('G1 cloud-store must declare its graphic')
for i, d in list(decl.items()) + list(bg.items()):
    s = code(d['owner'])
    if s is None: out.append(f'G2 {i}: owner {d["owner"]} is missing'); continue
    if d['source'] + '(' not in s: out.append(f'G2 {i}: {d["owner"]} does not call {d["source"]}')
    if 'CardGraphicNotif.attach(' not in s: out.append(f'G2 {i}: {d["owner"]} never attaches the graphic')
for rel, fn in (('notificationcenter/BatteryBadgeModel.kt', 'fun graphic(r: BatteryReport): CardGraphic.Bar {'),
                ('notificationcenter/HealthBadgeModel.kt', 'fun graphic(f: Face?, goalKm: Double): CardGraphic.Bar {'),
                ('notificationcenter/AiBadgeGraphic.kt', 'fun graphic(snap: AiUsageModel.Snapshot?, nowMs: Long, note: String, budgetUsd: Double): CardGraphic.Bar {')):
    s = code(rel)
    if s is None or fn not in s: out.append(f'G3 {rel}: the builder is missing or can return null')
svc = code('notificationcenter/AiBadgeService.kt') or ''
if 'meshBases = BuildConfig.UI_C3_OPS_MESH_BASES' not in svc: out.append('G4 the AI fetch does not pass the mesh origins')
cli = os.path.join(root, '../ab_cloud-libs-shared/libs/ai-usage/src/main/kotlin/com/diegonmarcos/superapp/notificationcenter/AiUsageClient.kt')
if os.path.isfile(cli):
    c = '\n'.join(l for l in open(cli).read().split('\n') if not l.strip().startswith(('*', '//', '/*')))
    if not (0 <= c.find('mesh.get(') < c.find('fleet.get(') < c.find('plain.get(')): out.append('G4 the legs are not mesh, fleet, public in that order')
    if c.count('Authorization') != 1: out.append('G4 the bearer must be added in exactly one (the public) leg')
nm = code('network/NetworkBadgeModel.kt') or ''
ns = code('notificationcenter/NetworkBadgeService.kt') or ''
if decl.get('network_mesh', {}).get('kind') != 'peer_rows': out.append('G5 network_mesh must declare kind peer_rows')
for tok, why in (('CardGraphic.PeerRows(', 'builds no peer rows'), ('CardGraphic.PeerLine(', 'builds no peer line'),
                 ('spark = CardGraphic.spark(', 'gives the rows no sparkline'), ('dotColor(s, p)', 'gives the rows no status dot')):
    if nm.count(tok) < (1 if tok == 'dotColor(s, p)' else 2): out.append(f'G5 the Mesh model {why}')
for tok, why in (('history.record(', 'never samples the tunnel counters'), ('rates = history.rates(', 'never hands the rates to the rows')):
    if ns.count(tok) < 2: out.append(f'G5 the Mesh service {why}')
ph = code('network/PeerHistory.kt') or ''
if 'fun rates(' not in ph or 'fun record(' not in ph: out.append('G5 PeerHistory (the ring buffer) is missing')
cg = code('notificationcenter/CardGraphic.kt') or ''
if '"peers" -> PeerRows(' not in cg or 'is PeerRows -> buildString' not in cg: out.append('G5 the codec does not carry peer rows')
cn = code('notificationcenter/CardGraphicNotif.kt') or ''
if 'is PeerRows -> drawPeers(' not in cn: out.append('G5 the notification draws no peer rows')
if cn.count('drawSpark(') < 2: out.append('G5 the notification draws no sparkline')
mm = code('network/MeshMembers.kt') or ''
if 'fun merge(' not in mm or 'fun parseHub(' not in mm: out.append('G5 the member roster merge or the hub read parser is missing')
if 'dotColor(s, r)' not in nm or 'path = r.path' not in nm: out.append('G5 the member rows carry no dot or no path')
if 'MeshMembers.merge(' not in ns: out.append('G5 the Mesh service never builds the member rows')
if ns.count('readHubIfDue()') < 2 or '/security/wireguard' not in (open(os.path.join(root, 'build.json')).read()): out.append('G5 the hub read is not wired or not declared')
m6 = [m['name'] for m in nc_mp.get('members', [])][:6]
if m6 != ['oci-apps', 'oci-analytics', 'oci-mail', 'gcp-vm', 'surface-pro-8', 'samsung-s21+']: out.append(f'G5 the declared roster order is wrong: {m6}')
if any(m.get('state') == 'retired' for m in nc_mp.get('members', []) if m['name'] == 'gcp-vm'): out.append('G5 gcp-vm is declared retired')
cr = code('launcher/CardGraphicRow.kt') or ''
if 'SPARK_PITCH_DP.dp.toPx()' not in cr or 'CardGraphic.SPARK_PITCH_DP * d' not in cn: out.append('G5 a sparkline is not drawn with a fixed bar pitch')
if 'is CardGraphic.PeerRows ->' not in cr: out.append('G5 the Notify card draws no peer rows')
if cr.count('sparkline(') < 2: out.append('G5 the Notify card draws no sparkline')
print('\n'.join(out))
PY
}

echo "== G: the tree as it is =="
R="$(check_root "$APP")"
[ -z "$R" ] && ok "every persistent card declares, builds and attaches its graphic; the AI fetch is mesh first" || { echo "$R" | sed 's/^/    /'; bad "the guard is red on the real tree"; }

echo "== M: mutants (each must turn the guard RED) =="
T="$(mktemp -d)"
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/ab_cloud-libs-shared/libs/ai-usage/src/main/kotlin/com/diegonmarcos/superapp/notificationcenter"
cp "$APP/../ab_cloud-libs-shared/libs/ai-usage/src/main/kotlin/com/diegonmarcos/superapp/notificationcenter/AiUsageClient.kt" "$T/ab_cloud-libs-shared/libs/ai-usage/src/main/kotlin/com/diegonmarcos/superapp/notificationcenter/"
mut() {   # $1 = name, $2 = python that edits W (the scratch app dir) in place
    W="$T/aa_cloud-superapp"; rm -rf "$W"; mkdir -p "$W/$NCDIR/notificationcenter" "$W/$NCDIR/network" "$W/$NCDIR/launcher"
    cp "$APP/build.json" "$W/"
    ( cd "$APP/$NCDIR" && cp App.kt "$W/$NCDIR/" && cp notificationcenter/*.kt "$W/$NCDIR/notificationcenter/" \
        && cp network/NetworkBadgeModel.kt network/PeerHistory.kt network/MeshMembers.kt "$W/$NCDIR/network/" && cp launcher/CardGraphicRow.kt "$W/$NCDIR/launcher/" )
    python3 - "$W" "$2" <<'PY' || { bad "$1: mutation target missing"; return; }
import sys, json, re
w, spec = sys.argv[1], sys.argv[2]
kind, a, b = spec.split('|', 2) if spec.count('|') >= 2 else (spec.split('|')[0], spec.split('|')[1], '')
if kind == 'members':
    p = w + '/build.json'; j = json.load(open(p)); j['ui']['mesh_page']['fleet_peers']['members'].pop(0); json.dump(j, open(p, 'w'))
elif kind == 'decl':
    p = w + '/build.json'; j = json.load(open(p)); nc = j['ui']['notification_center']
    assert a in nc['card_graphics'] or a in nc['card_graphics_background']
    nc['card_graphics'].pop(a, None); nc['card_graphics_background'].pop(a, None)
    json.dump(j, open(p, 'w'))
else:
    p = w + '/app/src/main/java/com/diegonmarcos/superapp/' + a; s = open(p).read()
    assert b in s, 'target missing: ' + b
    open(p, 'w').write(s.replace(b, kind == 'drop' and 'Unit(' or kind == 'rename' and 'noGraphic(' or b, 1) if kind in ('drop', 'rename') else s.replace(b, '', 1))
PY
    R="$(check_root "$W")"
    [ -n "$R" ] && ok "RED on mutant $1" || bad "mutant $1 stays GREEN: the guard is blind to it"
}
for id in network_mesh network_data battery_status myhealth weather_today ai_usage cloud-store; do mut "declaration of $id removed" "decl|$id|"; done
mut "Mesh attach removed"    'drop|notificationcenter/NetworkBadgeService.kt|CardGraphicNotif.attach('
mut "Data attach removed"    'drop|notificationcenter/DataBadgeService.kt|CardGraphicNotif.attach('
mut "Battery attach removed" 'drop|notificationcenter/BatteryBadgeService.kt|CardGraphicNotif.attach('
mut "MyHealth attach removed" 'drop|notificationcenter/HealthBadgeService.kt|CardGraphicNotif.attach('
mut "Weather attach removed" 'drop|notificationcenter/WeatherBadgeService.kt|CardGraphicNotif.attach('
mut "AI attach removed"      'drop|notificationcenter/AiBadgeService.kt|CardGraphicNotif.attach('
mut "Store attach removed"   'drop|App.kt|CardGraphicNotif.attach('
mut "Weather source call renamed" 'rename|notificationcenter/WeatherBadgeService.kt|WeatherModel.graphic('
mut "Battery builder made nullable" 'rename|notificationcenter/BatteryBadgeModel.kt|fun graphic(r: BatteryReport): CardGraphic.Bar {'
mut "AI builder made nullable" 'rename|notificationcenter/AiBadgeGraphic.kt|fun graphic(snap: AiUsageModel.Snapshot?, nowMs: Long, note: String, budgetUsd: Double): CardGraphic.Bar {'
mut "AI fetch loses the mesh origins" 'rename|notificationcenter/AiBadgeService.kt|meshBases = BuildConfig.UI_C3_OPS_MESH_BASES'
# #2136 the Mesh card's per-peer rows and sparkline: dropping a row, the sparkline, the sampling or a renderer must fail
mut "Mesh peer rows dropped"        'rename|network/NetworkBadgeModel.kt|CardGraphic.PeerRows('
mut "Mesh peer line dropped"        'rename|network/NetworkBadgeModel.kt|CardGraphic.PeerLine('
mut "Mesh sparkline dropped"        'rename|network/NetworkBadgeModel.kt|spark = CardGraphic.spark('
mut "Mesh status dot dropped"       'rename|network/NetworkBadgeModel.kt|dotColor(s, p)'
mut "Mesh sampling removed"         'rename|notificationcenter/NetworkBadgeService.kt|history.record('
mut "Mesh rates not handed to rows" 'rename|notificationcenter/NetworkBadgeService.kt|rates = history.rates('
mut "Codec drops the peer rows"     'rename|notificationcenter/CardGraphic.kt|"peers" -> PeerRows('
mut "Notification drops the rows"   'rename|notificationcenter/CardGraphicNotif.kt|is PeerRows -> drawPeers('
mut "Notification drops the sparkline" 'drop|notificationcenter/CardGraphicNotif.kt|drawSpark('
mut "Notify card drops the rows"    'rename|launcher/CardGraphicRow.kt|is CardGraphic.PeerRows ->'
mut "Notify card drops the sparkline" 'drop|launcher/CardGraphicRow.kt|sparkline('
mut "Roster loses its first member" 'members|x|'
mut "Member merge dropped"          'rename|notificationcenter/NetworkBadgeService.kt|MeshMembers.merge('
mut "Hub read not wired"            'rename|notificationcenter/NetworkBadgeService.kt|readHubIfDue()'
mut "Member path dropped"           'rename|network/NetworkBadgeModel.kt|path = r.path'
mut "Notification sparkline pitch dropped" 'rename|notificationcenter/CardGraphicNotif.kt|CardGraphic.SPARK_PITCH_DP * d'
mut "Notify card sparkline pitch dropped"  'rename|launcher/CardGraphicRow.kt|SPARK_PITCH_DP.dp.toPx()'

echo "== $PASS passed, $FAIL failed =="
[ "$FAIL" -eq 0 ]
