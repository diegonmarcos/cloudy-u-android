// #2510 the web build offline: this page's own files are kept as they load (network first, so online nothing changes).
// A world in a frame is another origin: no service worker of this page sees its requests.
const CACHE = 'cg-omniverse';
self.addEventListener('fetch', (e) => {
  const r = e.request;
  if (r.method !== 'GET' || new URL(r.url).origin !== self.location.origin || r.headers.has('range')) return;
  e.respondWith(fetch(r).then((res) => {
    if (res.status === 200) { const copy = res.clone(); e.waitUntil(caches.open(CACHE).then((c) => c.put(r, copy))); }
    return res;
  }).catch(() => caches.match(r).then((hit) => hit || Response.error())));
});
