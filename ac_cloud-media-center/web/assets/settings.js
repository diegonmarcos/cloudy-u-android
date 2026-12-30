/* cloud-media-center — Settings (#2484): the parents Profile || Apps Configs, Default Configs | Source, UI and their
 * pages, all inline. Profile and the app's own Configs are drawn by configs.js; the Default pages, Source and UI here
 * carry the texts of libs:ui-nav-bars (FleetDefaultPages, FleetSource, FleetUi, FleetSettings).
 * The renderers are pure so test/test-media-center-shell.sh drives them under node. */
(function (root) {
  'use strict';
  var Shell = root.CmcShell || (typeof require === 'function' ? require('./shell.js') : null);
  var NAV = Shell.NAV, esc = Shell.esc;
  var NATIVE_PAGES = ['notifications', 'agents', 'cache', 'logcat', 'xray', 'remote'];

  function by(list, id) { return list.filter(function (x) { return x.id === id; })[0]; }
  function card(title, body, state) { return '<section class="cfg__sec"><h3>' + esc(title) + (state ? ' <small>' + esc(state) + '</small>' : '') + '</h3>' + body + '</section>'; }
  function kv(k, v) { return '<div class="cfg__kv"><b>' + esc(k) + '</b><span>' + esc(v) + '</span></div>'; }
  function note(t) { return '<p class="cfg__note">' + esc(t) + '</p>'; }
  function btn(attr, label, on) { return '<button type="button" class="' + (on ? 'subchip' : 'btn') + '" ' + attr + (on ? ' aria-pressed="true"' : '') + '>' + esc(label) + '</button>'; }

  /* #apps/music → {parent, sub}; a Configs tab name alone (#movies) goes to the parent that holds it */
  function route(hash) {
    var h = String(hash || '').replace(/^#/, '').split('/'), parent = h[0], sub = h[1] || '';
    if (!by(NAV.settings, parent)) {
      sub = parent;
      parent = by(NAV.apps, sub) ? 'apps' : by(Shell.children('defaults'), sub) ? 'defaults' : 'profile';
      if (parent === 'profile') sub = '';
    }
    var list = Shell.children(parent);
    return { parent: parent, sub: list.length ? (by(list, sub) || list[0]).id : '' };
  }
  function parentsHtml(current) {
    return NAV.settings.map(function (s) {
      return (s.before ? '<i>' + esc(s.before) + '</i>' : '') + '<button type="button" role="tab" data-parent="' + s.id + '" aria-selected="' + (s.id === current) + '"><span>' +
        Shell.icon(s.icon) + '</span>' + esc(s.label) + '</button>';
    }).join('');
  }
  function chipsHtml(parent, sub) {
    function chip(p) {
      return '<button class="chip" data-chip="' + p.id + '"' + (NATIVE_PAGES.indexOf(p.id) >= 0 ? ' data-native' : '') + ' aria-pressed="' + (p.id === sub) + '">' + esc(p.label) + '</button>';
    }
    if (parent === 'apps') return NAV.apps.map(chip).join('');
    if (parent !== 'defaults') return '';
    return NAV.defaults.map(function (g, i) { return (i ? '<span class="chipsep" aria-hidden="true"></span>' : '') + '<span class="chipgroup">' + esc(g.label) + '</span>' + g.pages.map(chip).join(''); }).join('');
  }

  /* ── Default pages ───────────────────────────────────────────────────── */
  function fleetRow(env, id) {
    var n = NAV.native;
    return Shell.nativeRow(env, 'Open the full page on this phone', n.fleetconfigs_action, NAV.build.package, 'S.fleet_configs_page=' + id + ';B.fleet_configs_dark=true;');
  }
  /* ctx: {env, about: media-sources app_pages, backends, installed, release: {state, date, error}, health, webBytes} */
  function defaultPage(id, ctx) {
    var b = NAV.build, pg = ctx.about || { perms: [], about: [] }, rel = ctx.release || {};
    var channel = b.repo + ' @ ' + b.tag;
    if (id === 'privacy') return card('What it does with data', (pg.about || []).length ? pg.about.map(note).join('') : note('Not available: the app declares no privacy text.')) +
      card('Permissions declared', (pg.perms || []).length ? pg.perms.map(function (p) { return kv(p.name, p.why); }).join('') : note('None declared.')) +
      card('Permissions now', note('Not available on a web page: the grants are read by the full page on the phone.') + fleetRow(ctx.env, id)) +
      card('Where data is sent', (ctx.backends || []).length ? ctx.backends.map(function (x) { return kv(x.id, x.label); }).join('') : note('No backend declared.')) +
      card('Fleet sign-in', note('Not available: this library has no source for the sign-in state.'));
    if (id === 'update') return card('Update', kv('Channel', channel) + kv('Installed', ctx.installed || b.version) +
      (rel.error ? kv('Release check', rel.error) : rel.date ? kv('Latest', rel.date) : note(rel.state === 'reading' ? 'Checking the Cloud Store release…' : 'Not checked yet.')) +
      btn('data-release-check', 'Check for updates') + '<a class="btn" data-ext href="https://github.com/' + esc(b.repo) + '/releases/tag/' + esc(b.tag) + '">Release notes</a>' + note('Cloud Store installs the update from the signed APK CI publishes on this app\'s release; nothing is downloaded here.') + fleetRow(ctx.env, id));
    if (id === 'health') return card('Fleet link', note('Not available: no backend with a mesh address is declared.') + kv('Public route', 'not available: the declaration carries the mesh address only')) +
      card('Last errors', rel.error ? kv('Release check', rel.error) : note('None seen by this page. Crash reports are not available here: no source is declared.')) + fleetRow(ctx.env, id);
    if (id === 'storage') return card('This app', kv('Web storage', ctx.webBytes == null ? 'not available' : ctx.webBytes + ' B') + fleetRow(ctx.env, id)) +
      card('Per store', b.stores.length ? b.stores.map(function (s) { return kv(s.label, 'size not readable from the web page  ·  ' + s.path); }).join('') : note('The app declares no store.'));
    if (id === 'backup') return card('Declared stores', note('No store declared in fleet-config.json.')) +
      card('Export and import', note('Not available in this app: the fleet backup path is read by the fleet\'s trusted apps, not from this page. Data export writes this app\'s data to a file.') + fleetRow(ctx.env, id));
    if (id === 'export') return card('Data export', note('The web page writes no file; the full page on the phone writes this app\'s data to one.') + fleetRow(ctx.env, id));
    var page = by(Shell.children('defaults'), id);
    return card(page.label, note(page.label + ' is drawn by the fleet\'s shared page on the phone.') + fleetRow(ctx.env, id));
  }

  /* ── Source (FleetSource.kt) ─────────────────────────────────────────── */
  function archOf(text) { return /arm|aarch64/i.test(text) ? 'Arm' : /x86|amd64|x64|i686/i.test(text) ? 'X86' : null; }
  function hostOf(env, platform, ua) {
    var os = !env.tauri ? 'Browser' : /Android/i.test(ua) ? 'Android' : 'Linux', arch = archOf(platform || '') || archOf(ua || '');
    return { os: os, arch: arch, label: os === 'Browser' ? 'Browser Wasm' : os + ' ' + (arch || 'unknown arch') };
  }
  function options() {
    var out = [];
    NAV.choices.kinds.forEach(function (k) {
      var web = k.id.indexOf('html-') === 0;
      (web ? [null] : NAV.choices.archs).forEach(function (a) { out.push({ kind: k.id, web: web, arch: a, key: k.id + (a ? '_' + a.toLowerCase() : ''), label: k.label + (a ? ' ' + a : '') }); });
    });
    return out;
  }
  /* this app's published assets among the release's (publishedBuilds); the declared web zip is static pages, so Html-Js */
  function published(release) {
    var out = {}, names = (release.assets || []).map(function (a) { return a.name; });
    (release.assets || []).forEach(function (a) {
      var key = NAV.build.apks[a.name] ? 'bin-apk_' + NAV.build.apks[a.name].toLowerCase() : a.name === NAV.build.html_js ? 'html-js' : null;
      if (key) out[key] = { name: a.name, url: a.browser_download_url, date: String(a.updated_at || '').slice(0, 10), sidecar: names.indexOf(a.name + '.source') >= 0, sha: '', version: '' };
    });
    return out;
  }
  function incompatibleReason(host, o) {
    if (o.web) return null;
    var os = o.kind === 'bin-apk' ? 'Android' : 'Linux';
    if (host.os !== os) return (os === 'Android' ? 'An APK is an Android package' : 'A .deb is a Linux package') + '; this is ' + host.label + '.';
    if (host.arch !== o.arch) return 'Built for ' + o.arch + '; this device is ' + (host.arch || 'unknown') + '.';
    return null;
  }
  /* this app has no embedded web shell: inside the installed app a web build cannot be run */
  function unavailableReason(host, o, pub) {
    return incompatibleReason(host, o) || (!pub ? 'Not published in this app\'s release.' :
      o.web && host.os !== 'Browser' ? 'Published; running it inside the app needs the embedded web shell, not in this build.' : null);
  }
  /* st: {host, installed, published: map|null, read: listed|commits|versions, error} */
  function sourcePage(st) {
    var b = NAV.build;
    return card('This platform', kv('Installed build', st.installed || b.version) + kv('Release', b.repo + ' @ ' + b.tag) +
      (st.error ? note(st.error) : st.published ? '' : note('Reading the release…')) + btn('data-source-refresh', 'Refresh'), st.host.label) +
      options().map(function (o) {
        var p = st.published && st.published[o.key], reason = unavailableReason(st.host, o, p), body = '';
        if (p) body = kv('Published', p.date || 'date unknown') +
          kv('Source commit', p.sha ? p.sha.slice(0, 12) : !p.sidecar ? 'no .source sidecar' : st.read === 'listed' ? 'reading…' : 'could not read .source') +
          kv('Asset', p.name) + kv('Version', p.version || (st.read !== 'versions' ? 'reading…' : p.sha ? 'could not read build.json' : 'unknown without the commit'));
        else if (st.published) body = note('Not published.');
        if (reason && (p || incompatibleReason(st.host, o))) body += note(reason);
        var selected = !o.web && !incompatibleReason(st.host, o);
        if (selected && st.host.os === 'Android') body += '<p class="cfg__sel">Selected</p>';
        return '<div data-build="' + o.key + '" data-state="' + (reason ? 'unavailable' : 'running') + '">' + card(o.label, body, reason ? 'Unavailable' : 'Running') + '</div>';
      }).join('');
  }

  /* ── UI and inherited values (FleetUi.kt, FleetSettings.kt) ──────────── */
  function uiPage(prefs) {
    var c = NAV.choices, view = Shell.resolveView(prefs).value, place = Shell.resolvePlacement(prefs).value, theme = Shell.resolveTheme(prefs).value;
    function pick(key, list, now) {
      return '<div class="cfg__subs">' + list.map(function (x) { return btn('data-ui="' + key + '" data-value="' + x.id + '"', x.label, x.id === now.id); }).join('') + '</div>';
    }
    return card('View mode', pick('view_mode', c.views, view) + note('Phone keeps the bar at the bottom; Tablet puts an icon rail on the left; Desktop a labelled side bar.'), view.label) +
      card('Navigation bar placement', pick('nav_placement', c.placements, place), place.label) +
      card('Theme', pick('theme', c.themes, theme) + note('Screens that follow the system theme change; a screen the app always draws dark stays dark.'), theme.label);
  }
  function inherited(prefs) {
    function row(key, label, r) { return card(label, kv('Effective', r.value.label) + (r.origin === 'This app' ? btn('data-inherit="' + key + '"', 'Use default') : ''), r.origin); }
    return row('theme', 'Theme', Shell.resolveTheme(prefs)) + row('view_mode', 'View mode', Shell.resolveView(prefs)) +
      row('nav_placement', 'Navigation bar placement', Shell.resolvePlacement(prefs)) + row('build', 'Build', { value: { label: 'Bin-Apk' }, origin: 'Fleet default' });
  }

  var api = { route: route, parentsHtml: parentsHtml, chipsHtml: chipsHtml, defaultPage: defaultPage, hostOf: hostOf, options: options, published: published,
    incompatibleReason: incompatibleReason, unavailableReason: unavailableReason, sourcePage: sourcePage, uiPage: uiPage, inherited: inherited };

  /* ── browser half ────────────────────────────────────────────────────── */
  function boot() {
    var doc = root.document;
    if (doc.body.getAttribute('data-page') !== 'settings') return;
    var main = doc.querySelector('main'), chips = doc.querySelector('.chips'), parents = doc.querySelector('.parents');
    var configs = root.CmcConfig.mountConfigs(doc), profile = root.CmcConfig.mountProfile(doc);
    var at = route(root.location.hash), inh = false, env = Shell.environment();
    var st = { host: hostOf(env, root.navigator.platform, root.navigator.userAgent), installed: '', published: null, read: 'listed', error: '' };
    var ctx = { env: env, about: null, backends: [], installed: '', release: {} };
    var releaseUrl = 'https://api.github.com/repos/' + NAV.build.repo + '/releases/tags/' + NAV.build.tag;

    function webBytes() {
      try { var s = root.localStorage, n = 0, i; for (i = 0; i < s.length; i++) n += s.key(i).length + String(s.getItem(s.key(i))).length; return n * 2; } catch (e) { return null; }
    }
    function drawn() {
      if (at.parent === 'source') main.innerHTML = '<div class="cfg">' + sourcePage(st) + '</div>';
      else if (at.parent === 'ui') main.innerHTML = '<div class="cfg">' + uiPage(Shell.loadPrefs()) + '</div>';
      else if (at.parent === 'defaults' && inh) main.innerHTML = '<div class="cfg">' + btn('data-inherited', 'Default pages') + inherited(Shell.loadPrefs()) + '</div>';
      else if (at.parent === 'defaults' && !configs.holds(at.sub)) {
        ctx.webBytes = webBytes(); ctx.installed = st.installed;
        main.innerHTML = '<div class="cfg">' + btn('data-inherited', 'Inherited values') + defaultPage(at.sub, ctx) + '</div>';
      }
    }
    function show() {
      parents.innerHTML = parentsHtml(at.parent);
      chips.innerHTML = chipsHtml(at.parent, at.sub);
      chips.hidden = !chips.innerHTML;
      Shell.frame(doc, at.parent, at.sub);
      var shared = at.parent === 'apps' || (at.parent === 'defaults' && !inh && configs.holds(at.sub));
      if (shared) configs.show(at.sub, at.parent === 'defaults' ? btn('data-inherited', 'Inherited values') + (at.sub === 'general' || at.sub === 'perms' || at.sub === 'about' ? fleetRow(env, at.sub) : '') : '');
      else configs.hide();
      if (at.parent === 'profile') profile.show(); else profile.hide();
      drawn();
      if (at.parent === 'source' && !st.published && !st.error) readRelease();
    }
    function go(parent, sub) {
      at = route('#' + parent + (sub ? '/' + sub : '')); inh = false;
      root.history.replaceState(null, '', '#' + at.parent + (at.sub ? '/' + at.sub : ''));
      show();
      root.scrollTo(0, 0);
    }
    function text(u) { return root.fetch(u).then(function (r) { if (!r.ok) throw new Error('HTTP ' + r.status); return r.text(); }); }
    function readRelease() {
      st.error = ''; ctx.release = { state: 'reading' };
      return text(releaseUrl).then(function (body) {
        st.published = published(JSON.parse(body)); st.read = 'listed';
        var apk = st.published['bin-apk_' + String(st.host.arch || 'Arm').toLowerCase()];
        ctx.release = apk ? { date: apk.date } : { error: 'No published build found.' };
        drawn();
        var keys = Object.keys(st.published);
        return Promise.all(keys.map(function (k) {
          var p = st.published[k];
          return p.sidecar ? text(p.url + '.source').then(function (t) { p.sha = (/[0-9a-f]{40}/.exec(t) || [''])[0]; }, function () {}) : null;
        })).then(function () {
          st.read = 'commits'; drawn();
          return Promise.all(keys.map(function (k) {
            var p = st.published[k];
            return p.sha ? text('https://raw.githubusercontent.com/' + NAV.build.repo + '/' + p.sha + '/' + NAV.build.app_dir + '/build.json')
              .then(function (t) { p.version = ((JSON.parse(t).android) || {}).version_name || ''; }, function () {}) : null;
          })).then(function () { st.read = 'versions'; drawn(); });
        });
      }).catch(function (e) { st.error = 'Could not read the release: ' + e.message; ctx.release = { error: st.error }; drawn(); });
    }

    parents.addEventListener('click', function (e) { var b = e.target.closest('[data-parent]'); if (b) go(b.getAttribute('data-parent')); });
    chips.addEventListener('click', function (e) {
      var b = e.target.closest('.chip'); if (!b) return;
      go(at.parent, b.getAttribute('data-chip'));
      if (b.hasAttribute('data-native')) configs.openNative(b.getAttribute('data-chip'));
    });
    main.addEventListener('click', function (e) {
      var t = e.target;
      var ui = t.closest('[data-ui]'); if (ui) { Shell.setPref(ui.getAttribute('data-ui'), ui.getAttribute('data-value')); Shell.apply(doc); drawn(); return; }
      var un = t.closest('[data-inherit]'); if (un) { Shell.setPref(un.getAttribute('data-inherit'), null); Shell.apply(doc); drawn(); return; }
      if (t.closest('[data-inherited]')) { inh = !inh; show(); return; }
      if (t.closest('[data-source-refresh]')) { st.published = null; drawn(); readRelease(); return; }
      if (t.closest('[data-release-check]')) { readRelease(); drawn(); }
    });
    root.addEventListener('hashchange', function () { at = route(root.location.hash); inh = false; show(); });
    var t = root.__TAURI__;
    if (t && t.app && t.app.getVersion) t.app.getVersion().then(function (v) { st.installed = v; drawn(); }, function () {});
    root.fetch('../data/media-sources.json').then(function (r) { return r.json(); }).then(function (j) {
      ctx.about = j.app_pages;
      ctx.backends = Object.keys(j.backends || {}).map(function (k) { return { id: k, label: j.backends[k].label }; });
      drawn();
    }).catch(function () {});
    show();
  }

  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else { root.CmcSettings = api; if (root.document) root.document.addEventListener('DOMContentLoaded', boot); }
})(typeof window !== 'undefined' ? window : this);
