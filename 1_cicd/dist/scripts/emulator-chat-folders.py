# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/emulator-chat-folders.py ───
#!/usr/bin/env python3
"""#2243 / #2215 Cloud Chat's folder sidebar, on an emulator against the server emulator-chat-folders-seed.py filled.

Scenes: the whole tree expanded, every filing folder collapsed (the tree on one screen), a parent collapsed and expanded, the state after
an app restart, the folder menu, the channel menu, a tap outside closing each, Channel Info. Evidence: PNG per scene, summary.txt with one
line per assertion. Exit 1 when any assertion fails.

  emulator-chat-folders.py <apk> <expect.json> <server-url-in-emulator> <password> <out-dir>
"""
import json
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

apk, expect_path, server, password, out = sys.argv[1:6]
PKG = "com.diegonmarcos.comms.chat"
expect = json.load(open(expect_path, encoding="utf-8"))
FOLDERS, CHANNELS = expect["folders"], expect["channels"]
os.makedirs(out, exist_ok=True)
fails = []


def note(ok, what):
    line = "%s %s" % ("OK  " if ok else "FAIL", what)
    print(line, flush=True)
    with open(out + "/summary.txt", "a", encoding="utf-8") as f:
        f.write(line + "\n")
    if not ok:
        fails.append(what)


def adb(*args, binary=False):
    r = subprocess.run(["adb", *args], capture_output=True, timeout=180)
    return r.stdout if binary else r.stdout.decode("utf-8", "replace")


def sh(cmd):
    return adb("shell", cmd)


class Node:
    def __init__(self, e):
        self.rid, self.text, self.desc = e.get("resource-id", ""), e.get("text", ""), e.get("content-desc", "")
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", e.get("bounds", "[0,0][0,0]")))
        self.x1, self.y1, self.x2, self.y2 = x1, y1, x2, y2
        self.x, self.y = (x1 + x2) // 2, (y1 + y2) // 2
        self.sub = [Node(c) for c in e]

    def walk(self):
        yield self
        for c in self.sub:
            yield from c.walk()


def dump():
    for _ in range(6):
        sh("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml")
        xml = adb("exec-out", "cat", "/sdcard/ui.xml")
        if "<hierarchy" in xml:
            nodes = [n for e in ET.fromstring(xml[xml.index("<hierarchy"):]) for n in Node(e).walk()]
            anr = any("isn't responding" in n.text for n in nodes)
            wait = [n for n in nodes if n.text == "Wait"]
            if anr and wait:
                sh("input tap %d %d" % (wait[0].x, wait[0].y))
                time.sleep(2)
                continue
            return nodes
        time.sleep(1)
    return []


def rid(n):
    return n.rid.split(":id/")[-1]


def find(nodes, key):
    for n in nodes:
        if rid(n) == key or n.text == key:
            if n.y2 > n.y1:
                return n
    return None


def wait(key, seconds=60):
    end = time.time() + seconds
    while time.time() < end:
        n = find(dump(), key)
        if n:
            return n
        time.sleep(1)
    return None


def shot(name):
    time.sleep(1.5)
    with open("%s/%s.png" % (out, name), "wb") as f:
        f.write(adb("exec-out", "screencap", "-p", binary=True))


def tap(n, pause=1.5):
    sh("input tap %d %d" % (n.x, n.y))
    time.sleep(pause)


def long_press(n):
    sh("input swipe %d %d %d %d 1200" % (n.x, n.y, n.x, n.y))
    time.sleep(2)


W, H = 1080, 2340


def screen_size():
    global W, H
    m = re.findall(r"(\d+)x(\d+)", sh("wm size"))
    W, H = int(m[-1][0]), int(m[-1][1])


def scroll(down=True):
    a, b = (int(H * .72), int(H * .42)) if down else (int(H * .42), int(H * .80))
    sh("input swipe %d %d %d %d %d" % (W // 2, a, W // 2, b, 600 if down else 150))
    time.sleep(1.2)


def top():
    for _ in range(5):  # flings: a dump per step would take minutes
        sh("input swipe %d %d %d %d 60" % (W // 2, int(H * .42), W // 2, int(H * .82)))
        time.sleep(.4)
    time.sleep(1)


FOLDER = re.compile(r"^channel_list\.tree_folder\.(.+)\.collapsed\.(true|false)$")
CHANNEL = re.compile(r"^channel_list\.category\.[a-z_]+\.channel_item\.([a-z0-9-]+)$")


def folders_on(nodes):
    res = {}
    for n in nodes:
        m = FOLDER.match(rid(n))
        if m and n.y2 - n.y1 > 30:
            texts = [c for c in n.walk() if c.text]
            label = [c for c in texts if c.text.upper() == FOLDERS.get(m.group(1), {}).get("label", "?").upper()]
            unread = [c for c in texts if rid(c).endswith(".unread_count")]
            digits = re.findall(r"\d+", unread[0].text) if unread else []
            res[m.group(1)] = {"node": n, "collapsed": m.group(2) == "true", "x": label[0].x1 if label else None,
                               "unread": int(digits[-1]) if digits else 0, "texts": " ".join(c.text for c in texts) or n.desc,
                               "sev": [rid(c).split(".")[-1] for c in n.walk() if ".sev." in rid(c)]}
    return res


def seek(pred, passes=10):
    """The first node the predicate picks, scrolling the list from the top."""
    top()
    for _ in range(passes):
        hit = pred(dump())
        if hit:
            if hit.y > H * .82:  # clear of the tab bar
                scroll(True)
                hit = pred(dump())
            return hit
        scroll(True)
    return None


def folder_node(node_id):
    return seek(lambda ns: folders_on(ns).get(node_id, {}).get("node"))


def channel_node(slug):
    return seek(lambda ns: next((n for n in ns if (CHANNEL.match(rid(n)) or [None, None])[1] == slug and n.y2 - n.y1 > 30), None))


def sweep(prefix):
    """Screenshot the whole list top to bottom; everything seen on the way."""
    top()
    seen_f, seen_c, texts, last = {}, {}, set(), None
    for i in range(1, 16):
        nodes = dump()
        now = tuple((rid(n), n.y) for n in nodes if FOLDER.match(rid(n)) or CHANNEL.match(rid(n)))
        if now == last:
            break
        last = now
        shot("%s-%02d" % (prefix, i))
        for k, v in folders_on(nodes).items():
            if v["x"] is not None or k not in seen_f:
                seen_f[k] = v
        for n in nodes:
            m = CHANNEL.match(rid(n))
            if m:
                seen_c[m.group(1)] = n
        texts.update(n.text for n in nodes if n.text)
        scroll(True)
    return seen_f, seen_c, texts


def type_into(key, text):
    for _ in range(6):
        n = find(dump(), key)
        if n and n.y < H * .85:
            break
        sh("input swipe 540 1500 540 900 300")
        time.sleep(1)
    if not n:
        note(False, "login field %s not found" % key)
        return
    tap(n, 1)
    sh("input keyevent KEYCODE_MOVE_END; input keyevent " + " ".join(["67"] * 40))
    sh("input text '%s'" % text)
    time.sleep(.5)
    if "mInputShown=true" in sh("dumpsys input_method"):
        sh("input keyevent KEYCODE_BACK")
    time.sleep(1)


def login():
    n = wait("server_form.server_url.dropdown", 180)
    if not n:
        shot("00-no-login")
        sys.exit("the login screen never appeared")
    tap(n)
    tap(wait("server_form.server_url.option.custom", 20))
    type_into("server_form.server_url.input", server)
    type_into("server_form.login_id.input", "owner")
    type_into("server_form.password.input", password)
    for _ in range(6):
        b = find(dump(), "server_form.connect.button")
        if b and b.y < H * .9:
            tap(b)
            break
        sh("input swipe 540 1500 540 700 300")
        time.sleep(1)


def channel_list_up(seconds=180):
    end = time.time() + seconds
    while time.time() < end:
        nodes = dump()
        if folders_on(nodes) or any(CHANNEL.match(rid(n)) for n in nodes) or any("category_header" in n.rid for n in nodes):
            return True
        for label in ("Skip", "Got it", "Not now", "Allow", "ALLOW", "OK", "Dismiss"):
            b = find(nodes, label)
            if b:
                tap(b)
                break
        time.sleep(2)
    return False


def set_folder(node_id, collapsed):
    n = folder_node(node_id)
    if not n:
        note(False, "folder %s not found on screen" % node_id)
        return
    if not rid(n).endswith(str(collapsed).lower()):
        tap(n, 2.5)


def menu_open(nodes):
    return any(rid(n).startswith("channel_menu") for n in nodes)


def tap_outside(label):
    sh("input tap %d %d" % (W // 2, int(H * .12)))
    time.sleep(2.5)
    nodes = dump()
    note(not menu_open(nodes) and bool(folders_on(nodes) or any(CHANNEL.match(rid(n)) for n in nodes)),
         "a tap outside closes the %s menu and leaves the channel list" % label)


adb("wait-for-device")
sh("settings put global hide_error_dialogs 1; settings put secure screensaver_enabled 0; svc power stayon true; wm dismiss-keyguard")
time.sleep(30)
screen_size()
r = subprocess.run(["adb", "install", "-r", "-g", apk], capture_output=True, text=True, timeout=600)
if r.returncode:
    sys.exit("adb install failed: " + r.stdout + r.stderr)
with open(out + "/summary.txt", "w", encoding="utf-8") as f:
    f.write(sh("dumpsys package %s | grep -m2 -E 'versionName|versionCode'" % PKG))
    f.write("server categories (flat on the server): %s\n" % " | ".join(expect["server_categories"]))
sh("monkey -p %s -c android.intent.category.LAUNCHER 1" % PKG)
login()
up = channel_list_up()
time.sleep(20)  # categories, preferences and unread counts have synced
shot("01-after-login")
if not up:
    note(False, "the channel list never appeared")
    sys.exit(1)

# 0. the Slack sidebar: header totals, toolbar, filter chips, column heads, footer
nodes = dump()
words = " ".join(n.text for n in nodes if n.text)
for key in ("c3_slack.header_totals", "c3_slack.chip.all", "c3_slack.chip.unread", "c3_slack.chip.errors", "c3_slack.chip.mentions", "c3_slack.chip.muted",
            "c3_slack.chip.feeds", "c3_slack.toolbar.mentions", "c3_slack.toolbar.saved", "c3_slack.toolbar.settings", "c3_slack.footer", "channel_list_subheader.search_field.button"):
    note(any(rid(n) == key for n in nodes), "sidebar has " + key)
note("Jump to" in words and "Folder / channel" in words.replace("FOLDER / CHANNEL", "Folder / channel"), "Jump to field and column heads are drawn")

# 1. the whole tree, expanded
seen_f, seen_c, texts = sweep("02-tree-expanded")
note(set(seen_f) >= set(FOLDERS), "every folder is drawn (missing: %s)" % sorted(set(FOLDERS) - set(seen_f)))
note(set(seen_c) >= set(CHANNELS), "every seeded channel is listed (missing: %s)" % sorted(set(CHANNELS) - set(seen_c)))
flat = sorted(t for t in texts if re.match(r"(?i)C3-[A-Z]+ / [A-Z-]+$", t))
note(not flat, "no flat path-named category header (seen: %s)" % flat)
xs = {}
for k, v in seen_f.items():
    if v["x"] is not None and k in FOLDERS:
        xs.setdefault(FOLDERS[k]["depth"], set()).add(v["x"])
levels = [sorted(xs[d]) for d in sorted(xs)]
note(len(levels) == 3 and all(len(x) == 1 for x in levels) and levels == sorted(levels),
     "three nesting levels, each indented further (label x per depth: %s)" % levels)
note("error" in seen_f.get("c3", {}).get("sev", []), "the folder C3 shows its worst child (error dot: %s)" % seen_f.get("c3", {}).get("sev"))
for k, v in sorted(seen_f.items()):
    if k in FOLDERS:
        note(v["unread"] == FOLDERS[k]["unread"], "folder %s unread count %d (expected %d)" % (k, v["unread"], FOLDERS[k]["unread"]))

# 2. every filing folder collapsed: the whole tree on one screen
parents = {"c3", "c3-infra", "c3-obsv", "c3-services"}
for k in [k for k in FOLDERS if k not in parents]:
    set_folder(k, True)
top()
shot("03-tree-folders-collapsed")
f = folders_on(dump())
note(all(v["collapsed"] for k, v in f.items() if k not in parents), "the filing folders read collapsed (%d rows on screen)" % len(f))

# 3. a parent collapsed, then expanded
set_folder("c3-obsv", True)
top()
shot("04-C3-OBSV-collapsed")
f = folders_on(dump())
note(f.get("c3-obsv", {}).get("collapsed") is True and not any(k.startswith("c3-obsv-") for k in f),
     "C3-OBSV collapsed hides its sub-folders (%s)" % f.get("c3-obsv", {}).get("texts"))
set_folder("c3-obsv", False)
set_folder("c3-obsv-engines", False)
folder_node("c3-obsv-engines")
shot("05-C3-OBSV-expanded-ENGINES-open")
note(channel_node("c3-obsv-engines-backups") is not None, "an expanded folder lists its channels again")

# 4. the state survives a restart
set_folder("c3-obsv-engines", True)
set_folder("c3-infra", True)
top()


def states():
    top()
    seen = {}
    for _ in range(4):
        seen.update({k: v["collapsed"] for k, v in folders_on(dump()).items()})
        scroll(True)
    top()
    return seen


before = states()
shot("06-before-restart")
note(before.get("c3-infra") is True and before.get("c3-obsv-engines") is True, "a tap collapses a folder")
sh("am force-stop " + PKG)
time.sleep(3)
sh("monkey -p %s -c android.intent.category.LAUNCHER 1" % PKG)
channel_list_up()
time.sleep(10)
after = states()
shot("07-after-restart")
note(before == after and before.get("c3-infra") is True and before.get("c3-obsv-engines") is True,
     "expand state kept after a restart (%d folders, before == after: %s)" % (len(before), before == after))

# 5. folder long-press menu, closed by a tap outside
n = folder_node("c3-obsv")
if n:
    long_press(n)
    shot("08-folder-menu")
    nodes = dump()
    for item in ("mark_read", "all_mute", "all_unmute", "collapse_all", "sort", "errors_only", "stats", "subtitle"):
        note(find(nodes, "channel_menu." + item) is not None, "folder sheet has " + item)
    tap_outside("folder")
    shot("09-folder-menu-closed")
    set_folder("c3-obsv", False)
    for item, label in (("errors_only", "errors-only"), ("sort", "sort-activity")):
        n = folder_node("c3-obsv")
        long_press(n)
        b = find(dump(), "channel_menu." + item)
        if b:
            tap(b, 4)
            top()
            folder_node("c3-obsv")
            shot("09b-C3-OBSV-" + label)
            n = folder_node("c3-obsv")
            long_press(n)
            b = find(dump(), "channel_menu." + item)
            if b:
                tap(b, 4)

# 6. channel long-press menu
set_folder("c3-stores", False)
n = channel_node("c3-stores-2-build-gha")
if n:
    long_press(n)
    shot("10-channel-menu")
    nodes = dump()
    words = " ".join(x.text for x in nodes if x.text)
    for item in ("stats", "subtitle"):
        note(find(nodes, "channel_menu." + item) is not None, "channel sheet has " + item)
    for item, label in (("mark_read", "Mark as read"), ("mute", "Mute"), ("copy_url", "Copy link"), ("copy_rss", "Copy RSS 1"), ("star", "Star"), ("move_folder", "Move to folder"), ("details", "Details"), ("leave", "Leave channel")):
        note(find(nodes, "channel_menu." + item) is not None and label in words, "channel menu has " + label)
    tap_outside("channel")
    shot("11-channel-menu-closed")
    long_press(channel_node("c3-stores-2-build-gha"))
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    note(not menu_open(dump()), "Back closes the channel menu")
    n = channel_node("c3-stores-2-build-gha")
    long_press(n)
    m = find(dump(), "channel_menu.mute")
    if m:
        tap(m, 4)
        n = channel_node("c3-stores-2-build-gha")
        long_press(n)
        shot("12-channel-menu-after-mute")
        note(find(dump(), "Unmute") is not None, "a muted channel offers Unmute")
        tap_outside("channel (muted)")
else:
    note(False, "channel c3-stores-2-build-gha not found")

# 7. Channel details: opened from the long-press sheet, About table, chart and every tab
set_folder("c3-stores", False)
n = channel_node("c3-stores-1-src-commits")
if n:
    long_press(n)
    b = find(dump(), "channel_menu.details")
    if b:
        tap(b, 5)
    note(wait("channel_info.c3.name", 20) is not None, "Details of the long-press sheet opens Channel details")
    time.sleep(8)  # the channel's figures
    shot("13-channel-details")
    want = ["name", "display", "group", "description", "created", "url", "subscribers", "rss1", "rss2", "routing", "notify", "chart"]
    seen = {}
    nodes = dump()
    for key in ["channel_info.c3.title"] + ["channel_info.tab." + t for t in ("about", "members", "feeds", "pinned", "files", "settings")]:
        note(any(rid(x) == key for x in nodes), "details has " + key)
    for i in range(1, 6):
        for x in dump():
            key = rid(x)
            if key.startswith("channel_info.c3.") and x.y2 - x.y1 > 40:
                seen[key.split(".")[-1]] = " | ".join(c.text for c in x.walk() if c.text) or x.desc
        if set(seen) >= set(want):
            break
        sh("input swipe 540 %d 540 %d 600" % (int(H * .7), int(H * .45)))
        time.sleep(1.5)
        shot("14-channel-details-scrolled-%d" % i)
    for k in want:
        v = seen.get(k, "")
        empty = not v or v.strip().endswith("| -") or v.strip().endswith(", -")
        note(bool(v) and (k == "routing" or not empty), "Channel details %s: %s" % (k, v or "missing"))
    for _ in range(3):
        sh("input swipe 540 %d 540 %d 100" % (int(H * .4), int(H * .8)))
        time.sleep(.6)
    for t in ("members", "feeds", "pinned", "files", "settings"):
        b = find(dump(), "channel_info.tab." + t)
        if not b:  # the tab strip scrolls sideways
            sh("input swipe %d %d %d %d 300" % (int(W * .8), int(H * .3), int(W * .2), int(H * .3)))
            b = find(dump(), "channel_info.tab." + t)
        if b:
            tap(b, 2)
            shot("15-details-tab-" + t)
    note(any("Leave channel" in x.text for x in dump()), "the Settings tab keeps Leave channel")
else:
    note(False, "channel c3-stores-1-src-commits not found")

with open(out + "/logcat.txt", "wb") as f:
    f.write(adb("logcat", "-d", "-t", "4000", "*:W", binary=True))
print("%d failed assertion(s)" % len(fails))
sys.exit(1 if fails else 0)
