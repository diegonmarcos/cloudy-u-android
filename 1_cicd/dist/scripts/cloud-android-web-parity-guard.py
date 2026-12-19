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
USAGE  cloud-android-web-parity-guard.py [ROOT]      EXIT 0 pass - 1 fail
"""
import glob, json, os, re, sys

PLACEHOLDER = re.compile(r"sample data|mock data|MOCK_|lives in the Android app|placeholder|lorem ipsum|TODO\(sample", re.I)


def kt(base):
    for d, dirs, files in os.walk(base):
        dirs[:] = [x for x in dirs if x not in ("build", ".gradle", ".kotlin", "node_modules")]
        for f in sorted(files):
            if f.endswith(".kt"):
                yield os.path.join(d, f)


def main(root):
    bad, n = [], 0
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
    sys.exit(main(os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else ".")))
