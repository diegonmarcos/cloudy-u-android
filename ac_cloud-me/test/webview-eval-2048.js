#!/usr/bin/env node
/* #2048 the vCard page as the Cloud Me WebView holds it, over Chrome DevTools (adb forward tcp:PORT localabstract:webview_devtools_remote_<pid>).
 * Usage: webview-eval-2048.js PORT URL_MATCH
 * For EVERY page target whose URL matches: one JSON line {target, url, readyState, vcardChildren, vcardText, noscriptShown, scripts,
 * resources (name, initiatorType, transferSize, encodedBodySize, responseStatus), log (the DevTools Log domain: failed loads, blocked scripts,
 * console errors, replayed from before the attach)}. Exit 2 when no target matches. Node 22 global WebSocket and fetch, no dependencies. */
const [port, match] = process.argv.slice(2);
const EXPR = `(() => { const v = document.getElementById('vcard'); return JSON.stringify({ url: location.href, readyState: document.readyState,
  vcardChildren: v ? v.children.length : -1, vcardText: v ? v.innerText.slice(0, 120) : null,
  hasFace: !!document.querySelector('#vcard .vc-face, #vcard [class*=face]') || document.querySelectorAll('.qr-grid .qr-thumb img.qr-image').length >= 3,   // #2048 QR Codes: the thumbnail grid is drawn
  scripts: [...document.scripts].map(s => s.src || 'inline'),
  resources: performance.getEntriesByType('resource').map(r => ({ name: r.name.replace(/^https?:\\/\\/[^/]+/, ''), type: r.initiatorType,
    transfer: r.transferSize, body: r.encodedBodySize, decoded: r.decodedBodySize, status: r.responseStatus })) }); })()`;
(async () => {
  const targets = await (await fetch(`http://127.0.0.1:${port}/json`)).json();
  const re = new RegExp(match);
  const ts = targets.filter(x => x.type === 'page' && re.test(x.url));
  if (!ts.length) { console.error('no target for ' + match + ' among ' + targets.map(x => x.url).join(' ')); process.exit(2); }
  for (const t of ts) {
    const ws = new WebSocket(t.webSocketDebuggerUrl);
    await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });
    let id = 0; const pend = new Map(); const log = [];
    ws.onmessage = m => { const d = JSON.parse(m.data);
      if (d.method === 'Log.entryAdded') log.push(`${d.params.entry.level} ${d.params.entry.source}: ${d.params.entry.text} ${d.params.entry.url || ''}`.slice(0, 300));
      if (d.id && pend.has(d.id)) { pend.get(d.id)(d); pend.delete(d.id); } };
    const call = (method, params = {}) => new Promise(res => { const i = ++id; pend.set(i, res); ws.send(JSON.stringify({ id: i, method, params })); });
    await call('Log.enable'); await new Promise(r => setTimeout(r, 500));
    const v = (await call('Runtime.evaluate', { expression: EXPR, returnByValue: true })).result.result.value;
    const o = JSON.parse(v || '{}'); o.target = t.id; o.log = log;
    console.log(JSON.stringify(o));
    ws.close();
  }
  process.exit(0);
})().catch(e => { console.error(String(e)); process.exit(3); });
