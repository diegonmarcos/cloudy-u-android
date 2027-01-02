#!/usr/bin/env bash
# Tester (#2023): the Pers > Refs pages (Shelf, Vinyl, Bar, Menu, Theater, Articles) each resolve, through the path the app reads (Sections.stack:
# data/ui/<section>/<page chain>.json), to ONE web fragment on its own mySocials page; a Refs page with an empty or wrong URL is red. And the embed convention:
# every declared mySocials page is loaded with embed=1, declared once (build.json::ui.lnktree_cache.embed_query) and applied in one place (EmbedUrl.apply,
# used by the page WebView and by the cache's page list), never typed into a page file. Each check is proven red by a mutation of a copy.
# Usage: test-refs-2023.sh   |   test-refs-2023.sh --check DIR  (exit 1 when DIR is red)
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
check() { python3 -I - "$1" <<'PY'
import json, os, re, sys
app = sys.argv[1]; J = lambda p: json.load(open(os.path.join(app, p), encoding="utf-8"))
T = lambda p: open(os.path.join(app, p), encoding="utf-8").read()
def E(c, m): print("%s\t%s" % (c, m))
MY = "https://diegonmarcos.github.io/mySocials/"
ui = J("build.json")["ui"]
rules = (ui.get("lnktree_cache", {}).get("embed_query") or {}).get("rules") or []

def apply(url):   # EmbedUrl.apply, the same rule in the tester's own words
    r = next((x for x in rules if url.startswith(x.get("prefix", "\0"))), None)
    if r is None: return url
    head, sep, frag = url.partition("#")
    q = head.find("?")
    if q >= 0 and any(a == r["param"] or a.startswith(r["param"] + "=") for a in head[q + 1:].split("&")): return url
    return head + ("?" if q < 0 else "" if head[-1] in "?&" else "&") + r["param"] + "=" + r["value"] + sep + frag

def leaves(section, pages, chain=()):
    for p in pages or []:
        c = chain + (p["id"],)
        if p.get("pages"): yield from leaves(section, p["pages"], c)
        else: yield section, c

# ---- R1..R3 the Refs pages
WANT = {"shelf": "shelf.html", "vinyl": "vinyl.html", "bar": "bar-cellar.html", "menu": "menu.html", "theater": "theater.html", "articles": "articles.html"}
pers = [s for s in ui["sections"] if s["id"] == "pers"][0]
refs = [g for g in pers.get("groups", []) if g.get("label") == "Refs"]
if not refs or refs[0]["pages"] != list(WANT): E("R1", "the Refs row is not Shelf, Vinyl, Bar, Menu, Theater, Articles: %r" % (refs[0]["pages"] if refs else None))
top = [p["id"] for p in pers["pages"]]
links = {tuple(e["path"]): e for e in J("data/web/me-links.json")["entries"] if e.get("section") == "pers" and "path" in e}
seen = {}
for pid, page in WANT.items():
    if pid not in top: E("R1", "%s is not a top-level page of Pers (its file would be read from another path)" % pid); continue
    f = "data/ui/pers/%s.json" % pid   # Sections.stack: (section + page chain).json
    try: st = J(f)
    except Exception as x: E("R2", "%s: no readable page file at %s (%s): the page would open empty" % (pid, f, type(x).__name__)); continue
    if not isinstance(st, list) or len(st) != 1 or st[0].get("kind") != "fragment" or st[0].get("id") != "web" or st[0].get("inject"):
        E("R2", "%s: %s is not one web fragment (the page cache and the WebView take exactly that shape)" % (pid, f)); continue
    url = st[0].get("url") or ""
    if not url: E("R2", "%s: the URL is empty" % pid); continue
    if url.split("?")[0].split("#")[0] != MY + page: E("R2", "%s: embeds %r, not its own page %s" % (pid, url, MY + page))
    if st[0].get("link") != url: E("R2", "%s: link %r differs from url %r" % (pid, st[0].get("link"), url))
    if (links.get((pid,)) or {}).get("url") != url: E("R3", "%s: me-links.json has no entry with path [%s] and this url" % (pid, pid))
    if url in seen: E("R2", "%s and %s embed the same URL" % (pid, seen[url]))
    seen[url] = pid
    if not re.search(r"[?&]embed=1(&|#|$)", apply(url)): E("R4", "%s: the loaded URL %r carries no embed=1" % (pid, apply(url)))
if "pers" not in (ui["lnktree_cache"].get("sections") or [ui["lnktree_cache"].get("section")]) or set(WANT) & set(ui["lnktree_cache"].get("exclude_pages", [])):
    E("R3", "a Refs page is outside the page cache's sections or opted out")

# ---- R4..R6 the embed convention, every mySocials page
if rules != [{"prefix": MY, "param": "embed", "value": "1"}]: E("R4", "ui.lnktree_cache.embed_query.rules is %r, want the one mySocials rule embed=1" % rules)
n = 0
for s in ui["sections"]:
    for section, chain in leaves(s["id"], s.get("pages")):
        f = "data/ui/%s/%s.json" % (section, "/".join(chain))
        try: st = J(f)
        except Exception: continue
        for b in st if isinstance(st, list) else []:
            url = b.get("url") if isinstance(b, dict) else None
            if not isinstance(url, str) or not url.startswith(MY): continue
            n += 1
            if not re.search(r"[?&]embed=1(&|#|$)", apply(url)): E("R4", "%s: the loaded URL %r carries no embed=1" % (f, apply(url)))
            if re.search(r"[?&]embed(=|&|#|$)", url): E("R5", "%s types the embed parameter into the page file; it is declared once in ui.lnktree_cache.embed_query" % f)
if n < 20: E("R4", "only %d mySocials pages found in the page files (the walk is broken)" % n)
K = "app/src/main/java/com/diegonmarcos/cloudme/"
code = lambda p: re.sub(r"(?m)^\s*//.*$", "", re.sub(r"(?m)^\s*/?\*.*$", "", T(p)))   # comment LINES only: WebPage.kt holds the string "*/*", so a /* ... */ sweep would eat code
cache, web = code(K + "LnktreeCache.kt"), code(K + "WebPage.kt")
if 'embedQuery = EmbedUrl.parse(o.optJSONObject("embed_query"))' not in cache: E("R6", "LnktreeCacheConfig does not parse embed_query from the declaration")
if "LnktreePage(id, EmbedUrl.apply(url, cfg.embedQuery))" not in cache: E("R6", "the cache's page list (LnktreePages.fromStack) does not build its URL with EmbedUrl.apply: the cached copy and the shown page would differ")
if 'val url = EmbedUrl.apply(block.optString("url"), LnktreeCacheConfig.baked.embedQuery)' not in web: E("R6", "the page WebView does not load the URL EmbedUrl.apply builds")
if len(re.findall(r'"embed"|embed=1', cache + web)) != 0: E("R6", "the embed parameter is typed into the Kotlin; it belongs in build.json")
# ---- R7 a kept WebView that comes back empty is loaded again (it used to stay a blank dark page with no error)
if not re.search(r"if \(!fresh\) \{\s*onResume\(\)[\s\S]{0,800}?WebLoadState\.keptNeedsReload\(progress, r(?:, failed)?\)[\s\S]{0,300}?loadUrl\(url\)", web): E("R7", "a kept WebView is resumed without the empty-document check and reload")
if "fun keptNeedsReload(progress: Int, jsResult: String?, failed: Boolean = false): Boolean = progress >= 100 && (failed || isBlank(jsResult))" not in web: E("R7", "WebLoadState.keptNeedsReload is not the settled-and-empty rule")
# ---- R8 the page cache never stores or paints a main frame that is not a page (an empty 200, a non-200 mark); BlankMain2023Test runs the rules
if "?.takeIf { MainCopy.storable(it.status, mainBytes) } ?: run { m0?.discard(); return null }" not in cache: E("R8", "the cache fill stores whatever 200 the page URL answered, an empty body included")
if not re.search(r"fun serve\([\s\S]{0,400}?\): Served\? \{\s*if \(pageUrl != null && CacheKey\.normalize\(url\) == CacheKey\.normalize\(pageUrl\)\) \{\s*val bad = store\.get\(pageId, url\)\?\.takeIf \{ !MainCopy\.servable\(it\.status, it\.body\.length\(\)\) \}\s*if \(bad != null\) store\.clearPage\(pageId\)", cache):
    E("R8", "LnktreeResolver.serve does not drop a main-frame copy that is not a page before every strategy")
if "fun storable(status: Int, body: ByteArray): Boolean = status == 200 && body.any { it.toInt() > 0x20 || it.toInt() < 0 }" not in cache or "fun servable(status: Int, bytes: Long): Boolean = status == 200 && bytes > 0" not in cache:
    E("R8", "MainCopy is not the rule: a 200 with something in it")
PY
}
if [ "${1:-}" = --check ]; then o=$(check "${2:-$APP}"); [ -z "$o" ] && exit 0; echo "$o"; exit 1; fi
out=$(check "$APP")
for t in "R1|Refs is Shelf, Vinyl, Bar, Menu, Theater, Articles, each a top-level page of Pers" \
         "R2|each Refs page file is one web fragment on its own mySocials page, no empty, wrong or shared URL" \
         "R3|each Refs page has its me-links entry and is covered by the page cache" \
         "R4|every declared mySocials page is loaded with embed=1 through the one declared rule" \
         "R5|no page file types the embed parameter itself" \
         "R6|EmbedUrl.apply is the one place: parsed from the declaration, used by the page WebView and the cache page list" \
         "R7|a kept WebView that comes back with an empty document is loaded again" \
         "R8|the page cache neither stores nor paints an empty or non-200 main frame, under every strategy"; do
  id="${t%%|*}"; if printf '%s\n' "$out" | cut -f1 | grep -qx "$id"; then bad "${t#*|}"; printf '%s\n' "$out" | grep "^$id" | sed 's/^/        /'; else ok "${t#*|}"; fi
done
echo "== mutations: each check must go red on its own break =="
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
mut() { # id description python-run-with-the-copy-as-argv1
  rm -rf "$W/app"; mkdir -p "$W/app/data/web" "$W/app/app/src/main/java/com/diegonmarcos/cloudme"
  cp "$APP/build.json" "$W/app/"; cp -r "$APP/data/ui" "$W/app/data/"; cp "$APP/data/web/me-links.json" "$W/app/data/web/"
  cp "$APP/app/src/main/java/com/diegonmarcos/cloudme/LnktreeCache.kt" "$APP/app/src/main/java/com/diegonmarcos/cloudme/WebPage.kt" "$W/app/app/src/main/java/com/diegonmarcos/cloudme/"
  python3 -I -c "$3" "$W/app" || { bad "mutation did not apply: $2"; return; }
  if check "$W/app" | cut -f1 | grep -qx "$1"; then ok "red: $2"; else bad "NOT red: $2"; fi; }
PG='import json,sys;a=sys.argv[1];p=a+"/data/ui/pers/menu.json";d=json.load(open(p,encoding="utf-8"));'
WP='json.dump(d,open(p,"w",encoding="utf-8"))'
BJ='import json,sys;a=sys.argv[1];p=a+"/build.json";d=json.load(open(p,encoding="utf-8"));C=d["ui"]["lnktree_cache"];P=[s for s in d["ui"]["sections"] if s["id"]=="pers"][0];'
KT='import sys;a=sys.argv[1];k=a+"/app/src/main/java/com/diegonmarcos/cloudme/"
def sub(f,x,y):
    s=open(k+f,encoding="utf-8").read();assert x in s,x;open(k+f,"w",encoding="utf-8").write(s.replace(x,y))
'
mut R2 "Menu's URL is empty" "${PG}d[0]['url']='';$WP"
mut R2 "Menu embeds the Shelf page" "${PG}d[0]['url']=d[0]['link']='https://diegonmarcos.github.io/mySocials/shelf.html';$WP"
mut R2 "Menu embeds another site" "${PG}d[0]['url']=d[0]['link']='https://example.com/menu.html';$WP"
mut R2 "Menu's page file is an empty stack" "${PG}d=[];$WP"
mut R2 "Menu's page file is gone (left under the old Media folder)" 'import os,sys;os.remove(sys.argv[1]+"/data/ui/pers/menu.json")'
mut R2 "Theater's fragment is not the web page" 'import json,sys;p=sys.argv[1]+"/data/ui/pers/theater.json";d=json.load(open(p));d[0]["id"]="list";json.dump(d,open(p,"w"))'
mut R1 "Menu is dropped from the Refs row" "${BJ}[g for g in P['groups'] if g['label']=='Refs'][0]['pages'].remove('menu');$WP"
mut R1 "Menu moves back under a social page" "${BJ}m=[x for x in P['pages'] if x['id']=='menu'][0];P['pages'].remove(m);[x for x in P['pages'] if x['id']=='personal'][0].setdefault('pages',[]).append(m);$WP"
mut R3 "Articles is opted out of the page cache" "${BJ}C['exclude_pages'].append('articles');$WP"
mut R3 "Bar loses its me-links entry" 'import json,sys;p=sys.argv[1]+"/data/web/me-links.json";d=json.load(open(p,encoding="utf-8"));d["entries"]=[e for e in d["entries"] if e.get("path")!=["bar"]];json.dump(d,open(p,"w",encoding="utf-8"))'
mut R4 "the embed rule is removed" "${BJ}C.pop('embed_query');$WP"
mut R4 "the embed rule names another site" "${BJ}C['embed_query']['rules'][0]['prefix']='https://example.com/';$WP"
mut R4 "the embed rule sends embed=0" "${BJ}C['embed_query']['rules'][0]['value']='0';$WP"
mut R5 "a page file types embed=1 itself" "${PG}d[0]['url']=d[0]['link']=d[0]['url']+'?embed=1';$WP"
mut R6 "the page WebView loads the bare declared URL" "${KT}sub('WebPage.kt','EmbedUrl.apply(block.optString(\"url\"), LnktreeCacheConfig.baked.embedQuery)','block.optString(\"url\")')"
mut R6 "the cache page list keeps the bare URL" "${KT}sub('LnktreeCache.kt','LnktreePage(id, EmbedUrl.apply(url, cfg.embedQuery))','LnktreePage(id, url)')"
mut R6 "the rule is not parsed from the declaration" "${KT}sub('LnktreeCache.kt','embedQuery = EmbedUrl.parse(o.optJSONObject(\"embed_query\")),','')"
mut R6 "the parameter is hard-coded in Kotlin" "${KT}sub('WebPage.kt','val inject = block.optString(\"inject\")','val inject = block.optString(\"inject\"); val e = \"embed=1\"')"
mut R7 "a kept WebView is only resumed" "${KT}sub('WebPage.kt','if (WebLoadState.keptNeedsReload(progress, r, failed))','if (false)')"
mut R7 "a kept WebView still loading is reloaded too" "${KT}sub('WebPage.kt','progress >= 100 && (failed || isBlank(jsResult))','(failed || isBlank(jsResult))')"
mut R8 "the fill stores an empty 200 again" "${KT}sub('LnktreeCache.kt','?.takeIf { MainCopy.storable(it.status, mainBytes) } ?: run','?.takeIf { it.status == 200 } ?: run')"
mut R8 "serve paints whatever is stored" "${KT}sub('LnktreeCache.kt','if (bad != null) store.clearPage(pageId)','')"
mut R8 "only cache_ttl drops the bad copy" "${KT}sub('LnktreeCache.kt','if (pageUrl != null && CacheKey.normalize(url) == CacheKey.normalize(pageUrl)) {\n            val bad','if (cfg.cacheTtl && pageUrl != null && CacheKey.normalize(url) == CacheKey.normalize(pageUrl)) {\n            val bad')"
mut R8 "an empty body counts as a page" "${KT}sub('LnktreeCache.kt','status == 200 && bytes > 0','status == 200')"
echo "== RESULT: $PASS passed, $FAIL failed =="; [ "$FAIL" -eq 0 ]
