#!/usr/bin/env bash
# Tester (#2129): every persistent Cloud SA card declares AND renders a graphic, and this guard is mutation-tested.
#   G1 build.json::ui.notification_center::card_graphics names every persistent system_notification producer (or the producer is in
#      card_graphics_exempt with a reason); nothing declared is not a producer
#   G2 each declared card's owner calls its declared source AND attaches it with CardGraphicNotif.attach
#   G3 the Battery, MyHealth and AI builders return a non-null Bar (a card without a figure still draws its track)
#   G4 the AI fetch tries the declared mesh origins with no bearer before the public leg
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
nc = json.load(open(J(root, 'build.json')))['ui']['notification_center']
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
    W="$T/aa_cloud-superapp"; rm -rf "$W"; mkdir -p "$W/$NCDIR/notificationcenter"
    cp "$APP/build.json" "$W/"
    ( cd "$APP/$NCDIR" && cp App.kt "$W/$NCDIR/" && cp notificationcenter/*.kt "$W/$NCDIR/notificationcenter/" )
    python3 - "$W" "$2" <<'PY' || { bad "$1: mutation target missing"; return; }
import sys, json, re
w, spec = sys.argv[1], sys.argv[2]
kind, a, b = spec.split('|', 2) if spec.count('|') >= 2 else (spec.split('|')[0], spec.split('|')[1], '')
if kind == 'decl':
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

echo "== $PASS passed, $FAIL failed =="
[ "$FAIL" -eq 0 ]
