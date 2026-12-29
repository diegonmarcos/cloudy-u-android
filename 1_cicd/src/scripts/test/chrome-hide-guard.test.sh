#!/usr/bin/env bash
# chrome-hide-guard.test -- #2099: prove cloud-android-chrome-hide-guard.py is GREEN on the real tree and on a synthetic fleet that
# draws its chrome through the shared libs, and goes RED, NAMING the rule, on every planted defect: a lib that lost the one hide
# state (CH0), an app with no shared hide owner (CH1), an app drawing a top bar / FAB / bottom bar / tab row / toolbar of its own
# (CH2, comments excepted), a lost wrapper, its own hide motion (CH3), a View shell reserving room it never releases (CH4), a
# stale or miscounted known_offenders entry (CH5), #2099 a View shell that never feeds the island the window's touch (CH6), and an app
# with its own scroll-to-hide step or reveal instead of the lib's one gesture machine (CH7), plus the machine's own wiring in the lib
# (CH0). A guard only ever watched passing proves nothing.
# python3 and coreutils only; no network, no build.
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
GUARD="$ROOT/1_cicd/src/scripts/cloud-android-chrome-hide-guard.py"
DATA=1_cicd/src/data/chrome-hide.json
NAVSHAPE=1_cicd/src/data/nav-shape.json
for f in "$GUARD" "$ROOT/$DATA" "$ROOT/$NAVSHAPE"; do
    [ -f "$f" ] || { echo "ERROR missing source: $f - this test is unrun, not passing"; exit 1; }
done
export PYTHONDONTWRITEBYTECODE=1
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
T="$WORK/t"
FIX=ac_cloud-fix

# ── (1) the real tree ──
out="$(cd "$ROOT" && python3 -I "$GUARD" . 2>&1)"; rc=$?
if [ "$rc" -eq 0 ]; then ok "the real tree passes ($(tail -1 <<<"$out"))"; else fail "the real tree is red (rc=$rc)"; printf '%s\n' "$out" | grep FAIL | head; fi

# ── (2) a synthetic fleet: the real lib files the guard reads, one clean app ──
fresh() {
    rm -rf "$T"; mkdir -p "$T/1_cicd/src/data" "$T/$FIX/app/src/main/kotlin" "$T/$FIX/app/src/main/res/layout"
    cp "$ROOT/$NAVSHAPE" "$T/$NAVSHAPE"
    python3 - "$ROOT/$DATA" "$T/$DATA" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
d["known_offenders"], d["wrapped"], d["owners"] = {}, {}, {}
json.dump(d, open(sys.argv[2], "w"))
PY
    python3 - "$ROOT" "$T" <<'PY'
import json, os, shutil, sys
root, t = sys.argv[1:3]
for item in json.load(open(os.path.join(t, "1_cicd/src/data/chrome-hide.json")))["lib"]:
    dst = os.path.join(t, item["file"]); os.makedirs(os.path.dirname(dst), exist_ok=True)
    shutil.copy(os.path.join(root, item["file"]), dst)
PY
    cat > "$T/$FIX/build.json" <<'J'
{"ui": {"bottom_nav": ["a", "b"], "default_section": "a", "sections": [{"id": "a"}, {"id": "b"}]}}
J
    cat > "$T/$FIX/app/src/main/kotlin/Main.kt" <<'K'
package fix
// a comment may name TopAppBar, FloatingActionButton and BottomNavigationView: prose is not a widget
fun shell() { NavBarBottomHost(entries, selected, onSelect) { Page() } }
K
}
run() { (cd "$T" && python3 -I "$GUARD" . 2>&1); }
green() { local label="$1" out; out="$(run)"; if [ $? -eq 0 ]; then ok "$label -> green"; else fail "$label expected green: $(grep FAIL <<<"$out" | head -2)"; fi; }
red() { local label="$1" rule="$2" out; out="$(run)"; if [ $? -ne 0 ] && grep -q "FAIL $rule" <<<"$out"; then ok "$label -> red $rule"; else fail "$label expected red $rule, got: $(tail -2 <<<"$out")"; fi; }
mutate() { python3 - "$@" <<'PY'
import sys
p, old, new = sys.argv[1:4]
s = open(p).read()
if old not in s: sys.exit("mutation target missing in %s: %r" % (p, old))
open(p, "w").write(s.replace(old, new))
PY
}
L=ab_cloud-libs-shared/libs/bottomnav/src

fresh; green "a clean app on the shared Compose host (comments naming widgets are not findings)"

fresh; mutate "$T/$L/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/PageTabs.kt" "    HideWithChrome {" "    run {"; red "the pill strips stop following the hide state" CH0
fresh; mutate "$T/$L/androidMain/kotlin/com/diegonmarcos/superapp/bottomnav/BottomNavIslandView.kt" "releaseContentRoom(away)" "Unit"; red "the island stops releasing the content's room" CH0
fresh; mutate "$T/$L/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/NavChromeScroll.kt" "hidden: Boolean = chromeHidden()," "hidden: Boolean = false,"; red "ChromeBarVisibility stops defaulting to the shared state" CH0
fresh; rm "$T/$L/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/ChromeHide.kt"; red "the hide state file is gone" CH0

fresh; mutate "$T/$FIX/app/src/main/kotlin/Main.kt" "NavBarBottomHost(" "OwnBar("; red "an app whose bottom bar is not the shared host" CH1
TOUCH='override fun dispatchTouchEvent(ev: MotionEvent): Boolean { nav.onWindowTouch(ev); return super.dispatchTouchEvent(ev) }'
fresh; printf 'fun shell(nav: BottomNavIslandView) { nav.collapseOnScrollIn(content) }\n%s\n' "$TOUCH" > "$T/$FIX/app/src/main/kotlin/Main.kt"; green "a View shell on the shared island with collapseOnScrollIn, the window's touch fed to it"
fresh; printf 'fun shell(nav: BottomNavIslandView) { }\n' > "$T/$FIX/app/src/main/kotlin/Main.kt"; red "a View shell that never hands its content to the island" CH1

for w in "TopAppBar(" "CenterAlignedTopAppBar(" "LargeTopAppBar(" "FloatingActionButton(" "ExtendedFloatingActionButton(" "NavigationBar(" "BottomAppBar(" "TabRow(" "ScrollableTabRow("; do
    fresh; printf 'fun page() { %s }\n' "$w" > "$T/$FIX/app/src/main/kotlin/Page.kt"; red "an app draws $w itself" CH2
done
fresh; printf '<com.google.android.material.appbar.MaterialToolbar android:id="@+id/bar"/>\n' > "$T/$FIX/app/src/main/res/layout/a.xml"; red "an app inflates a MaterialToolbar" CH2
fresh; printf '<com.google.android.material.tabs.TabLayout android:id="@+id/tabs"/>\n' > "$T/$FIX/app/src/main/res/layout/a.xml"; red "an app inflates a TabLayout" CH2
fresh; printf '<com.google.android.material.floatingactionbutton.FloatingActionButton android:id="@+id/f"/>\n' > "$T/$FIX/app/src/main/res/layout/a.xml"; red "an app inflates a FloatingActionButton" CH2
TB='<androidx.coordinatorlayout.widget.CoordinatorLayout><AppBarLayout><com.google.android.material.appbar.MaterialToolbar android:id="@+id/t"/></AppBarLayout><View app:layout_behavior="@string/appbar_scrolling_view_behavior"/></androidx.coordinatorlayout.widget.CoordinatorLayout>'
FOLLOW='fun onResume() { ChromeAppBar.follow(binding.t) }'
fresh; printf '%s\n' "$TB" > "$T/$FIX/app/src/main/res/layout/a.xml"; printf '%s\n' "$FOLLOW" > "$T/$FIX/app/src/main/kotlin/Act.kt"; green "a MaterialToolbar handed to ChromeAppBar.follow hides on scroll under the policy"
fresh; printf '%s\n' "$TB" > "$T/$FIX/app/src/main/res/layout/a.xml"; red "a toolbar nobody hands to ChromeAppBar.follow stays pinned" CH2
fresh; printf '%s\n' "$TB" > "$T/$FIX/app/src/main/res/layout/a.xml"; printf '%s\n' "${TB//t\"/u\"}" > "$T/$FIX/app/src/main/res/layout/b.xml"; printf '%s\n' "$FOLLOW" > "$T/$FIX/app/src/main/kotlin/Act.kt"; red "two toolbar layouts, one follow call" CH2
fresh; printf '%s\n' "${TB/appbar_scrolling_view_behavior/other}" > "$T/$FIX/app/src/main/res/layout/a.xml"; printf '%s\n' "$FOLLOW" > "$T/$FIX/app/src/main/kotlin/Act.kt"; red "follow with no scrolling view that takes the room" CH2
fresh; printf '%s<FloatingActionButton/>\n' "$TB" > "$T/$FIX/app/src/main/res/layout/a.xml"; printf '%s\n' "$FOLLOW" > "$T/$FIX/app/src/main/kotlin/Act.kt"; red "a bare FAB beside a followed toolbar" CH2
# the policy gate: an XML toolbar that hides whatever the owner chose (scroll-hide off must pin it) is a lib defect
fresh; mutate "$T/$L/androidMain/kotlin/com/diegonmarcos/superapp/bottomnav/ChromeAppBar.kt" "if (policy == ChromeScrollPolicy.Hide) SCROLL" "if (true) SCROLL"; red "ChromeAppBar hides regardless of the scroll-hide setting" CH0
fresh; printf '<!-- the old BottomNavigationView is gone -->\n<FrameLayout/>\n' > "$T/$FIX/app/src/main/res/layout/a.xml"; green "an XML comment naming a widget is not a finding"

# a call wrapped in the lib's ChromeBarVisibility is clean without any ledger; an unwrapped second call in the same file is not
fresh; printf 'import x.TopAppBar\nfun page() { ChromeBarVisibility { TopAppBar(a) } }\n' > "$T/$FIX/app/src/main/kotlin/Page.kt"; green "a TopAppBar call inside ChromeBarVisibility (import lines are not calls)"
fresh; printf 'fun page() { ChromeBarVisibility { TopAppBar(a) }\n TopAppBar(b) }\n' > "$T/$FIX/app/src/main/kotlin/Page.kt"; red "one wrapped and one bare TopAppBar in a file" CH2
fresh; printf 'fun page() { ChromeBarVisibility { LargeTopAppBar(a) }\n FloatingActionButton(onClick) }\n' > "$T/$FIX/app/src/main/kotlin/Page.kt"; red "a bare FAB next to a wrapped top bar" CH2

# a wrapper that holds, and the same wrapper after its needle is lost
wrap() { python3 - "$T/$DATA" "$FIX" <<'PY'
import json, sys
p, app = sys.argv[1:3]; d = json.load(open(p))
d["wrapped"][app] = {"files": {app + "/app/src/main/kotlin/Page.kt": ["ChromeBarVisibility("]}, "why": "the FAB is inside the lib's ChromeBarVisibility"}
json.dump(d, open(p, "w"))
PY
}
fresh; printf 'fun page() { ChromeBarVisibility(m) { FloatingActionButton(onClick) } }\n' > "$T/$FIX/app/src/main/kotlin/Page.kt"; wrap; green "a FAB inside ChromeBarVisibility, named in wrapped"
fresh; printf 'fun page() { FloatingActionButton(onClick) }\n' > "$T/$FIX/app/src/main/kotlin/Page.kt"; wrap; red "the wrapper was lost" CH2

fresh; printf 'fun x(bar: View) { slideTopBar(bar, away) }\n' > "$T/$FIX/app/src/main/kotlin/Own.kt"; red "an app hides its top bar by its own function" CH3
fresh; printf 'fun x() { nav.onHiddenChange = { away -> bar.animate().translationY(if (away) -9f else 0f) } }\n' > "$T/$FIX/app/src/main/kotlin/Own.kt"; red "an app wires its own hide callback" CH3

SHELL="fun shell(nav: BottomNavIslandView) { nav.collapseOnScrollIn(c); ShellBottomNav.configure(nav, mode, findViewById(R.id.fragment_container)) }
$TOUCH"
LAYOUT='<FrameLayout android:id="@+id/fragment_container" android:paddingTop="40dp" android:paddingBottom="92dp"/>'
fresh; printf '%s\n' "$SHELL" > "$T/$FIX/app/src/main/kotlin/Main.kt"; printf '%s\n' "$LAYOUT" > "$T/$FIX/app/src/main/res/layout/m.xml"; green "a container's reserved room is handed to the island"
fresh; printf '%s\n' "$SHELL" > "$T/$FIX/app/src/main/kotlin/Main.kt"; printf '<FrameLayout android:id="@+id/overlay_container" android:paddingBottom="92dp"/>\n' > "$T/$FIX/app/src/main/res/layout/m.xml"; red "a second container reserves room the island never releases" CH4
fresh; printf '%s\n' "$SHELL" > "$T/$FIX/app/src/main/kotlin/Main.kt"; printf '<FrameLayout android:paddingBottom="92dp" android:id="@+id/detail_container"/>\n' > "$T/$FIX/app/src/main/res/layout/m.xml"; red "attribute order does not hide a reserved band" CH4

# #2099 CH6: a View shell on the shared island feeds it the window's touch, or the island cannot tell a held drag's reversal from a new gesture
fresh; printf 'fun shell(nav: BottomNavIslandView) { nav.collapseOnScrollIn(content) }\n' > "$T/$FIX/app/src/main/kotlin/Main.kt"; red "a View shell that never feeds the island the window's touch" CH6
fresh; printf 'fun shell(nav: BottomNavIslandView) { nav.collapseOnScrollIn(content) }\n// nav.onWindowTouch(ev) is fed elsewhere\n' > "$T/$FIX/app/src/main/kotlin/Main.kt"; red "a comment naming the touch feed is not a feed" CH6

# #2099 CH7: the gesture rule is the lib's one state machine; an app's own step or reveal is a finding (comments excepted)
OWN="$T/$FIX/app/src/main/kotlin/Own.kt"
fresh; printf 'fun x(dy: Int) { nav.collapsed = collapseFor(nav.collapsed, dy.toFloat()) }\n' > "$OWN"; red "an app steps the machine with collapseFor itself" CH7
fresh; printf 'fun x(c: BottomNavCollapse, d: Float) { val r = chromeGestureStep(policy, c.state, d, true, 1, 1) }\n' > "$OWN"; red "an app runs chromeGestureStep itself" CH7
fresh; printf 'fun x(c: Any, d: Float) { val s = chromeScrollStep(policy, state, d, true) }\n' > "$OWN"; red "an app runs chromeScrollStep itself" CH7
fresh; printf 'val l = View.OnScrollChangeListener { _, _, scrollY, _, oldScrollY -> island.collapsed = scrollY > oldScrollY }\n' > "$OWN"; red "an app writes the island's collapse from a scroll listener" CH7
fresh; printf 'override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset { pills.hidden = available.y < 0f; return Offset.Zero }\n' > "$OWN"; red "an app hides its pills from a nested-scroll delta" CH7
fresh; printf 'fun x(v: View) { v.chromeHideState().hidden = true }\n' > "$OWN"; red "an app writes the window's hide state" CH7
fresh; printf 'override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) { if (dy < 0) bottomBar.show() else bottomBar.hide() }\n' > "$OWN"; red "an app reveals its bar on any upward delta (the SuperApp's old defect)" CH7
fresh; printf 'fun x(delta: Float) { if (delta < 0f) toolbar.animate().translationY(0f) }\n' > "$OWN"; red "an app slides its toolbar back on any upward delta" CH7
fresh; printf 'fun x(dy: Int) { if (dy < 0) fab.isVisible = true }\n' > "$OWN"; red "an app shows its FAB on any upward delta" CH7
fresh; printf 'fun x(dy: Int) { if (dy < 0) collapse.restore() }\n' > "$OWN"; red "an app restores the shared collapse on any upward delta" CH7
fresh; printf '// once: if (dy < 0) bottomBar.show() and nav.collapsed = collapseFor(nav.collapsed, dy)\nfun x() { island.collapsed = true }\n' > "$OWN"; green "prose about a reveal, and a fixed collapse (Camera's icons-only island), are not an own scroll-hide"
fresh; printf 'fun x(dy: Int) { if (dy < 0) list.smoothScrollBy(0, dy) }\n' > "$OWN"; green "an upward delta that moves no bar is not a reveal"

# #2099 CH0: the lib's one gesture machine, and both of the island's channels and both watchers going through it
GI="$T/$L/androidMain/kotlin/com/diegonmarcos/superapp/bottomnav/BottomNavIslandView.kt"
fresh; mutate "$GI" "hideStep { gestures.onScrollDelta(delta) }" "run { collapsed = collapseFor(collapsed, delta) }"; red "the island's View channel reveals on any upward delta again" CH0
fresh; mutate "$GI" "hideStep { gestures.onPreScroll(available, source) }" "run { collapsed = collapseFor(collapsed, -available.y) }"; red "the island's Compose channel reveals on any upward delta again" CH0
fresh; mutate "$GI" "android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> hideStep { touch.onUp() }" "android.view.MotionEvent.ACTION_UP -> hideStep { touch.onUp() }"; red "the island never ends a cancelled gesture" CH0
fresh; mutate "$T/$L/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/NavUi.kt" "latch != NO_GESTURE && latch == gesture) return ChromeGestureStep(state, latch)" "false) return ChromeGestureStep(state, latch)"; red "the machine forgets which gesture hid the bars" CH0
fresh; mutate "$T/$L/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/BottomNavBar.kt" "public class ChromeTouchWatch(" "public class OwnTouchWatch("; red "the shared finger watcher is gone" CH0
fresh; mutate "$T/$L/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/NavChromeScroll.kt" "val watch = ChromeTouchWatch(collapse)" "val watch = OwnWatch(collapse)"; red "the Compose chrome watches the finger with a copy of its own" CH0

# the ratchet
ledger() { python3 - "$T/$DATA" "$FIX" "$1" "$2" <<'PY'
import json, sys
p, app, owner, files = sys.argv[1:5]; d = json.load(open(p))
e = {"reason": "a reason that is long enough to be a reason a reviewer can disagree with"}
if owner == "1": e["owner"] = True
if files != "0": e["widget_files"] = int(files)
d["known_offenders"][app] = e
json.dump(d, open(p, "w"))
PY
}
fresh; printf 'fun page() { TopAppBar() }\n' > "$T/$FIX/app/src/main/kotlin/Page.kt"; ledger 0 1; green "a ledgered offender with its exact file count"
fresh; printf 'fun page() { TopAppBar() }\n' > "$T/$FIX/app/src/main/kotlin/Page.kt"; ledger 0 2; red "a ledgered offender whose count is too high (a file migrated and not subtracted)" CH2
fresh; printf 'fun page() { TopAppBar() }\n' > "$T/$FIX/app/src/main/kotlin/Page.kt"; printf 'fun p2() { TopAppBar() }\n' > "$T/$FIX/app/src/main/kotlin/Page2.kt"; ledger 0 1; red "a ledgered offender grows a new offending file" CH2
fresh; ledger 1 0; red "an owner entry for an app that already has a shared owner is stale" CH5
fresh; mutate "$T/$FIX/app/src/main/kotlin/Main.kt" "NavBarBottomHost(" "OwnBar("; ledger 1 0; green "an app with no shared owner, ledgered"
fresh; python3 - "$T/$DATA" <<'PY'
import json, sys
p = sys.argv[1]; d = json.load(open(p)); d["known_offenders"]["ac_cloud-ghost"] = {"reason": "an app that is not in the tree, with a reason long enough to pass"}
json.dump(d, open(p, "w"))
PY
red "a ledger entry naming an app that does not exist" CH5

echo "----"
if [ "$FAILURES" -eq 0 ]; then echo "chrome-hide-guard.test: all cases passed"; exit 0; else echo "chrome-hide-guard.test: $FAILURES case(s) failed"; exit 1; fi
