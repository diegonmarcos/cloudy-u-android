/* cloud-media-center — the header Settings button, the Configs page and the Profile page.
 *
 * Two halves, like pages.js. The pure half (TABS, loadTab/normalizeTab,
 * renderConfigs, renderProfile, menuHtml) takes values in and gives HTML out,
 * so test/test-media-center-configs.sh drives it under node. The browser half
 * wires the round ⚙ button at the top right of every page's header, its
 * dropdown (Profile, Configs) and the forms, saving every change at once.
 *
 * Everything is stored in this app's webview storage only, never committed.
 * Movies uses the schema shared with My Movies (sources-core.js::MOVIE_CONFIG,
 * copied by data/regen.py), under the player's existing keys.
 */
(function (root) {
  'use strict';
  var L = root.LegalSources || (typeof require === 'function' ? require('./sources-core.js') : null);
  var S = root.MediaSync || (typeof require === 'function' ? require('./media-sync.js') : null);
  var MOVIE_KEY = 'cmc_sources_v1', USER_KEY = 'cmc_user_sources_v1';
  var ACCOUNT_INTENT = 'intent:#Intent;action=com.diegonmarcos.cloudaccount.OPEN;package=com.diegonmarcos.cloudaccount;end';
  // #2031 Cache & Data sits right before Perms: the shared native page of libs:ui-nav-bars (storage figures, folders, export), opened like Agents.
  // #1630 the fleet tail after the `|`: Agents, Perms, Logcat, X-Ray App, About. Agents, Logcat and X-Ray App are the shared native pages of
  // libs:ui-nav-bars (FleetConfigsActivity, whose own strip carries the same tail): a tap here fires an intent: URI addressed to this app's own
  // package (no Kotlin in this app), the tab id travels as the fleet_configs_page extra. Perms and About stay this page's own HTML pages.
  var NATIVE_PACKAGE = 'com.diegonmarcos.cloudmediacenter';
  function nativeIntent(id) {
    return 'intent:#Intent;action=com.diegonmarcos.fleetconfigs.OPEN;package=' + NATIVE_PACKAGE + ';S.fleet_configs_page=' + id + ';B.fleet_configs_dark=true;end';
  }
  var SIZE = { type: 'select', key: 'size', label: 'Card size', options: [['small', 'Small'], ['normal', 'Normal'], ['large', 'Large']], def: 'normal' };
  var START = { type: 'text', key: 'start', label: 'Open on filter (chip name, empty = All)', def: '' };

  // THE order of this app's Configs (#1469, allowed for this app only by 1_cicd/src/data/configs-pages.json::tabs.app_order):
  // the media areas first, then (#1765, moved here from the bottom bar) Library, then Apify, then General, then (#1630) `|` and the fleet tail Agents, Perms, Logcat, X-Ray App, About. `area` = a source tab (Apify | Direct subsections,
  // rows from data/media-sources.json); `special` = drawn by renderSpecial. Movies draws from the shared MOVIE_CONFIG instead.
  var TABS = [
    { id: 'music', label: 'Music', icon: '♪', area: 'music', fields: [
      { type: 'text', key: 'search', label: 'Track search URL (TIDAL; the track is appended)', def: '' }, START, SIZE] },
    { id: 'videos', label: 'Video', icon: '▶', area: 'video', fields: [
      { type: 'bool', key: 'durations', label: 'Show video durations', def: true }, START, SIZE] },
    { id: 'gallery', label: 'Images / Boards', icon: '▦', area: 'images', fields: [
      { type: 'text', key: 'profile_url', label: 'Pinterest profile URL (empty = the synced one)', def: '' }, SIZE] },
    { id: 'books', label: 'Books', icon: '❏', fields: [
      { type: 'bool', key: 'covers', label: 'Load covers from Open Library', def: true }, SIZE] },
    { id: 'feed', label: 'Feed', icon: '≡', fields: [
      { type: 'bool', key: 'expand', label: 'Open articles expanded', def: false }, START] },
    { id: 'movies', label: 'Movies', icon: '◉', movies: true },
    { id: 'library', label: 'Library', icon: '☰', special: true },
    { id: 'apify', label: 'Apify', icon: '⚡', special: true },
    { id: 'general', label: 'General', icon: '⚙', special: true, sep: true },
    { id: 'notifications', label: 'Notifications', icon: '🔔', special: true, native: true },
    { id: 'agents', label: 'Agents', icon: '✦', special: true, native: true },
    { id: 'cache', label: 'Cache & Data', icon: '▣', special: true, native: true },
    { id: 'perms', label: 'Perms', icon: '🛡', special: true },
    { id: 'logcat', label: 'Logcat', icon: '▤', special: true, native: true },
    { id: 'xray', label: 'X-Ray App', icon: '◎', special: true, native: true },
    { id: 'remote', label: 'Remote Control', icon: '⌁', special: true, native: true },
    { id: 'about', label: 'About', icon: 'ⓘ', special: true }
  ];

  function esc(s) { return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]; }); }
  function tabSpec(id) { return TABS.filter(function (t) { return t.id === id; })[0]; }
  function store() { try { return root.localStorage || null; } catch (e) { return null; } }
  function getItem(k) { var s = store(); try { return s ? s.getItem(k) : null; } catch (e) { return null; } }
  function setItem(k, v) { var s = store(); try { if (s) s.setItem(k, v); return !!s; } catch (e) { return false; } }
  function lang() { return (root.navigator && root.navigator.language) || 'en-US'; }

  function normalizeTab(id, raw) {
    var spec = tabSpec(id), out = {};
    if (!spec || spec.movies || spec.special) return out;
    raw = raw && typeof raw === 'object' ? raw : {};
    spec.fields.forEach(function (f) {
      var v = raw[f.key];
      if (f.type === 'bool') out[f.key] = typeof v === 'boolean' ? v : f.def;
      else if (f.type === 'select') out[f.key] = f.options.some(function (o) { return o[0] === v; }) ? v : f.def;
      else out[f.key] = typeof v === 'string' ? v.trim() : f.def;
    });
    if (out.search && !/^https?:\/\//i.test(out.search)) out.search = '';
    if (out.profile_url && !/^https?:\/\//i.test(out.profile_url)) out.profile_url = '';
    return out;
  }
  function loadTab(id) {
    if (id === 'movies') return L.normalizeMovieConfig(getItem(MOVIE_KEY) || '{}', lang());
    if (tabSpec(id).special) return {};
    var raw = {}; try { raw = JSON.parse(getItem('cmc_cfg_' + id) || '{}'); } catch (e) { raw = {}; }
    return normalizeTab(id, raw);
  }
  function saveTab(id, cfg) {
    if (tabSpec(id).special) return false;
    if (id === 'movies') return setItem(MOVIE_KEY, JSON.stringify(L.normalizeMovieConfig(cfg, lang())));
    return setItem('cmc_cfg_' + id, JSON.stringify(normalizeTab(id, cfg)));
  }
  function loadUsers() { return L.parseUserSources(getItem(USER_KEY) || '[]'); }
  function saveUsers(list) { return setItem(USER_KEY, JSON.stringify(list)); }

  /* ── pure renderers ──────────────────────────────────────────────────── */
  function menuHtml(prefix) {
    return '<button class="cfgbtn" type="button" aria-haspopup="menu" aria-expanded="false" aria-label="Settings" data-cfgbtn>⚙</button>' +
      '<div class="cfgmenu" role="menu" hidden>' +
      '<a role="menuitem" href="' + prefix + 'profile/index.html" data-menu="profile">👤 Profile</a>' +
      '<a role="menuitem" href="' + prefix + 'configs/index.html" data-menu="configs">⚙ Configs</a></div>';
  }
  function field(f, v, tab) {
    var a = ' data-tab="' + tab + '" data-key="' + esc(f.key) + '" data-type="' + f.type + '"';
    if (f.type === 'bool') return '<label class="cfg__row"><input type="checkbox"' + a + (v ? ' checked' : '') + '><span>' + esc(f.label) + '</span></label>';
    if (f.type === 'select') {
      var opts = f.options === 'buffer' ? L.streamBufferModes().map(function (b) { return [b.id, b.label]; }) : f.options;
      return '<label>' + esc(f.label) + '<select' + a + '>' + opts.map(function (o) { return '<option value="' + esc(o[0]) + '"' + (o[0] === v ? ' selected' : '') + '>' + esc(o[1]) + '</option>'; }).join('') + '</select></label>';
    }
    var type = f.type === 'secret' ? 'password' : f.type === 'number' ? 'number' : 'text';
    return '<label>' + esc(f.label) + '<input' + a + ' type="' + type + '" value="' + esc(v) + '"' + (f.placeholder ? ' placeholder="' + esc(f.placeholder) + '"' : '') +
      (f.min != null ? ' min="' + f.min + '"' : '') + (f.max != null ? ' max="' + f.max + '"' : '') + (f.step ? ' step="' + f.step + '"' : '') +
      (f.type === 'region' ? ' maxlength="2"' : '') + ' autocomplete="off"></label>';
  }
  function sourceToggles(decl, cfg, torrent) {
    return (decl ? decl.sources : []).filter(function (s) { return (s.kind === 'torrent') === torrent; }).map(function (s) {
      return '<label class="cfg__row"><input type="checkbox" data-src-on="' + esc(s.id) + '"' + (L.isSourceEnabled(cfg, s.id) ? ' checked' : '') + '><span>' + esc(s.name) + '</span></label>';
    }).join('');
  }
  function userRows(users) {
    return users.map(function (u) {
      return '<div class="cfg__urow" data-user="' + esc(u.id) + '"><input type="checkbox" data-uon="' + esc(u.id) + '"' + (u.enabled ? ' checked' : '') + ' aria-label="Enabled">' +
        '<input data-uname="' + esc(u.id) + '" value="' + esc(u.name) + '" aria-label="Name"><input data-uurl="' + esc(u.id) + '" value="' + esc(u.url) + '" aria-label="URL">' +
        '<small>' + esc(u.type) + '</small><button type="button" class="cfg__icon" data-udel="' + esc(u.id) + '" aria-label="Delete">🗑</button></div>';
    }).join('');
  }
  /* ── #1469 source tabs (Apify | Direct) and the special tabs ───────────── */
  function srcRow(e, src, ctx) {
    var id = esc(e.id), a = ' data-src="' + id + '"', r = '<div class="cfg__src"' + a + '>' +
      '<label class="cfg__row"><input type="checkbox"' + a + ' data-sf="enabled"' + (e.enabled ? ' checked' : '') + '><span>' + esc(src.label) + '</span></label>';
    if (src.methods.length > 1) r += '<label>Method<select' + a + ' data-sf="method">' + src.methods.map(function (m) { return '<option value="' + m + '"' + (m === e.method ? ' selected' : '') + '>' + (m === 'apify' ? 'Apify' : 'Direct (official API)') + '</option>'; }).join('') + '</select></label>';
    if (e.method === 'apify') r += '<label>Actor id<input' + a + ' data-sf="actor" value="' + esc(e.actor) + '" autocomplete="off"></label>';
    r += '<label>' + esc(src.ref_label || 'URL') + '<input' + a + ' data-sf="ref" value="' + esc(e.ref) + '" autocomplete="off"></label>';
    if (e.method === 'direct' && src.token_key) r += '<label>Token (' + (ctx.has(src.token_key) ? 'saved, encrypted' : 'not set') + ')<input type="password" data-secret="' + esc(src.token_key) + '" placeholder="Paste to replace" autocomplete="off"></label>' +
      '<p class="cfg__note">' + esc(src.token_help || '') + '</p>';
    return r + '</div>';
  }
  function renderSources(spec, ctx) {
    var d = ctx.msrc, list = d.sources.filter(function (s) { return s.area === spec.area; });
    var by = { apify: [], direct: [] };
    list.forEach(function (s) { var e = S.effective(s, ctx.srcCfg); by[e.method].push(srcRow(e, s, ctx)); });
    var sub = ctx.sub === 'direct' ? 'direct' : 'apify';
    return '<div class="cfg__subs" role="tablist" aria-label="Method">' + ['apify', 'direct'].map(function (m) {
      return '<button type="button" class="subchip" data-sub="' + m + '" aria-pressed="' + (m === sub) + '">' + (m === 'apify' ? 'Apify' : 'Direct') + ' (' + by[m].length + ')</button>';
    }).join('') + '</div>' + ['apify', 'direct'].map(function (m) {
      return '<section class="cfg__sec" data-subsec="' + m + '"' + (m === sub ? '' : ' hidden') + '><h3>' + (m === 'apify' ? 'Apify actors' : 'Direct, official APIs') + '</h3>' +
        (by[m].join('') || '<p class="cfg__note">No source uses this method. Switch one in the other subsection.</p>') + '</section>';
    }).join('') + '<div class="cfg__umsg" role="status"></div>';
  }
  function renderSpecial(id, ctx) {
    var d = ctx.msrc, n = '<p class="cfg__note">';
    if (id === 'apify') {
      var b = S.backendOf(d, ctx.backend), keys = Object.keys(d.backends), cf = b.kind === 'cloudflare', rest = cf && ctx.cfMode === 'rest', tkey = rest ? b.rest_token_key : b.token_key;
      return '<section class="cfg__sec" data-tsec="apify"><h3>Apify</h3>' + n + 'Actors run in Apify\'s cloud and bill your Apify account, on your self-hosted Cloudy Crawlee, or on Cloudflare Browser Run (your edge-md-scraper Worker URL plus its bearer, or the REST API with an account id plus API token). The token is kept encrypted on this phone, one per backend.</p>' +
        '<label>Backend<select data-apify-backend>' + keys.map(function (k) { return '<option value="' + k + '"' + (d.backends[k] === b ? ' selected' : '') + '>' + esc(d.backends[k].label) + (k === d.default_backend ? ' (default)' : '') + '</option>'; }).join('') + '</select></label>' +
        (b.api ? '' : '<label>Runner URL (https, empty = ' + esc(b.default_url) + ')<input data-self-url value="' + esc(ctx.selfUrl || '') + '" autocomplete="off"></label>') +
        (cf ? '<label>Mode<select data-cf-mode><option value="worker"' + (rest ? '' : ' selected') + '>Worker URL (default)</option><option value="rest"' + (rest ? ' selected' : '') + '>REST API</option></select></label>' : '') +
        (cf && !rest ? '<label>Worker URL (https, your edge-md-scraper)<input data-cf-worker value="' + esc(ctx.workerUrl || '') + '" autocomplete="off"></label>' : '') +
        (rest ? '<label>Account id (' + (ctx.has(b.account_key) ? 'saved, encrypted' : 'not set') + ')<input type="password" data-secret="' + esc(b.account_key) + '" placeholder="32 hex characters" autocomplete="off"></label>' : '') +
        '<label>' + esc(b.label) + (cf ? (rest ? ' API token (' : ' Worker bearer (') : b.api ? ' API token (' : ' bearer (') + (ctx.has(tkey) ? 'saved, encrypted' : 'not set') + ')<input type="password" data-secret="' + esc(tkey) + '" placeholder="Paste to replace" autocomplete="off"></label>' +
        '<button type="button" class="btn" data-secret-clear="' + esc(tkey) + '">Remove token</button><div class="cfg__umsg" role="status"></div></section>';
    }
    if (id === 'library') {
      var ls = ctx.libSt || {}, lib = ctx.lib || { updated: 0, playlists: [] }, areas = d.areas || [];
      return '<section class="cfg__sec" data-tsec="library"><h3>Library</h3>' + n + 'Your synced playlists, boards and video lists. Turn a source on in its tab, then Sync now; a schedule is in General.</p>' +
        '<div class="syncbar"><button class="btn btn--accent" type="button" data-lib-sync>Sync now</button><span class="syncbar__msg" role="status">' +
        esc(ctx.libMsg || (lib.updated ? 'Synced ' + new Date(lib.updated).toLocaleString() : 'Not synced yet')) + ' · schedule: ' + esc((ctx.sync || {}).schedule || 'off') + '</span></div>' +
        '<input class="search" type="search" data-lib-q autocomplete="off" aria-label="Search" placeholder="Search the library" value="' + esc(ls.q || '') + '">' +
        '<div class="chips" role="toolbar" aria-label="Filter"><button class="chip" data-lib-area="" aria-pressed="' + !ls.area + '">All</button>' + areas.map(function (a) {
          return '<button class="chip" data-lib-area="' + esc(a.id) + '" aria-pressed="' + (ls.area === a.id) + '">' + esc(a.icon + ' ' + a.label) + '</button>';
        }).join('') + '</div><div data-lib-rows>' + S.renderLibrary(lib, ls) + '</div></section>';
    }
    if (id === 'general') {
      return '<section class="cfg__sec" data-tsec="general"><h3>Playlist sync</h3>' + n + 'Sync is on demand (Library, Sync now). A schedule also syncs when the app is opened and the last sync is older than the interval.</p>' +
        '<label>Schedule<select data-sched>' + [['off', 'Off, on demand only'], ['daily', 'Daily'], ['weekly', 'Weekly']].map(function (o) { return '<option value="' + o[0] + '"' + (o[0] === ctx.sync.schedule ? ' selected' : '') + '>' + o[1] + '</option>'; }).join('') + '</select></label></section>';
    }
    var pg = d.app_pages || {};
    if (id === 'perms') return '<section class="cfg__sec" data-tsec="perms"><h3>Permissions</h3>' + (pg.perms || []).map(function (p) { return '<div class="cfg__kv"><b>' + esc(p.name) + '</b><span>' + esc(p.why) + '</span></div>'; }).join('') + '</section>';
    return '<section class="cfg__sec" data-tsec="about"><h3>About</h3>' + (pg.about || []).map(function (t) { return n + esc(t) + '</p>'; }).join('') + '</section>';
  }
  function renderMovies(cfg, decl, users) {
    return L.MOVIE_CONFIG.map(function (sec) {
      var html = '<section class="cfg__sec" data-msec="' + sec.id + '"><h3>' + esc(sec.label) + '</h3>';
      if (sec.id === 'sources') html += '<h4>Sources on / off</h4>' + sourceToggles(decl, cfg, false);
      if (sec.id === 'torrent') html += '<h4>Built-in legal sources</h4>' + sourceToggles(decl, cfg, true);
      html += sec.fields.map(function (f) { return field(f, L.getPath(cfg, f.key), 'movies'); }).join('');
      if (sec.id === 'torrent') {
        html += '<h4>Your torrent sources</h4><p class="cfg__note">Added by you, kept on this phone only. Nothing is preset. Only use sources you have the right to download from.</p>' +
          '<div class="cfg__ulist">' + userRows(users) + '</div>' +
          '<div class="cfg__new"><label>Name<input data-unew="name"></label><label>Type<select data-unew="type"><option value="torznab">Torznab / Jackett</option><option value="rss">RSS feed</option><option value="template">Search URL with {query}</option></select></label>' +
          '<label>URL<input data-unew="url" placeholder="https://…"></label><label>API key (Torznab)<input data-unew="apikey" type="password" autocomplete="off"></label>' +
          '<button type="button" class="btn btn--accent" data-uadd>Add source</button><div class="cfg__umsg" role="status"></div></div>';
      }
      return html + '</section>';
    }).join('');
  }
  // tab: one of TABS' ids; cfg: that tab's values; decl/users only for movies.
  // ctx (#1469): { msrc: parsed media-sources, srcCfg, has(name), backend, sync, sub }
  function renderConfigs(tab, cfg, decl, users, ctx) {
    var spec = tabSpec(tab) || TABS[0];
    var body = spec.movies ? renderMovies(cfg, decl, users || []) : spec.special ? (ctx ? renderSpecial(spec.id, ctx) : '<p class="empty">Loading…</p>') :
      '<section class="cfg__sec" data-tsec="' + spec.id + '">' + spec.fields.map(function (f) { return field(f, cfg[f.key], spec.id); }).join('') + '</section>' + (spec.area && ctx ? renderSources(spec, ctx) : '');
    return '<div class="cfg" data-cfg="' + spec.id + '"><p class="cfg__note">Saved on this phone as you change it. Nothing is sent anywhere except the servers you enter.</p>' + body + '</div>';
  }
  function renderProfile(music, gallery) {
    var rows = [];
    if (music && music.profile) rows.push(['TIDAL', music.profile.username + ' · ' + music.profile.playlists + ' playlists · ' + music.profile.tracks + ' tracks']);
    if (gallery && gallery.profile_url) rows.push(['Pinterest', '<a href="' + esc(gallery.profile_url) + '" data-ext>' + esc(gallery.profile_url.replace(/^https?:\/\//, '')) + ' ↗</a>']);
    return '<div class="cfg"><section class="cfg__sec"><h3>Fleet account</h3><p class="cfg__note">Your account, devices and fleet sign-in are managed in cloud-account.</p>' +
      '<a class="btn btn--accent" href="' + ACCOUNT_INTENT + '" data-account>👤 Open cloud-account</a><div class="cfg__umsg" data-account-msg role="status"></div></section>' +
      '<section class="cfg__sec"><h3>Linked media profiles</h3>' + (rows.length ? rows.map(function (r) { return '<div class="cfg__kv"><b>' + esc(r[0]) + '</b><span>' + (r[0] === 'TIDAL' ? esc(r[1]) : r[1]) + '</span></div>'; }).join('') : '<p class="cfg__note">None synced.</p>') + '</section></div>';
  }

  /* ── browser half ────────────────────────────────────────────────────── */
  function openAccount(msg) {
    var t = root.__TAURI__;
    var fail = function () { if (msg) msg.textContent = 'Could not open cloud-account. Is it installed? Open it from the launcher.'; };
    if (notOnWeb()) { if (msg) msg.textContent = NOT_ON_WEB; return; }
    if (t && t.opener && t.opener.openUrl) t.opener.openUrl(ACCOUNT_INTENT).catch(fail); else root.location.href = ACCOUNT_INTENT;
  }
  function wireMenu(doc, prefix) {
    var row = doc.querySelector('.top__row'); if (!row || row.querySelector('[data-cfgbtn]')) return;
    var box = doc.createElement('div'); box.className = 'cfgwrap'; box.innerHTML = menuHtml(prefix); row.appendChild(box);
    var btn = box.querySelector('[data-cfgbtn]'), menu = box.querySelector('.cfgmenu');
    function set(open) { menu.hidden = !open; btn.setAttribute('aria-expanded', String(open)); }
    btn.addEventListener('click', function (e) { e.stopPropagation(); set(menu.hidden); });
    doc.addEventListener('click', function (e) { if (!box.contains(e.target)) set(false); });
  }
  // the strip: one chip per tab, the `|` separator before the first tail tab (a span, not a chip), a native chip opens the shared page.
  function chipsHtml(tab) {
    return TABS.map(function (t) {
      return (t.sep ? '<span class="chipsep" aria-hidden="true"></span>' : '') + '<button class="chip" data-chip="' + t.id + '"' + (t.native ? ' data-native' : '') + ' aria-pressed="' + (t.id === tab) + '">' + t.icon + ' ' + esc(t.label) + '</button>';
    }).join('');
  }
  // #2352 the published web build of this same page: an intent: link only resolves on an Android phone, so elsewhere say so where it was tapped.
  function notOnWeb() { return !root.__TAURI__ && !/Android/i.test(root.navigator.userAgent); }
  var NOT_ON_WEB = 'Not on web: this opens an app installed on the Android phone.';
  function openNative(id) {
    var t = root.__TAURI__, url = nativeIntent(id);
    if (notOnWeb()) {
      var doc = root.document, chips = doc.querySelector('.chips'), n = doc.querySelector('[data-native-msg]');
      if (!n) { n = doc.createElement('div'); n.className = 'cfg__umsg'; n.setAttribute('data-native-msg', ''); n.setAttribute('role', 'status'); chips.parentNode.appendChild(n); }
      n.textContent = NOT_ON_WEB;
      return;
    }
    if (t && t.opener && t.opener.openUrl) t.opener.openUrl(url).catch(function () { root.location.href = url; }); else root.location.href = url;
  }
  function bootConfigs(doc) {
    var main = doc.querySelector('main'), chips = doc.querySelector('.chips');
    var hash = (root.location.hash || '').slice(1), tab = tabSpec(hash) ? hash : 'music', decl = null, users = loadUsers();
    var msrc = null, sub = 'apify', libSt = { q: '', area: '', open: '' }, libMsg = '', music = null, secrets = S.SecretStore(store()), BK = 'cmc_apify.backend', UK = 'cmc_apify.self.url', CM = 'cmc_cloudflare.mode', CW = 'cmc_cloudflare.worker_url';
    function ctx() { return msrc && { msrc: msrc, srcCfg: S.loadSourceCfg(), has: function (n) { return secrets.has(n); }, backend: getItem(BK) || msrc.default_backend, selfUrl: getItem(UK) || '', cfMode: getItem(CM) === 'rest' ? 'rest' : 'worker', workerUrl: getItem(CW) || '', sync: S.loadSync(), sub: sub, lib: S.loadLibrary(), libSt: libSt, libMsg: libMsg }; }
    chips.innerHTML = chipsHtml(tab);
    function draw() {
      main.innerHTML = renderConfigs(tab, loadTab(tab), decl, users, ctx());
      [].forEach.call(chips.children, function (c) { c.setAttribute('aria-pressed', String(c.getAttribute('data-chip') === tab)); });
    }
    chips.addEventListener('click', function (e) { var b = e.target.closest('.chip'); if (!b) return; if (b.hasAttribute('data-native')) { openNative(b.getAttribute('data-chip')); return; } tab = b.getAttribute('data-chip'); history.replaceState(null, '', '#' + tab); draw(); });
    function umsg(t) { var m = main.querySelector('.cfg__umsg'); if (m) m.textContent = t || ''; }
    function storeU(r) { if (r.error) { umsg(r.error); return false; } users = r.list; saveUsers(users); main.querySelector('.cfg__ulist').innerHTML = userRows(users); umsg(''); return true; }
    function note(t) { var m = main.querySelector('.cfg__umsg'); if (m) m.textContent = t || ''; }
    function srcChange(i) {
      var all = S.loadSourceCfg(), id = i.getAttribute('data-src'), f = i.getAttribute('data-sf'), c = all[id] = all[id] || {};
      c[f] = f === 'enabled' ? i.checked : i.value.trim(); S.saveSourceCfg(all);
      if (f === 'method') draw();
    }
    main.addEventListener('change', function (e) {
      var i = e.target, cfg;
      if (i.hasAttribute('data-sf')) { srcChange(i); return; }
      if (i.hasAttribute('data-sched')) { var sy = S.loadSync(); sy.schedule = i.value; S.saveSync(sy); return; }
      if (i.hasAttribute('data-self-url')) { var u = i.value.trim(); if (u && !/^https:\/\//.test(u)) { note('The runner URL must start with https://'); return; } setItem(UK, u); note('Saved.'); return; }
      if (i.hasAttribute('data-cf-mode')) { setItem(CM, i.value); draw(); return; }
      if (i.hasAttribute('data-cf-worker')) { var wu = i.value.trim(); if (wu && !/^https:\/\//.test(wu)) { note('The Worker URL must start with https://'); return; } setItem(CW, wu); note('Saved.'); return; }
      if (i.hasAttribute('data-apify-backend')) { setItem(BK, i.value); draw(); return; }
      if (i.hasAttribute('data-secret')) {
        var tok = S.validToken(i.value); if (!tok) { note('That does not look like a token (8+ characters, no spaces).'); return; }
        secrets.put(i.getAttribute('data-secret'), tok).then(function () { i.value = ''; draw(); note('Saved, encrypted.'); }, function () { note('Could not encrypt the token on this device.'); });
        return;
      }
      if (i.hasAttribute('data-key')) {
        cfg = loadTab(tab);
        var v = i.getAttribute('data-type') === 'bool' ? i.checked : i.getAttribute('data-type') === 'number' ? Number(i.value) : i.value;
        if (tab === 'movies') L.setPath(cfg, i.getAttribute('data-key'), v); else cfg[i.getAttribute('data-key')] = v;
        saveTab(tab, cfg); return;
      }
      if (i.hasAttribute('data-src-on')) { saveTab('movies', L.setSourceEnabled(loadTab('movies'), i.getAttribute('data-src-on'), i.checked)); return; }
      if (i.hasAttribute('data-uon')) storeU(L.updateUserSource(users, i.getAttribute('data-uon'), { enabled: i.checked }));
      if (i.hasAttribute('data-uname')) storeU(L.updateUserSource(users, i.getAttribute('data-uname'), { name: i.value }));
      if (i.hasAttribute('data-uurl')) storeU(L.updateUserSource(users, i.getAttribute('data-uurl'), { url: i.value }));
    });
    function libRows() { var r = main.querySelector('[data-lib-rows]'); if (r) r.innerHTML = S.renderLibrary(S.loadLibrary(), libSt); }
    main.addEventListener('input', function (e) { if (e.target.hasAttribute('data-lib-q')) { libSt.q = e.target.value.trim(); libRows(); } });
    main.addEventListener('click', function (e) {
      var la = e.target.closest('[data-lib-area]'); if (la) { libSt.area = la.getAttribute('data-lib-area'); draw(); return; }
      var lo = e.target.closest('[data-open]'); if (lo && main.querySelector('[data-lib-rows]')) { libSt.open = libSt.open === lo.getAttribute('data-open') ? '' : lo.getAttribute('data-open'); libRows(); return; }
      var ls = e.target.closest('[data-lib-sync]');
      if (ls && msrc) {
        ls.disabled = true; libMsg = 'Syncing…'; draw();
        S.syncNow(msrc, secrets, music).then(function (l) { var bad = l.report.filter(function (r) { return !r.ok; }); libMsg = bad.length ? bad.map(function (r) { return r.id + ': ' + r.error; }).join(' · ') : ''; draw(); },
          function (er) { libMsg = 'Sync failed: ' + er; draw(); });
        return;
      }
      var sb = e.target.closest('[data-sub]'); if (sb) { sub = sb.getAttribute('data-sub'); draw(); return; }
      var sc = e.target.closest('[data-secret-clear]'); if (sc) { secrets.remove(sc.getAttribute('data-secret-clear')).then(function () { draw(); note('Token removed.'); }); return; }
      var d = e.target.closest('[data-udel]');
      if (d) { storeU(L.removeUserSource(users, d.getAttribute('data-udel'))); return; }
      if (e.target.closest('[data-uadd]')) {
        var nw = {}; [].forEach.call(main.querySelectorAll('[data-unew]'), function (i) { nw[i.getAttribute('data-unew')] = i.value.trim(); });
        if (storeU(L.addUserSource(users, nw))) [].forEach.call(main.querySelectorAll('input[data-unew]'), function (i) { i.value = ''; });
      }
    });
    draw();
    fetch('../data/media-sources.json').then(function (r) { return r.json(); }).then(function (j) { msrc = S.parseSources(j); draw(); }).catch(function () {});
    fetch('../data/music.json').then(function (r) { return r.json(); }).then(function (j) { music = j; }).catch(function () {});
    fetch('../data/sources.json').then(function (r) { return r.json(); }).then(function (j) { decl = L.parseSources(j); if (tab === 'movies') draw(); }).catch(function () {});
  }
  function bootProfile(doc) {
    var main = doc.querySelector('main');
    var get = function (p) { return fetch('../data/' + p + '.json').then(function (r) { return r.json(); }).catch(function () { return null; }); };
    Promise.all([get('music'), get('gallery')]).then(function (r) { main.innerHTML = renderProfile(r[0], r[1]); });
    main.addEventListener('click', function (e) { if (e.target.closest('[data-account]')) { e.preventDefault(); openAccount(main.querySelector('[data-account-msg]')); } });
  }
  function boot() {
    var doc = root.document, page = doc.body.getAttribute('data-page');
    wireMenu(doc, page === 'home' ? '' : '../');
    if (page === 'configs') bootConfigs(doc);
    if (page === 'profile') bootProfile(doc);
    var size = tabSpec(page) && !tabSpec(page).movies ? loadTab(page).size : '';
    if (size) doc.body.setAttribute('data-size', size);
  }

  var api = { TABS: TABS, ACCOUNT_INTENT: ACCOUNT_INTENT, MOVIE_KEY: MOVIE_KEY, USER_KEY: USER_KEY, normalizeTab: normalizeTab, loadTab: loadTab, saveTab: saveTab,
    loadUsers: loadUsers, saveUsers: saveUsers, menuHtml: menuHtml, chipsHtml: chipsHtml, nativeIntent: nativeIntent, renderConfigs: renderConfigs, renderProfile: renderProfile, boot: boot };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else { root.CmcConfig = api; if (root.document) root.document.addEventListener('DOMContentLoaded', boot); }
})(typeof window !== 'undefined' ? window : this);
