#!/usr/bin/env bash
# Tester #2018: Phone > Smart Folders, the declared list (build.json ui.phone_smart_folders). Static, no device.
#  F1 groups, in order: Dev, Stores, Recent, Meta, Most Used; the folders of each group and their titles
#  F2 the 28 limits: Recent 28, New Apps, Large, the four Top 28; no Top 7 left
#  F3 Stores: Cloud Store and Aurora match by installer like the other stores; Cloud Store lists fleet apps too
#  F4 RULE 16 against test/data/phone-smart-folders-before-2018.json: every folder and every field that existed is still
#     declared, except the changes the ticket names; whatever installer Direct excluded it still excludes, and every installer
#     it stopped listing as unknown has a store folder of its own (nothing falls into nowhere)
#  F5 the Kotlin side knows both new rules and keeps no group, title or limit of its own
#  M  mutations: each must turn its check red
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
BJ="$APP/build.json"; BASE="$APP/test/data/phone-smart-folders-before-2018.json"
KT="$APP/app/src/main/java/com/diegonmarcos/superapp/apps"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
command -v python3 >/dev/null || { echo "FATAL: python3 missing"; exit 2; }
for f in "$BJ" "$BASE" "$KT/PhoneSmartFolders.kt" "$KT/AppSizes.kt"; do [ -s "$f" ] || { echo "FATAL: $f missing"; exit 2; }; done

# check <which> <build.json> -> OK or the problems
check() {
python3 -I - "$1" "$2" "$BASE" <<'PY'
import json, sys
which, bj, base = sys.argv[1:4]
F = json.load(open(bj))['ui']['phone_smart_folders']
by = {f['id']: f for f in F}
probs = []
if which == 'F1':
    groups = []
    for f in F:
        if not groups or groups[-1][0] != f['group']: groups.append((f['group'], []))
        groups[-1][1].append((f['id'], f['title']))
    want = [('Dev', [('samsung', 'Samsung'), ('google', 'Google'), ('cloud_apps', 'Cloud Apps'), ('cloud_libs', 'Cloud Libs')]),
            ('Stores', [('google_play', 'Google Play'), ('fdroid', 'F-Droid · Sideload'), ('uptodown', 'Uptodown'), ('cloud_store', 'Cloud Store'), ('aurora', 'Aurora'), ('direct', 'Direct')]),
            ('Recent', [('recent7', 'Recent 28'), ('recent48h', 'Recent 48h'), ('active_apps', 'Active Apps')]),
            ('Meta', [('new_apps', 'New Apps'), ('large', 'Large')]),
            ('Most Used', [('top_opened', 'Top 28 Open'), ('top_battery', 'Top 28 Battery'), ('top_time_usage', 'Top 28 Time Usage'), ('top_background', 'Top 28 Background')])]
    if groups != want: probs.append('groups are %r' % groups)
elif which == 'F2':
    for i in ('recent7', 'new_apps', 'large', 'top_opened', 'top_battery', 'top_time_usage', 'top_background'):
        if by[i]['rule'].get('limit') != 28: probs.append('%s limit is %r' % (i, by[i]['rule'].get('limit')))
    for f in F:
        if 'Top 7' in f['title'] or f['rule'].get('limit') == 7: probs.append('%s is still a 7' % f['id'])
    want = {'recent7': 'recent_used', 'new_apps': 'recently_installed', 'large': 'largest', 'top_background': 'top_background'}
    for i, t in want.items():
        if by[i]['rule']['type'] != t: probs.append('%s rule is %s' % (i, by[i]['rule']['type']))
    if not by['top_background']['rule'].get('window_h', 0) > 0: probs.append('top_background declares no window')
elif which == 'F3':
    for i, vals in (('cloud_store', ['com.diegonmarcos.cloudstore']), ('aurora', ['com.aurora.store', 'com.aurora.adroid'])):
        r = by[i]['rule']
        if r['type'] != by['google_play']['rule']['type'] or r['values'] != vals: probs.append('%s rule %r' % (i, r))
    inc = [f['id'] for f in F if f.get('include_constellation')]
    if inc != ['cloud_apps', 'cloud_libs', 'cloud_store']: probs.append('include_constellation on %r' % inc)
elif which == 'F4':
    before = json.load(open(base))['folders']
    # the changes the ticket names, and only these
    named = {('recent7', 'title'), ('recent7', 'rule'), ('new_apps', 'rule'), ('top_opened', 'title'), ('top_opened', 'rule'), ('top_battery', 'title'), ('top_battery', 'rule'),
             ('top_time_usage', 'title'), ('top_time_usage', 'rule'), ('direct', 'rule')}
    regroup = {'Usage': 'Recent', 'Rank': 'Most Used'}
    for o in before:
        n = by.get(o['id'])
        if n is None: probs.append('folder %s is gone' % o['id']); continue
        for k, v in o.items():
            if k not in n: probs.append('%s.%s is gone' % (o['id'], k)); continue
            if k == '_doc' or n[k] == v or (o['id'], k) in named: continue
            if k == 'group' and (regroup.get(v) == n[k] or (o['id'] == 'new_apps' and n[k] == 'Meta')): continue
            probs.append('%s.%s changed' % (o['id'], k))
        if o['rule']['type'] != n['rule']['type']: probs.append('%s rule type changed' % o['id'])
        for k in o['rule']:
            if k not in n['rule']: probs.append('%s.rule.%s is gone' % (o['id'], k))
    old = next(o for o in before if o['id'] == 'direct')['rule']['values']
    new = by['direct']['rule']['values']
    for v in old:
        if v not in new: probs.append('Direct forgot the store %s' % v)
    stores = [v for f in F if f['rule']['type'] == 'install_source_in' for v in f['rule']['values']]
    for v in new:
        if v not in old and v not in stores: probs.append('%s left Direct for no folder' % v)
print('; '.join(probs) or 'OK')
PY
}
run() { r="$(check "$1" "$BJ")"; if [ "$r" = OK ]; then ok "$2"; else bad "$2 -> $r"; fi; }
echo "== F1-F4: the declaration =="
run F1 "groups Dev, Stores, Recent, Meta, Most Used with their folders and titles"
run F2 "Recent 28, New Apps 28, Large 28, four Top 28; no 7 left; Top 28 Background declares its window"
run F3 "Cloud Store and Aurora match by installer; Cloud Store also lists fleet apps"
run F4 "every folder and field declared before is still declared; nothing leaves Direct for no folder"

echo "== F5: the Kotlin side =="
has() { if grep -qF -- "$2" "$1"; then ok "$3"; else bad "$3"; fi; }
hasnt() { if grep -qF -- "$2" "$1"; then bad "$3"; else ok "$3"; fi; }
has "$KT/PhoneSmartFolders.kt" '"largest" -> {' "PhoneSmartFolders selects the largest rule"
has "$KT/PhoneSmartFolders.kt" '"top_background" -> limit > 0 && windowH > 0' "a Top Background folder needs its limit and window"
has "$KT/AppSizes.kt" 'fun total(appBytes: Long, dataBytes: Long): Long = appBytes + dataBytes' "total size is app + data (the data holds the cache)"
has "$KT/AppSizes.kt" 's.totalTimeForegroundServiceUsed' "background activity is the platform's foreground-service time"
has "$KT/PhoneAppsFragment.kt" 'if (picked.apps.isEmpty() && picked.note.isBlank()) null' "a folder that says why it is empty is drawn, the others still hide"
for w in '"Most Used"' '"Meta"' '"Recent 28"' 'Top 28' 'take(28)'; do hasnt "$KT/PhoneSmartFolders.kt" "$w" "no $w literal in PhoneSmartFolders.kt"; hasnt "$KT/AppSizes.kt" "$w" "no $w literal in AppSizes.kt"; done

echo "== M: mutations =="
mut() { # <which> <python statement over F and by> <name>
  M="$(mktemp)"
  python3 -I - "$BJ" "$M" "$2" <<'PY'
import json, sys
b = json.load(open(sys.argv[1])); F = b['ui']['phone_smart_folders']; by = {f['id']: f for f in F}
exec(sys.argv[3])
json.dump(b, open(sys.argv[2], 'w'))
PY
  if [ "$(check "$1" "$M")" = OK ]; then bad "mutation stayed green: $3"; else ok "mutation red: $3"; fi
  rm -f "$M"
}
mut F1 "by['new_apps']['group'] = 'Recent'" "New Apps back under Recent"
mut F1 "by['top_opened']['group'] = 'Rank'" "the Rank label back"
mut F1 "F.remove(by['large'])" "Large removed"
mut F2 "by['top_battery']['rule']['limit'] = 7" "a Top 28 at 7"
mut F2 "by['top_background']['rule'].pop('window_h')" "Top 28 Background without its window"
mut F3 "by['cloud_store']['rule']['values'] = ['com.android.vending']" "Cloud Store matching another installer"
mut F3 "by['cloud_store'].pop('include_constellation')" "Cloud Store without the fleet apps"
mut F4 "F.remove(by['active_apps'])" "a folder dropped"
mut F4 "by['direct']['rule']['values'].append('org.example.newstore')" "an installer leaving Direct for no folder"
mut F4 "by['direct']['rule']['values'].remove('com.uptodown')" "Direct forgetting a store"
mut F4 "by['google']['rule']['values'].pop()" "an untouched folder's rule changed"
echo "passed=$PASS failed=$FAIL"; [ "$FAIL" = 0 ]
