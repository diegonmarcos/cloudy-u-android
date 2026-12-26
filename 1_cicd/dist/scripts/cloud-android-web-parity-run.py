# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-web-parity-run.py ───
#!/usr/bin/env python3
"""cloud-android-web-parity-run -- #2216 G1 G3 G4, the RUNTIME half of "the wasm is the same app as the APK".

The parity jobs of 1_cicd/src/cicd/_ship-wasm.yml open the app's ONE root composable (build.json::web.entry, the function MainActivity and the
generated web host both call) at every declared leaf page of build.json::ui, on the same fixture, on both targets:
  Android  Robolectric (native graphics) + Roborazzi, through the app's own Gradle root and parity.init.gradle (job parity_android)
  browser  Compose Multiplatform ui-test in headless Chrome, through the generated web root (job parity_wasm)
Both sides dump the semantics with the ONE shared dumper (libs:platform ParitySemantics) and capture the root at 412 x 915 dp, density 2.625.
  G1  every declared leaf page is resolved by the router: the dump of page P carries exactly one page mark (Modifier.fleetPage), equal to P, on
      both targets, and both targets produced every page
  G3  the two semantics dumps of every page are EQUAL, line for line, after the declared differences only
  G4  the two pictures differ in at most 2% of the pixels (a pixel counts as changed when no pixel of the other picture within 0.8 dp of it is
      within 24 of it on every channel: anti-aliasing and the two rasterisers' sub-pixel glyph placement are tolerated, layout and colour drift
      are not), and no 3 dp x 3 dp area stays 75% changed or more under every rigid shift of it up to 1.5 dp (one wrong glyph or element, e.g. a
      missing-glyph box; text whose sub-pixel advances drifted along a line matches again once shifted)
Declared differences (build.json::web), each checked AS such, never silently ignored:
  unavailable    [{page, seam, reason}]  the browser draws KitUnavailable (tag platform_unavailable) with the reason and the APK draws the real page:
                 the page is held to G1, and to "browser shows the pane with that reason, APK does not"; G3/G4 do not apply to it. A pane on a page
                 that is not declared fails, and so does a declaration whose page shows no pane (stale).
  private_labels [{page, text, web, reason}]  (G6) a label the APK shows from fleet-private data the public page cannot carry: in the APK dump
                 `text` is replaced by `web` (what the page shows instead) before the exact compare; the APK dump must contain `text` and the page's
                 must not (else the declaration is stale). page "*" = every page.

usage:
  cloud-android-web-parity-run.py pages   APP
  cloud-android-web-parity-run.py fixture APP OUT_FILE
  cloud-android-web-parity-run.py android APP GEN_DIR
  cloud-android-web-parity-run.py wasm    APP WEB_ROOT RECEIVER_URL
  cloud-android-web-parity-run.py receive OUT_DIR PORT FIXTURE APP_BUNDLE      (serves the fixture and the bundle, stores what the browser posts)
  cloud-android-web-parity-run.py compare APP ANDROID_DIR WASM_DIR REPORT_DIR
#2351 partial mode: the pages above are web.screens_on_web; the browser run also opens the generated navigation at every other declared page, and
compare requires each to be in data/web-partial-baseline.json and to show its "on the APK only" state.
EXIT 0 ok, 1 parity broken, 2 usage
"""
import base64, http.server, importlib.util, json, os, re, sys, threading

HERE = os.path.dirname(os.path.abspath(__file__))
TEMPLATES = "ab_cloud-libs-shared/web/web-root/parity"
PKG_DIR = "com/diegonmarcos/fleet/parity/generated"
# The fixed viewport of the plan (3.2 G4) and of the shared-lib screenshot baseline: 412 x 915 dp at 420 dpi.
WIDTH_DP, HEIGHT_DP, DENSITY = 412, 915, 2.625
WIDTH_PX, HEIGHT_PX = round(WIDTH_DP * DENSITY), round(HEIGHT_DP * DENSITY)
THRESHOLD = 0.02      # changed pixels at most 2% (plan 3.2 G4)
TOLERANCE = 24        # per channel, after the anti-alias neighbourhood
# #2216 G4 calibration (Fable decision 2026-12-23, recorded in 4___ASSETS___/2216/webapps-contract.md section 7): the anti-alias neighbourhood
# is defined in dp, below one dp, so it scales with the density: Robolectric's and the browser's Skia advance glyphs by different sub-pixel
# amounts, which places text 1 to 2 px apart along a line at 2.625. floor(0.8 dp x 2.625) = 2 px. A shift of a whole dp or more stays red.
RADIUS_DP = 0.8
RADIUS = max(1, int(RADIUS_DP * DENSITY))
# ...and a LOCAL rule the share cannot express: one wrong glyph (the missing-glyph box G4 caught first) is far below 2% of a page, but it
# changes nearly every pixel of a small area. Any LOCAL_DP x LOCAL_DP area with at least LOCAL_SHARE of its pixels changed is red.
LOCAL_DP = 3
LOCAL = max(2, round(LOCAL_DP * DENSITY))
LOCAL_SHARE = 0.75
# A dense area is a wrong glyph only if it stays dense under every rigid shift of the area up to SHIFT_DP: sub-pixel advances accumulate along
# a line (the end of a long line lands ~1 dp off, same glyphs), and such text matches again once the patch is shifted; a missing-glyph box or
# another glyph matches under no shift.
SHIFT_DP = 1.5
SHIFT = max(1, round(SHIFT_DP * DENSITY))
SIZE_SLACK = 2        # px: the two hosts may round the window by a pixel or two
PANE_TAG = "platform_unavailable"   # libs:platform UnavailableTags.PANE
FORMAT_SEM = "fleet-parity-semantics/1"


def repo_root():
    d = os.path.abspath(os.getcwd())
    while d != "/":
        if os.path.isdir(os.path.join(d, "1_cicd")) and os.path.isdir(os.path.join(d, "ab_cloud-libs-shared")):
            return d
        d = os.path.dirname(d)
    sys.exit("cloud-android-web-parity-run: run inside cloudy-u-android")


def web_root_module():
    spec = importlib.util.spec_from_file_location("web_root", os.path.join(HERE, "cloud-android-web-root.py"))
    m = importlib.util.module_from_spec(spec)
    sys.path.insert(0, HERE)
    spec.loader.exec_module(m)
    return m


def load_app(root, app):
    cfg = json.load(open(os.path.join(root, app, "build.json")))
    web = cfg.get("web") or {}
    if web.get("kind") != "wasm" or web.get("shared") is not True:
        sys.exit("%s: runtime parity runs for web.kind wasm with web.shared true only" % app)
    return cfg, web


def leaf_pages(cfg):
    """Every page a user can open: a section with no pages is a page; a page with sub-pages is a menu, its leaves are pages; an action is not a page."""
    out = []

    def walk(pages):
        for p in pages or []:
            if not isinstance(p, dict) or p.get("action"):
                continue
            if p.get("pages"):
                walk(p["pages"])
            elif p.get("id"):
                out.append(p["id"])

    for s in (cfg.get("ui") or {}).get("sections") or []:
        if s.get("pages"):
            walk(s["pages"])
        elif s.get("id") and not s.get("action"):
            out.append(s["id"])
    seen, dup = set(), set()
    for p in out:
        (dup if p in seen else seen).add(p)
    if dup:
        sys.exit("build.json::ui declares page id(s) twice: %s (a page id is the route; it must be unique)" % ", ".join(sorted(dup)))
    for p in out:
        if not re.match(r"^[A-Za-z0-9_.-]+$", p):
            sys.exit("page id %r cannot name a parity file" % p)
    return out


def kstr(s):
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"').replace("$", "\\$") + '"'


def fill(root, name, values):
    text = open(os.path.join(root, TEMPLATES, name), encoding="utf-8").read()
    for k, v in values.items():
        text = text.replace("@%s@" % k, v)
    left = sorted(set(re.findall(r"@[A-Z_]+@", text)))
    if left:
        sys.exit("%s: template placeholders with no value: %s" % (name, " ".join(left)))
    return text


def b64(s):
    return base64.b64encode(s.encode("utf-8") if isinstance(s, str) else s).decode()


def fixture(root, app, out_file):
    """The ONE parity fixture both halves read (libs:platform ParityFixture): the app's documents, its recorded replies, its initial stores."""
    cfg, web = load_app(root, app)
    wr = web_root_module()
    lines = ["fleet-parity-fixture/1"]
    for name, (_src, text) in sorted(wr.docs_of(root, app, cfg).items()):
        if not re.match(r"^[A-Za-z0-9_.-]+$", name):
            sys.exit("%s: document name %r cannot be a fixture record" % (app, name))
        lines.append("D %s %s" % (name, b64(text)))
    fx = os.path.join(root, app, "test", "fixtures")
    replies = os.path.join(fx, "replies.json")
    if os.path.isfile(replies):
        for url, r in sorted(json.load(open(replies)).items()):
            if url.startswith("_"):
                continue
            lines.append("R %s %d %s" % (b64(url), int(r["code"]), b64(r.get("body", ""))))
    kv = os.path.join(fx, "kv.json")
    if os.path.isfile(kv):
        for store, vals in sorted(json.load(open(kv)).items()):
            if store.startswith("_"):
                continue
            for k, v in sorted(vals.items()):
                lines.append("K %s %s %s" % (b64(store), b64(k), b64(str(v))))
    os.makedirs(os.path.dirname(os.path.abspath(out_file)), exist_ok=True)
    open(out_file, "w").write("\n".join(lines) + "\n")
    print("parity fixture for %s: %d document(s), %d record(s) -> %s" % (app, sum(1 for l in lines if l[0] == "D"), len(lines) - 1, out_file))


PARTIAL = "1_cicd/src/data/web-partial-baseline.json"
APK_ONLY_TAG = "web_apk_only"   # ab_cloud-libs-shared/web/web-root/Partial.kt.in
APK_ONLY_TEST = """private fun apkOnly(id: String) = runSkikoComposeUiTest(size = Size(@WIDTH_PX@f, @HEIGHT_PX@f), density = Density(@DENSITY@f)) {
    installHost()
    val font = Base64.decode(get("fallback-font.b64"))
    val platform = ParityFixture.parse(get("fixture")).platform()
    setContent {
        CompositionLocalProvider(LocalAppPlatform provides platform) {
            FleetFonts({ font }) { Box(Modifier.fillMaxSize()) { com.diegonmarcos.fleet.webroot.PartialApp(id) { } } }
        }
    }
    var dump = ""
    var tries = 0
    while ("web_nav_" !in dump) {   // the fonts gate opens, then the navigation draws; compare() judges what it drew
        check(++tries < 300) { "the partial navigation did not draw within 30 s" }
        withContext(Dispatchers.Default) { delay(100) }
        awaitIdle()
        dump = ParitySemantics.dump(onRoot(useUnmergedTree = true).fetchSemanticsNode())
    }
    post("$id.sem", dump)
}
"""


def apk_only_pages(cfg, web):
    """#2351 partial mode: the declared leaf pages the generated page lists as on the APK only."""
    if web.get("partial") is not True:
        return []
    return [p for p in leaf_pages(cfg) if p not in (web.get("screens_on_web") or [])]


def apk_only_state(sem, label):
    """True when the dump holds the on-the-APK-only pane and that pane names [label]."""
    lines = sem.split("\n")
    for i, line in enumerate(lines):
        if "tag=" + APK_ONLY_TAG in line.split():
            depth = len(line) - len(line.lstrip())
            for child in lines[i + 1:]:
                if len(child) - len(child.lstrip()) <= depth:
                    break
                if child.strip() == "text=%s: on the APK only" % label:
                    return True
    return False


def values_of(root, app):
    cfg, web = load_app(root, app)
    entry = web.get("entry") or ""
    if not re.match(r"^[a-z][\w.]*\.[A-Z]\w*$", entry):
        sys.exit("%s/build.json: web.entry must be the fully qualified root composable, got %r" % (app, entry))
    pages = leaf_pages(cfg)
    if web.get("partial") is True:   # #2351 partial mode: the screens that are in commonMain, the only ones the page draws
        pages = [p for p in pages if p in (web.get("screens_on_web") or [])]
    if not pages:
        sys.exit("%s/build.json::ui declares no page" % app)
    return cfg, pages, {"APP_DIR": app, "ENTRY": entry}


def android(root, app, gen_dir):
    cfg, pages, v = values_of(root, app)
    v["PAGES"] = ", ".join(kstr(p) for p in pages)
    d = os.path.join(gen_dir, PKG_DIR)
    os.makedirs(d, exist_ok=True)
    open(os.path.join(d, "FleetParityTest.kt"), "w").write(fill(root, "AndroidParityTest.kt.in", v))
    print("android parity test for %s: %d page(s) -> %s" % (app, len(pages), d))


def wasm(root, app, web_root, receiver):
    cfg, pages, v = values_of(root, app)
    wr = web_root_module()
    app_ns = wr.namespace_of(root, dict(wr.module_dirs(root, app))["app"])
    if not app_ns:
        sys.exit("%s: no namespace for the app module" % app)
    only = apk_only_pages(cfg, load_app(root, app)[1])
    size = {"WIDTH_PX": str(WIDTH_PX), "HEIGHT_PX": str(HEIGHT_PX), "DENSITY": str(DENSITY)}
    helper = APK_ONLY_TEST if only else ""
    for k, x in size.items():
        helper = helper.replace("@%s@" % k, x)
    v.update({"APK_ONLY": helper, "APP_PACKAGE": app_ns, "RECEIVER": receiver.rstrip("/"), "WIDTH_PX": str(WIDTH_PX), "HEIGHT_PX": str(HEIGHT_PX), "DENSITY": str(DENSITY),
              "TESTS": "\n".join(["    @Test fun page_%d() = page(%s)" % (i, kstr(p)) for i, p in enumerate(pages)]
                                 + ["    @Test fun apk_only_%d() = apkOnly(%s)" % (i, kstr(p)) for i, p in enumerate(only)])})
    d = os.path.join(web_root, "src/wasmJsTest/kotlin", PKG_DIR)
    os.makedirs(d, exist_ok=True)
    open(os.path.join(d, "FleetParityTest.kt"), "w").write(fill(root, "WasmParityTest.kt.in", v))
    k = os.path.join(web_root, "karma.config.d")
    os.makedirs(k, exist_ok=True)
    open(os.path.join(k, "parity.js"), "w").write(open(os.path.join(root, TEMPLATES, "karma-parity.js")).read())
    print("browser parity test for %s: %d page(s), %d on the APK only -> %s" % (app, len(pages), len(only), d))


def receive(out_dir, port, fixture_file, bundle_file):
    os.makedirs(out_dir, exist_ok=True)
    served = {"/fixture": fixture_file, "/app-bundle.json": bundle_file}
    font = os.path.join(os.path.dirname(bundle_file), "fleet-fallback-symbols.ttf")   # the font file the page bundles, for the host's FleetFonts gate
    if os.path.isfile(font):
        b = os.path.join(out_dir, "..", "fallback-font.b64")
        open(b, "w").write(base64.b64encode(open(font, "rb").read()).decode())
        served["/fallback-font.b64"] = b

    class H(http.server.BaseHTTPRequestHandler):
        def cors(self):
            self.send_header("Access-Control-Allow-Origin", "*")
            self.send_header("Access-Control-Allow-Headers", "*")
            self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")

        def do_OPTIONS(self):
            self.send_response(204); self.cors(); self.end_headers()

        def do_GET(self):
            f = served.get(self.path)
            if not f:
                self.send_response(404); self.cors(); self.end_headers(); return
            body = open(f, "rb").read()
            self.send_response(200); self.cors()
            self.send_header("Content-Type", "text/plain; charset=utf-8"); self.send_header("Content-Length", str(len(body)))
            self.end_headers(); self.wfile.write(body)

        def do_POST(self):
            name = os.path.basename(self.path)
            if not re.match(r"^[A-Za-z0-9_.-]+\.(sem|pages|rgba)$", name):
                self.send_response(400); self.cors(); self.end_headers(); return
            n = int(self.headers.get("Content-Length") or 0)
            data = self.rfile.read(n)
            open(os.path.join(out_dir, name), "wb").write(data)
            self.send_response(200); self.cors(); self.end_headers()

        def log_message(self, fmt, *args):
            sys.stderr.write("receiver: " + (fmt % args) + "\n")

    srv = http.server.ThreadingHTTPServer(("127.0.0.1", int(port)), H)
    print("parity receiver on 127.0.0.1:%s -> %s" % (port, out_dir), flush=True)
    srv.serve_forever()


# ── compare ──────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────


def read(path):
    return open(path, encoding="utf-8").read() if os.path.isfile(path) else None


def rgba_to_png(rgba_path, png_path):
    """The browser half posts raw RGBA ("<w> <h> <base64>"); the report keeps it as a PNG next to the Roborazzi one."""
    import numpy as np
    from PIL import Image
    w, h, data = open(rgba_path, "rb").read().split(b" ", 2)
    a = np.frombuffer(base64.b64decode(data), dtype=np.uint8).reshape(int(h), int(w), 4)
    Image.fromarray(a, "RGBA").save(png_path)
    return a


def changed_ratio(a, b, diff_png=None):
    """G4: (the share of pixels with no match within RADIUS px in the other picture, both directions; the densest LOCAL x LOCAL area's share
    and its top-left pixel), and the diff picture."""
    import numpy as np
    from PIL import Image
    h, w = min(a.shape[0], b.shape[0]), min(a.shape[1], b.shape[1])
    a = a[:h, :w, :3].astype(np.int16)
    b = b[:h, :w, :3].astype(np.int16)

    def unmatched(x, y):
        pad = np.pad(y, ((RADIUS, RADIUS), (RADIUS, RADIUS), (0, 0)), mode="edge")
        best = None
        for dy in range(2 * RADIUS + 1):
            for dx in range(2 * RADIUS + 1):
                d = np.abs(x - pad[dy:dy + h, dx:dx + w]).max(axis=2)
                best = d if best is None else np.minimum(best, d)
        return best > TOLERANCE

    bad = unmatched(a, b) | unmatched(b, a)
    if diff_png:
        img = (a // 3).astype(np.uint8)
        img[bad] = (255, 0, 255)
        Image.fromarray(img, "RGB").save(diff_png)
    n = min(LOCAL, h, w)
    c = np.pad(bad.astype(np.int32).cumsum(0).cumsum(1), ((1, 0), (1, 0)))
    win = c[n:, n:] - c[:-n, n:] - c[n:, :-n] + c[:-n, :-n]
    worst, at = 0.0, (0, 0)
    dense = np.argwhere(win >= LOCAL_SHARE * n * n)
    seen = set()
    for y0, x0 in dense[np.argsort(-win[dense[:, 0], dense[:, 1]])] if len(dense) else []:
        key = (y0 // n, x0 // n)
        if key in seen:        # one check per n x n cell is enough: neighbouring windows are the same patch
            continue
        seen.add(key)
        share = shifted_share(a, b, int(y0), int(x0), n)
        if share > worst:
            worst, at = share, (int(y0), int(x0))
    return float(bad.sum()) / float(h * w), worst, (at[1], at[0])


def shifted_share(a, b, y0, x0, n):
    """The changed share of the n x n patch of [a] at (y0, x0) against [b] under its best rigid shift within SHIFT px (each pixel still with
    the RADIUS neighbourhood), both directions; low = the same content, displaced."""
    import numpy as np
    h, w = a.shape[:2]
    m = SHIFT + RADIUS
    pa = np.pad(a, ((m, m), (m, m), (0, 0)), mode="edge")
    pb = np.pad(b, ((m, m), (m, m), (0, 0)), mode="edge")

    def unmatched(x, ys, xs, y):  # patch x against y's area at (ys, xs)
        best = None
        for dy in range(-RADIUS, RADIUS + 1):
            for dx in range(-RADIUS, RADIUS + 1):
                d = np.abs(x - y[ys + dy:ys + dy + n, xs + dx:xs + dx + n]).max(axis=2)
                best = d if best is None else np.minimum(best, d)
        return best > TOLERANCE

    ya, xa = y0 + m, x0 + m
    pa_patch, pb_patch = pa[ya:ya + n, xa:xa + n], pb[ya:ya + n, xa:xa + n]
    best = 1.0
    for sy in range(-SHIFT, SHIFT + 1):
        for sx in range(-SHIFT, SHIFT + 1):
            u = unmatched(pa_patch, ya + sy, xa + sx, pb) | unmatched(pb[ya + sy:ya + sy + n, xa + sx:xa + sx + n], ya, xa, pa)
            best = min(best, float(u.mean()))
            if best == 0.0:
                return 0.0
    return best


def compare(root, app, adir, wdir, report):
    import numpy as np
    from PIL import Image
    cfg, web = load_app(root, app)
    declared = leaf_pages(cfg)
    pages = values_of(root, app)[1]   # the pages both halves ran: every declared one, or a partial app's screens_on_web
    os.makedirs(report, exist_ok=True)
    unavailable = {u["page"]: u for u in (web.get("unavailable") or []) if isinstance(u, dict) and u.get("page")}
    labels = [l for l in (web.get("private_labels") or []) if isinstance(l, dict)]
    bad, rows = [], []
    for l in labels:
        for k in ("page", "text", "web", "reason"):
            if k not in l or (k != "web" and not str(l[k]).strip()):
                bad.append("%s: web.private_labels entry %r has no %s" % (app, l, k))
        if l.get("page") not in ("*",) and l.get("page") not in declared:
            bad.append("%s: web.private_labels names page %r, not a page of build.json::ui" % (app, l.get("page")))
    for u in unavailable:
        if u not in declared:
            bad.append("%s: web.unavailable names page %r, not a page of build.json::ui" % (app, u))
    # every other declared page is accounted for: listed as missing in the baseline, and drawn by the page as on the APK only
    only = apk_only_pages(cfg, web)
    if only:
        baseline = os.path.join(root, PARTIAL)
        missing = (json.load(open(baseline)).get("apps") or {}).get(app) or [] if os.path.isfile(baseline) else []
        sections = web_root_module().screen_sections(cfg.get("ui") or {})
        names = {p: label for _, _, leaves in sections for p, label in leaves}
    for p in only:
        if p not in missing:
            bad.append("M3 %s/%s: the page is neither in web.screens_on_web nor listed in %s" % (app, p, PARTIAL))
        sw = read(os.path.join(wdir, p + ".sem"))
        if sw is None or not apk_only_state(sw, names.get(p, p)):
            bad.append("G1 %s/%s: a page not on the web, and the browser run shows no \"on the APK only\" state for it: it vanished from the page" % (app, p))
        elif web.get("apk_link") and "tag=web_apk_link" not in sw:
            bad.append("G1 %s/%s: web.apk_link is declared, and the \"on the APK only\" state draws no link" % (app, p))
        rows.append({"page": p, "declared": "on the APK only"})
    if web.get("partial") is True:   # #2351 partial mode: only the screens in commonMain are rendered on either side (values_of)
        pages = [p for p in pages if p in (web.get("screens_on_web") or [])]
    for p in pages:
        row = {"page": p}
        sa, sw = read(os.path.join(adir, p + ".sem")), read(os.path.join(wdir, p + ".sem"))
        pa, pw = read(os.path.join(adir, p + ".pages")), read(os.path.join(wdir, p + ".pages"))
        if sa is None or pa is None:
            bad.append("G1 %s/%s: the Android run produced no dump (the page did not render under Robolectric)" % (app, p)); rows.append(row); continue
        if sw is None or pw is None:
            bad.append("G1 %s/%s: the browser run produced no dump (the page did not render in Chrome)" % (app, p)); rows.append(row); continue
        for side, sem, marks in (("APK", sa, pa), ("wasm", sw, pw)):
            if not sem.startswith(FORMAT_SEM + "\n"):
                bad.append("G3 %s/%s: the %s dump is not %s" % (app, p, side, FORMAT_SEM))
            m = [x for x in marks.split("\n") if x]
            if m != [p]:
                bad.append("G1 %s/%s: AppRoot opened at %r shows page mark(s) %s on the %s side (the router must resolve every declared page and mark it "
                           "with Modifier.fleetPage)" % (app, p, p, m or "none", side))
        pane_a = ("tag=" + PANE_TAG) in sa
        pane_w = ("tag=" + PANE_TAG) in sw
        if p in unavailable:
            reason = str(unavailable[p].get("reason") or "")
            row["declared"] = "unavailable"
            if not pane_w:
                bad.append("U %s/%s: declared unavailable on the web, but the page draws no KitUnavailable: the declaration is stale, drop it" % (app, p))
            elif json.dumps(reason)[1:-1] not in sw and reason not in sw:
                bad.append("U %s/%s: the page's KitUnavailable does not show the declared reason %r" % (app, p, reason))
            if pane_a:
                bad.append("U %s/%s: the APK draws KitUnavailable too: the page is unavailable on both, it is not a web difference" % (app, p))
            rows.append(row)
            continue
        if pane_w and not pane_a:
            bad.append("U %s/%s: the page draws KitUnavailable and the APK does not: declare it in build.json::web.unavailable (page, seam, reason) "
                       "or give the page its browser implementation" % (app, p))
        # G6 declared private labels: substitute, and prove each one is still real
        sa2 = sa
        for l in labels:
            if l.get("page") not in ("*", p):
                continue
            t, wv = str(l.get("text", "")), str(l.get("web", ""))
            if t not in sa:
                if l.get("page") == p:
                    bad.append("G6 %s/%s: web.private_labels %r is not in the APK dump: stale, drop it" % (app, p, t))
                continue
            if t in sw:
                bad.append("G6 %s/%s: web.private_labels %r is in the public page's dump: the private value reached the page" % (app, p, t))
            sa2 = sa2.replace(t, wv)
            row["declared"] = "private_labels"
        if sa2 != sw:
            la, lw = sa2.split("\n"), sw.split("\n")
            i = next((k for k in range(max(len(la), len(lw))) if (la[k] if k < len(la) else None) != (lw[k] if k < len(lw) else None)), 0)
            bad.append("G3 %s/%s: the semantics differ from line %d: APK %r | wasm %r" % (
                app, p, i + 1, la[i] if i < len(la) else "<end>", lw[i] if i < len(lw) else "<end>"))
            open(os.path.join(report, p + ".sem.diff"), "w").write("\n".join(
                "%4d %s %s" % (k + 1, "=" if (la[k] if k < len(la) else None) == (lw[k] if k < len(lw) else None) else "!",
                               "APK  " + (la[k] if k < len(la) else "<end>") + ("" if (la[k] if k < len(la) else None) == (lw[k] if k < len(lw) else None) else
                                                                                 "\n          wasm " + (lw[k] if k < len(lw) else "<end>")))
                for k in range(max(len(la), len(lw)))))
        row["semantics"] = "equal" if sa2 == sw else "DIFFERENT"
        # G4
        apng, wraw = os.path.join(adir, p + ".png"), os.path.join(wdir, p + ".rgba")
        if not os.path.isfile(apng) or not os.path.isfile(wraw):
            bad.append("G4 %s/%s: a picture is missing (APK %s, wasm %s)" % (app, p, os.path.isfile(apng), os.path.isfile(wraw)))
            rows.append(row); continue
        a = np.asarray(Image.open(apng).convert("RGBA"))
        b = rgba_to_png(wraw, os.path.join(report, p + ".wasm.png"))
        Image.fromarray(a, "RGBA").save(os.path.join(report, p + ".apk.png"))
        if abs(a.shape[0] - b.shape[0]) > SIZE_SLACK or abs(a.shape[1] - b.shape[1]) > SIZE_SLACK:
            bad.append("G4 %s/%s: the pictures are %dx%d (APK) and %dx%d (wasm): not the same viewport" % (app, p, a.shape[1], a.shape[0], b.shape[1], b.shape[0]))
            rows.append(row); continue
        r, local, (lx, ly) = changed_ratio(a, b, os.path.join(report, p + ".diff.png"))
        row["changed"] = round(r * 100, 2)
        row["local"] = round(local * 100)
        if r > THRESHOLD:
            bad.append("G4 %s/%s: %.2f%% of the pixels changed (at most %.0f%%): layout or colour drift" % (app, p, r * 100, THRESHOLD * 100))
        if local >= LOCAL_SHARE:
            bad.append("G4 %s/%s: a %d dp area at (%.0f, %.0f) dp is %.0f%% changed (at most %.0f%%): one glyph or element differs (a missing-glyph box, a "
                       "misplaced icon)" % (app, p, LOCAL_DP, lx / DENSITY, ly / DENSITY, local * 100, LOCAL_SHARE * 100))
        rows.append(row)
    json.dump({"app": app, "pages": rows, "threshold_pct": THRESHOLD * 100, "violations": bad}, open(os.path.join(report, "parity.json"), "w"), indent=1)
    lines = ["| page | semantics | changed px %% | densest %d dp area %% | declared |" % LOCAL_DP, "|---|---|---|---|---|"]
    for r in rows:
        lines.append("| %s | %s | %s | %s | %s |" % (r["page"], r.get("semantics", "-"), r.get("changed", "-"), r.get("local", "-"), r.get("declared", "")))
    summary = "### #2216 runtime parity of %s (G1 G3 G4)\n\n%s\n\n%s\n" % (app, "\n".join(lines), "\n".join("- " + b for b in bad) or "all pages equal")
    open(os.path.join(report, "parity.md"), "w").write(summary)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        open(os.environ["GITHUB_STEP_SUMMARY"], "a").write(summary)
    for b in bad:
        print("FAIL " + b)
    print("runtime parity of %s: %d page(s), %d on the APK only, %d violation(s)" % (app, len(pages), len(only), len(bad)))
    return 1 if bad else 0


def main(argv):
    if not argv:
        print(__doc__); return 2
    cmd, a = argv[0], argv[1:]
    if cmd == "receive" and len(a) == 4:
        receive(*a); return 0
    root = repo_root()
    if cmd == "pages" and len(a) == 1:
        cfg, _ = load_app(root, a[0].rstrip("/"))
        print("\n".join(leaf_pages(cfg))); return 0
    if cmd == "fixture" and len(a) == 2:
        fixture(root, a[0].rstrip("/"), a[1]); return 0
    if cmd == "android" and len(a) == 2:
        android(root, a[0].rstrip("/"), os.path.abspath(a[1])); return 0
    if cmd == "wasm" and len(a) == 3:
        wasm(root, a[0].rstrip("/"), os.path.abspath(a[1]), a[2]); return 0
    if cmd == "compare" and len(a) == 4:
        return compare(root, a[0].rstrip("/"), a[1], a[2], a[3])
    print(__doc__); return 2


if __name__ == "__main__":
    sys.dont_write_bytecode = True
    sys.exit(main(sys.argv[1:]))
