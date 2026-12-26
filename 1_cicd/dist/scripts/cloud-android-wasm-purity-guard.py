# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-wasm-purity-guard.py ───
#!/usr/bin/env python3
"""cloud-android-wasm-purity-guard -- #876: the code that compiles to Kotlin/Wasm stays free of Android,
and the amount of it only goes up.

The web pages (ab_cloud-libs-shared/web -> <app>/web, Compose Multiplatform on wasmJs) compile the
pure-Compose sources of the shared libs from <lib>/src/commonMain/kotlin. That directory is also added
to the lib's Android source set (`android.sourceSets.main.kotlin.srcDirs += 'src/commonMain/kotlin'`),
so one file serves both targets -- which only works while it names nothing Android.

Every input is 1_cicd/src/data/wasm-migration.json (forbidden patterns, baselines). Checks:
  W1  no forbidden reference in any commonMain source or web-root source (comments and string
      literals are not code: a KDoc that says `android.util.Log` is fine)
      #2216 S3 (T2 moves unchanged): in a LIB's src/commonMain three names are what every wasm root provides, so they are not forbidden there:
        - `import X` of a name the android-shim declares (wasm-migration.json::shim_allowed, its cap; any other android.* / java.* / org.json
          name, and every fully qualified use, stays forbidden: a device API goes behind a platform twin)
        - `R.<type>` when the lib has src/main/res (the generated root, and fleet-ui's libgen, write that lib's R from it)
        - `BuildConfig` when the file imports the lib's OWN <namespace>.BuildConfig and every buildConfigField of the lib's gradle is derived by
          ab_cloud-libs-shared/web/web-root/buildconfig.json (the generator writes the lib's BuildConfig from the same inputs)
  W2  RATCHET: the non-blank Kotlin lines under each lib's src/commonMain, in total and per lib,
      equal the baseline. Fewer = code moved back to Android only (a regression); more = progress
      that must be written into the baseline in the same commit, so it cannot slide back.
      A lib with commonMain and no entry has an implicit baseline of 0.
  W3  a lib with src/commonMain is compiled by the web root: named in
      ab_cloud-libs-shared/web/web.json::libs (and every web.libs entry has a commonMain), or (#2216) compiled by every
      generated web root (1_cicd/src/scripts/cloud-android-web-root.py ALWAYS: libs:platform), by a shared app's module map, or (#2367) by the
      wasm foundation root's ai-libs module
#2216: the android-shim (ab_cloud-libs-shared/web/android-shim) DEFINES the browser side of android.* / org.json / java.* names, and the
web-root fixture (ab_cloud-libs-shared/web/web-root/fixture) is app source that names them, so W1 does not read either (their cap is
wasm-migration.json::shim_allowed, cloud-android-web-parity-guard.py S1).
  W4  the lib's Android build.gradle adds src/commonMain/kotlin to its main source set (otherwise
      the Android build silently stops compiling the file)

#2216 step 6: an APP whose web build compiles part of its own sources (wasm-migration.json::baseline.apps) is held the same way over
<app>/app/src/commonMain: W1 with no allowance (no shim, no R, no BuildConfig; #2361 the package of the app's own namespace and libs:platform
pass), W2 its own only-goes-up line count, W3 its web build compiles the directory or (#2361) build.json::web.shared has the generated root do it, W4 app/build.gradle adds it to the APK's sources, W5 the web build names no file of app/src/main. It succeeds the hand-kept list of data/web_shared.json.

#2350: an app's plain-JVM MODULE that holds shared logic (wasm-migration.json::baseline.modules, "<app>/<module>") is held the same way over its
src/commonMain: W1 (the forbidden patterns, java.* and Math. too; only a shim_allowed import passes), W2 its own only-goes-up line count, W3 the
app's build.json::modules declares it (what a generated web root compiles), W4 its build.gradle adds the directory.

USAGE  cloud-android-wasm-purity-guard.py [ROOT]      (default: the repository root)
EXIT   0 pure and ratcheted - 1 failure(s)
"""
import json, os, re, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
sys.dont_write_bytecode = True
import cloud_android_app_families as families  # noqa: E402  (#1335: the declared app families)

DATA = "1_cicd/src/data/wasm-migration.json"
LIBS = "ab_cloud-libs-shared/libs"
SHARED_BUILD = "ab_cloud-libs-shared/web/web.json"
FOUNDATION = "ab_cloud-libs-shared/web/ai-libs/build.gradle.kts"
GRADLE_LINE = re.compile(r"sourceSets\.main\.kotlin\.srcDirs\s*\+=\s*['\"]src/commonMain/kotlin['\"]")
KMP_LINE = re.compile(r"""^apply plugin: ['"]org\.jetbrains\.kotlin\.multiplatform['"]""", re.M)
KTS_LINE = re.compile(r"""^\s*sourceSets\["main"\]\.kotlin\.directories\.add\("src/commonMain/kotlin"\)""", re.M)
KTS_SRCDIR_LINE = re.compile(r"""^\s*sourceSets(?:\.main\s*\{\s*kotlin|\.getByName\("main"\)\.kotlin)\.srcDir\("src/commonMain/kotlin"\)""", re.M)
COMMENT = re.compile(r"//[^\n]*|/\*.*?\*/", re.S)
STRING = re.compile(r'"""(?:.|\n)*?"""|"(?:\\.|[^"\\\n])*"')


def code(text):
    """Comments and string literals blanked (newlines kept), so only code is judged."""
    blank = lambda m: re.sub(r"[^\n]", " ", m.group(0))
    return STRING.sub(lambda m: '""', COMMENT.sub(blank, text))


def kotlin_files(base):
    for d, dirs, files in os.walk(base):
        dirs[:] = [x for x in dirs if x not in ("build", ".gradle", ".kotlin", "node_modules")]
        for f in sorted(files):
            if f.endswith(".kt"):
                yield os.path.join(d, f)


def lines_of(path):
    return sum(1 for l in open(path, encoding="utf-8", errors="replace") if l.strip())


# #2216 step 6: what the deleted web-shared-guard forbade in a file the wasm shares (its H2), still forbidden in an app's commonMain, pattern for pattern
def app_forbidden(namespace):
    """#2361 the pattern of one app: its OWN package (the app gradle's namespace) and the shared commonMain libs pass; its R, every other app's
    package and every other fleet lib do not. No namespace found = no package of its own passes."""
    own = re.escape(namespace.removeprefix("com.diegonmarcos.")) + r"\." if namespace else r"(?!)"
    own_r = re.escape(namespace) + r"\.R$|" if namespace else ""
    return re.compile(
        r"^import (android\.|androidx\.(?!compose)|java\.|javax\.|org\.json|dalvik|" + own_r +
        r"com\.diegonmarcos\.(?!" + own + r")(?!fleet\.platform\.)(?!superapp\.(?:uikit|bottomnav|updater\.report|fleetxray|navbartop[12]|themebg|uiicons|graphview)))"
        r"|androidx\.compose\.ui\.res|\bjava\.[a-z]|\bjavax\.[a-z]|\.java\b|\bMath\.|\bBuildConfig\b|\bR\.(?:string|drawable|id|color|raw|plurals|array)\b|\bContext\b|\bLog\.|\bSystem\.|\.format\(|\bLocale\b|@Volatile|\bVolatile\b|@JvmStatic|@JvmField|@JvmOverloads|@Throws", re.M)


def web_shared(root, app):
    """#2361 build.json::web.shared: the generated web root compiles <app>/app/src/commonMain itself, there is no <app>/web to name it."""
    p = os.path.join(root, app, "build.json")
    web = json.load(open(p)).get("web") if os.path.isfile(p) else None
    return isinstance(web, dict) and web.get("kind") == "wasm" and web.get("shared") is True


# The ONLY lines APP_FORBIDDEN may pass (Fable-delegated approval, not the owner's own). wasm-migration.json::app_exempt names the ones still in use
# with why; an entry outside this set is red, and so is one that no longer matches: the list only ever shrinks.
APP_EXEMPT = {
    # FALSE POSITIVE: the lib is genuinely commonMain (libs/ui-nav-bars/src/commonMain/.../navbarbottom/NavBarBottom.kt)
    ("ac_cloud-c3/app/src/commonMain/kotlin/com/diegonmarcos/cloudc3/C3BottomNav.kt", "import com.diegonmarcos.superapp.navbarbottom.NavBarBottom"),
    # REAL DEBT, ticket #2267: compiles on wasm only through the android-shim Resources.kt and takes an Int iconRes
    ("ac_cloud-c3/app/src/commonMain/kotlin/com/diegonmarcos/cloudc3/cloud/IndexTiles.kt", "import androidx.compose.ui.res.painterResource"),
}
W1_EXEMPT = ("ab_cloud-libs-shared/web/android-shim", "ab_cloud-libs-shared/web/web-root")
BUILDCONFIG_CATALOGUE = "ab_cloud-libs-shared/web/web-root/buildconfig.json"
NAMESPACE = re.compile(r"""^\s*namespace\s*(?:=\s*)?['"]([\w.]+)['"]""", re.M)
BC_FIELD = re.compile(r"""buildConfigField\s*\(?\s*['"]\w+['"]\s*,\s*['"](\w+)['"]""")


def lib_allowances(root, lib, shim):
    """(allowed import names, R allowed, own BuildConfig import or None) of a lib's src/commonMain (#2216 S3)."""
    d = os.path.join(root, LIBS, lib)
    g = os.path.join(d, "build.gradle")
    text = open(g, encoding="utf-8").read() if os.path.isfile(g) else ""
    text_nc = re.sub(r"(?m)^\s*//.*$", "", text)
    ns = NAMESPACE.search(text_nc)
    bc = None
    if ns:
        cat = {}
        cp = os.path.join(root, BUILDCONFIG_CATALOGUE)
        if os.path.isfile(cp):
            cat = json.load(open(cp)).get("fields") or {}
        if all(f in cat for f in BC_FIELD.findall(text_nc)):
            bc = ns.group(1) + ".BuildConfig"
    return shim, any(os.path.isdir(os.path.join(d, "src", s, "res")) for s in ("main", "androidMain")), bc


def generated_root_libs(root):
    """#2216 the libs a generated web root compiles without web.json: ALWAYS (libs:platform) and every module of a shared app's map."""
    import importlib.util
    spec = importlib.util.spec_from_file_location("web_root", os.path.join(root, "1_cicd/src/scripts/cloud-android-web-root.py"))
    if spec is None or not os.path.isfile(spec.origin):
        return set()
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)
    out = {os.path.basename(d) for d in m.ALWAYS}
    for app in m.shared_apps(root):
        out |= {os.path.basename(d) for _, d in m.module_dirs(root, app) if d.startswith(LIBS + "/")}
    return out


def foundation_libs(root):
    """#2367 the libs the wasm foundation root compiles and tests (web/ai-libs, run by wasm-platform-compile.yml)."""
    p = os.path.join(root, FOUNDATION)
    if not os.path.isfile(p):
        return set()
    m = re.search(r"listOf\(([^)]*)\)\.forEach \{ lib ->", open(p, encoding="utf-8").read())
    return set(re.findall(r'"([\w-]+)"', m.group(1))) if m else set()


def web_roots(root):
    """Every directory whose Kotlin is wasm-only code: the shared web root and each <app>/web."""
    out = []
    shared = os.path.join(root, "ab_cloud-libs-shared/web")
    if os.path.isdir(shared):
        out.append(shared)
    for d in sorted(os.listdir(root)):
        w = os.path.join(root, d, "web")
        if re.match(r"^" + families.prefix_class(root), d) and os.path.isdir(w) and os.path.isfile(os.path.join(w, "settings.gradle.kts")):
            out.append(w)
    return out


def main(root):
    plan = json.load(open(os.path.join(root, DATA)))
    forbidden = [(k, re.compile(v)) for k, v in plan["forbidden"].items()]
    baseline = plan.get("baseline", {}).get("libs", {})
    fails = []

    def fail(rule, msg):
        fails.append("FAIL %s %s" % (rule, msg))

    scan = {}   # lib -> commonMain dir
    libs_dir = os.path.join(root, LIBS)
    for lib in sorted(os.listdir(libs_dir)):
        cm = os.path.join(libs_dir, lib, "src/commonMain")
        if os.path.isdir(cm):
            scan[lib] = cm

    roots = [(os.path.relpath(p, root), p) for p in scan.values()]
    for w in web_roots(root):
        roots.append((os.path.relpath(w, root), w))
    app_baseline = plan.get("baseline", {}).get("apps", {})
    apps = {a: os.path.join(root, a, "app/src/commonMain") for a in app_baseline}
    for app, cm in sorted(apps.items()):
        if os.path.isdir(cm):
            roots.append((os.path.relpath(cm, root), cm))
    shim = set(plan.get("shim_allowed") or [])
    lib_of = {os.path.relpath(cm, root): lib for lib, cm in scan.items()}
    for label, base in roots:
        allow = lib_allowances(root, lib_of[label], shim) if label in lib_of else None
        for f in kotlin_files(base):
            if os.path.relpath(f, root).startswith(W1_EXEMPT):
                continue
            body = code(open(f, encoding="utf-8", errors="replace").read())
            own_bc = bool(allow and allow[2] and re.search(r"^import %s$" % re.escape(allow[2]), body, re.M))
            for n, line in enumerate(body.split("\n"), 1):
                if allow:
                    imp = re.match(r"^\s*import\s+([\w.]+)\s*$", line)
                    if imp and imp.group(1) in allow[0]:
                        continue
                    if own_bc and imp and imp.group(1) == allow[2]:
                        continue
                for name, rx in forbidden:
                    if not rx.search(line):
                        continue
                    if allow and name == "R.<resource>" and allow[1] and not re.search(r"\bandroid\.R\.", line):
                        continue
                    if allow and name == "BuildConfig" and own_bc:
                        continue
                    fail("W1", "%s:%d references %s -- wasm code cannot name Android" % (os.path.relpath(f, root), n, name))

    total = 0
    for lib, cm in sorted(scan.items()):
        n = sum(lines_of(f) for f in kotlin_files(cm))
        total += n
        want = baseline.get(lib, 0)
        if n < want:
            fail("W2", "%s: %d commonMain lines, baseline %d -- code left commonMain; the ratchet only goes up" % (lib, n, want))
        elif n > want:
            fail("W2", "%s: %d commonMain lines, baseline %d -- raise baseline.libs.%s to %d in %s (progress is written down in the commit that makes it)" % (lib, n, want, lib, n, DATA))
    for lib, want in sorted(baseline.items()):
        if lib not in scan and want:
            fail("W2", "%s: baseline %d but src/commonMain is gone -- the ratchet only goes up" % (lib, want))
    want_total = plan.get("baseline", {}).get("total")
    if want_total is not None and want_total != total:
        fail("W2", "total commonMain lines are %d, baseline.total %d -- the per-lib baselines and the total move together in %s" % (total, want_total, DATA))

    exempt = [(e["file"], e["line"]) for e in plan.get("app_exempt", [])]
    for e in exempt:
        if e not in APP_EXEMPT:
            fail("W1", "app_exempt entry (%s: %s) is not one of the approved two -- the list only shrinks" % e)
    for app, want in sorted(app_baseline.items()):
        n = sum(lines_of(f) for f in kotlin_files(apps[app]))
        if n < want:
            fail("W2", "%s: %d app commonMain lines, baseline %d -- code left commonMain; the ratchet only goes up" % (app, n, want))
        elif n > want:
            fail("W2", "%s: %d app commonMain lines, baseline %d -- raise baseline.apps.%s to %d in %s (progress is written down in the commit that makes it)" % (app, n, want, app, n, DATA))
        g = os.path.join(root, app, "app/build.gradle")
        if os.path.isfile(g + ".kts"):  # #2356 a Kotlin DSL app (AGP source directory sets)
            g, line = g + ".kts", KTS_LINE
        else:
            line = GRADLE_LINE
        if not os.path.isfile(g) or not line.search(open(g, encoding="utf-8").read()):
            fail("W4", "%s/app/build.gradle does not add src/commonMain/kotlin to android.sourceSets.main.kotlin.srcDirs" % app)
        w = os.path.join(root, app, "web/build.gradle.kts")
        web_gradle = open(w, encoding="utf-8").read() if os.path.isfile(w) else ""
        if not web_shared(root, app) and '"../app/src/commonMain/kotlin"' not in web_gradle:
            fail("W3", "%s/web/build.gradle.kts does not compile ../app/src/commonMain/kotlin and build.json::web.shared is not true -- the wasm build would never compile it" % app)
        # W5 (the deleted guard's H4): the web build takes the app's Kotlin from commonMain only, never a file of src/main
        main_src = os.path.join(root, app, "app/src/main/java")
        for f in kotlin_files(main_src):
            rel = os.path.relpath(f, main_src)
            for name in (rel, os.path.basename(rel)):
                if re.search(r'["/]' + re.escape(name) + r'"', web_gradle):
                    fail("W5", "%s/web/build.gradle.kts names %s of app/src/main -- the wasm shares commonMain only" % (app, rel))
                    break
        if "app/src/main/java" in web_gradle or "app/src/main/kotlin" in web_gradle:
            fail("W5", "%s/web/build.gradle.kts compiles from app/src/main -- the wasm shares commonMain only" % app)
        gradle_text = open(g, encoding="utf-8").read() if os.path.isfile(g) else ""
        ns = NAMESPACE.search(gradle_text)
        forbidden_here = app_forbidden(ns.group(1) if ns else None)
        for f in kotlin_files(apps[app]):
            body = code(open(f, encoding="utf-8", errors="replace").read())
            rel = os.path.relpath(f, root)
            for m in forbidden_here.finditer(body):
                line = body[body.rfind("\n", 0, m.start()) + 1:].split("\n", 1)[0].strip()
                if (rel, line) in exempt:
                    exempt.remove((rel, line))   # one entry passes one line, once
                    continue
                fail("W1", "%s is not wasm-pure: %s" % (rel, m.group(0).strip()[:50]))
                break
    for rel, line in exempt:
        fail("W1", "stale app_exempt entry (%s: %s) -- delete it from %s: the list only shrinks" % (rel, line, DATA))

    jvm_only = re.compile(r"\bjava\.[a-z]|\bjavax\.[a-z]|\bMath\.")
    for mod, want in sorted((plan.get("baseline", {}).get("modules") or {}).items()):
        cm = os.path.join(root, mod, "src/commonMain")
        files = list(kotlin_files(cm))
        n = sum(lines_of(f) for f in files)
        if n < want:
            fail("W2", "%s: %d module commonMain lines, baseline %d -- code left commonMain; the ratchet only goes up" % (mod, n, want))
        elif n > want:
            fail("W2", "%s: %d module commonMain lines, baseline %d -- raise baseline.modules.%s to %d in %s (progress is written down in the commit that makes it)" % (mod, n, want, mod, n, DATA))
        app, name = mod.split("/", 1)
        bj = os.path.join(root, app, "build.json")
        # a module's directory is its `dir`, or its Gradle path (cloud-android-web-root.py::module_dirs): Cloud Search's :search-core is core/
        dirs = [(s or {}).get("dir") or k.replace(":", "/") for k, s in ((json.load(open(bj)).get("modules") or {}) if os.path.isfile(bj) else {}).items() if not k.startswith("_")]
        if name not in dirs:
            fail("W3", "%s is not in %s/build.json::modules -- the wasm build would never compile it" % (mod, app))
        g, line_rx = os.path.join(root, mod, "build.gradle"), GRADLE_LINE
        if os.path.isfile(g + ".kts"):  # #2355 a Kotlin DSL module (Cloud Mail's app and core modules)
            g, line_rx = g + ".kts", KTS_SRCDIR_LINE
        text = open(g, encoding="utf-8").read() if os.path.isfile(g) else ""
        if not line_rx.search(text) and not (g.endswith(".kts") and KTS_LINE.search(text)):  # an Android .kts module uses the apps' AGP 9 line
            fail("W4", "%s/build.gradle does not add src/commonMain/kotlin to sourceSets.main.kotlin.srcDirs" % mod)
        for f in files:
            for i, line in enumerate(code(open(f, encoding="utf-8", errors="replace").read()).split("\n"), 1):
                imp = re.match(r"^\s*import\s+([\w.]+)\s*$", line)
                if imp and imp.group(1) in shim:
                    continue
                if jvm_only.search(line) or any(rx.search(line) for _, rx in forbidden):
                    fail("W1", "%s:%d is not wasm-pure: %s" % (os.path.relpath(f, root), i, line.strip()[:50]))

    web = json.load(open(os.path.join(root, SHARED_BUILD))).get("libs") or []
    generated = generated_root_libs(root) | foundation_libs(root)
    for lib in sorted(scan):
        if lib not in web and lib not in generated:
            fail("W3", "%s has src/commonMain but is not in %s::libs -- the wasm build would never compile it" % (lib, SHARED_BUILD))
    for lib in web:
        if lib not in scan:
            fail("W3", "%s::libs names %s, which has no src/commonMain" % (SHARED_BUILD, lib))

    for lib in sorted(scan):
        g = os.path.join(libs_dir, lib, "build.gradle")
        text = open(g, encoding="utf-8").read() if os.path.isfile(g) else ""
        if not GRADLE_LINE.search(text) and not KMP_LINE.search(text):   # #2463 a multiplatform lib has commonMain as its own source set
            fail("W4", "%s/build.gradle does not add src/commonMain/kotlin to android.sourceSets.main.kotlin.srcDirs" % lib)

    print("wasm purity: %d lib(s) with commonMain, %d line(s); %d web root(s); %d forbidden pattern(s)" % (len(scan), total, len(web_roots(root)), len(forbidden)))
    for f in fails:
        print(f)
    print("wasm purity: %s" % ("HELD" if not fails else "%d failure(s)" % len(fails)))
    return 1 if fails else 0


if __name__ == "__main__":
    sys.dont_write_bytecode = True
    r = sys.argv[1] if len(sys.argv) > 1 else os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../.."))
    sys.exit(main(r))
