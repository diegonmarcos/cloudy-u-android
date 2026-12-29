# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-webview-chrome-guard.py ───
#!/usr/bin/env python3
"""webview chrome guard: every embedded web page of the fleet that a reader scrolls inside the nav chrome feeds the ONE
hide-on-scroll controller (#2042).

The fleet's nav bars (first row, second row / two-row groups, bottom nav) hide on a downward scroll and come back on an
upward one through ONE BottomNavCollapse. A WebView is a View: its scroll reaches no Compose nested-scroll connection, so
libs:bottomnav ChromeWebScroll bridges it (its touch and scroll-change listeners + a JS reporter for inner scrollers).
A View keeps ONE OnTouchListener and ONE OnScrollChangeListener, so a host that sets its own after attaching replaces
the bridge and no bar hides on that page (Cloud Me Prof / Pers / Lnktree, 09f753934). Fails when:
  * a file that calls ChromeWebScroll.attach also calls setOnTouchListener / setOnScrollChangeListener (host touch
    handling goes through ChromeWebScroll.hostTouch),
  * a usage of 1_cicd/src/data/webview-guard.json has no `chrome` declaration, or one outside bridge | view-shell | none,
  * a usage is still `pending` (#2045 wired every page; a new page is wired before it lands, never declared pending),
  * a `bridge` usage's file does not call ChromeWebScroll.attach,
  * a `view-shell` usage (a page of a VIEW shell, the SuperApp: its chrome is BottomNavIslandView, driven by collapseOnScrollIn over the
    content host, which measures every scroll in it, a WebView's included) names no `shell` file, its shell no longer calls
    collapseOnScrollIn, or its file calls ChromeWebScroll.attach (there is no Compose collapse to feed; the bridge would take the
    WebView's scroll-change slot from the shell's driver),
  * the bridge itself (ChromeWebScroll.kt) no longer re-installs its listeners in attach or lost hostTouch.
"""
import json, os, re, sys

CODE = (".kt", ".java")
CHROME = ("bridge", "view-shell", "none")
BRIDGE_FILE = "ab_cloud-libs-shared/libs/bottomnav/src/androidMain/kotlin/com/diegonmarcos/superapp/bottomnav/ChromeWebScroll.kt"
ATTACH = re.compile(r"\bChromeWebScroll\.attach\(")
OVERRIDE = re.compile(r"\bset(OnTouchListener|OnScrollChangeListener)\s*[({]")


def strip_comments(src):
    # string literals first: a "*/*" MIME filter or an "https://" URL must not open a comment that swallows real code
    src = re.sub(r'"(?:\\.|[^"\\\n])*"', '""', src)
    src = re.sub(r"/\*.*?\*/", lambda m: "\n" * m.group(0).count("\n"), src, flags=re.S)
    return re.sub(r"(^|[^:])//.*", r"\1", src)


def read(root, rel):
    return strip_comments(open(os.path.join(root, rel), errors="replace").read())


def main():
    root = sys.argv[1] if len(sys.argv) > 1 else "."
    pol_path = sys.argv[sys.argv.index("--policy") + 1] if "--policy" in sys.argv else \
        os.path.join(root, "1_cicd/src/data/webview-guard.json")
    pol = json.load(open(pol_path))
    excl = pol.get("exclude", [])
    errs, attachers = [], set()
    for top in sorted(os.listdir(root)):
        if not re.match(r"a[a-d]_", top):
            continue
        for d, dirs, files in os.walk(os.path.join(root, top)):
            rel_d = os.path.relpath(d, root)
            dirs[:] = [x for x in dirs if not x.startswith(".") and x not in ("build", "test", "androidTest")
                       and not any(os.path.join(rel_d, x).startswith(e) for e in excl)]
            for f in files:
                if not f.endswith(CODE):
                    continue
                rel = os.path.join(rel_d, f)
                if rel == BRIDGE_FILE:
                    continue
                src = read(root, rel)
                if not ATTACH.search(src):
                    continue
                attachers.add(rel)
                for m in OVERRIDE.finditer(src):
                    ln = src[:m.start()].count("\n") + 1
                    errs.append(f"{rel}:{ln}: set{m.group(1)} on a file that bridges its WebView to the nav chrome replaces the bridge "
                                f"(the bars never hide); use ChromeWebScroll.hostTouch(webView, listener)")
    for u in pol["usages"]:
        name = f"usage {u.get('app')}/{u.get('usage', '')[:40]}"
        c = u.get("chrome")
        if c == "pending":
            errs.append(f"{name}: chrome=pending is no longer allowed (#2045 every fleet web page feeds the hide-on-scroll chrome): wire it "
                        f"(ChromeWebScroll.attach, chrome=bridge) or declare what it is (view-shell | none)")
            continue
        if c not in CHROME:
            errs.append(f"{name}: chrome is {c!r}, must be one of {'|'.join(CHROME)} (does this page feed the hide-on-scroll bars?)")
            continue
        if not os.path.isfile(os.path.join(root, u["file"])):
            continue   # the webview guard reports a missing file
        if c == "bridge" and u["file"] not in attachers:
            errs.append(f"{name}: declared chrome=bridge but {u['file']} never calls ChromeWebScroll.attach")
        if c == "view-shell":
            if u["file"] in attachers:
                errs.append(f"{name}: {u['file']} calls ChromeWebScroll.attach on a View-shell page (no Compose collapse to feed; it takes the shell driver's slot)")
            sh = u.get("shell")
            if not sh or not os.path.isfile(os.path.join(root, sh)):
                errs.append(f"{name}: chrome=view-shell names no existing `shell` file (the View shell that drives its bar)")
            elif "collapseOnScrollIn(" not in strip_comments(open(os.path.join(root, sh), errors="replace").read()):
                errs.append(f"{name}: its shell {sh} no longer calls collapseOnScrollIn (nothing collapses the bar on the page's scroll)")
    bridge = os.path.join(root, BRIDGE_FILE)
    if not os.path.isfile(bridge):
        errs.append(f"{BRIDGE_FILE}: the WebView scroll bridge is missing")
    else:
        b = strip_comments(open(bridge, errors="replace").read())
        body = re.search(r"fun attach\(webView: WebView, collapse: BottomNavCollapse\?\)\s*\{(.*?)\n    \}", b, re.S)
        if not body or "setOnTouchListener(" not in body.group(1) or "setOnScrollChangeListener(" not in body.group(1):
            errs.append(f"{BRIDGE_FILE}: attach must re-install the bridge's touch and scroll-change listeners on every call")
        if not re.search(r"fun hostTouch\(webView: WebView, listener: View\.OnTouchListener\?\)", b):
            errs.append(f"{BRIDGE_FILE}: hostTouch (the host's touch handling chained after the bridge) is missing")
        elif not re.search(r"return host\?\.onTouch\(v, e\)", b):
            errs.append(f"{BRIDGE_FILE}: the bridge no longer runs the host's touch listener after its own")
    for e in errs:
        print("FAIL", e)
    n = {c: sum(1 for u in pol["usages"] if u.get("chrome") == c) for c in CHROME}
    print(f"webview chrome guard: {len(attachers)} bridged file(s), usages bridge={n['bridge']} view-shell={n['view-shell']} none={n['none']}, {len(errs)} defect(s)")
    return 1 if errs else 0


if __name__ == "__main__":
    sys.exit(main())
