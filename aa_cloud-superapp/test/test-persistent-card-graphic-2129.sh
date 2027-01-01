#!/usr/bin/env bash
# Tester (#2129): every persistent Cloud SA card declares AND renders a graphic, and this guard is mutation-tested.
#   G1 build.json::ui.notification_center::card_graphics names every persistent system_notification producer (or the producer is in
#      card_graphics_exempt with a reason); nothing declared is not a producer
#   G2 each declared card's owner calls its declared source AND attaches it with CardGraphicNotif.attach
#   G3 the Battery, MyHealth and AI builders return a non-null Bar (a card without a figure still draws its track)
#   G4 the AI fetch tries the declared mesh origins with no bearer before the public leg
#   G5 (#2136) the Mesh card lists every declared member in declared order (hub read, direct vs via hub, gcp-vm relaunching), declares kind peer_rows, builds one PeerLine per peer with its sparkline, samples the tunnel counters in the
#      card's own refresh, and the codec, the notification renderer and the Notify card each draw the rows AND the sparkline
#   G6 (#2142 / #2143) a card may carry TWO or more graphics: `also` in card_graphics names MyHealth's Body Battery and Weather's hourly temperature and rain charts; each one's source is built by the card's owner and
#      passed in a CardGraphic.Stack; the codec, the notification renderer and the Notify card draw the stack and the hourly series; the Body Battery constants are declared (bb_* options) and its model exists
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
cli = os.path.join(root, '../ab_cloud-libs-shared/libs/ai-usage/src/androidMain/kotlin/com/diegonmarcos/superapp/notificationcenter/AiUsageClient.kt')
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
req_also = {'myhealth': ['body_battery'], 'weather_today': ['temp_hourly', 'rain_hourly']}
for i, ids in req_also.items():
    have = {a['id'] for a in decl.get(i, {}).get('also', [])}
    for a in ids:
        if a not in have: out.append(f'G6 {i} must declare its extra graphic {a}')
for i, d in decl.items():
    so = code(d['owner']) or ''
    for a in d.get('also', []):
        if a['source'] + '(' not in so: out.append(f'G6 {i}: {d["owner"]} does not call {a["source"]} for {a["id"]}')
hs = code('notificationcenter/HealthBadgeService.kt') or ''
if 'CardGraphic.Stack(listOf(HealthBadgeModel.graphic(f, goalKm()), HealthBadgeModel.bodyBattery(' not in hs: out.append('G6 MyHealth must stack the km bar FIRST, then Body Battery')
if 'bodyBatteryLines(' not in hs: out.append('G6 the expanded MyHealth card carries no Body Battery lines')
ws = code('notificationcenter/WeatherBadgeService.kt') or ''
if 'CardGraphic.stack(listOf(WeatherModel.tempChart(' not in ws or 'WeatherModel.rainChart(' not in ws: out.append('G6 the Weather card must stack temperature, rain, then the daily columns')
hm = code('notificationcenter/HealthBadgeModel.kt') or ''
if 'fun bodyBattery(f: Face?, p: BodyBatteryModel.Params, nowMs: Long): CardGraphic.Bar {' not in hm: out.append('G6 the Body Battery builder is missing or can return null')
bm = code('notificationcenter/BodyBatteryModel.kt')
if bm is None or 'fun compute(' not in bm or 'const val LIMITATION' not in bm: out.append('G6 the Body Battery model or its limitation line is missing')
mh = [p_ for p_ in nc['producers'] if p_['id'] == 'myhealth']
keys = {c['key'] for p_ in mh for c in p_.get('customization', [])}
for k in ('bb_charge_8h', 'bb_charge_7h', 'bb_charge_6h', 'bb_charge_5h', 'bb_nap_per_30min', 'bb_steps_per_point', 'bb_baseline', 'bb_waking_hours', 'bb_default_wake_hour', 'bb_carry_days', 'bb_max_level'):
    if k not in keys: out.append(f'G6 the Body Battery constant {k} is not declared in build.json')
if '"stack\\t"' not in cg or 'text.startsWith("stack' not in cg or '"series" -> Series(' not in cg or 'is Series -> buildString' not in cg: out.append('G6 the codec does not carry a stack or an hourly series')
if 'is Stack -> {' not in cn or 'is Series -> drawSeries(' not in cn: out.append('G6 the notification draws no stack or no hourly series')
if 'is CardGraphic.Stack ->' not in cr or 'is CardGraphic.Series ->' not in cr: out.append('G6 the Notify card draws no stack or no hourly series')
print('\n'.join(out))
PY
}

echo "== G: the tree as it is =="
R="$(check_root "$APP")"
[ -z "$R" ] && ok "every persistent card declares, builds and attaches its graphic; the AI fetch is mesh first" || { echo "$R" | sed 's/^/    /'; bad "the guard is red on the real tree"; }

echo "== M: mutants (each must turn the guard RED) =="
T="$(mktemp -d)"
trap 'rm -rf "$T"' EXIT
mkdir -p "$T/ab_cloud-libs-shared/libs/ai-usage/src/androidMain/kotlin/com/diegonmarcos/superapp/notificationcenter"
cp "$APP/../ab_cloud-libs-shared/libs/ai-usage/src/androidMain/kotlin/com/diegonmarcos/superapp/notificationcenter/AiUsageClient.kt" "$T/ab_cloud-libs-shared/libs/ai-usage/src/androidMain/kotlin/com/diegonmarcos/superapp/notificationcenter/"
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
elif kind == 'also':
    p = w + '/build.json'; j = json.load(open(p)); e = j['ui']['notification_center']['card_graphics'][a]
    e['also'] = [x for x in e['also'] if x['id'] != b]; json.dump(j, open(p, 'w'))
elif kind == 'optdrop':
    p = w + '/build.json'; j = json.load(open(p))
    for pr in j['ui']['notification_center']['producers']:
        if pr['id'] == 'myhealth': pr['customization'] = [c for c in pr['customization'] if c['key'] != a]
    json.dump(j, open(p, 'w'))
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

# #2142 / #2143 two graphics on one card: dropping Body Battery, either Weather chart, the stack or a renderer must fail
mut "Body Battery declaration removed"   'also|myhealth|body_battery'
mut "Temperature chart declaration removed" 'also|weather_today|temp_hourly'
mut "Rain chart declaration removed"     'also|weather_today|rain_hourly'
mut "Body Battery dropped from the card" 'rename|notificationcenter/HealthBadgeService.kt|HealthBadgeModel.bodyBattery('
mut "Body Battery lines dropped"         'rename|notificationcenter/HealthBadgeService.kt|bodyBatteryLines('
mut "Temperature chart dropped from the card" 'rename|notificationcenter/WeatherBadgeService.kt|WeatherModel.tempChart('
mut "Rain chart dropped from the card"   'rename|notificationcenter/WeatherBadgeService.kt|WeatherModel.rainChart('
mut "Weather charts no longer stacked first" 'rename|notificationcenter/WeatherBadgeService.kt|CardGraphic.stack(listOf(WeatherModel.tempChart('
mut "Body Battery builder made nullable" 'rename|notificationcenter/HealthBadgeModel.kt|fun bodyBattery(f: Face?, p: BodyBatteryModel.Params, nowMs: Long): CardGraphic.Bar {'
mut "Body Battery model removed"         'rename|notificationcenter/BodyBatteryModel.kt|fun compute('
mut "Body Battery limitation line removed" 'rename|notificationcenter/BodyBatteryModel.kt|const val LIMITATION'
mut "Body Battery constant undeclared"   'optdrop|bb_steps_per_point|'
mut "Codec drops the stack"              'rename|notificationcenter/CardGraphic.kt|text.startsWith("stack'
mut "Codec drops the series"             'rename|notificationcenter/CardGraphic.kt|"series" -> Series('
mut "Notification drops the stack"       'rename|notificationcenter/CardGraphicNotif.kt|is Stack -> {'
mut "Notification drops the hourly series" 'rename|notificationcenter/CardGraphicNotif.kt|is Series -> drawSeries('
mut "Notify card drops the stack"        'rename|launcher/CardGraphicRow.kt|is CardGraphic.Stack ->'
mut "Notify card drops the hourly series" 'rename|launcher/CardGraphicRow.kt|is CardGraphic.Series ->'

echo "== $PASS passed, $FAIL failed =="
[ "$FAIL" -eq 0 ]
