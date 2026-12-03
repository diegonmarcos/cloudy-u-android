#!/usr/bin/env python3
"""#1698 content check of one page of the keyboard settings nav walk (keyboard-screenshots.sh).

usage: nav-walk-check.py <uiautomator dump.xml> <page id> <route> <signatures file> <chrome labels, '|' separated>

A page passes when, besides the chrome (top bar title, bottom tab labels, dropdown labels), it shows at least MIN
texts of its own, no placeholder wording, and its content differs from every page walked before it that has a
different route (two declared pages opening one shared screen is the defect this walk exists to catch).
Prints one line; exit 1 on a failure. The signature is appended to the signatures file.

A page whose real state changes on a date the sources declare (TIMED below) is checked against today's real state, never a
frozen clock: data_gathering is libs:keyboard's gesture-data screen (upstream HeliBoard's data-gathering campaign); once
END_DATE_EPOCH_MILLIS (read from GestureDataScreen.kt) has passed, the screen is the 'phase ended' dialog (gesture_data_ended,
English or Spanish, read from strings.xml) with its OK and, when data exists, its Share: that message must be on screen and
the dialog's own texts are its content. Before that date the message must NOT be on screen and the usual MIN applies.
NAV_WALK_NOW_MS overrides the clock for test/test-nav-walk-timed-pages.sh only.
"""
import hashlib, os, re, sys, time
import xml.etree.ElementTree as ET

MIN = 3
PLACEHOLDER = re.compile(r"\b(coming soon|placeholder|not implemented|todo|lorem ipsum|stub)\b", re.I)

dump, page, route, sigs, chrome = sys.argv[1:6]
chrome_set = {c.strip().lower() for c in chrome.split("|") if c.strip()}
try:
    root = ET.parse(dump).getroot()
except Exception as e:  # an unreadable dump is a failure, said plainly
    print(f"FAIL {page}: no readable screen dump ({e})"); sys.exit(1)
texts = []
for n in root.iter("node"):
    if n.get("package", "").startswith("com.android.systemui"):
        continue
    for k in ("text", "content-desc"):
        v = (n.get(k) or "").strip()
        if v and v.lower() not in chrome_set and v not in texts:
            texts.append(v)
sig = hashlib.sha1("\n".join(sorted(texts)).encode()).hexdigest()[:12]
seen = {}
try:
    for line in open(sigs):
        s, r, p = line.rstrip("\n").split(" ", 2)
        seen.setdefault(s, []).append((r, p))
except FileNotFoundError:
    pass
with open(sigs, "a") as f:
    f.write(f"{sig} {route} {page}\n")
REPO = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
KB = os.path.join(REPO, "ab_cloud-libs-shared/libs/keyboard/src/main")
TIMED = {
    "data_gathering": {
        "source": os.path.join(KB, "java/helium314/keyboard/settings/screens/gesturedata/GestureDataScreen.kt"),
        "constant": "END_DATE_EPOCH_MILLIS",
        "strings": [os.path.join(KB, "res/values/strings.xml"), os.path.join(KB, "res/values-es/strings.xml")],
        "ended": "gesture_data_ended",
        "ended_min": 2,   # the message and OK (Share joins them when data exists)
    },
}


def timed_state(spec):
    """(ended?, end ms, [regex of the ended message per language]); raises when the sources no longer declare it."""
    src = open(spec["source"], encoding="utf-8").read()
    m = re.search(r"\bconst val " + spec["constant"] + r"\s*=\s*(\d+)L?", src)
    if not m:
        raise ValueError(f"{spec['constant']} is no longer declared in {spec['source']}")
    end = int(m.group(1))
    pats = []
    for f in spec["strings"]:
        x = re.search(r'<string name="' + spec["ended"] + r'">(.*?)</string>', open(f, encoding="utf-8").read(), re.S)
        if x:
            parts = re.split(r"%(?:\d+\$)?s", x.group(1).replace("\\'", "'"))
            pats.append(re.compile(".+".join(re.escape(p) for p in parts), re.S))
    if not pats:
        raise ValueError(f"no {spec['ended']} string in {spec['strings']}")
    now = int(os.environ.get("NAV_WALK_NOW_MS") or time.time() * 1000)
    return now > end, end, pats


problems = []
need = MIN
key = page.rsplit("/", 1)[-1]   # the walk names a page <tab>/<id> (keyboard/data_gathering)
if key in TIMED:
    try:
        ended, end, pats = timed_state(TIMED[key])
    except (OSError, ValueError) as e:
        print(f"FAIL {page} [{route}]: its timed state cannot be read ({e})"); sys.exit(1)
    shown = any(p.search(t) for t in texts for p in pats)
    when = time.strftime("%Y-%m-%d %H:%M UTC", time.gmtime(end / 1000))
    if ended and not shown:
        problems.append(f"the phase ended at {when} and the page does not say so ({TIMED[key]['ended']} is not on screen)")
    elif not ended and shown:
        problems.append(f"the page says the phase ended, which is due only at {when}")
    if ended:
        need = TIMED[key]["ended_min"]
if len(texts) < need:
    problems.append(f"only {len(texts)} texts of its own ({texts})")
ph = [t for t in texts if PLACEHOLDER.search(t)]
if ph:
    problems.append(f"placeholder wording {ph[:3]}")
clash = [p for r, p in seen.get(sig, []) if r != route]
if clash:
    problems.append(f"same content as {clash} (a different route)")
head = "; ".join(t.replace("\n", " ")[:40] for t in texts[:6])
if problems:
    print(f"FAIL {page} [{route}]: " + "; ".join(problems)); sys.exit(1)
print(f"ok   {page} [{route}] {len(texts)} texts sig={sig}: {head}")
