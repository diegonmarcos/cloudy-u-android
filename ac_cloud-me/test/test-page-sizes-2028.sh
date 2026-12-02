#!/usr/bin/env bash
# #2028 the declared page sizes and the Configs page that shows them.
#   S1 measured   every https page the page cache covers has a measured size in data/web/page-sizes.json (data/regen-page-sizes.py --check);
#                 a page with 0 bytes carries the recorded reason; no entry is left for a page that is no longer declared
#   S2 whole      the measurement counts the media named in data files: its unique total is far above a page-load-only figure and names videos
#   S4 lazy       (#2038) the page draws from static data at once; a disk read is a cell with a time limit, a meta file is read once per pass, the last answers are kept, the report copies as Markdown
#   S5 load      (#2038 3a) the load policy switch, app-wide and per page, honoured by the background job and the section pager
#   S3 wired      Configs declares the Cache & Data page, its page file names the cache_manager fragment, SectionScreen draws CacheManagerScreen,
#                 the screen reads the page-sizes asset, and site storage has a declared per-origin cap enforced at start
# Each check has a mutation that must turn it red. No network.
set -euo pipefail
cd "$(dirname "$0")/.."
check() { ( cd "$1" && python3 -I data/regen-page-sizes.py --check "$1" | grep '^FAIL' | sed 's/^FAIL  /S1\t/' || true
  python3 -I - "$1" <<'PY'
import json, os, sys
app = sys.argv[1]
E = lambda k, m: print("%s\t%s" % (k, m))
K = os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudme")
try:
    d = json.load(open(os.path.join(app, "data/web/page-sizes.json"), encoding="utf-8")); t = d.get("totals") or {}
    if not (t.get("unique_video_files", 0) > 100 and t.get("unique_bytes", 0) > 600 * 1024 * 1024): E("S2", "the measurement does not hold the data-file media (unique_bytes %r, videos %r)" % (t.get("unique_bytes"), t.get("unique_video_files")))
    if not d.get("measured_at"): E("S2", "no measured_at")
except (OSError, ValueError) as e:
    E("S2", "page-sizes.json unreadable: %s" % e)
b = json.load(open(os.path.join(app, "build.json"), encoding="utf-8"))
pages = [p.get("id") for s in b["ui"]["sections"] if s["id"] == "configs" for p in s["pages"]]
if "cache" not in pages or pages.index("cache") > pages.index("perms"): E("S3", "Configs does not declare the Cache & Data page before Perms: %r" % pages)
try:
    st = json.load(open(os.path.join(app, "data/ui/configs/cache.json"), encoding="utf-8"))
    if not (len(st) == 1 and st[0].get("kind") == "fragment" and st[0].get("id") == "cache_manager"): E("S3", "data/ui/configs/cache.json is not the cache_manager fragment")
except (OSError, ValueError) as e:
    E("S3", "data/ui/configs/cache.json: %s" % e)
read = lambda f: open(os.path.join(K, f), encoding="utf-8").read()
if '"cache_manager" -> CacheManagerScreen(modifier)' not in read("SectionScreen.kt"): E("S3", "SectionScreen does not draw CacheManagerScreen for cache_manager")
scr = read("CacheManagerScreen.kt")
for needle, why in (("PageSizes.ASSET", "the declared sizes"), ("CacheManagerModel.bucketSpecs(", "the folder breakdown"), ("queryStatsForPackage", "Android's own storage numbers"), ("clearPageExclusive", "Clear one"),
                    ("LnktreeCache.refill(", "Refresh one"), ("clearAll()", "Clear all"), ("SiteStorage.clear(o)", "Clear one origin"), ("CacheManagerModel.policy(cfg)", "the policy")):
    if needle not in scr: E("S3", "the Configs page lost %s (%s)" % (why, needle))
if not ((b["ui"]["lnktree_cache"].get("site_storage") or {}).get("max_mb_per_origin", 0) > 0): E("S3", "site_storage.max_mb_per_origin is not declared")
if "SiteStorage.enforce(cfg)" not in read("LnktreeWeb.kt"): E("S3", "the site storage cap is not enforced at start")
# #2038 S4: the page is never gated on the disk. It draws from the static data at once; each disk read is a cell with a timeout, read once per pass; the report can be copied.
if "Measuring the device" in scr or "if (s == null)" in scr: E("S4", "the page waits for the whole measurement again before it draws anything")
for needle, why in (("sc.start(st.pages)", "the lazy scan started from the static page list"), ("CacheStatic.of(ctx)", "the static declared sizes"), ("store.withMemo(memo)", "one read of a meta file per pass"),
                    ("CacheExport.markdown(report())", "Export > Copy as Markdown"), ("ExternalLinks.copy(ctx, md)", "the clipboard"), ("cell.note(now)", "the reading / failed / no-answer text of a row"),
                    ("CacheExport.json(it)", "Export > Save JSON"), ("CacheExport.csv(it)", "Export > Save CSV"), ("CacheManagerModel.table(pages, st.sizes", "the page table declared against on disk"),
                    ("CacheManagerModel.namedStore(CacheManagerModel.APK_STORE_LABEL", "the updater's APK downloads as a named store of data/no_backup")):
    if needle not in scr: E("S4", "the Configs page lost %s (%s)" % (why, needle))
scan = read("CacheScan.kt")
for needle, why in (("withTimeoutOrNull(timeoutMs)", "the time limit of one read"), ("Cell.Status.TIMEOUT", "the no-answer state"), ("Cell.Status.ERROR", "the failed state"), ("k.save(snap)", "the kept last answers")):
    if needle not in scan: E("S4", "the scan lost %s (%s)" % (why, needle))
if not ((b["ui"]["lnktree_cache"].get("manager") or {}).get("scan_timeout_s", 0) > 0): E("S4", "manager.scan_timeout_s is not declared")
# #2038 3a S5: the load policy (Prefetch on Wi-Fi / Lazy load, app-wide and per page) is shown and changed on the page, and honoured by the
# background job (it plans only the Prefetch pages and is not scheduled without one) and by the section pager (a lazy page only when on screen)
for f, needle, why in (("LnktreeWeb.kt", "LoadPolicy.current(applicationContext).background(every)", "the background job plans only the Prefetch on Wi-Fi pages"),
                       ("LnktreeWeb.kt", "if (!LoadPolicy.current(ctx).anyBackground) { cancel(ctx); return }", "no background job under Lazy load"),
                       ("SectionScreen.kt", "lazy = { LoadPolicy.current(ctx).lazy(it) }", "the pager is told which pages are lazy"),
                       ("PageFetchQueue.kt", "this.order.filterNot(lazy)", "the pager leaves a lazy page off screen alone"),
                       ("CacheManagerScreen.kt", "LoadPolicy.set(ctx, c)", "the switch is kept and applied"),
                       ("CacheManagerScreen.kt", "load.withPage(p.id, m)", "the per-page override"),
                       ("LoadPolicy.kt", "val anyBackground: Boolean get() = mode == Mode.PREFETCH || overrides.values.any { it == Mode.PREFETCH }", "the rule of when a background job exists")):
    if needle not in read(f): E("S5", "%s lost %s (%s)" % (f, why, needle))
PY
) }
n=0
out="$(check "$PWD")"
if [ -n "$out" ]; then echo "$out" | sed 's/^/FAIL  /'; n=1; fi
mut() { # name, python mutation, expected key
  T="$(mktemp -d)"; mkdir -p "$T/app/src/main/java/com/diegonmarcos" "$T/data/web" "$T/data/ui"; cp build.json "$T/"; cp data/regen-page-sizes.py "$T/data/"; cp data/web/page-sizes.json "$T/data/web/"
  cp -r data/ui/. "$T/data/ui/"; cp -r app/src/main/java/com/diegonmarcos/cloudme "$T/app/src/main/java/com/diegonmarcos/"
  python3 -I -c "$2" "$T"
  if grep -q "^$3" <<<"$(check "$T")"; then :; else echo "FAIL  mutation stayed green: $1 (wanted $3)"; n=1; fi
  rm -rf "$T"
}
PS='import json,sys;p=sys.argv[1]+"/data/web/page-sizes.json";d=json.load(open(p,encoding="utf-8"));'
W=';json.dump(d,open(p,"w",encoding="utf-8"))'
BJ='import json,sys;p=sys.argv[1]+"/build.json";d=json.load(open(p,encoding="utf-8"));'
KT='import sys;p=sys.argv[1]+"/app/src/main/java/com/diegonmarcos/cloudme/%s";s=open(p,encoding="utf-8").read();'
mut "a declared page with no size" "${PS}d['pages'].pop('ig2')$W" S1
mut "a page measured at another URL" "${PS}d['pages']['ig2']['url']='https://example.org/'$W" S1
mut "0 bytes with no reason" "${PS}d['pages']['ig2'].update(bytes=0,unmeasurable=[])$W" S1
mut "an entry for a page not declared" "${PS}d['pages']['ghost']=dict(d['pages']['ig2'])$W" S1
mut "a page-load-only measurement" "${PS}d['totals'].update(unique_bytes=300*1024*1024,unique_video_files=0)$W" S2
mut "the Configs page undeclared" "${BJ}[s['pages'].remove(p) for s in d['ui']['sections'] if s['id']=='configs' for p in list(s['pages']) if p['id']=='cache']$W" S3
mut "the fragment unmapped" "$(printf "$KT" SectionScreen.kt)s=s.replace('\"cache_manager\" -> CacheManagerScreen(modifier)','');open(p,'w',encoding='utf-8').write(s)" S3
mut "no folder breakdown" "$(printf "$KT" CacheManagerScreen.kt)s=s.replace('CacheManagerModel.bucketSpecs(','listOf<CacheManagerModel.FolderSpec>(');open(p,'w',encoding='utf-8').write(s)" S3
mut "the page waits for the whole measurement again" "$(printf "$KT" CacheManagerScreen.kt)s=s.replace('item(key = \"totals\") {','if (sc.passes == 0) { item { Text(\"Measuring the device\") }; return@LazyColumn }; item(key = \"totals\") {');open(p,'w',encoding='utf-8').write(s)" S4
mut "a read has no time limit" "$(printf "$KT" CacheScan.kt)s=s.replace('withTimeoutOrNull(timeoutMs)','run');open(p,'w',encoding='utf-8').write(s)" S4
mut "every lookup parses its meta file again" "$(printf "$KT" CacheManagerScreen.kt)s=s.replace('store.withMemo(memo)','run');open(p,'w',encoding='utf-8').write(s)" S4
mut "Copy as Markdown is gone" "$(printf "$KT" CacheManagerScreen.kt)s=s.replace('CacheExport.markdown(report())','\"\"');open(p,'w',encoding='utf-8').write(s)" S4
mut "the page table is gone" "$(printf "$KT" CacheManagerScreen.kt)s=s.replace('CacheManagerModel.table(pages, st.sizes','listOf<CacheManagerModel.TableRow>(); listOf(pages, st.sizes');open(p,'w',encoding='utf-8').write(s)" S4
mut "data/no_backup is one unexplained row again" "$(printf "$KT" CacheManagerScreen.kt)s=s.replace('CacheManagerModel.namedStore(CacheManagerModel.APK_STORE_LABEL','listOf(CacheManagerModel.APK_STORE_LABEL');open(p,'w',encoding='utf-8').write(s)" S4
mut "the CSV export is gone" "$(printf "$KT" CacheManagerScreen.kt)s=s.replace('CacheExport.csv(it)','it.app');open(p,'w',encoding='utf-8').write(s)" S4
mut "the background job fills lazy pages too" "$(printf "$KT" LnktreeWeb.kt)s=s.replace('LoadPolicy.current(applicationContext).background(every)','every');open(p,'w',encoding='utf-8').write(s)" S5
mut "the background job is scheduled under Lazy load" "$(printf "$KT" LnktreeWeb.kt)s=s.replace('if (!LoadPolicy.current(ctx).anyBackground) { cancel(ctx); return }','');open(p,'w',encoding='utf-8').write(s)" S5
mut "the pager fills lazy pages off screen" "$(printf "$KT" SectionScreen.kt)s=s.replace(', lazy = { LoadPolicy.current(ctx).lazy(it) }','');open(p,'w',encoding='utf-8').write(s)" S5
mut "the queue ignores the lazy pages" "$(printf "$KT" PageFetchQueue.kt)s=s.replace('this.order.filterNot(lazy)','this.order');open(p,'w',encoding='utf-8').write(s)" S5
mut "the switch is not kept" "$(printf "$KT" CacheManagerScreen.kt)s=s.replace('LoadPolicy.set(ctx, c)','Unit');open(p,'w',encoding='utf-8').write(s)" S5
mut "no per-page override" "$(printf "$KT" CacheManagerScreen.kt)s=s.replace('load.withPage(p.id, m)','load');open(p,'w',encoding='utf-8').write(s)" S5
mut "a per-page Prefetch does not keep the job under Lazy load" "$(printf "$KT" LoadPolicy.kt)s=s.replace(' || overrides.values.any { it == Mode.PREFETCH }','');open(p,'w',encoding='utf-8').write(s)" S5
mut "the last answers are not kept" "$(printf "$KT" CacheScan.kt)s=s.replace('k.save(snap)','Unit');open(p,'w',encoding='utf-8').write(s)" S4
mut "the scan timeout is not declared" "${BJ}d['ui']['lnktree_cache'].pop('manager')$W" S4
mut "no site storage cap" "${BJ}d['ui']['lnktree_cache'].pop('site_storage')$W" S3
[ "$n" -eq 0 ] && echo "PASS  #2028 page sizes and the Configs cache manager" || exit 1
