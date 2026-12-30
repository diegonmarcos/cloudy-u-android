# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-nav-walk.py ───
#!/usr/bin/env python3
"""cloud-android-nav-walk: the shared nav pattern, enforced at RUNTIME on a real emulator.

The static guards (ChromeScrollGuardTest, nav-shape-guard) read source; this reads the screen. For ONE installed app it
walks EVERY section and page its build.json::ui declares (ui.bottom_nav ids, ui.sections[].pages, nested pages too) and,
for each, checks what the owner keeps finding by hand:

  P1 no crash: the process is alive, the app owns the foreground and logcat holds no FATAL EXCEPTION for it.
  P2 the first row's title dropdown (the breadcrumb) opens, lists the page, and closes again.
  P3 drag up on the content and HOLD the finger down: if the page scrolled the chrome MUST be HIDDEN (first row, second
     row and bottom bar all gone). SCROLL-HIDE (Configs > UI, on by default): lifting the finger changes nothing, every
     bar STAYS gone until an upward scroll of a NEW gesture: reversing the SAME held touch must leave them away. Swipe down: DEFAULT, all of it is back. A page that did not scroll (nothing moved,
     nothing hidden) is reported `fixed` and only has to leave the chrome intact: a page that scrolls but leaves the chrome
     showing FAILS. The walk pins the nav mode to Classic (the global setting cloud_nav_ui_mode, read by the lib's NavUiPrefs):
     it drives the pages through the Classic title dropdown, which Clean mode (Cloud Notes' default) replaces by the drawer.
  P5 a section declared vertical_side_menu shows the side menu and its toggle flips expanded <-> rail.
  P4 the pick landed: after choosing the page in the dropdown the title path ends in its label.
  P7 a page declared `external` in build.json (it opens outside the app, e.g. a chat in the messaging app or the browser) MUST leave the
     app when picked, Back MUST return to it, and the app it returns to must still pass P1-P4. A page not declared external that leaves
     the app still fails P1.
  P6 (#1483) the title dropdown's section list holds EVERY section ui.sections declares (on the bar and off it), and an off-bar
     section is walked by opening it from there (after the gear), as a user reaches it.

  SCENES (#1369, nav-walk-apps.json `scenes`): after the walk, an app may declare named scenes (a fresh launch, then steps:
     tap a resource id, tap a text or content description, type, a key, an edge swipe, a wait; `scene_setup` pushes repo
     files and runs device commands once before), photographed under each theme of
     `scene_themes` (system night mode) and the nav mode `scene_nav_mode`. They are evidence (shots/scene_<theme>_<name>.png),
     reported PASS or, when a step found nothing, SKIP with the step named; they never change a page's verdict.

Nothing here is relaxed to get green: a failing page is reported with its reason, a screenshot and the UI dump.

It drives the app through UiAutomator (`uiautomator dump`, `input`), so it needs no instrumentation APK and no Gradle. The
bars expose their test tags as resource ids (libs:ui-nav-bars sets testTagsAsResourceId on the scaffold).

  cloud-android-nav-walk.py --app ac_cloud-calc --build-json ac_cloud-calc/build.json --pkg com.x --out out/
Exit 0 when every page passed, 1 when any failed, 2 when the app could not be driven at all (counted as failed pages).
"""
import argparse
import shlex
import json
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

# The shared bars' tags (libs:bottomnav TopBarTags / BottomNavTags, libs:ui-nav-bars TopFirstRowTags).
TITLE, CONFIGS, MORE = "topbar_title", "topbar_configs", "navtop1_more"
CRUMB0 = "navtop1_crumb_0"
ENTRY = "navtop1_entry_"
# #1850 the removed "sections" list: a section is reached from Parent Pages (urluri_entry_section:<id>) or, at depth 0, from Siblings (navtop1_entry_<id>)
SECTION_ENTRY = "urluri_entry_section:"
# #1842 the Url-Uri dropdown's fixed Pages (AI, Profile, Configs: libs:bottomnav UrlUriIds.FIXED_PAGES) are tagged urluri_entry_<id>, not as a section
FIXED_ENTRY = "urluri_entry_"
ITEM, LABEL = "bottomnav_item_", "bottomnav_label_"
ISLAND = "bottomnav_island"
TAB = "pagetabs_tab_"
# #2461 a Configs strip shows one of its two parents (App configs | Default configs); the other's tabs appear after a tap on its switch
PARENTS = ("cfgparent_app", "cfgparent_default")
STRIP = "pagetabs_strip"
# Configs > General / Configs > About (libs:ui-nav-bars fleetconfigs, rule 1_cicd/src/data/configs-pages.json)
DROPDOWN = "navtop1_dropdown"
CFG_ENTRY = {"general": "navtop1_configs_general", "about": "navtop1_configs_about"}
FC_PAGE = {"general": "fleetcfg_general", "about": "fleetcfg_about"}
FC_ANCHOR, FC_SECTION, FC_ABOUT, FC_BACK = "fleetcfg_anchor_", "fleetcfg_section_", "fleetcfg_about_", "fleetcfg_back"
FC_ABOUT_FIELDS = ["header", "name", "tagline", "version", "what", "features", "screens", "guide", "privacy", "perms", "backends", "related",
                   "build", "repo", "changelog", "debug", "store", "superapp"]


def adb(*a, timeout=90):
    return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=timeout)


def shell(cmd, timeout=90):
    return adb("shell", cmd, timeout=timeout).stdout


PAGE_BUDGET = 240  # seconds per page in a section's budget
# #1760 the swipes one dropdown read may take before its end: the list ends when nothing moves (dropdown_sig), this only bounds a list that
# never settles. Cloud C3's dropdown carries its whole drawer tree (every section and page, up to ACTIONS_MAX_HEIGHT = 2000 dp) above the
# #1758 Sections group of a page below depth 0, about 12 swipes of 500 px: the former bound of 10 stopped above Configs and called it missing.
DROPDOWN_SWIPES = 40
SECTION_BUDGET = 900  # seconds one section may take; a wedged emulator must fail the section, not hold the job to its 120 minute limit


class SectionTimeout(Exception):
    pass


def emulator_alive():
    """True while adb answers and system_server runs (the walk once lost its launcher and could open nothing after)."""
    try:
        if adb("get-state", timeout=20).stdout.strip() != "device":
            return False
        return shell("echo ok", timeout=20).strip() == "ok" and bool(shell("pidof system_server", timeout=20).strip())
    except Exception:
        return False


class Node:
    __slots__ = ("rid", "text", "desc", "l", "t", "r", "b", "scrollable", "clickable", "pkg", "cls", "selected")

    def __init__(self, e):
        a = e.attrib
        self.rid = a.get("resource-id", "").split("/")[-1]
        self.text, self.desc = a.get("text", ""), a.get("content-desc", "")
        m = re.match(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", a.get("bounds", ""))
        self.l, self.t, self.r, self.b = (int(x) for x in m.groups()) if m else (0, 0, 0, 0)
        self.scrollable, self.clickable = a.get("scrollable") == "true", a.get("clickable") == "true"
        self.pkg, self.cls = a.get("package", ""), a.get("class", "")
        self.selected = a.get("selected") == "true"

    @property
    def cx(self): return (self.l + self.r) // 2

    @property
    def cy(self): return (self.t + self.b) // 2

    @property
    def h(self): return self.b - self.t


def read_hierarchy():
    """One uiautomator dump. #2449 a dump that times out is tried ONCE more after an adb reconnect; a second timeout raises (a red row)."""
    cmd = "uiautomator dump /sdcard/nw.xml >/dev/null 2>&1; cat /sdcard/nw.xml"
    try:
        return shell(cmd)
    except subprocess.TimeoutExpired:
        print("note: uiautomator dump timed out, reconnecting adb and reading once more", flush=True)
        adb("reconnect", timeout=30)
        adb("wait-for-device", timeout=60)
        return shell(cmd)


def dump(tries=8, _depth=0):
    """The visible UI as a list of Node (the active window: the dropdown's popup while it is open), or None."""
    for _ in range(tries):
        out = read_hierarchy()
        k = out.find("<?xml")
        if k >= 0 and "<hierarchy" in out:
            try:
                nodes = [Node(e) for e in ET.fromstring(out[k:].strip()).iter("node")]
            except ET.ParseError:
                nodes = None
            if nodes is not None:
                if _depth < 4 and dismiss_emulator_prompt(nodes):
                    return dump(tries, _depth + 1)
                return nodes
        time.sleep(1.2)
    return None


ANRS = [0]


def anr_evidence(pkg=""):
    """Say WHY a "not responding" dialog came: the system's own ANR line, its CPU load (an overloaded emulator shows a load far above its
    cores) and the app's main-thread frames, so real main-thread work can be told from a slow emulator."""
    out = shell("logcat -d -b main,system,events -v brief 2>/dev/null | grep -E 'ANR in|Reason:|Load:|am_anr' | tail -6", timeout=60).strip()
    traces = shell("cat /data/anr/anr_* 2>/dev/null | grep -A12 '\"main\" prio' | head -16", timeout=60).strip()
    cores = shell("nproc").strip()
    print("  ANR evidence (emulator cores %s):\n    %s\n    main thread: %s" % (cores, out.replace("\n", "\n    ") or "none in logcat", traces.replace("\n", "\n    ") or "no /data/anr trace"), flush=True)


def dismiss_emulator_prompt(nodes):
    """The emulator's own "Allow wireless debugging on this network?" dialog covers any app that starts after the network comes up."""
    wait = find(nodes, "aerr_wait")
    if wait is not None and ANRS[0] < 40:  # an emulator under load reports "not responding": wait it out, and count it in the report
        ANRS[0] += 1
        anr_evidence()
        tap(wait)
        time.sleep(3.0)
        return True
    if any("packageinstaller" in n.pkg for n in nodes or []):  # an app's own self-update asking for "install unknown apps" (Cloud Mail's test build): decline it wherever it lands
        cancel = find(nodes, "button2")
        if cancel is not None:
            tap(cancel)
            time.sleep(1.0)
            return True
    title = find(nodes, "alertTitle")
    if title is not None and "wireless debugging" in title.text.lower():
        always, allow = find(nodes, "alwaysUse"), find(nodes, "button1")
        if always is not None:
            tap(always)
            time.sleep(0.5)
        if allow is not None:
            tap(allow)
            time.sleep(1.0)
            return True
    return False


def find(nodes, rid):
    return next((n for n in nodes if n.rid == rid), None)


def findall(nodes, prefix):
    return [n for n in nodes if n.rid.startswith(prefix)]


def dropdown_open(nodes):
    """The title dropdown is on screen. #1760 its box counts, not only a crumb or an entry: Cloud C3's list scrolled to its end shows
    drawer rows alone (no crumb, no entry), and a popup judged closed there stayed open over the bar for every later section."""
    return bool(nodes) and (find(nodes, DROPDOWN) is not None or find(nodes, CRUMB0) is not None or bool(findall(nodes, ENTRY)))


def texts_in(nodes, box):
    return " ".join(n.text for n in nodes if n.text and n.l >= box.l and n.r <= box.r and n.t >= box.t and n.b <= box.b) + " " + box.text + " " + box.desc


BLOCKER_TEXTS = ("Get Started", "Skip for now", "Continue with local files", "Skip", "Not now", "Later", "Got it", "No thanks", "Maybe later", "Dismiss", "While using the app", "Allow", "OK", "Continue", "Next", "Finish", "Done")


def clear_blockers(nodes):
    """First-run screens, the default-app role prompt and permission dialogs: dismiss ONE and say so. Used only while the shared bars are missing."""
    wait = find(nodes, "aerr_wait")
    if wait is not None:  # "<app> isn't responding": a slow start on a shared emulator is given the chance to finish; a hang still fails the launch
        tap(wait)
        return True
    if any("packageinstaller" in n.pkg for n in nodes or []):  # an app's own self-update asking for "install unknown apps": not the page under test, decline it
        cancel = find(nodes, "button2")
        if cancel is not None:
            tap(cancel)
            return True
    title = find(nodes, "title") or find(nodes, "alertTitle")
    if title is not None and ("default" in title.text.lower() or "caller id" in title.text.lower()):
        cancel = find(nodes, "button2")
        if cancel is not None:
            tap(cancel)
            return True
    dismiss = find(nodes, "signin_fre_dismiss_button")  # a browser first-run screen an app handed off to: leave it, the app is relaunched
    if dismiss is not None:
        tap(dismiss)
        return True
    for want in BLOCKER_TEXTS:
        hits = [n for n in nodes if n.text == want]
        hits.sort(key=lambda n: not (n.clickable or n.cls.endswith("Button")))
        if hits:
            tap(hits[0])
            return True
    return False


def tap(n):
    shell("input tap %d %d" % (n.cx, n.cy))


def swipe(x, y1, y2, ms=350):
    shell("input swipe %d %d %d %d %d" % (x, y1, x, y2, ms))


def motion(action, x, y):
    shell("input motionevent %s %d %d" % (action, x, y))


def settle(s=0.9):
    time.sleep(s)


def screen_size():
    m = re.search(r"(\d+)x(\d+)", shell("wm size"))
    return (int(m.group(1)), int(m.group(2))) if m else (1080, 1920)


def nest_hosted(sections):
    """#2250 the sections as the app's title dropdown lists them (NavHierarchy.tree): a section a declared parent `hosts` is no peer, and the section with
    parents lists them as its pages, each holding the pages of its rows (`groups`) and of the section it hosts. Same ids, same pages, only nested."""
    by = {s["id"]: s for s in sections}
    hosted = {p["hosts"] for s in sections for p in s.get("parents") or [] if p.get("hosts")}
    out = {}
    for s in sections:
        if s["id"] in hosted:
            continue
        parents = s.get("parents") or []
        if parents:
            groups = {g["id"]: g for g in s.get("groups") or []}
            pages = {p["id"]: p for p in s.get("pages") or []}
            rows = [{"id": p["id"], "label": p.get("label", p["id"]),
                     "pages": [pages[i] for g in p.get("groups") or [] for i in (groups.get(g) or {}).get("pages") or [] if i in pages]
                              + list((by.get(p.get("hosts")) or {}).get("pages") or [])} for p in parents]
            held = {c["id"] for r in rows for c in r["pages"]}
            s = dict(s, pages=rows + [p for p in s.get("pages") or [] if p["id"] not in held])
        out[s["id"]] = s
    return out


def pages_of(section):
    """Every destination page of a declared section, depth-first: [(id, label, is_launch, ancestor ids)]."""
    out = []

    def walk(pages, up):
        for p in pages or []:
            out.append((p["id"], p.get("label", p["id"]), bool(p.get("action")), up))
            walk(p.get("pages"), up + [p["id"]])

    walk(section.get("pages"), [])
    return out


def external_pages(sections):
    """(section, page) ids build.json declares `external`: picking one opens another app."""
    out = set()

    def walk(sid, pages):
        for p in pages or []:
            if p.get("external"):
                out.add((sid, p["id"]))
            walk(sid, p.get("pages"))

    for s in sections:
        walk(s["id"], s.get("pages"))
    return out


def shard_rows(rows, index, count):
    """The (section, page) rows shard [index] (1-based) of [count] walks: contiguous, equal in number, every row in exactly one shard.
    #2449 by PAGE, not by section: Cloud C3's Projects section alone holds more pages than one job walks."""
    return rows[(index - 1) * len(rows) // count:index * len(rows) // count]


class Walk:
    def __init__(self, a):
        self.a = a
        self.pkg = a.pkg
        self.out = a.out
        self.unopened = set()  # pages that did not open from the dropdown (their descendants are reported behind them, not climbed to)
        self.deadline = time.time() + a.budget_min * 60  # the walk's own budget (--budget-min): what is left after it is reported failed
        self.shots = set(x for x in (a.shots or "").split(",") if x)
        os.makedirs(os.path.join(self.out, "shots"), exist_ok=True)
        os.makedirs(os.path.join(self.out, "dumps"), exist_ok=True)
        ui = json.load(open(a.build_json, encoding="utf-8"))["ui"]
        self.bottom = list(ui.get("bottom_nav") or [])
        self.bar_pages = len((ui.get("bottom_nav_paging") or {}).get("pages") or [])
        # ui.bottom_labels false: the app DECLARES an icon-only bottom bar (Cloud Shopping's one search item): no label is ever
        # drawn, so the restore after scrolling back up is asserted against zero labels; every other app keeps one label per item
        self.labels_declared = ui.get("bottom_labels", True) is not False
        self.sections = nest_hosted(ui.get("sections", []))
        self.external = external_pages(ui.get("sections", []))
        self.fill_registry_labels(a.build_json, ui)
        self.w, self.h = screen_size()
        self.results = []
        here = os.path.dirname(os.path.abspath(__file__))
        apps = json.load(open(os.path.join(here, "..", "data", "nav-walk-apps.json"), encoding="utf-8"))["apps"]
        # per-app launch recipe from nav-walk-apps.json: `seed` (a test-only receiver that poses state) and `start_page` (a local page)
        self.cfg = next((x for x in apps if x["app"] == a.app), {})
        self.seeded = False
        self.page_url = None

    # ── driving ──────────────────────────────────────────────────────────────
    def launch(self):
        act = shell("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER %s" % self.pkg).strip().splitlines()
        act = act[-1].strip() if act else ""
        if "/" not in act:
            raise RuntimeError("no launcher activity for %s (%s)" % (self.pkg, act))
        shell("am force-stop %s" % self.pkg)
        # The CI emulator has 2 cores: its LAUNCHER often stops answering ("Input dispatching timed out") and the system's "isn't
        # responding" dialog then covers whichever app is walked. The dialogs are switched off; an ANR of the app under test is
        # still found, in the events log (app_anr), and fails its page with the emulator's load beside it.
        shell("settings put global hide_error_dialogs 1")
        shell("settings put global cloud_nav_ui_mode classic")
        shell("logcat -b all -c")
        self.seed()
        view = self.start_page()
        if view:
            shell("am start -W -n %s -a android.intent.action.VIEW -d %s -t multipart/related" % (act, view), timeout=120)
        else:
            shell("am start -W -n %s" % act, timeout=120)
        deadline = time.time() + 150  # a first-run wizard (Cloud Gallery: five steps) is tapped through
        prepared = False
        while time.time() < deadline:
            nodes = dump(2)
            if nodes and any(n.rid.startswith(ITEM) for n in nodes):
                settle(1.5)
                return nodes
            # #1717 an app that starts in its own full-screen shell (Cloud Notes: the vault) declares `launch_ready` (a text, description or
            # resource id of that shell) and `launch_prepare` (scene steps that bring the shared bars up, once): the section walk then
            # starts from the bars exactly as for every other app.
            ready = self.cfg.get("launch_ready")
            if nodes and ready and not prepared and self.find_any(nodes, ready) is not None:
                prepared = True
                for st in self.cfg.get("launch_prepare", []):
                    self.scene_step(st)
                continue
            if nodes and clear_blockers(nodes):
                settle(1.5)
                continue
            if nodes and nodes[0].pkg not in (self.pkg, "android", "com.android.systemui") and not self.foreground():
                shell("monkey -p %s -c android.intent.category.LAUNCHER 1" % self.pkg)  # brought back to the front after a hand-off
            settle(2)
        return None

    def seed(self):
        """Pose the state a test-only receiver of the app declares (nav-walk-apps.json `seed`: "<class>:<action>"), once, before the first launch."""
        spec = self.cfg.get("seed")
        if not spec or self.seeded:
            return
        self.seeded = True
        cls, action = spec.split(":", 1)
        print("seed: %s" % shell("am broadcast -n %s/%s -a %s" % (self.pkg, cls, action)).strip().replace("\n", " | "), flush=True)
        settle(2)
        print("seed log: %s" % shell("logcat -d -s NavWalkSeed:I | tail -3").strip().replace("\n", " | "), flush=True)

    def start_page(self):
        """The VIEW uri of the deterministic local test page (nav-walk-apps.json `start_page` = "mhtml"), no network: a saved-page archive,
        long enough to scroll, on the app's own external files dir (readable by it without any permission). None when the app has none."""
        if self.cfg.get("start_page") != "mhtml":
            return None
        if self.page_url:
            return self.page_url
        rows = "".join("<p>Row %d. The quick brown fox jumps over the lazy dog, and the page keeps going so that it scrolls.</p>\n" % i for i in range(1, 161))
        html = "<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><title>nav walk page</title></head><body><h1>Nav walk</h1>\n%s</body></html>\n" % rows
        mht = ("MIME-Version: 1.0\r\nContent-Type: multipart/related; boundary=\"NAVWALK\"; type=\"text/html\"\r\n\r\n"
               "--NAVWALK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Transfer-Encoding: 8bit\r\nContent-Location: https://navwalk.invalid/\r\n\r\n"
               + html + "\r\n--NAVWALK--\r\n")
        local = os.path.join(self.out, "navwalk.mhtml")
        open(local, "w", encoding="utf-8", newline="").write(mht)
        for d in ("/sdcard/Android/data/%s/files" % self.pkg, "/sdcard/Download"):
            shell("mkdir -p %s" % d)
            adb("push", local, d + "/navwalk.mhtml")
            if "No such file" not in shell("ls %s/navwalk.mhtml 2>&1" % d):
                self.page_url = "file://%s/navwalk.mhtml" % d
                break
        print("start page: %s" % self.page_url, flush=True)
        return self.page_url

    def alive(self):
        return bool(shell("pidof %s" % self.pkg).strip())

    def foreground(self):
        # one dumpsys on a loaded emulator can time out or land between two activities of the app (Cloud Nav routes, run
        # 40798012538: the page dump showed the app on top); three reads, the app must be on top in one of them
        for i in range(3):
            if self.pkg in shell("dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity'", timeout=30):
                return True
            settle(1.0)
        return False

    def app_anr(self):
        """An ANR of the app under test since the last `logcat -c`, with the emulator's load: real main-thread work shows up as an
        am_anr line for THIS package; an overloaded emulator shows ANRs of the launcher or of system apps and a load above its cores."""
        mine = shell("logcat -d -b events -v brief 2>/dev/null | grep am_anr | grep -F %s" % self.pkg, timeout=60).strip()
        if not mine:
            return None
        load = shell("cat /proc/loadavg").strip()
        return "%s (emulator load %s, %s cores)" % (mine.splitlines()[-1][-160:], load, shell("nproc").strip())

    def crashed(self):
        log = shell("logcat -d -b crash -v brief") + shell("logcat -d -v brief AndroidRuntime:E *:S")
        return ("Process: %s" % self.pkg in log or "FATAL EXCEPTION" in log and self.pkg in log), log

    def ime_up(self):
        return "mInputShown=true" in shell("dumpsys input_method | grep -m1 mInputShown")

    def hide_ime(self):
        if self.ime_up():
            shell("input keyevent KEYCODE_BACK")
            settle(0.8)

    def evidence(self, name):
        safe = re.sub(r"[^A-Za-z0-9_.-]", "_", name)
        adb("shell", "screencap -p /sdcard/nw.png")
        adb("pull", "/sdcard/nw.png", os.path.join(self.out, "shots", safe + ".png"))
        adb("pull", "/sdcard/nw.xml", os.path.join(self.out, "dumps", safe + ".xml"))

    def page_shots(self, name, frames=4):
        """--shots: a passing page of a listed section is photographed too (top, then one frame per swipe down the list),
        so a reviewer sees the page as rendered, not only the failures. The chrome comes back via ensure_chrome."""
        self.evidence("page_%s_0" % name)
        x = self.w // 2
        for i in range(1, frames):
            swipe(x, int(self.h * 0.75), int(self.h * 0.3))
            settle(1.0)
            self.evidence("page_%s_%d" % (name, i))
        for _ in range(frames + 1):
            swipe(x, int(self.h * 0.3), int(self.h * 0.8))
            settle(0.4)

    def open_dropdown(self, _retry=True):
        """Open the first row's title dropdown. A host whose title is an input (Cloud Browser) opens it from the chevron."""
        nodes = dump()
        if nodes is None:
            return None
        if dropdown_open(nodes):
            return nodes
        opener = find(nodes, MORE) or find(nodes, TITLE)
        if opener is None:
            return None
        # ONE tap (the title sets open = true: the app ignores nothing). The dropdown is a Popup window that a loaded 2-core emulator
        # draws a few seconds late (Cloud Mail's inbox spinner, Cloud Search's jobs page), so the hierarchy is polled for it, not re-tapped.
        # #1760 Cloud Calc Measure > WiFi (auto scan, a busy main thread) dropped the one tap in some runs: after the whole poll found the
        # dropdown still closed, the title is tapped ONCE more (a late-opening dropdown was already waited for, so this cannot close it)
        for _attempt in range(2):
            tap(opener)
            settle(1.0)
            for _ in range(4):
                nodes = dump()
                if dropdown_open(nodes):
                    return nodes
                settle(1.5)
            nodes = dump() or []
            opener = find(nodes, MORE) or find(nodes, TITLE) or opener
        if self.ime_up():
            shell("input keyevent KEYCODE_BACK")
            settle(0.6)
        # the Store's own background installs raise the system "install unknown apps" prompt over the app at any moment (it is not always
        # the first window of the hierarchy): decline it and open the dropdown once more
        if dismiss_emulator_prompt(dump() or []) and _retry:
            settle(1.0)
            return self.open_dropdown(False)
        return None

    def close_dropdown(self):
        shell("input keyevent KEYCODE_BACK")
        settle(0.8)
        # #1760 the popup's exit can outlast one read on a loaded emulator (Cloud Calc Measure > Sensors): the hierarchy is polled for it
        # to be gone, and Back is only pressed again while it still shows after that wait (the same end state is asserted)
        for _attempt in range(2):
            for _ in range(3):
                nodes = dump()
                if nodes is not None and not dropdown_open(nodes):
                    return True
                settle(1.2)
            if _attempt == 0:
                shell("input keyevent KEYCODE_BACK")
                settle(0.8)
        return False

    def pick(self, pid, trace=False):
        """Tap [pid]'s entry in the open dropdown, scrolling the dropdown; None when it is not listed (the dropdown lists the
        siblings and children of the page shown, so a page elsewhere in the tree is reached through its ancestors)."""
        nodes = dump()
        if nodes is None:
            return False
        for i in range(DROPDOWN_SWIPES):
            e = find(nodes, ENTRY + pid) or find(nodes, SECTION_ENTRY + pid) or find(nodes, FIXED_ENTRY + pid)
            if e is not None:
                tap(e)
                settle(1.6)
                return True
            was_open = find(nodes, DROPDOWN) is not None
            if not self.scroll_dropdown(nodes):
                if trace and was_open and find(dump() or [], DROPDOWN) is None:
                    # #1760 Cloud C3: the popup was gone when the pick gave up; the swipe that closed it is photographed (the frame before is
                    # pick_<pid>_<i-1>), so the cause is on record instead of being reported as a missing entry
                    self.evidence("pick_%s_%d_vanished" % (pid, i))
                break  # the list did not move: that is all of it
            nodes = dump() or nodes
            if trace and i < 16:
                self.evidence("pick_%s_%d" % (pid, i))
        return False

    @staticmethod
    def dropdown_sig(nodes):
        """Everything the open dropdown shows (ids, texts, positions): equal before and after a swipe means it is at its end.
        Entries alone are not enough: page actions between the pages and the sections can scroll under an unchanged entry set."""
        box = find(nodes, DROPDOWN)
        if box is None:
            return None
        return tuple((n.rid, n.text, n.t) for n in nodes if box.l <= n.cx <= box.r and box.t <= n.t < box.b)

    def scroll_dropdown(self, nodes):
        """One swipe up over the open dropdown (from its last entry on screen, else from its lower edge); False when nothing moved."""
        box = find(nodes, DROPDOWN)
        entries = findall(nodes, ENTRY)
        if box is None and not entries:
            return False
        before = self.dropdown_sig(nodes) if box is not None else tuple(sorted((n.rid, n.t) for n in entries))
        # #1760 the swipe runs over the dropdown box, 500 px up from its lower edge. It used to run over the visible entries' span: with
        # one entry left as a sliver at the top (Cloud C3: Plugins, 61 px, above its whole drawer tree) that was a 21 px move, under
        # the touch slop, so it TAPPED the entry, which re-opened the page and closed the dropdown before the Sections group came up.
        if box is not None:
            swipe(box.cx, box.b - 20, max(box.t + 20, box.b - 520), 300)
        else:
            top, bottom = min(n.t for n in entries), max(n.b for n in entries)
            y1 = max(bottom - 20, top + 520)
            swipe(entries[0].cx, y1, y1 - 500, 300)
        settle(0.6)
        again = dump() or nodes
        after = self.dropdown_sig(again) if box is not None else tuple(sorted((n.rid, n.t) for n in findall(again, ENTRY)))
        return after != before

    def section_root(self):
        """Open the dropdown at the current section's root (its crumb), where the dropdown lists the app's sections as peers.
        Returns the open dropdown's nodes, or None when it did not open."""
        if self.open_dropdown() is None:
            return None
        nodes = dump() or []
        crumb = find(nodes, "navtop1_crumb_1")
        if crumb is not None:
            tap(crumb)
            settle(1.6)
            if self.open_dropdown() is None:
                return None
            nodes = dump() or []
        return nodes

    def enter_section(self, sid):
        """#1483 Open section [sid] from the dropdown's section list; an error string when it is not listed there."""
        # #1760 the section list is read again once before a section is called missing (Cloud C3 Configs: the crumb tap had left the page's
        # own dropdown state on screen in one run and the list was read from a closed popup); the same entry is required
        for _attempt in range(2):
            if self.section_root() is None:
                return "the title dropdown did not open (to reach section %s)" % sid
            if self.pick(sid, trace=_attempt == 1):
                return None
            # #1760 the open dropdown as the pick left it (scrolled to its end): what it listed instead of the section
            self.evidence("%s_dropdown_%d" % (sid, _attempt))
            self.back_if_dropdown()
            settle(1.5)
        return "P6 the title dropdown's section list has no entry for section %s (every declared section must be reachable from it)" % sid

    def listed_entries(self):
        """Every entry id of the open dropdown, scrolling it to its end."""
        nodes = dump() or []
        seen = set()
        for _ in range(DROPDOWN_SWIPES):
            seen |= {n.rid[len(ENTRY):] for n in findall(nodes, ENTRY)} | {n.rid[len(SECTION_ENTRY):] for n in findall(nodes, SECTION_ENTRY)} | {n.rid[len(FIXED_ENTRY):] for n in findall(nodes, FIXED_ENTRY)}
            if not self.scroll_dropdown(nodes):
                break
            nodes = dump() or nodes
        seen |= {n.rid[len(ENTRY):] for n in findall(nodes, ENTRY)} | {n.rid[len(SECTION_ENTRY):] for n in findall(nodes, SECTION_ENTRY)} | {n.rid[len(FIXED_ENTRY):] for n in findall(nodes, FIXED_ENTRY)}
        return seen

    def check_section_list(self):
        """#1483 P6 every section ui.sections declares (on the bar and off it) is listed in the title dropdown's section list."""
        t0 = time.time()
        fails = []
        if self.section_root() is None:
            fails.append("P6 the title dropdown did not open")
            listed = set()
        else:
            listed = self.listed_entries()
            missing = [sid for sid in self.sections if sid not in listed]
            # #1760 a list read while the dropdown was still being drawn on a loaded emulator (Cloud Me: 8 of 9 sections "missing" in one
            # run, none in the next): read it again, twice at most, before it is called a missing section
            for _ in range(2):
                if not missing:
                    break
                self.back_if_dropdown()
                settle(2.0)
                if self.section_root() is None:
                    break
                listed = self.listed_entries()
                missing = [sid for sid in self.sections if sid not in listed]
            if missing:
                self.evidence("section_list")
                fails.append("P6 the title dropdown's section list lacks %s (every declared section must be reachable from it)" % ", ".join(missing))
            self.back_if_dropdown()
        self.results.append({"section": "-", "page": "sections", "label": "Section list", "status": "FAIL" if fails else "PASS",
                             "checks": {"listed": "%d/%d" % (len([s for s in self.sections if s in listed]), len(self.sections))},
                             "failures": fails, "seconds": int(time.time() - t0)})

    def back_if_dropdown(self):
        """Close the title dropdown with Back only while it is open: a Back on the page itself leaves the app.
        #1760 the close is confirmed (close_dropdown polls for the popup to be gone, one more Back only while it still shows): Cloud Store's
        list stayed open after the section-list check and hid the bottom bar from the next two sections (P4 no bottomnav_item_cloud)."""
        nodes = dump() or []
        if dropdown_open(nodes):
            return self.close_dropdown()
        return True

    def strip_tab(self, pid):
        """Tap page [pid]'s tab on a second-row strip (scrolling the strip sideways): how a reader reaches a page the dropdown cannot list
        because a container page always shows its first child, so the dropdown's neighbourhood is the child's, never the container's."""
        # A strip that is the first item of a scrolling page (Cloud Search's vertical sub-pages) is scrolled out of the tree by the scroll
        # check of the page before: bring the page back to its top (swipe down) until the tab is in the hierarchy.
        for _ in range(5):
            nodes = dump() or []
            if find(nodes, TAB + pid) is not None:
                break
            swipe(self.w // 2, int(self.h * 0.35), int(self.h * 0.8), 250)
            settle(0.6)
        nodes = dump() or []
        if find(nodes, TAB + pid) is None:
            for parent in PARENTS:
                switch = find(nodes, parent)
                if switch is None or switch.selected:
                    continue
                tap(switch)
                settle(1.6)
                nodes = dump() or []
                if find(nodes, TAB + pid) is not None:
                    break
        for direction in (1, -1):
            for _ in range(6):
                nodes = dump() or []
                tab = find(nodes, TAB + pid)
                if tab is not None:
                    tap(tab)
                    settle(1.6)
                    # #1760 a tap on a second-row tab that the page did not take (Cloud C3 Ops > Orchestration, Health, Observability: the strip
                    # stayed on Mail for 40 minutes of retries) is repeated on the tab's label and icon, then the tab again, before it is
                    # given up; the tab is "selected" in the hierarchy once the page took it
                    for part in ("pagetabs_label_", "pagetabs_icon_", TAB, "press"):
                        now = dump() or []
                        t2 = find(now, TAB + pid)
                        if t2 is None or t2.selected:
                            return True
                        tgt = find(now, part + pid) if part not in (TAB, "press") else t2
                        if part == "press":  # a press held for 150 ms (a tap is down and up within a few ms)
                            shell("input swipe %d %d %d %d 150" % (t2.cx, t2.cy, t2.cx, t2.cy))
                        else:
                            tap(tgt or t2)
                        settle(2.0)
                    now = dump() or []
                    t2 = find(now, TAB + pid)
                    if t2 is not None and not t2.selected:
                        # the strip did not take any of the taps: say so (False), so the caller reaches the page the other way, through the
                        # path crumb and the dropdown of the section (the way every other Ops page was opened), instead of reading a page
                        # that never changed as the page asked for
                        self.evidence("strip_tab_%s" % pid.replace("/", "_"))
                        return False
                    return True
                strips = findall(nodes, STRIP)
                if not strips:
                    break
                st = strips[0]
                half = (st.r - st.l) // 3
                shell("input swipe %d %d %d %d 300" % (st.cx + direction * half, st.cy, st.cx - direction * half, st.cy))
                settle(0.5)
        return False

    def bar_item(self, sid):
        """#2449 (bottom-bar item of section [sid] or None, the screen read). A paged bar (build.json::ui.bottom_nav_paging) shows one page
        of items at a time: it is swiped back to its first page and then forward until the item shows."""
        nodes = dump() or []
        item = find(nodes, ITEM + sid)
        pages = getattr(self, "bar_pages", 0)
        for x1, x2 in [(0.2, 0.8)] * (pages - 1) + [(0.8, 0.2)] * (pages - 1):
            shown = findall(nodes, ITEM)
            if item is not None or not shown:
                break
            shell("input swipe %d %d %d %d 250" % (self.w * x1, shown[0].cy, self.w * x2, shown[0].cy))
            settle(0.8)
            nodes = dump() or []
            item = find(nodes, ITEM + sid)
        return item, nodes

    def inside(self, pid, label, up):
        """#2449 the page shown already lies under container [pid] (a container shows its first child, so the dropdown lists the child's
        neighbourhood and no entry for the container): the path reads ... / its ancestors / [label] / ..."""
        if self.open_dropdown() is None:
            return False
        nodes = dump() or []
        want = [self.page_label(a) for a in up] + [label]
        crumbs = [find(nodes, "navtop1_crumb_%d" % (2 + i)) for i in range(len(want) + 1)]
        self.back_if_dropdown()
        # one crumb more than [want]: the leaf shown below the container
        return all(crumbs) and [c.text for c in crumbs[:-1]] == want

    def page_label(self, pid):
        return next((label for s in self.sections.values() for p, label, _, _ in pages_of(s) if p == pid), pid)

    def goto(self, pid, label, up=()):
        """Pick page [pid] in the dropdown; when it is not listed from here, climb to the section through the path crumb and descend through its ancestors."""
        # #2449 a page whose id is also a section's (SuperIntel Settings > Models): the dropdown tags both alike and lists the section
        # first, so the page is picked on the strip of its own section
        if pid in self.sections and self.strip_tab(pid):
            return None
        if self.open_dropdown() is None:
            return "the title dropdown did not open"
        if self.pick(pid):
            return None
        self.back_if_dropdown()
        if self.strip_tab(pid) or self.inside(pid, label, up):
            return None
        if self.open_dropdown() is None:
            return "the title dropdown did not open"
        nodes = dump() or []
        self.evidence("dropdown_%s" % pid.replace("/", "_"))  # what the dropdown listed when the page was not in it
        # pick() left the list scrolled to its end: the path row is at the top of the dropdown, so scroll back there first
        box = find(nodes, "navtop1_dropdown")
        if box is not None:
            for _ in range(4):
                swipe(box.cx, box.t + 60, min(box.t + 60 + 600, box.b - 20), 250)
                settle(0.4)
            nodes = dump() or nodes
        crumb = find(nodes, "navtop1_crumb_1")
        # a deep path overflows the crumb row (it scrolls sideways): bring its start into view before reading the section crumb
        for _ in range(3):
            if crumb is not None:
                break
            c0 = find(nodes, "navtop1_crumb_2") or find(nodes, "navtop1_crumb_3") or find(nodes, "navtop1_crumb_4")
            if c0 is None:
                break
            shell("input swipe %d %d %d %d 300" % (c0.cx, c0.cy, min(c0.cx + 600, self.w - 20), c0.cy))
            settle(0.6)
            nodes = dump() or nodes
            crumb = find(nodes, "navtop1_crumb_1")
        if crumb is None:
            self.back_if_dropdown()
            return "the dropdown lists no entry for page %s" % pid
        tap(crumb)  # the section: its children are listed next
        settle(1.6)
        for step in list(up) + [pid]:
            if self.open_dropdown() is None:
                return "the title dropdown did not open (descending to %s)" % pid
            # the section page behind the crumb can still be drawing (Cloud Search's jobs page on a loaded 2-core emulator): the
            # dropdown then lists the stale neighbourhood for a moment, so the entry is polled for, not read once
            picked = self.pick(step)
            for _ in range(3):
                if picked:
                    break
                self.back_if_dropdown()
                settle(2.5)
                if self.open_dropdown() is None:
                    return "the title dropdown did not open (descending to %s)" % pid
                picked = self.pick(step)
            if not picked:
                self.back_if_dropdown()
                if not self.strip_tab(step):
                    return "the dropdown lists no entry for page %s (via %s)" % (pid, step)
        return None

    # ── chrome state ─────────────────────────────────────────────────────────
    def chrome(self, nodes, selected=None):
        title = find(nodes, TITLE)
        items = [n for n in nodes if n.rid.startswith(ITEM)]
        labels = {n.rid[len(LABEL):] for n in nodes if n.rid.startswith(LABEL)}
        # only the shared second row's tabs: a page's own icon row may reuse the tab tag but sits in no strip or group box
        boxes = [n for n in nodes if n.rid in (STRIP, "navtop2_groups_box")]
        tabs = [n for n in nodes if n.rid.startswith(TAB) and any(b.l <= n.l and b.t <= n.t and n.r <= b.r and n.b <= b.b for b in boxes)]
        island, strip = find(nodes, ISLAND), find(nodes, STRIP)
        return {
            "row": title is not None,
            "items": len(items),
            "labels": labels,
            # the bars' own boxes: a tab or item is reported at Compose's 48 dp touch target, which a shrunk bar does not go below
            "bar_h": island.h if island else max((n.h for n in items), default=0),
            "tab_h": strip.h if strip else 0,
            "tabs": len(tabs),
            "scrollable": [n for n in nodes if n.scrollable and not n.rid.startswith(("pagetabs_", "navtop", "navside", "topbar", "bottomnav_")) and n.h >= 150],
        }

    def content_box(self, nodes):
        """The area between the first row (or the top) and the bottom bar: where the page lives."""
        title = find(nodes, TITLE)
        items = [n for n in nodes if n.rid.startswith(ITEM)]
        top = title.b if title else 0
        bottom = min((n.t for n in items), default=self.h)
        return top, bottom

    def signature(self, nodes, top, bottom):
        """What the page shows, with where: used to tell whether a swipe scrolled it. Chrome nodes are left out."""
        return sorted((n.text, n.l, n.t - top) for n in nodes if (n.text or n.desc) and n.t >= top and n.b <= bottom
                      and not n.rid.startswith(("bottomnav_", "pagetabs_", "navtop", "topbar")))

    # ── one page ─────────────────────────────────────────────────────────────
    def fill_registry_labels(self, build_json, ui):
        """A page whose label is data, not typed in build.json (Cloud Me Lnktree > Proj: ui.repo_tree.areas maps each page to a registry
        area code, the chip label is the area's label in the shipped outline) gets that label, so P4 compares against what is on screen."""
        rt = ui.get("repo_tree") or {}
        if not rt.get("areas"):
            return
        try:
            outline = json.load(open(os.path.join(os.path.dirname(os.path.abspath(build_json)), "data", "repos", rt.get("outline_asset", "repos.outline.json")), encoding="utf-8"))
        except (OSError, ValueError):
            return
        names = {x.get("code"): x.get("label") or x.get("name") for x in outline.get("areas", [])}
        by_page = {x["page"]: names.get(x["code"]) for x in rt["areas"] if x.get("page")}
        def fill(pages):
            for p in pages or []:
                if not p.get("label") and by_page.get(p.get("id")):
                    p["label"] = by_page[p["id"]]
                fill(p.get("pages"))
        for sec in self.sections.values():
            fill(sec.get("pages"))

    def has_pages(self, section):
        return bool((self.sections.get(section) or {}).get("pages"))

    def labels_under(self, section, pid):
        """Labels of the pages below [pid]: a container page shows its first child, so its title path ends in a child's label."""
        def find_page(pages):
            for p in pages or []:
                if p.get("id") == pid:
                    return p
                hit = find_page(p.get("pages"))
                if hit:
                    return hit
            return None
        def labels(p):
            return [c.get("label", "") for c in p.get("pages", [])] + [l for c in p.get("pages", []) for l in labels(c)]
        hit = find_page((self.sections.get(section) or {}).get("pages")) if pid else None
        return [l for l in labels(hit) if l] if hit else []

    def check_external(self, section, label, pid):
        """P7: the app is left for another one, Back returns, and the app is whole after it."""
        left = False
        for _ in range(8):
            settle(1.5)
            if not self.foreground():
                left = True
                break
        if not left:
            return {"external": "FAIL"}, ["P7 the page is declared external but the app was not left"]
        self.evidence("external_%s_%s" % (section, pid))
        back = 0
        # the other app may hold a sheet or a first-run screen of its own over the page: each takes one Back
        while back < 5 and not self.foreground():
            shell("input keyevent KEYCODE_BACK")
            back += 1
            settle(2.0)
        if not self.foreground():
            return {"external": "FAIL"}, ["P7 Back did not return to the app from the external page (%d presses)" % back]
        checks, fails = self.check_page(section, label, False, pid)
        checks["external"] = "left, back after %d" % back
        return checks, fails

    def check_page(self, section, label, via, pid=None):
        """Run P1-P4 on the page now shown. Returns (checks dict, [failures])."""
        checks, fails = {}, []
        nodes = dump()
        if nodes is None:
            return checks, ["the UI could not be read (uiautomator never returned a hierarchy)"]
        if not self.foreground():
            # a system dialog of the emulator (the Store's own "install unknown apps" prompt) can hold the focus: declined, then asked again
            clear_blockers(nodes)
            settle(1.5)
            nodes = dump() or nodes
            if not self.foreground():
                fails.append("P1 the app is not in the foreground after opening the page")
        title = find(nodes, TITLE)
        # A page that composes hundreds of rows keeps the 2-core emulator's main thread busy, and the accessibility tree uiautomator
        # reads can be a partial one for a few seconds. The first row is still required: poll for it and record how long it took.
        waited = 0
        while title is None and waited < 6 and self.foreground():
            settle(1.5)
            waited += 1
            nodes = dump() or nodes
            title = find(nodes, TITLE)
        if waited:
            checks["title_wait"] = "%s after %d poll(s)" % ("appeared" if title else "never appeared", waited)
        if title is None:
            fails.append("P4 the shared first row is not on screen (no %s)" % TITLE)
        elif via and not any(l.lower() in texts_in(nodes, title).lower() for l in [label] + self.labels_under(section, pid)):
            fails.append("P4 the title path does not end in '%s' after picking it (shows: %s)" % (label, texts_in(nodes, title).strip()[:80]))
        # P2 the dropdown opens, lists this page's neighbourhood, and closes
        dd = self.open_dropdown()
        if dd is None:
            fails.append("P2 the title dropdown did not open")
        else:
            if self.has_pages(section) and not findall(dd, ENTRY):
                fails.append("P2 the dropdown opened with no page entries")
            # the dropdown grows to its list, capped at the room below its anchor (NavDropdownSizing): never past the screen's bottom
            box = find(dd, DROPDOWN)
            if box is not None:
                checks["dropdown_h"] = box.h
                if box.b > self.h:
                    fails.append("P2 the dropdown runs off the screen (bottom %d > %d)" % (box.b, self.h))
            if section in self.shots:
                self.evidence("dropdown_open_%s_%s" % (section, pid or label))
            if not self.close_dropdown():
                fails.append("P2 the dropdown did not close on Back")
            elif not self.foreground() or not self.alive():
                fails.append("P2 closing the dropdown left the app")
        checks["dropdown"] = "ok" if not any(f.startswith("P2") for f in fails) else "FAIL"
        # P5 a section declared vertical_side_menu draws the menu (expanded or rail) and its toggle flips between the two states
        if (self.sections.get(section) or {}).get("nav_mode") == "vertical_side_menu" and self.has_pages(section):
            side = dump() or nodes
            if find(side, "navside_menu") is None:
                fails.append("P5 the section declares vertical_side_menu but no side menu is on screen")
            else:
                rail0 = bool(findall(side, "navside_rail_"))
                toggle = find(side, "navside_toggle")
                if toggle is None:
                    fails.append("P5 the side menu has no expand/collapse toggle")
                else:
                    tap(toggle)
                    settle(0.9)
                    flipped = dump() or []
                    if bool(findall(flipped, "navside_rail_")) == rail0:
                        fails.append("P5 the side menu's toggle did not switch between the expanded menu and the rail")
                    t2 = find(flipped, "navside_toggle")
                    if t2 is not None:
                        tap(t2)
                        settle(0.6)
            checks["sidemenu"] = "ok" if not any(f.startswith("P5") for f in fails) else "FAIL"
        # P3 scroll the content up: the chrome must collapse when the page scrolled
        nodes = dump() or nodes
        before = self.chrome(nodes)
        top, bottom = self.content_box(nodes)
        if not before["row"] or before["items"] == 0 or bottom - top < 200:
            checks["scroll"] = "n/a"
            return checks, fails
        sig0 = self.signature(nodes, top, bottom)
        x = self.w // 2
        y1, y2 = int(top + (bottom - top) * 0.8), int(top + (bottom - top) * 0.2)
        # HIDDEN: drag up and keep the finger on the screen; everything must be gone while it is down.
        # A heavy embedded site (me/leafy, run 40822135662) can still be loading when the first drag lands and ignores it: the
        # same assertion is kept, the hold is only repeated (up to 3 drags, finger lifted between them) until the page takes it
        held = []
        for attempt in range(3):
            motion("DOWN", x, y1)
            steps = 8
            for i in range(1, steps + 1):
                motion("MOVE", x, y1 + (y2 - y1) * i // steps)
                time.sleep(0.05)
            # the exit animation of the bars may need a moment on the 2-core emulator: poll for the bars to be gone
            gone = False
            for _ in range(6):
                settle(0.8)
                held = dump() or []
                h0 = self.chrome(held)
                if not (h0["row"] or find(held, ISLAND) is not None or h0["items"] or find(held, STRIP) is not None or h0["tabs"]):
                    gone = True
                    break
            if gone or attempt == 2:
                break
            motion("UP", x, y2)
            settle(2.0)
        # PER GESTURE: the touch that hid the bars cannot bring them back. Still holding the same finger, drag back DOWN the screen
        # (an upward scroll); every bar must stay away. Only a NEW gesture (finger lifted, then an upward swipe, below) restores them.
        lift_y = y2
        if gone:
            for i in range(1, 5):
                motion("MOVE", x, y2 + (y1 - y2) * i // 8)
                time.sleep(0.05)
            lift_y = y2 + (y1 - y2) // 2
            settle(1.2)
            rev = dump() or []
            r0 = self.chrome(rev)
            checks["same_gesture"] = "hidden"
            if r0["row"] or find(rev, ISLAND) is not None or r0["items"] or find(rev, STRIP) is not None or r0["tabs"]:
                checks["same_gesture"] = "FAIL"
                fails.append("P3 per-gesture: scrolling back up within the SAME held touch brought the bars back (only a new gesture may)")
        motion("UP", x, lift_y)
        settle(0.5)
        # a NEW downward gesture (lifted first): the bars stay hidden
        swipe(x, y1, y2)
        settle(1.2)
        self.hide_ime()   # a long press in a text page may raise the keyboard, which hides the bar by design
        nodes2 = dump()
        # a page's own scroll reaches the chrome through a bridge on the 2-core emulator's main thread: give it a few seconds to
        # land before reading the final state (the same end state is asserted, only the wait is longer: a frame that still shows the page
        # before the gesture, e.g. the previous page's title under a faded first row, is a loaded emulator that has not drawn yet)
        for _ in range(10):
            if nodes2 is None or not self.chrome(nodes2)["row"]:
                break
            settle(1.2)
            nodes2 = dump() or nodes2
        if nodes2 is None:
            fails.append("P3 the UI could not be read after scrolling")
            return checks, fails
        after = self.chrome(nodes2)
        # a fling over a heavy embedded site (me/leafy, run 40790949210) keeps the page scrolling after the finger lifts, and the bar
        # keeps scrolling after the finger lifts: give it a moment to settle (the end state asserted is: every bar still away)
        for _ in range(2):
            if after["row"] or after["items"]:
                break
            settle(1.2)
            nodes2 = dump() or nodes2
            after = self.chrome(nodes2)
        checks["metrics"] = "bar %d->%d tabs %d->%d labels %d->%d" % (before["bar_h"], after["bar_h"], before["tab_h"], after["tab_h"], len(before["labels"]), len(after["labels"]))
        collapsed = not after["row"]
        sig1 = self.signature(nodes2, *self.content_box(nodes2)) if after["row"] else None
        if collapsed:
            checks["scroll"] = "scrolled"
            h = self.chrome(held)
            if h["row"] or find(held, ISLAND) is not None or h["items"] or find(held, STRIP) is not None or h["tabs"]:
                fails.append("P3 hidden: while the finger is down every bar must be away (first row %s, bottom items %d, second-row tabs %d)" % (h["row"], h["items"], h["tabs"]))
            checks["states"] = "default>hidden>hidden>default"
            if after["items"]:
                fails.append("P3 scroll-hide: after the finger lifted the bottom bar came back (every bar stays away until an upward scroll)")
            if find(nodes2, STRIP) is not None or after["tabs"]:
                fails.append("P3 scroll-hide: after the finger lifted the second row came back (every bar stays away until an upward scroll)")
            # a NEW upward gesture restores: each swipe is its own touch (input swipe lifts the finger between them)
            want_labels = before["items"] if self.labels_declared else 0
            # up to 3 rounds of upward gestures (#1760: a first page right after the launch, Cloud News media and Cloud Dialer home, did not
            # take the first round on a loaded emulator, the same app passed on the next run): the same end state is asserted, a reader
            # swipes again too
            for _round in range(3):
                for _ in range(3):
                    swipe(x, y2, y1)
                    settle(0.5)
                settle(1.0)
                nodes3 = dump() or []
                back = self.chrome(nodes3)
                # a heavy embedded site (me/leafy, run 40805138692) lands the restore a few frames late; its evidence shot showed the full
                # chrome back: poll for it (same end state asserted: first row, every label, full bar)
                for _ in range(6):
                    if back["row"] and len(back["labels"]) >= want_labels:
                        break
                    settle(1.2)
                    nodes3 = dump() or nodes3
                    back = self.chrome(nodes3)
                if back["row"] and len(back["labels"]) >= want_labels:
                    if _round:
                        checks["restore_round"] = _round + 1
                    break
            if not back["row"] or len(back["labels"]) < want_labels:
                # #1760 debug: what the app fed the chrome during the gesture, and the window state (kept with the page's evidence)
                safe = re.sub(r"\W", "_", "p3_restore_" + self.pkg)
                with open(os.path.join(self.out, "dumps", safe + ".txt"), "a") as f:
                    f.write(shell("logcat -d -s ChromeScroll:D 2>/dev/null | tail -80", timeout=60))
                    f.write("\n--- window ---\n" + shell("dumpsys window | grep -E 'mCurrentFocus|mInputMethod|Window #' | head -12", timeout=30))
            if not back["row"]:
                fails.append("P3 scrolled back up: the first row did not return")
            if len(back["labels"]) < want_labels:
                fails.append("P3 scrolled back up: bottom labels did not return (%d of %d)" % (len(back["labels"]), want_labels))
            if not self.labels_declared and back["labels"]:
                fails.append("P3 the app declares an icon-only bottom bar (ui.bottom_labels false) but %d label(s) are drawn" % len(back["labels"]))
            if abs(back["bar_h"] - before["bar_h"]) > 3:
                fails.append("P3 scrolled back up: the bottom bar did not restore (%d vs %d px)" % (back["bar_h"], before["bar_h"]))
        else:
            moved = sig1 != sig0
            if moved and before["scrollable"]:
                checks["scroll"] = "scrolled"
                fails.append("P3 the content scrolled but the chrome did not collapse (first row still on screen)")
            elif moved:
                # something moved but the page offers no scrollable container: a map or canvas panned, not a list scrolled
                checks["scroll"] = "panned"
                if after["items"] != before["items"] or len(after["labels"]) != len(before["labels"]):
                    fails.append("P3 a page that does not scroll changed the bottom bar")
            else:
                checks["scroll"] = "fixed"
                if after["items"] != before["items"] or len(after["labels"]) != len(before["labels"]):
                    fails.append("P3 a page that does not scroll changed the bottom bar")
        return checks, fails

    def ensure_chrome(self, section):
        """A page that left the chrome collapsed must not fail every page after it: bring it back, relaunching if it will not come."""
        nodes = dump() or []
        if find(nodes, TITLE) is not None:
            return
        x = self.w // 2
        for _ in range(3):
            swipe(x, int(self.h * 0.3), int(self.h * 0.8))
            settle(0.8)
        nodes = dump() or []
        if find(nodes, TITLE) is None:
            self.relaunch_to(section)

    def run_page(self, section, pid, label, via_dropdown, up=(), retry=False):
        name = "%s/%s" % (section, pid)
        t0 = time.time()
        shell("logcat -b all -c")
        shell("cmd statusbar collapse")  # a stray swipe from the top edge must not leave the shade over every later page
        self.hide_ime()
        if "packageinstaller" in shell("dumpsys window | grep -m1 mCurrentFocus"):  # the app's own self-update asked for "install unknown apps": decline it
            clear_blockers(dump() or [])
            settle(1.5)
        if not self.foreground():  # an earlier page left the app (a stray Back, a death): come back before walking this one
            self.relaunch_to(section)
        self.ensure_chrome(section)
        # a page behind an ancestor that could not be opened is not reachable either: reported (a failure, naming the ancestor) without the
        # minutes of climbing that every such page cost (#1760: Cloud C3 Ops > Orchestration did not open, its six pages took 10 minutes each)
        blocked = next((a for a in up if a in self.unopened), None)
        err = ("%s is behind %s, which did not open (its own failure above)" % (pid, blocked)) if blocked else (self.goto(pid, label, up) if via_dropdown else None)
        if err:
            checks, fails = {}, [err]
        elif via_dropdown and (section, pid) in self.external:
            checks, fails = self.check_external(section, label, pid)
        else:
            checks, fails = self.check_page(section, label, via_dropdown, pid)
        if fails and not blocked and any(f.startswith(("P4 the title path does not end in", "the dropdown lists no entry", "the title dropdown did not open")) for f in fails):
            self.unopened.add(pid)
        died = not self.alive()
        crashed, log = self.crashed()
        if died and not crashed and not retry and "dying proc com.google.android.gms" in shell("logcat -d -b events -v brief 2>/dev/null | grep am_kill | grep -F %s" % self.pkg, timeout=60):
            # the emulator's Google Play services restarted and the system took this app (a downloadable-fonts client) down with it:
            # not a nav fault. Relaunch and walk the page again once; a second death is reported
            print("note %s: killed with Google Play services on the emulator, walking it again" % name, flush=True)
            self.relaunch_to(section)
            return self.run_page(section, pid, label, via_dropdown, up, retry=True)
        anr = self.app_anr()
        if anr:
            fails.insert(0, "P1 the app did not respond (ANR in %s)" % anr)
        if crashed or died:
            fails.insert(0, "P1 the app %s" % ("crashed (FATAL EXCEPTION in logcat)" if crashed else "died"))
            with open(os.path.join(self.out, "dumps", re.sub(r"\W", "_", name) + ".logcat.txt"), "w") as f:
                f.write(log)
                if died and not crashed:  # a death with no crash: who killed it (the system, a signal, finish())
                    f.write("\n--- process events ---\n" + shell("logcat -d -b all -v brief 2>/dev/null | grep -E 'am_proc_died|am_kill|am_finish|ActivityManager.*(%s|Killing)|lowmemorykiller|libc.*Fatal signal' | tail -40" % re.escape(self.pkg), timeout=60))
        checks["alive"] = "FAIL" if (crashed or died) else "ok"
        if fails:
            self.evidence(name)
        elif section in self.shots:
            self.page_shots(name)
        self.results.append({"section": section, "page": pid, "label": label, "status": "FAIL" if fails else "PASS",
                             "checks": checks, "failures": fails, "seconds": round(time.time() - t0, 1)})
        print("%s %-34s %s" % ("FAIL" if fails else "ok  ", name, "; ".join(fails) or checks), flush=True)
        if crashed or died:
            self.relaunch_to(section)

    def relaunch_to(self, section):
        if self.launch() is not None and section in self.bottom:
            n = self.bar_item(section)[0]
            if n:
                tap(n)
                settle(1.2)

    def find_scrolling(self, rid, frames=8):
        """Swipe the page up until [rid] is on screen (the About cards and General's sections are one long column)."""
        for _ in range(frames):
            nodes = dump() or []
            n = find(nodes, rid)
            if n is not None and n.t < self.h * 0.9:
                return n
            swipe(self.w // 2, int(self.h * 0.75), int(self.h * 0.35))
            settle(0.6)
        return None

    def visit_configs_pages(self):
        """Configs > General and Configs > About, the two pages every app on the shared scaffold gets from libs:ui-nav-bars: opened from the
        last two entries of the title dropdown, checked by tag (General: one anchor and one section per declared id, a tap on an anchor
        brings its section up; About: every field card and both Open buttons) and photographed top to bottom (always, not only with --shots:
        the owner reviews these two pages by screenshot). Back closes the page and the app stays in front."""
        build = json.load(open(self.a.build_json, encoding="utf-8"))
        decl = build.get("configs_pages") or {}
        sids = [x.get("id") for x in ((decl.get("general") or {}).get("sections") or [])]
        if "update" not in sids:  # every app gets Update by default, right after Perms (FleetConfigs.withDefaults)
            sids.insert(sids.index("perms") + 1 if "perms" in sids else 0, "update")
        for page in ("general", "about"):
            t0, fails, checks = time.time(), [], {}
            if self.bottom:
                self.relaunch_to(self.bottom[0])
            nodes = self.open_dropdown()
            entry = None
            if nodes is None:
                fails.append("P4 the title dropdown did not open")
            else:
                # #1760 to the dropdown's end (it stops when nothing moves): the Configs entries close the list, under Cloud C3's whole
                # drawer tree, which six fixed swipes did not always pass
                for _ in range(DROPDOWN_SWIPES):
                    entry = find(nodes, CFG_ENTRY[page])
                    if entry is not None:
                        break
                    if find(nodes, DROPDOWN) is None or not self.scroll_dropdown(nodes):
                        break
                    nodes = dump() or nodes
                if entry is None:
                    self.evidence("configs_%s_dropdown" % page)
                    fails.append("C1 the dropdown has no %s entry (Configs \u25b8 %s)" % (CFG_ENTRY[page], page.capitalize()))
                    self.back_if_dropdown()
            if entry is not None:
                tap(entry)
                settle(2.0)
                nodes = dump() or []
                if find(nodes, FC_PAGE[page]) is None:
                    fails.append("C2 %s did not open (no %s)" % (page, FC_PAGE[page]))
                else:
                    self.evidence("configs_%s_0" % page)
                    if page == "general":
                        missing = [i for i in sids if find(nodes, FC_ANCHOR + i) is None]
                        checks["anchors"] = "%d/%d" % (len(sids) - len(missing), len(sids))
                        if missing:
                            fails.append("C3 General has no anchor for %s" % ", ".join(missing))
                        for i in sids:
                            # the v2 grid sits at the top of the one General page: back up to it before each tap. A tap on the
                            # title jumps there; swiping over the sections could land on a live control (the UI section's nav
                            # toggles) and close Configs. Swipes are the fallback for a build without the title jump.
                            t = find(dump() or [], "fleetcfg_title")
                            if t is not None:
                                tap(t)
                                settle(0.6)
                            a = None
                            for _ in range(6):
                                a = find(dump() or [], FC_ANCHOR + i)
                                if a is not None:
                                    break
                                swipe(self.w // 2, int(self.h * 0.3), int(self.h * 0.85))
                                settle(0.4)
                            if a is None:
                                fails.append("C4 the %s anchor is not on the grid" % i)
                                continue
                            tap(a)
                            settle(1.2)
                            sec = find(dump() or [], FC_SECTION + i)
                            if sec is None or sec.t > self.h * 0.6:
                                fails.append("C4 the %s anchor did not bring its section up" % i)
                            self.evidence("configs_general_%s" % i)
                            if i == "perms":
                                # #1760 Cloud Store: the evidence dump just taken held perms:grant-all and the next read did not (its background
                                # installs redraw the window); the same tags are required, read up to three times before the section is called empty
                                for _ in range(3):
                                    pn = dump() or []
                                    if find(pn, "perms:grant-all") or find(pn, "perms:all-granted") or find(pn, "perms:section"):
                                        break
                                    settle(1.5)
                                if find(pn, "perms:grant-all") is None and find(pn, "perms:all-granted") is None and find(pn, "perms:section") is None:
                                    fails.append("C7 General's Perms section shows neither Grant all nor all granted")
                            if i == "update":
                                chk = find(dump() or [], "fleetcfg_update_check")
                                if chk is None:
                                    fails.append("C8 General's Update section has no Check for updates")
                                else:
                                    tap(chk)
                                    settle(6.0)
                                    self.evidence("configs_general_update_checked")
                                if find(dump() or [], "fleetcfg_update_open_store") is None:
                                    fails.append("C8 General's Update section has no Update button")
                    else:
                        seen = []
                        for f in FC_ABOUT_FIELDS:
                            # frames: Cloud Me's Permissions card (every runtime and special permission it holds) is longer than 8 swipes
                            if self.find_scrolling(FC_ABOUT + f, frames=30) is None:
                                fails.append("C5 About has no %s card" % f)
                            else:
                                seen.append(f)
                        for btn in ("fleetcfg_open_store", "fleetcfg_open_superapp"):
                            if self.find_scrolling(btn, frames=30) is None:
                                fails.append("C5 About has no %s button" % btn)
                        checks["fields"] = "%d/%d" % (len(seen), len(FC_ABOUT_FIELDS))
                        for _ in range(8):
                            swipe(self.w // 2, int(self.h * 0.3), int(self.h * 0.8))
                            settle(0.3)
                        for i in range(0, 10):
                            self.evidence("configs_about_%d" % i)
                            swipe(self.w // 2, int(self.h * 0.8), int(self.h * 0.25))
                            settle(0.8)
                    back = find(dump() or [], FC_BACK)
                    if back is not None:
                        tap(back)
                    else:
                        shell("input keyevent KEYCODE_BACK")
                    settle(1.0)
                    if not self.foreground():
                        fails.append("C6 closing %s left the app" % page)
            if self.crashed()[0]:  # crashed() returns (flag, log): the tuple itself is always truthy
                fails.append("the app crashed on Configs \u25b8 %s" % page.capitalize())
            if fails:
                self.evidence("configs_%s_fail" % page)
            self.results.append({"section": "configs", "page": page, "label": "Configs \u25b8 " + page.capitalize(),
                                 "status": "FAIL" if fails else "PASS", "checks": checks, "failures": fails, "seconds": int(time.time() - t0)})

    def visit_section(self, sid):
        sec = self.sections.get(sid)
        if sec is None:
            self.results.append({"section": sid, "page": "-", "label": sid, "status": "FAIL", "checks": {},
                                 "failures": ["build.json::ui.bottom_nav names a section ui.sections does not declare"], "seconds": 0})
            return
        on_bar = sid in self.bottom
        self.hide_ime()
        nodes = dump() or []
        if not any(n.rid.startswith(ITEM) for n in nodes) and dropdown_open(nodes):
            # #1760 a title dropdown still open from the step before is a popup window over the page: the dump holds it alone, never the bar
            self.back_if_dropdown()
            nodes = dump() or []
        if not any(n.rid.startswith(ITEM) for n in nodes) and clear_blockers(nodes):
            settle(1.5)
            nodes = dump() or []
        opener = find(nodes, CONFIGS)
        if on_bar:
            opener, nodes = self.bar_item(sid)
        if opener is None:
            self.results.append({"section": sid, "page": "-", "label": sec.get("label", sid), "status": "FAIL", "checks": {},
                                 "failures": ["P4 no %s on screen to open the section (items on screen: %s; foreground: %s)" % (
                                     (ITEM + sid) if on_bar else CONFIGS,
                                     ", ".join(sorted(n.rid.split("/")[-1] for n in nodes if n.rid.startswith(ITEM))) or "none",
                                     "yes" if self.foreground() else "no")], "seconds": 0})
            self.evidence("%s_no_opener" % sid)
            return
        tap(opener)
        settle(1.6)
        if not on_bar:
            # an app whose gear opens the fleet Configs screen (Cloud Search, #1697) covers the whole shell with it, the title dropdown
            # included: leave it by its own back arrow first, the section is then entered from the dropdown of the page underneath
            # #1760 an app with ONE Configs of its own (Cloud Dialer's DialerConfigsActivity, onConfigsPage) opens that full screen instead:
            # it is left by its own back arrow (tag <app>_configs_back), else by system Back, which the screen documents as closing it
            cfg_nodes = dump() or []
            cfg_back = find(cfg_nodes, FC_BACK) or next((n for n in cfg_nodes if n.rid.endswith("_configs_back")), None)
            if cfg_back is not None:
                tap(cfg_back)
                settle(1.6)
            elif cfg_nodes and find(cfg_nodes, TITLE) is None and find(cfg_nodes, MORE) is None and self.foreground():
                shell("input keyevent KEYCODE_BACK")
                settle(1.6)
            # #1483 an off-bar section is reached the way a user reaches it: the gear opens the app, then the title dropdown's section
            # list (every declared section is a peer there, P6) opens the section itself; its pages are then walked from its own root
            err = self.enter_section(sid)
            if err:
                self.results.append({"section": sid, "page": "-", "label": sec.get("label", sid), "status": "FAIL", "checks": {},
                                     "failures": [err], "seconds": 0})
                self.evidence("%s_no_section_entry" % sid)
                return
        pages = [p for p in pages_of(sec)]
        mine = getattr(self, "mine", None)  # this shard's (section, page) rows; None = all
        # the section itself (its first page is what it opens on)
        if mine is None or (sid, sid) in mine:
            self.run_page(sid, sid, sec.get("label", sid), False)
        for pid, label, launch, up in pages:
            if mine is not None and (sid, pid) not in mine:
                continue
            if time.time() > self.deadline:
                self.results.append({"section": sid, "page": pid, "label": label, "status": "FAIL", "checks": {}, "seconds": 0,
                                     "failures": ["walk budget of %d min exhausted before this page: shard the app (nav-walk-apps.json shard)" % self.a.budget_min]})
                continue
            if launch:
                self.results.append({"section": sid, "page": pid, "label": label, "status": "SKIP", "checks": {"note": "launch hand-off to another app, not a page"},
                                     "failures": [], "seconds": 0})
                continue
            if pid == sid:
                continue
            try:
                self.run_page(sid, pid, label, True, up)
            except subprocess.TimeoutExpired as ex:  # the dump timed out twice (read_hierarchy): THIS page is red, the next is walked
                self.results.append({"section": sid, "page": pid, "label": label, "status": "FAIL", "checks": {}, "seconds": 0,
                                     "failures": ["driver error on this page: %r" % ex]})

    def run(self):
        if self.cfg.get("scenes_only"):
            # nav-walk-apps.json `scenes_only` (#1717): an app whose whole UI is its own full-screen shell (Cloud Notes: the vault) has no
            # shared bars, so there is no launch check, section walk or Configs walk: only its scenes are photographed (and a scene that
            # finds nothing is reported, never silent).
            import signal

            def _alarm_scenes(_sig, _frm):
                raise SectionTimeout("scenes exceeded their time budget")

            signal.signal(signal.SIGALRM, _alarm_scenes)
            signal.alarm(max(SECTION_BUDGET, 90 * len(self.cfg.get("scenes") or [1]) * len(self.cfg.get("scene_themes", ["dark", "light"]))))
            try:
                self.run_scenes()
            except Exception as ex:  # evidence only: a driver fault is reported, never silent
                self.results.append({"section": "scene", "page": "-", "label": "scenes", "status": "SKIP", "checks": {"note": "scene driver error: %r" % ex},
                                     "failures": [], "seconds": 0})
            finally:
                signal.alarm(0)
            self.report()
        if self.launch() is None:
            self.evidence("launch")
            seen = " ".join(n.text for n in (dump() or []) if n.text)
            if "Add account" in seen:
                # a mail client has no chrome until an account exists, and the CI emulator has no mail server to sign in to: reported as
                # SKIP with the reason, never as a pass (the side menu is held by the Robolectric tests, the account-less screen by none)
                self.results.append({"section": "-", "page": "launch", "label": "launch", "status": "SKIP",
                                     "checks": {"note": "onboarding (Add account): the shared bars exist only once an account is signed in"},
                                     "failures": [], "seconds": 60})
                self.report()
            known = self.cfg.get("known_launch_no_bars")
            if known:
                # nav-walk-apps.json `known_launch_no_bars`: the ONE launch check (shared bars on the first screen) of an app whose old UI is being
                # replaced; reported SKIP with the pointer to the ticket, never PASS, and no other check of the app is excluded
                self.results.append({"section": "-", "page": "launch", "label": "launch", "status": "SKIP",
                                     "checks": {"note": "known, no shared bars on launch: %s" % known}, "failures": [], "seconds": 60})
                self.report()
            self.results.append({"section": "-", "page": "launch", "label": "launch", "status": "FAIL", "checks": {},
                                 "failures": ["the shared bottom nav never appeared within 60 s of launch (no %s*)" % ITEM], "seconds": 60})
        else:
            import signal

            def _alarm(_sig, _frm):
                raise SectionTimeout("section exceeded its time budget")

            signal.signal(signal.SIGALRM, _alarm)
            signal.alarm(SECTION_BUDGET)
            first = self.a.shard.split("/")[0] == "1" and not self.a.sections
            try:
                if first:
                    self.check_section_list()
            except Exception as ex:  # a driver fault must show as a failed check, never as silence
                self.results.append({"section": "-", "page": "sections", "label": "Section list", "status": "FAIL", "checks": {},
                                     "failures": ["driver error: %r" % ex], "seconds": 0})
            finally:
                signal.alarm(0)
            order = self.bottom + [s for s in self.sections if s not in self.bottom]
            if self.a.sections:  # an explicit list (a debug walk of one section)
                order = [s for s in order if s in set(self.a.sections.split(","))]
            shard_i, shard_n = (int(x) for x in self.a.shard.split("/"))
            self.mine = None
            if shard_n > 1:
                rows = [(s, p) for s in order for p in [s] + [x[0] for x in pages_of(self.sections.get(s) or {}) if x[0] != s]]
                self.mine = set(shard_rows(rows, shard_i, shard_n))
                order = [s for s in order if any(r[0] == s for r in self.mine)]
            for sid in order:
                if time.time() > self.deadline:
                    # the job's own budget, kept under the runner's step timeout: what is left is REPORTED as failed (the report and the
                    # evidence of everything walked still upload), never lost to a killed step
                    self.results.append({"section": sid, "page": "-", "label": sid, "status": "FAIL", "checks": {},
                                         "failures": ["walk budget of %d min exhausted before this section: shard the app (nav-walk-apps.json shard)" % self.a.budget_min], "seconds": 0})
                    continue
                if not emulator_alive():
                    self.results.append({"section": sid, "page": "-", "label": sid, "status": "FAIL", "checks": {},
                                         "failures": ["emulator unresponsive (adb or system_server gone): remaining sections not walked"], "seconds": 0})
                    break
                # the budget grows with the section's pages: Cloud Me's "me" holds 10 embedded sites at 1.5 to 3.3 min each on the
                # emulator and overran a flat 900 s while alive (run 40790949210); a wedged emulator is still caught per section
                signal.alarm(max(SECTION_BUDGET, PAGE_BUDGET * (len([r for r in self.mine if r[0] == sid]) if self.mine else 1 + len(pages_of(self.sections.get(sid) or {})))))
                try:
                    self.visit_section(sid)
                except Exception as ex:  # a driver fault must show as a failed page, never as silence
                    self.results.append({"section": sid, "page": "-", "label": sid, "status": "FAIL", "checks": {},
                                         "failures": ["driver error: %r" % ex], "seconds": 0})
                    try:
                        self.evidence("%s_driver_error" % sid)
                    except Exception:
                        pass
                finally:
                    signal.alarm(0)
            if first and emulator_alive():
                signal.alarm(max(SECTION_BUDGET, PAGE_BUDGET * 4))
                try:
                    self.visit_configs_pages()
                except Exception as ex:  # a driver fault must show as a failed page, never as silence
                    self.results.append({"section": "configs", "page": "-", "label": "Configs", "status": "FAIL", "checks": {},
                                         "failures": ["driver error: %r" % ex], "seconds": 0})
                finally:
                    signal.alarm(0)
            if first and emulator_alive() and self.cfg.get("scenes"):
                signal.alarm(max(SECTION_BUDGET, 90 * len(self.cfg["scenes"]) * len(self.cfg.get("scene_themes", ["dark", "light"]))))
                try:
                    self.run_scenes()
                except Exception as ex:  # evidence only: a driver fault is reported, never silent
                    self.results.append({"section": "scene", "page": "-", "label": "scenes", "status": "SKIP", "checks": {"note": "scene driver error: %r" % ex},
                                         "failures": [], "seconds": 0})
                finally:
                    signal.alarm(0)
        self.report()

    # ── scenes (#1369): declared screenshots for a reviewer, dark and light ──
    def find_any(self, nodes, want):
        """A node whose resource id, text or content description equals [want] (the WebView exposes aria-labels as descriptions)."""
        for n in nodes or []:
            if want in (n.rid, n.text, n.desc):
                return n
        return None

    def scene_step(self, step):
        kind, arg = step[0], (step[1] if len(step) > 1 else None)
        if kind == "wait":
            settle(float(arg)); return True
        if kind == "type":  # into the focused field
            shell("input text %s" % shlex.quote(str(arg).replace(" ", "%s"))); settle(0.8); return True
        if kind == "push":  # a repo path onto the device (scene_setup): ["push", "<repo-relative src>", "<device dest>"]
            repo = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
            adb("push", os.path.join(repo, arg), step[2]); return True
        if kind == "shell":  # a device shell command (scene_setup); {pkg} is the app's package
            shell(str(arg).replace("{pkg}", self.pkg)); return True
        if kind == "key":
            shell("input keyevent %s" % arg); settle(1.0); return True
        if kind == "stop":  # #1717 kill the app (a swipe-away / process death): its tabs and prefs must come back from storage
            shell("am force-stop %s" % self.pkg); settle(2); return True
        if kind == "start":  # #1717 launch it again from the launcher and wait [arg] seconds for it to boot
            shell("monkey -p %s -c android.intent.category.LAUNCHER 1" % self.pkg); settle(float(arg or self.cfg.get("scene_boot_s", 8))); return True
        if kind == "shot":  # #1717 an extra screenshot inside a scene: <scene name>_<arg>
            self.evidence("%s_%s" % (self.scene_name, arg)); return True
        if kind == "expect":  # #1717 a node (resource id, text or description) must be on screen within 10 s; a miss fails the scene
            deadline = time.time() + 10
            while time.time() < deadline:
                if self.find_any(dump(2), arg) is not None:
                    return True
                settle(1.0)
            return False
        if kind == "view":  # #1401 open the deterministic local test page (start_page) in the app, as a VIEW intent
            uri = self.start_page()
            if not uri:
                return False
            act = shell("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER %s" % self.pkg).strip().splitlines()
            shell("am start -W -n %s -a android.intent.action.VIEW -d %s -t multipart/related" % (act[-1].strip() if act else self.pkg, uri), timeout=120)
            settle(3); return True
        if kind == "swipe":  # #1401 scroll the content up by about half a screen, [arg] times
            for _ in range(int(arg or 1)):
                swipe(self.w // 2, int(self.h * 0.75), int(self.h * 0.3)); settle(0.8)
            return True
        if kind == "edge":  # a swipe in from the left or right edge (Obsidian's drawers)
            y = self.h // 2
            x0, x1 = (5, int(self.w * 0.7)) if arg == "left" else (self.w - 5, int(self.w * 0.3))
            shell("input swipe %d %d %d %d 300" % (x0, y, x1, y)); settle(1.2); return True
        if kind == "tap":  # resource id, text or content description; waits up to 10 s for it
            deadline = time.time() + 10
            while time.time() < deadline:
                n = self.find_any(dump(2), arg)
                if n is not None:
                    tap(n); settle(1.5); return True
                settle(1.0)
            return False
        raise ValueError("unknown scene step %r" % (step,))

    def run_scenes(self):
        scenes = self.cfg.get("scenes") or []
        if not scenes:
            return
        shell("settings put global cloud_nav_ui_mode %s" % self.cfg.get("scene_nav_mode", "classic"))
        for st in self.cfg.get("scene_setup", []):
            self.scene_step(st)
        try:
            for theme in self.cfg.get("scene_themes", ["dark", "light"]):
                shell("cmd uimode night %s" % ("yes" if theme == "dark" else "no"))
                # every theme starts from the same app state (scenes persist prefs, tabs and the mounted vault)
                for st in self.cfg.get("scene_theme_setup", []):
                    self.scene_step(st)
                for sc in scenes:
                    if "themes" in sc and theme not in sc["themes"]:  # a scene may be limited to some themes (nav-walk-apps.json scene `themes`)
                        continue
                    name, t0 = "scene_%s_%s" % (theme, sc["name"]), time.time()
                    self.scene_name = name
                    shell("am force-stop %s" % self.pkg)
                    shell("monkey -p %s -c android.intent.category.LAUNCHER 1" % self.pkg)
                    settle(float(self.cfg.get("scene_boot_s", 8)))
                    missed = next((st for st in sc.get("steps", []) if not self.scene_step(st)), None)
                    settle(1.5)
                    self.evidence(name)
                    self.results.append({"section": "scene", "page": "%s/%s" % (theme, sc["name"]), "label": sc["name"],
                                         "status": ("FAIL" if sc.get("assert") else "SKIP") if missed else "PASS",
                                         "checks": {"note": ("step found nothing: %r" % (missed,)) if missed else "shots/%s.png" % name},
                                         "failures": ["step found nothing: %r" % (missed,)] if missed and sc.get("assert") else [], "seconds": int(time.time() - t0)})
        finally:
            shell("cmd uimode night no")
            shell("settings put global cloud_nav_ui_mode classic")

    def report(self):
        app = self.a.app
        with open(os.path.join(self.out, "report.json"), "w") as f:
            json.dump({"app": app, "pkg": self.pkg, "results": self.results}, f, indent=1)
        n = {k: sum(1 for r in self.results if r["status"] == k) for k in ("PASS", "FAIL", "SKIP")}
        lines = ["### %s (%s): %d passed, %d failed, %d skipped (%d 'not responding' dialogs waited out)" % (app, self.pkg, n["PASS"], n["FAIL"], n["SKIP"], ANRS[0]), "",
                 "| section / page | result | dropdown | scroll | metrics (px) | detail |", "|---|---|---|---|---|---|"]
        for r in self.results:
            c = r["checks"]
            lines.append("| %s/%s | %s | %s | %s | %s | %s |" % (r["section"], r["page"], r["status"], c.get("dropdown", "-"), c.get("scroll", "-"), c.get("metrics", "-"),
                                                          ("; ".join(r["failures"]) or c.get("note", "")).replace("|", "/")))
        open(os.path.join(self.out, "report.md"), "w").write("\n".join(lines) + "\n")
        print("\n".join(lines))
        sys.exit(1 if n["FAIL"] else 0)


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--app", required=True)
    p.add_argument("--build-json", required=True)
    p.add_argument("--pkg", required=True)
    p.add_argument("--out", required=True)
    p.add_argument("--shots", default="", help="comma list of section ids whose passing pages are photographed too")
    p.add_argument("--shard", default="1/1", help="i/n: walk only the i-th of n page shards (Configs pages, the section list and scenes run in shard 1)")
    p.add_argument("--sections", default="", help="comma list of section ids: walk only these (debugging one section)")
    p.add_argument("--budget-min", type=int, default=75, help="minutes after which the sections not yet walked are reported failed instead of the step being killed")
    Walk(p.parse_args()).run()
