/* cloud-media-center — the fleet frame on every page (#2484): the shared first row (Url | Home AI Settings), the
 * shared bottom bar, the generated Home grid and this app's view choices. Pages, labels and icons come from
 * assets/nav.js (build.json::web_nav); colours and sizes from assets/theme.css (the fleet Kotlin kit).
 * The top half is pure so test/test-media-center-shell.sh drives it under node. */
(function (root) {
  'use strict';
  var NAV = root.CMC_NAV || (typeof require === 'function' ? require('./nav.js') : null);
  var ICONS = root.CMC_ICONS || (typeof require === 'function' ? require('./icons.js') : {});
  var UI_KEY = 'cmc_ui';

  function esc(s) { return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]; }); }
  function icon(name) { return ICONS[name] || ''; }
  function by(list, id) { return list.filter(function (x) { return x.id === id; })[0]; }
  function intent(action, pkg, extra) { return 'intent:#Intent;action=' + action + ';package=' + pkg + ';' + (extra || '') + 'end'; }

  /* ── this app's own choices (FleetPrefs): an absent key inherits ─────── */
  function loadPrefs() {
    try { var v = JSON.parse(root.localStorage.getItem(UI_KEY) || '{}'); return v && typeof v === 'object' ? v : {}; } catch (e) { return {}; }
  }
  function setPref(key, value) {
    var p = loadPrefs();
    if (value == null) delete p[key]; else p[key] = value;
    try { root.localStorage.setItem(UI_KEY, JSON.stringify(p)); } catch (e) { /* storage off: the choice does not persist */ }
    return p;
  }
  /* FleetPrefs.kt resolveViewMode / resolvePlacement / the theme default */
  function resolveView(p) {
    var c = NAV.choices, hit = by(c.views, p.view_mode);
    return { value: hit || c.views[0], origin: hit ? 'This app' : 'Fleet default' };
  }
  function resolvePlacement(p) {
    var c = NAV.choices, hit = by(c.placements, p.nav_placement), view = resolveView(p);
    if (hit) return { value: hit, origin: 'This app' };
    return { value: by(c.placements, view.value.id === 'phone' ? 'bottom' : 'left'), origin: view.origin === 'This app' ? 'View mode' : 'Fleet default' };
  }
  function resolveTheme(p) {
    var hit = by(NAV.choices.themes, p.theme);
    return { value: hit || NAV.choices.themes[0], origin: hit && hit.id !== 'system' ? 'This app' : 'Fleet default' };
  }
  function apply(doc) {
    var p = loadPrefs(), html = doc.querySelector('html') || doc.documentElement, theme = resolveTheme(p).value.id;
    if (html) { if (theme === 'system') html.removeAttribute('data-theme'); else html.setAttribute('data-theme', theme); }
    doc.body.setAttribute('data-view', resolveView(p).value.id);
    doc.body.setAttribute('data-placement', resolvePlacement(p).value.id);
  }

  /* ── first row ───────────────────────────────────────────────────────── */
  function settingsHref(prefix, page, sub) { return prefix + 'settings/index.html#' + page + (sub ? '/' + sub : ''); }
  function sectionHref(prefix, id) { return prefix + (id === 'home' ? '' : id + '/') + 'index.html'; }
  /* the pages under a Settings parent */
  function children(parent) {
    if (parent === 'apps') return NAV.apps;
    if (parent === 'defaults') return NAV.defaults.reduce(function (a, g) { return a.concat(g.pages); }, []);
    return [];
  }
  /* app / section / parent / page, and the siblings of the last one */
  function place(prefix, section, parent, sub) {
    var path = [{ id: 'home', label: NAV.name, href: sectionHref(prefix, 'home') }], siblings;
    var tops = NAV.sections.filter(function (s) { return s.id !== 'settings'; }).map(function (s) { return { id: s.id, label: s.label, href: sectionHref(prefix, s.id) }; });
    var parents = NAV.settings.map(function (s) { return { id: s.id, label: s.label, href: settingsHref(prefix, s.id) }; });
    siblings = tops;
    if (section === 'library') { section = 'settings'; parent = 'apps'; sub = 'library'; }
    if (section === 'ai') { path.push({ id: 'ai', label: 'AI', href: prefix + 'ai/index.html' }); }
    else if (section !== 'home') {
      var s = by(NAV.sections, section);
      if (s) path.push({ id: s.id, label: s.label, href: section === 'settings' ? settingsHref(prefix, 'profile') : sectionHref(prefix, s.id) });
      if (parent && by(parents, parent)) {
        path.push(by(parents, parent)); siblings = parents;
        var leaf = by(children(parent), sub);
        if (leaf) {
          path.push({ id: leaf.id, label: leaf.label, href: settingsHref(prefix, parent, leaf.id) });
          siblings = children(parent).map(function (c) { return { id: c.id, label: c.label, href: settingsHref(prefix, parent, c.id) }; });
        }
      }
    }
    return { path: path, siblings: siblings };
  }
  function firstRow(prefix, where) {
    var path = where.path, here = path[path.length - 1].id;
    function link(c, style, current) { return '<a' + style + ' href="' + esc(c.href) + '"' + (current ? ' aria-current="page"' : '') + '>' + esc(c.label) + '</a>'; }
    var menu = '<div class="urlmenu" data-urlmenu hidden><h2>Parents Tree</h2>' + path.map(function (c, i) { return link(c, ' style="padding-left:' + (16 + 12 * i) + 'px"', i === path.length - 1); }).join('') +
      '<hr><h2>Siblings</h2>' + where.siblings.map(function (c) { return link(c, '', c.id === here); }).join('') + '</div>';
    function action(cls, href, label, name) { return '<a class="' + cls + '" data-row="' + cls + '" href="' + esc(href) + '" aria-label="' + label + '"><span>' + icon(name) + '</span></a>'; }
    return '<div class="url"><button type="button" data-url aria-haspopup="true"><bdi>' + esc(path.map(function (c) { return c.label; }).join(' / ')) + '</bdi></button></div>' +
      action('home', sectionHref(prefix, 'home'), 'Home', 'home') + action('ai', prefix + 'ai/index.html', 'AI', 'auto_awesome') +
      action('settings', settingsHref(prefix, 'profile'), 'Settings', 'settings') + menu;
  }

  /* ── bottom bar ──────────────────────────────────────────────────────── */
  function bar(prefix, current) {
    return NAV.bottom_nav.map(function (id) {
      var s = by(NAV.sections, id);
      return '<a href="' + sectionHref(prefix, id) + '" data-id="' + id + '"' + (id === current ? ' aria-current="page"' : '') + '><span>' + icon(s.icon) + '</span><b>' + esc(s.label) + '</b></a>';
    }).join('');
  }

  /* ── Home: the generated grid, one tile per page and subpage (homeSections) ── */
  function homeSections() {
    return NAV.sections.map(function (s) {
      var groups;
      if (s.id !== 'settings') groups = [{ title: '', tiles: [{ section: s.id, page: s.id, label: s.title || s.label, icon: s.icon, sub: s.sub || '' }] }];
      else {
        var tile = function (parent) { return function (p) { return { section: s.id, page: parent ? parent + '/' + p.id : p.id, label: p.label, icon: p.icon, sub: '' }; }; };
        groups = [{ title: s.label, tiles: NAV.settings.map(tile('')) }, { title: by(NAV.settings, 'apps').label, tiles: NAV.apps.map(tile('apps')) }]
          .concat(NAV.defaults.map(function (g) { return { title: by(NAV.settings, 'defaults').label + ' · ' + g.label, tiles: g.pages.map(tile('defaults')) }; }));
      }
      return { id: s.id, title: s.title || s.label, groups: groups };
    });
  }
  function tileHref(prefix, t) { return t.section === 'settings' ? prefix + 'settings/index.html#' + t.page : sectionHref(prefix, t.page); }
  function homeGrid(prefix) {
    return '<div class="hgrid">' + homeSections().map(function (s) {
      return '<section data-section="' + s.id + '"><h2>' + esc(s.title) + '</h2>' + s.groups.map(function (g) {
        return (g.title ? '<h3>' + esc(g.title) + '</h3>' : '') + '<div class="hline">' + g.tiles.map(function (t) {
          return '<a data-tile="' + esc(t.page) + '" href="' + esc(tileHref(prefix, t)) + '"><span>' + icon(t.icon) + '</span><em>' + esc(t.label) + (t.sub ? '<small>' + esc(t.sub) + '</small>' : '') + '</em></a>';
        }).join('') + '</div>';
      }).join('') + '</section>';
    }).join('') + '</div>';
  }

  /* on the web build an intent: link resolves nowhere, so the page says so instead of drawing a dead button */
  function nativeRow(env, label, action, pkg, extra) {
    if (!env.android) return '<p class="cfg__note">' + esc(label) + ': not on web, this opens an app installed on the Android phone.</p>';
    return '<a class="btn" data-ext data-native-row href="' + intent(action, pkg, extra) + '">' + esc(label) + '</a>';
  }
  function environment() {
    var ua = (root.navigator && root.navigator.userAgent) || '';
    return { tauri: !!root.__TAURI__, android: !!root.__TAURI__ || /Android/i.test(ua) };
  }

  var api = { NAV: NAV, esc: esc, icon: icon, intent: intent, loadPrefs: loadPrefs, setPref: setPref, resolveView: resolveView, resolvePlacement: resolvePlacement,
    resolveTheme: resolveTheme, apply: apply, place: place, firstRow: firstRow, bar: bar, children: children, homeSections: homeSections, homeGrid: homeGrid,
    nativeRow: nativeRow, environment: environment, frame: frame };

  /* ── browser half ────────────────────────────────────────────────────── */
  function frame(doc, parent, sub) {
    var page = doc.body.getAttribute('data-page'), prefix = page === 'home' ? '' : '../';
    var row = doc.querySelector('.row1');
    if (row) row.innerHTML = firstRow(prefix, place(prefix, page, parent, sub));
    var nav = doc.querySelector('.tabs');
    if (nav) nav.innerHTML = bar(prefix, page);
  }
  function boot() {
    var doc = root.document, page = doc.body.getAttribute('data-page');
    if (page === 'configs' || page === 'profile') return;  // the old addresses redirect to Settings
    apply(doc);
    frame(doc);
    var main = doc.querySelector('main');
    if (page === 'home') main.innerHTML = homeGrid('');
    if (page === 'ai') {
      var ai = NAV.native.ai;
      main.innerHTML = '<div class="cfg"><section class="cfg__sec"><h3>AI</h3><p class="cfg__note">This app has no assistant of its own.</p>' +
        nativeRow(environment(), ai.label, ai.action, ai.package) + '</section></div>';
    }
    doc.addEventListener('click', function (e) {
      var menu = doc.querySelector('[data-urlmenu]');
      if (menu) { if (e.target.closest('[data-url]')) { menu.hidden = !menu.hidden; return; } if (!e.target.closest('[data-urlmenu]')) menu.hidden = true; }
      // media pages open their own links (pages.js); AI and Settings, which do not load it, are handled here
      var a = e.target.closest('a[data-ext]');
      if (a && (page === 'ai' || page === 'settings')) {
        e.preventDefault();
        var url = a.getAttribute('href'), t = root.__TAURI__;
        if (t && t.opener && t.opener.openUrl) t.opener.openUrl(url).catch(function () { a.textContent = 'Could not open it. Is it installed?'; }); else root.location.href = url;
      }
    });
  }

  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else { root.CmcShell = api; if (root.document) root.document.addEventListener('DOMContentLoaded', boot); }
})(typeof window !== 'undefined' ? window : this);
