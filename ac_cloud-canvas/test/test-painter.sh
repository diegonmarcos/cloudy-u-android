#!/usr/bin/env bash
# test-painter (#1808, #2490): Cloud Canvas > Painter, the Interactive Hexagon Grid. No build and no network. The grid rules run in CI as
# PainterGridTest (app/src/test), against values captured from the page the screen replaced; this script holds the source to the rest.
#   P2 offline: the Painter sources name no network address, and no web page is left in the APK's assets
#   P4 the prototype as specified, in the shared Kotlin: fill at 0.94 lifted by 1, 1500 units high, 45 degree camera, outline white at
#      25 %, pan and orbit only in View, one change per stroke, every control (the nine shapes, Active Cells, Clear, Grid Scale 15..100
#      "px", Paint | Rubber | View, 2D | 3D Sphere, Center, Hide frames, six colours), a dock at most 512 dp wide, the shell clears the insets
#   P6 the JVM suites exist: the nav parity test (Painter right after Draw), the store tests and the grid parity tests
# Each rule is then proven red by a planted mutation in a scratch copy.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
APP="$(cd "$HERE/.." && pwd)"
ROOT="$(cd "$APP/.." && pwd)"
PASS=0; FAIL=0
ok()  { PASS=$((PASS+1)); echo "  PASS: $1"; }
bad() { FAIL=$((FAIL+1)); echo "  FAIL: $1"; }
command -v python3 >/dev/null || { echo "ERROR: python3 is required"; exit 1; }

check() {  # $1 = app dir, $2 = the canvas-painter lib dir; prints one line per failed rule
  python3 -I - "$1" "$2" <<'PY'
import os, re, sys
app, lib = sys.argv[1], sys.argv[2]
src = os.path.join(lib, "src/commonMain/kotlin/com/diegonmarcos/cloudcanvas")
rd = lambda p: open(os.path.join(src, p), encoding="utf-8").read() if os.path.isfile(os.path.join(src, p)) else ""
grid, ctl, ui, store = rd("painter/PainterGrid.kt"), rd("ui/PainterController.kt"), rd("ui/PainterScreen.kt"), rd("painter/PainterStore.kt")
for name, t in (("PainterGrid.kt", grid), ("PainterController.kt", ctl), ("PainterScreen.kt", ui)):
    if not t: print("P2 %s is missing from the shared sources" % name); continue
    if re.search(r"https?://", t): print("P2 %s names a network address" % name)
assets = os.path.join(app, "app/src/main/assets")
if os.path.isdir(os.path.join(assets, "painter")): print("P2 a Painter web page is back in the assets")
def has(t, *wants):
    for w in wants:
        if w not in t: print("P4 the screen lacks " + w)
has(grid, "const val FILL = 0.94", "const val FRUSTUM = 1500.0", "const val SCALE_MIN = 15", "const val SCALE_MAX = 100", "const val SCALE_DEFAULT = 40",
    'listOf("#ffffff", "#ef4444", "#22c55e", "#3b82f6", "#eab308", "#a855f7")', "key == last || key in touched",
    '"Hex", "Square", "Triangle", "Octagon", "Rhombille", "Trihexagonal", "Snub square", "Cairo", "Elongated triangular"')
has(ui, "PainterGrid.FILL, 1.0", "tan(PI / 8)", "Color(0xFF404040)", "Active Cells", 'Text("Clear")', 'Text("Grid Scale"', '}px"',
    '"Paint", "Rubber", "View"', '"2D", "3D Sphere"', 'Text("Center")', '"Hide frames"', '"Off", "Only between", "Only outside", "All"',
    "PainterGrid.COLORS.forEach", "PainterStore.SHAPES.forEachIndexed", "widthIn(max = 512.dp)")
has(ctl, 'if (state.mode == "view")', "PainterGrid.startStroke(state)")
has(store, 'val SHAPES = listOf("hex", "square", "triangle", "octagon", "rhombille", "trihexagonal", "snubsquare", "cairo", "elongated")')
if 'var frames: String = "off"' not in grid: print("P4 Hide frames no longer defaults to off")
shell = open(os.path.join(app, "app/src/commonMain/kotlin/com/diegonmarcos/cloudcanvas/ui/CanvasShell.kt")).read()
if "WindowInsets.statusBars" not in shell: print("P4 the shell no longer clears the status bar")
tests = ""
for r, _, fs in os.walk(os.path.join(app, "app/src/test")):
    for f in fs: tests += open(os.path.join(r, f)).read()
for name in ("painterSitsRightAfterDrawAndNothingElseMoved", "paintedCellsPerShapeAndTheChoicesSurviveARestart", "paintEraseAndClearAreSavedAsTheyHappen",
             "writeIsAtomicAndRefusesAMalformedState", "everyTilingMatchesThePageCellByCell", "theCodecWritesWhatThePageWrote",
             "paintEraseClearAndTheStrokeRule", "hideFramesPerModeOnEveryTiling"):
    if "fun " + name not in tests: print("P6 missing unit test " + name)
if not os.path.isfile(os.path.join(app, "app/src/test/resources/painter-golden.json")): print("P6 the captured parity values are missing")
PY
}

LIB="$ROOT/ab_cloud-libs-shared/libs/canvas-painter"
echo "== the real tree =="
OUT="$(check "$APP" "$LIB")"
[ -z "$OUT" ] && ok "P2-P6 hold on ac_cloud-canvas Painter" || { bad "rules broken:"; echo "$OUT"; }

S="$(mktemp -d)"; trap 'rm -rf "$S"' EXIT
mut() {  # $1 = label, $2 = rule prefix expected, $3.. = edit of the scratch copy
  local label="$1" want="$2"; shift 2
  rm -rf "$S/app" "$S/lib"; mkdir -p "$S/app/app/src/main/assets" "$S/app/app/src/commonMain/kotlin/com/diegonmarcos/cloudcanvas/ui"
  cp -r "$APP/app/src/test" "$S/app/app/src/"
  cp "$APP/app/src/commonMain/kotlin/com/diegonmarcos/cloudcanvas/ui/CanvasShell.kt" "$S/app/app/src/commonMain/kotlin/com/diegonmarcos/cloudcanvas/ui/"
  cp -r "$LIB" "$S/lib"
  ( cd "$S" && "$@" )
  if check "$S/app" "$S/lib" | grep -q "^$want"; then ok "mutation '$label' is caught ($want)"; else bad "mutation '$label' went undetected"; fi
}
C=lib/src/commonMain/kotlin/com/diegonmarcos/cloudcanvas
mut "a network address"        P2 sed -i '1i // https://cdn.example/three.js' $C/ui/PainterScreen.kt
mut "the web page is back"     P2 mkdir -p app/app/src/main/assets/painter
mut "fill no longer inset"     P4 sed -i 's/const val FILL = 0.94/const val FILL = 1.0/' $C/painter/PainterGrid.kt
mut "a colour dropped"         P4 sed -i 's/, "#a855f7")/)/' $C/painter/PainterGrid.kt
mut "a cell changes twice"     P4 sed -i 's/ || key in touched//' $C/painter/PainterGrid.kt
mut "frames default changed"   P4 sed -i 's/var frames: String = "off"/var frames: String = "between"/' $C/painter/PainterGrid.kt
mut "Only outside removed"     P4 sed -i 's/"Only outside", //' $C/ui/PainterScreen.kt
mut "View control removed"     P4 sed -i 's/, "View")/)/' $C/ui/PainterScreen.kt
mut "Center removed"           P4 sed -i 's/Text("Center")/Text("Reset")/' $C/ui/PainterScreen.kt
mut "dock widened"             P4 sed -i 's/widthIn(max = 512.dp)/widthIn(max = 900.dp)/' $C/ui/PainterScreen.kt
mut "nav parity test removed"  P6 sed -i 's/fun painterSitsRightAfterDrawAndNothingElseMoved/fun x/' app/app/src/test/java/com/diegonmarcos/cloudcanvas/NavShapeTest.kt
mut "store test removed"       P6 sed -i 's/fun writeIsAtomicAndRefusesAMalformedState/fun x/' app/app/src/test/java/com/diegonmarcos/cloudcanvas/PainterTest.kt
mut "parity values removed"    P6 rm app/app/src/test/resources/painter-golden.json

echo "PASS=$PASS FAIL=$FAIL"
[ "$FAIL" -eq 0 ]
