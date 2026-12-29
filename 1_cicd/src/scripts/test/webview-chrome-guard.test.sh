#!/usr/bin/env bash
# webview-chrome-guard.test: prove cloud-android-webview-chrome-guard.py FAILS on each defect and PASSES a clean fleet (#2042, #2045).
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
GUARD="$ROOT/1_cicd/src/scripts/cloud-android-webview-chrome-guard.py"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
WORK="$(mktemp -d)"
trap 'rm -rf "${WORK:?}"' EXIT
BRIDGE="ab_cloud-libs-shared/libs/bottomnav/src/androidMain/kotlin/com/diegonmarcos/superapp/bottomnav/ChromeWebScroll.kt"
APP="ac_cloud-demo/app/src/main/java/demo"

fixture() {  # $1 = dir
  mkdir -p "$1/$(dirname "$BRIDGE")" "$1/$APP" "$1/1_cicd/src/data"
  # the bridge as the real one shapes it: attach re-installs both listeners, hostTouch chains the host after the bridge
  cp "$ROOT/$BRIDGE" "$1/$BRIDGE"
  cat > "$1/$APP/Page.kt" <<'KT'
// a comment may say view.setOnTouchListener { } on a bridged page
fun page(c: Context, collapse: BottomNavCollapse?) = CloudWeb.create(c, WebProfile.APP_PAGE).also { w ->
    ChromeWebScroll.attach(w, collapse)
    ChromeWebScroll.hostTouch(w) { _, _ -> false }
}
KT
  echo 'fun sheet(c: Context) = CloudWeb.create(c, WebProfile.BROWSER)' > "$1/$APP/Sheet.kt"
  echo 'fun todo(c: Context) = CloudWeb.create(c, WebProfile.APP_PAGE)' > "$1/$APP/Todo.kt"
  # #2045 a page of a VIEW shell: the shell's island driver measures the content host, the page never attaches
  echo 'class Frag { fun web(c: Context) = CloudWeb.create(c, WebProfile.APP_PAGE) }' > "$1/$APP/Frag.kt"
  echo 'fun configure(nav: BottomNavIslandView, content: ViewGroup) { nav.collapseOnScrollIn(content) }' > "$1/$APP/Shell.kt"
  echo 'fun other(v: View) { v.setOnTouchListener { _, _ -> false } }' > "$1/$APP/Other.kt"
  cat > "$1/1_cicd/src/data/webview-guard.json" <<JSON
{"lib": "ab_cloud-libs-shared/libs/web-core", "exclude": ["ac_cloud-vendored"], "pending": [],
 "usages": [{"app": "Demo", "usage": "page", "profile": "APP_PAGE", "file": "$APP/Page.kt", "chrome": "bridge"},
            {"app": "Demo", "usage": "sheet", "profile": "BROWSER", "file": "$APP/Sheet.kt", "chrome": "none"},
            {"app": "Demo", "usage": "todo", "profile": "APP_PAGE", "file": "$APP/Todo.kt", "chrome": "none"},
            {"app": "Demo", "usage": "frag", "profile": "APP_PAGE", "file": "$APP/Frag.kt", "chrome": "view-shell", "shell": "$APP/Shell.kt"}]}
JSON
}
expect() {  # name want(0|1) dir
  python3 -I "$GUARD" "$3" >"$WORK/out" 2>&1; local rc=$?
  [ "$rc" = "$2" ] && ok "$1" || { fail "$1 (exit $rc, wanted $2)"; cat "$WORK/out"; }
}
edit() {  # name file python-expression on string s
  local d="$WORK/$1"; fixture "$d"
  python3 -I -c "import sys; f=sys.argv[1]; s=open(f).read(); $3; open(f,'w').write(s)" "$d/$2"
  expect "$1 fails" 1 "$d"
}
policy() {  # name python-expression editing dict p
  local d="$WORK/$1"; fixture "$d"
  python3 -I -c "import json,sys; f=sys.argv[1]; p=json.load(open(f)); $2; json.dump(p, open(f,'w'))" "$d/1_cicd/src/data/webview-guard.json"
  expect "$1 fails" 1 "$d"
}

fixture "$WORK/clean"; expect "clean fleet passes (a listener on a file with no bridge is not ours)" 0 "$WORK/clean"
# the #2042 regression: the pull-to-refresh probe set over the bridge
edit host-sets-touch-listener  "$APP/Page.kt" 's = s.replace("ChromeWebScroll.hostTouch(w)", "w.setOnTouchListener")'
edit host-sets-scroll-listener "$APP/Page.kt" 's = s.replace("ChromeWebScroll.hostTouch(w) { _, _ -> false }", "w.setOnScrollChangeListener { _, _, _, _, _ -> }")'
edit host-sets-listener-object "$APP/Page.kt" 's = s.replace("ChromeWebScroll.hostTouch(w) { _, _ -> false }", "w.setOnTouchListener(object : View.OnTouchListener { })")'
# a "*/*" MIME filter (WebPage's picker) before the override must not read as a comment that hides it
edit override-after-mime-glob  "$APP/Page.kt" 's = s.replace("ChromeWebScroll.hostTouch(w)", "pick(arrayOf(\"text/plain\", \"*/*\")); w.setOnTouchListener")'
edit bridge-not-reinstalled    "$BRIDGE" 's = s.replace("        webView.setOnTouchListener(feed)\n        feed.target = collapse", "        feed.target = collapse")'
edit bridge-no-hosttouch       "$BRIDGE" 's = s.replace("fun hostTouch(", "fun hostTouchGone(")'
edit bridge-drops-host         "$BRIDGE" 's = s.replace("return host?.onTouch(v, e) ?: false", "return false")'
edit bridged-page-unwired      "$APP/Page.kt" 's = s.replace("ChromeWebScroll.attach(w, collapse)", "")'
# #2045 every page is wired: a page declared pending is refused, wired or not
policy pending-declared        'p["usages"][2]["chrome"] = "pending"'
# a View-shell page: its shell must drive the bar, and the page must not take the driver's slot with the bridge
policy view-shell-no-shell     'del p["usages"][3]["shell"]'
policy view-shell-missing-shell 'p["usages"][3]["shell"] = "nowhere/Shell.kt"'
edit view-shell-unwired        "$APP/Shell.kt" 's = s.replace("nav.collapseOnScrollIn(content)", "// nav.collapseOnScrollIn(content)")'
edit view-shell-page-attaches  "$APP/Frag.kt" 's = s.replace("WebProfile.APP_PAGE)", "WebProfile.APP_PAGE).also { ChromeWebScroll.attach(it, null) }")'
policy no-chrome-declared      'del p["usages"][1]["chrome"]'
policy unknown-chrome          'p["usages"][1]["chrome"] = "maybe"'

echo "webview-chrome-guard.test: $FAILURES failure(s)"
exit $((FAILURES > 0))
