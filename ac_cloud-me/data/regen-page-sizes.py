#!/usr/bin/env python3
"""
regen-page-sizes — the declared download size of every https page Cloud Me embeds (#2028).

WHAT  For every page the page cache covers (build.json::ui.lnktree_cache.sections -> ui.sections pages -> data/ui/<section>/.../<id>.json
      holding one `{"kind":"fragment","id":"web","url":"https://..."}` block) this measures what the app's background fill downloads for it:
      the page document, every file it names (script, link, img, source), what its stylesheets name, and EVERY media and asset URL its
      scripts and data files name (the archive photos and videos of a mySocials data file), following the same rules as
      LnktreeCache.kt (RefScan.html / css / scriptUrls / metaRefresh). A page-load-only measurement is not enough: one data file names
      about 1.1 GB of media no single page view loads.
OUT   data/web/page-sizes.json (an app asset, read by Configs > Cache & Data): per page the files and bytes, own host / other hosts,
      documents / assets, media and video counted; a file that could not be measured is listed with its reason and is never counted as 0.
RUN   in CI only (workflow me-page-sizes.yml, which commits the result):  python3 -I data/regen-page-sizes.py
      --check   no network: fails when a declared page has no entry, or an entry has neither bytes nor a recorded reason (the guard,
                run by test/test-page-sizes-2028.sh)
"""
import concurrent.futures as cf
import datetime
import json
import os
import re
import sys
import threading
import urllib.error
import urllib.parse
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.dirname(HERE)
OUT = os.path.join(HERE, "web", "page-sizes.json")
UA = "Mozilla/5.0 (Linux; Android 14) page-size-meter/1"
TIMEOUT = 40
TEXT_CAP = 32 * 1024 * 1024

TAG = re.compile(r"<(script|link|img|source)\b[^>]*>", re.I)
ATTR = re.compile(r"""\b(src|href|srcset)\s*=\s*(?:"([^"]*)"|'([^']*)')""", re.I)
REL = re.compile(r"""\brel\s*=\s*["']?([^"'>]*)""", re.I)
CSS_URL = re.compile(r"""url\(\s*['"]?([^'")]+)['"]?\s*\)|@import\s+['"]([^'"]+)['"]""", re.I)
ABS_URL = re.compile(r"""https?:(?:\\?/){2}(?:[^\s"'`<>()\\]|\\/)+?\.(?:jpe?g|png|webp|gif|svg|avif|ico|mp4|webm|m4v|mov|mp3|ogg|woff2?|ttf|css|m?js)(?:\?(?:[^\s"'`<>()\\]|\\/)*)?(?=[\s"'`<>()\\,;]|$)""", re.I)
META = re.compile(r"<meta\b[^>]*>", re.I)
META_REFRESH = re.compile(r"""http-equiv\s*=\s*["']?refresh""", re.I)
META_URL = re.compile(r"""content\s*=\s*["'][^"']*?url\s*=\s*['"]?([^"';\s>]+)""", re.I)
VIDEO_EXT = (".mp4", ".webm", ".m4v", ".mov")
IMAGE_EXT = (".jpg", ".jpeg", ".png", ".webp", ".gif", ".svg", ".avif")
TEXT_EXT = (".css", ".js", ".mjs", ".json", ".html", ".htm")


def declared_pages(app=APP):
    """[(page id, relative page file, url)] of every https page the cache covers, the URL as the app loads it (embed_query)."""
    b = json.load(open(os.path.join(app, "build.json"), encoding="utf-8"))
    c = b["ui"]["lnktree_cache"]
    sections = c.get("sections") or [c.get("section")]
    rules = (c.get("embed_query") or {}).get("rules") or []
    exclude = set(c.get("exclude_pages") or [])
    out = []

    def embed(u):
        for r in rules:
            if u.startswith(r["prefix"]):
                head, _, frag = u.partition("#")
                q = head.partition("?")[2]
                if any(p == r["param"] or p.startswith(r["param"] + "=") for p in q.split("&")):
                    return u
                return head + ("&" if "?" in head else "?") + r["param"] + "=" + r["value"] + (("#" + frag) if frag else "")
        return u

    def walk(pages, d):
        for p in pages:
            if p.get("pages"):
                walk(p["pages"], d + "/" + p["id"])
                continue
            rel = "data/ui/%s/%s.json" % (d, p["id"])
            f = os.path.join(app, rel)
            if not os.path.isfile(f) or p["id"] in exclude:
                continue
            try:
                s = json.load(open(f, encoding="utf-8"))
            except ValueError:
                continue
            if isinstance(s, list) and len(s) == 1 and isinstance(s[0], dict) and s[0].get("kind") == "fragment" and s[0].get("id") in ("web", "pers_hub") \
                    and not s[0].get("inject") and str(s[0].get("url", "")).startswith("https://"):
                out.append((p["id"], rel, embed(s[0]["url"])))

    for s in b["ui"]["sections"]:
        if s["id"] in sections:
            walk(s.get("pages") or [], s["id"])
    return out, c


def resolve(raw, base, cross=True):
    out, seen = [], set()
    b = urllib.parse.urlsplit(base)
    for r in raw:
        r = r.strip()
        if not r or r.startswith(("data:", "#", "javascript:")):
            continue
        try:
            u = urllib.parse.urlsplit(urllib.parse.urljoin(base, r.replace(" ", "%20")))
        except ValueError:
            continue
        if u.scheme not in ("http", "https") or not u.hostname or (not cross and u.netloc.lower() != b.netloc.lower()):
            continue
        x = urllib.parse.urlunsplit((u.scheme, u.netloc, u.path, u.query, ""))
        if x not in seen:
            seen.add(x)
            out.append(x)
    return out


def refs_html(text, base):
    raw = []
    for t in TAG.finditer(text):
        tag = t.group(0)
        if t.group(1).lower() == "link":
            rel = REL.search(tag)
            if not rel or not set(rel.group(1).lower().split()) & {"stylesheet", "icon", "preload", "modulepreload"}:
                continue
        for a in ATTR.finditer(tag):
            v = a.group(2) or a.group(3) or ""
            if a.group(1).lower() == "srcset":
                raw += [p.strip().split(" ")[0] for p in v.split(",")]
            else:
                raw.append(v)
    meta = [m.group(1) for t in META.findall(text) if META_REFRESH.search(t) for m in [META_URL.search(t)] if m]
    return resolve(raw + meta, base)


def refs_css(text, base):
    return resolve([m.group(1) or m.group(2) for m in CSS_URL.finditer(text)], base)


def refs_script(text, base):
    return resolve([m.group(0).replace("\\/", "/") for m in ABS_URL.finditer(text)], base)


def path_of(u):
    return urllib.parse.urlsplit(u).path.lower()


def is_video(u, mime=""):
    return mime.startswith("video/") or path_of(u).endswith(VIDEO_EXT)


def is_media(u, mime=""):
    return is_video(u, mime) or mime.startswith("image/") or path_of(u).endswith(IMAGE_EXT)


class Net:
    """One measurement per URL, whoever names it."""

    def __init__(self):
        self.done = {}
        self.lock = threading.Lock()

    def _open(self, url, method):
        req = urllib.request.Request(url, method=method, headers={"User-Agent": UA, "Accept": "*/*", "Cache-Control": "no-cache"})
        return urllib.request.urlopen(req, timeout=TIMEOUT)

    def measure(self, url, want_text):
        with self.lock:
            hit = self.done.get(url)
        if hit is not None and (hit.get("text") is not None or not want_text or hit["status"] != 200):
            return hit
        r = self._measure(url, want_text)
        with self.lock:
            self.done[url] = r
        return r

    def _measure(self, url, want_text):
        last = "no answer"
        for attempt in range(3):
            try:
                if not want_text and not path_of(url).endswith(TEXT_EXT) and os.path.splitext(path_of(url))[1]:
                    with self._open(url, "HEAD") as h:
                        n = h.headers.get("Content-Length")
                        mime = (h.headers.get("Content-Type") or "").split(";")[0].strip().lower()
                        if n is not None and n.isdigit() and not (mime.startswith("text/") or "json" in mime or "javascript" in mime):
                            return {"status": 200, "bytes": int(n), "mime": mime, "text": None}
                with self._open(url, "GET") as g:
                    mime = (g.headers.get("Content-Type") or "").split(";")[0].strip().lower()
                    texty = "html" in mime or "css" in mime or "javascript" in mime or "ecmascript" in mime or "json" in mime
                    total, chunks = 0, []
                    while True:
                        c = g.read(256 * 1024)
                        if not c:
                            break
                        total += len(c)
                        if texty and total <= TEXT_CAP:
                            chunks.append(c)
                    return {"status": 200, "bytes": total, "mime": mime, "text": b"".join(chunks).decode("utf-8", "replace") if texty else None}
            except urllib.error.HTTPError as e:
                if e.code in (404, 410, 403, 401):
                    return {"status": e.code, "bytes": 0, "mime": "", "text": None, "reason": "http %d" % e.code}
                last = "http %d" % e.code
            except Exception as e:  # noqa: BLE001 a timeout, a reset, a TLS failure: recorded, never read as 0 bytes
                last = type(e).__name__
        return {"status": 0, "bytes": 0, "mime": "", "text": None, "reason": last}


def measure_page(net, pid, rel, url, cfg, pool):
    docs = (cfg.get("assets") or {}).get("documents") or {}
    dm, ds = docs.get("mime_contains") or [], [s.lower() for s in docs.get("path_suffixes") or []]
    host = urllib.parse.urlsplit(url).netloc.lower()
    rec = {"path": rel, "url": url, "files": 0, "bytes": 0, "own_host_bytes": 0, "other_host_bytes": 0, "own_host_files": 0, "other_host_files": 0,
           "document_bytes": 0, "document_files": 0, "asset_bytes": 0, "asset_files": 0, "media_files": 0, "media_bytes": 0, "video_files": 0, "video_bytes": 0,
           "unmeasurable": []}
    seen = {url}
    measured = []

    def count(u, m):
        if m["status"] != 200:
            rec["unmeasurable"].append({"url": u, "reason": m.get("reason") or "http %s" % m["status"]})
            return
        own = urllib.parse.urlsplit(u).netloc.lower() == host
        doc = any(x in m["mime"] for x in dm) or any(path_of(u).endswith(x) for x in ds)
        rec["files"] += 1
        rec["bytes"] += m["bytes"]
        rec["own_host_bytes" if own else "other_host_bytes"] += m["bytes"]
        rec["own_host_files" if own else "other_host_files"] += 1
        rec["document_bytes" if doc else "asset_bytes"] += m["bytes"]
        rec["document_files" if doc else "asset_files"] += 1
        if is_media(u, m["mime"]):
            rec["media_files"] += 1
            rec["media_bytes"] += m["bytes"]
        if is_video(u, m["mime"]):
            rec["video_files"] += 1
            rec["video_bytes"] += m["bytes"]
        measured.append(u)

    main = net.measure(url, True)
    count(url, main)
    queue = refs_html(main.get("text") or "", url) if main["status"] == 200 else []
    while queue:
        batch = [u for u in dict.fromkeys(queue) if u not in seen]
        seen.update(batch)
        queue = []
        for u, m in zip(batch, pool.map(lambda x: net.measure(x, path_of(x).endswith(TEXT_EXT) or not os.path.splitext(path_of(x))[1]), batch)):
            count(u, m)
            t, mime = m.get("text"), m.get("mime", "")
            if m["status"] != 200 or not t:
                continue
            if "html" in mime:
                queue += refs_html(t, u)
            if "css" in mime:
                queue += refs_css(t, u)
            if "javascript" in mime or "ecmascript" in mime or "json" in mime:
                queue += refs_script(t, u)
    rec["unmeasurable"].sort(key=lambda x: x["url"])
    return pid, rec, measured


def generate():
    pages, cfg = declared_pages()
    net = Net()
    out, every = {}, {}
    with cf.ThreadPoolExecutor(24) as pool:
        for pid, rel, url in pages:
            pid, rec, measured = measure_page(net, pid, rel, url, cfg, pool)
            out[pid] = rec
            for u in measured:
                every[u] = net.done[u]["bytes"]
            print("%-34s %8.1f MB  files=%d media=%d video=%d unmeasurable=%d" % (pid, rec["bytes"] / 1e6, rec["files"], rec["media_files"], rec["video_files"], len(rec["unmeasurable"])), flush=True)
    video = {u: n for u, n in every.items() if is_video(u, net.done[u]["mime"])}
    doc = {
        "_doc": "GENERATED by data/regen-page-sizes.py in CI (workflow me-page-sizes.yml). DO NOT EDIT. The declared download size of every https page Cloud Me embeds: what the background fill stores for it (the page document, the files it names and every media file its data files name). Per page a file shared with other pages is counted in each; totals.unique_* count every file once. A file that could not be measured is in `unmeasurable` with its reason and is not part of any byte count.",
        "measured_at": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "totals": {"pages": len(out), "unique_files": len(every), "unique_bytes": sum(every.values()), "unique_video_files": len(video), "unique_video_bytes": sum(video.values()),
                   "sum_of_pages_bytes": sum(r["bytes"] for r in out.values()), "unmeasurable_files": len({x["url"] for r in out.values() for x in r["unmeasurable"]})},
        "pages": out,
    }
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(doc, f, indent=1, ensure_ascii=False)
        f.write("\n")
    print("wrote %s: %d pages, %.1f MB unique in %d files" % (OUT, len(out), doc["totals"]["unique_bytes"] / 1e6, len(every)))


def check(app=APP):
    pages, _ = declared_pages(app)
    f = os.path.join(app, "data", "web", "page-sizes.json")
    bad = []
    try:
        have = json.load(open(f, encoding="utf-8")).get("pages") or {}
    except (OSError, ValueError) as e:
        print("FAIL  %s: %s" % (f, e))
        return 1
    for pid, rel, url in pages:
        r = have.get(pid)
        if r is None:
            bad.append("declared page %s (%s) has no measured size: run the me-page-sizes workflow" % (pid, rel))
        elif r.get("url") != url:
            bad.append("page %s was measured at %s, it is declared at %s: run the me-page-sizes workflow" % (pid, r.get("url"), url))
        elif not (isinstance(r.get("bytes"), int) and r["bytes"] > 0) and not r.get("unmeasurable"):
            bad.append("page %s has 0 bytes and no recorded reason" % pid)
    for pid in have:
        if pid not in {p[0] for p in pages}:
            bad.append("page-sizes.json holds %s, which is not a declared page any more" % pid)
    for b in bad:
        print("FAIL  " + b)
    if not bad:
        print("PASS  page sizes: %d declared pages, each measured" % len(pages))
    return 1 if bad else 0


if __name__ == "__main__":
    if "--check" in sys.argv:
        sys.exit(check(sys.argv[sys.argv.index("--check") + 1] if len(sys.argv) > sys.argv.index("--check") + 1 else APP))
    if "--list" in sys.argv:
        for p in declared_pages()[0]:
            print("\t".join(p))
        sys.exit(0)
    generate()
