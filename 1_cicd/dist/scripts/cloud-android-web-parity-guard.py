# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-web-parity-guard.py ───
#!/usr/bin/env python3
"""cloud-android-web-parity-guard -- #2203: a wasm page that declares web.parity is the SAME app as the Android one.

Applies to an app whose build.json web block has "parity": true (set in the commit that makes its
wasm render the real screens; until then the page is not claimed to be the app and nothing here runs).
  P1  the page reads the app's own nav declaration: web/build.gradle.kts copies <app>/build.json::ui
      (sections, bottom_nav, default_section) into its resources, and web sources hold no section list
  P2  no @Composable screen in web/src outside commonMain (the web target carries one entry file)
  P3  no placeholder or sample-data strings in web/ or ui/ sources (starts at 0, never a baseline)
  P4  every method of the app's DataSource interface (ui/src/commonMain) has a wasmJsMain override
      annotated @DeclaredRoute("<host>") naming a host in <app>/data/routing_decl.json caddy routes

#2216 v2: an app whose wasm IS the app (build.json::web kind wasm, shared true: compiled from its own src/commonMain through the generated web root):
  G2  no Android-only screen: no @Composable in <app>/app/src/main (its android_only_ui_files is 0), and every setContent of the Activity calls only AppRoot
  G5  no stand-in text in the code of its src/commonMain and src/wasmJsMain (P3's patterns; comments are not shown to anyone)
  G7  every platform twin: each platform*() function a commonMain calls is defined in src/main AND src/wasmJsMain of its module with the same
      signature (receiver, parameter types, return type, @Composable), for every module the app compiles and for libs:platform
  U   build.json::web.unavailable names declared pages, a DeviceFeature or device seam, and a reason (the only difference the wasm may have)
  E1  the web block declares entry (the fully qualified AppRoot), gh_asset, portal_slug, size_budget_mb, and no dir (the web host is generated)
#2351 partial mode (web.partial true + web.screens_on_web; G2 does not apply, the screens still in src/main are what is missing):
  M1  screens_on_web is a list of distinct page ids of build.json::ui; it exists only with partial: true, on a shared wasm app (as does the
      optional apk_link, a scheme:// template with {section} and {page}, which web.docs.apk_link "build.json::web.apk_link" bundles for the page)
  M2  every listed screen is in commonMain: app/src/commonMain marks it fleetPage("<id>") and, with any screen listed, defines web.entry
  M3  data/web-partial-baseline.json lists exactly the app's screens that are not on the web yet (the list only shrinks: a screen taken off the
      web, or a new page that is not in commonMain, is red), and no app that is not partial
  M4  a partial app has no hand-made <app>/web
and for the fleet (no --app; the Phase 0 freeze of #2216, data 1_cicd/src/data/web-shell-remaining.json):
  F1  the hand-written web shells (<app>/web/settings.gradle.kts) are exactly the listed ones, count == the list: a new shell fails, a deleted one
      must leave the list in the same commit (the list only shrinks)
  F2  every app of kind wasm without shared true is listed (unshared), count == the list; the list only shrinks
  F4  #2456 a web/ gradle root compiles the app's own app/src/commonMain
  F5  #2456 every assets.wasm row of the fleet manifest (the WebApps lists read it) is a shared app's own gh_asset
  F3  the hand-kept shared-file list (ac_cloud-c3/data/web_shared.json) is gone (#2216 step 6) and never comes back: a file joins the wasm by moving to app/src/commonMain
  S1  the android-shim declares exactly the names of 1_cicd/src/data/wasm-migration.json::shim_allowed (a name outside it is a device API: a seam)
USAGE  cloud-android-web-parity-guard.py [ROOT] [--app APP_DIR]      EXIT 0 pass - 1 fail
"""
import glob, importlib.util, json, os, re, sys

PARAM_NAME = re.compile(r"\bplaceholder\s*(?==[^=]|:\s*[@(A-Z])")
PLACEHOLDER = re.compile(r"sample data|mock data|MOCK_|lives in the Android app|placeholder|lorem ipsum|TODO\(sample", re.I)


def _web_root():
    """cloud-android-web-root.py, for the one reading of build.json::ui's screens and of the partial mode (#2351)."""
    sys.dont_write_bytecode = True
    here = os.path.dirname(os.path.abspath(__file__))
    spec = importlib.util.spec_from_file_location("web_root", os.path.join(here, "cloud-android-web-root.py"))
    m = importlib.util.module_from_spec(spec)
    sys.path.insert(0, here)
    spec.loader.exec_module(m)
    return m


web_screens = _web_root()


def kt(base):
    for d, dirs, files in os.walk(base):
        dirs[:] = [x for x in dirs if x not in ("build", ".gradle", ".kotlin", "node_modules")]
        for f in sorted(files):
            if f.endswith(".kt"):
                yield os.path.join(d, f)


COMMENT = re.compile(r"//[^\n]*|/\*.*?\*/", re.S)
STRING = re.compile(r'"""(?:.|\n)*?"""|"(?:\\.|[^"\\\n])*"')
TWIN = re.compile(r"(@Composable\s+)?(?:(?:internal|public|private|actual)\s+)*fun\s+(?:<[^>]*>\s*)?(?:([\w.<>?, ]+?)\.)?(platform[A-Z]\w*)\s*\(([^)]*)\)\s*(?::\s*([^={\n]+?))?\s*(?:=|\{|$)", re.M)
SHIM = "ab_cloud-libs-shared/web/android-shim/src/wasmJsMain/kotlin"
FREEZE = "1_cicd/src/data/web-shell-remaining.json"
MIGRATION = "1_cicd/src/data/wasm-migration.json"
PARTIAL = "1_cicd/src/data/web-partial-baseline.json"
DEVICE_SEAMS = {"media", "geo", "biometric", "notifications"}


def no_comments(text):
    return COMMENT.sub(lambda m: re.sub(r"[^\n]", " ", m.group(0)), text)


def code_only(text):
    return STRING.sub('""', no_comments(text))


TWIN_HEAD = re.compile(r"(@Composable\s+)?((?:(?:internal|public|private|actual|suspend|inline)\s+)*)fun\s+(?:<[^>]*>\s*)?(?:([\w.<>?, ]+?)\.)?(platform[A-Z]\w*)\s*\(", re.M)


def _split_top(text, sep=","):
    """[text] split on [sep] outside (), <>, [] and {} (a parameter list with function types: `block: () -> T`)."""
    out, depth, cur = [], 0, []
    for ch in text:
        if ch in "(<[{":
            depth += 1
        elif ch in ")>]}":
            depth -= 1
        if ch == sep and depth == 0:
            out.append("".join(cur)); cur = []
        else:
            cur.append(ch)
    out.append("".join(cur))
    return out


def twins(base):
    """{name: signature} of the top-level platform*() functions under [base]: receiver, parameter types, return type, @Composable, suspend
    (#2216: the parameter list is read with its parentheses balanced, so a function-typed parameter is part of the signature)."""
    out = {}
    for f in kt(base):
        body = code_only(open(f, encoding="utf-8", errors="replace").read())
        for m in TWIN_HEAD.finditer(body):
            i, depth = m.end(), 1
            while i < len(body) and depth:
                depth += {"(": 1, ")": -1}.get(body[i], 0); i += 1
            plist = body[m.end():i - 1]
            rest = re.match(r"\s*(?::\s*([^={\n]+?))?\s*(?:=|\{|$)", body[i:], re.M)
            ret = rest.group(1) if rest else None
            params = ",".join(re.sub(r"\s*=.*$", "", p.split(":", 1)[1]).strip() if ":" in p else p.strip() for p in _split_top(plist) if p.strip())
            sig = "%s%s%s%s(%s): %s" % ("@Composable " if m.group(1) else "", "suspend " if "suspend" in (m.group(2) or "") else "",
                                        (m.group(3) or "").strip() + "." if m.group(3) else "", m.group(4),
                                        re.sub(r"\s+", "", params), re.sub(r"\s+", "", ret or "Unit"))
            out[m.group(4)] = sig
    return out


def module_dirs(root, app):
    cfg = json.load(open(os.path.join(root, app, "build.json")))
    out = [os.path.join(app, "app")]
    for name, spec in (cfg.get("modules") or {}).items():
        if not name.startswith("_") and isinstance(spec, dict):
            out.append(os.path.normpath(os.path.join(app, spec.get("dir") or name.replace(":", "/"))))
    return list(dict.fromkeys(out + ["ab_cloud-libs-shared/libs/platform"]))


def leaf_pages(ui):
    out = set(ui.get("bottom_nav") or [])
    def walk(pages):
        for pg in pages or []:
            if isinstance(pg, dict):
                out.add(pg.get("id"))
                walk(pg.get("pages"))
    for s in ui.get("sections") or []:
        if isinstance(s, dict):
            out.add(s.get("id"))
            walk(s.get("pages"))
    out.discard(None)
    return out


def partial_baseline(root):
    p = os.path.join(root, PARTIAL)
    return (json.load(open(p)).get("apps") or {}) if os.path.isfile(p) else {}


def check_partial(root, app, cfg, bad):
    """M1 M2 M3 M4 of one partial app."""
    web = cfg.get("web") or {}
    on = web.get("screens_on_web")
    if not isinstance(on, list) or not all(isinstance(s, str) for s in on) or len(on) != len(set(on)):
        bad.append("M1 %s: web.partial needs web.screens_on_web, a list of distinct page ids (empty while no screen is in commonMain)" % app)
        return
    if "apk_link" in web and not re.match(r"^[a-z][a-z0-9+.-]*://\S+$", str(web["apk_link"])):
        bad.append("M1 %s: web.apk_link must be a link template, e.g. \"c3://{section}/{page}\", got %r" % (app, web["apk_link"]))
    if "apk_link" in web and (web.get("docs") or {}).get("apk_link") != "build.json::web.apk_link":
        bad.append("M1 %s: web.apk_link reaches the page as a document: declare web.docs.apk_link \"build.json::web.apk_link\" too, or no link is drawn" % app)
    declared = web_screens.screen_ids(cfg.get("ui") or {})
    common = "\n".join(no_comments(open(f, encoding="utf-8").read()) for f in kt(os.path.join(root, app, "app", "src", "commonMain")))
    for s in on:
        if s not in declared:
            bad.append("M1 %s: screens_on_web names %r, which is not a page of build.json::ui" % (app, s))
        elif not re.search(r'fleetPage\(\s*"%s"\s*\)' % re.escape(s), common):
            bad.append("M2 %s: screen %r is listed in screens_on_web but app/src/commonMain has no fleetPage(\"%s\"): the screen is not in commonMain" % (app, s, s))
    entry = str(web.get("entry") or "")
    if on and not re.search(r"\bfun\s+%s\s*\(" % re.escape(entry.rsplit(".", 1)[-1]), common):
        bad.append("M2 %s: web.entry %r is not a function of app/src/commonMain" % (app, entry))
    if os.path.exists(os.path.join(root, app, "web")):
        bad.append("M4 %s/web exists: a partial app has no hand-made web project (the page is generated from its own commonMain)" % app)
    listed = partial_baseline(root).get(app)
    if listed is None:
        bad.append("M3 %s: web.partial without an entry in %s (the screens not on the web yet)" % (app, PARTIAL))
        return
    missing = [s for s in declared if s not in on]
    for s in missing:
        if s not in listed:
            bad.append("M3 %s: screen %r is not on the web and %s does not list it: screens_on_web only grows, a new screen is written in commonMain" % (app, s, PARTIAL))
    for s in listed:
        if s not in missing:
            bad.append("M3 %s: %s still lists %r: remove it in the same commit (the list only shrinks)" % (app, PARTIAL, s))


def check_shared(root, app, bad):
    """G2 G5 G7 U E1 of one shared app."""
    cfg = json.load(open(os.path.join(root, app, "build.json")))
    web = cfg.get("web") or {}
    partial = web_screens.is_partial(web)
    if partial:
        check_partial(root, app, cfg, bad)
    elif "screens_on_web" in web or "partial" in web or "apk_link" in web:
        bad.append("M1 %s: web.screens_on_web, web.partial and web.apk_link exist only as partial: true with its list" % app)
    for k in ("entry", "gh_asset", "portal_slug", "size_budget_mb"):
        if k == "entry" and partial and not web.get("screens_on_web"):
            continue
        if not web.get(k):
            bad.append("E1 %s: build.json::web (shared) declares no %s" % (app, k))
    if web.get("dir"):
        bad.append("E1 %s: build.json::web (shared) still declares dir %r: the web host is generated" % (app, web["dir"]))
    main = os.path.join(root, app, "app", "src", "main")
    for f in ([] if partial else kt(main)):
        body = no_comments(open(f, encoding="utf-8").read()); rel = os.path.relpath(f, root)
        if "@Composable" in body:
            bad.append("G2 %s: a composable outside src/commonMain (android_only_ui_files must be 0 for a shared app)" % rel)
        for m in re.finditer(r"\bsetContent\s*\{", body):
            seg = body[m.end():m.end() + 400]
            if "AppRoot(" not in seg:
                bad.append("G2 %s: setContent does not call AppRoot (the one root composable both hosts call)" % rel)
    for ss in ("commonMain", "wasmJsMain"):
        for f in kt(os.path.join(root, app, "app", "src", ss)):
            for i, line in enumerate(no_comments(open(f, encoding="utf-8").read()).splitlines(), 1):
                # a Compose parameter NAMED placeholder (`placeholder = stringResource(...)`, a text field's hint slot) is an API name, not stand-in
                # text; the text it is given is still read by this line's other matches and by the string resource itself
                if PLACEHOLDER.search(PARAM_NAME.sub("", line)):
                    bad.append("G5 %s:%d: stand-in text in a shared source: %s" % (os.path.relpath(f, root), i, line.strip()[:80]))
    if not list(kt(os.path.join(root, app, "app", "src", "commonMain"))):
        bad.append("G2 %s: no app/src/commonMain: the shared UI is the app's own source" % app)
    for d in module_dirs(root, app):
        cm = os.path.join(root, d, "src", "commonMain")
        if not os.path.isdir(cm):
            continue
        calls = set()
        for f in kt(cm):
            calls |= set(re.findall(r"\b(platform[A-Z]\w*)\s*\(", code_only(open(f, encoding="utf-8").read())))
        andr, wasm = {**twins(os.path.join(root, d, "src", "main")), **twins(os.path.join(root, d, "src", "androidMain"))}, twins(os.path.join(root, d, "src", "wasmJsMain"))
        for name in sorted(calls):
            if name not in andr:
                bad.append("G7 %s: %s() is called by commonMain but has no Android twin in src/main" % (d, name))
            if name not in wasm:
                bad.append("G7 %s: %s() is called by commonMain but has no browser twin in src/wasmJsMain" % (d, name))
            if name in andr and name in wasm and andr[name] != wasm[name]:
                bad.append("G7 %s: the twins of %s differ: Android %s, browser %s" % (d, name, andr[name], wasm[name]))
    pages = leaf_pages(cfg.get("ui") or {})
    seams = DEVICE_SEAMS | set(re.findall(r"^\s+([A-Z_]+)\(\"", open(os.path.join(root, "ab_cloud-libs-shared/libs/platform/src/commonMain/kotlin/com/diegonmarcos/fleet/platform/DeviceFeatures.kt")).read(), re.M))
    for u in web.get("unavailable") or []:
        if not isinstance(u, dict) or u.get("page") not in pages:
            bad.append("U %s: web.unavailable names %r, which is not a page of build.json::ui" % (app, u.get("page") if isinstance(u, dict) else u))
        elif u.get("seam") not in seams:
            bad.append("U %s: web.unavailable.%s names seam %r (one of %s)" % (app, u["page"], u.get("seam"), ", ".join(sorted(seams))))
        elif not str(u.get("reason", "")).strip():
            bad.append("U %s: web.unavailable.%s has no reason" % (app, u["page"]))


def shim_names(root):
    out = set()
    base = os.path.join(root, SHIM)
    for f in kt(base):
        rel = os.path.relpath(f, base)
        if not rel.startswith(("android/", "androidx/", "org/", "java/")):
            continue
        body = code_only(open(f, encoding="utf-8").read())
        pkg = re.search(r"^package\s+([\w.]+)", body, re.M).group(1)
        for m in re.finditer(r"^(?:@\w+(?:\([^)]*\))?\s+)*(?:(?:public|internal|open|abstract|data|sealed|fun|inline|const)\s+)*(?:class|object|interface|typealias|val|fun)\s+(?:<[^>]*>\s*)?(?:[\w.]+\.)?(\w+)", body, re.M):
            if not body[m.start():m.end()].lstrip().startswith(("private", "internal")):
                out.add(pkg + "." + m.group(1))
    return out


def fleet_checks(root, bad):
    """F1 F2 F3 S1: the Phase 0 freeze and the shim cap; M1 M3 across the fleet."""
    partial = []
    for bj in sorted(glob.glob(os.path.join(root, "*", "build.json"))):
        web = json.load(open(bj)).get("web")
        if isinstance(web, dict) and ("partial" in web or "screens_on_web" in web):
            app = os.path.basename(os.path.dirname(bj))
            partial.append(app)
            if web.get("kind") != "wasm" or web.get("shared") is not True:
                bad.append("M1 %s: web.partial is a mode of a shared wasm app (kind wasm, shared true)" % app)
    for app in partial_baseline(root):
        if app not in partial:
            bad.append("M3 %s lists %s, which is not a partial app: remove its entry" % (PARTIAL, app))
    fz = os.path.join(root, FREEZE)
    if not os.path.isfile(fz):
        return
    data = json.load(open(fz))
    shells = sorted(d for d in os.listdir(root) if os.path.isfile(os.path.join(root, d, "web", "settings.gradle.kts")) and d != "ab_cloud-libs-shared")
    listed = data.get("shells") or []
    for d in shells:
        if d not in listed:
            bad.append("F1 %s/web: a new hand-written web shell (#2216 freeze: the web host is generated; declare web.shared)" % d)
    for d in listed:
        if d not in shells:
            bad.append("F1 %s: listed in %s but %s/web is gone: remove it and lower count in the same commit" % (d, FREEZE, d))
    if data.get("count") != len(listed):
        bad.append("F1 %s: count %s != %d shells (a removed entry lowers it; it is never raised)" % (FREEZE, data.get("count"), len(listed)))
    unshared = []
    for bj in sorted(glob.glob(os.path.join(root, "*", "build.json"))):
        web = json.load(open(bj)).get("web")
        if isinstance(web, dict) and (web.get("kind") or ("wasm" if web.get("dir") else None)) == "wasm" and web.get("shared") is not True:
            unshared.append(os.path.basename(os.path.dirname(bj)))
    for a in unshared:
        bad.append("F2 %s: kind wasm without web.shared: only wasm generated from the app's own src/commonMain is published (#2456)" % a)
    if data.get("unshared") or data.get("unshared_count"):
        bad.append("F2 %s: unshared is empty since #2456 and stays empty" % FREEZE)
    for d in shells:
        gradle = os.path.join(root, d, "web", "build.gradle.kts")
        text = no_comments(open(gradle, encoding="utf-8").read()) if os.path.isfile(gradle) else ""
        if 'kotlin.srcDir("../app/src/commonMain/kotlin")' not in text or not list(kt(os.path.join(root, d, "app", "src", "commonMain"))):
            bad.append("F4 %s/web: does not compile the app's own app/src/commonMain: a hand-made web app (#2456)" % d)
    fleet = os.path.join(root, "aa_cloud-superapp/data/constellation-fleet.json")
    if os.path.isfile(fleet):
        own = set()
        for a in shared_apps(root):
            own.add(json.load(open(os.path.join(root, a, "build.json")))["web"].get("gh_asset"))
        for row in json.load(open(fleet)).get("apps") or []:
            asset = (row.get("assets") or {}).get("wasm")
            if asset and asset not in own:
                bad.append("F5 %s: the fleet manifest lists %s as its web app, and no app generates it from its own source (#2456)" % (row.get("id"), asset))
    ws = os.path.join(root, "ac_cloud-c3/data/web_shared.json")
    if os.path.exists(ws):
        bad.append("F3 ac_cloud-c3/data/web_shared.json is back: a file joins the wasm by moving to app/src/commonMain, never by a list")
    mig = os.path.join(root, MIGRATION)
    if os.path.isdir(os.path.join(root, SHIM)) and os.path.isfile(mig):
        allowed = set(json.load(open(mig)).get("shim_allowed") or [])
        have = shim_names(root)
        for n in sorted(have - allowed):
            bad.append("S1 the android-shim declares %s, which %s::shim_allowed does not list (the layer is capped by data)" % (n, MIGRATION))
        for n in sorted(allowed - have):
            bad.append("S1 %s::shim_allowed lists %s, which the android-shim does not declare" % (MIGRATION, n))


def shared_apps(root):
    out = []
    for bj in sorted(glob.glob(os.path.join(root, "*", "build.json"))):
        web = json.load(open(bj)).get("web")
        if isinstance(web, dict) and web.get("kind") == "wasm" and web.get("shared") is True:
            out.append(os.path.basename(os.path.dirname(bj)))
    return out


def main(root, only=None):
    bad, n = [], 0
    if only:
        check_shared(root, only.rstrip("/"), bad)
        for b in bad:
            print("FAIL " + b)
        print("web parity (shared %s): %d failure(s)" % (only, len(bad)))
        return 1 if bad else 0
    fleet_checks(root, bad)
    for a in shared_apps(root):
        n += 1
        check_shared(root, a, bad)
    for bj in sorted(glob.glob(os.path.join(root, "*", "build.json"))):
        cfg = json.load(open(bj)); web = cfg.get("web")
        if not isinstance(web, dict) or not web.get("parity"):
            continue
        n += 1
        app = os.path.dirname(bj); an = os.path.basename(app); wd = os.path.join(app, web.get("dir", "web"))
        gradle = os.path.join(wd, "build.gradle.kts")
        g = open(gradle).read() if os.path.isfile(gradle) else ""
        if not re.search(r'file\("\.\./build\.json"\)', g) or not all(k in g for k in ("sections", "bottom_nav", "default_section")):
            bad.append("P1 %s: web/build.gradle.kts does not copy build.json::ui (sections, bottom_nav, default_section)" % an)
        ui = (cfg.get("ui") or {})
        for f in kt(os.path.join(wd, "src")):
            t = open(f).read(); rel = os.path.relpath(f, root)
            if re.search(r'listOf\(\s*"%s"' % re.escape(str((ui.get("bottom_nav") or [""])[0])), t):
                bad.append("P1 %s: a hand-written section list (the nav is build.json::ui)" % rel)
            if "/commonMain/" not in f and os.sep + "wasmJsMain" + os.sep in f and len(re.findall(r"@Composable", t)) > (1 if os.path.basename(f) == "Main.kt" else 0):
                bad.append("P2 %s: composable screens belong in commonMain of the ui module, not the web target" % rel)
        for base in (wd, os.path.join(app, "ui")):
            for f in kt(base):
                for i, line in enumerate(open(f).read().splitlines(), 1):
                    if PLACEHOLDER.search(line):
                        bad.append("P3 %s:%d: placeholder or sample data: %s" % (os.path.relpath(f, root), i, line.strip()[:80]))
        ifaces = [(f, m) for f in kt(os.path.join(app, "ui", "src", "commonMain")) for m in re.finditer(r"interface\s+\w*DataSource\b[^{]*\{(.*?)\n\}", open(f).read(), re.S)]
        if not ifaces:
            bad.append("P4 %s: no DataSource interface in ui/src/commonMain" % an)
        decl = os.path.join(app, "data", "routing_decl.json")
        hosts = {r.get("host") for r in json.load(open(decl))["caddy"]["routes"]} if os.path.isfile(decl) else set()
        impl = "\n".join(open(f).read() for f in kt(os.path.join(app, "ui", "src", "wasmJsMain")))
        for f, m in ifaces:
            for meth in re.findall(r"fun\s+(\w+)\s*\(", m.group(1)):
                hit = re.search(r'@DeclaredRoute\("([^"]+)"\)\s*override\s+(?:suspend\s+)?fun\s+%s\b' % meth, impl)
                if not hit:
                    bad.append("P4 %s: DataSource.%s has no wasmJsMain override with @DeclaredRoute" % (an, meth))
                elif hit.group(1) not in hosts:
                    bad.append("P4 %s: DataSource.%s names route %s, which routing_decl.json does not declare" % (an, meth, hit.group(1)))
    for b in bad:
        print("FAIL " + b)
    print("web parity: %d app(s) checked, %d failure(s)" % (n, len(bad)))
    return 1 if bad else 0


if __name__ == "__main__":
    args = sys.argv[1:]
    only = None
    if "--app" in args:
        i = args.index("--app"); only = args[i + 1]; args = args[:i] + args[i + 2:]
    sys.exit(main(os.path.abspath(args[0] if args else "."), only))
