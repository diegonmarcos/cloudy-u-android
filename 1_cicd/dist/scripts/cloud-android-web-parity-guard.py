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

#2463 the web bridge is deleted; what it was built from is the apps' own source and stays held (data 1_cicd/src/data/web-shell-remaining.json):
  G2  (ui_in_common) no Android-only screen: no @Composable in <app>/app/src/main, every setContent of the Activity calls only AppRoot
  G5  (shared_source) no stand-in text in the code of src/commonMain and src/wasmJsMain (P3's patterns; comments are not shown to anyone)
  G7  (shared_source) every platform twin: each platform*() function a commonMain calls is defined in src/main AND src/wasmJsMain of its module with
      the same signature (receiver, parameter types, return type, @Composable), for every module the app declares and for libs:platform
and for the fleet (the Phase 0 freeze of #2216):
  F1  the hand-written web shells (<app>/web/settings.gradle.kts) are exactly the listed ones, count == the list: a new shell fails, a deleted one
      must leave the list in the same commit (the list only shrinks)
  F2  no app declares kind wasm: only wasm built from the app's own source is published (#2456), and no app builds one yet (#2463: it returns with
      the app's Kotlin Multiplatform module, which adapts this rule)
  F4  #2456 a web/ gradle root compiles the app's own app/src/commonMain
  F5  #2456 every assets.wasm row of the fleet manifest (the WebApps lists read it) is the gh_asset of an app of kind wasm
  F3  the hand-kept shared-file list (ac_cloud-c3/data/web_shared.json) is gone (#2216 step 6) and never comes back
  S1  1_cicd/src/data/wasm-migration.json::shim_allowed (the names a lib's commonMain may still import) only shrinks
USAGE  cloud-android-web-parity-guard.py [ROOT]      EXIT 0 pass - 1 fail
"""
import glob, json, os, re, sys

PARAM_NAME = re.compile(r"\bplaceholder\s*(?==[^=]|:\s*[@(A-Z])")
PLACEHOLDER = re.compile(r"sample data|mock data|MOCK_|lives in the Android app|placeholder|lorem ipsum|TODO\(sample", re.I)


def kt(base):
    for d, dirs, files in os.walk(base):
        dirs[:] = [x for x in dirs if x not in ("build", ".gradle", ".kotlin", "node_modules")]
        for f in sorted(files):
            if f.endswith(".kt"):
                yield os.path.join(d, f)


COMMENT = re.compile(r"//[^\n]*|/\*.*?\*/", re.S)
STRING = re.compile(r'"""(?:.|\n)*?"""|"(?:\\.|[^"\\\n])*"')
TWIN = re.compile(r"(@Composable\s+)?(?:(?:internal|public|private|actual)\s+)*fun\s+(?:<[^>]*>\s*)?(?:([\w.<>?, ]+?)\.)?(platform[A-Z]\w*)\s*\(([^)]*)\)\s*(?::\s*([^={\n]+?))?\s*(?:=|\{|$)", re.M)
FREEZE = "1_cicd/src/data/web-shell-remaining.json"
MIGRATION = "1_cicd/src/data/wasm-migration.json"
# S1: the shim's names on the day it was deleted (#2463); wasm-migration.json::shim_allowed may only drop from this
SHIM_FROZEN = {p + "." + n for p, ns in (
    ("android.content", "ActivityNotFoundException ClipData ClipboardManager Context Intent SharedPreferences"),
    ("android.content.res", "AssetManager Resources"),
    ("android.net", "Uri"),
    ("android.os", "Build Bundle Handler Looper Runnable SystemClock"),
    ("android.util", "Base64 Log"),
    ("android.widget", "Toast"),
    ("androidx.activity.compose", "BackHandler"),
    ("androidx.compose.ui.platform", "Configuration LocalConfiguration LocalContext"),
    ("androidx.compose.ui.res", "booleanResource colorResource dimensionResource integerResource painterResource pluralStringResource stringArrayResource stringResource vectorResource"),
    ("java.io", "FileNotFoundException IOException UnsupportedEncodingException"),
    ("java.net", "URLDecoder URLEncoder"),
    ("java.util", "ArrayList Date HashMap HashSet LinkedHashMap LinkedHashSet Locale UUID"),
    ("org.json", "JSONArray JSONException JSONObject JSONTokener"),
) for n in ns.split()}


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


def check_source(root, app, bad, ui_in_common):
    """G5 G7 of one app whose source is held (and G2 when [ui_in_common])."""
    if not list(kt(os.path.join(root, app, "app", "src", "commonMain"))):
        bad.append("G2 %s: no app/src/commonMain: the shared UI is the app's own source" % app)
        return
    main = os.path.join(root, app, "app", "src", "main")
    for f in (kt(main) if ui_in_common else []):
        body = no_comments(open(f, encoding="utf-8").read()); rel = os.path.relpath(f, root)
        if "@Composable" in body:
            bad.append("G2 %s: a composable outside src/commonMain (every screen of this app is in commonMain and stays there)" % rel)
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


def fleet_checks(root, bad):
    """F1 F2 F3 F4 F5 S1 and, from the same data, G2 G5 G7 of the held sources."""
    mig = os.path.join(root, MIGRATION)
    if os.path.isfile(mig):
        for n in sorted(set(json.load(open(mig)).get("shim_allowed") or []) - SHIM_FROZEN):
            bad.append("S1 %s::shim_allowed adds %s: the list only shrinks, a device API goes behind a platform twin" % (MIGRATION, n))
    fz = os.path.join(root, FREEZE)
    if not os.path.isfile(fz):
        return
    data = json.load(open(fz))
    held = data.get("shared_source") or []
    for a in data.get("ui_in_common") or []:
        if a not in held:
            bad.append("G2 %s: in ui_in_common and not in shared_source" % a)
    for a in held:
        check_source(root, a, bad, a in (data.get("ui_in_common") or []))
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
    unshared, built = [], []
    for bj in sorted(glob.glob(os.path.join(root, "*", "build.json"))):
        web = json.load(open(bj)).get("web")
        if isinstance(web, dict) and (web.get("kind") or ("wasm" if web.get("dir") else None)) == "wasm":
            # #2463 web.module: the page is the app's own Kotlin Multiplatform module (commonMain + wasmJsMain), nothing hand-made
            mod = os.path.join(os.path.dirname(bj), str(web.get("module", "")).strip(":").replace(":", "/"), "src")
            if web.get("module") and all(list(kt(os.path.join(mod, s))) for s in ("commonMain", "wasmJsMain")):
                built.append(os.path.basename(os.path.dirname(bj)))
            else:
                unshared.append(os.path.basename(os.path.dirname(bj)))
    for a in unshared:
        bad.append("F2 %s: kind wasm: only wasm built from the app's own source is published (#2456): declare web.module, a module with src/commonMain and src/wasmJsMain (#2463)" % a)
    if data.get("unshared") or data.get("unshared_count"):
        bad.append("F2 %s: unshared is empty since #2456 and stays empty" % FREEZE)
    for d in shells:
        gradle = os.path.join(root, d, "web", "build.gradle.kts")
        text = no_comments(open(gradle, encoding="utf-8").read()) if os.path.isfile(gradle) else ""
        if 'kotlin.srcDir("../app/src/commonMain/kotlin")' not in text or not list(kt(os.path.join(root, d, "app", "src", "commonMain"))):
            bad.append("F4 %s/web: does not compile the app's own app/src/commonMain: a hand-made web app (#2456)" % d)
    fleet = os.path.join(root, "aa_cloud-superapp/data/constellation-fleet.json")
    if os.path.isfile(fleet):
        own = {json.load(open(os.path.join(root, a, "build.json")))["web"].get("gh_asset") for a in unshared + built}
        for row in json.load(open(fleet)).get("apps") or []:
            asset = (row.get("assets") or {}).get("wasm")
            if asset and asset not in own:
                bad.append("F5 %s: the fleet manifest lists %s as its web app, and no app builds it from its own source (#2456)" % (row.get("id"), asset))
    ws = os.path.join(root, "ac_cloud-c3/data/web_shared.json")
    if os.path.exists(ws):
        bad.append("F3 ac_cloud-c3/data/web_shared.json is back: a file joins the wasm by moving to app/src/commonMain, never by a list")


def main(root):
    bad, n = [], 0
    fleet_checks(root, bad)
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
    print("web parity: %d hand-written page(s) checked, %d failure(s)" % (n, len(bad)))
    return 1 if bad else 0


if __name__ == "__main__":
    args = sys.argv[1:]
    sys.exit(main(os.path.abspath(args[0] if args else ".")))
