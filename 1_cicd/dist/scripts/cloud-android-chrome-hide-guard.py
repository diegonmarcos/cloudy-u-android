# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-chrome-hide-guard.py ───
#!/usr/bin/env python3
"""
cloud-android-chrome-hide-guard - #2099: ONE hide state for every app's chrome, owned by the shared nav libs.

THE RULE (owner): a downward swipe hides every bar and every piece of top chrome (the top bar, the child-page pills, the
floating buttons, the bottom bar) together, and RELEASES their room to the content (it expands; nothing stays reserved as a
blank band); an upward swipe brings them back. It is the fleet default and no app writes code for it. The state lives in
libs:bottomnav (ChromeHideState / chromeHidden / HideWithChrome / ChromeBarVisibility, BottomNavIslandView's room release for
View shells, NavBarBottomHost's slot release for Compose shells); libs:ui-nav-bars reads it.

DECLARATION  1_cicd/src/data/chrome-hide.json

  CH0  the lib still ships the one hide state: every (file, needle) of chrome-hide.json::lib is present
       (the state, the pills reading it, the island writing it and releasing the content's room, the bars defaulting to it)
  CH1  every app that declares ui.bottom_nav has a hide OWNER in its own sources: the shared Compose host (NavBarBottomHost /
       NavBarBottom), or the shared View island (BottomNavIslandView with collapseOnScrollIn), or an owner named in
       chrome-hide.json::owners (a lib that draws the app's UI, its needles held). An app with none is an offender and must be
       in known_offenders (owner: true)
  CH2  no app draws top-bar / floating-button / bottom-bar widgets of its own (TopAppBar family, MaterialToolbar, FAB family,
       BottomNavigationView, NavigationBar, NavigationRail, BottomAppBar, TabLayout, TabRow family) outside the shared libs,
       comments blanked first. A Kotlin call counts only when it is not inside the lib's ChromeBarVisibility (a file with as many
       ChromeBarVisibility uses as widget calls is clean); layout XML has no wrapper (a MaterialToolbar over an appbar_scrolling_view_behavior view that the app hands to the lib's ChromeAppBar.follow( is the View-side hide, one call per layout, and is clean). An app whose scaffold wraps them in the lib's ChromeBarVisibility is named in `wrapped`
       (its needles held). Any other app with hits is an offender and must be in known_offenders with the exact file count
  CH3  no app writes its own hide motion: slideTopBar( / onHiddenChange = / a ViewPropertyAnimator on a bar's translationY by
       its own `away` state. The motion is the lib's (slideChromeBar)
  CH4  a View shell's content hosts reserve the bars' room in XML (a fixed android:paddingBottom on a *container view); each
       such container id is handed to the island (ShellBottomNav.configure) so the room is released while the bars are away
  CH6  #2099 a View shell that hands its content to the shared island (collapseOnScrollIn) feeds the window's touch to the island's
       gesture rule (`.onWindowTouch(`, from its Activity's dispatchTouchEvent): without it the island cannot tell a held drag's
       reversal from a new gesture
  CH7  #2099 no app implements its own scroll-to-hide step or reveal: the gesture rule (hide on a downward scroll, held hidden for the
       rest of that touch, revealed only by a scroll up in a later gesture) is libs:bottomnav's one state machine (BottomNavCollapse /
       chromeGestureStep, ChromeTouchWatch), read by the View island and the Compose chrome alike. Each regex of
       chrome-hide.json::own_reveal (an app calling the machine's step functions, writing a collapse or the window's hide state from a
       scroll value, or revealing a bar on an upward delta) is a finding in an app's Kotlin/Java, comments blanked

  `wrapped` names the files that wrap their widgets in the lib's ChromeBarVisibility (needles held); `covers_all` = a scaffold that
  every screen of the app draws its bars through, so the app's other files with widgets are covered by it

  known_offenders is a ratchet: an entry whose app now passes is STALE (delete it), and a file count that is not exact fails
  both ways (a new offender file, or a migrated file that was not subtracted).

Apps held: every aa_/ac_/ad_ app with a build.json, except the exempt ones of nav-shape.json (single screens, forks, terminals,
Tauri, Cordova web nav) and the apps with no bottom nav (ui.bottom_nav empty) for CH1.

USAGE  cloud-android-chrome-hide-guard.py [ROOT]
EXIT   0 ok, 1 at least one violation
"""
import json, os, re, sys

DATA = "1_cicd/src/data/chrome-hide.json"
NAVSHAPE = "1_cicd/src/data/nav-shape.json"
SKIP = {".git", "build", ".gradle", "node_modules", ".cxx", "test", "tests", "androidTest", "testFixtures", "walk-out-1952", "walk-out-1952b", "walk-out-core"}
EXTS = (".kt", ".java", ".xml")


def read(p):
    with open(p, encoding="utf-8", errors="replace") as h:
        return h.read()


def blank(text, xml):
    """text with comment content replaced by spaces (offsets and newlines kept); strings are left alone"""
    out, i, n = list(text), 0, len(text)

    def wipe(a, b):
        for k in range(a, b):
            if out[k] != "\n":
                out[k] = " "

    while i < n:
        if xml:
            if text.startswith("<!--", i):
                e = text.find("-->", i); e = n if e == -1 else e + 3
                wipe(i, e); i = e
            else:
                i += 1
            continue
        two = text[i:i + 2]
        if two == "//":
            e = text.find("\n", i); e = n if e == -1 else e
            wipe(i, e); i = e
        elif two == "/*":
            depth, j = 1, i + 2
            while j < n and depth:
                if text[j:j + 2] == "/*": depth, j = depth + 1, j + 2
                elif text[j:j + 2] == "*/": depth, j = depth - 1, j + 2
                else: j += 1
            wipe(i, j); i = j
        elif text[i] == '"':
            if text.startswith('"""', i):
                e = text.find('"""', i + 3); i = n if e == -1 else e + 3
            else:
                j = i + 1
                while j < n and text[j] not in '"\n': j += 2 if text[j] == "\\" else 1
                i = j + 1
        elif text[i] == "'":
            j = i + 1
            while j < n and text[j] not in "'\n": j += 2 if text[j] == "\\" else 1
            i = j + 1
        else:
            i += 1
    return "".join(out)


def sources(top):
    for d, dirs, files in os.walk(top):
        dirs[:] = [x for x in dirs if x not in SKIP]
        for f in files:
            if f.endswith(EXTS):
                yield os.path.join(d, f)


def code(path):
    return blank(read(path), path.endswith(".xml"))


CALL = None
FOLLOW_BUDGET = 0


def offends(path, c):
    """a file with a widget of its own: every Kotlin/Java CALL of one must sit in the lib's ChromeBarVisibility (imports and prose do not count);
    layout XML has no such wrapper, so any widget there is a finding"""
    if path.endswith(".xml"):
        # a MaterialToolbar in an AppBarLayout over a view with appbar_scrolling_view_behavior is the View-side hide when the app hands it
        # to the lib's ChromeAppBar.follow (scrolls away and returns under the fleet's scroll-hide policy, stays put when it is off); one
        # follow( call covers one layout
        global FOLLOW_BUDGET
        if "appbar_scrolling_view_behavior" in c and FOLLOW_BUDGET > 0 and re.search(r"MaterialToolbar", c):
            FOLLOW_BUDGET -= 1
            c = re.sub(r"(?:com\.google\.android\.material\.appbar\.)?MaterialToolbar", "", c)
        return bool(WIDGETS.search(c))
    body = "\n".join(l for l in c.splitlines() if not l.lstrip().startswith("import "))
    calls = len(re.findall(WIDGETS.pattern.rsplit("|androidx", 1)[0] + r"(?=\s*[({])", body))
    wrapped = len(re.findall(r"\bChromeBarVisibility\b", body))
    return calls > wrapped


def main(root):
    errors = []

    def red(rule, msg):
        errors.append("FAIL %s %s" % (rule, msg))

    data = json.load(open(os.path.join(root, DATA)))
    nav = json.load(open(os.path.join(root, NAVSHAPE)))
    exempt = set(nav.get("exempt", {})) | set((nav.get("web", {}).get("apps") or {}))
    global WIDGETS
    WIDGETS = widgets = re.compile(data["widgets"])
    own_motion = re.compile(data["own_motion"])
    own_reveal = [(r["id"], re.compile(r["regex"]), r["why"]) for r in data["own_reveal"]]
    owner_marks = data["owner_markers"]
    offenders = data["known_offenders"]

    # CH0 the lib's one hide state
    for item in data["lib"]:
        p = os.path.join(root, item["file"])
        if not os.path.isfile(p):
            red("CH0", "%s is gone (%s)" % (item["file"], item["why"])); continue
        if item["needle"] not in read(p):
            red("CH0", "%s lost `%s`: %s" % (item["file"], item["needle"], item["why"]))

    held, seen_owner, seen_widget = [], {}, {}
    for app in sorted(os.listdir(root)):
        if not re.match(r"a[acd]_", app) or not os.path.isfile(os.path.join(root, app, "build.json")) or app in exempt:
            continue
        held.append(app)
        try:
            ui = json.load(open(os.path.join(root, app, "build.json"))).get("ui") or {}
        except ValueError:
            continue
        files = {p: code(p) for p in sources(os.path.join(root, app))}
        rel = lambda p: os.path.relpath(p, root)
        text = "\n".join(c for p, c in files.items() if not p.endswith(".xml"))

        # CH1 a hide owner
        if ui.get("bottom_nav"):
            has_owner = any(m in text for m in owner_marks["compose"]) or all(m in text for m in owner_marks["view"])
            ow = data["owners"].get(app)
            if ow and not has_owner:
                has_owner = all(os.path.isfile(os.path.join(root, f)) and all(n in read(os.path.join(root, f)) for n in ns) for f, ns in ow["files"].items())
                if not has_owner:
                    red("CH1", "%s: its owner lost one of %s (%s)" % (app, sorted(ow["files"]), ow["why"]))
            seen_owner[app] = not has_owner
            if not has_owner and not offenders.get(app, {}).get("owner"):
                red("CH1", "%s declares ui.bottom_nav but no shared hide owner draws it (NavBarBottomHost / NavBarBottom, or BottomNavIslandView + collapseOnScrollIn)" % app)

        # CH2 widgets outside the shared libs
        global FOLLOW_BUDGET
        FOLLOW_BUDGET = text.count("ChromeAppBar.follow(")
        hits = sorted(rel(p) for p, c in files.items() if offends(p, c))
        wr = data["wrapped"].get(app)
        if hits and wr:
            covered = True
            for f, needles in wr["files"].items():
                p = os.path.join(root, f)
                if os.path.isfile(p) and all(n in code(p) for n in needles):
                    hits = [h for h in hits if h != f]
                else:
                    covered = False
                    red("CH2", "%s no longer wraps its bars in the shared hide (%s): %s" % (f, needles, wr["why"]))
            if covered and wr.get("covers_all"):   # a scaffold every screen of the app draws its bars through
                hits = []
        seen_widget[app] = hits
        want = offenders.get(app, {}).get("widget_files", 0)
        if len(hits) != want:
            red("CH2", "%s draws %d file(s) with its own top bar / FAB / bottom bar widget, chrome-hide.json::known_offenders says %d: %s" % (app, len(hits), want, ", ".join(hits[:6])))

        # CH3 its own hide motion
        for p, c in files.items():
            if not p.endswith(".xml") and own_motion.search(c):
                red("CH3", "%s writes its own hide motion (the lib's slideChromeBar owns it)" % rel(p))

        # CH6 a View shell on the shared island feeds it the window's touch (the gesture rule needs the finger)
        if "collapseOnScrollIn(" in text and ".onWindowTouch(" not in text:
            red("CH6", "%s hands its content to the shared island (collapseOnScrollIn) but never feeds it the window's touch (.onWindowTouch( "
                       "from its Activity's dispatchTouchEvent): the bars would come back during the same held drag" % app)

        # CH7 no scroll-to-hide step or reveal of its own: the gesture rule is the lib's one state machine
        for p, c in files.items():
            if p.endswith(".xml"):
                continue
            for rid, rx, why in own_reveal:
                m = rx.search(c)
                if m:
                    red("CH7", "%s:%d implements its own scroll-to-hide (%s: `%s`): %s" % (rel(p), c.count("\n", 0, m.start()) + 1, rid, m.group(0).strip()[:80], why))

        # CH4 the room a View shell reserves in XML is released
        if "BottomNavIslandView" in text:
            for p, c in files.items():
                if not p.endswith(".xml"):
                    continue
                for m in re.finditer(r"<[^<>]*?android:id=\"@\+id/(\w*container\w*)\"[^<>]*?android:paddingBottom=\"\d+dp\"|<[^<>]*?android:paddingBottom=\"\d+dp\"[^<>]*?android:id=\"@\+id/(\w*container\w*)\"", c, re.S):
                    cid = m.group(1) or m.group(2)
                    if not re.search(r"ShellBottomNav\.configure\([^\n]*R\.id\.%s\b" % cid, text):
                        red("CH4", "%s reserves bottom room on @+id/%s but ShellBottomNav.configure does not hand it to the island: the room stays a blank band while the bars are away" % (rel(p), cid))

    # the ratchet: a ledger entry that no longer holds is stale
    for app, e in offenders.items():
        if app not in held:
            red("CH5", "known_offenders names %s, which is not a held app" % app)
        if not e.get("reason") or len(e["reason"]) < 40:
            red("CH5", "known_offenders[%s] carries no reason" % app)
        if e.get("owner") and app in seen_owner and not seen_owner[app]:
            red("CH5", "known_offenders[%s].owner is STALE: the app has a shared hide owner now, delete `owner`" % app)

    for e in errors:
        print(e)
    print("%d held app(s), %d known offender(s), %d violation(s)" % (len(held), len(offenders), len(errors)))
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main(os.path.abspath(sys.argv[1]) if len(sys.argv) > 1 else os.getcwd()))
