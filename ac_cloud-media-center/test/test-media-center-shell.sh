#!/bin/sh
# test-media-center-shell.sh — the fleet frame of the web pages (#2484): the nav shape, the generated files, the
# Settings pages against the Kotlin page texts, the view choices and the Source matrix.
#
# Static, no build, no network: python3 data/kit.py --check re-derives nav.js, theme.css and icons.js from build.json
# and the fleet Kotlin kit; node runs the pure halves of shell.js and settings.js. Each check is then turned red on a
# planted defect in a scratch copy, so a check that cannot fail does not count.
set -eu
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
command -v node >/dev/null || { echo "ERROR: node is required"; exit 1; }
command -v python3 >/dev/null || { echo "ERROR: python3 is required"; exit 1; }

check() {  # $1 = the app dir; the Kotlin kit is read beside it
  python3 "$1/data/kit.py" --check || return 1
  node - "$1" <<'JS'
const fs = require('fs'), path = require('path');
const app = process.argv[2], web = path.join(app, 'web');
const Shell = require(path.join(web, 'assets/shell.js')), S = require(path.join(web, 'assets/settings.js'));
const NAV = Shell.NAV, ICONS = require(path.join(web, 'assets/icons.js'));
const bj = JSON.parse(fs.readFileSync(path.join(app, 'build.json'), 'utf8'));
const fails = [];
const ok = (c, m) => { if (c) console.log('  ok   ' + m); else { console.log('  FAIL ' + m); fails.push(m); } };
const read = (f) => fs.readFileSync(path.join(web, f), 'utf8');

/* nav shape */
const ids = NAV.sections.map((s) => s.id);
ok(NAV.bottom_nav.length >= 2 && NAV.bottom_nav.length <= 8 && new Set(NAV.bottom_nav).size === NAV.bottom_nav.length && NAV.bottom_nav.every((i) => ids.includes(i)), 'nav shape: the bottom bar is 2..8 declared sections (' + NAV.bottom_nav.join(', ') + ')');
ok(!NAV.bottom_nav.includes('home') && !NAV.bottom_nav.includes('settings'), 'nav shape: Home and Settings are in the first row only');
ok(JSON.stringify(NAV.bottom_nav) === JSON.stringify(bj.data.pages), 'nav shape: the bottom bar is build.json::data.pages, in order');
ok(NAV.settings.map((s) => (s.before ? s.before + ' ' : '') + s.label).join(', ') === 'Profile, || Apps Configs, Default Configs, | Source, UI', 'nav shape: the Settings parents and their separators');
const all = ['general'].concat(NAV.apps.map((p) => p.id), ...NAV.defaults.map((g) => g.pages.map((p) => p.id)));
ok(bj.configs_pages.top_nav.every((t) => all.includes(t.id)), 'nav shape: every declared Configs page is under Apps or Default Configs');
ok(new Set(all.slice(1)).size === all.length - 1, 'nav shape: a page id names one page');
const icons = NAV.sections.concat(NAV.settings, NAV.apps, ...NAV.defaults.map((g) => g.pages)).map((p) => p.icon);
ok(icons.every((i) => ICONS[i]), 'every declared icon has its glyph');

/* the pages wear the frame */
for (const d of ['.'].concat(fs.readdirSync(web).filter((d) => !/^(assets|data|configs|profile)$/.test(d) && fs.statSync(path.join(web, d)).isDirectory()))) {
  const h = read(path.join(d, 'index.html'));
  ok(/class="row1"/.test(h) && /class="tabs"/.test(h) && /assets\/theme\.css/.test(h) && /assets\/shell\.js/.test(h), d + ': first row, bottom bar, fleet theme');
}
const bar = Shell.bar('../', 'books');
ok((bar.match(/data-id=/g) || []).length === NAV.bottom_nav.length && /data-id="books" aria-current="page"/.test(bar), 'the bottom bar marks the page');
ok(!/#[0-9a-fA-F]{3,8}\b(?<!#000)(?<!#fff)/.test(read('assets/app.css').replace(/\/\*[\s\S]*?\*\//g, '')), 'app.css declares no colour of its own');
const theme = read('assets/theme.css');
ok(/:root\[data-theme="light"\]/.test(theme) && /prefers-color-scheme: light/.test(theme), 'theme.css holds Dark, Light and follow-system');

/* every media page's saved choices load, including a page with no Configs tab (Docs) */
const C = require(path.join(web, 'assets/configs.js'));
ok(NAV.bottom_nav.every((i) => { try { C.loadTab(i); return true; } catch (e) { return false; } }), 'every bottom page loads its saved choices');

/* Home: the generated grid */
const home = Shell.homeGrid('');
const tiles = home.match(/data-tile="[^"]+"/g).map((t) => t.slice(11, -1));
const want = NAV.bottom_nav.concat(NAV.settings.map((p) => p.id), NAV.apps.map((p) => 'apps/' + p.id), ...NAV.defaults.map((g) => g.pages.map((p) => 'defaults/' + p.id)));
ok(JSON.stringify(tiles) === JSON.stringify(want), 'Home: one tile per page and subpage, from the declaration (' + tiles.length + ')');
ok(NAV.bottom_nav.every((i) => home.includes(NAV.sections.find((s) => s.id === i).sub)), 'Home: every media tile keeps its description');
ok(want.filter((t) => t.includes('/')).every((t) => { const r = S.route('#' + t); return r.parent + '/' + r.sub === t; }), 'every subpage tile routes to its page');
ok(S.route('#movies').parent === 'apps' && S.route('#perms').parent === 'defaults' && S.route('').parent === 'profile', 'old Configs addresses land on the parent that holds them');

/* the view choices (FleetPrefs.kt) */
const place = (p) => Shell.resolvePlacement(p).value.id + '/' + Shell.resolvePlacement(p).origin;
ok(place({}) === 'bottom/Fleet default' && place({ view_mode: 'tablet' }) === 'left/View mode' && place({ view_mode: 'desktop', nav_placement: 'top' }) === 'top/This app', 'placement: its own choice, else the view mode, else the fleet default');
const ui = S.uiPage({});
ok([].concat(NAV.choices.views, NAV.choices.placements, NAV.choices.themes).every((c) => ui.includes('data-value="' + c.id + '"') && ui.includes('>' + c.label + '<')), 'UI: every view mode, placement and theme can be picked');
ok(S.inherited({ theme: 'light' }).includes('data-inherit="theme"') && !S.inherited({}).includes('data-inherit='), 'inherited values: a value kept here can fall back');

/* Source: every platform x every build */
const rel = { assets: ['cloud-media-center.apk', 'cloud-media-center.apk.source', 'cloud-media-center-x86_64.apk', 'Cloud-Media-Center.wasm.zip', 'other-app.apk'].map((name) => ({ name, updated_at: '2026-12-30T00:00:00Z', browser_download_url: 'https://x/' + name })) };
const pub = S.published(rel);
ok(Object.keys(pub).sort().join() === 'bin-apk_arm,bin-apk_x86,html-js', 'Source: only this app\'s assets; its static web zip is Html-Js');
const opts = S.options();
ok(opts.map((o) => o.label).join(', ') === 'Bin-Apk X86, Bin-Apk Arm, Html-Wasm, Html-Js, Bin-Deb X86, Bin-Deb Arm', 'Source: every build kind and architecture');
const usable = (h) => opts.filter((o) => !S.unavailableReason(h, o, pub[o.key])).map((o) => o.key).join();
const phone = S.hostOf({ tauri: true }, 'Linux aarch64', 'Linux; Android 14'), x86 = S.hostOf({ tauri: true }, 'Linux x86_64', 'Android'), browser = S.hostOf({ tauri: false }, 'Linux x86_64', 'X11');
ok(phone.label === 'Android Arm' && x86.label === 'Android X86' && browser.label === 'Browser Wasm', 'Source: the platform is detected');
ok(usable(phone) === 'bin-apk_arm' && usable(x86) === 'bin-apk_x86' && usable(browser) === 'html-js', 'Source: only what runs here can be selected (' + [usable(phone), usable(x86), usable(browser)].join(' | ') + ')');
ok(opts.every((o) => !S.incompatibleReason(phone, o) || /; (this is Android Arm|this device is Arm)\.$/.test(S.unavailableReason(phone, o, pub[o.key]))), 'Source: an incompatible build says why');
const page = S.sourcePage({ host: phone, published: pub, read: 'versions', error: '' });
ok((page.match(/data-state="running"/g) || []).length === 1 && page.includes('embedded web shell') && page.includes('Not published.') && page.includes('2026-12-30'), 'Source: published, date and reasons are shown');
ok(!/\b[0-9a-f]{40}\b|\d{4}-\d\d-\d\d/.test(read('assets/settings.js') + read('assets/nav.js')), 'Source: no release list is baked into the page');

/* parity with the Kotlin page texts (1_cicd/src/data/settings-parity-2484.json) */
const base = JSON.parse(fs.readFileSync(path.join(app, '../1_cicd/src/data/settings-parity-2484.json'), 'utf8')).files;
const src = ['settings.js', 'shell.js', 'configs.js', 'nav.js'].map((f) => read('assets/' + f)).join('\n').replace(/\\'/g, "'");
const PAGES = ['FleetDefaultPages.kt', 'FleetConfigsExtensions.kt'];
// General and About are the Kotlin pages themselves, opened from the web page; these texts of the pages above have no web source
const NOT_HERE = {
  'Check now': 'no mesh backend is declared, so there is nothing to check', 'Checking…': 'as Check now', 'not checked': 'as Check now',
  'reached, ': 'as Check now', 'unreachable: ': 'as Check now',
  "Not available: this build does not link libs:fleetconfigs-xray, which writes the app's data as a file.": 'untrue here: the APK links it',
};
let n = 0; const missing = [];
for (const [file, texts] of Object.entries(base)) {
  if (!file.includes('/ui-nav-bars/src/commonMain/') || !PAGES.includes(path.basename(file))) continue;
  for (const t of texts) {
    if (!/[A-Z ]/.test(t) || /^[a-z0-9_:]+(\$\w+)?$/.test(t)) continue;  // ids and test tags
    n++;
    if (!NOT_HERE[t] && !src.includes(t.trim())) missing.push(t);
  }
}
ok(n >= 40 && !missing.length, 'parity: the Default pages carry the Kotlin texts (' + n + ' texts, missing: ' + JSON.stringify(missing) + ')');
const env = { android: true };
ok(['general', 'about', 'privacy', 'update', 'health', 'storage', 'backup', 'export', 'agents'].filter((i) => !['general', 'about'].includes(i))
  .every((i) => S.defaultPage(i, { env }).includes('S.fleet_configs_page=' + i + ';')), 'every Default page opens its full Kotlin page on the phone');
process.exit(fails.length ? 1 : 0);
JS
}

echo "== the fleet frame =="
check "$APP" || exit 1
[ "${1:-}" = "check" ] && exit 0

echo "== mutations: each planted defect must turn the check red =="
ROOT="$(dirname "$APP")"
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
mkdir -p "$WORK/r/1_cicd/src/data"
cp "$ROOT/1_cicd/src/data/settings-parity-2484.json" "$WORK/r/1_cicd/src/data/"
ln -s "$ROOT/ab_cloud-libs-shared" "$WORK/r/ab_cloud-libs-shared"
M="$WORK/r/$(basename "$APP")"
fails=0
mutate() {  # $1 = label, $2 = file, $3 = old text, $4 = new text
  rm -rf "$M"; mkdir -p "$M"; cp -R "$APP/build.json" "$APP/data" "$APP/web" "$M/"
  python3 - "$M/$2" "$3" "$4" <<'PY'
import sys
p, old, new = sys.argv[1:4]
s = open(p, encoding="utf-8").read()
assert old in s, "mutation anchor missing: " + old
open(p, "w", encoding="utf-8").write(s.replace(old, new, 1))
PY
  if check "$M" >/dev/null 2>&1; then echo "  FAIL mutation $1: still green"; fails=$((fails + 1)); else echo "  ok   mutation $1: red"; fi
}
mutate nav-hand-edited web/assets/nav.js '"Gallery"' '"Pictures"'
mutate colour-hand-copied web/assets/app.css '--bg: var(--f-page-top)' '--bg: #0b0e14'
mutate home-tile-dropped web/assets/shell.js 'NAV.apps.map(tile' 'NAV.apps.slice(1).map(tile'
mutate incompatible-selectable web/assets/settings.js "if (host.arch !== o.arch)" "if (false)"
mutate reason-missing web/assets/settings.js "'; this is ' + host.label + '.'" "''"
mutate kotlin-text-lost web/assets/settings.js "Where data is sent" "Destinations"
mutate full-page-unreachable web/assets/settings.js "card('Data export', note('The web page writes no file; the full page on the phone writes this app\\'s data to one.') + fleetRow(ctx.env, id))" "card('Data export', '')"
mutate placement-ignores-view web/assets/shell.js "view.value.id === 'phone' ? 'bottom' : 'left'" "'bottom'"
[ "$fails" -eq 0 ] || { echo "$fails mutation(s) stayed green"; exit 1; }
echo "PASS: test-media-center-shell"
