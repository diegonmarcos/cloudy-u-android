#!/bin/sh
# test-zirkusverse-pages.sh — ticket #2500: the pages draw what web/data says,
# the bottom bar order, the fleet first row, the Home grid generated from the
# declaration, Settings' parents, and token parity (the pages use only fleet
# tokens). Static: node runs web/assets/app.js's pure half. Every check is then
# turned red on a planted defect in a scratch copy.
set -eu
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
ROOT="$(cd "$APP/.." && pwd)"
command -v node >/dev/null || { echo "ERROR: node is required"; exit 1; }
command -v python3 >/dev/null || { echo "ERROR: python3 is required"; exit 1; }

check() {
  node - "$1" <<'JS'
const path = require('path'), fs = require('fs'), vm = require('vm');
const app = process.argv[2];
const read = (p) => fs.readFileSync(path.join(app, p), 'utf8');
const A = require(path.join(app, 'web/assets/app.js'));
const ctx = { window: {} }; vm.createContext(ctx);
vm.runInContext(read('web/data/zirkus.js'), ctx); vm.runInContext(read('web/assets/icons.js'), ctx);
const Z = ctx.window.ZIRKUS, I = ctx.window.ZICONS, bj = JSON.parse(read('build.json'));
let fails = 0;
const ok = (c, m) => { if (!c) { fails++; console.log('  FAIL ' + m); } };
const all = (html, re) => [...html.matchAll(re)].map((m) => m[1]);

const BAR = ['scripts', 'music-prod', 'video-prod', 'music', 'videos', 'games'];
const EMBEDS = ['scripts', 'music', 'videos', 'games'];
const bar = A.island(Z, I, 'home');
ok(all(bar, /data-id="([^"]+)"/g).join() === BAR.join(), 'bottom bar order is ' + BAR.join(' | '));
ok(all(bar, /aria-label="([^"]+)"/g).join() === 'Scripts,Music Prod,Video Prod,Music,Videos,Games', 'bottom bar labels');
const row = A.firstRow(Z, I, 'music-prod');
ok(all(row, /class="(?:home|ai|settings)"[^>]*aria-label="([^"]+)"/g).join() === 'Home,AI,Settings', 'first row is Url | Home AI Settings');
ok(row.includes('<bdi>Zirkusverse / Music Prod</bdi>'), 'the Url breadcrumb');
ok(Z.name === bj.project_label, 'the data names the app by build.json::project_label');
ok(JSON.stringify(Z.nav) === JSON.stringify(Object.fromEntries(Object.entries(bj.web_nav).filter(([k]) => k[0] !== '_'))), 'data nav is build.json::web_nav');
ok(JSON.stringify(Z.sources) === JSON.stringify(Object.values(bj.data.sources).map((s) => ({ repo: s.repo, commit: s.commit }))), 'data is stamped with the pinned sources');

const WANT = { 'music-prod': ['music-daw', 'music-mixer'], 'video-prod': ['higgsfield'], 'game-prod': ['unity', 'godot', 'gdevelop'] };
for (const [tab, ids] of Object.entries(WANT)) ok(all(A.tab(Z, I, tab), /data-row="([^"]+)"/g).join() === ids.join(), tab + ' lists ' + ids.join(', '));
const games = A.tab(Z, I, 'web-games');
const gameIds = all(games, /data-row="([^"]+)"/g);
for (const g of ['pinball', 'mario', 'pac-man', 'clumsy-bird', 'console']) ok(gameIds.includes(g), 'web games list ' + g);
ok(all(games, /data-play="([^"]+)"/g).join() === gameIds.join(), 'every web game has a play link');
for (const p of Z.projects) {
  const html = A.projectPage(Z, I, p.id);
  ok(html.includes('data-readme') && html.includes('data-repo') && html.includes(p.repo_url), p.id + ': project page has README and repo');
  ok(!!p.play_url || (p.readme.length > 100 && html.includes('<h')), p.id + ': its README is drawn');
}
const home = A.home(Z, I);
const tiles = all(home, /data-page="([^"]+)"/g);
const declared = Z.nav.sections.filter((s) => s.id !== 'home').flatMap((s) => A.children(Z, s).map((c) => c.id));
for (const id of EMBEDS) {
  const s = Z.nav.sections.find((x) => x.id === id) || {};
  ok(/^https:\/\/[^/]+\/CG-circus\/[a-z]+\/$/.test(s.url || '') && s.url.endsWith('/' + id + '/'), id + ': its declared public URL');
  ok((A.render(Z, I, {}, id).body.match(/<iframe [^>]*src="([^"]+)"/) || [])[1] === s.url, id + ' opens its site embedded');
}
// parity: every page the app had before #2522, the four new ones and the five games are reached by tapping from the start page
const seen = new Set(), todo = [Z.nav.default_section + '.html'];
while (todo.length) {
  let href = todo.pop().split('#')[0];
  if (href === 'home.html') href = 'index.html';
  if (seen.has(href)) continue;
  seen.add(href);
  const [file, q] = href.split('?p=');
  const page = file === 'index.html' ? 'home' : file.replace('.html', '');
  if (page !== 'project' && page !== 'home' && page !== 'settings' && page !== 'ai' && !Z.nav.sections.some((s) => s.id === page)) continue;
  const r = A.render(Z, I, { android: true, tauri: true }, page, q && decodeURIComponent(q), '');
  const html = A.firstRow(Z, I, r.section, r.leaf).replace(/<div class="menu"[\s\S]*$/, '') + r.strip + r.body + A.island(Z, I, r.lit);
  todo.push(...all(html, /href="([a-z-]+\.html(?:\?p=[^"#]+)?)(?:#[^"]*)?"/g));
}
const GAME_IDS = ['console', 'pinball', 'mario', 'pac-man', 'clumsy-bird'];
const WANTED = ['index.html', 'settings.html', 'ai.html', ...['music-prod', 'video-prod', 'game-prod', 'web-games', ...EMBEDS].map((p) => p + '.html'), ...GAME_IDS.map((g) => 'project.html?p=' + g)];
for (const w of WANTED) ok(seen.has(w), 'unreachable: ' + w);
ok(tiles.join() === declared.join() && tiles.length === Z.projects.length + 5 + EMBEDS.length, 'Home is one tile per declared page and subpage');
for (const s of Z.nav.sections) ok(s.id === 'home' || home.includes('data-section="' + s.id + '"'), 'Home groups section ' + s.id);
const st = A.settings(Z, I, { android: true, tauri: true }, '');
ok(all(st.strip, /data-sub="([^"]+)"/g).join() === 'profile,apps,defaults,source,ui', 'Settings parents in order');
ok(all(st.strip, /<i>([^<]+)<\/i>/g).join() === '||,|', 'Settings separators: Profile || Apps, Defaults | Source, UI');
ok(A.settings(Z, I, { android: true, tauri: true }, 'defaults').body.includes('S.fleet_configs_page=about'), 'Default Configs opens the native fleet pages');
ok(A.settings(Z, I, { android: false, tauri: false }, 'defaults').body.includes('Opens on the Android app') , 'the web build says where native pages open');
for (const s of Z.nav.sections) for (const x of [s.icon, ...(s.pages || []).map((p) => p.icon)]) ok(!!I[x], 'icon ' + x);
for (const f of ['scripts', 'music', 'videos', 'games', 'index', 'music-prod', 'video-prod', 'game-prod', 'web-games', 'settings', 'project', 'ai'])
  ok(fs.existsSync(path.join(app, 'web', f + '.html')) && read('web/' + f + '.html').includes('data-page="' + (f === 'index' ? 'home' : f) + '"'), 'web/' + f + '.html');

// token parity: no colour or font is declared by the pages, and every var() they use is a fleet token
const css = read('web/assets/app.css').replace(/\/\*[\s\S]*?\*\//g, '');
const own = css + read('web/assets/app.js').replace(/\/\*[\s\S]*?\*\//g, '') + ['index', 'settings'].map((f) => read('web/' + f + '.html')).join('');
ok(!/#[0-9a-fA-F]{3,8}\b(?![\w-])|\brgba?\(|\bhsla?\(/.test(own.replace(/&#39;|url\(#brand\)|href="#[^"]*"|'#'/g, '')), 'a colour literal outside the token files');
ok(!/font-family:(?!\s*var\()/.test(css), 'a font family that is not a token');
const defined = new Set(all(read('web/assets/tokens.css') + read('web/assets/theme.css'), /(--[a-z0-9-]+)\s*:/g));
for (const v of new Set(all(own, /var\((--[a-z0-9-]+)/g))) ok(v === '--safe-top' || defined.has(v), 'var(' + v + ') is not a fleet token');
ok(!/(https?|wss?):\/\/[a-z]/i.test(read('web/assets/app.js').replace(/\\\/\\\//g, '')), 'app.js spells a URL');
console.log('  ' + (fails ? fails + ' failure(s)' : 'pages hold'));
process.exit(fails ? 1 : 0);
JS
}

echo "[zirkusverse pages]"
check "$APP"
python3 "$APP/data/regen.py" --check-kit

W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
mutant() {   # mutant <name> <file> <python expression over s>
  rm -rf "${W:?}/t"; mkdir -p "$W/t"; cp -r "$APP/web" "$APP/build.json" "$W/t/"
  python3 - "$W/t/$2" "$3" <<'PY'
import re, sys
p, expr = sys.argv[1], sys.argv[2]
s = open(p, encoding="utf-8").read()
n = eval(expr)
assert n != s, "the mutation changed nothing"
open(p, "w", encoding="utf-8").write(n)
PY
  if check "$W/t" >/dev/null 2>&1; then echo "  FAIL mutant '$1' stayed green"; exit 1; else echo "  ok   mutant '$1' is red"; fi
}
mutant "bottom bar reordered"       web/data/zirkus.js 're.sub(r"\"music-prod\",(\s+)\"video-prod\"", r"\"video-prod\",\1\"music-prod\"", s, count=1)'
mutant "a colour typed by hand"     web/assets/app.css 's + "\n.x { color: #ff0000; }\n"'
mutant "a token that is not fleet"  web/assets/app.css 's + "\n.x { color: var(--mine); }\n"'
mutant "a play link lost"           web/data/zirkus.js 's.replace("\"play_url\"", "\"play_gone\"", 1)'
mutant "a README lost"              web/data/zirkus.js 're.sub(r"\"readme\": \"# Music - DAW[^\n]*\"", "\"readme\": \"\"", s, count=1)'
mutant "Home hand-listed"           web/assets/app.js  's.replace("var tiles = children(Z, s).map(", "var tiles = children(Z, s).slice(0, 1).map(")'
mutant "a current page dropped"     web/data/zirkus.js 's.replace("\"id\": \"game-prod\"", "\"id\": \"gone\"")'
mutant "a game dropped"             web/data/zirkus.js 're.sub(r"\"mario\",\s+(?=\"pac-man\")", "", s, count=1)'
mutant "a site not embedded"        web/assets/app.js  's.replace("esc(s.url)", "esc(Z.name)")'
mutant "a Settings parent lost"     web/data/zirkus.js 's.replace("\"id\": \"source\"", "\"id\": \"gone\"")'

D="$W/theme"; mkdir -p "$D"; cp -r "$ROOT/ad_CG-Zirkusverse" "$D/"; ln -s "$ROOT/ab_cloud-libs-shared" "$D/ab_cloud-libs-shared"
sed -i 's/--z-page-top: #0f172a/--z-page-top: #000000/' "$D/ad_CG-Zirkusverse/web/assets/theme.css"
if python3 "$D/ad_CG-Zirkusverse/data/regen.py" --check-kit >/dev/null 2>&1; then echo "  FAIL mutant 'theme drifts from the Kotlin kit' stayed green"; exit 1; else echo "  ok   mutant 'theme drifts from the Kotlin kit' is red"; fi
echo "ALL GREEN"
