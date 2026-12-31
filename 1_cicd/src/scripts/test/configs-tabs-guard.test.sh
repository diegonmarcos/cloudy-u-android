#!/usr/bin/env bash
# configs-tabs-guard.test — prove the Configs guard ({own tabs} | General, Agents, Cache & Data, Perms, Logcat, X-Ray App, About; #1439, #1852, #2031) passes on the real tree and FAILS,
# naming the rule, on each way an app or the shared lib can break the order. python3 and coreutils only; no build.
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
GUARD="$ROOT/1_cicd/src/scripts/cloud-android-configs-tabs-guard.py"
DATA=1_cicd/src/data/configs-pages.json
LIB=ab_cloud-libs-shared/libs/ui-nav-bars/src/commonMain/kotlin/com/diegonmarcos/superapp/fleetconfigs/FleetConfigsPages.kt
EXT=ab_cloud-libs-shared/libs/ui-nav-bars/src/commonMain/kotlin/com/diegonmarcos/superapp/fleetconfigs/FleetConfigsExtensions.kt
STRIP=ab_cloud-libs-shared/libs/ui-nav-bars/src/commonMain/kotlin/com/diegonmarcos/superapp/navbartop2/NavBarTopSecondRow.kt
for f in "$GUARD" "$ROOT/$DATA" "$ROOT/$LIB" "$ROOT/$EXT"; do
    [ -f "$f" ] || { echo "ERROR missing source: $f — this test is unrun, not passing"; exit 1; }
done
export PYTHONDONTWRITEBYTECODE=1
FAILURES=0; PROVEN=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
BASE="$WORK/base"; T="$WORK/t"

out="$(cd "$ROOT" && python3 "$GUARD" .)"; rc=$?
if [ "$rc" -eq 0 ]; then ok "the real tree passes ($(tail -1 <<<"$out"))"; else fail "the real tree is red"; printf '%s\n' "$out"; fi

mkdir -p "$BASE"
( cd "$ROOT" && for f in $(for d in a[acd]_*/; do [ -L "${d%/}" ] || [ ! -f "${d}build.json" ] || echo "${d}build.json"; done) $(find a[acd]_* \( -name "build.gradle" -o -name "build.gradle.kts" -o -name "build-extras.gradle" -o -name "settings.gradle" -o -name "settings.gradle.kts" -o -name "*.patch" \) -not -path "*/node_modules/*" -not -path "*/build/*" -not -path "*/src/*") "$DATA" "$LIB" "$EXT" "$STRIP" ac_cloud-media-center/web/assets/configs.js ac_cloud-code/src/cloud/profile.js $(grep -rlE 'FleetConfigsPageBody\(|FleetGeneralPage\(|FleetConfigsScreen\(|withTail\(|ConfigsTail|FleetConfigsActivity|FleetConfigsEntries|FleetConfigsMenu\(|FleetConfigsButtons\(' --include=*.kt --include=*.java a[acd]_* ab_cloud-libs-shared/libs/writer-ui 2>/dev/null | grep -vE '/(test|androidTest)/'); do mkdir -p "$BASE/$(dirname "$f")"; cp "$f" "$BASE/$f"; done )
python3 "$GUARD" "$BASE" >/dev/null || fail "the fixture is red before any mutation"

# mutant NAME RULE PYTHON — PYTHON edits the fixture (cwd = fixture) and must change a file; the guard must go red naming RULE.
mutant() {
    local name="$1" rule="$2" code="$3"
    rm -rf "$T"; cp -r "$BASE" "$T"
    (cd "$T" && python3 -c "$code") || { fail "$name: the mutation did not apply"; return; }
    if diff -rq "$BASE" "$T" >/dev/null; then fail "$name: the mutation changed nothing"; return; fi
    local o; o="$(python3 "$GUARD" "$T")"
    if [ $? -ne 0 ] && grep -q "FAIL  $rule" <<<"$o"; then ok "mutation proven red: $name ($rule)"; PROVEN=$((PROVEN + 1))
    else fail "$name: the guard stayed green or did not name $rule"; printf '%s\n' "$o" | tail -3; fi
}
J='import json
def load(p): return json.load(open(p))
def save(p, d): json.dump(d, open(p, "w"), indent=2)
'
# #2031 Cloud Me is named in tabs.pending until its declaration lists its page `cache` right before Perms, so a pending app cannot be the
# fixture of a T1 / T3 mutant: Cloud Contacts (own tabs Import, Channels, then General, Perms, About) is.
OWN=ac_cloud-contacts
mutant "Cloud Contacts Configs opens on General again (shared tab before its own)" T1 "$J
d = load('$OWN/build.json'); s = [x for x in d['ui']['sections'] if x['id'] == 'configs'][0]
g = [p for p in s['pages'] if p['id'] == 'general'][0]; s['pages'].remove(g); s['pages'].insert(0, g); save('$OWN/build.json', d)
"
mutant "Cloud Contacts Configs puts About before Perms" T1 "$J
d = load('$OWN/build.json'); s = [x for x in d['ui']['sections'] if x['id'] == 'configs'][0]
ids = [p['id'] for p in s['pages']]; i, j = ids.index('perms'), ids.index('about'); s['pages'][i], s['pages'][j] = s['pages'][j], s['pages'][i]; save('$OWN/build.json', d)"
mutant "Cloud Nav's own Tracker tab after About" T1 "$J
d = load('ac_cloud-nav/build.json'); s = [x for x in d['ui']['sections'] if x['id'] == 'configs'][0]
t = [p for p in s['pages'] if p['id'] == 'tracker'][0]; s['pages'].remove(t); s['pages'].append(t); save('ac_cloud-nav/build.json', d)"
mutant "Cloud Contacts Configs loses About" T1 "$J
d = load('$OWN/build.json'); s = [x for x in d['ui']['sections'] if x['id'] == 'configs'][0]
s['pages'] = [p for p in s['pages'] if p['id'] != 'about']; save('$OWN/build.json', d)"
mutant "Calc Configs mode order (About before X-Ray App)" T1 "$J
d = load('ac_cloud-calc/build.json'); m = [x for x in d['ui']['modes'] if x.get('tab') == 'configs']
i, j = d['ui']['modes'].index(m[-1]), d['ui']['modes'].index(m[-2]); d['ui']['modes'][i], d['ui']['modes'][j] = m[-2], m[-1]
save('ac_cloud-calc/build.json', d)"
mutant "Dialer General back at the front" T1 "$J
d = load('ac_cloud-dialer/build.json'); t = d['configs_pages']['top_nav']; a = [x for x in t if x['id'] == 'general'][0]
t.remove(a); t.insert(0, a); save('ac_cloud-dialer/build.json', d)"
mutant "two Configs declarations disagree" T1 "$J
d = load('$OWN/build.json'); s = [x for x in d['ui']['sections'] if x['id'] == 'configs'][0]
d['configs_pages']['top_nav'] = s['pages'][:3]; save('$OWN/build.json', d)"
mutant "the shared screen puts About before Perms" T0 "
p = '$LIB'; s = open(p).read()
a = '    Perms(\"perms\", \"Perms\", \"security\"),\n'; b = '    About(\"about\", \"About\", \"info\"),\n'
assert a in s and b in s; open(p, 'w').write(s.replace(a + b, b + a))"
mutant "the Default set loses Health" T10 "
p = '$EXT'; s = open(p).read(); n = '\"update\", \"health\", \"storage\"'
assert n in s; open(p, 'w').write(s.replace(n, '\"update\", \"storage\"', 1))"
mutant "the strip drops the App | Default switcher" T10 "
p = '$STRIP'; s = open(p).read(); n = 'cfgparent_default'
assert n in s; open(p, 'w').write(s.replace(n, 'cfgparent_gone'))"
mutant "the shared screen drops its tab strip" T0 "
p = '$LIB'; s = open(p).read(); n = 'FleetConfigsTabs(shown, dark)'
assert n in s; open(p, 'w').write(s.replace(n, 'Unit // tabs gone'))"
mutant "a conforming app stays pending (stale)" T3 "$J
d = load('$DATA'); d['tabs']['pending']['$OWN'] = 'x' * 40; save('$DATA', d)"
mutant "Cloud Me lists its page cache right before Perms yet stays pending (stale)" T3 "$J
d = load('ac_cloud-me/build.json'); s = [x for x in d['ui']['sections'] if x['id'] == 'configs'][0]
c = [p for p in s['pages'] if p['id'] == 'cache'][0]; s['pages'].remove(c); s['pages'].insert([p['id'] for p in s['pages']].index('perms'), c); save('ac_cloud-me/build.json', d)"
mutant "pending names no app" T3 "$J
d = load('$DATA'); d['tabs']['pending']['ac_cloud-nope'] = 'x' * 40; save('$DATA', d)"
mutant "pending reason too short" T3 "$J
d = load('$DATA'); d['tabs']['pending']['ac_cloud-me'] = 'later'; save('$DATA', d)"
mutant "Cloud Browser's APK shell stops drawing the shared pages" T4 "
p = 'ac_cloud-browser/app/src/main/java/com/diegonmarcos/cloudbrowser/MainActivity.kt'; s = open(p).read()
assert 'FleetConfigsPageBody(' in s; open(p, 'w').write(s.replace('FleetConfigsPageBody(', 'SomethingElse('))"
mutant "Cloud Browser's web root stops drawing the shared pages" T4 "
p = 'ac_cloud-browser/app/src/commonMain/kotlin/com/diegonmarcos/cloudbrowser/web/BrowserWebApp.kt'; s = open(p).read()
assert 'FleetConfigsPageBody(' in s; open(p, 'w').write(s.replace('FleetConfigsPageBody(', 'SomethingElse('))"
mutant "Cloud Drive Configs opens on General before its own pages" T1 "$J
d = load('ac_cloud-drive/build.json'); s = [x for x in d['ui']['sections'] if x['id'] == 'configs'][0]
s['pages'].insert(0, s['pages'].pop(5)); save('ac_cloud-drive/build.json', d)"
mutant "Cloud News falls back to one Configs page" T1 "$J
d = load('ac_cloud-news/build.json'); s = [x for x in d['ui']['sections'] if x['id'] == 'configs'][0]
s['pages'] = s['pages'][:4]; save('ac_cloud-news/build.json', d)"
mutant "an app folder without a build.json escapes" T5 "
import os; os.makedirs('ac_cloud-ghost'); open('ac_cloud-ghost/readme.md', 'w').write('x')"
mutant "Media Center draws General before Apify" T4 "
p = 'ac_cloud-media-center/web/assets/configs.js'; s = open(p).read()
a = \"    { id: 'apify', label: 'Apify'\"; assert a in s
b = \"    { id: 'general', label: 'General'\"; assert b in s
i, j = s.index(a), s.index(b); l1 = s[i:s.index('\\n', i) + 1]; l2 = s[j:s.index('\\n', j) + 1]
open(p, 'w').write(s.replace(l1 + l2, l2 + l1))"
mutant "Media Center build.json declares another order" T1 "$J
d = load('ac_cloud-media-center/build.json'); t = d['configs_pages']['top_nav']; t.reverse(); save('ac_cloud-media-center/build.json', d)"
mutant "an app_order exception drops a shared page" T6 "$J
d = load('$DATA'); d['tabs']['app_order']['ac_cloud-news'] = {'order': ['media', 'events', 'general'], 'reason': 'x' * 40}; save('$DATA', d)"
mutant "an app that no longer reaches the shared screen" T1 "$J
d = load('$DATA'); d['pending']['ac_cloud-camera'] = 'x' * 40; save('$DATA', d)"

# #1630 the fleet-default tail: Agents, Perms, Logcat, X-Ray App, About after a | (T7)
mutant "the lib reorders the tail (Logcat before Perms)" T7 "
p = '$EXT'; s = open(p).read(); a = 'listOf(\"general\", \"notifications\", \"agents\", \"cache\", \"perms\", \"logcat\"'; assert a in s
open(p, 'w').write(s.replace(a, 'listOf(\"general\", \"notifications\", \"agents\", \"cache\", \"logcat\", \"perms\"'))"
mutant "the lib moves General to the end of the tail, after About" T7 "
p = '$EXT'; s = open(p).read(); a = 'listOf(\"general\", \"notifications\", \"agents\", \"cache\", \"perms\", \"logcat\", \"xray\", \"remote\", \"about\")'; assert a in s
open(p, 'w').write(s.replace(a, 'listOf(\"notifications\", \"agents\", \"cache\", \"perms\", \"logcat\", \"xray\", \"remote\", \"about\", \"general\")'))"

# #2031 Cache & Data: every app, right before Perms, drawn by the lib with no declaration
TAIL7='listOf(\"general\", \"notifications\", \"agents\", \"cache\", \"perms\", \"logcat\", \"xray\", \"remote\", \"about\")'
mutant "the lib moves Cache & Data after Perms" T7 "
p = '$EXT'; s = open(p).read(); a = '$TAIL7'; assert a in s
open(p, 'w').write(s.replace(a, 'listOf(\"general\", \"notifications\", \"agents\", \"perms\", \"cache\", \"logcat\", \"xray\", \"remote\", \"about\")'))"
mutant "the lib moves Cache & Data before Agents" T7 "
p = '$EXT'; s = open(p).read(); a = '$TAIL7'; assert a in s
open(p, 'w').write(s.replace(a, 'listOf(\"general\", \"notifications\", \"cache\", \"agents\", \"perms\", \"logcat\", \"xray\", \"remote\", \"about\")'))"
mutant "the lib drops Cache & Data from the tail" T7 "
p = '$EXT'; s = open(p).read(); a = '$TAIL7'; assert a in s
open(p, 'w').write(s.replace(a, 'listOf(\"general\", \"notifications\", \"agents\", \"perms\", \"logcat\", \"xray\", \"remote\", \"about\")'))"
mutant "the declaration moves Cache & Data after Perms while the lib keeps it before" T7 "$J
d = load('$DATA'); i = d['tabs']['tail']['ids']; i.remove('cache'); i.insert(i.index('perms') + 1, 'cache'); save('$DATA', d)"
mutant "the tail stops building the Cache & Data tab for every app" T7 "
p = '$EXT'; s = open(p).read(); a = 'CACHE_ID -> cacheTab(extras).let { page(it.id, it.label, it.icon) }'; assert s.count(a) == 2
open(p, 'w').write(s.replace(a, 'CACHE_ID -> null'))"
mutant "the generic Cache & Data page is no longer behind the tab" T7 "
p = '$EXT'; s = open(p).read(); a = '{ dark -> platformCachePage(dark) }'; assert a in s
open(p, 'w').write(s.replace(a, '{ }'))"
mutant "Cloud Calc stops declaring its Cache & Data mode" T7 "$J
d = load('ac_cloud-calc/build.json'); d['ui']['modes'] = [m for m in d['ui']['modes'] if m.get('kind') != 'fleet_cache']; save('ac_cloud-calc/build.json', d)"
mutant "Cloud Calc orders Cache & Data after Perms" T7 "
p = 'ac_cloud-calc/app/src/commonMain/kotlin/com/diegonmarcos/cloudcalc/ui/CalcChrome.kt'; s = open(p).read()
a = '\"fleet_cache\", \"fleet_perms\"'; assert a in s
open(p, 'w').write(s.replace(a, '\"fleet_perms\", \"fleet_cache\"'))"
mutant "Media Center's Configs tabs lose Cache & Data" T7 "$J
d = load('ac_cloud-media-center/build.json'); d['configs_pages']['top_nav'] = [t for t in d['configs_pages']['top_nav'] if t['id'] != 'cache']; save('ac_cloud-media-center/build.json', d)"
mutant "Cloud Code's Configs page drops its Cache & Data button" T7 "
p = 'ac_cloud-code/src/cloud/profile.js'; s = open(p).read(); a = '[\"cache\", \"Cache & Data\"], '; assert a in s
open(p, 'w').write(s.replace(a, ''))"
mutant "Cloud Notes' vault Configs puts Cache & Data after Perms" T1 "$J
d = load('ac_cloud-notes/build.json'); p = d['vault']['configs']['pages']; ids = [x['id'] for x in p]
i, j = ids.index('cache'), ids.index('perms'); p[i], p[j] = p[j], p[i]; save('ac_cloud-notes/build.json', d)"
mutant "Cloud Notes' vault Configs loses Cache & Data" T7 "$J
d = load('ac_cloud-notes/build.json'); d['vault']['configs']['pages'] = [x for x in d['vault']['configs']['pages'] if x['id'] != 'cache']; save('ac_cloud-notes/build.json', d)"
mutant "Cloud Nav lists its own Cache page among its own tabs again (before General)" T1 "$J
d = load('ac_cloud-nav/build.json'); s = [x for x in d['ui']['sections'] if x['id'] == 'configs'][0]
c = [p for p in s['pages'] if p['id'] == 'cache'][0]; s['pages'].remove(c); s['pages'].insert(0, c); save('ac_cloud-nav/build.json', d)"

# #2031 rule 16 field parity of the tail: Cache & Data was ADDED; the six former tabs are all there, in their former order, in the
# declaration and in the lib, and Cache & Data is the tab right before Perms.
if (cd "$ROOT" && python3 - "$DATA" "$EXT" <<'PY'
import json, re, sys
former = ["general", "agents", "perms", "logcat", "xray", "about"]
decl = json.load(open(sys.argv[1]))["tabs"]["tail"]["ids"]
lib = re.findall(r'"([a-z_]+)"', re.search(r"TAIL_IDS: List<String> = listOf\(([^)]*)\)", open(sys.argv[2]).read()).group(1))
ok = decl == lib and [i for i in decl if i not in ("cache", "remote", "notifications")] == former and decl.index("cache") + 1 == decl.index("perms") and decl.index("xray") + 1 == decl.index("remote") and decl.index("general") + 1 == decl.index("notifications") and len(decl) == len(former) + 3
sys.exit(0 if ok else 1)
PY
); then ok "parity: the tail keeps its six former tabs in order, with Cache & Data right before Perms Remote Control right after X-Ray App and Notifications right after General"; else fail "parity: the tail lost or reordered a former tab, or Cache & Data is not right before Perms"; fi
mutant "the lib puts the shared tabs before the app's own tabs" T7 "
p = '$EXT'; s = open(p).read(); a = 'return own + tail'; assert a in s
open(p, 'w').write(s.replace(a, 'return tail + own'))"
mutant "the lib draws a divider even when the app has no own tab" T7 "
p = '$EXT'; s = open(p).read(); a = 'i == 0 && own.isNotEmpty()'; assert a in s
open(p, 'w').write(s.replace(a, 'i == 0'))"
mutant "the lib drops the custom X-Ray hook" T7 "
p = '$EXT'; s = open(p).read(); a = 'public fun registerXrayPage('; assert a in s
open(p, 'w').write(s.replace(a, 'public fun registerXrayPageGone('))"
mutant "an app is wired without the Agents lib and not pending" T7 "$J
d = load('ad_Capital-Stack-FinTerminal/build.json'); del d['modules']['libs:fleetconfigs-agents']; save('ad_Capital-Stack-FinTerminal/build.json', d)
g = 'ad_Capital-Stack-FinTerminal/app/build.gradle'; t = open(g).read().split('\\n'); open(g, 'w').write('\\n'.join(x for x in t if 'fleetconfigs-agents' not in x))"
mutant "a wired app stays in tail.pending (stale)" T7 "$J
d = load('$DATA'); d['tabs']['tail']['pending']['ad_Capital-Stack-FinTerminal'] = 'x' * 40; save('$DATA', d)"
mutant "tail.pending names no app" T7 "$J
d = load('$DATA'); d['tabs']['tail']['pending']['ac_cloud-nope'] = 'x' * 40; save('$DATA', d)"
mutant "tail.pending reason too short" T7 "$J
d = load('$DATA'); d['tabs']['tail']['pending']['ac_cloud-calc'] = 'later'; save('$DATA', d)"

mutant "Cloud Code's Configs page drops its General button" T7 "
p = 'ac_cloud-code/src/cloud/profile.js'; s = open(p).read(); a = '[\"general\", \"General\"], '; assert a in s
open(p, 'w').write(s.replace(a, ''))"
mutant "Cloud Notes' vault Configs puts Perms before Agents" T1 "$J
d = load('ac_cloud-notes/build.json'); p = d['vault']['configs']['pages']; ids = [x['id'] for x in p]
i, j = ids.index('agents'), ids.index('perms'); p[i], p[j] = p[j], p[i]; save('ac_cloud-notes/build.json', d)"
mutant "Cloud Notes' own page after the shared tabs" T1 "$J
d = load('ac_cloud-notes/build.json'); p = d['vault']['configs']['pages']; x = p.pop(0); p.append(x); save('ac_cloud-notes/build.json', d)"

# #1630 the WebView hosts (Tauri, no Kotlin): the web strip draws the | and the three native pages, or the guard names the app
mutant "Media Center's web strip loses the | before the tail" T7 "
p = 'ac_cloud-media-center/web/assets/configs.js'; s = open(p).read(); assert 'sep: true' in s
open(p, 'w').write(s.replace('sep: true', 'sep: false'))"
mutant "Media Center's web strip stops opening the native pages" T7 "
p = 'ac_cloud-media-center/web/assets/configs.js'; s = open(p).read(); a = 'action=com.diegonmarcos.fleetconfigs.OPEN'; assert a in s
open(p, 'w').write(s.replace(a, 'action=x'))"
# #1682 C3 Webserver is native now: its Compose Configs strip goes through withTail and links the three opt-in libs
mutant "C3 Webserver's Configs strip drops the tail" T7 "
p = 'ac_cloud-c3-webserver/src-tauri/gen/android/app/src/main/java/com/diegonmarcos/cloudwebserver/ui/Shell.kt'; s = open(p).read()
a = 'FleetConfigsExtensions.withTail(s.pages)'; assert a in s; open(p, 'w').write(s.replace(a, 's.pages'))"
mutant "C3 Webserver no longer links the Logcat tail lib" T7 "$J
d = load('ac_cloud-c3-webserver/build.json'); assert 'libs:fleetconfigs-logcat' in d['modules']; del d['modules']['libs:fleetconfigs-logcat']; save('ac_cloud-c3-webserver/build.json', d)
import re; p = 'ac_cloud-c3-webserver/src-tauri/gen/android/app/build.gradle.kts'; s = open(p).read(); n = re.sub(r'implementation[(]project[(].:libs:fleetconfigs-logcat.[)][)]', '', s); assert n != s; open(p, 'w').write(n)"


# #1630 T8 the fleet conformance: every host that draws its own strip ends it with the five, in order, after the |
mutant "Cloud Drive draws its own Configs strip without the tail" T7 "
p = 'ac_cloud-drive/app/src/main/java/com/diegonmarcos/clouddrive/configs/ConfigsScreen.kt'; s = open(p).read()
a = 'FleetConfigsExtensions.withTail('; assert a in s; open(p, 'w').write(s.replace(a, 'listOf<Any>('))"
mutant "Cloud Dialer draws its own Configs strip without the tail" T7 "
p = 'ac_cloud-dialer/app/src/main/kotlin/org/fossify/phone/configs/DialerConfigsActivity.kt'; s = open(p).read()
a = 'FleetConfigsExtensions.withTail('; assert a in s; open(p, 'w').write(s.replace(a, 'listOf<Any>('))"
mutant "Cloud Calc orders its Configs modes with Logcat before Perms" T7 "
p = 'ac_cloud-calc/app/src/commonMain/kotlin/com/diegonmarcos/cloudcalc/ui/CalcChrome.kt'; s = open(p).read()
a = '\"fleet_perms\", \"fleet_logcat\"'; assert a in s
open(p, 'w').write(s.replace(a, '\"fleet_logcat\", \"fleet_perms\"'))"
mutant "Cloud Calc stops declaring its X-Ray App mode" T7 "$J
d = load('ac_cloud-calc/build.json'); d['ui']['modes'] = [m for m in d['ui']['modes'] if m.get('kind') != 'fleet_xray']; save('ac_cloud-calc/build.json', d)"
mutant "the lib loses withTail (no | for the own hosts)" T7 "
p = '$EXT'; s = open(p).read(); a = 'public fun withTail('; assert a in s
open(p, 'w').write(s.replace(a, 'public fun withTailGone('))"
mutant "the lib stops drawing the | before the tail" T7 "
p = '$EXT'; s = open(p).read(); a = 'separatorBefore = true'; assert a in s
open(p, 'w').write(s.replace(a, 'separatorBefore = false'))"
mutant "Cloud Store (own settings host) drops the tail" T7 "
p = 'ac_cloud-store/app/src/main/java/com/diegonmarcos/cloudstore/MainActivity.kt'; s = open(p).read()
a = 'FleetConfigsExtensions.withTail('; assert a in s; open(p, 'w').write(s.replace(a, 'listOf<Any>('))"

# #1697 T9 the shared-screen reach: an app whose gear opens its own page again, with nothing else opening the strip, is red
mutant "Hardtech CAD's gear opens its About page again (no strip)" T9 "
p = 'ad_Hardtech-CAD/app/src/commonMain/kotlin/com/diegonmarcos/hardtechcad/ui/AppShell.kt'; s = open(p).read()
assert 'FleetConfigsScreen(' in s; open(p, 'w').write(s.replace('FleetConfigsScreen(', 'AboutOnly('))"
mutant "Cloud Search's Configs opens only the Profile popover again" T9 "
p = 'ac_cloud-search/app/src/commonMain/kotlin/com/diegonmarcos/cloudsearch/ui/SearchShell.kt'; s = open(p).read()
assert 'FleetConfigsScreen(' in s; open(p, 'w').write(s.replace('FleetConfigsScreen(', 'ProfileOnly('))"
mutant "Cloud Office leaves shortcut_reach (no in-app entry left)" T9 "$J
d = load('$DATA'); del d['shortcut_reach']['ac_cloud-office']; save('$DATA', d)"

# #1697 rule 16 field parity: each app rewired to the shared strip keeps its former Configs target, now General > App (onAppConfigs)
parity() { # FILE NEEDLE
    if [ -f "$ROOT/$1" ] && grep -qF -- "$2" "$ROOT/$1"; then ok "parity: $1 keeps its former Configs target"; else fail "parity: $1 lost its former Configs target ($2)"; fi
}
parity ad_CG-Omniverse/app/src/commonMain/kotlin/com/diegonmarcos/cgomniverse/ui/AppShell.kt 'onAppConfigs = { section = Decl.SECTION_ABOUT }'
parity ad_Hardtech-CAD/app/src/commonMain/kotlin/com/diegonmarcos/hardtechcad/ui/AppShell.kt 'onAppConfigs = { section = Decl.SECTION_ABOUT }'
parity ad_Hardtech-BioMed/app/src/commonMain/kotlin/com/diegonmarcos/hardtechbiomed/ui/AppShell.kt 'onAppConfigs = { section = Decl.SECTION_ABOUT }'
parity ad_Capital-Stack-FinTerminal/app/src/commonMain/kotlin/com/diegonmarcos/capitalfinterm/ui/AppShell.kt 'onAppConfigs = { section = Decl.SECTION_CONFIG }'
parity ac_cloud-search/app/src/commonMain/kotlin/com/diegonmarcos/cloudsearch/ui/SearchShell.kt 'onAppConfigs = { state.toggle(Menu.PROFILE) }'
parity ac_cloud-gallery/app/src/main/kotlin/com/diegonmarcos/mediacenter/shell/GalleryChrome.kt 'onAppConfigs = onConfigs'
# #1814 Cloud Mail's Configs is one vertical tree (the "settings" route) holding the shared pages under App: the Configs button opens it directly
parity ac_cloud-mail/app/src/main/kotlin/app/sterna/ui/MailBottomNav.kt 'onConfigs = { if (currentRoute != "settings") nav.currentBackStackEntry?.navigateOnce { nav.navigate("settings") } }'
parity ac_cloud-notes/packages/frontend/apps/android/App/app/src/main/java/app/cloudnotes/pro/NotesShell.kt 'onAppConfigs = { configsOpen = true }'

echo "configs-tabs-guard.test: $PROVEN mutation(s) proven red, $FAILURES failure(s)"
[ "$FAILURES" -eq 0 ]
