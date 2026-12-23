#!/usr/bin/env node
/* #1980 evaluate inside a Cloud Me page WebView over Chrome DevTools (adb forward tcp:PORT localabstract:webview_devtools_remote_<pid>).
 * Usage: webview-eval-1980.js PORT URL_MATCH (count | fullscroll | scrollto FRACTION | pageinfo | collections)
 *   URL_MATCH: a regular expression the page URL must match (the WebView of the page under test).
 *   count     -> JSON {url, total, broken, pending, placeholders, placeholdersDeclaredDead, videoAsImg, scrollHeight}
 *                placeholders = swaps to the inline placeholder of an image whose source the page DATA does not declare dead (#1980 thumb_status dead-*): an undeclared swap fails the walk
 *                broken = [...document.images].filter(i=>i.complete&&i.naturalWidth===0).length   (the done-criterion)
 *                pending = images not yet loaded (!complete with a source)
 *                pendingVisible = pending images that are RENDERED (checkVisibility: no display:none / hidden ancestor): after a full
 *                scroll every one of them was in view, so a pending one is a blank the user sees (#1980, 2026-12-09); sample = 5 of them
 *   fullscroll-> scrolls the whole page (window and nested scrollers) in steps of 80% of the viewport (at most a whole screen, never a gap) so every lazy image loads;
 *                the end is reached only when the height has not grown for 5 s there (a feed appends its next batch after its end came into view); then prints count
 *   scrollto  -> scrollTo(fraction of the scroll height), prints the scroll offset
 * Exit 2 when no target matches. Node 22 global WebSocket and fetch, no dependencies. */
const [port, match, cmd, arg] = process.argv.slice(2);
const COUNT = `(() => { const DEAD = new Set(); (function w(o, d) { if (!o || typeof o !== 'object' || d > 12) return; if (typeof o.thumb_status === 'string' && o.thumb_status.indexOf('dead') === 0 && o.thumbnail) DEAD.add(o.thumbnail); for (const k in o) w(o[k], d + 1); })(window.PORTAL_DATA, 0);
  const im = [...document.images]; return JSON.stringify({ url: location.href, total: im.length,
  broken: im.filter(i => i.complete && i.naturalWidth === 0).length,
  pending: im.filter(i => !i.complete && (i.currentSrc || i.getAttribute('src'))).length,
  pendingVisible: im.filter(i => !i.complete && (i.currentSrc || i.getAttribute('src')) && (i.checkVisibility ? i.checkVisibility({ visibilityProperty: true }) : i.offsetParent !== null)).length,
  pendingVisibleSample: im.filter(i => !i.complete && (i.currentSrc || i.getAttribute('src')) && (i.checkVisibility ? i.checkVisibility({ visibilityProperty: true }) : i.offsetParent !== null)).slice(0, 5).map(i => (i.currentSrc || i.getAttribute('src')).slice(-80) + ' loading=' + i.loading + ' box=' + Math.round(i.getBoundingClientRect().width) + 'x' + Math.round(i.getBoundingClientRect().height) + ' doc=' + Math.max(document.body.scrollHeight, document.documentElement.scrollHeight) + ' sy=' + Math.round(window.scrollY) + ' ih=' + window.innerHeight + ' at=' + Math.round(i.getBoundingClientRect().left) + ',' + Math.round(i.getBoundingClientRect().top) + ' ' + (() => { const o = []; for (let e = i.parentElement; e && o.length < 4; e = e.parentElement) { const c = getComputedStyle(e); o.push(e.tagName.toLowerCase() + (e.className ? '.' + String(e.className).split(' ')[0] : '') + '[ox=' + c.overflowX + ',sw=' + e.scrollWidth + '/' + e.clientWidth + ',disp=' + c.display + ']'); } return o.join('<'); })()),
  placeholders: im.filter(i => i.getAttribute('data-fb') === 'done' && !DEAD.has(i.getAttribute('data-fb-src'))).length,
  settleMs: window.__settleMs, settleLeft: window.__settleLeft,
  placeholdersDeclaredDead: im.filter(i => i.getAttribute('data-fb') === 'done' && DEAD.has(i.getAttribute('data-fb-src'))).length,
  placeholderSample: im.filter(i => i.getAttribute('data-fb') === 'done' && !DEAD.has(i.getAttribute('data-fb-src'))).slice(0, 5).map(i => (i.getAttribute('data-fb-src') || i.getAttribute('data-orig-src') || i.getAttribute('src') || '').slice(0, 160) + ' alt=' + (i.alt || '').slice(0, 40)),
  videoAsImg: im.filter(i => /\\.(mp4|webm|mov)(\\?|$)/i.test(i.currentSrc || i.src)).length,
  scrollHeight: Math.max(document.body.scrollHeight, document.documentElement.scrollHeight) }); })()`;
const SCROLL = `(async () => { let scs = [], scAt = -1; const sc = (n) => { if (n - scAt >= 8 || scAt < 0) { scs = [...document.querySelectorAll('*')].filter(e => e.scrollHeight > e.clientHeight + 50 && /(auto|scroll)/.test(getComputedStyle(e).overflowY)); scAt = n; } return scs; };
  const h = (n) => Math.max(document.body.scrollHeight, ...sc(n).map(e => e.scrollHeight));
  /* the page WebView of the walk is only ~280 px tall (run 51176940188: ih=280): a 400 px step skipped a whole 200 px post between two frames, so the step is 80% of the viewport; the scroller list is rebuilt every 8 steps, not every step (a computed-style pass over the whole DOM per step made the 240 s evaluation time out, run 51180437935) */
  const STEP = Math.max(60, Math.floor(window.innerHeight * 0.8)); let n = 0;
  /* #1980 the facebook feed appends 20 posts when its end comes into view, from an IntersectionObserver callback that on a cold open (the app's fill job busy) runs late: the loop ended at the old height and the appended posts' lazy images were never scrolled to (run 51215961114: 56 images, 28 "pending", none of them requested) */
  for (let y = 0; ;) {
    for (; y < Math.min(h(n), 120000); y += STEP, n++) { window.scrollTo(0, y); sc(n).forEach(e => { e.scrollTop = y; }); await new Promise(r => setTimeout(r, 120)); }
    const end = h(n);
    for (let t = 0; t < 5000 && h(n) <= end; t += 500) await new Promise(r => setTimeout(r, 500));
    if (h(n) <= end || end >= 120000) break;
  }
  /* #1980 (2026-12-09) horizontal rows (story strips, carousels) too: a lazy image off to the side loads only when its row is swiped */
  const hx = () => [...document.querySelectorAll('*')].filter(e => e.scrollWidth > e.clientWidth + 50 && /(auto|scroll)/.test(getComputedStyle(e).overflowX));
  for (const e of hx()) { e.scrollIntoView({ block: 'center' }); for (let x = 0; x < Math.min(e.scrollWidth, 60000); x += 300) { e.scrollLeft = x; await new Promise(r => setTimeout(r, 80)); } }
  await new Promise(r => setTimeout(r, 4000));
  /* the lazy images the scroll reached are still loading when the scroll ends (a warm open replays them from the app cache one by one): wait until none that is rendered is pending, up to 60 s, and report how long it took, so a slow settle and an image that never loads are told apart (face0 warm, run 51207386926: 28 pending at the count) */
  const pendingNow = () => [...document.images].filter(i => !i.complete && (i.currentSrc || i.getAttribute('src')) && (i.checkVisibility ? i.checkVisibility({ visibilityProperty: true }) : i.offsetParent !== null)).length;
  const t1 = Date.now(); let left = pendingNow();
  while (left > 0 && Date.now() - t1 < 60000) { await new Promise(r => setTimeout(r, 1000)); left = pendingNow(); }
  window.__settleMs = Date.now() - t1; window.__settleLeft = left; return 'scrolled'; })()`;
(async () => {
  const targets = await (await fetch(`http://127.0.0.1:${port}/json`)).json();
  const re = new RegExp(match);
  const t = targets.filter(x => x.type === 'page' && re.test(x.url))[0];
  if (!t) { console.error('no target for ' + match + ' among ' + targets.map(x => x.url).join(' ')); process.exit(2); }
  const ws = new WebSocket(t.webSocketDebuggerUrl);
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
  let id = 0; const pend = new Map();
  ws.onmessage = m => { const d = JSON.parse(m.data); if (d.id && pend.has(d.id)) { pend.get(d.id)(d); pend.delete(d.id); } };
  const ev = (expr, awaitPromise = false) => new Promise(res => { const i = ++id; pend.set(i, res); ws.send(JSON.stringify({ id: i, method: 'Runtime.evaluate', params: { expression: expr, awaitPromise, returnByValue: true } })); });
  /* #1980 the walks reported 'no answer from the page WebView' with an empty eval.err: say WHICH way the answer was missing (socket closed mid-call, no reply
   * within the call's own budget, or a reply with an exception and no value) and what the reply was, then exit non-zero so the walk logs it */
  const t0 = Date.now(); let phase = 'start';
  const die = (code, why, extra) => { console.error(`EVAL_${why} cmd=${cmd} phase=${phase} after=${Date.now() - t0}ms target=${t.url}${extra ? ' ' + extra : ''}`); process.exit(code); };
  ws.onclose = () => die(5, 'WS_CLOSED', 'the page WebView or its render process went away during the call');
  const budget = setTimeout(() => die(6, 'NO_REPLY', 'no DevTools reply within 200 s'), 200000);
  const val = (r, what) => { phase = what; const v = r && r.result && r.result.result && r.result.result.value; if (v === undefined) die(4, 'NO_VALUE', 'reply=' + JSON.stringify(r).slice(0, 600)); return v; };
  let out;
  if (cmd === 'count') out = val(await ev(COUNT), 'count');
  else if (cmd === 'fullscroll') { phase = 'scroll'; const sr = await ev(SCROLL, true); if (sr && sr.result && sr.result.exceptionDetails) die(4, 'SCROLL_EXCEPTION', JSON.stringify(sr.result.exceptionDetails).slice(0, 600)); out = val(await ev(COUNT), 'count-after-scroll'); }
  else if (cmd === 'scrollto') out = (await ev(`(() => { const sc = [...document.querySelectorAll('*')].filter(e => e.scrollHeight > e.clientHeight + 50 && /(auto|scroll)/.test(getComputedStyle(e).overflowY)); const h = Math.max(document.body.scrollHeight, ...sc.map(e => e.scrollHeight)); const y = Math.round(h * ${Number(arg) || 0}); window.scrollTo(0, y); sc.forEach(e => { e.scrollTop = y; }); return String(y); })()`)).result.result.value;
  else if (cmd === 'collections') out = (await ev(require('fs').readFileSync(__dirname + '/collections-probe-1981.expr.js', 'utf8'), true)).result.result.value;   /* #1981: the Collections guard, the same expression Playwright runs on the site */
  else if (cmd === 'pageinfo') out = (await ev('location.href + " " + document.readyState')).result.result.value;
  clearTimeout(budget); ws.onclose = null; console.log(out);
  ws.close(); process.exit(0);
})().catch(e => { console.error(String(e)); process.exit(3); });
