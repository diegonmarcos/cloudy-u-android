/* CG-Zirkusverse pages: the fleet first row, the bottom island and every page body, drawn from data/zirkus.js
 * (generated from the registry, CG-circus and build.json::web_nav). No page list, label or URL is written here.
 * The top half is pure (data in, HTML out) so test/test-zirkusverse-pages.sh drives it under node. */
(function (root) {
  'use strict';
  var FILES = { home: 'index.html' };

  function esc(s) { return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]; }); }
  function file(id) { return FILES[id] || id + '.html'; }
  function section(Z, id) { return Z.nav.sections.filter(function (s) { return s.id === id; })[0]; }
  function project(Z, id) { return Z.projects.filter(function (p) { return p.id === id; })[0]; }
  function family(Z, tab) { return Z.families.filter(function (f) { return f.tab === tab; })[0]; }
  function projectHref(id) { return 'project.html?p=' + encodeURIComponent(id); }
  function intent(Z, action, pkg, extra) { return 'intent:#Intent;action=' + action + ';package=' + pkg + ';' + (extra || '') + 'end'; }

  /* the children of a section: a tab's projects, or Settings' declared parents */
  function children(Z, s) {
    if (s.url) return [{ id: s.id, label: s.label, icon: s.icon, href: file(s.id) }];
    var f = family(Z, s.id);
    if (f) return f.ids.map(function (id) { var p = project(Z, id); return { id: id, label: p.name, icon: s.icon, href: projectHref(id) }; });
    return (s.pages || []).map(function (p) { return { id: p.id, label: p.label, icon: p.icon, before: p.before, href: file(s.id) + '#' + p.id }; });
  }

  /* breadcrumb: app / section / page */
  function crumbs(Z, sectionId, leafId) {
    var out = [{ label: Z.name, href: file(Z.nav.default_section) }], s = section(Z, sectionId);
    if (s && s.id !== Z.nav.default_section) out.push({ label: s.label, href: file(s.id) });
    if (s && leafId) children(Z, s).forEach(function (c) { if (c.id === leafId) out.push({ label: c.label, href: c.href }); });
    return out;
  }

  function firstRow(Z, icons, sectionId, leafId) {
    var path = crumbs(Z, sectionId, leafId);
    var siblings = leafId ? children(Z, section(Z, sectionId)) : Z.nav.sections.filter(function (s) { return s.id !== 'settings'; }).map(function (s) { return { id: s.id, label: s.label, href: file(s.id) }; });
    var here = leafId || sectionId;
    var menu = '<div class="menu" id="menu" hidden><h2>Parents Tree</h2>' + path.map(function (c, i) {
      return '<a style="padding-left:' + (16 + 12 * i) + 'px" href="' + esc(c.href) + '"' + (i === path.length - 1 ? ' aria-current="page"' : '') + '>' + esc(c.label) + '</a>';
    }).join('') + '<hr><h2>Siblings</h2>' + siblings.map(function (c) {
      return '<a href="' + esc(c.href) + '"' + (c.id === here ? ' aria-current="page"' : '') + '>' + esc(c.label) + '</a>';
    }).join('') + '</div>';
    function action(cls, href, label, icon) { return '<a class="' + cls + '" href="' + href + '" aria-label="' + label + '"><span>' + icons[icon] + '</span></a>'; }
    return '<div class="row1"><div class="url"><button type="button" id="url" aria-haspopup="true"><bdi>' + esc(path.map(function (c) { return c.label; }).join(' / ')) + '</bdi></button></div>' +
      action('home', file('home'), 'Home', 'home') + action('ai', 'ai.html', 'AI', 'auto_awesome') + action('settings', 'settings.html', 'Settings', 'settings') + '</div>' + menu;
  }

  function island(Z, icons, selected) {
    return Z.nav.bottom_nav.map(function (id) {
      var s = section(Z, id);
      return '<a role="tab" data-id="' + esc(id) + '" href="' + file(id) + '" aria-selected="' + (id === selected) + '" aria-label="' + esc(s.label) + '"><span><i>' + icons[s.icon] + '</i><b>' + esc(s.label) + '</b></span></a>';
    }).join('');
  }

  /* Home: every declared section and its pages, one grid group per section, one sideways line per group */
  function home(Z, icons) {
    return '<div class="home">' + Z.nav.sections.filter(function (s) { return s.id !== 'home'; }).map(function (s) {
      var f = family(Z, s.id), title = f ? f.name : s.label;
      var tiles = children(Z, s).map(function (c) {
        return '<a data-page="' + esc(c.id) + '" href="' + esc(c.href) + '"><span>' + icons[c.icon] + '</span><em>' + esc(c.label) + '</em></a>';
      }).join('');
      return '<section data-section="' + esc(s.id) + '"><h2><a href="' + file(s.id) + '">' + esc(s.label) + '</a></h2><h3>' + esc(title) + '</h3><div class="line">' + tiles + '</div></section>';
    }).join('') + '</div>';
  }

  function row(icons, icon, title, sub, href, attrs) {
    return '<a class="kit" href="' + esc(href) + '"' + (attrs || '') + '><span class="ico">' + icons[icon] + '</span><span class="txt"><b>' + esc(title) + '</b>' + (sub ? '<small>' + esc(sub) + '</small>' : '') + '</span><span class="go">' + icons.chevron_right + '</span></a>';
  }

  function tab(Z, icons, id) {
    var f = family(Z, id), s = section(Z, id);
    return '<div class="card"><h3>' + esc(f.name) + ' (' + f.ids.length + ')</h3>' + f.ids.map(function (pid) {
      var p = project(Z, pid);
      var r = row(icons, s.icon, p.name, p.description || p.path, projectHref(pid), ' data-row="' + esc(pid) + '"');
      return p.play_url ? '<div class="kit">' + r.replace('class="kit"', 'class="kit" style="flex:1;border:0"') + '<a class="btn" data-play="' + esc(pid) + '" href="' + esc(p.play_url) + '">Play</a></div>' : r;
    }).join('') + '</div>';
  }

  function inline(text) {
    return esc(text).replace(/\[([^\]]+)\]\((https?:\/\/[^)\s]+)\)/g, '<a href="$2">$1</a>')
      .replace(/(^|[\s(])(https?:\/\/[^\s),<]+?)(?=[.,]?(?:[\s),]|$))/g, '$1<a href="$2">$2</a>')
      .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>').replace(/`([^`]+)`/g, '<code>$1</code>');
  }
  /* headings, lists and paragraphs: what the CG-circus READMEs use */
  function markdown(md) {
    var out = [], list = false, para = [];
    function flush() { if (para.length) out.push('<p>' + inline(para.join(' ')) + '</p>'); para = []; }
    function close() { if (list) out.push('</ul>'); list = false; }
    md.split('\n').forEach(function (line) {
      var h = /^(#{1,3})\s+(.*)$/.exec(line), li = /^\s*[-*]\s+(.*)$/.exec(line);
      if (h) { flush(); close(); out.push('<h' + h[1].length + '>' + inline(h[2]) + '</h' + h[1].length + '>'); }
      else if (li) { flush(); if (!list) out.push('<ul>'); list = true; out.push('<li>' + inline(li[1]) + '</li>'); }
      else if (!line.trim()) { flush(); close(); }
      else { close(); para.push(line.trim()); }
    });
    flush(); close();
    return out.join('');
  }

  function projectPage(Z, icons, id) {
    var p = project(Z, id);
    if (!p) return '<div class="card"><p class="note">No project named "' + esc(id) + '".</p></div>';
    var out = '';
    if (p.play_url) out += '<div class="card"><h3>' + esc(p.name) + '</h3>' + (p.description ? '<p>' + esc(p.description) + '</p>' : '') + '<a class="btn" data-play="' + esc(p.id) + '" href="' + esc(p.play_url) + '">Play</a></div>';
    out += '<div class="card md" data-readme><h3>README</h3>' + (p.readme ? markdown(p.readme) : '<p class="note">CG-circus has no README for this game.</p>') + '</div>';
    if (p.links.length) out += '<div class="card"><h3>Links</h3>' + p.links.map(function (l) { return row(icons, 'link', l.label, l.url, l.url); }).join('') + '</div>';
    out += '<div class="card"><h3>Repository</h3>' + row(icons, 'code', p.path, p.repo_url, p.repo_url, ' data-repo') + '</div>';
    return out;
  }

  /* #2522 a public website, shown inside the app */
  function embed(Z, id) {
    var s = section(Z, id);
    return '<div class="embed"><iframe data-embed="' + esc(id) + '" src="' + esc(s.url) + '" title="' + esc(s.label) + '" allow="autoplay; fullscreen; gamepad"></iframe><p class="note" data-offline hidden>Offline: a page opened before shows its saved copy.</p></div>';
  }

  /* the strip of a bottom-bar entry that holds further sections (Games: Web Games, Game Prod) */
  function strip(Z, id) {
    var s = section(Z, id), top = s && (s.tab ? section(Z, s.tab) : s);
    if (!top || !top.also) return '';
    return '<nav class="tabs" role="tablist">' + [top.id].concat(top.also).map(function (x) {
      return '<a role="tab" data-section="' + esc(x) + '" href="' + file(x) + '" aria-selected="' + (x === id) + '">' + esc(section(Z, x).label) + '</a>';
    }).join('') + '</nav>';
  }

  /* one page: its section, its leaf, the strip under the first row, the body and the bottom-bar entry that is lit */
  function render(Z, icons, env, page, query, hash) {
    var sectionId = page, leaf = null, body = '', tabs = '';
    if (page === 'project') { leaf = query; var p = project(Z, leaf); sectionId = p ? p.tab : 'home'; body = projectPage(Z, icons, leaf); }
    else if (page === 'settings') { var st = settings(Z, icons, env, hash); leaf = st.sub; tabs = st.strip; body = st.body; }
    else if (page === 'ai') { sectionId = 'home'; body = ai(Z, icons, env); }
    else if (page === 'home') body = home(Z, icons);
    else { body = section(Z, page).url ? embed(Z, page) : tab(Z, icons, page); tabs = strip(Z, page); }
    var s = section(Z, sectionId);
    return { section: sectionId, leaf: leaf, strip: tabs, body: body, lit: page === 'settings' || page === 'ai' ? null : (s && s.tab) || sectionId };
  }

  /* on the web build an intent: link resolves nowhere, so the page says so instead of drawing a dead button */
  function nativeRow(Z, icons, env, label, action, pkg, extra) {
    if (!env.android) return '<div class="kit"><span class="ico">' + icons.description + '</span><span class="txt"><b>' + esc(label) + '</b><small>Opens on the Android app.</small></span></div>';
    return row(icons, 'description', label, '', intent(Z, action, pkg, extra), ' data-native');
  }

  function settings(Z, icons, env, sub) {
    var n = Z.nav.native, s = section(Z, 'settings');
    var pages = s.pages.map(function (p) { return p.id; });
    if (pages.indexOf(sub) < 0) sub = pages[0];
    var strip = '<nav class="tabs" role="tablist">' + s.pages.map(function (p) {
      return (p.before ? '<i>' + p.before + '</i>' : '') + '<a role="tab" data-sub="' + p.id + '" href="#' + p.id + '" aria-selected="' + (p.id === sub) + '">' + esc(p.label) + '</a>';
    }).join('') + '</nav>';
    function fleetPage(e) { return nativeRow(Z, icons, env, e[1], n.fleetconfigs_action, n.package, 'S.fleet_configs_page=' + e[0] + ';B.fleet_configs_dark=true;'); }
    function kv(pairs) { return '<dl>' + pairs.map(function (p) { return '<dt>' + esc(p[0]) + '</dt><dd>' + esc(p[1]) + '</dd>'; }).join('') + '</dl>'; }
    function card(title, body) { return '<div class="card"><h3>' + esc(title) + '</h3>' + body + '</div>'; }
    var body;
    if (sub === 'profile') body = card('Profile', nativeRow(Z, icons, env, n.account.label, n.account.action, n.account.package));
    else if (sub === 'apps') body = card('Content', kv([['Projects', String(Z.projects.length)]].concat(Z.sources.map(function (x) { return [x.repo, x.commit.slice(0, 12)]; })))) + card('This app', n.app_pages.map(fleetPage).join(''));
    else if (sub === 'defaults') body = card('Fleet defaults', n.default_pages.map(fleetPage).join(''));
    else if (sub === 'source') body = card('This platform', kv([['Running as', env.tauri ? 'Android app (APK)' : 'Web page']])) +
      card('Published builds', Z.builds.assets.map(function (a) { return row(icons, 'code', a.name, a.abi, Z.builds.page); }).join(''));
    else body = card('Interface', kv([['Theme', 'Dark'], ['View mode', 'Phone'], ['Navigation bar placement', 'Bottom']]) + '<p class="note">This app draws only these; they are not selectable here.</p>');
    return { strip: strip, body: body, sub: sub };
  }

  function ai(Z, icons, env) {
    var a = Z.nav.native.ai;
    return '<div class="card"><h3>AI</h3>' + nativeRow(Z, icons, env, a.label, a.action, a.package) + '</div>';
  }

  var api = { file: file, crumbs: crumbs, children: children, firstRow: firstRow, island: island, home: home, tab: tab, projectPage: projectPage, settings: settings, ai: ai, render: render, markdown: markdown };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  if (!root.document) return;

  /* ── the browser half ── */
  var doc = root.document;
  function open(url) {
    var t = root.__TAURI__;
    if (t && t.opener && t.opener.openUrl) t.opener.openUrl(url).catch(function () { root.location.href = url; });
    else root.location.href = url;
  }
  /* FIT, never scroll (planIsland): one label size for the whole bar, shrunk until the widest fits its capsule, never under the fleet minimum */
  function fit() {
    var labels = Array.prototype.slice.call(doc.querySelectorAll('.island b'));
    var floor = parseFloat(getComputedStyle(doc.documentElement).getPropertyValue('--z-nav-label-min-size'));
    function set(px) { labels.forEach(function (b) { b.style.fontSize = px ? px + 'px' : ''; }); }
    set(0);
    if (!labels.length) return;
    var size = parseFloat(getComputedStyle(labels[0]).fontSize);
    while (size > floor && labels.some(function (b) { return b.offsetWidth > b.parentNode.clientWidth - 6; })) set(size -= 0.5);
  }
  /* the embedded site ends where the island begins */
  function frame() {
    var box = doc.querySelector('.embed');
    if (box) box.style.bottom = (root.innerHeight - doc.getElementById('island').getBoundingClientRect().top + 4) + 'px';
  }
  function offline() {
    var n = doc.querySelector('[data-offline]');
    if (n) n.hidden = root.navigator.onLine;
  }
  function draw() {
    var Z = root.ZIRKUS, icons = root.ZICONS, page = doc.body.getAttribute('data-page');
    var env = { tauri: !!root.__TAURI__, android: !!root.__TAURI__ || /Android/i.test(root.navigator.userAgent) };
    var r = render(Z, icons, env, page, new URLSearchParams(root.location.search).get('p'), root.location.hash.slice(1));
    doc.body.className = r.strip ? 'has-tabs' : '';
    doc.getElementById('top').innerHTML = firstRow(Z, icons, r.section, r.leaf) + r.strip;
    doc.getElementById('main').innerHTML = r.body;
    doc.getElementById('island').innerHTML = island(Z, icons, r.lit);
    fit();
    frame();
    offline();
  }
  doc.addEventListener('click', function (e) {
    var menu = doc.getElementById('menu');
    if (e.target.closest('#url')) { menu.hidden = !menu.hidden; return; }
    if (menu && !e.target.closest('#menu')) menu.hidden = true;
    var a = e.target.closest('a[href]');
    if (a && /^(https?|intent):/.test(a.getAttribute('href'))) { e.preventDefault(); open(a.getAttribute('href')); }
  });
  root.addEventListener('hashchange', draw);
  root.addEventListener('resize', function () { fit(); frame(); });
  root.addEventListener('online', offline);
  root.addEventListener('offline', offline);
  /* on the phone, Home loads each site once out of sight, so its offline copy exists before it is first opened */
  root.addEventListener('load', function () {
    var Z = root.ZIRKUS;
    if (!root.__TAURI__ || !Z.nav.prefetch_embeds || doc.body.getAttribute('data-page') !== 'home') return;
    Z.nav.sections.forEach(function (s) {
      if (!s.url) return;
      var f = doc.createElement('iframe');
      f.hidden = true;
      f.src = s.url;
      doc.body.appendChild(f);
    });
  });
  doc.addEventListener('DOMContentLoaded', draw);
})(typeof window !== 'undefined' ? window : globalThis);
