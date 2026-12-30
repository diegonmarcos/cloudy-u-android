#!/usr/bin/env python3
"""Headless walk of the fleet frame on a 360x780 phone (#2484): every bottom tab, Home, every Settings parent and page,
the placements and the light theme, each photographed.

  walk.py [web_dir]     screenshots go to $WALK_OUT (default: a temp dir); exits 1 on any failure

Drives the installed Chrome over its debugging pipe (standard library only, no server: the pages are file://)."""
import base64, json, os, shutil, subprocess, sys, tempfile, time

APP = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
WEB = os.path.abspath(sys.argv[1]) if len(sys.argv) > 1 else os.path.join(APP, "web")
OUT = os.environ.get("WALK_OUT") or tempfile.mkdtemp(prefix="cmc-walk-")


class Chrome:
    def __init__(self):
        exe = os.environ.get("CHROME") or next((p for p in map(shutil.which, ("google-chrome", "chromium", "chromium-browser")) if p), None)
        if not exe:
            sys.exit("walk: no Chrome or Chromium on PATH - the walk cannot run, so it fails")
        r_in, self.w = os.pipe()
        self.r, w_out = os.pipe()
        self.profile = tempfile.mkdtemp(prefix="cmc-chrome-")

        def fds():   # Chrome reads commands on fd 3 and writes on fd 4
            a, b = os.dup(r_in), os.dup(w_out)
            os.dup2(a, 3)
            os.dup2(b, 4)
        self.p = subprocess.Popen([exe, "--headless=new", "--no-sandbox", "--disable-gpu", "--hide-scrollbars", "--remote-debugging-pipe",
                                   "--allow-file-access-from-files", "--user-data-dir=" + self.profile],
                                  preexec_fn=fds, pass_fds=(3, 4), stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        os.close(r_in)
        os.close(w_out)
        self.buf, self.n, self.session, self.errors = b"", 0, None, []

    def read(self):
        while b"\0" not in self.buf:
            chunk = os.read(self.r, 65536)
            if not chunk:
                sys.exit("walk: Chrome closed the pipe")
            self.buf += chunk
        msg, self.buf = self.buf.split(b"\0", 1)
        return json.loads(msg)

    def call(self, method, **params):
        self.n += 1
        req = {"id": self.n, "method": method, "params": params}
        if self.session:
            req["sessionId"] = self.session
        os.write(self.w, json.dumps(req).encode() + b"\0")
        while True:
            r = self.read()
            if r.get("method") == "Runtime.exceptionThrown":
                self.errors.append(r["params"]["exceptionDetails"].get("exception", {}).get("description", "exception")[:200])
            if r.get("id") == self.n:
                if "error" in r:
                    sys.exit("walk: %s: %s" % (method, r["error"]))
                return r["result"]

    def open(self):
        target = self.call("Target.createTarget", url="about:blank")["targetId"]
        self.session = self.call("Target.attachToTarget", targetId=target, flatten=True)["sessionId"]
        for m in ("Runtime.enable", "Page.enable"):
            self.call(m)
        self.call("Emulation.setDeviceMetricsOverride", width=360, height=780, deviceScaleFactor=1, mobile=True)

    def js(self, expr):
        return self.call("Runtime.evaluate", expression=expr, returnByValue=True)["result"].get("value")

    def goto(self, url, what):
        self.call("Page.navigate", url="about:blank")
        self.call("Page.navigate", url="file://%s/%s" % (WEB, url))
        for _ in range(100):
            time.sleep(0.05)
            if self.js("document.readyState==='complete' && !!document.querySelector('.row1 > a') && !!document.querySelector('main > *') && !document.querySelector('main > .empty')"):
                time.sleep(0.25)
                return
        fail(what + ": the page did not draw")

    def shot(self, name):
        png = self.call("Page.captureScreenshot", format="png")["data"]
        with open(os.path.join(OUT, name + ".png"), "wb") as f:
            f.write(base64.b64decode(png))

    def close(self):
        self.p.terminate()
        self.p.wait()
        shutil.rmtree(self.profile, ignore_errors=True)


FAILS, CHECKS = [], [0]


def fail(msg):
    FAILS.append(msg)
    print("  FAIL " + msg)


def ok(cond, msg):
    CHECKS[0] += 1
    if not cond:
        fail(msg)


def frame(c, where):
    ok(c.js("[...document.querySelectorAll('.row1 > a')].map(a=>a.getAttribute('aria-label')).join()") == "Home,AI,Settings", where + ": first row Url | Home AI Settings")
    ok(c.js("!!document.querySelector('[data-url]').textContent"), where + ": the Url breadcrumb")
    ok(c.js("[...document.querySelectorAll('.tabs a')].length") == 7, where + ": seven bottom tabs")
    ok(c.js("[...document.querySelectorAll('.row1 > a')].every(a=>{var r=a.getBoundingClientRect();return r.height>=44&&r.width>=44&&r.right<=360})"), where + ": the row icons fit and are 44px")
    ok(c.js("[...document.querySelectorAll('.tabs a b')].every(b=>b.scrollWidth<=b.parentNode.clientWidth+1)"), where + ": a bottom label overflows its cell")
    ok(c.js("document.documentElement.scrollWidth<=360"), where + ": the page scrolls sideways")


def main():
    os.makedirs(OUT, exist_ok=True)
    c = Chrome()
    try:
        c.open()
        c.goto("index.html", "home")
        frame(c, "home")
        c.shot("home")
        tiles = c.js("[...document.querySelectorAll('[data-tile]')].map(a=>a.getAttribute('href'))")
        ok(len(tiles) >= 30, "Home grid: a tile per page and subpage (%d)" % len(tiles))
        for tab in c.js("CMC_NAV.bottom_nav"):
            c.goto(tab + "/index.html", tab)
            frame(c, tab)
            c.shot("tab-" + tab)
        for sub in ["profile", "apps/music", "apps/movies", "defaults/general", "defaults/privacy", "defaults/update", "defaults/agents", "defaults/about", "source", "ui"]:
            c.goto("settings/index.html#" + sub, sub)
            frame(c, sub)
            c.shot("settings-" + sub.replace("/", "-"))
        for href in tiles:
            c.goto(href, "tile " + href)
        c.goto("configs/index.html#movies", "old Configs address")
        ok(c.js("location.pathname.endsWith('/settings/index.html') && !!document.querySelector('.cfg[data-cfg=movies]')"), "the old Configs address lands in Settings")
        c.goto("settings/index.html#ui", "ui")
        for key, value in (("theme", "light"), ("nav_placement", "left"), ("view_mode", "desktop"), ("nav_placement", "top")):
            c.js("document.querySelector('[data-ui=%s][data-value=%s]').click()" % (key, value))
            time.sleep(0.4)
            c.shot("ui-%s-%s" % (key, value))
        ok(c.js("document.documentElement.getAttribute('data-theme')") == "light" and c.js("document.body.getAttribute('data-placement')") == "top", "UI choices apply live")
        c.goto("music/index.html", "music with the chosen look")
        ok(c.js("document.body.getAttribute('data-placement')==='top' && document.querySelector('.tabs').getBoundingClientRect().top < 100"), "the choice persists across pages, bar on top")
        c.shot("music-light-top")
        ok(not c.errors, "page errors: %s" % c.errors[:5])
    finally:
        c.close()
    print("walk: %d checks, %d failures, screenshots in %s" % (CHECKS[0], len(FAILS), OUT))
    sys.exit(1 if FAILS else 0)


main()
