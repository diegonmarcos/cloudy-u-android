#!/usr/bin/env python3
"""Phone > WebApps (#2148): fetch each web app's OWN icon at build-prep time and commit it as an asset.

For every app of data/phone-webapps.json with a url: read the site's HTML, take the largest declared icon (apple-touch-icon, then
`<link rel=icon>` with the biggest `sizes`), and fall back to Google's favicon service (which serves the site's own favicon/touch icon as
a PNG, 128 px) when the page declares none or is unreachable. Only PNG/JPEG/WebP/GIF bytes are accepted (Android decodes them without
help). Output: app/src/main/assets/webapp-icons/<pkg>.png and data/phone-webapp-icons.json (per app: file, source URL, licence note).
An app with no icon found gets NO entry: the app draws a letter tile for it, never a shared globe. Standard library only.
Usage: python3 data/fetch-phone-webapp-icons.py   (rerun when phone-webapps.json changes; offline reruns keep committed icons)
"""
import json, os, re, sys, urllib.request, urllib.parse
from concurrent.futures import ThreadPoolExecutor

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "app", "src", "main", "assets", "webapp-icons")
UA = "Mozilla/5.0 (Linux; Android 14) CloudSuperApp-icon-fetch/1"
LICENCE = "Trademark/logo of the site's owner, used only to identify the link to that site; not relicensed."
MAGIC = (b"\x89PNG", b"\xff\xd8\xff", b"RIFF", b"GIF8")

def get(url, limit=1_500_000):
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "*/*"})
    with urllib.request.urlopen(req, timeout=12) as r:
        return r.read(limit), r.geturl()

def candidates(url):
    try:
        html, final = get(url, 400_000)
        html = html.decode("utf-8", "replace")
    except Exception:
        return []
    out = []
    for m in re.finditer(r"<link\b[^>]*>", html, re.I):
        tag = m.group(0)
        rel = re.search(r'rel=["\']([^"\']+)["\']', tag, re.I); href = re.search(r'href=["\']([^"\']+)["\']', tag, re.I)
        if not rel or not href or "icon" not in rel.group(1).lower() or "mask" in rel.group(1).lower(): continue
        sz = re.search(r'sizes=["\'](\d+)x(\d+)', tag, re.I)
        size = int(sz.group(1)) if sz else (180 if "apple" in rel.group(1).lower() else 0)
        out.append((size, urllib.parse.urljoin(final, href.group(1))))
    out.sort(key=lambda x: -x[0])
    return [u for _, u in out if not u.lower().split("?")[0].endswith((".ico", ".svg"))]

def px(b):
    import struct
    return max(struct.unpack(">II", b[16:24])) if b[:4] == b"\x89PNG" else 64   # JPEG/WebP/GIF: assume usable

def fetch(app):
    """The first source of at least 64 px; else the largest smaller one. Returns (pkg, bytes, source)."""
    pkg, url = app["pkg"], app["url"]
    host = urllib.parse.urlparse(url)
    svc = lambda u, n: "https://t0.gstatic.com/faviconV2?client=SOCIAL&type=FAVICON&fallback_opts=TYPE,SIZE,URL&size=%d&url=%s" % (n, urllib.parse.quote(u, safe=""))
    srcs = candidates(url)[:3] + [svc(url, 256), svc(url, 128), svc("%s://%s/" % (host.scheme, host.netloc), 256)]
    best = (0, None, None)
    for s in srcs:
        try:
            b, _ = get(s)
        except Exception:
            continue
        if len(b) > 200 and b.startswith(MAGIC):
            n = px(b)
            if n >= 64: return pkg, b, s
            if n > best[0]: best = (n, b, s)
    return pkg, best[1], best[2]

def main():
    d = json.load(open(os.path.join(HERE, "phone-webapps.json")))
    apps = [a for g in d["groups"] for a in g["apps"] if a.get("url")]
    os.makedirs(OUT, exist_ok=True)
    mf_path = os.path.join(HERE, "phone-webapp-icons.json")
    icons = {}
    import hashlib, collections
    with ThreadPoolExecutor(8) as ex:
        res = list(ex.map(fetch, apps))
    # the favicon service answers an unknown site with ONE generic globe: an image shared by several apps is that globe, not an icon
    seen = collections.Counter(hashlib.md5(b).hexdigest() for _, b, _ in res if b)
    for pkg, b, src in res:
        if b and seen[hashlib.md5(b).hexdigest()] > 1: b = None
        f = os.path.join(OUT, pkg + ".png")
        if b: open(f, "wb").write(b); icons[pkg] = {"file": pkg + ".png", "source": src, "licence": LICENCE}
        else:
            if os.path.exists(f): os.remove(f)
            print("NO ICON (letter tile):", pkg, file=sys.stderr)
    json.dump({"_doc": "Phone > WebApps icons (#2148), written by data/fetch-phone-webapp-icons.py: one asset per web app (assets/webapp-icons/<pkg>.png), its source URL and a licence note. An app with no entry draws a letter tile.", "icons": icons},
              open(mf_path, "w"), indent=1, ensure_ascii=False)
    print(len(icons), "icons of", len(apps), "apps")

main()
