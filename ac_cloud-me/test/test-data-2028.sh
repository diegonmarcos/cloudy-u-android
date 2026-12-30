#!/usr/bin/env bash
# #2028 the page cache and mobile data: the declaration and wiring guard (the rules themselves are DataSaver2028Test, on a real loopback HTTP server).
#   D1 declared    ui.lnktree_cache.background: enabled, network unmetered, attempts_per_page_per_day >= 1, harvest false, min_free_mb > 0
#   D2 no eviction ui.lnktree_cache.evict_by_size is false, and no Kotlin call site trims by size outside LnktreeCacheStore.trimFor / the evict_by_size branch
#   D3 finite      prefetch.max_pages, max_subresources_per_page, max_script_media_per_page > 0; prefetch.network unmetered
#   D7 once        assets.permanent true with its documents declared; background.cross_origin true and prefetch.script_urls true (the media a data file names is
#                  downloaded, once); video.max_file_mb and video.max_total_mb 0 (no cap stops or deletes); cache_version_wipes false and the app opens the store
#                  through openFor (an update wipes nothing); ttl_days 30; downloads streamed to disk (prefetch.stream_to_disk, max_scan_mb, max_file_mb)
#   D4 one path    the job, the pager, the opened page and the refill all go through AutoFetch; the job's WorkManager constraint is UNMETERED;
#                  the network verdict comes from ConnectivityManager (NET_CAPABILITY_NOT_METERED)
#   D6 parity      rule 16: every key of ui.lnktree_cache, every named declaration and log line of the cache Kotlin at 505fd8c8 is still there
#                  (test/fixtures/page-cache-parity-505fd8c8.json); #2028 adds, it removes nothing
#   D5 no budget   no daily byte cap is declared (owner decision: the loop detector is the safety net)
# Each check has a mutation that must turn it red.
set -euo pipefail
cd "$(dirname "$0")/.."
FIX="$PWD/test/fixtures/page-cache-parity-505fd8c8.json"
check() { python3 -I - "$1" "$FIX" <<'PY'
import json, os, re, sys
app = sys.argv[1]
K = os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudme")
c = json.load(open(os.path.join(app, "build.json"), encoding="utf-8"))["ui"]["lnktree_cache"]
b = c.get("background") or {}
p = c.get("prefetch") or {}
E = lambda k, m: print("%s\t%s" % (k, m))
if b.get("enabled") is not True or b.get("network") != "unmetered": E("D1", "background must be enabled on network unmetered: %r" % {k: b.get(k) for k in ("enabled", "network")})
if not (isinstance(b.get("attempts_per_page_per_day"), int) and b["attempts_per_page_per_day"] >= 1): E("D1", "background.attempts_per_page_per_day must be a count >= 1")
a = c.get("assets") or {}; v = c.get("video") or {}
if a.get("permanent") is not True: E("D7", "assets.permanent must be true: an asset is downloaded once and kept")
docs = a.get("documents") or {}
if "html" not in (docs.get("mime_contains") or []) or ".json" not in (docs.get("path_suffixes") or []): E("D7", "assets.documents must name the page documents (html, the data files)")
if b.get("cross_origin") is not True or p.get("script_urls") is not True or c.get("cross_origin") is not True: E("D7", "the media a data file names on another origin must be part of the background fill (background.cross_origin, prefetch.script_urls, cross_origin)")
if v.get("max_file_mb") != 0 or v.get("max_total_mb") != 0: E("D7", "video.max_file_mb and video.max_total_mb must be 0: no cap stops a download or deletes a stored file")
if c.get("cache_version_wipes") is not False: E("D7", "cache_version_wipes must be false: an app update wipes nothing")
if c.get("ttl_days") != 30: E("D7", "ttl_days must be 30 (the validity of a page's documents)")
if p.get("stream_to_disk") is not True or not (p.get("max_scan_mb") or 0) > 0 or not (p.get("max_file_mb") or 0) > 0: E("D7", "downloads must be streamed to disk with max_scan_mb and max_file_mb declared")
if len(a.get("_doc", "")) < 200: E("D7", "assets has no _doc")
if b.get("harvest") is not False: E("D1", "background.harvest must be false (the offscreen WebView pass downloads outside the fetch path)")
if not (isinstance(b.get("min_free_mb"), (int, float)) and b["min_free_mb"] > 0): E("D1", "background.min_free_mb must be > 0")
if len(b.get("_doc", "")) < 200: E("D1", "background has no _doc")
if c.get("evict_by_size") is not False: E("D2", "evict_by_size must be false: the cache never deletes for size")
src = {f: open(os.path.join(K, f), encoding="utf-8").read() for f in ("LnktreeCache.kt", "LnktreeWeb.kt", "PageFetchQueue.kt", "WebPage.kt", "SectionScreen.kt")}
for f, t in src.items():
    for n, line in enumerate(t.split("\n"), 1):
        if re.search(r"\.trim\((cfg|config)\.maxBytes\)", line) and "evictBySize" not in line: E("D2", "%s:%d trims by size outside the evict_by_size declaration" % (f, n))
for k in ("max_pages", "max_subresources_per_page", "max_script_media_per_page"):
    if not (isinstance(p.get(k), int) and p[k] > 0): E("D3", "prefetch.%s must be a finite count > 0 (is %r)" % (k, p.get(k)))
if p.get("network") != "unmetered": E("D3", "prefetch.network must be unmetered")
web, q = src["LnktreeWeb.kt"], src["PageFetchQueue.kt"]
if "auto.run(all" not in web: E("D4", "the start-up job does not run through AutoFetch.run")
if 'LnktreeCache.auto(ctx).page(page, "pager")' not in q: E("D4", "the pager does not fetch through AutoFetch.page")
if "LnktreeCache::fetch" in q or "LnktreeCache::fetch" in web.split("class LnktreePrefetchWorker")[1].split("object LnktreePrefetchScheduler")[0]: E("D4", "a background caller still uses the ungated fetch")
tb = web.split("private fun ttlBackground")[1].split("fun checkLive")[0]
if "::fetch" in tb or "a.page(p, \"open\")" not in tb or "a.userPage(p)" not in tb: E("D4", "the opened page / the refill does not go through AutoFetch")
if "NetworkType.UNMETERED" not in web or "cfg.backgroundUnmeteredOnly" not in web.split("object LnktreePrefetchScheduler")[1]: E("D4", "the job's WorkManager constraint is not UNMETERED under the background declaration")
if "NET_CAPABILITY_NOT_METERED" not in web or "isActiveNetworkMetered" not in web: E("D4", "the network verdict does not come from ConnectivityManager")
if "daily_budget_mb" in b: E("D5", "a daily byte cap is declared; the owner decision is no cap (the loop detector is the safety net)")
if "AUTO_FETCH_LOOP" not in src["LnktreeCache.kt"]: E("D5", "the loop detector is gone")
if "st.openFor(config)" not in web or "ensureVersion" in web: E("D7", "the app must open the store through openFor (no cache_version wipe outside the declaration)")
if "if (config.streamToDisk) st.spool else null" not in web: E("D7", "the background fetch path does not stream to the spool")
if "store.clearDocuments(pageId, cfg)" not in src["LnktreeCache.kt"].split("fun hardRefresh")[1][:400]: E("D7", "the pull-down must keep the page's assets (clearDocuments) under assets.permanent")
par = json.load(open(os.path.join(os.path.dirname(os.path.abspath(sys.argv[2])), "page-cache-parity-505fd8c8.json"), encoding="utf-8"))
def keys(o, pre=""):
    out = []
    for k, v in o.items():
        out.append(pre + k)
        if isinstance(v, dict): out += keys(v, pre + k + ".")
    return out
have = set(keys(c))
for k in par["keys"]:
    if k not in have: E("D6", "ui.lnktree_cache.%s was declared at %s and is gone" % (k, par["sha"]))
# #2490 EmbedUrl moved to commonMain (the web page loads the same URL): still there, so still counted
moved = open(os.path.join(app, "app/src/commonMain/kotlin/com/diegonmarcos/cloudme/EmbedUrl.kt"), encoding="utf-8").read()
for f, d in par["kotlin"].items():
    for nme in d["names"]:
        if not re.search(r"\b(fun|val|var|object|class|interface)\s+(<[^>]+>\s*)?%s\b" % re.escape(nme), "".join(src.values()) + moved): E("D6", "%s: %s existed at %s and is gone" % (f, nme, par["sha"]))
    for l in d["log_lines"]:
        if l not in "".join(src.values()): E("D6", "log line %s existed at %s and is gone" % (l, par["sha"]))
PY
}
n=0
out="$(check "$PWD")"
if [ -n "$out" ]; then echo "$out" | sed 's/^/FAIL  /'; n=1; fi
mut() { # name, python mutation, expected key
  T="$(mktemp -d)"; mkdir -p "$T/app/src/main/java/com/diegonmarcos"; cp build.json "$T/"; cp -r app/src/main/java/com/diegonmarcos/cloudme "$T/app/src/main/java/com/diegonmarcos/"; mkdir -p "$T/app/src/commonMain/kotlin/com/diegonmarcos/cloudme"; cp app/src/commonMain/kotlin/com/diegonmarcos/cloudme/EmbedUrl.kt "$T/app/src/commonMain/kotlin/com/diegonmarcos/cloudme/"
  python3 -I -c "$2" "$T"
  if grep -q "^$3" <<<"$(check "$T")"; then :; else echo "FAIL  mutation stayed green: $1 (wanted $3)"; n=1; fi
  rm -rf "$T"
}
BJ='import json,sys;p=sys.argv[1]+"/build.json";d=json.load(open(p,encoding="utf-8"));C=d["ui"]["lnktree_cache"];'
W=';json.dump(d,open(p,"w",encoding="utf-8"))'
KT='import sys;p=sys.argv[1]+"/app/src/main/java/com/diegonmarcos/cloudme/%s";s=open(p,encoding="utf-8").read();'
mut "background on any network" "${BJ}C['background']['network']='connected'$W" D1
mut "background own origin only" "${BJ}C['background']['cross_origin']=False$W" D7
mut "assets age again" "${BJ}C['assets']['permanent']=False$W" D7
mut "a video cap" "${BJ}C['video']['max_total_mb']=96$W" D7
mut "update wipes" "${BJ}C.pop('cache_version_wipes')$W" D7
mut "ttl 7" "${BJ}C['ttl_days']=7$W" D7
mut "bodies in memory" "${BJ}C['prefetch']['stream_to_disk']=False$W" D7
mut "version wipe in the app" "$(printf "$KT" LnktreeWeb.kt)s=s.replace('st.openFor(config)','st.ensureVersion(config.cacheVersion)');open(p,'w',encoding='utf-8').write(s)" D7
mut "pull-down deletes assets" "$(printf "$KT" LnktreeCache.kt)s=s.replace('store.clearDocuments(pageId, cfg)','store.clearPageWithShared(pageId)');open(p,'w',encoding='utf-8').write(s)" D7
mut "background harvest" "${BJ}C['background']['harvest']=True$W" D1
mut "no free-storage floor" "${BJ}C['background'].pop('min_free_mb')$W" D1
mut "evict by size" "${BJ}C.pop('evict_by_size')$W" D2
mut "a trim call site" "$(printf "$KT" LnktreeWeb.kt)s=s.replace('s.trimFor(config)','s.trim(config.maxBytes)',1);open(p,'w',encoding='utf-8').write(s)" D2
mut "unlimited pages" "${BJ}C['prefetch']['max_pages']=0$W" D3
mut "unlimited files" "${BJ}C['prefetch']['max_subresources_per_page']=0$W" D3
mut "job on connected" "${BJ}C['prefetch']['network']='connected'$W" D3
mut "pager ungated" "$(printf "$KT" PageFetchQueue.kt)s=s.replace('LnktreeCache.auto(ctx).page(page, \"pager\")','TtlPrefetch.page(page, cfg, s, LnktreeCache::fetch)');open(p,'w',encoding='utf-8').write(s)" D4
mut "constraint connected" "$(printf "$KT" LnktreeWeb.kt)s=s.replace(' || cfg.backgroundUnmeteredOnly','');open(p,'w',encoding='utf-8').write(s)" D4
mut "a declared key removed" "${BJ}C['prefetch'].pop('harvest_timeout_s')$W" D6
mut "a function removed" "$(printf "$KT" LnktreeCache.kt)s=s.replace('fun ensureVersion','fun ensureVersionX');open(p,'w',encoding='utf-8').write(s)" D6
mut "a log line removed" "$(printf "$KT" LnktreeWeb.kt)s=s.replace('CACHE_HARVEST','CACHE_H');open(p,'w',encoding='utf-8').write(s)" D6
mut "a daily cap" "${BJ}C['background']['daily_budget_mb']=100$W" D5
[ "$n" -eq 0 ] && echo "PASS  #2028 page cache and mobile data: declaration and wiring" || exit 1
