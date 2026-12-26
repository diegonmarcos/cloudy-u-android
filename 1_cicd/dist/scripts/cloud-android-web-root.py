# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-web-root.py ───
#!/usr/bin/env python3
"""cloud-android-web-root -- #2216 S3/S5: the generated web host of an app whose wasm is the app itself (build.json::web.shared).

No app carries a web project. This renders ONE template (ab_cloud-libs-shared/web/web-root/) into a work directory, from the same inputs the APK build
reads, so the wasm compiles the app's own source:
  - the source set: <app>/app/src/commonMain + src/wasmJsMain, the src/commonMain + src/wasmJsMain of every module build.json::modules declares,
    libs:platform (+ libs:ui-kit, which it draws with) and the android-shim. The lib list is the module map, never a typed list.
  - R: one object per namespace (the app's, and each module with res/) from the real res/values*, res/drawable, res/raw and the app gradle's resValue
    lines; ids are unique across them; the table behind stringResource/colorResource/painterResource/... (vector drawables become ImageVectors).
  - BuildConfig: the fields the app gradle declares, each derived by ab_cloud-libs-shared/web/web-root/buildconfig.json (a field not listed there fails);
    a lib's own BuildConfig (e.g. libs:ui-nav-bars' FLEET_CONFIGS_B64) the same way, for each lib whose shared sources name it. The app's String fields
    are also installed in ShimHost.buildConfig: what the Android side reads of the host app's BuildConfig by reflection, the browser side reads there.
  - the document bundle: the assets the published (debug) APK packs (main + debug source sets of the app and its modules) and build.json::web.docs.
  - Main.kt: the host that calls build.json::web.entry (the app's AppRoot), the one function MainActivity calls too.

G6 (privacy): the wasm zip is attached to a public release and served from public Pages, so render and audit REFUSE any bundled file or document whose
real path (symlinks followed) is under a fleet-private path (1_cicd/src/data/fleet-private-paths.json: the datasets and fleet-private-data/), and any
BuildConfig field the catalogue does not derive.

USAGE
  cloud-android-web-root.py render <app-dir> <out-dir>   write the web root (refuses on any error above)
  cloud-android-web-root.py inputs <app-dir>             the repo paths the wasm is built from (the wasm job hashes and watches these)
  cloud-android-web-root.py audit  [<app-dir> ...]       G6 only, for every shared app when none is named; exit 1 on a private input
  cloud-android-web-root.py libgen <out-dir> <lib-dir>... R, the resource table and each lib's BuildConfig for a web root that compiles shared libs
                                                         without an app (ab_cloud-libs-shared/web/fleet-ui, the hand-written shells' composite)
ROOT is found upward from this script (.git). EXIT 0 ok - 1 refused - 2 usage
"""
import base64, glob, json, os, re, shutil, subprocess, sys, urllib.request, xml.etree.ElementTree as ET
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import cloud_android_fleet_configs as fleet_configs  # noqa: E402  (#2216 FLEET_CONFIGS_B64, derived as libs:ui-nav-bars' gradle does)
from datetime import datetime, timezone

HERE = os.path.dirname(os.path.abspath(__file__))
ANDROID = "{http://schemas.android.com/apk/res/android}"
TEMPLATE = "ab_cloud-libs-shared/web/web-root"
SHIM = "ab_cloud-libs-shared/web/android-shim/src/wasmJsMain/kotlin"
ALWAYS = ["ab_cloud-libs-shared/libs/platform", "ab_cloud-libs-shared/libs/ui-kit"]
PRIVATE = "1_cicd/src/data/fleet-private-paths.json"
ENDPOINTS = "aa_cloud-superapp/data/fleet-endpoints.json"  # #2374 the fleet's one endpoint declaration
RES_TYPES = ["string", "plurals", "array", "color", "dimen", "integer", "bool", "drawable", "mipmap", "raw"]


def repo_root():
    d = HERE
    while d != "/" and not os.path.exists(os.path.join(d, ".git")):
        d = os.path.dirname(d)
    return d


class Refused(Exception):
    pass


def load(path):
    return json.load(open(path, encoding="utf-8"))


def dig(obj, path):
    for part in path.split("."):
        if isinstance(obj, list):
            obj = obj[int(part)] if part.isdigit() and int(part) < len(obj) else None
        elif isinstance(obj, dict):
            obj = obj.get(part)
        else:
            return None
    return obj


def web_of(cfg):
    w = cfg.get("web")
    return w if isinstance(w, dict) else {}


def is_shared(cfg):
    w = web_of(cfg)
    return w.get("kind") == "wasm" and w.get("shared") is True


# ── #2351 partial mode ────────────────────────────────────────────────────────
# build.json::web may declare "partial": true with "screens_on_web": [<page id>, ...] on a shared app whose screens are not all in
# app/src/commonMain yet. The generated page shows exactly those screens through web.entry(platform, id) and lists every other one as
# "on the APK only". 1_cicd/src/data/web-partial-baseline.json lists what is still missing per app; it only shrinks.

def screen_sections(ui):
    """[(section id, label, [(page id, label)])]: a section with no pages is a page; a page with sub-pages is a menu, its leaves are pages; an
    action is not a page."""
    def walk(pages, out):
        for p in pages or []:
            if not isinstance(p, dict) or p.get("action"):
                continue
            if p.get("pages"):
                walk(p["pages"], out)
            elif p.get("id"):
                out.append((p["id"], p.get("label") or p["id"]))
        return out

    result = []
    for s in (ui or {}).get("sections") or []:
        if not isinstance(s, dict):
            continue
        label = s.get("label") or s.get("id")
        if s.get("pages"):
            leaves = walk(s["pages"], [])
        else:
            leaves = [(s["id"], label)] if s.get("id") and not s.get("action") else []
        if leaves:
            result.append((s.get("id"), label, leaves))
    return result


def screen_ids(ui):
    return [p for _, _, leaves in screen_sections(ui) for p, _ in leaves]


def is_partial(web):
    return isinstance(web, dict) and web.get("partial") is True


# ── the module map ────────────────────────────────────────────────────────────

def module_dirs(root, app):
    """(gradle path, repo-relative dir) of the app module and every module build.json::modules declares, in declaration order."""
    cfg = load(os.path.join(root, app, "build.json"))
    out = []
    for name, spec in (cfg.get("modules") or {}).items():
        if name.startswith("_") or not isinstance(spec, dict) and spec is not None:
            continue
        d = (spec or {}).get("dir") or name.replace(":", "/")
        out.append((name, os.path.normpath(os.path.join(app, d))))
    if not any(n == "app" for n, _ in out):
        out.insert(0, ("app", os.path.join(app, "app")))
    for extra in ALWAYS:
        if extra not in [d for _, d in out]:
            out.append(("libs:" + os.path.basename(extra), extra))
    return out


def source_dirs(root, app):
    dirs = []
    for _, d in module_dirs(root, app):
        for ss in ("commonMain", "wasmJsMain"):
            p = os.path.join(d, "src", ss, "kotlin")
            if os.path.isdir(os.path.join(root, p)):
                dirs.append(p)
    dirs.append(SHIM)
    return dirs


def namespace_of(root, module_dir):
    for g in ("build.gradle", "build.gradle.kts"):
        p = os.path.join(root, module_dir, g)
        if os.path.isfile(p):
            m = re.search(r"""^\s*namespace\s*(?:=\s*)?['"]([\w.]+)['"]""", open(p, encoding="utf-8").read(), re.M)
            if m:
                return m.group(1)
    return None


# ── G6: nothing private in a public page ─────────────────────────────────────

def private_roots(root):
    roots = {os.path.realpath(os.path.join(root, "fleet-private-data"))}
    p = os.path.join(root, PRIVATE)
    if os.path.isfile(p):
        for rel in (load(p).get("datasets") or {}).values():
            roots.add(os.path.realpath(os.path.join(root, rel)))
    return roots


def check_public(root, path, what, privs):
    real = os.path.realpath(os.path.join(root, path))
    for pr in privs:
        if real == pr or real.startswith(pr.rstrip("/") + "/"):
            raise Refused("G6 %s %s resolves to %s, a fleet-private path (%s): a public wasm page may not carry it; read it at run time "
                          "through the authenticated fleet route instead" % (what, path, os.path.relpath(real, root), PRIVATE))


def bundle_files(root, app):
    """(repo path, asset path) of every asset the published debug APK packs: main then debug of each module, the app last so it wins (Android's merge)."""
    seen = {}
    mods = module_dirs(root, app)
    ordered = [m for m in mods if m[0] != "app"] + [m for m in mods if m[0] == "app"]
    for _, d in ordered:
        for ss in ("main", "debug"):
            base = os.path.join(d, "src", ss, "assets")
            full = os.path.join(root, base)
            if not os.path.isdir(full):
                continue
            for dp, dn, fn in os.walk(full, followlinks=True):
                dn.sort()
                for f in sorted(fn):
                    rel = os.path.relpath(os.path.join(dp, f), full)
                    seen[rel] = os.path.relpath(os.path.join(dp, f), root)
    return [(src, rel) for rel, src in sorted(seen.items())]


def docs_of(root, app, cfg):
    """build.json::web.docs: name -> "build.json::<path>" (that part of build.json, as JSON text unless it is a string) or a file of the app."""
    out = {}
    for name, src in (web_of(cfg).get("docs") or {}).items():
        if name.startswith("_"):
            continue
        if src.startswith("build.json::"):
            v = dig(cfg, src[len("build.json::"):])
            if v is None:
                raise Refused("web.docs.%s names %s, which build.json does not hold" % (name, src))
            out[name] = (os.path.join(app, "build.json"), v if isinstance(v, str) else json.dumps(v, separators=(",", ":"), ensure_ascii=False))
        else:
            p = os.path.normpath(os.path.join(app, src))
            if not os.path.isfile(os.path.join(root, p)):
                raise Refused("web.docs.%s names %s, which does not exist" % (name, p))
            out[name] = (p, open(os.path.join(root, p), encoding="utf-8").read())
    return out


def audit(root, app):
    cfg = load(os.path.join(root, app, "build.json"))
    privs = private_roots(root)
    bad = []
    for src, _ in bundle_files(root, app):
        try:
            check_public(root, src, "asset", privs)
        except Refused as e:
            bad.append(str(e))
    try:
        for name, (src, _) in docs_of(root, app, cfg).items():
            try:
                check_public(root, src, "document " + name + " from", privs)
            except Refused as e:
                bad.append(str(e))
    except Refused as e:
        bad.append(str(e))
    try:
        for name, src in copy_assets(root, app, cfg).items():
            check_public(root, src, "asset", privs)
    except Refused as e:
        bad.append(str(e))
    try:
        buildconfig(root, app, cfg)
    except Refused as e:
        bad.append(str(e))
    return bad


# ── resources ────────────────────────────────────────────────────────────────

def aapt_text(el):
    """The text of a <string>/<item> as aapt2 compiles it: inner markup flattened, quotes and escapes resolved, whitespace collapsed outside quotes."""
    raw = (el.text or "") + "".join(ET.tostring(c, encoding="unicode", method="text") for c in el)
    out, i, quoted = [], 0, False
    while i < len(raw):
        c = raw[i]
        if c == "\\" and i + 1 < len(raw):
            n = raw[i + 1]
            if n == "u" and re.match(r"[0-9a-fA-F]{4}", raw[i + 2:i + 6]):
                out.append(chr(int(raw[i + 2:i + 6], 16))); i += 6; continue
            out.append({"n": "\n", "t": "\t"}.get(n, n)); i += 2; continue
        if c == '"':
            quoted = not quoted; i += 1; continue
        if not quoted and c in " \t\n\r":
            if out and out[-1] != " ":
                out.append(" ")
            while i < len(raw) and raw[i] in " \t\n\r":
                i += 1
            continue
        out.append(c); i += 1
    text = "".join(out)
    s = raw.strip()
    # aapt2 trims the unquoted whitespace at both ends; a value written inside quotes keeps it
    return text if (s.startswith('"') and s.endswith('"') and len(s) > 1) else text.strip(" ")


ANDROID_COLORS = {"white": 0xffffffff, "black": 0xff000000, "transparent": 0x00000000}


def color_value(v, colors, where):
    v = v.strip()
    if v.startswith("@android:color/") and v[15:] in ANDROID_COLORS:
        return ANDROID_COLORS[v[15:]]
    if v.startswith("@color/"):
        name = v[7:]
        if name not in colors:
            raise Refused("%s: @color/%s is not declared" % (where, name))
        return colors[name]
    m = re.match(r"^#([0-9a-fA-F]{3,8})$", v)
    if not m or len(m.group(1)) not in (3, 4, 6, 8):
        raise Refused("%s: colour %r is not a #RGB/#ARGB/#RRGGBB/#AARRGGBB literal or an @color reference" % (where, v))
    h = m.group(1)
    if len(h) in (3, 4):
        h = "".join(ch * 2 for ch in h)
    if len(h) == 6:
        h = "ff" + h
    return int(h, 16)


def dimen_value(v, where):
    m = re.match(r"^\s*(-?[\d.]+)\s*(dp|dip|sp|px|pt|in|mm)?\s*$", v)
    if not m:
        raise Refused("%s: dimension %r" % (where, v))
    n, u = float(m.group(1)), (m.group(2) or "px")
    return n * {"dp": 1, "dip": 1, "sp": 1, "px": 1, "pt": 160 / 72, "in": 160, "mm": 160 / 25.4}[u], {"dip": "dp"}.get(u, u)


def read_values(res_dir, where):
    """Every value resource of res/values (the fleet's base language is English, #299; other qualifiers are not the published configuration)."""
    vals = {t: {} for t in RES_TYPES}
    vdir = os.path.join(res_dir, "values")
    pending_colors, pending_dimens = [], []
    for f in sorted(glob.glob(os.path.join(vdir, "*.xml"))):
        try:
            tree = ET.parse(f)
        except ET.ParseError as e:
            raise Refused("%s: %s" % (f, e))
        for el in tree.getroot():
            if not isinstance(el.tag, str):
                continue
            tag, name = el.tag, (el.get("name") or "").replace(".", "_")
            if not name:
                continue
            if tag == "item":
                tag = el.get("type") or ""
            if tag == "string":
                vals["string"][name] = aapt_text(el)
            elif tag == "plurals":
                vals["plurals"][name] = {i.get("quantity"): aapt_text(i) for i in el if i.tag == "item"}
            elif tag in ("string-array", "array"):
                vals["array"][name] = [aapt_text(i) for i in el if i.tag == "item"]
            elif tag == "color":
                pending_colors.append((name, (el.text or "").strip(), f))
            elif tag == "dimen":
                pending_dimens.append((name, (el.text or "").strip(), f))
            elif tag == "integer":
                vals["integer"][name] = int((el.text or "0").strip())
            elif tag == "bool":
                vals["bool"][name] = (el.text or "").strip() == "true"
    while pending_colors:   # @color references resolve in any order
        left = []
        for name, v, f in pending_colors:
            try:
                vals["color"][name] = color_value(v, vals["color"], "%s color %s" % (f, name))
            except Refused:
                left.append((name, v, f))
        if len(left) == len(pending_colors):
            name, v, f = left[0]
            color_value(v, vals["color"], "%s color %s" % (f, name))   # raises with the reason
        pending_colors = left
    while pending_dimens:   # @dimen references resolve in any order
        left = []
        for name, v, f in pending_dimens:
            if v.startswith("@dimen/"):
                if v[7:] in vals["dimen"]:
                    vals["dimen"][name] = vals["dimen"][v[7:]]
                else:
                    left.append((name, v, f))
            else:
                vals["dimen"][name] = dimen_value(v, "%s dimen %s" % (f, name))
        if len(left) == len(pending_dimens):
            raise Refused("%s: dimen %s = %s names a dimen this module does not declare" % (left[0][2], left[0][0], left[0][1]))
        pending_dimens = left
    for s in (vals["string"],):
        for k, v in list(s.items()):
            if v.startswith("@string/"):
                s[k] = s.get(v[8:], v)
    return vals


def kotlin_str(s):
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"').replace("$", "\\$").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + '"'


def vector_code(path, colors):
    """A res/drawable <vector> as ImageVector builder code (paths, groups with their transforms, fill/stroke colours and alphas)."""
    root_el = ET.parse(path).getroot()
    if root_el.tag != "vector":
        return None
    a = lambda el, k, d=None: el.get(ANDROID + k, d)

    def num(v, d=0.0):
        if v is None:
            return d
        return float(re.sub(r"(dp|dip|px)$", "", v.strip()))

    def col(v):
        if v is None or v.startswith("?"):
            return None
        return "SolidColor(Color(0x%08X))" % color_value(v, colors, path)

    def brush(el, attr):
        """The fill or stroke of a path: the attribute, or an <aapt:attr name="android:<attr>"> gradient (linear, radial, sweep; stops or start/center/end)."""
        plain = col(a(el, attr))
        if plain:
            return plain
        for x in el:
            if x.tag == "{http://schemas.android.com/aapt}attr" and x.get("name") == "android:" + attr:
                g = next((y for y in x if y.tag == "gradient"), None)
                if g is None:
                    raise Refused("%s: %s holds no <gradient>" % (path, attr))
                stops = [(num(a(i, "offset")), color_value(a(i, "color"), colors, path)) for i in g if i.tag == "item"]
                if not stops:
                    ends = [(0.0, a(g, "startColor")), (0.5, a(g, "centerColor")), (1.0, a(g, "endColor"))]
                    stops = [(o, color_value(c, colors, path)) for o, c in ends if c]
                cs = "arrayOf(%s)" % ", ".join("%sf to Color(0x%08X)" % (o, c) for o, c in stops)
                kind = a(g, "type", "linear")
                if kind == "linear":
                    return "Brush.linearGradient(*%s, start = Offset(%sf, %sf), end = Offset(%sf, %sf))" % (
                        cs, num(a(g, "startX")), num(a(g, "startY")), num(a(g, "endX")), num(a(g, "endY")))
                if kind == "radial":
                    return "Brush.radialGradient(*%s, center = Offset(%sf, %sf), radius = %sf)" % (cs, num(a(g, "centerX")), num(a(g, "centerY")), num(a(g, "gradientRadius")))
                if kind == "sweep":
                    return "Brush.sweepGradient(*%s, center = Offset(%sf, %sf))" % (cs, num(a(g, "centerX")), num(a(g, "centerY")))
                raise Refused("%s: gradient type %s" % (path, kind))
        return None

    lines = ["ImageVector.Builder(defaultWidth = %sf.dp, defaultHeight = %sf.dp, viewportWidth = %sf, viewportHeight = %sf)" % (
        num(a(root_el, "width")), num(a(root_el, "height")), num(a(root_el, "viewportWidth")), num(a(root_el, "viewportHeight")))]

    def emit(el, depth):
        clips = 0   # a <clip-path> clips the siblings that follow it inside the same group (Android's VectorDrawable)
        for c in el:
            pad = "    " * (depth + clips)
            if c.tag == "path":
                fill, stroke = brush(c, "fillColor"), brush(c, "strokeColor")
                lines.append("%s.addPath(pathData = addPathNodes(%s), fill = %s, fillAlpha = %sf, stroke = %s, strokeAlpha = %sf, strokeLineWidth = %sf, pathFillType = %s)" % (
                    pad, kotlin_str(a(c, "pathData", "")), fill or "null", num(a(c, "fillAlpha"), 1.0), stroke or "null",
                    num(a(c, "strokeAlpha"), 1.0), num(a(c, "strokeWidth"), 0.0),
                    "PathFillType.EvenOdd" if a(c, "fillType") == "evenOdd" else "PathFillType.NonZero"))
            elif c.tag == "group":
                lines.append("%s.addGroup(rotate = %sf, pivotX = %sf, pivotY = %sf, scaleX = %sf, scaleY = %sf, translationX = %sf, translationY = %sf)" % (
                    pad, num(a(c, "rotation")), num(a(c, "pivotX")), num(a(c, "pivotY")), num(a(c, "scaleX"), 1.0), num(a(c, "scaleY"), 1.0),
                    num(a(c, "translateX")), num(a(c, "translateY"))))
                emit(c, depth + clips + 1)
                lines.append("%s.clearGroup()" % pad)
            elif c.tag == "clip-path":
                lines.append("%s.addGroup(clipPathData = addPathNodes(%s))" % (pad, kotlin_str(a(c, "pathData", ""))))
                clips += 1
        for k in range(clips, 0, -1):
            lines.append("%s.clearGroup()" % ("    " * (depth + k - 1)))
    emit(root_el, 1)
    lines.append("    .build()")
    return "\n        ".join(lines)


def resources(root, app, cfg):
    """{namespace: {type: {name: value}}} of the app and each module with res/, plus the app gradle's resValue strings."""
    out = {}
    for name, d in module_dirs(root, app):
        res = os.path.join(root, d, "src", "main", "res")
        if not os.path.isdir(res):
            continue
        ns = namespace_of(root, d)
        if not ns:
            raise Refused("%s has res/ but its gradle declares no namespace" % d)
        vals = out.setdefault(ns, {t: {} for t in RES_TYPES})
        for t, m in read_values(res, d).items():
            vals[t].update(m)
        for sub in sorted(os.listdir(res)):
            for t in ("drawable", "mipmap", "raw"):
                if sub == t or sub.startswith(t + "-"):
                    for f in sorted(os.listdir(os.path.join(res, sub))):
                        n = f.split(".")[0]
                        vals[t].setdefault(n, os.path.join(d, "src", "main", "res", sub, f))
        if name == "app":
            g = os.path.join(root, d, "build.gradle")
            for m in re.finditer(r'^\s*resValue\s+"(\w+)",\s*"(\w+)",\s*(.+?)\s*$', open(g, encoding="utf-8").read() if os.path.isfile(g) else "", re.M):
                typ, key, expr = m.group(1), m.group(2), m.group(3)
                lit = re.match(r'^"(.*)"$', expr)
                ref = re.match(r"^buildJson((?:\??\.\w+)+)$", expr)
                if lit:
                    v = lit.group(1)
                elif ref:
                    v = dig(cfg, ref.group(1).replace("?", "").lstrip("."))
                    if v is None:
                        raise Refused("%s: resValue %s reads build.json%s, which is not declared" % (g, key, ref.group(1)))
                else:
                    raise Refused("%s: resValue %s = %s is not a literal or a build.json value" % (g, key, expr))
                if typ != "string":
                    raise Refused("%s: resValue of type %s" % (g, typ))
                vals["string"][key] = str(v)
    return out


# ── BuildConfig ──────────────────────────────────────────────────────────────

def git(root, *args):
    try:
        return subprocess.run(["git", "-C", root] + list(args), capture_output=True, text=True, check=False).stdout.strip()
    except OSError:
        return ""


def source_time(root):
    for env in ("FLEET_SOURCE_TIME", "COMMS_BUILD_TIMESTAMP"):
        s = os.environ.get(env)
        if s:
            try:
                return datetime.strptime(s, "%Y%m%d.%H%M%S").replace(tzinfo=timezone.utc)
            except ValueError:
                pass
    ct = git(root, "show", "-s", "--format=%ct", "HEAD")
    return datetime.fromtimestamp(int(ct), timezone.utc) if ct.isdigit() else datetime.now(timezone.utc)


def version(root, cfg):
    rule = load(os.path.join(root, "1_cicd/src/data/version-floor.json"))
    base = datetime(2026, 1, 1, tzinfo=timezone.utc)
    tick = int((rule.get("rule") or {}).get("tick_seconds") or 60)
    code_base = int((rule.get("rule") or {}).get("code_base") or 3000000)
    ticks = int((source_time(root) - base).total_seconds()) // tick
    code = max(int(rule.get("floor") or 0), code_base + ticks)
    m = re.match(r"^v?(\d+)(?:\.(\d+))?", str((cfg.get("android") or {}).get("version_name") or ""))
    if not m:
        raise Refused("build.json::android.version_name is not declared (semantic MAJOR.MINOR[.PATCH]) (#2049)")
    sha = short_sha(root)
    return code, "%s.%s.%d (sha-%s)" % (m.group(1), m.group(2) or "0", code - code_base, sha)


def short_sha(root):
    return (os.environ.get("GITHUB_SHA") or git(root, "rev-parse", "--short=8", "HEAD"))[:8]


def buildconfig(root, app, cfg, module_dir=None):
    """(package, [(type, name, kotlin literal)]) for the BuildConfig of the app module, or of the lib at [module_dir] (an Android library's
    BuildConfig: DEBUG, LIBRARY_PACKAGE_NAME, BUILD_TYPE and its declared fields). [app] None: a lib compiled without an app (libgen)."""
    is_app = module_dir is None
    app_dir = dict(module_dirs(root, app))["app"] if is_app else module_dir
    g = os.path.join(root, app_dir, "build.gradle")
    text = open(g, encoding="utf-8").read() if os.path.isfile(g) else ""
    text = re.sub(r"(?m)^\s*//.*$", "", text)
    cat = load(os.path.join(root, TEMPLATE, "buildconfig.json"))["fields"]
    if is_app:
        ns = namespace_of(root, app_dir) or (cfg.get("android") or {}).get("application_id")
        code, vname = version(root, cfg)
        fields = [("Boolean", "DEBUG", "true"), ("String", "APPLICATION_ID", kotlin_str((cfg.get("android") or {}).get("application_id") or ns)),
                  ("String", "BUILD_TYPE", kotlin_str("debug")), ("Int", "VERSION_CODE", str(code)), ("String", "VERSION_NAME", kotlin_str(vname))]
    else:
        ns = namespace_of(root, app_dir)
        if not ns:
            raise Refused("%s: its shared sources name BuildConfig but its gradle declares no namespace" % app_dir)
        code, vname = None, None
        fields = [("Boolean", "DEBUG", "true"), ("String", "LIBRARY_PACKAGE_NAME", kotlin_str(ns)), ("String", "BUILD_TYPE", kotlin_str("debug"))]
    types = {"String": "String", "int": "Int", "boolean": "Boolean", "long": "Long"}
    for m in re.finditer(r"""buildConfigField\s*\(?\s*['"](\w+)['"]\s*,\s*['"](\w+)['"]""", text):
        typ, name = m.group(1), m.group(2)
        if typ not in types:
            raise Refused("%s: BuildConfig.%s has type %s (String, int, boolean, long are generated)" % (g, name, typ))
        spec = cat.get(name)
        if not spec:
            raise Refused("%s: BuildConfig.%s is not derived by %s/buildconfig.json: declare it there once, for the whole fleet "
                          "(a field the wasm cannot derive from public inputs stays Android-only behind an AppDocs document)" % (g, name, TEMPLATE))
        src = spec["from"]
        if src == "git_short_sha":
            v = short_sha(root)
        elif src == "build_timestamp":
            v = source_time(root).strftime("%Y-%m-%d %H:%M:%S UTC")
        elif src == "version_name" and is_app:
            v = vname
        elif src == "version_code" and is_app:
            v = code
        elif src == "constant":
            v = spec["value"]
        elif src == "fleet_endpoint":
            services = load(os.path.join(root, ENDPOINTS))["fleet_endpoints"]["services"]
            v = next((s.get(spec["field"]) for s in services if s["id"] == spec["service"]), None)
            if v is None:
                raise Refused("BuildConfig.%s: %s declares no %s for the service %s" % (name, ENDPOINTS, spec["field"], spec["service"]))
        elif src == "fleet_configs":
            # the CONSUMING app's Configs declaration (libs/ui-nav-bars/fleet-configs.gradle), public inputs only (G6); '' with no app, as the gradle
            app_file = os.path.join(root, app, "build.json") if app else None
            if app_file and '"configs_pages"' not in open(app_file, encoding="utf-8").read():
                app_file = None
            v = fleet_configs.b64(app_file, os.path.join(root, "ab_cloud-libs-shared/libs"), os.environ.get("GITHUB_SHA") or short_sha(root),
                                  source_time(root), public_only=True)
        elif src == "lnktree_targets" and cfg is not None:
            v = base64.b64encode(json.dumps(lnktree_targets(root, cfg), separators=(",", ":")).encode()).decode()
        elif src == "lnktree_data_url" and cfg is not None:
            ui = cfg.get("ui") or {}
            base = app_urls(root).get("repo_base")
            if not (ui.get("model_repo") and ui.get("data_dir") and base):
                raise Refused("BuildConfig.%s: build.json::ui.model_repo, ui.data_dir and ui.app_urls.repo_base are required" % name)
            v = "%s%s/raw/main/%s/" % (base, ui["model_repo"], ui["data_dir"])
        elif src == "build_json" and cfg is not None:
            v = dig(cfg, spec["path"])
            if v is None and "default_path" in spec:
                v = dig(cfg, spec["default_path"])
            if v is None:
                v = spec.get("default")
            if v is None:
                raise Refused("BuildConfig.%s: build.json::%s is not declared" % (name, spec["path"]))
            enc = spec.get("encode", "string")
            if enc == "json_b64":
                v = base64.b64encode(json.dumps(v, separators=(",", ":"), ensure_ascii=True).encode()).decode()
            elif enc == "csv":
                v = ",".join(str(x) for x in v)
            else:
                v = str(v)
        else:
            raise Refused("buildconfig.json: %s has an unknown source %r" % (name, src))
        kt = types[typ]
        lit = kotlin_str(str(v)) if kt == "String" else (str(v).lower() if kt == "Boolean" else str(v) + ("L" if kt == "Long" else ""))
        fields.append((kt, name, lit))
    return ns, fields


def app_urls(root):
    return (load(os.path.join(root, "aa_cloud-superapp/build.json")).get("ui") or {}).get("app_urls") or {}


def lnktree_targets(root, cfg):
    """The targets a Lnktree app's ui.stacks entries name, resolved from the SuperApp's declarations exactly as its app/build.gradle does."""
    urls = app_urls(root)
    found = {}

    def walk(node):
        if isinstance(node, dict):
            u = node.get("url")
            if isinstance(node.get("label"), str) and isinstance(u, str) and u.startswith(("https://", "http://")):
                found.setdefault(node["label"], set()).add(u)
            node = list(node.values())
        if isinstance(node, list):
            for x in node:
                walk(x)
    walk(load(os.path.join(root, "aa_cloud-superapp/data/linktree.json")))
    sites, registry = {}, {}
    for section, entries in ((cfg.get("ui") or {}).get("stacks") or {}).items():
        for e in entries:
            if e.get("planned"):
                continue
            if e.get("site"):
                u = found.get(e["site"]) or set()
                if len(u) != 1:
                    raise Refused("build.json::ui.stacks.%s: site %r is not exactly one link of linktree.json" % (section, e["site"]))
                sites[e["site"]] = next(iter(u))
            if e.get("registry"):
                u = (urls.get("registry_sites") or {}).get(e["registry"])
                if not u:
                    raise Refused("build.json::ui.stacks.%s: registry code %r is not in ui.app_urls.registry_sites" % (section, e["registry"]))
                registry[e["registry"]] = u
    return {"sites": dict(sorted(sites.items())), "registry_sites": dict(sorted(registry.items())), "repo_base": urls.get("repo_base") or ""}


def copy_assets(root, app, cfg):
    """build.json::web.copy_assets: asset path -> a file of the repo the APK build copies into its assets (path relative to the app)."""
    out = {}
    for name, src in (web_of(cfg).get("copy_assets") or {}).items():
        if name.startswith("_"):
            continue
        p = os.path.normpath(os.path.join(app, src))
        if p.startswith("..") or not os.path.isfile(os.path.join(root, p)):
            raise Refused("web.copy_assets.%s names %s, which is not a file of this repo" % (name, p))
        out[name] = p
    return out


def lib_buildconfigs(root, dirs, app=None, cfg=None):
    """[(package, fields)] for every lib in [dirs] whose src/commonMain or src/wasmJsMain names BuildConfig (that lib's own, in its package)."""
    out = []
    for d in dirs:
        names = False
        for ss in ("commonMain", "wasmJsMain"):
            for dp, _, fn in os.walk(os.path.join(root, d, "src", ss)):
                for f in fn:
                    if f.endswith(".kt") and re.search(r"\bBuildConfig\b", code_text(open(os.path.join(dp, f), encoding="utf-8", errors="replace").read())):
                        names = True
        if names:
            out.append(buildconfig(root, app, cfg, module_dir=d))
    return out


def code_text(text):
    """Kotlin with comments and string literals blanked: what the compiler reads as names."""
    text = re.sub(r"//[^\n]*|/\*.*?\*/", " ", text, flags=re.S)
    return re.sub(r'"""(?:.|\n)*?"""|"(?:\\.|[^"\\\n])*"', '""', text)


def write_buildconfig(path, ns, fields, origin):
    with open(path, "w") as f:
        f.write("// GENERATED by 1_cicd/src/scripts/cloud-android-web-root.py from %s (#2216 S3).\npackage %s\n\nobject BuildConfig {\n" % (origin, ns))
        for kt, name, lit in fields:
            f.write("    const val %s: %s = %s\n" % (name, kt, lit))
        f.write("}\n")


# ── render ───────────────────────────────────────────────────────────────────

def referenced(root, app, typ):
    names = set()
    for d in source_dirs(root, app):
        for dp, _, fn in os.walk(os.path.join(root, d)):
            for f in fn:
                if f.endswith(".kt"):
                    names |= set(re.findall(r"\bR\.%s\.(\w+)" % typ, open(os.path.join(dp, f), encoding="utf-8", errors="replace").read()))
    return names


def app_label(root, app, res):
    """#2216 the APK's label: <application android:label> of the app module's manifest, an @string resolved from the same res/ tables the page
    gets, so the title row names the app exactly as the phone does (libs:ui-nav-bars platformAppLabel)."""
    import xml.etree.ElementTree as ET
    mf = os.path.join(root, dict(module_dirs(root, app))["app"], "src/main/AndroidManifest.xml")
    if not os.path.isfile(mf):
        return ""
    appl = ET.parse(mf).getroot().find("application")
    label = (appl.get("{http://schemas.android.com/apk/res/android}label") or "") if appl is not None else ""
    m = re.match(r"^@string/(\w+)$", label)
    if not m:
        return label
    for rns in sorted(res):
        v = res[rns]["string"].get(m.group(1))
        if v is not None:
            return v
    raise Refused("%s: the manifest's application label %s names no string of the app's res/" % (app, label))


def render(root, app, out):
    cfg = load(os.path.join(root, app, "build.json"))
    web = web_of(cfg)
    if not is_shared(cfg):
        raise Refused("%s/build.json: web.kind wasm with web.shared true is what a generated web root renders" % app)
    entry = web.get("entry") or ""
    partial = is_partial(web)
    on_web = (web.get("screens_on_web") or []) if partial else []
    if not (partial and not on_web) and not re.match(r"^[a-z][\w.]*\.[A-Z]\w*$", entry):
        raise Refused("%s/build.json: web.entry must be the fully qualified root composable (e.g. com.example.AppRoot), got %r" % (app, entry))
    bad = audit(root, app)
    if bad:
        raise Refused("\n".join(bad))
    ns, fields = buildconfig(root, app, cfg)
    res = resources(root, app, cfg)
    app_ns = namespace_of(root, dict(module_dirs(root, app))["app"]) or ns

    gen = os.path.join(out, "src/generated/kotlin")
    shutil.rmtree(out, ignore_errors=True)
    os.makedirs(gen)
    # BuildConfig of the app module, and of each lib whose shared sources name its own
    write_buildconfig(os.path.join(gen, "BuildConfig.kt"), app_ns, fields, "%s/build.json and its gradle" % app)
    for lns, lfields in lib_buildconfigs(root, [d for n, d in module_dirs(root, app) if n != "app"], app, cfg):
        if lns == app_ns:
            raise Refused("a lib's namespace %s equals the app's: two BuildConfig objects in one package" % lns)
        write_buildconfig(os.path.join(gen, "BuildConfig_%s.kt" % lns.replace(".", "_")), lns, lfields, "the gradle of the %s lib" % lns)
    # the host app's String fields, for the code that reads the host's BuildConfig by name on Android (reflection) and here from ShimHost
    with open(os.path.join(gen, "GeneratedBuildConfig.kt"), "w") as f:
        f.write("// GENERATED by 1_cicd/src/scripts/cloud-android-web-root.py (#2216 S3): the host app's BuildConfig String fields, by name.\n"
                "package com.diegonmarcos.fleet.webroot\n\nimport com.diegonmarcos.fleet.shim.ShimHost\n\n"
                "internal fun installBuildConfig() {\n    ShimHost.buildConfig.putAll(mapOf(%s))\n    ShimHost.appLabel = %s\n}\n"
                % (", ".join("%s to %s.BuildConfig.%s" % (kotlin_str(n), app_ns, n) for kt, n, _ in fields if kt == "String"),
                   kotlin_str(app_label(root, app, res))))
    # R per namespace + the table
    next_id = 0x7f000001
    ids = {}
    used_drawables = referenced(root, app, "drawable")
    table = {t: [] for t in RES_TYPES}
    for rns in sorted(res):
        with open(os.path.join(gen, "R_%s.kt" % rns.replace(".", "_")), "w") as f:
            f.write("// GENERATED by 1_cicd/src/scripts/cloud-android-web-root.py from the res/ of the %s module (#2216 S3).\npackage %s\n\n" % (rns, rns))
            f.write("@Suppress(\"ClassName\", \"ObjectPropertyName\")\nobject R {\n")
            for t in RES_TYPES:
                items = res[rns][t]
                if not items:
                    continue
                f.write("    object %s {\n" % t)
                for n in sorted(items):
                    rid = next_id; next_id += 1
                    ids[(rns, t, n)] = rid
                    f.write("        const val %s: Int = 0x%08x\n" % (n, rid))
                    table[t].append((rid, rns, n, items[n]))
                f.write("    }\n")
            f.write("}\n")
    colors_all = {}
    for rns in res:
        colors_all.update(res[rns]["color"])
    with open(os.path.join(gen, "GeneratedResources.kt"), "w") as f:
        f.write("""// GENERATED by 1_cicd/src/scripts/cloud-android-web-root.py (#2216 S3): the resource table behind the shim's stringResource / colorResource /
// painterResource / dimensionResource / pluralStringResource and Context.getString, from the real res/ files of %s and its modules.
package com.diegonmarcos.fleet.webroot

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import com.diegonmarcos.fleet.shim.Dimen
import com.diegonmarcos.fleet.shim.ResourceTable
import com.diegonmarcos.fleet.shim.ShimHost

object GeneratedResources : ResourceTable {
""" % app)
        f.write("    private val strings: Map<Int, String> = mapOf(%s)\n" % ", ".join("0x%08x to %s" % (i, kotlin_str(v)) for i, _, _, v in table["string"]))
        # #2361 libs:platform FleetRes reads by name; on a name two modules declare the app's wins, as Android's resource merge does
        by_name = lambda t: sorted(table[t], key=lambda e: e[1] == app_ns)
        f.write("    val stringsByName: Map<String, String> = mapOf(%s)\n" % ", ".join("%s to %s" % (kotlin_str(n), kotlin_str(v)) for _, _, n, v in by_name("string")))
        f.write("    val colorsByName: Map<String, Long> = mapOf(%s)\n" % ", ".join("%s to 0x%08XL" % (kotlin_str(n), v) for _, _, n, v in by_name("color")))
        f.write("    private val plurals: Map<Int, Map<String, String>> = mapOf(%s)\n" % ", ".join(
            "0x%08x to mapOf(%s)" % (i, ", ".join("%s to %s" % (kotlin_str(q), kotlin_str(t)) for q, t in v.items())) for i, _, _, v in table["plurals"]))
        f.write("    private val arrays: Map<Int, List<String>> = mapOf(%s)\n" % ", ".join("0x%08x to listOf(%s)" % (i, ", ".join(kotlin_str(x) for x in v)) for i, _, _, v in table["array"]))
        f.write("    private val colors: Map<Int, Long> = mapOf(%s)\n" % ", ".join("0x%08x to 0x%08XL" % (i, v) for i, _, _, v in table["color"]))
        f.write("    private val dimens: Map<Int, Dimen> = mapOf(%s)\n" % ", ".join("0x%08x to Dimen(%sf, %s)" % (i, v[0], kotlin_str(v[1])) for i, _, _, v in table["dimen"]))
        f.write("    private val integers: Map<Int, Int> = mapOf(%s)\n" % ", ".join("0x%08x to %d" % (i, v) for i, _, _, v in table["integer"]))
        f.write("    private val bools: Map<Int, Boolean> = mapOf(%s)\n" % ", ".join("0x%08x to %s" % (i, str(v).lower()) for i, _, _, v in table["bool"]))
        f.write("    private val raws: Map<Int, String> = mapOf(%s)\n" % ", ".join("0x%08x to %s" % (i, kotlin_str("res/raw/" + os.path.basename(v))) for i, _, _, v in table["raw"]))
        names = [(i, "%s:%s/%s" % (ns_, t, n)) for t in RES_TYPES for i, ns_, n, _ in table[t]]
        f.write("    private val names: Map<Int, String> = mapOf(%s)\n" % ", ".join("0x%08x to %s" % (i, kotlin_str(n.split("/")[-1])) for i, n in names))
        vec = []
        for i, rns, n, p in table["drawable"]:
            code = vector_code(os.path.join(root, p), colors_all) if p.endswith(".xml") else None
            if code is None and n in used_drawables:
                raise Refused("R.drawable.%s (%s) is used by a shared source but is not a vector drawable: the generated root converts <vector> XML only" % (n, p))
            if code is not None:
                vec.append((i, code))
        f.write("    private val drawables: Map<Int, () -> ImageVector> = mapOf(\n%s\n    )\n" % ",\n".join("        0x%08x to { %s }" % (i, c) for i, c in vec))
        f.write("""    private val built = HashMap<Int, ImageVector>()

    override fun string(id: Int): String? = strings[id]
    override fun plurals(id: Int): Map<String, String>? = plurals[id]
    override fun stringArray(id: Int): List<String>? = arrays[id]
    override fun color(id: Int): Long? = colors[id]
    override fun dimen(id: Int): Dimen? = dimens[id]
    override fun integer(id: Int): Int? = integers[id]
    override fun bool(id: Int): Boolean? = bools[id]
    override fun drawable(id: Int): ImageVector? = built[id] ?: drawables[id]?.invoke()?.also { built[id] = it }
    override fun raw(id: Int): ByteArray? = raws[id]?.let { ShimHost.assets[it] }
    override fun name(id: Int): String? = names[id]
}
""")
    # the host
    tpl = os.path.join(root, TEMPLATE)
    values = {"APP_DIR": app, "APP_NAME": cfg["name"], "APP_PACKAGE": app_ns, "ENTRY": entry, "DISPLAY_NAME": cfg.get("display_name") or cfg["name"],
              "CATALOG": os.path.join(root, "ab_cloud-libs-shared/web/gradle/libs.versions.toml"),
              "SOURCE_DIRS": "\n".join('            kotlin.srcDir(%s)' % kotlin_str(os.path.join(root, d)) for d in source_dirs(root, app))
                             + '\n            kotlin.srcDir("src/generated/kotlin")'}

    # #2387 the origins that may persist web secrets, from the fleet's one endpoint declaration; none declared is a mistake, not "no persistence"
    origins = ((load(os.path.join(root, ENDPOINTS))["fleet_endpoints"].get("web_secret_origins") or {}).get("origins")) or []
    if not origins or not all(str(o).startswith("https://") for o in origins):
        raise Refused("%s: fleet_endpoints.web_secret_origins.origins must list https origins" % ENDPOINTS)
    values["SECRET_ORIGINS"] = ", ".join(kotlin_str(o) for o in origins)

    values["ROOT"] = "%s(platform, startRoute())" % entry
    if partial:
        ui = cfg.get("ui") or {}
        values["ROOT"] = "PartialApp(startRoute()) { %s}" % ("page -> %s(platform, page) " % entry if on_web else "")
        values["SECTIONS"] = "\n".join("    WebSection(%s, %s, listOf(%s))," % (kotlin_str(i), kotlin_str(l), ", ".join(
            "WebPage(%s, %s)" % (kotlin_str(pi), kotlin_str(pl)) for pi, pl in pages)) for i, l, pages in screen_sections(ui))
        values["ON_WEB"] = ", ".join(kotlin_str(s) for s in on_web)
        values["DEFAULT_SECTION"] = kotlin_str(ui.get("default_section") or "")

    def fill(name, dest):
        text = open(os.path.join(tpl, name), encoding="utf-8").read()
        for k, v in values.items():
            text = text.replace("@%s@" % k, v)
        left = sorted(set(re.findall(r"@[A-Z_]+@", text)))
        if left:
            raise Refused("%s: template placeholders with no value: %s" % (name, " ".join(left)))
        os.makedirs(os.path.dirname(dest), exist_ok=True)
        open(dest, "w", encoding="utf-8").write(text)

    fill("settings.gradle.kts.in", os.path.join(out, "settings.gradle.kts"))
    fill("build.gradle.kts.in", os.path.join(out, "build.gradle.kts"))
    fill("index.html.in", os.path.join(out, "src/wasmJsMain/resources/index.html"))
    fill("Main.kt.in", os.path.join(gen, "Main.kt"))
    if partial:
        fill("Partial.kt.in", os.path.join(gen, "Partial.kt"))
    shutil.copy(os.path.join(tpl, "gradle.properties"), os.path.join(out, "gradle.properties"))
    web_shared = os.path.join(root, "ab_cloud-libs-shared/web")
    for w in ("gradlew", "gradlew.bat"):
        shutil.copy(os.path.join(web_shared, w), os.path.join(out, w))
    shutil.copytree(os.path.join(web_shared, "gradle/wrapper"), os.path.join(out, "gradle/wrapper"))
    os.chmod(os.path.join(out, "gradlew"), 0o755)
    # the document bundle: docs + assets + res/raw
    bundle = {"docs": {n: v for n, (_, v) in docs_of(root, app, cfg).items()}, "assets": {}}
    for src, rel in bundle_files(root, app):
        bundle["assets"][rel] = base64.b64encode(open(os.path.join(root, src), "rb").read()).decode()
    for rel, src in copy_assets(root, app, cfg).items():
        bundle["assets"][rel] = base64.b64encode(open(os.path.join(root, src), "rb").read()).decode()
    # web.static_assets: asset path prefixes served as files next to the page (assets/<path>), not bundled: a web page inside the app
    # (an iframe) loads them by URL, its relative imports resolving as they do under the APK's asset loader
    static = tuple(web.get("static_assets") or ())
    for rel in [r for r in bundle["assets"] if static and r.startswith(static)]:
        dst = os.path.join(out, "src/wasmJsMain/resources/assets", rel)
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        with open(dst, "wb") as f:
            f.write(base64.b64decode(bundle["assets"].pop(rel)))
    # web.fetch_assets: assets the APK build downloads rather than commits, the same public file into the page (name -> https url)
    for name, url in (web.get("fetch_assets") or {}).items():
        if name.startswith("_") or name in bundle["assets"]:
            continue
        if not url.startswith("https://github.com/"):
            raise Refused("web.fetch_assets.%s: %r is not a public GitHub release URL" % (name, url))
        from cloud_ci_fetch import ci_fetch   # #2450 the one retried fetch
        bundle["assets"][name] = base64.b64encode(ci_fetch(url)).decode()
    for _, _, _, p in table["raw"]:
        bundle["assets"]["res/raw/" + os.path.basename(p)] = base64.b64encode(open(os.path.join(root, p), "rb").read()).decode()
    files = os.path.join(out, "src/generated/composeResources/files")
    os.makedirs(files)
    json.dump(bundle, open(os.path.join(files, "app-bundle.json"), "w"), separators=(",", ":"), sort_keys=True)
    # #2216 the fallback font the host preloads before AppRoot draws (Main.kt.in FleetFonts): the symbols Android draws through its system fallback
    if "FALLBACK_FONT" in open(os.path.join(tpl, "Main.kt.in"), encoding="utf-8").read():
        fonts = sorted(glob.glob(os.path.join(tpl, "fonts", "*.ttf")))
        if len(fonts) != 1:
            raise Refused("Main.kt.in preloads the fallback font: %s/fonts must hold exactly one .ttf (found %d)" % (TEMPLATE, len(fonts)))
        shutil.copy(fonts[0], os.path.join(files, "fleet-fallback-symbols.ttf"))
    print("web root for %s: %d source dir(s), %d resource(s) in %d namespace(s), %d BuildConfig field(s), %d asset(s), %d document(s) -> %s" % (
        app, len(source_dirs(root, app)), sum(len(v) for v in table.values()), len(res), len(fields), len(bundle["assets"]), len(bundle["docs"]), out))


def libgen(root, out, lib_dirs):
    """R per lib namespace, the resource table (FleetUiResources, installed by nobody: the shells' hosts never draw a moved page) and each lib's
    BuildConfig, for fleet-ui: a wasm build that compiles shared libs' sources without an app. The same generators as render, so the two agree."""
    shutil.rmtree(out, ignore_errors=True)
    os.makedirs(out)
    res = {}
    for d in lib_dirs:
        rdir = os.path.join(root, d, "src", "main", "res")
        if not os.path.isdir(rdir):
            continue
        ns = namespace_of(root, d)
        if not ns:
            raise Refused("%s has res/ but its gradle declares no namespace" % d)
        vals = res.setdefault(ns, {t: {} for t in RES_TYPES})
        for t, m in read_values(rdir, d).items():
            vals[t].update(m)
    next_id = 0x7f000001
    strings = []
    for rns in sorted(res):
        with open(os.path.join(out, "R_%s.kt" % rns.replace(".", "_")), "w") as f:
            f.write("// GENERATED by 1_cicd/src/scripts/cloud-android-web-root.py libgen from the res/ of the %s lib (#2216 S3).\npackage %s\n\n" % (rns, rns))
            f.write("@Suppress(\"ClassName\", \"ObjectPropertyName\")\nobject R {\n")
            for t in ("string", "plurals", "array", "color", "dimen", "integer", "bool"):
                items = res[rns][t]
                if not items:
                    continue
                f.write("    object %s {\n" % t)
                for n in sorted(items):
                    f.write("        const val %s: Int = 0x%08x\n" % (n, next_id))
                    if t == "string":
                        strings.append((next_id, items[n]))
                    next_id += 1
                f.write("    }\n")
            f.write("}\n")
    with open(os.path.join(out, "FleetUiResources.kt"), "w") as f:
        f.write("// GENERATED by 1_cicd/src/scripts/cloud-android-web-root.py libgen (#2216 S3): the strings of the libs fleet-ui compiles.\n"
                "package com.diegonmarcos.fleet.web\n\n"
                "import androidx.compose.ui.graphics.vector.ImageVector\nimport com.diegonmarcos.fleet.shim.Dimen\nimport com.diegonmarcos.fleet.shim.ResourceTable\n\n"
                "object FleetUiResources : ResourceTable {\n    private val strings: Map<Int, String> = mapOf(%s)\n"
                "    override fun string(id: Int): String? = strings[id]\n    override fun plurals(id: Int): Map<String, String>? = null\n"
                "    override fun stringArray(id: Int): List<String>? = null\n    override fun color(id: Int): Long? = null\n    override fun dimen(id: Int): Dimen? = null\n"
                "    override fun integer(id: Int): Int? = null\n    override fun bool(id: Int): Boolean? = null\n    override fun drawable(id: Int): ImageVector? = null\n"
                "    override fun raw(id: Int): ByteArray? = null\n    override fun name(id: Int): String? = null\n}\n"
                % ", ".join("0x%08x to %s" % (i, kotlin_str(v)) for i, v in strings))
    for lns, lfields in lib_buildconfigs(root, lib_dirs):
        write_buildconfig(os.path.join(out, "BuildConfig_%s.kt" % lns.replace(".", "_")), lns, lfields, "the gradle of the %s lib (no consuming app)" % lns)
    print("libgen: %d lib(s), %d namespace(s) with res -> %s" % (len(lib_dirs), len(res), out))


def inputs(root, app):
    """The repo paths the wasm of a shared app is built from: the publish gate hashes them, the ship workflow watches them."""
    cfg = load(os.path.join(root, app, "build.json"))
    out = {os.path.join(app, "build.json"), "ab_cloud-libs-shared/web", "1_cicd/src/scripts/cloud-android-web-root.py",
           "1_cicd/src/cicd/_ship-wasm.yml", "1_cicd/src/data/version-floor.json"}
    for name, d in module_dirs(root, app):
        for sub in ("src/commonMain", "src/wasmJsMain", "src/main/res", "src/main/assets", "src/debug/assets"):
            if os.path.isdir(os.path.join(root, d, sub)):
                out.add(os.path.join(d, sub))
        if name == "app":
            for g in ("build.gradle", "build.gradle.kts"):
                if os.path.isfile(os.path.join(root, d, g)):
                    out.add(os.path.join(d, g))
    for n, (src, _) in docs_of(root, app, cfg).items():
        out.add(src)
    out.update(copy_assets(root, app, cfg).values())
    fields = re.findall(r"""buildConfigField\s*\(?\s*['"]\w+['"]\s*,\s*['"](\w+)['"]""",
                        "".join(open(p, encoding="utf-8").read() for p in glob.glob(os.path.join(root, app, "app/build.gradle*"))))
    catalogue = load(os.path.join(root, TEMPLATE, "buildconfig.json"))["fields"]
    if any((catalogue.get(f) or {}).get("from", "").startswith("lnktree_") for f in fields):
        out.update({"aa_cloud-superapp/build.json", "aa_cloud-superapp/data/linktree.json"})
    tests = ((cfg.get("tests") or {}).get("shell") or {}).get("dir")
    if tests and os.path.isdir(os.path.join(root, app, tests)):
        out.add(os.path.join(app, tests))
    fixtures = os.path.join(app, "test", "fixtures")
    if os.path.isdir(os.path.join(root, fixtures)):
        out.add(fixtures)
    return sorted(out)


def shared_apps(root):
    out = []
    for bj in sorted(glob.glob(os.path.join(root, "*", "build.json"))):
        try:
            if is_shared(load(bj)):
                out.append(os.path.basename(os.path.dirname(bj)))
        except (ValueError, OSError):
            continue
    return out


def main(argv):
    root = repo_root()
    if not argv or argv[0] not in ("render", "inputs", "audit", "libgen"):
        print(__doc__); return 2
    try:
        if argv[0] == "render" and len(argv) == 3:
            render(root, argv[1].rstrip("/"), os.path.abspath(argv[2]))
            return 0
        if argv[0] == "libgen" and len(argv) >= 2:
            libgen(root, os.path.abspath(argv[1]), [os.path.relpath(os.path.abspath(d), root) if os.path.isabs(d) else d.rstrip("/") for d in argv[2:]])
            return 0
        if argv[0] == "inputs" and len(argv) == 2:
            print("\n".join(inputs(root, argv[1].rstrip("/"))))
            return 0
        if argv[0] == "audit":
            apps = [a.rstrip("/") for a in argv[1:]] or shared_apps(root)
            bad = []
            for a in apps:
                bad += ["%s: %s" % (a, b) for b in audit(root, a)]
            for b in bad:
                print("FAIL " + b)
            print("web privacy (G6): %d shared app(s), %d private input(s)" % (len(apps), len(bad)))
            return 1 if bad else 0
    except Refused as e:
        print("cloud-android-web-root: REFUSED\n" + str(e), file=sys.stderr)
        return 1
    print(__doc__); return 2


if __name__ == "__main__":
    sys.dont_write_bytecode = True
    sys.exit(main(sys.argv[1:]))
