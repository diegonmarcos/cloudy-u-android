/* cloud-media-center — Music's three views (#2263): Cards | Folders | Chart.
 *
 * Cards is pages.js::renderMusic, unchanged. Folders are the user's own nestable
 * folders of playlists, artists and albums. Chart is a genre-over-time stream
 * chart drawn from data/genre-stream.json, with every library artist pinned
 * through data/artist-meta.json. Two halves like pages.js: everything up to
 * BOOT is pure (test/test-media-center-music.sh runs it under node).
 *
 * The chosen view and the folders are ONE json: files/music-library.json of the
 * app (Rust: music_library_load/save), the fleet setup contract's `file` store
 * media_music_library, so backup and a new phone carry it; localStorage keeps a
 * copy for a plain browser.
 */
(function (root) {
  'use strict';

  var VIEWS = [['cards', 'Cards'], ['folders', 'Folders'], ['chart', 'Chart']];
  var TYPES = { playlist: 'Playlist', artist: 'Artist', album: 'Album' };
  var SORTS = [['recent', 'Recently added'], ['alpha', 'A to Z'], ['type', 'Type']];
  var KEY = 'cmc_music_library';

  function esc(s) { return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]; }); }
  function has(q, text) { var hay = String(text).toLowerCase(); return String(q || '').toLowerCase().split(/\s+/).every(function (w) { return hay.indexOf(w) >= 0; }); }
  function plural(n, w) { return n + ' ' + w + (n === 1 ? '' : 's'); }

  /* ── the store ─────────────────────────────────────────────────────── */
  function normalize(raw) {
    var d = raw;
    if (typeof d === 'string') { try { d = JSON.parse(d); } catch (e) { d = null; } }
    d = d && typeof d === 'object' ? d : {};
    var folders = (Array.isArray(d.folders) ? d.folders : []).filter(function (f) { return f && f.id && f.name; }).map(function (f) {
      return { id: String(f.id), name: String(f.name), parent: String(f.parent || ''), pinned: !!f.pinned, added: f.added || 0 };
    });
    var by = {};
    folders.forEach(function (f) { by[f.id] = f; });
    folders.forEach(function (f) {  // a missing parent or a cycle puts the folder back at the top
      var seen = {}, p = f;
      while (p.parent) {
        if (!by[p.parent] || seen[p.parent]) { p.parent = ''; break; }
        seen[p.parent] = true; p = by[p.parent];
      }
    });
    var items = (Array.isArray(d.items) ? d.items : []).filter(function (i) { return i && TYPES[i.type] && i.ref; }).map(function (i) {
      return { type: i.type, ref: String(i.ref), folder: by[i.folder] ? i.folder : '', pinned: !!i.pinned, added: i.added || 0 };
    });
    return {
      version: 1, view: VIEWS.some(function (v) { return v[0] === d.view; }) ? d.view : 'cards',
      sort: SORTS.some(function (s) { return s[0] === d.sort; }) ? d.sort : 'recent', folders: folders, items: items
    };
  }
  function folderById(s, id) { return s.folders.filter(function (f) { return f.id === id; })[0]; }
  function itemOf(s, type, ref) { return s.items.filter(function (i) { return i.type === type && i.ref === ref; })[0]; }
  function inside(s, id, ancestor) { for (var f = folderById(s, id), n = s.folders.length; f && n >= 0; f = folderById(s, f.parent), n--) if (f.id === ancestor) return true; return false; }
  function createFolder(s, name, parent, now) {
    name = String(name || '').trim();
    if (!name) return false;
    var n = now || Date.now(), id = 'f' + n.toString(36);
    while (folderById(s, id)) id += 'x';
    s.folders.push({ id: id, name: name, parent: folderById(s, parent) ? parent : '', pinned: false, added: n });
    return id;
  }
  function renameFolder(s, id, name) { var f = folderById(s, id); name = String(name || '').trim(); if (!f || !name) return false; f.name = name; return true; }
  function moveFolder(s, id, parent) {
    var f = folderById(s, id);
    if (!f || (parent && (!folderById(s, parent) || inside(s, parent, id)))) return false;
    f.parent = parent || ''; return true;
  }
  /* Deleting a folder never deletes what it holds: subfolders and items move up to its parent. */
  function deleteFolder(s, id) {
    var f = folderById(s, id);
    if (!f) return false;
    s.folders = s.folders.filter(function (x) { return x !== f; });
    s.folders.forEach(function (x) { if (x.parent === id) x.parent = f.parent; });
    s.items.forEach(function (i) { if (i.folder === id) i.folder = f.parent; });
    return true;
  }
  function putItem(s, type, ref, folder, now) {
    var i = itemOf(s, type, ref);
    if (!i) { i = { type: type, ref: ref, folder: '', pinned: false, added: now || Date.now() }; s.items.push(i); }
    i.folder = folderById(s, folder) ? folder : '';
    return i;
  }
  function removeItem(s, type, ref) { s.items = s.items.filter(function (i) { return !(i.type === type && i.ref === ref); }); }
  function togglePin(s, type, ref) {
    if (type === 'folder') { var f = folderById(s, ref); if (f) f.pinned = !f.pinned; return; }
    var i = itemOf(s, type, ref) || putItem(s, type, ref, '');
    i.pinned = !i.pinned;
  }

  /* ── the library the folders and the chart read ────────────────────── */
  function albumKey(artist, album) { return artist + '\u001f' + album; }
  function library(data, synced) {
    var out = { playlists: {}, artists: {}, albums: {} };
    function track(t) {
      if (!t[1]) return;
      (out.artists[t[1]] = out.artists[t[1]] || []).push(t);
      if (t[2]) (out.albums[albumKey(t[1], t[2])] = out.albums[albumKey(t[1], t[2])] || []).push(t);
    }
    function playlist(ref, name, sub, items) {
      var seen = out.playlists[ref];
      out.playlists[ref] = { name: name, sub: sub, items: seen ? seen.items.concat(items) : items };
      items.forEach(track);
    }
    ((data && data.sections) || []).forEach(function (s) {
      s.folders.forEach(function (f) { f.playlists.forEach(function (p) { playlist(f.name + '/' + p.name, p.name, f.name, p.items); }); });
    });
    ((synced && synced.playlists) || []).forEach(function (p) {
      if (p.area === 'music') playlist(p.id, p.title, p.source, p.items.map(function (t) { return [t.title, t.artist, t.album || '']; }));
    });
    return out;
  }
  function describe(lib, type, ref) {
    if (type === 'playlist') { var p = lib.playlists[ref]; return { name: p ? p.name : ref, sub: p ? plural(p.items.length, 'track') + ' · ' + p.sub : 'no longer in the library' }; }
    var bag = type === 'artist' ? lib.artists : lib.albums, parts = ref.split('\u001f');
    return { name: type === 'album' ? parts[1] : ref, sub: (type === 'album' ? parts[0] + ' · ' : '') + plural((bag[ref] || []).length, 'track') };
  }

  /* ── folders ───────────────────────────────────────────────────────── */
  function folderRows(s, lib, folder, q) {
    var rows = [];
    s.folders.forEach(function (f) {
      if (q ? has(q, f.name) : f.parent === folder) {
        var n = s.folders.filter(function (x) { return x.parent === f.id; }).length + s.items.filter(function (i) { return i.folder === f.id; }).length;
        rows.push({ type: 'folder', ref: f.id, name: f.name, sub: plural(n, 'item'), pinned: f.pinned, added: f.added });
      }
    });
    function push(type, ref, pinned, added) {
      var d = describe(lib, type, ref);
      if (!q || has(q, d.name + ' ' + d.sub)) rows.push({ type: type, ref: ref, name: d.name, sub: d.sub, pinned: pinned, added: added });
    }
    s.items.forEach(function (i) { if (q || i.folder === folder) push(i.type, i.ref, i.pinned, i.added); });
    // like Spotify's library: a playlist nobody filed is listed at the top
    if (!folder || q) Object.keys(lib.playlists).forEach(function (ref) { if (!itemOf(s, 'playlist', ref)) push('playlist', ref, false, 0); });
    var order = { folder: 0, playlist: 1, artist: 2, album: 3 };
    return rows.sort(function (a, b) {
      return (b.pinned - a.pinned) || ((a.type !== 'folder') - (b.type !== 'folder')) ||
        (s.sort === 'alpha' ? 0 : s.sort === 'type' ? order[a.type] - order[b.type] : b.added - a.added) || a.name.localeCompare(b.name);
    });
  }
  var ICON = { folder: '📁', playlist: '♫', artist: '👤', album: '◍' };
  var OPEN = { folder: 'data-m-folder', playlist: 'data-playlist', artist: 'data-m-artist', album: 'data-m-album' };
  function renderFolders(s, lib, folder, q) {
    if (!folderById(s, folder)) folder = '';
    var crumbs = [];
    for (var f = folderById(s, folder); f; f = folderById(s, f.parent)) crumbs.unshift('<button class="crumb" data-m-folder="' + esc(f.id) + '">' + esc(f.name) + '</button>');
    var rows = folderRows(s, lib, folder, q);
    return '<div class="fbar"><button class="crumb" data-m-folder="">Your library</button>' + crumbs.join('') + '</div>' +
      '<div class="fbar"><button class="btn btn--accent" data-m-new>＋ Folder</button><button class="btn" data-m-add>＋ Add</button>' +
      '<select class="fsort" data-m-sort aria-label="Sort">' + SORTS.map(function (o) { return '<option value="' + o[0] + '"' + (o[0] === s.sort ? ' selected' : '') + '>' + o[1] + '</option>'; }).join('') + '</select></div>' +
      (rows.length ? '<div class="list">' + rows.map(function (r) {
        return '<div class="lrow"><button class="lrow__main" ' + OPEN[r.type] + '="' + esc(r.ref) + '"><span class="lrow__icon">' + ICON[r.type] + '</span><span class="row__main"><div class="row__title">' +
          (r.pinned ? '📌 ' : '') + esc(r.name) + '</div><div class="row__sub">' + esc((r.type === 'folder' ? 'Folder' : TYPES[r.type]) + ' · ' + r.sub) + '</div></span></button>' +
          '<button class="lrow__more" data-m-menu="' + r.type + '" data-ref="' + esc(r.ref) + '" aria-label="Options">⋯</button></div>';
      }).join('') + '</div>' : '<p class="empty">' + (q ? 'Nothing matches.' : 'This folder is empty. Add playlists, artists or albums.') + '</p>');
  }
  function renderTracks(d, title, sub, tracks, extra) {
    return '<button class="btn" data-m-back>‹ Back</button>' + (extra || '') + '<h2 class="section-title">' + esc(title) + ' · ' + esc(sub) + '</h2><div class="list">' +
      tracks.map(function (t, i) {
        return '<a class="row" data-ext href="' + esc(d.search + encodeURIComponent((t[1] + ' ' + t[0]).trim())) + '"><span class="row__num">' + (i + 1) + '</span><span class="row__main"><div class="row__title">' +
          esc(t[0]) + '</div><div class="row__sub">' + esc(t[1]) + (t[2] ? ' · ' + esc(t[2]) : '') + '</div></span><span class="row__go">↗</span></a>';
      }).join('') + '</div>';
  }

  /* ── chart ─────────────────────────────────────────────────────────── */
  function lerp(pairs, x, from, to) {
    if (x <= pairs[0][from]) return pairs[0][to];
    for (var i = 1; i < pairs.length; i++) if (x <= pairs[i][from]) {
      var a = pairs[i - 1], b = pairs[i];
      return a[to] + (b[to] - a[to]) * (x - a[from]) / (b[from] - a[from]);
    }
    return pairs[pairs.length - 1][to];
  }
  function unitOf(stream, year) { return lerp(stream.axis, year, 0, 1); }
  function yearOf(stream, unit) { return lerp(stream.axis, unit, 1, 0); }
  /* the bands' [left, right] edges at a year, as fractions of the width, in the declared order */
  function edges(stream, year) {
    var vals = stream.bands.map(function (b) { return lerp(stream.years.map(function (y, i) { return [y, b.shares[i]]; }), year, 0, 1); });
    var total = vals.reduce(function (a, b) { return a + b; }, 0), x = 0;
    return vals.map(function (v) { var from = x; x += v / total; return [from, x]; });
  }
  function reasonOf(v) { return v === undefined ? 'not looked up yet' : v === 0 ? 'not found in Wikidata or MusicBrainz' : !v[0] ? 'genre unknown' : !v[1] ? 'year unknown' : ''; }
  /* every library artist is in exactly one of placed / cant */
  function places(lib, meta, stream) {
    var placed = [], cant = [], bands = {}, m = (meta && meta.artists) || {};
    stream.bands.forEach(function (b, i) { bands[b.id] = i; });
    Object.keys(lib.artists).forEach(function (name) {
      var v = m[name], n = lib.artists[name].length, why = reasonOf(v) || (bands[v[0]] === undefined ? 'genre unknown' : '');
      if (why) cant.push({ name: name, n: n, reason: why });
      else placed.push({ name: name, n: n, band: bands[v[0]], year: v[1], kind: v[2] });
    });
    var by = function (a, b) { return b.n - a.n || a.name.localeCompare(b.name); };
    return { placed: placed.sort(by), cant: cant.sort(by) };
  }
  var GUTTER = 38, TOP = 34, TAG_H = 20;
  function frac(s) { var h = 0; for (var i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) >>> 0; return (h % 997) / 997; }
  /* Dots for every artist; a label tag for as many as fit (most played first). The rest are counted in "+N" tags that sit in a
     lane kept free every LANE px, one per COL px column, so no tag ever covers another. */
  function layout(placed, stream, width, zoom) {
    var w = width - GUTTER, height = TOP + unitOf(stream, stream.years[stream.years.length - 1]) * zoom + TAG_H, cell = {}, tags = [], dots = [], more = {}, LANE = 80, COL = 44;
    function cells(r, visit) {
      for (var y = Math.floor(r.y / TAG_H); y <= Math.floor((r.y + r.h) / TAG_H); y++)
        for (var x = Math.floor(r.x / 80); x <= Math.floor((r.x + r.w) / 80); x++) if (visit(x + ':' + y)) return true;
      return false;
    }
    function free(r) { return !cells(r, function (k) { return (cell[k] || []).some(function (o) { return r.x < o.x + o.w && o.x < r.x + r.w && r.y < o.y + o.h && o.y < r.y + r.h; }); }); }
    function take(r) { cells(r, function (k) { (cell[k] = cell[k] || []).push(r); }); }
    for (var ly = LANE - TAG_H; ly < height + LANE; ly += LANE) take({ x: GUTTER, y: ly, w: w, h: TAG_H });
    var cache = {};
    function at(year) { return cache[year] || (cache[year] = edges(stream, year)); }
    placed.forEach(function (p) {
      var e = at(p.year)[p.band], x = GUTTER + (e[0] + (e[1] - e[0]) * frac(p.name)) * w, y = TOP + unitOf(stream, p.year) * zoom;
      dots.push({ x: x, y: y, a: p });
      var tw = Math.min(150, p.name.length * 6.2 + 14), found = null;
      [0, -1, 1, -2, 2].some(function (step) {
        return [x - tw / 2, x + 5, x - tw - 5].some(function (tx) {
          var r = { x: Math.max(GUTTER, Math.min(width - tw, tx)), y: y - TAG_H / 2 + step * TAG_H, w: tw, h: TAG_H - 2 };
          if (r.y < 0 || !free(r)) return false;
          found = r; return true;
        });
      });
      if (found) { take(found); found.a = p; tags.push(found); return; }
      var col = Math.min(Math.floor(w / COL) - 1, Math.floor((x - GUTTER) / COL)), row = Math.floor(y / LANE), key = col + ':' + row;
      if (!more[key]) more[key] = { x: GUTTER + col * (w / Math.floor(w / COL)), y: row * LANE + LANE - TAG_H, band: p.band, artists: [] };
      more[key].artists.push(p);
    });
    return { width: width, height: height, dots: dots, tags: tags, more: Object.keys(more).map(function (k) { return more[k]; }) };
  }
  function streamSvg(stream, width, height, zoom) {
    var w = width - GUTTER, last = stream.years[stream.years.length - 1], end = unitOf(stream, last) * zoom, ys = [], u;
    for (u = 0; u < end; u += 8) ys.push(u);
    ys.push(end);
    var rows = ys.map(function (py) { return { y: TOP + py, e: edges(stream, yearOf(stream, py / zoom)) }; });
    var f = function (n) { return Math.round(n * 10) / 10; };
    var paths = stream.bands.map(function (b, i) {
      var d = 'M' + rows.map(function (r) { return f(GUTTER + r.e[i][0] * w) + ' ' + f(r.y); }).join('L') + 'L' +
        rows.slice().reverse().map(function (r) { return f(GUTTER + r.e[i][1] * w) + ' ' + f(r.y); }).join('L') + 'Z';
      return '<path class="band" data-m-band="' + i + '" d="' + d + '" fill="' + b.color + '"/>';
    }).join('');
    // a direct label where each band is widest
    var labels = stream.bands.map(function (b, i) {
      var best = rows.reduce(function (a, r) { return r.e[i][1] - r.e[i][0] > a.e[i][1] - a.e[i][0] ? r : a; }, rows[0]);
      var room = (best.e[i][1] - best.e[i][0]) * w, name = b.label.replace('World · ', '');
      return room < name.length * 6.5 + 4 ? '' : '<text class="bandlabel" x="' + f(GUTTER + (best.e[i][0] + best.e[i][1]) / 2 * w) + '" y="' + f(Math.min(height - 4, Math.max(TOP + 14, best.y))) + '">' + esc(name) + '</text>';
    }).join('');
    var ticks = [1000, 1200, 1400, 1600, 1700, 1800, 1850, 1900];
    for (var y = 1920; y < last; y += 10) ticks.push(y);
    ticks.push(last);
    var axis = ticks.map(function (t) {
      var py = f(TOP + unitOf(stream, t) * zoom);
      return '<line class="grid-line" x1="' + GUTTER + '" x2="' + width + '" y1="' + py + '" y2="' + py + '"/><text class="tick" x="0" y="' + (py + 4) + '">' + t + '</text>';
    }).join('');
    return '<svg width="' + width + '" height="' + Math.round(height) + '" role="img" aria-label="Share of each genre by year">' +
      '<rect class="before" x="' + GUTTER + '" y="0" width="' + w + '" height="' + (TOP - 2) + '"/><text class="bandlabel" x="' + (GUTTER + w / 2) + '" y="22">Before 1000</text>' +
      paths + axis + labels + '</svg>';
  }
  function cantHtml(cant) {
    var by = {};
    cant.forEach(function (c) { (by[c.reason] = by[c.reason] || []).push(c); });
    return '<aside class="cant"><h2 class="section-title">Can\'t place · ' + plural(cant.length, 'artist') + '</h2>' + Object.keys(by).sort().map(function (why) {
      return '<details data-m-why="' + esc(why) + '"><summary>' + esc(why) + ' · ' + by[why].length + '</summary><div class="cant__list">' + by[why].map(function (c) {
        return '<button class="pill" data-m-artist="' + esc(c.name) + '">' + esc(c.name) + '</button>';
      }).join('') + '</div></details>';
    }).join('') + '</aside>';
  }
  function renderTable(stream, p) {
    var rows = p.placed.slice().sort(function (a, b) { return a.year - b.year || a.name.localeCompare(b.name); }).map(function (a) {
      return [a.name, stream.bands[a.band].label, a.year + ' (' + a.kind + ')', a.n];
    }).concat(p.cant.map(function (c) { return [c.name, '', 'can\'t place: ' + c.reason, c.n]; }));
    return '<div class="scrollx"><table class="vtable"><thead><tr><th>Artist</th><th>Genre</th><th>Year</th><th>Tracks</th></tr></thead><tbody>' + rows.map(function (r) {
      return '<tr><td><button class="link" data-m-artist="' + esc(r[0]) + '">' + esc(r[0]) + '</button></td><td>' + esc(r[1]) + '</td><td>' + esc(r[2]) + '</td><td>' + r[3] + '</td></tr>';
    }).join('') + '</tbody></table></div><details><summary>Genre share by year (%)</summary><div class="scrollx"><table class="vtable"><thead><tr><th>Genre</th>' +
      stream.years.map(function (y) { return '<th>' + y + '</th>'; }).join('') + '</tr></thead><tbody>' + stream.bands.map(function (b, i) {
        return '<tr><td>' + esc(b.label) + '</td>' + stream.years.map(function (y) { var e = edges(stream, y)[i]; return '<td>' + Math.round((e[1] - e[0]) * 100) + '</td>'; }).join('') + '</tr>';
      }).join('') + '</tbody></table></div></details>';
  }
  function bandsOf(stream, artists) {
    return artists.map(function (a) { return stream.bands[a.band].label; }).filter(function (l, i, all) { return all.indexOf(l) === i; }).join(', ');
  }
  /* o: {width, zoom, table, q} -> {html, layout} */
  function renderChart(lib, meta, stream, o) {
    var p = places(lib, meta, stream), q = o.q;
    if (q) {
      var keep = function (a) { return has(q, a.name); };
      p = { placed: p.placed.filter(keep), cant: p.cant.filter(keep) };
    }
    var bar = '<div class="fbar"><button class="btn" data-m-zoom="0.66" aria-label="Zoom out">−</button><button class="btn" data-m-zoom="1.5" aria-label="Zoom in">＋</button>' +
      '<button class="btn" data-m-table aria-pressed="' + !!o.table + '">' + (o.table ? 'Chart' : 'Table') + '</button><span class="muted">' + p.placed.length + ' placed · ' + p.cant.length + ' can\'t place</span></div>';
    var legend = '<div class="legend">' + stream.bands.map(function (b) { return '<span><i style="background:' + b.color + '"></i>' + esc(b.label) + '</span>'; }).join('') + '</div>';
    if (o.table) return { html: bar + renderTable(stream, p), layout: null };
    var l = layout(p.placed, stream, o.width, o.zoom);
    var dot = l.dots.map(function (d) { return '<circle class="dot" cx="' + Math.round(d.x) + '" cy="' + Math.round(d.y) + '" r="2.2" data-m-dot="' + esc(d.a.name) + '"/>'; }).join('');
    var tags = l.tags.map(function (t) {
      return '<button class="tag" style="left:' + Math.round(t.x) + 'px;top:' + Math.round(t.y) + 'px;width:' + Math.round(t.w) + 'px" data-m-artist="' + esc(t.a.name) + '" title="' +
        esc(t.a.name + ' · ' + stream.bands[t.a.band].label + ' · ' + t.a.year) + '"><i style="background:' + stream.bands[t.a.band].color + '"></i>' + esc(t.a.name) + '</button>';
    }).join('');
    var more = l.more.map(function (m, i) {
      return '<button class="tag tag--more" style="left:' + Math.round(m.x) + 'px;top:' + m.y + 'px" data-m-more="' + i + '" title="' + esc(bandsOf(stream, m.artists)) + '"><i style="background:' + stream.bands[m.band].color + '"></i>+' + m.artists.length + '</button>';
    }).join('');
    return {
      html: bar + legend + '<div class="chartwrap"><div class="stream" style="height:' + Math.round(l.height) + 'px">' + streamSvg(stream, o.width, l.height, o.zoom).replace('</svg>', dot + '</svg>') +
        tags + more + '<div class="tip" role="status" hidden></div></div>' + cantHtml(p.cant) + '</div>',
      layout: l
    };
  }
  function seg(view) {
    return VIEWS.map(function (v) { return '<button type="button" data-m-view="' + v[0] + '" aria-pressed="' + (v[0] === view) + '">' + v[1] + '</button>'; }).join('');
  }

  /* ── BOOT: the browser half ────────────────────────────────────────── */
  /* env: {doc, main, chips, search, sheet, st, draw(), cards(data, st)} */
  function mount(env) {
    var doc = env.doc, main = env.main, st = env.st, sheet = env.sheet, store = null, folder = '', open = null, data = null, meta = null, stream = null, failed = '';
    var zoom = 1, table = false, chart = null, keepY = 0, touched = false;
    var tauri = root.__TAURI__ && root.__TAURI__.core;
    var ls = function () { try { return root.localStorage || null; } catch (e) { return null; } };
    store = normalize(ls() && ls().getItem(KEY));
    function save() {
      touched = true;
      var text = JSON.stringify(store);
      try { if (ls()) ls().setItem(KEY, text); } catch (e) { /* the file below is the copy that migrates */ }
      if (tauri) tauri.invoke('music_library_save', { text: text }).catch(function (e) { root.console.error('music library not saved: ' + e); });
    }
    var bar = doc.createElement('div');
    bar.className = 'seg'; bar.setAttribute('role', 'group'); bar.setAttribute('aria-label', 'View'); bar.innerHTML = seg(store.view);
    env.chips.parentNode.insertBefore(bar, env.chips);
    // the file wins: it is what a restore or a new phone wrote
    if (tauri) tauri.invoke('music_library_load').then(function (text) {
      if (text && !touched) { store = normalize(text); bar.innerHTML = seg(store.view); if (data) env.draw(); }
      else if (!text && ls() && ls().getItem(KEY)) save();
    }).catch(function (e) { root.console.error('music library not read: ' + e); });

    function lib() { return library(data, root.MediaSync ? root.MediaSync.loadLibrary() : null); }
    function loadChart() {
      var get = function (p) { return root.fetch('../data/' + p + '.json').then(function (r) { return r.json(); }); };
      Promise.all([get('genre-stream'), get('artist-meta')]).then(function (r) { stream = r[0]; meta = r[1]; env.draw(); }).catch(function (e) { failed = String(e); env.draw(); });
    }
    function drawChart() {
      chart = renderChart(lib(), meta, stream, { width: Math.max(280, (main.clientWidth || 392) - 32), zoom: zoom, table: table, q: st.q });
      main.innerHTML = chart.html;
    }
    function draw(d) {
      data = d;
      var view = store.view;
      env.chips.hidden = view !== 'cards' || !!open || !env.chips.children.length;
      if (open) {
        var l = lib(), bag = open.type === 'artist' ? l.artists : l.albums, info = describe(l, open.type, open.ref);
        var v = open.type === 'artist' && meta && meta.artists[open.ref];
        var band = v && stream && stream.bands.filter(function (b) { return b.id === v[0]; })[0];
        var head = '<a class="btn btn--accent" data-ext href="' + esc(d.search + encodeURIComponent(open.type === 'artist' ? open.ref : open.ref.replace('\u001f', ' '))) + '">Open on TIDAL ↗</a>' +
          '<button class="btn" data-m-menu="' + open.type + '" data-ref="' + esc(open.ref) + '">⋯ Folders</button>' +
          (band || (v && v[1]) ? '<p class="muted">' + esc([band && band.label, v[1] ? v[1] + ' (' + v[2] + ')' : ''].filter(Boolean).join(' · ')) + '</p>' : '');
        main.innerHTML = renderTracks(d, info.name, info.sub, bag[open.ref] || [], head);
      } else if (st.playlist) {
        var p = lib().playlists[st.playlist];
        main.innerHTML = p && st.playlist.indexOf('/') < 0 ? renderTracks(d, p.name, plural(p.items.length, 'track'), p.items) : env.cards(d, st);
      } else if (view === 'folders') main.innerHTML = renderFolders(store, lib(), folder, st.q);
      else if (view === 'chart') {
        if (stream) drawChart();
        else { main.innerHTML = '<p class="empty">' + (failed ? 'Could not load the chart: ' + esc(failed) : 'Loading…') + '</p>'; if (!failed) loadChart(); }
      } else main.innerHTML = env.cards(d, st);
    }

    function panel(html) { sheet.querySelector('.sheet__panel').innerHTML = '<div class="sheet__grab"></div>' + html; sheet.hidden = false; }
    function close() { sheet.hidden = true; }
    function btn(attrs, label) { return '<button class="opt" ' + attrs + '>' + label + '</button>'; }
    function form(title, value, action) {
      panel('<h3>' + esc(title) + '</h3><input class="search" data-m-name value="' + esc(value) + '" placeholder="Folder name" aria-label="Folder name">' +
        '<button class="btn btn--accent" data-m-do="' + action + '">Save</button><button class="btn" data-m-do="cancel">Cancel</button>');
    }
    var target = null;  // {type, ref} the open sheet acts on
    function menu(type, ref) {
      target = { type: type, ref: ref };
      var f = type === 'folder' && folderById(store, ref), i = !f && itemOf(store, type, ref);
      panel('<h3>' + esc(f ? f.name : describe(lib(), type, ref).name) + '</h3>' + btn('data-m-do="pin"', (f ? f.pinned : i && i.pinned) ? 'Unpin' : '📌 Pin') +
        btn('data-m-do="move"', 'Move to…') + (f ? btn('data-m-do="rename"', 'Rename') + btn('data-m-do="delete"', 'Delete folder') : i ? btn('data-m-do="remove"', 'Remove from folders') : ''));
    }
    function moveList() {
      var opts = store.folders.filter(function (f) { return target.type !== 'folder' || !inside(store, f.id, target.ref); }).map(function (f) {
        var path = [];
        for (var x = f; x; x = folderById(store, x.parent)) path.unshift(x.name);
        return { id: f.id, path: path.join(' / ') };
      }).sort(function (a, b) { return a.path.localeCompare(b.path); });
      panel('<h3>Move to</h3>' + btn('data-m-to=""', 'Your library (top)') + opts.map(function (o) { return btn('data-m-to="' + esc(o.id) + '"', '📁 ' + esc(o.path)); }).join(''));
    }
    function addList(q) {
      var l = lib(), out = [];
      [['playlist', l.playlists], ['artist', l.artists], ['album', l.albums]].forEach(function (g) {
        var n = 0;
        Object.keys(g[1]).some(function (ref) {
          var d = describe(l, g[0], ref), at = itemOf(store, g[0], ref);
          if ((!at || at.folder !== folder) && has(q, d.name + ' ' + d.sub)) { n++; out.push(btn('data-m-put="' + g[0] + '" data-ref="' + esc(ref) + '"', ICON[g[0]] + ' ' + esc(d.name) + ' <small class="muted">' + esc(d.sub) + '</small>')); }
          return n >= 30;
        });
      });
      return out.join('') || '<p class="empty">Nothing matches.</p>';
    }

    bar.addEventListener('click', function (e) {
      var b = e.target.closest('[data-m-view]'); if (!b) return;
      store.view = b.getAttribute('data-m-view'); save(); bar.innerHTML = seg(store.view);
      open = null; st.playlist = ''; env.draw();
    });
    function onClick(e) {
      var el = function (a) { return e.target.closest('[' + a + ']'); }, x;
      if ((x = el('data-m-menu'))) { menu(x.getAttribute('data-m-menu'), x.getAttribute('data-ref')); return; }
      if ((x = el('data-m-artist'))) { keepY = root.scrollY || 0; open = { type: 'artist', ref: x.getAttribute('data-m-artist') }; close(); env.draw(); return; }
      if ((x = el('data-m-album'))) { open = { type: 'album', ref: x.getAttribute('data-m-album') }; env.draw(); return; }
      if (el('data-m-back')) { open = null; st.playlist = ''; env.draw(); root.scrollTo(0, keepY); return; }
      if ((x = el('data-m-folder'))) { folder = x.getAttribute('data-m-folder'); env.search.value = ''; st.q = ''; env.draw(); return; }
      if (el('data-m-new')) { target = null; form('New folder', '', 'create'); return; }
      if (el('data-m-add')) { panel('<h3>Add to ' + esc(folder ? folderById(store, folder).name : 'Your library') + '</h3><input class="search" type="search" data-m-find placeholder="Search playlists, artists, albums" aria-label="Search"><div data-m-found>' + addList('') + '</div>'); return; }
      if ((x = el('data-m-zoom'))) { zoomTo(zoom * Number(x.getAttribute('data-m-zoom'))); return; }
      if (el('data-m-table')) { table = !table; drawChart(); return; }
      if ((x = el('data-m-more'))) {
        var m = chart.layout.more[Number(x.getAttribute('data-m-more'))];
        panel('<h3>' + plural(m.artists.length, 'artist') + '</h3><p class="muted">' + esc(bandsOf(stream, m.artists)) + '</p>' + m.artists.map(function (a) {
          return btn('data-m-artist="' + esc(a.name) + '"', esc(a.name) + ' <small class="muted">' + esc(stream.bands[a.band].label) + ' · ' + a.year + '</small>');
        }).join(''));
        return;
      }
      if (el('data-m-dot') || el('data-m-band')) { tip(e); return; }
      var t = main.querySelector('.tip'); if (t) t.hidden = true;
    }
    /* tap or hover: who / which genre / which year */
    function tip(e) {
      var box = main.querySelector('.stream'), t = box && box.querySelector('.tip');
      var dotEl = e.target.closest('[data-m-dot]'), bandEl = e.target.closest('[data-m-band]');
      if (!t || (!dotEl && !bandEl)) return;
      var r = box.getBoundingClientRect(), x = e.clientX - r.left, y = e.clientY - r.top, year = Math.round(yearOf(stream, Math.max(0, y - TOP) / zoom));
      if (dotEl) {
        var name = dotEl.getAttribute('data-m-dot'), v = meta.artists[name], b = stream.bands.filter(function (band) { return band.id === v[0]; })[0];
        t.innerHTML = '<b>' + esc(name) + '</b><br>' + esc(b.label) + ' · ' + v[1] + ' <button class="link" data-m-artist="' + esc(name) + '">Open ›</button>';
      } else {
        var i = Number(bandEl.getAttribute('data-m-band')), ed = edges(stream, year)[i];
        t.innerHTML = '<b>' + esc(stream.bands[i].label) + '</b><br>' + year + ' · ' + Math.round((ed[1] - ed[0]) * 100) + '% share';
      }
      t.style.left = Math.max(0, Math.min(box.clientWidth - 180, x - 60)) + 'px'; t.style.top = (y + 12) + 'px'; t.hidden = false;
    }
    function zoomTo(z) {
      var before = zoom, y = root.scrollY || 0;
      zoom = Math.max(1, Math.min(8, z));
      drawChart(); root.scrollTo(0, y * zoom / before);
    }
    main.addEventListener('click', onClick);
    main.addEventListener('pointerover', function (e) { if (e.pointerType === 'mouse') tip(e); });
    main.addEventListener('change', function (e) { if (e.target.hasAttribute('data-m-sort')) { store.sort = e.target.value; save(); env.draw(); } });
    var pinch = null;
    function spread(e) { return Math.abs(e.touches[0].clientY - e.touches[1].clientY) + Math.abs(e.touches[0].clientX - e.touches[1].clientX) || 1; }
    main.addEventListener('touchstart', function (e) { pinch = e.touches.length === 2 && e.target.closest('.stream') ? { from: spread(e), to: spread(e) } : null; }, { passive: true });
    main.addEventListener('touchmove', function (e) { if (pinch && e.touches.length === 2) { e.preventDefault(); pinch.to = spread(e); } }, { passive: false });
    main.addEventListener('touchend', function () { if (pinch) { var k = pinch.to / pinch.from; pinch = null; zoomTo(zoom * k); } });

    sheet.addEventListener('input', function (e) { if (e.target.hasAttribute('data-m-find')) sheet.querySelector('[data-m-found]').innerHTML = addList(e.target.value.trim()); });
    sheet.addEventListener('click', function (e) {
      var x = e.target.closest('[data-m-put]');
      if (x) { putItem(store, x.getAttribute('data-m-put'), x.getAttribute('data-ref'), folder); save(); close(); env.draw(); return; }
      if ((x = e.target.closest('[data-m-artist]'))) { onClick(e); return; }
      if ((x = e.target.closest('[data-m-to]'))) {
        var to = x.getAttribute('data-m-to');
        if (target.type === 'folder') moveFolder(store, target.ref, to); else putItem(store, target.type, target.ref, to);
        save(); close(); env.draw(); return;
      }
      if (!(x = e.target.closest('[data-m-do]'))) return;
      var what = x.getAttribute('data-m-do'), name = sheet.querySelector('[data-m-name]');
      if (what === 'move') { moveList(); return; }
      if (what === 'rename') { form('Rename folder', folderById(store, target.ref).name, 'renamed'); return; }
      if (what === 'delete') {
        panel('<h3>Delete “' + esc(folderById(store, target.ref).name) + '”?</h3><p class="muted">Its playlists, artists, albums and folders move up one level; nothing leaves your library.</p>' +
          '<button class="btn btn--accent" data-m-do="deleted">Delete folder</button><button class="btn" data-m-do="cancel">Cancel</button>');
        return;
      }
      if (what === 'create' && !createFolder(store, name.value, folder)) return;
      if (what === 'renamed' && !renameFolder(store, target.ref, name.value)) return;
      if (what === 'pin') togglePin(store, target.type, target.ref);
      if (what === 'remove') removeItem(store, target.type, target.ref);
      if (what === 'deleted') { if (folder === target.ref) folder = ''; deleteFolder(store, target.ref); }
      if (what !== 'cancel') save();
      close(); env.draw();
    });
    main.addEventListener('click', function (e) { if (e.target.closest('[data-playlist]')) keepY = root.scrollY || 0; });

    return { draw: draw };
  }

  var api = { VIEWS: VIEWS, KEY: KEY, seg: seg, normalize: normalize, createFolder: createFolder, renameFolder: renameFolder, moveFolder: moveFolder, deleteFolder: deleteFolder,
    putItem: putItem, removeItem: removeItem, togglePin: togglePin, library: library, folderRows: folderRows, renderFolders: renderFolders, renderTracks: renderTracks,
    edges: edges, unitOf: unitOf, yearOf: yearOf, places: places, layout: layout, renderChart: renderChart, mount: mount };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else root.CmcMusic = api;
})(typeof window !== 'undefined' ? window : this);
