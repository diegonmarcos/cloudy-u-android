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
    for _ in range(14):
        scroll(False)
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
            res[m.group(1)] = {"node": n, "collapsed": m.group(2) == "true", "x": label[0].x1 if label else None,
                               "unread": int(unread[0].text) if unread else 0, "texts": " ".join(c.text for c in texts) or n.desc}
    return res


def seek(pred, passes=16):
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

# 1. the whole tree, expanded
seen_f, seen_c, texts = sweep("02-tree-expanded")
note(set(seen_f) >= set(FOLDERS), "every folder is drawn (missing: %s)" % sorted(set(FOLDERS) - set(seen_f)))
note(set(seen_c) >= set(CHANNELS), "every seeded channel is listed (missing: %s)" % sorted(set(CHANNELS) - set(seen_c)))
flat = sorted(t for t in texts if " / " in t)
note(not flat, "no flat path-named category header (seen: %s)" % flat)
xs = {}
for k, v in seen_f.items():
    if v["x"] is not None and k in FOLDERS:
        xs.setdefault(FOLDERS[k]["depth"], set()).add(v["x"])
levels = [sorted(xs[d]) for d in sorted(xs)]
note(len(levels) == 3 and all(len(x) == 1 for x in levels) and levels == sorted(levels),
     "three nesting levels, each indented further (label x per depth: %s)" % levels)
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
    for item in ("mark_read", "all_mute", "all_unmute"):
        note(find(nodes, "channel_menu." + item) is not None, "folder menu has " + item)
    tap_outside("folder")
    shot("09-folder-menu-closed")

# 6. channel long-press menu
set_folder("c3-stores", False)
n = channel_node("c3-stores-2-build-gha")
if n:
    long_press(n)
    shot("10-channel-menu")
    nodes = dump()
    words = " ".join(x.text for x in nodes if x.text)
    for item, label in (("mark_read", "Mark all read"), ("mute", "Mute"), ("copy_url", "Copy URL"), ("copy_rss", "Copy RSS 1")):
        note(find(nodes, "channel_menu." + item) is not None and label in words, "channel menu has " + label)
    tap_outside("channel")
    shot("11-channel-menu-closed")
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

# 7. Channel Info and its eight fields
n = channel_node("c3-stores-1-src-commits")
if n:
    tap(n, 5)
    t = wait("navigation.header.title", 30)
    for label in ("Got it", "Dismiss", "Close"):
        b = find(dump(), label)
        if b:
            tap(b)
    if t:
        tap(wait("navigation.header.title", 10) or t, 4)
    shot("13-channel-info")
    want = ["name", "group", "created", "description", "url", "subscribers", "rss1", "rss2"]
    seen = {}
    for i in range(1, 5):
        for x in dump():
            key = rid(x)
            if key.startswith("channel_info.c3.") and x.y2 - x.y1 > 60:
                seen[key.split(".")[-1]] = " | ".join(c.text for c in x.walk() if c.text) or x.desc
        if set(seen) >= set(want):
            shot("14-channel-info-fields")
            break
        sh("input swipe 540 %d 540 %d 600" % (int(H * .7), int(H * .45)))
        time.sleep(1.5)
        shot("14-channel-info-fields-%d" % i)
    for k in want:
        v = seen.get(k, "")
        note(bool(v) and not v.strip().endswith("| -") and not v.strip().endswith(", -"), "Channel Info %s: %s" % (k, v or "missing"))
else:
    note(False, "channel c3-stores-1-src-commits not found")

with open(out + "/logcat.txt", "wb") as f:
    f.write(adb("logcat", "-d", "-t", "4000", "*:W", binary=True))
print("%d failed assertion(s)" % len(fails))
sys.exit(1 if fails else 0)
