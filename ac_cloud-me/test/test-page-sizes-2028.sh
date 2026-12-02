#!/usr/bin/env bash
# #2028 the declared page sizes and the Configs page that shows them.
#   S1 measured   every https page the page cache covers has a measured size in data/web/page-sizes.json (data/regen-page-sizes.py --check);
#                 a page with 0 bytes carries the recorded reason; no entry is left for a page that is no longer declared
#   S2 whole      the measurement counts the media named in data files: its unique total is far above a page-load-only figure and names videos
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
for needle, why in (("PageSizes.ASSET", "the declared sizes"), ("CacheManagerModel.buckets(", "the folder breakdown"), ("queryStatsForPackage", "Android's own storage numbers"), ("clearPageExclusive", "Clear one"),
                    ("LnktreeCache.refill(", "Refresh one"), ("clearAll()", "Clear all"), ("SiteStorage.clear(o)", "Clear one origin"), ("CacheManagerModel.policy(cfg)", "the policy")):
    if needle not in scr: E("S3", "the Configs page lost %s (%s)" % (why, needle))
if not ((b["ui"]["lnktree_cache"].get("site_storage") or {}).get("max_mb_per_origin", 0) > 0): E("S3", "site_storage.max_mb_per_origin is not declared")
if "SiteStorage.enforce(cfg)" not in read("LnktreeWeb.kt"): E("S3", "the site storage cap is not enforced at start")
PY
) }
n=0
out="$(check "$PWD")"
if [ -n "$out" ]; then echo "$out" | sed 's/^/FAIL  /'; n=1; fi
mut() { # name, python mutation, expected key
  T="$(mktemp -d)"; mkdir -p "$T/app/src/main/java/com/diegonmarcos" "$T/data/web" "$T/data/ui"; cp build.json "$T/"; cp data/regen-page-sizes.py "$T/data/"; cp data/web/page-sizes.json "$T/data/web/"
  cp -r data/ui/. "$T/data/ui/"; cp -r app/src/main/java/com/diegonmarcos/cloudme "$T/app/src/main/java/com/diegonmarcos/"
  python3 -I -c "$2" "$T"
  if check "$T" | grep -q "^$3"; then :; else echo "FAIL  mutation stayed green: $1 (wanted $3)"; n=1; fi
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
mut "no folder breakdown" "$(printf "$KT" CacheManagerScreen.kt)s=s.replace('CacheManagerModel.buckets(','listOf<CacheManagerModel.Bucket>(');open(p,'w',encoding='utf-8').write(s)" S3
mut "no site storage cap" "${BJ}d['ui']['lnktree_cache'].pop('site_storage')$W" S3
[ "$n" -eq 0 ] && echo "PASS  #2028 page sizes and the Configs cache manager" || exit 1
