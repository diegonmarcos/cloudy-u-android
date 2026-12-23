#!/bin/sh
# test-media-center-music.sh — #2263 Music's three views: Cards | Folders | Chart.
#
# Static, no build, no network: node runs web/assets/music.js's pure half against
# the committed web/data.
#   parity  Cards is renderMusic as it was: every section, folder, playlist,
#           cover and track count, and nothing of it moved into music.js
#   store   folders nest, move (never into themselves), delete without losing
#           anything, sort, pin; the chosen view persists; one file, the same
#           in Rust, in build.json's cache stores and behind the JS commands
#   chart   fixed band order and colours (3:1 on the dark surface, no status
#           colour), shares fill 100% each year, every library artist is pinned
#           or listed with a reason, tags never cover each other
# Then each property is broken in a scratch copy and must turn the check red.
set -eu
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
command -v node >/dev/null || { echo "ERROR: node is required"; exit 1; }

check() {
  node - "$1" <<'JS'
const path = require('path'), fs = require('fs');
const app = process.argv[2];
const rd = (p) => fs.readFileSync(path.join(app, p), 'utf8');
const M = require(path.join(app, 'web/assets/music.js'));
const P = require(path.join(app, 'web/assets/pages.js'));
const load = (p) => JSON.parse(rd('web/data/' + p + '.json'));
const music = load('music'), stream = load('genre-stream'), meta = load('artist-meta');
const fails = [];
const ok = (c, m) => { if (c) console.log('  ok   ' + m); else { console.log('  FAIL ' + m); fails.push(m); } };
const esc = P.esc;

/* parity */
ok(JSON.stringify(M.VIEWS.map((v) => v[1])) === '["Cards","Folders","Chart"]' && M.normalize(null).view === 'cards', 'three views, Cards first and the default');
const cards = P.RENDER.music.render(music, {});
const missing = [];
for (const s of music.sections) for (const f of s.folders) {
  if (!cards.includes(esc(s.name) + ' · ' + esc(f.name))) missing.push(f.name);
  for (const p of f.playlists) if (!cards.includes('data-playlist="' + esc(f.name + '/' + p.name) + '"') || !cards.includes(p.tracks + ' track') || (p.cover && !cards.includes(esc(p.cover)))) missing.push(p.name);
}
ok(missing.length === 0, 'Cards keeps every section, folder, playlist, cover and track count' + (missing.length ? ': ' + missing.slice(0, 5) : ''));
const pagesJs = rd('web/assets/pages.js');
ok(pagesJs.includes('cards: spec.render') && rd('web/assets/music.js').includes('env.cards(d, st)') && rd('web/music/index.html').includes('assets/music.js'), 'the Music page draws Cards with renderMusic itself');
ok(music.sections.every((s) => s.folders.every((f) => f.playlists.every((p) => p.items.every((t) => t.length === 3)))), 'each track carries title, artist and album');

/* store */
const s = M.normalize(null);
const a = M.createFolder(s, 'Road', '', 1000), b = M.createFolder(s, 'Night', a, 2000), c = M.createFolder(s, 'Zed', '', 3000);
ok(a && b && c && !M.createFolder(s, '  ', '', 4000), 'folders are created and nest; an empty name is refused');
ok(!M.moveFolder(s, a, b) && !M.moveFolder(s, a, a) && M.moveFolder(s, c, a) && M.moveFolder(s, c, ''), 'a folder moves in and out, never into itself or its child');
if (fails.length) process.exit(1);  // a folder cycle would make every later parent walk spin
const lib = M.library(music, { playlists: [{ id: 'spotify:1', area: 'music', title: 'Synced', source: 'spotify', items: [{ title: 'T', artist: 'Synced Artist', album: 'Al' }] }, { id: 'y:1', area: 'video', items: [] }] });
ok(lib.playlists['spotify:1'] && lib.artists['Synced Artist'] && !lib.playlists['y:1'], 'synced music playlists are part of the library');
const pl = Object.keys(lib.playlists)[0], artist = Object.keys(lib.artists)[0], album = Object.keys(lib.albums)[0];
M.putItem(s, 'playlist', pl, b, 10); M.putItem(s, 'artist', artist, b, 11); M.putItem(s, 'album', album, b, 12);
ok(M.folderRows(s, lib, b, '').length === 3, 'a folder holds a playlist, an artist and an album');
ok(!M.folderRows(s, lib, '', '').some((r) => r.type === 'playlist' && r.ref === pl), 'a filed playlist leaves the top level');
M.togglePin(s, 'folder', c);
ok(M.folderRows(s, lib, '', '')[0].ref === c, 'pinned comes first');
M.togglePin(s, 'folder', c); s.sort = 'alpha';
ok(M.folderRows(s, lib, '', '').filter((r) => r.type === 'folder').map((r) => r.name).join() === 'Road,Zed', 'sort A to Z');
s.sort = 'recent';
ok(M.folderRows(s, lib, '', '')[0].ref === c, 'sort by recently added');
M.renameFolder(s, b, 'Late');
s.view = 'chart';
const back = M.normalize(JSON.stringify(s));
ok(back.view === 'chart' && back.folders.length === 3 && back.items.length === 3 && back.folders.some((f) => f.name === 'Late' && f.parent === a), 'view, folders and items survive the round trip through the file');
M.deleteFolder(s, b);
ok(s.folders.length === 2 && s.items.length === 3 && s.items.every((i) => i.folder === a), 'deleting a folder moves what it held up, nothing is lost');
ok(M.renderFolders(s, lib, a, '').includes('data-m-menu') && M.renderFolders(s, lib, a, '').includes('Road'), 'folders render with their options button and breadcrumb');
ok(rd('web/assets/music.js').includes('data-m-do="deleted"'), 'deleting a folder asks first');
const rust = rd('src-tauri/src/lib.rs'), js = rd('web/assets/music.js'), bj = JSON.parse(rd('build.json'));
ok(rust.includes('join("files").join("music-library.json")') && bj.background_network.stores.some((x) => x.path === 'files/music-library.json') &&
  ['music_library_load', 'music_library_save'].every((n) => js.includes("'" + n + "'") && rust.includes('fn ' + n) && rust.split('generate_handler![')[1].includes(n)), 'the store is files/music-library.json: Rust writes it, the page calls it, Cache & Data names it');

/* chart */
const ids = stream.bands.map((x) => x.id);
ok(ids.join() === 'classical,world-africa,world-east,world-south,world-arab,reggae,latin,blues,jazz,soul,hiphop,dance,pop,rock,punk,metal,country', 'the genre bands are in their fixed order');
const lum = (h) => [1, 3, 5].map((i) => parseInt(h.substr(i, 2), 16) / 255).map((v) => (v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4))).reduce((t, v, i) => t + v * [0.2126, 0.7152, 0.0722][i], 0);
const colors = stream.bands.map((x) => x.color.toLowerCase());
ok(new Set(colors).size === colors.length && colors.every((h) => (lum(h) + 0.05) / (lum('#141923') + 0.05) >= 3), 'every band has its own colour, 3:1 on the dark surface');
ok(!colors.some((h) => ['#0aac23', '#fbb315', '#f18a59', '#dc3c3d', '#f7768e'].includes(h)), 'no status or accent colour marks a genre');
ok(stream.bands.every((x) => x.shares.length === stream.years.length && x.shares.every((v) => v >= 0)), 'every band has a share for every year');
ok([900, 1000, 1700, 1955, 2026].every((y) => { const e = M.edges(stream, y); return e[0][0] === 0 && Math.abs(e[e.length - 1][1] - 1) < 1e-9; }), 'the bands fill the width in every year');
const per = (from, to) => (M.unitOf(stream, to) - M.unitOf(stream, from)) / (to - from);
ok(per(1000, 1700) < per(1950, 2000) / 10 && Math.abs(M.yearOf(stream, M.unitOf(stream, 1955)) - 1955) < 1e-6, 'the early centuries are compressed and the axis reads back');
ok(stream.tags.every((t) => ids.includes(t.band)) && Object.values(meta.artists).every((v) => v === 0 || (v.length === 3 && (v[0] === '' || ids.includes(v[0])))), 'tags and artist data name only declared bands');
const all = M.library(music, null), p = M.places(all, meta, stream);
const names = Object.keys(all.artists);
ok(p.placed.length + p.cant.length === names.length && new Set(p.placed.concat(p.cant).map((x) => x.name)).size === names.length, 'every library artist is placed or listed (' + p.placed.length + ' + ' + p.cant.length + ' = ' + names.length + ')');
ok(p.placed.length > names.length / 2 && p.cant.every((x) => x.reason), 'most are placed; each other one says why not');
const fresh = M.places(M.library({ sections: [] }, { playlists: [{ id: 's', area: 'music', items: [{ title: 't', artist: 'Nobody Here' }] }] }), meta, stream);
ok(fresh.cant.length === 1 && /not looked up/.test(fresh.cant[0].reason), 'a newly synced artist is listed, not dropped');
for (const zoom of [1, 4]) {
  const l = M.layout(p.placed, stream, 360, zoom);
  const clusters = l.more.reduce((n, m) => n + m.artists.length, 0);
  ok(l.dots.length === p.placed.length && l.tags.length + clusters === p.placed.length, 'zoom ' + zoom + ': a dot each, ' + l.tags.length + ' named + ' + clusters + ' counted');
  const boxes = l.tags.concat(l.more.map((m) => ({ x: m.x, y: m.y, w: 34, h: 18 }))).sort((x, y) => x.y - y.y);
  let hit = 0;
  boxes.forEach((r, i) => { for (let j = i + 1; j < boxes.length && boxes[j].y < r.y + r.h; j++) { const o = boxes[j]; if (r.x < o.x + o.w - 0.5 && o.x < r.x + r.w - 0.5) hit++; } });
  ok(hit === 0, 'zoom ' + zoom + ': no label covers another (' + hit + ')');
}
const one = M.renderChart(all, meta, stream, { width: 360, zoom: 1, table: false, q: '' }).html;
ok(stream.bands.every((x) => one.includes(esc(x.label))) && /class="legend"/.test(one) && /class="cant"/.test(one) && /data-m-artist=/.test(one) && /data-m-band=/.test(one), 'the chart has the legend, the tags, the tap targets and the list beside it');
const table = M.renderChart(all, meta, stream, { width: 360, zoom: 1, table: true, q: '' }).html;
ok((table.match(/<tr><td><button/g) || []).length === names.length, 'the table view lists every artist');
ok(/touchmove/.test(js) && /data-m-zoom/.test(js) && /pointerover/.test(js), 'zoom by pinch or buttons, tooltip on hover and tap');
process.exit(fails.length ? 1 : 0);
JS
}

echo "== Music: Cards | Folders | Chart =="
check "$APP"

echo "== mutations: each planted defect must turn the check red =="
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
fails=0
mutate() {  # label, file, old, new
  rm -rf "$WORK/app"; mkdir -p "$WORK/app/src-tauri"
  cp -R "$APP/build.json" "$APP/web" "$WORK/app/"; cp -R "$APP/src-tauri/src" "$WORK/app/src-tauri/"
  node -e 'const fs=require("fs"),[f,a,b]=process.argv.slice(1),s=fs.readFileSync(f,"utf8");if(!s.includes(a))throw new Error("anchor missing: "+a);fs.writeFileSync(f,s.replace(a,b))' "$WORK/app/$2" "$3" "$4"
  if check "$WORK/app" >/dev/null 2>&1; then echo "  FAIL mutation $1: still green"; fails=$((fails + 1)); else echo "  ok   mutation $1: red"; fi
}
mutate card-lost-its-count web/assets/pages.js "plural(p.tracks, 'track') + '</div></div></div>'" "'</div></div></div>'"
mutate delete-loses-items web/assets/music.js "s.items.forEach(function (i) { if (i.folder === id) i.folder = f.parent; });" "s.items = s.items.filter(function (i) { return i.folder !== id; });"
mutate folder-into-its-child web/assets/music.js "inside(s, parent, id)))) return false;" "false))) return false;"
mutate view-not-kept web/assets/music.js "}) ? d.view : 'cards'," "}) ? 'cards' : 'cards',"
mutate unknown-artist-dropped web/assets/music.js "if (why) cant.push(" "if (why && v) cant.push("
mutate overflow-dropped web/assets/music.js "more[key].artists.push(p);" ""
mutate labels-overlap web/assets/music.js "if (r.y < 0 || !free(r)) return false;" "if (r.y < 0) return false;"
mutate dim-colour web/data/genre-stream.json '"#b07c2e"' '"#20242c"'
mutate store-path web/assets/music.js "'music_library_load'" "'load'"
[ "$fails" -eq 0 ] || { echo "$fails mutation(s) stayed green"; exit 1; }
echo "all checks green, all mutations red"
