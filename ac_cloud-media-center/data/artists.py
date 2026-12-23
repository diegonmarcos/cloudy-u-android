#!/usr/bin/env python3
"""Genre band and active year of every artist of web/data/music.json (#2263, Music > Chart).

The library carries neither, so they come from two free sources (both CC0). Wikidata first
(batched by name, only items with a MusicBrainz artist id: work period start, birth,
inception, genres; the most linked namesake wins). MusicBrainz then answers what Wikidata
did not (user-voted tags, life span), most played first, for at most --mb-minutes because it
allows one request a second. The tags -> band table is web/data/genre-stream.json::tags.

  python3 data/artists.py [--cache FILE] [--mb-minutes N]   write web/data/artist-meta.json

Resumable through the cache FILE. artist-meta.json::artists: name -> 0 (not found) or
[band id or "", year or 0, year kind].
"""
import json, os, re, sys, tempfile, time, unicodedata, urllib.parse, urllib.request

APP = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA = os.path.join(APP, "web", "data")
UA = {"User-Agent": "music-metadata-script/1.0"}


def norm(s):
    s = unicodedata.normalize("NFKD", s).casefold()
    s = "".join(c for c in s if not unicodedata.combining(c)).replace("&", "and")
    s = re.sub(r"^the\s+", "", s)
    return "".join(c for c in s if c.isalnum()) or s


def get(url, pause, form=None, tries=6):
    body = urllib.parse.urlencode(form).encode() if form else None
    for attempt in range(tries):
        time.sleep(pause)
        try:
            with urllib.request.urlopen(urllib.request.Request(url, data=body, headers=UA), timeout=90) as r:
                d = json.loads(r.read())
            if "error" not in d:
                return d
        except Exception as e:  # busy / rate limited: back off, then give up on this batch
            print("retry", attempt, e, file=sys.stderr, flush=True)
        time.sleep(3 * (attempt + 1))
    return None


def library():
    """artist -> number of tracks, most first."""
    d = json.load(open(os.path.join(DATA, "music.json"), encoding="utf-8"))
    n = {}
    for s in d["sections"]:
        for f in s["folders"]:
            for p in f["playlists"]:
                for t in p["items"]:
                    if t[1]:
                        n[t[1]] = n.get(t[1], 0) + 1
    return sorted(n, key=lambda a: (-n[a], a))


def first_of(name):
    """"A, B" / "A feat. B" -> "A"; a band whose whole name matches never gets here. Never on "&": it splits band names."""
    return re.split(r", | feat\.? | ft\.? ", name)[0].strip()


def wd_names(names):
    """name -> row or None; None for the whole batch = the request failed."""
    want = {}
    for n in names:
        titled = n.title() if n in (n.upper(), n.lower()) else n
        for v in {n, titled, re.sub(r"(?<= )(The|Of|And)\b", lambda m: m.group(1).lower(), titled)}:
            want.setdefault(v, []).append(n)
    values = " ".join("%s@%s" % (json.dumps(v, ensure_ascii=False), lang) for v in want for lang in ("en", "mul"))
    q = ('SELECT ?name ?a ?links ?w ?b ?i (GROUP_CONCAT(DISTINCT ?gl;separator="|") AS ?g) WHERE { VALUES ?name {%s} '
         '?a rdfs:label|skos:altLabel ?name; wdt:P434 ?mbid; wikibase:sitelinks ?links. '
         'OPTIONAL{?a wdt:P2031 ?w} OPTIONAL{?a wdt:P569 ?b} OPTIONAL{?a wdt:P571 ?i} '
         'OPTIONAL{?a wdt:P136 ?gn. ?gn rdfs:label ?gl. FILTER(LANG(?gl)="en")} } GROUP BY ?name ?a ?links ?w ?b ?i' % values)
    d = get("https://query.wikidata.org/sparql", 2, {"query": q, "format": "json"})
    if d is None:
        return None
    items = {}  # one item comes back once per value of each year: keep the earliest
    for r in d["results"]["bindings"]:
        row = items.setdefault((r["name"]["value"], r["a"]["value"]), {"links": int(r["links"]["value"]), "tags": []})
        row["tags"] = row["tags"] or [[g, 1] for g in r.get("g", {}).get("value", "").split("|") if g]
        for k in "wbi":
            m = re.match(r"(\d{4})", r.get(k, {}).get("value", ""))
            if m:
                row[k] = min(int(m.group(1)), row.get(k, 9999))
    best = {}
    for (label, _), row in items.items():
        row["person"] = "b" in row and "i" not in row
        for n in want.get(label, []):
            if n not in best or row["links"] > best[n]["links"]:
                best[n] = row
    return {n: best.get(n) for n in names}


def mb_names(names):
    q = " OR ".join('artist:"%s"' % n.replace("\\", "\\\\").replace('"', '\\"') for n in names)
    d = get("https://musicbrainz.org/ws/2/artist/?fmt=json&limit=100&query=" + urllib.parse.quote(q), 1.2, tries=3)
    if d is None:
        return None
    want = {norm(n): n for n in names}
    best = {}
    for a in d.get("artists", []):
        for label in [a.get("name", "")] + [x.get("name", "") for x in a.get("aliases") or []]:
            name = want.get(norm(label))
            if not name:
                continue
            tags = [[t["name"], t["count"]] for t in a.get("tags") or [] if t.get("count", 0) > 0]
            rank = (label == a.get("name"), sum(c for _, c in tags), a.get("score", 0))
            if name not in best or rank > best[name][0]:
                begin = re.match(r"(\d{4})", (a.get("life-span") or {}).get("begin") or "")
                row = {"tags": tags, "person": a.get("type") == "Person"}
                if begin:
                    row["b" if row["person"] else "i"] = int(begin.group(1))
                best[name] = (rank, row)
    return {n: best[n][1] if n in best else None for n in names}


def plain(s):
    s = unicodedata.normalize("NFKD", s.casefold())
    return " %s " % "".join(c for c in s if not unicodedata.combining(c)).replace("-", " ")


def band_of(table, tags):
    score = {}
    for tag, count in tags:
        t = plain(tag)
        for i, row in enumerate(table):
            if any(plain(w) in t for w in row["words"]):
                s = score.setdefault(row["band"], [0, i])
                s[0] += count
                break
    return min(score, key=lambda b: (-score[b][0], score[b][1])) if score else ""


def year_of(r):
    if not r.get("person") and r.get("i"):
        return r["i"], "formed"
    if r.get("w"):
        return r["w"], "active from"
    if r.get("person"):
        return (r["b"] + 20, "born +20") if r.get("b") else (0, "")
    return 0, ""


def main(argv):
    opt = lambda k, d: argv[argv.index(k) + 1] if k in argv else d
    cache_file = opt("--cache", os.path.join(tempfile.gettempdir(), "media-center-artists-cache.json"))
    cache = json.load(open(cache_file)) if os.path.exists(cache_file) else {}
    wd, wdf, mb = (cache.setdefault(k, {}) for k in ("wdn", "first", "mbn"))
    names = library()
    save = lambda: json.dump(cache, open(cache_file, "w"))
    todo = [n for n in names if n not in wd]
    for i in range(0, len(todo), 150):
        got = wd_names(todo[i:i + 150])
        if got is not None:
            wd.update(got)
        save()
        print("wikidata %d/%d" % (i + 150, len(todo)), flush=True)
    todo = [n for n in names if n in wd and not wd[n] and n not in wdf and first_of(n) and first_of(n) != n]
    for i in range(0, len(todo), 150):
        got = wd_names(sorted({first_of(n) for n in todo[i:i + 150]}))
        if got is not None:
            wdf.update({n: got[first_of(n)] for n in todo[i:i + 150]})
        save()
        print("wikidata, first of a joined name %d/%d" % (i + 150, len(todo)), flush=True)
    table = json.load(open(os.path.join(DATA, "genre-stream.json"), encoding="utf-8"))["tags"]
    row = lambda n: wd.get(n) or wdf.get(n)
    done = lambda r: r and band_of(table, r["tags"]) and year_of(r)[0]
    end = time.time() + 60 * float(opt("--mb-minutes", "0"))
    todo = [n for n in names if not done(row(n)) and n not in mb]
    for i in range(0, len(todo), 6):
        if time.time() >= end:
            break
        got = mb_names(todo[i:i + 6])
        if got is not None:
            mb.update(got)
        save()
        print("musicbrainz %d/%d" % (i + 6, len(todo)), flush=True)
    out = {}
    for n in names:
        a, b = row(n), mb.get(n)
        if not a and not b:
            if n in wd:
                out[n] = 0
            continue  # never answered: the chart says "not looked up"
        a, b = a or {}, b or {}
        band = band_of(table, b.get("tags", [])) or band_of(table, a.get("tags", []))
        year = year_of(a)
        out[n] = [band] + list(year if year[0] else year_of(b))
    doc = {"_doc": "Generated by data/artists.py from Wikidata and MusicBrainz (both CC0); do not edit. name -> 0 (not found) or [genre band, year, year kind].", "artists": out}
    open(os.path.join(DATA, "artist-meta.json"), "w", encoding="utf-8").write(json.dumps(doc, ensure_ascii=False, separators=(",", ":"), sort_keys=True) + "\n")
    placed = sum(1 for v in out.values() if v and v[0] and v[1])
    print("artists %d, looked up %d, placeable %d" % (len(names), len(out), placed))


if __name__ == "__main__":
    main(sys.argv[1:])
