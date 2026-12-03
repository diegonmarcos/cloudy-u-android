#!/bin/sh
# The keyboard settings nav walk (ci/nav-walk-check.py) checks a page whose real state changes on a date the sources declare
# against today's real state: data_gathering past libs:keyboard's END_DATE_EPOCH_MILLIS must show the 'phase ended' dialog
# (gesture_data_ended, English or Spanish), before it must not. The clock is set per case with NAV_WALK_NOW_MS.
#
#   T  the real end date and message are read from the sources; the dialog past the end passes (en and es); a full page before
#      the end passes; an ordinary page is not affected by the date
#   MUT each wrong state turns the check red: past the end without the message; the message before the end; past the end with
#      the message alone (fewer than its two texts); a page id the walk does not know about keeps the usual MIN
set -u
DIR="$(cd "$(dirname "$0")/.." && pwd)"
exec python3 - "$DIR" <<'PY'
import os, re, subprocess, sys, tempfile
DIR = sys.argv[1]
CHK = os.path.join(DIR, "ci/nav-walk-check.py")
src = open(os.path.join(DIR, "../ab_cloud-libs-shared/libs/keyboard/src/main/java/helium314/keyboard/settings/screens/gesturedata/GestureDataScreen.kt"), encoding="utf-8").read()
END = int(re.search(r"const val END_DATE_EPOCH_MILLIS\s*=\s*(\d+)", src).group(1))
tmp = tempfile.mkdtemp()
fails = 0

def dump(texts):
    p = os.path.join(tmp, "d%d.xml" % abs(hash(tuple(texts))))
    with open(p, "w") as f:
        f.write("<hierarchy>" + "".join('<node package="x" text="%s" content-desc=""/>' % t.replace('"', "&quot;") for t in texts) + "</hierarchy>")
    return p

def run(page, texts, now):
    sigs = os.path.join(tmp, "sigs-%s-%d" % (page.replace("/", "_"), now))
    env = dict(os.environ, NAV_WALK_NOW_MS=str(now))
    r = subprocess.run([sys.executable, CHK, dump(texts), page, "r-" + page.replace("/", "_"), sigs, "Title|Home"], env=env, capture_output=True, text=True)
    return r.returncode, (r.stdout + r.stderr).strip()

def case(label, want_ok, page, texts, now):
    global fails
    rc, out = run(page, texts, now)
    good = (rc == 0) == want_ok
    print(("ok     " if good else "FAIL   ") + ("" if want_ok else "MUT ") + label + ("" if good else "  -> " + out))
    fails += 0 if good else 1

after, before = END + 86400000, END - 30 * 86400000
EN = "Gesture data gathering phase ended at Dec 1, 2026. You can share your existing data, but not add anything new."
ES = "La fase de recopilación de datos de gestos finalizó el 1 dic 2026. Puedes compartir los datos que ya tienes, pero no añadir nuevos."
FULL = ["Gesture data", "Start gathering", "Words gathered: 0", "Review", "Share"]
case("past the end: the ended dialog with OK passes (en)", True, "data_gathering", [EN, "OK"], after)
case("the walk's own page name <tab>/<id>: the ended dialog passes", True, "keyboard/data_gathering", [EN, "OK"], after)
case("the walk's own page name <tab>/<id>: the ended message before the end", False, "keyboard/data_gathering", [EN, "OK", "Share"], before)
case("past the end: the ended dialog with OK and Share passes (es)", True, "data_gathering", [ES, "Aceptar", "Compartir"], after)
case("before the end: the full page passes", True, "data_gathering", FULL, before)
case("an ordinary page is not affected by the date", True, "themes", ["Theme A", "Theme B", "Colors"], after)
case("past the end without the ended message", False, "data_gathering", FULL[:2], after)
case("the ended message before the end", False, "data_gathering", [EN, "OK", "Share"], before)
case("past the end: the message alone", False, "data_gathering", [EN], after)
case("an ordinary page keeps MIN 3", False, "themes", ["Theme A", "OK"], after)
print(f"test-nav-walk-timed-pages: {fails} failure(s)")
sys.exit(1 if fails else 0)
PY
