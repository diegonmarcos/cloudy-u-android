#!/usr/bin/env python3
"""Headless walk of the six tabs, every subpage and Settings on a 360x780 phone (ticket #2500).

  walk.py [web_dir]     screenshots go to $WALK_OUT (default: a temp dir); exits 1 on any failure

Drives the installed Chrome over its debugging pipe (standard library only, no server: the pages are file://)."""
import base64, json, os, shutil, subprocess, sys, tempfile, time

APP = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
WEB = os.path.abspath(sys.argv[1]) if len(sys.argv) > 1 else os.path.join(APP, "web")
OUT = os.environ.get("WALK_OUT") or tempfile.mkdtemp(prefix="zirkus-walk-")
BOTTOM = ["scripts", "music-prod", "video-prod", "music", "videos", "games"]
EMBEDS = ["scripts", "music", "videos", "games"]
STRIP = ["web-games", "game-prod"]   # under the Games tab


class Chrome:
    def __init__(self):
        exe = os.environ.get("CHROME") or next((p for p in map(shutil.which, ("google-chrome", "chromium", "chromium-browser")) if p), None)
        if not exe:
            sys.exit("walk: no Chrome or Chromium on PATH - the walk cannot run, so it fails")
        r_in, self.w = os.pipe()
        self.r, w_out = os.pipe()
        self.profile = tempfile.mkdtemp(prefix="zirkus-chrome-")

        def fds():   # Chrome reads commands on fd 3 and writes on fd 4
            a, b = os.dup(r_in), os.dup(w_out)
            os.dup2(a, 3)
            os.dup2(b, 4)
        self.p = subprocess.Popen([exe, "--headless=new", "--no-sandbox", "--disable-gpu", "--hide-scrollbars", "--remote-debugging-pipe",
                                   "--allow-file-access-from-files", "--host-resolver-rules=MAP * ~NOTFOUND", "--user-data-dir=" + self.profile],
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

    def call(self, method, soft=False, **params):
        self.n += 1
        msg = {"id": self.n, "method": method, "params": params}
        if self.session:
            msg["sessionId"] = self.session
        os.write(self.w, json.dumps(msg).encode() + b"\0")
        while True:
            r = self.read()
            if r.get("method") == "Runtime.exceptionThrown":
                self.errors.append(r["params"]["exceptionDetails"].get("text", "exception"))
            if r.get("method") == "Runtime.consoleAPICalled" and r["params"]["type"] == "error":
                self.errors.append("console.error")
            if r.get("method") == "Log.entryAdded" and r["params"]["entry"]["level"] == "error":
                self.errors.append(r["params"]["entry"]["text"])
            if r.get("id") == self.n:
                if "error" in r:
                    if soft:   # a navigation replaced the page under the call: the caller asks again
                        return None
                    sys.exit("walk: %s: %s" % (method, r["error"]))
                return r["result"]

    def open(self):
        target = self.call("Target.createTarget", url="about:blank")["targetId"]
        self.session = self.call("Target.attachToTarget", targetId=target, flatten=True)["sessionId"]
        for m in ("Runtime.enable", "Log.enable", "Page.enable"):
            self.call(m)
        self.call("Emulation.setDeviceMetricsOverride", width=360, height=780, deviceScaleFactor=2, mobile=True)

    def js(self, expr):
        r = self.call("Runtime.evaluate", soft=True, expression=expr, returnByValue=True)
        if r is None:
            return None
        if "exceptionDetails" in r:
            self.errors.append(r["exceptionDetails"].get("text", "exception"))
        return r["result"].get("value")

    def wait(self, expr, what):
        for _ in range(100):
            if self.js(expr):
                return True
            time.sleep(0.05)
        fail(what + " (never became true)")
        return False

    def goto(self, name):
        self.js("window.__old=1")
        self.call("Page.navigate", url="file://%s/%s" % (WEB, name))
        self.ready(name.split("?")[0].split("#")[0])

    def ready(self, file):
        return self.wait("!window.__old && location.pathname.endsWith(%s) && document.readyState==='complete' && !!document.querySelector('#main > *')"
                         % json.dumps("/" + file), "page " + file)

    def click(self, selector):
        if not self.js("(function(){var e=document.querySelector(%s); if(!e) return false; window.__old=1; setTimeout(function(){e.click()},0); return true})()" % json.dumps(selector)):
            fail("nothing to click at " + selector)
            return False
        return True

    def stay(self, selector):
        """A click that does not navigate (the dropdown, a Settings parent)."""
        ok(self.js("(function(){var e=document.querySelector(%s); if(!e) return false; e.click(); return true})()" % json.dumps(selector)), "nothing to click at " + selector)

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


def frame(c, where, selected):
    ok(c.js("[...document.querySelectorAll('#island a')].map(a=>a.dataset.id).join()") == ",".join(BOTTOM), where + ": bottom bar order")
    ok(c.js("(document.querySelector('#island a[aria-selected=true]')||{dataset:{}}).dataset.id || ''") == selected, where + ": selected tab " + selected)
    ok(c.js("[...document.querySelectorAll('.row1 > a')].map(a=>a.getAttribute('aria-label')).join()") == "Home,AI,Settings", where + ": first row Url | Home AI Settings")
    ok(c.js("!!document.querySelector('#url bdi').textContent"), where + ": the Url breadcrumb")
    ok(c.js("[...document.querySelectorAll('#island b')].every(b=>b.offsetWidth<=b.parentNode.clientWidth)"), where + ": a bottom bar label overflows its capsule")
    ok(c.js("[...document.querySelectorAll('#island a, .row1 > a')].every(a=>{var r=a.getBoundingClientRect();return r.height>=44&&r.width>=44})"), where + ": a touch target under 44px")
    ok(c.js("document.documentElement.scrollWidth<=360"), where + ": the page scrolls sideways")


def embedded(c, tab):
    url = c.js("ZIRKUS.nav.sections.find(s=>s.id===%s).url" % json.dumps(tab))
    ok(c.js("(document.querySelector('iframe[data-embed]')||{}).src") == url, tab + ": embeds " + str(url))
    ok(c.js("(function(){var f=document.querySelector('.embed iframe').getBoundingClientRect(), i=document.getElementById('island').getBoundingClientRect(), r=document.querySelector('.row1').getBoundingClientRect();"
            "return f.width===360 && f.height>500 && f.top>=r.bottom && f.bottom<=i.top})()"), tab + ": the site fills the page between the first row and the bar")


def main():
    os.makedirs(OUT, exist_ok=True)
    c = Chrome()
    try:
        c.open()
        c.goto("index.html")
        projects = c.js("ZIRKUS.projects.map(p=>({id:p.id,tab:p.tab,play:p.play_url||''}))")
        for tab in BOTTOM + ["home"] + STRIP:
            name = "index.html" if tab == "home" else tab + ".html"
            if tab == "home":
                c.click(".row1 a[aria-label=Home]")
            elif tab in STRIP:
                c.goto("games.html")
                c.click('.tabs a[data-section="%s"]' % tab)
            else:
                c.click('#island a[data-id="%s"]' % tab)
            if not c.ready(name):
                continue
            lit = "games" if tab in STRIP else "" if tab == "home" else tab
            frame(c, tab, lit)
            if tab in EMBEDS:
                embedded(c, tab)
            c.shot("tab-" + tab)
            c.stay("#url")
            ok(c.js("!document.getElementById('menu').hidden"), tab + ": the Url dropdown opens")
            c.stay("#url")
            for p in [p for p in projects if p["tab"] == tab]:
                c.click('[data-row="%s"]' % p["id"])
                if c.ready("project.html"):
                    frame(c, p["id"], lit)
                    ok(c.js("!!document.querySelector('[data-readme]') && !!document.querySelector('[data-repo]')"), p["id"] + ": README and repo")
                    if p["play"]:
                        ok(c.js("(document.querySelector('[data-play]')||{}).href") == p["play"], p["id"] + ": play link")
                    c.shot("project-" + p["id"])
                c.goto(name)
        c.goto("index.html")
        tiles = c.js("[...document.querySelectorAll('.home .line a')].map(a=>a.getAttribute('href'))")
        ok(len(tiles) == len(projects) + 5 + len(EMBEDS), "Home grid: one tile per project, site and Settings page (%d)" % len(tiles))
        for href in tiles:
            c.goto("index.html")
            c.click('.home a[href="%s"]' % href)
            c.ready(href.split("?")[0].split("#")[0])
            ok(c.js("!document.body.textContent.includes('No project named')"), "Home tile %s opens its page" % href)
        c.goto("index.html")
        c.click(".row1 a.settings")
        if c.ready("settings.html"):
            ok(c.js("[...document.querySelectorAll('.tabs a')].map(a=>a.textContent).join()") == "Profile,Apps Configs,Default Configs,Source,UI", "Settings parents")
            ok(c.js("[...document.querySelectorAll('.tabs i')].map(a=>a.textContent).join()") == "||,|", "Settings separators")
            for sub in ("profile", "apps", "defaults", "source", "ui"):
                c.stay('.tabs a[data-sub="%s"]' % sub)
                c.wait("(document.querySelector('.tabs a[aria-selected=true]')||{dataset:{}}).dataset.sub===%s" % json.dumps(sub), "Settings > " + sub)
                frame(c, "settings-" + sub, "")
                c.shot("settings-" + sub)
        c.click(".row1 a.ai")
        if c.ready("ai.html"):
            frame(c, "ai", "")
            c.shot("ai")
        c.click(".row1 a[aria-label=Home]")
        c.ready("index.html")
        ok(not c.errors, "page errors: %s" % c.errors[:5])
    finally:
        c.close()
    print("walk: %d checks, %d failures, screenshots in %s" % (CHECKS[0], len(FAILS), OUT))
    sys.exit(1 if FAILS else 0)


main()
