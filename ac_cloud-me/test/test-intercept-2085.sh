#!/usr/bin/env bash
# Tester (#2085): the page cache never hands a WebView an answer that fails its load, and a page whose own network load failed is not left on the
# WebView's error page (VCard Professional showed "Web page not available ... net::ERR_CONNECTION_ABORTED" on a phone that was online).
#   I1 guard     every WebResourceResponse LnktreeWeb.kt builds from a cached answer is an InterceptGuard reply (rangeOf's 206 is the one direct
#                build, from a stream it opened under runCatching); intercept runs the resolver's answer through InterceptGuard.reply(served, isMain)
#   I2 rule      InterceptGuard.reply: null for a missing answer, a status outside 200..599, a 3xx, 204/205, a main frame that is not MainCopy.servable
#                or has no mime, a body that is not a file; it never throws (runCatching)
#   I3 offline   a failed main frame comes back with its stored copy: intercept takes the one-shot OfflineFallback flag for the main frame and passes
#                it to LnktreeResolver.serve, which answers a MainCopy.servable stored page as offline-cache
#   I4 page      WebPage arms the fallback (OfflineFallback.network + LnktreeCache.armOffline) before it shows MAINFRAME_ERROR, marks the kept
#                WebView failed, and a kept WebView marked failed is loaded again (keptNeedsReload with the failed flag)
#   I5 jvm       InterceptAbort2085Test holds the reproduction and the main-frame guard over every strategy, stored state and network answer
# Each check is proven red by a mutation of a copy.   Usage: test-intercept-2085.sh   |   test-intercept-2085.sh --check DIR
set -u
APP="$(cd "$(dirname "$0")/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
check() { python3 -I - "$1" <<'PY'
import os, re, sys
app = sys.argv[1]; K = os.path.join(app, "app/src/main/java/com/diegonmarcos/cloudme")
def E(c, m): print("%s\t%s" % (c, m))
def T(p):
    try: return open(p, encoding="utf-8").read()
    except OSError: return ""
def fn(src, head):
    """The body of the first declaration starting with head, up to the next top-level-ish declaration at the same indent."""
    i = src.find(head)
    if i < 0: return ""
    ind = src.rfind("\n", 0, i) + 1; pad = src[ind:i]
    m = re.compile(r"\n" + re.escape(pad) + r"(?:fun |/\*\*|private fun |val |@)").search(src, i + len(head))
    return src[i:m.start() if m else len(src)]
web, cache, page = T(os.path.join(K, "LnktreeWeb.kt")), T(os.path.join(K, "LnktreeCache.kt")), T(os.path.join(K, "WebPage.kt"))
test = T(os.path.join(app, "app/src/test/java/com/diegonmarcos/cloudme/InterceptAbort2085Test.kt"))
# I1
inter = fn(web, "fun intercept(")
if "InterceptGuard.reply(served, isMain)" not in inter: E("I1", "intercept does not run its answer through InterceptGuard.reply(served, isMain)")
for m in re.finditer(r"WebResourceResponse\(([^\n]*)", web):
    args = m.group(1)
    if args.startswith("it.mime, it.encoding, it.status, it.reason, it.headers, it.body)"): continue
    if '206, "Partial Content"' in args and "body)" in args: continue
    E("I1", "a WebResourceResponse is built from a cached answer without InterceptGuard: " + args[:90])
rng = fn(web, "fun rangeOf(")
if "runCatching { e.body.inputStream()" not in rng: E("I1", "rangeOf opens the stored body outside runCatching")
# I2
g = fn(cache, "object InterceptGuard")
for need, why in [("= runCatching {", "it may throw"), ("s.status !in 200..599", "a status outside 200..599 passes"), ("s.status in 300..399", "a 3xx passes"),
                  ("s.status == 204", "a 204 passes"), ("if (isMain && (!MainCopy.servable(s.status, s.body.length()) || s.mime.isBlank())) return null", "a main frame that is not a page passes"),
                  ("if (!s.body.isFile) return null", "a body that is not a file passes")]:
    if need not in g: E("I2", "InterceptGuard.reply: " + why)
if re.search(r'else -> ""', fn(g, "fun reason(")) or "fun reason(" not in g: E("I2", "a reason phrase may be empty")
# I3
if "isMain && offline.take(pageId)" not in inter or "}, pageUrl, fallback)" not in inter: E("I3", "intercept does not pass the one-shot offline flag of the main frame to the resolver")
srv = fn(cache, "fun serve(\n        pageId: String")
if not re.search(r"if \(offline && pageUrl != null && CacheKey\.normalize\(url\) == CacheKey\.normalize\(pageUrl\)\)\s*\n\s*store\.get\(pageId, url\)\?\.takeIf \{ MainCopy\.servable\(it\.status, it\.body\.length\(\)\) \}\?\.let \{ return Served\([^\n]*\"offline-cache\"", srv):
    E("I3", "LnktreeResolver.serve does not answer a failed main frame with its stored copy")
# I4
err = fn(page, "override fun onReceivedError(")
a, b = err.find("LnktreeCache.armOffline(ctx, pageId, url)"), err.find("MAINFRAME_ERROR")
if a < 0 or "OfflineFallback.network(error?.errorCode" not in err or b < 0 or a > b: E("I4", "a network failure of the main frame is not answered by the offline fallback before the error")
if "holder!!.failed.add(url)" not in err: E("I4", "a failed main frame does not mark the kept WebView")
if "WebLoadState.keptNeedsReload(progress, r, failed)" not in page: E("I4", "a kept WebView left on a failed load is not loaded again")
if "progress >= 100 && (failed || isBlank(jsResult))" not in page: E("I4", "keptNeedsReload ignores the failed flag")
# I5
for t in ["no interception path returns a null, empty or invalid response for a main frame", "the failing condition", "a kept WebView left on the error page"]:
    if t not in test: E("I5", "InterceptAbort2085Test lacks: " + t)
PY
}
if [ "${1:-}" = --check ]; then o=$(check "${2:-$APP}"); [ -z "$o" ] && exit 0; echo "$o"; exit 1; fi
o=$(check "$APP"); if [ -z "$o" ]; then ok "the tree passes I1-I5"; else bad "the tree:"; echo "$o"; fi
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mut() {
  rm -rf "$T/app"; mkdir -p "$T/app/app/src/main/java/com/diegonmarcos" "$T/app/app/src/test/java/com/diegonmarcos/cloudme"
  cp -r "$APP/app/src/main/java/com/diegonmarcos/cloudme" "$T/app/app/src/main/java/com/diegonmarcos/"
  cp "$APP/app/src/test/java/com/diegonmarcos/cloudme/InterceptAbort2085Test.kt" "$T/app/app/src/test/java/com/diegonmarcos/cloudme/"
  python3 -I -c "$3" "$T/app" || { bad "mutation did not apply: $1"; return; }
  r=$(check "$T/app" | cut -f1 | sort -u | tr '\n' ' ')
  case " $r" in *" $2 "*) ok "mutation red ($2): $1";; *) bad "mutation stayed green: $1 (wanted $2, got '$r')";; esac; }
KT='import sys;p=sys.argv[1]+"/app/src/main/java/com/diegonmarcos/cloudme/%s";s=open(p,encoding="utf-8").read();o=s;'
WS=';assert s!=o;open(p,"w",encoding="utf-8").write(s)'
mut "the pre-#2085 intercept answer (served.body.inputStream(), no guard)" I1 "$(printf "$KT" LnktreeWeb.kt)s=s.replace('return reply?.let { WebResourceResponse(it.mime, it.encoding, it.status, it.reason, it.headers, it.body) }','if (served == null) return null; return WebResourceResponse(served.mime, served.encoding, served.status, if (served.status == 200) \"OK\" else \"Not Found\", mapOf(\"Access-Control-Allow-Origin\" to \"*\"), served.body.inputStream())')$WS"
mut "the guard is not called" I1 "$(printf "$KT" LnktreeWeb.kt)s=s.replace('InterceptGuard.reply(served, isMain)','served?.let { InterceptGuard.Reply(it.mime, it.encoding, it.status, \"OK\", emptyMap(), it.body.inputStream()) }')$WS"
mut "the service-worker answer skips the guard" I1 "$(printf "$KT" LnktreeWeb.kt)s=s.replace('return InterceptGuard.reply(r, false)?.let { WebResourceResponse(it.mime, it.encoding, it.status, it.reason, it.headers, it.body) }','return r?.let { WebResourceResponse(it.mime, it.encoding, 200, \"OK\", mapOf(), it.body.inputStream()) }')$WS"
mut "rangeOf opens a removed body" I1 "$(printf "$KT" LnktreeWeb.kt)s=s.replace('runCatching { e.body.inputStream().also { it.skip(a) } }.getOrNull() ?: return null','e.body.inputStream().also { it.skip(a) }')$WS"
mut "a main frame with an empty body passes" I2 "$(printf "$KT" LnktreeCache.kt)s=s.replace('        if (isMain && (!MainCopy.servable(s.status, s.body.length()) || s.mime.isBlank())) return null\n','')$WS"
mut "a 3xx passes" I2 "$(printf "$KT" LnktreeCache.kt)s=s.replace(' || s.status in 300..399','')$WS"
mut "the guard may throw" I2 "$(printf "$KT" LnktreeCache.kt)s=s.replace('headers: Map<String, String> = mapOf(\"Access-Control-Allow-Origin\" to \"*\")): Reply? = runCatching {','headers: Map<String, String> = mapOf(\"Access-Control-Allow-Origin\" to \"*\")): Reply? = run {').replace('s.body.inputStream())\n    }.getOrNull()','s.body.inputStream())\n    }')$WS"
mut "a removed body passes" I2 "$(printf "$KT" LnktreeCache.kt)s=s.replace('        if (!s.body.isFile) return null\n','')$WS"
mut "the fallback flag is never taken" I3 "$(printf "$KT" LnktreeWeb.kt)s=s.replace('isMain && offline.take(pageId)','false')$WS"
mut "the resolver ignores the fallback" I3 "$(printf "$KT" LnktreeCache.kt)s=s.replace('if (offline && pageUrl != null','if (false && offline && pageUrl != null')$WS"
mut "the error shows before the fallback is tried" I4 "$(printf "$KT" WebPage.kt)s=s.replace('LnktreeCache.armOffline(ctx, pageId, url)','false')$WS"
mut "a failed load does not mark the kept WebView" I4 "$(printf "$KT" WebPage.kt)s=s.replace('if (cached) holder!!.failed.add(url)','if (cached) Unit')$WS"
mut "a kept error page is left on screen (pre-#2085)" I4 "$(printf "$KT" WebPage.kt)s=s.replace('progress >= 100 && (failed || isBlank(jsResult))','progress >= 100 && isBlank(jsResult)')$WS"
mut "the guard test is dropped" I5 'import sys;p=sys.argv[1]+"/app/src/test/java/com/diegonmarcos/cloudme/InterceptAbort2085Test.kt";s=open(p).read();open(p,"w").write(s.replace("no interception path returns","x"))'
echo "$PASS passed, $FAIL failed"; [ "$FAIL" -eq 0 ]
