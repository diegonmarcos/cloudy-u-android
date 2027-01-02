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
      In a LIB's src/commonMain three debts of the deleted web bridge (#2463) stay allowed, each capped so it only shrinks:
        - `import X` of a name in wasm-migration.json::shim_allowed (any other android.* / java.* / org.json name, and every fully qualified
          use, stays forbidden: a device API goes behind a platform twin)
        - `R.<type>` when the lib has src/main/res
        - `BuildConfig` when the file imports the own BuildConfig of a lib in BUILDCONFIG_DEBT
  W2  RATCHET: the non-blank Kotlin lines under each lib's src/commonMain, in total and per lib,
      equal the baseline. Fewer = code moved back to Android only (a regression); more = progress
      that must be written into the baseline in the same commit, so it cannot slide back.
      A lib with commonMain and no entry has an implicit baseline of 0.
  W3  where a shared web root is declared (ab_cloud-libs-shared/web/web.json), a lib with src/commonMain is named in its libs or compiled by the
      wasm foundation's ai-libs module (and every entry has a commonMain). No web root declared is a clean state (#2463).
  W4  the lib's Android build.gradle adds src/commonMain/kotlin to its main source set (otherwise
      the Android build silently stops compiling the file)

#2216 step 6: an APP whose web build compiles part of its own sources (wasm-migration.json::baseline.apps) is held the same way over
<app>/app/src/commonMain: W1 with no allowance (no shim, no R, no BuildConfig; #2361 the package of the app's own namespace and libs:platform
pass), W2 its own only-goes-up line count, W3 a web root it declares compiles the directory, W4 app/build.gradle adds it to the APK's sources (or applies fleet.kmp.app, #2463), W5 the web build names no file of app/src/main, W6 no hand-written HTML page ships beyond the shrink-only handmade list. It succeeds the hand-kept list of data/web_shared.json.

#2350: an app's plain-JVM MODULE that holds shared logic (wasm-migration.json::baseline.modules, "<app>/<module>") is held the same way over its
src/commonMain: W1 (the forbidden patterns, java.* and Math. too; only a shim_allowed import passes), W2 its own only-goes-up line count, W3 the
app's build.json::modules declares it , W4 its build.gradle adds the directory (or applies fleet.kmp.lib, #2463; build-logic itself is then held too).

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
# #2463 a module on a fleet convention plugin has commonMain as its own source set; only as good as the plugin, so build-logic is verified too (below)
BUILD_LOGIC = "ab_cloud-libs-shared/build-logic"
BUILD_LOGIC_HOLDS = (
    ("build.gradle", r"""\bid\s*=\s*['"]fleet\.kmp\.app['"]\s*;\s*implementationClass\s*=\s*['"]fleet\.KmpAppPlugin['"]""", "no longer maps fleet.kmp.app to fleet.KmpAppPlugin"),
    ("build.gradle", r"""\bid\s*=\s*['"]fleet\.kmp\.lib['"]\s*;\s*implementationClass\s*=\s*['"]fleet\.KmpLibPlugin['"]""", "no longer maps fleet.kmp.lib to fleet.KmpLibPlugin"),
    ("src/main/groovy/fleet/Kmp.groovy", r"""pluginManager\.apply\(['"]org\.jetbrains\.kotlin\.multiplatform['"]\)""", "no longer applies org.jetbrains.kotlin.multiplatform"),
    ("src/main/groovy/fleet/KmpAppPlugin.groovy", r"\bandroidTarget\(\)", "no longer calls androidTarget()"),
)


HANDMADE = re.compile(r"^a[abcd]_[^/]+/(.+/)?(src/main/assets|data/web|data/assets)/")   # #2539 where a hand-written page ships


def fleet_plugin(text, plugin):
    """Does this gradle file apply the fleet convention plugin (an `id` line of its plugins block, Groovy or Kotlin DSL, not `apply false`)?"""
    text = COMMENT.sub(lambda m: re.sub(r"[^\n]", " ", m.group(0)), text)
    line = re.compile(r"""^\s*id(?: |\()['"]%s['"]""" % re.escape(plugin))
    return any(line.match(l) and not re.search(r"apply(?: |\s*\(\s*)false", l) for l in text.split("\n"))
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
        r"com\.diegonmarcos\.(?!" + own + r")(?!fleet\.platform\.)(?!cloudsearch\.core\.)(?!superapp\.(?:uikit|vcard|bottomnav|updater\.report|fleetxray|navbartop[12]|themebg|uiicons|graphview|homegrid|navbarbottom|fleetconfigs|cgc\.|cad\.|contacts\.|news\.core\.|appstore\.|ops\.charts\.|chat\.json\.|ai\.|notificationcenter\.AiUsageModel$|chat\.(?:MattermostPoll|MattermostPolls|FeedException|C3BotFeedApi|C3BotFeedJson|FeedItem|FeedFile|FeedReactor|FeedVersion)$)))"
        r"|androidx\.compose\.ui\.res|\bjava\.[a-z]|\bjavax\.[a-z]|\.java\b|\bMath\.|\bBuildConfig\b|\bR\.(?:string|drawable|id|color|raw|plurals|array)\b|\bContext\b|\bLog\.|\bSystem\.|\.format\(|\bLocale\b|@Volatile|\bVolatile\b|@JvmStatic|@JvmField|@JvmOverloads|@Throws", re.M)


# The ONLY lines APP_FORBIDDEN may pass (Fable-delegated approval, not the owner's own). wasm-migration.json::app_exempt names the ones still in use
# with why; an entry outside this set is red, and so is one that no longer matches: the list only ever shrinks.
APP_EXEMPT = set()
# #2463 the libs whose commonMain still imports their OWN BuildConfig (a generated source replaces it in their Kotlin Multiplatform module); only shrinks, now empty
BUILDCONFIG_DEBT = set()
# what is left of the android-shim DEFINES android.* / java.* / org.json names for the wasm tests that still need it (#2463): W1 does not read it
W1_EXEMPT = ("ab_cloud-libs-shared/web/android-shim",)
NAMESPACE = re.compile(r"""^\s*namespace\s*(?:=\s*)?['"]([\w.]+)['"]""", re.M)


def lib_allowances(root, lib, shim):
    """(allowed import names, R allowed, own BuildConfig import or None) of a lib's src/commonMain (#2216 S3)."""
    d = os.path.join(root, LIBS, lib)
    g = os.path.join(d, "build.gradle")
    text = open(g, encoding="utf-8").read() if os.path.isfile(g) else ""
    text_nc = re.sub(r"(?m)^\s*//.*$", "", text)
    ns = NAMESPACE.search(text_nc)
    bc = ns.group(1) + ".BuildConfig" if ns and lib in BUILDCONFIG_DEBT else None
    return shim, any(os.path.isdir(os.path.join(d, "src", s, "res")) for s in ("main", "androidMain")), bc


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


def handmade_pages(root):
    """#2539 W6: the hand-written HTML pages an app or lib ships (its assets, data/web, data/assets)."""
    found = []
    for dp, dn, fn in os.walk(root):
        dn[:] = [d for d in dn if d not in ("build", "node_modules", "dist") and not d.startswith(".")]
        for f in fn:
            rel = os.path.relpath(os.path.join(dp, f), root).replace(os.sep, "/")
            if f.endswith(".html") and HANDMADE.match(rel):
                found.append(rel)
    return sorted(found)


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
            fail("W1", "app_exempt entry (%s: %s) is not an approved line -- the list only shrinks" % e)
    fleet_used = False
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
        text = open(g, encoding="utf-8").read() if os.path.isfile(g) else ""
        kmp = fleet_plugin(text, "fleet.kmp.app")   # fleet.kmp.lib adds no androidTarget(): commonMain would not reach the APK
        fleet_used = fleet_used or kmp
        if not kmp and not line.search(text):
            fail("W4", "%s/app/build.gradle does not add src/commonMain/kotlin to android.sourceSets.main.kotlin.srcDirs" % app)
        w = os.path.join(root, app, "web/build.gradle.kts")
        web_gradle = open(w, encoding="utf-8").read() if os.path.isfile(w) else ""
        if os.path.isfile(w) and '"../app/src/commonMain/kotlin"' not in web_gradle:   # #2463 no web root declared is a clean state
            fail("W3", "%s/web/build.gradle.kts does not compile ../app/src/commonMain/kotlin -- the wasm build would never compile it" % app)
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
        # a module's directory is its `dir`, or its Gradle path (as Gradle reads build.json::modules): Cloud Search's :search-core is core/
        dirs = [(s or {}).get("dir") or k.replace(":", "/") for k, s in ((json.load(open(bj)).get("modules") or {}) if os.path.isfile(bj) else {}).items() if not k.startswith("_")]
        if name not in dirs:
            fail("W3", "%s is not in %s/build.json::modules -- the wasm build would never compile it" % (mod, app))
        g, line_rx = os.path.join(root, mod, "build.gradle"), GRADLE_LINE
        if os.path.isfile(g + ".kts"):  # #2355 a Kotlin DSL module (Cloud Mail's app and core modules)
            g, line_rx = g + ".kts", KTS_SRCDIR_LINE
        text = open(g, encoding="utf-8").read() if os.path.isfile(g) else ""
        kmp = fleet_plugin(text, "fleet.kmp.lib")
        fleet_used = fleet_used or kmp
        if not kmp and not line_rx.search(text) and not (g.endswith(".kts") and KTS_LINE.search(text)):  # an Android .kts module uses the apps' AGP 9 line
            fail("W4", "%s/build.gradle does not add src/commonMain/kotlin to sourceSets.main.kotlin.srcDirs" % mod)
        for f in files:
            for i, line in enumerate(code(open(f, encoding="utf-8", errors="replace").read()).split("\n"), 1):
                imp = re.match(r"^\s*import\s+([\w.]+)\s*$", line)
                if imp and imp.group(1) in shim:
                    continue
                if jvm_only.search(line) or any(rx.search(line) for _, rx in forbidden):
                    fail("W1", "%s:%d is not wasm-pure: %s" % (os.path.relpath(f, root), i, line.strip()[:50]))

    for rel, rx, why in BUILD_LOGIC_HOLDS if fleet_used else ():
        f = os.path.join(root, BUILD_LOGIC, rel)
        text = COMMENT.sub(" ", open(f, encoding="utf-8").read()) if os.path.isfile(f) else ""
        if not re.search(rx, text):
            fail("W4", "%s/%s %s -- a module on the fleet plugin would silently stop compiling its commonMain" % (BUILD_LOGIC, rel, why))

    # #2463 W3 for libs holds where a shared web root is declared (web.json); without one there is no web build for a lib to be missing from
    if os.path.isfile(os.path.join(root, SHARED_BUILD)):
        web = json.load(open(os.path.join(root, SHARED_BUILD))).get("libs") or []
        compiled = foundation_libs(root)
        for lib in sorted(scan):
            if lib not in web and lib not in compiled:
                fail("W3", "%s has src/commonMain but is not in %s::libs -- the wasm build would never compile it" % (lib, SHARED_BUILD))
        for lib in web:
            if lib not in scan:
                fail("W3", "%s::libs names %s, which has no src/commonMain" % (SHARED_BUILD, lib))

    for lib in sorted(scan):
        g = os.path.join(libs_dir, lib, "build.gradle")
        text = open(g, encoding="utf-8").read() if os.path.isfile(g) else ""
        if not GRADLE_LINE.search(text) and not KMP_LINE.search(text):   # #2463 a multiplatform lib has commonMain as its own source set
            fail("W4", "%s/build.gradle does not add src/commonMain/kotlin to android.sourceSets.main.kotlin.srcDirs" % lib)

    # W6 (#2539): a hand-written HTML page is migration still to do; the list in the data file only shrinks (a page moves to commonMain)
    listed = list(plan.get("handmade") or [])
    pages = handmade_pages(root)
    for rel in pages:
        if rel not in listed:
            fail("W6", "%s is a new hand-written page -- build it from commonMain (wasm); the handmade list in %s only shrinks" % (rel, DATA))
    for rel in listed:
        if rel not in pages:
            fail("W6", "stale handmade entry %s -- delete it from %s: the list only shrinks" % (rel, DATA))

    print("wasm purity: %d lib(s) with commonMain, %d line(s); %d web root(s); %d forbidden pattern(s); %d hand-written page(s) left" % (len(scan), total, len(web_roots(root)), len(forbidden), len(pages)))
    for f in fails:
        print(f)
    print("wasm purity: %s" % ("HELD" if not fails else "%d failure(s)" % len(fails)))
    return 1 if fails else 0


if __name__ == "__main__":
    sys.dont_write_bytecode = True
    r = sys.argv[1] if len(sys.argv) > 1 else os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "../../.."))
    sys.exit(main(r))
