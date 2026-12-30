# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-wasm-inject.py ───
#!/usr/bin/env python3
"""cloud-android-wasm-inject -- #2463: the wasm job of every app whose own module builds its web page.

  cloud-android-wasm-inject.py inject <repo-root>   rewrite 1_cicd/src/cicd/ship-*.yml
  cloud-android-wasm-inject.py check  <repo-root>   exit 1 if any would change

DECLARATION <app>/build.json::web {kind: wasm, module, host, artifact, gh_asset, portal_slug, entry, size_budget_mb}. The job is appended to the
app's own Ship workflow (ship-<name>.yml, or web.workflow where the Ship's file is not named after the app's name) inside the WASM-MANAGED fence, so one commit publishes APK and wasm, and the fence keeps it out of the APK publish
identity. A workflow whose app declares no web.module is stripped of it. Called by cloud-android-ship-repo-workflow-engine.sh after the lint
injection, whose job names it needs.

The page's publish gate hashes: the app module (src/wasmJsMain included), the app root's Gradle files and build.json, src/commonMain,
src/wasmJsMain and build.gradle of every module of build.json::modules that has a commonMain, build-logic, the fleet manifest, the shared
page entry (ab_cloud-libs-shared/web-host) where the app uses it, the web.static_assets sources and the web.inputs paths.
web.gradle_args adds flags to the web build alone.
web.root (default the app dir) is the gradle root the page is built from, web.gradle_path the module's path in it (default
web.module, which is its directory), web.dist the page's directory (default <module>/build/...); web.testers narrows the wasm job's shell testers.
"""
import glob, json, os, re, sys

BEG = "  # ── WASM-MANAGED"
END = "  # ── end WASM-MANAGED ──"
TEMPLATE = "1_cicd/src/templates/_wasm-job.yml.in"
KEYS = ("module", "host", "artifact", "gh_asset", "portal_slug", "entry", "size_budget_mb")


def strip(text):
    out, skip = [], False
    for l in text.split("\n"):
        if l.startswith(BEG):
            skip = True
        if not skip:
            out.append(l)
        if l.startswith(END):
            skip = False
    return "\n".join(out)


def inputs(root, app, cfg):
    mods = cfg.get("modules") or {}
    out = {"%s/%s" % (app, cfg["web"]["module"].strip(":").replace(":", "/")), "%s/build.json" % app,
           "ab_cloud-libs-shared/build-logic", "aa_cloud-superapp/data/constellation-fleet.json"}
    out |= {"%s/%s" % (app, f) for f in ("build.gradle", "settings.gradle", "gradle.properties")}
    for name, spec in mods.items():
        if name.startswith("_"):
            continue
        d = os.path.normpath(os.path.join(app, (spec or {}).get("dir") or name.replace(":", "/")))
        if os.path.isdir(os.path.join(root, d, "src/commonMain")):
            out |= {"%s/%s" % (d, s) for s in ("src/commonMain", "src/wasmJsMain", "build.gradle", "build.gradle.kts")}
    module = os.path.join(root, app, cfg["web"]["module"].strip(":").replace(":", "/"))
    # build.gradle(.kts), or web.gradle where the APK's script stays apart from the web build's (Cloud MyTerminal)
    scripts = [p for p in (os.path.join(module, f) for f in ("build.gradle", "build.gradle.kts", "web.gradle")) if os.path.isfile(p)]
    if any("web-host/fleet-web.gradle" in open(p).read() for p in scripts):   # #2490 the shared page entry
        out.add("ab_cloud-libs-shared/web-host")
        out.add("ac_cloud-calc/app/src/wasmJsMain/composeResources/font")   # the fallback font it copies
    for sources in (cfg["web"].get("static_assets") or {}).values():
        out |= {os.path.normpath(os.path.join(app, f)) for f in sources}
    out |= {os.path.normpath(os.path.join(app, f)) for f in cfg["web"].get("inputs") or []}   # #2490 sources outside the module
    here = sorted(p for p in out if os.path.exists(os.path.join(root, p)))
    return [p for p in here if not any(p.startswith(o + "/") for o in here)]


def tests(app, web):
    """The app's whole shell suite, or (#2490) only the testers web.testers names: the APK job runs the suite with its own toolchain."""
    if not web.get("testers"):
        return 'sh 1_cicd/dist/scripts/cloud-android-test-engine.sh shell "%s"' % app
    return "\n          ".join('bash "%s/test/%s"' % (app, t) for t in web["testers"])


def job(root, app, cfg, text):
    web = cfg["web"]
    missing = [k for k in KEYS if not web.get(k)]
    if missing:
        raise SystemExit("%s/build.json: a web.module block needs %s" % (app, ", ".join(missing)))
    has = [j for j in ("wave", "lint", "lint_compile") if re.search(r"^  %s:$" % j, text, re.M)]
    values = {
        "APP_DIR": app, "APP_NAME": cfg["name"], "MODULE": web.get("gradle_path") or web["module"], "BUILD_HOST": web["host"], "WASM_ASSET": web["gh_asset"],
        "PORTAL_SLUG": web["portal_slug"], "ENTRY": web["entry"], "BUDGET": str(web["size_budget_mb"]),
        "DIST": "%s/%s" % (app, web.get("dist") or "%s/build/dist/wasmJs/productionExecutable" % web["module"].strip(":").replace(":", "/")),
        "NEEDS": "    needs: [%s]" % ", ".join(has) if has else "",
        "GO": "needs.wave.outputs.go == 'true' && " if "wave" in has else "",
        "TESTS": tests(app, web),
        "GRADLE_ARGS": "".join(" " + a for a in web.get("gradle_args") or []),   # #2490 flags only the web build takes
        "BUILD_DIR": os.path.normpath(os.path.join(app, web.get("root") or ".")),   # #2490 the gradle root of the web build
        "WEB_INPUT_PATHS": "\n".join("          %s" % p for p in inputs(root, app, cfg)),
    }
    out = open(os.path.join(root, TEMPLATE)).read()
    for k, v in values.items():
        out = out.replace("@%s@" % k, v)
    left = sorted(set(re.findall(r"@[A-Z_]+@", out)))
    if left:
        raise SystemExit("_wasm-job.yml.in: placeholders with no value: %s" % " ".join(left))
    return out.replace("\n\n    if:", "\n    if:")


def workflow(cfg):
    """The Ship that carries the page's job."""
    return (cfg.get("web") or {}).get("workflow") or "ship-%s.yml" % cfg.get("name")


def render(root, path):
    text = open(path).read()
    base = strip(text)
    m = re.search(r"^  WORK_DIR: (\S+)", base, re.M)
    bj = os.path.join(root, m.group(1), "build.json") if m else ""
    cfg = json.load(open(bj)) if os.path.isfile(bj) else {}
    web = cfg.get("web")
    if not (isinstance(web, dict) and web.get("kind") == "wasm" and web.get("module")) or os.path.basename(path) != workflow(cfg):
        return text, base
    if not base.endswith("\n"):
        base += "\n"
    return text, base + job(root, m.group(1), cfg, base)


def main(mode, root):
    changed = []
    for path in sorted(glob.glob(os.path.join(root, "1_cicd/src/cicd/ship-*.yml"))):
        old, new = render(root, path)
        if old != new:
            changed.append(os.path.basename(path))
            if mode == "inject":
                open(path, "w").write(new)
    for c in changed:
        print("wasm job %s: %s" % ("written" if mode == "inject" else "STALE", c))
    return 1 if mode == "check" and changed else 0


if __name__ == "__main__":
    if len(sys.argv) != 3 or sys.argv[1] not in ("inject", "check"):
        sys.exit("usage: cloud-android-wasm-inject.py inject|check <repo-root>")
    sys.exit(main(sys.argv[1], os.path.abspath(sys.argv[2])))
