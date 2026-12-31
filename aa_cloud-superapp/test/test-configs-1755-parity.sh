#!/usr/bin/env bash
# #1755 Field-parity tester (rule 16, REORGANISE): the Configs page and the Cloud > Apps > Configs row were rearranged
# (Launcher hub, Account into Apps, Profile, Tools -> Profiling, Agents into Configs, Logcat -> Logcat app, row order).
# Nothing may be lost: every visible page of the previous layout is still declared and visible with the same icon and
# the same action, differing ONLY by the declared moves/renames below; every item of the previous row is still on the row
# or (Watchdog, which the new owner order leaves off the row) on the Configs page with the same target.
# Static (no device, no build).  bash aa_cloud-superapp/test/test-configs-1755-parity.sh
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
python3 - "$APP/build.json" <<'PY'
import json, sys
secs = json.load(open(sys.argv[1]))['ui']['sections']
sec = next(s for s in secs if s['id'] == 'config')
by = {p['id']: p for p in sec['pages']}
BEFORE_PAGES = [   # (id, label, group, action, icon) of every visible, non-action page before #1755
    ('controls', 'Quick Actions', 'Launcher', '', 'ic_home'),
    ('panels-ui', 'UI', 'Launcher', '', 'ic_ctl_brightness'),
    ('app-folders', 'Folders', 'Launcher', '', 'ic_p_folder'),
    ('onehand', 'One-Hand', 'Launcher', '', 'ic_onehand'),
    ('notify', 'Notify', 'Launcher', '', 'ic_rss'),
    ('ng-firewall', 'NG Firewall', 'Network', '', 'ic_act_shield'),
    ('wifi', 'Wi-Fi', 'Network', '', 'ic_wifi'),
    ('bluetooth', 'Bluetooth', 'Network', '', 'ic_bluetooth'),
    ('dns', 'DNS Local Router', 'Network', '', 'ic_world'),
    ('wg', 'VPN', 'Network', 'section:wg', 'ic_wg'),
    ('firewall', 'Firewall', 'Network', '', 'ic_lock'),
    ('os-perms', 'OS Perms', 'Network', 'action:open_os_perms', 'ic_act_key'),
    ('webserver', 'Webserver', 'Network', 'action:open_webserver', 'ic_web'),
    ('proxy', 'Proxy', 'Network', 'action:open_proxy_settings', 'ic_ctl_mobile_data'),
    ('store', 'Store', 'Apps', 'extapp:cloud-store', 'ic_storefront'),
    ('c3', 'Cloudy C3', 'Connect', 'extapp:cloud-c3#page:home', 'ic_cloud_control'),
    ('kde', 'Peer Control', 'Connect', '', 'ic_hub'),
    ('c3-watchdog', 'Watchdog', 'Tools', 'extapp:cloud-c3#page:agi/agi_healing_watchdog', 'ic_watchtower'),
    ('xray', 'X-Ray Device', 'Tools', '', 'ic_monitor_heart'),
    ('logcat-fleet', 'Logcat Fleet', 'Tools', '', 'ic_p_logs'),
    ('agents-watchdog', 'Agents', 'Tools', '', 'ic_p_watchdog'),
    ('profile', 'Account', 'Configs', 'extapp:cloud-account', 'ic_person'),
    ('perms', 'Perms', 'Configs', '', 'ic_key'),
    ('logcat', 'Logcat', 'Configs', '', 'ic_subject'),
    ('xray-app', 'X-Ray App', 'Configs', '', 'ic_p_c3_health'),
    ('app-about', 'About', 'Configs', '', 'ic_info'),
]
BEFORE_ROW = [   # (label, target) of the Cloud > Apps > Configs row before #1755
    ('Quick Actions', 'page:config/controls'),
    ('UI', 'page:config/panels-ui'),
    ('NG Firewall', 'page:config/ng-firewall'),
    ('Store', 'extapp:cloud-store'),
    ('C3', 'extapp:cloud-c3#page:home'),
    ('Watchdog', 'extapp:cloud-c3#page:agi/agi_healing_watchdog'),
    ('Account', 'extapp:cloud-account'),
    ('About', 'page:config/app-about'),
]
RENAMED = {'logcat': 'Logcat app', 'profile': 'Profile'}   # #2264 the Account page reads Profile again;        # #1755 item 4 (#1943 kde relabel reverted by #1967: kde is Peer Control again)
MOVED = {'profile': 'Apps', 'agents-watchdog': 'Configs',          # #1755 items 2 and 3 (Account -> Apps, Agents -> Configs)
         'c3': 'C3', 'kde': 'Fleet', 'c3-watchdog': 'Dev', 'xray': 'Dev', 'logcat-fleet': 'Dev'}   # #2209 MOVE: the old C3 group split into C3 | Dev | Fleet (under the CLOUD / DEVICE parents)
GROUP_RENAMED = {'Tools': 'C3', 'Connect': 'C3'}                   # #1755 item 3, then #1943 (Connect -> C3, Profiling merged into it)
ACTION_NOW = {'profile': '', 'profile-app': ''}   # #2159 Cloud Account is a page of this app: the Account and Profile entries open it (profile declares tabs, profile-app redirects) instead of launching the APK
probs = []
for pid, label, group, action, icon in BEFORE_PAGES:
    p = by.get(pid)
    if p is None: probs.append('LOST page %s' % pid); continue
    # #1943: the six Configs pages left the Setup grid and are listed by the Launcher hub (hub_pages); any other page must stay visible
    if p.get('hidden') and pid not in (by.get('launcher-hub', {}).get('hub_pages') or []): probs.append('page %s went hidden' % pid)
    want_label = RENAMED.get(pid, label)
    if p['label'] != want_label: probs.append('%s label %r != %r' % (pid, p['label'], want_label))
    want_group = MOVED.get(pid, GROUP_RENAMED.get(group, group))
    if p.get('group') != want_group: probs.append('%s group %r != %r' % (pid, p.get('group'), want_group))
    if p.get('action', '') != ACTION_NOW.get(pid, action): probs.append('%s action %r != %r' % (pid, p.get('action', ''), ACTION_NOW.get(pid, action)))
    if p.get('icon', '') != icon: probs.append('%s icon %r != %r' % (pid, p.get('icon', ''), icon))
# the Launcher hub lists every Launcher icon (derived from the group, no second list)
hub = by.get('launcher-hub', {})
if hub.get('hub_sections') != ['Launcher', 'Configs'] or hub.get('group') != 'Launcher': probs.append('launcher-hub is not the Launcher hub: %r' % hub)
launcher = [p['id'] for p in sec['pages'] if p.get('group') == 'Launcher' and not p.get('hidden') and not p.get('separator') and p['id'] != 'launcher-hub']
# #1943 adds the Configs link tile after Notify
if launcher != ['controls', 'panels-ui', 'app-folders', 'onehand', 'notify', 'launcher-configs']: probs.append('Launcher group icons = %r' % launcher)
# #2159 Profile is the twin of the Account page of this app (Cloud Account is a SuperApp page now, no APK launch)
if by.get('profile-app', {}).get('redirect') != 'config/profile': probs.append('profile-app does not redirect to config/profile')
# the Cloud > Apps > Configs row
row = next(g for s in secs for g in s.get('tile_groups', []) if g.get('title') == 'Setup Device')['tiles']   # #2209 MOVE: the Setup group is Setup Device
c3row = next(g for s in secs for g in s.get('tile_groups', []) if g.get('title') == 'Setup C3')['tiles']
labels = [t['label'] for t in row]
want = ['Store', 'Profile', '|', 'Launcher', 'NG Firewall', 'Dev', '|', 'Peer Control', 'Buds', 'Watch', 'Ring']   # #2209 owner order (C3 moved to Setup C3, Profile is an alias of Account, About stays a Configs page); #1929 MOVED: Quick Actions and UI merged into Launcher (page:config/launcher-hub); BEFORE_ROW proves both pages stay reachable
if labels != want: probs.append('row = %r' % labels)
tg = {t['label']: t.get('target', '') for t in row}
tg['Account'] = tg.get('Profile', '')   # #2264 the same tile, renamed
tg.update({'C3': t.get('target', '') for t in c3row if t.get('id') == 'c3'})   # #2209 the C3 tile is the first tile of Setup C3 (label Cloud C3)
if not any(t.get('id') == 'configs-account' and 'configs-profile' in (t.get('aliases') or []) for t in row): probs.append('Profile is not an alias of the Account tile')
page_actions = {p['label']: p.get('action') or 'page:config/' + p['id'] for p in sec['pages'] if not p.get('hidden') and not p.get('separator')}
ROW_NOW = {'Account': 'page:config/profile', 'C3': 'extapp:cloud-c3#page:home'}   # #2159 (extapp:cloud-account -> the Account page of this app)
for label, target in BEFORE_ROW:
    target = ROW_NOW.get(label, target)
    if tg.get(label) == target: continue
    if label in page_actions and page_actions[label] == target: continue      # still visible on the Configs page (Watchdog)
    probs.append('row item %s (%s) lost' % (label, target))
print('; '.join(probs) or 'OK')
sys.exit(1 if probs else 0)
PY
rc=$?
[ $rc -eq 0 ] && echo "  PASS: #1755 field parity: no Configs page and no Cloud Apps Configs row item lost" || echo "  FAIL: #1755 field parity"
exit $rc
