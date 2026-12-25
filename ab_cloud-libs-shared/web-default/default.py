#!/usr/bin/env python3
"""default.py -- #2275: the default web build of an app whose screens do not compile for Kotlin/Wasm yet.

  gaps    <app-dir>              print the app's Android capability gaps (imports of its own Kotlin/Java sources, by capabilities.json family)
  package <dist> <out-dir>       one <asset> zip per app of apps.json: the built shell plus that app's app.js
  probe   <app-dir> <out-dir>    write a web root that compiles the app's OWN Kotlin for wasmJs (never published: it is how the errors surface)
  report  <app-dir> <log> <out>  classify that compile's errors by family into <out> (JSON)
"""
import json, os, re, shutil, subprocess, sys, zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
# Apps' imports that already have a Kotlin/Wasm artifact: declared in the probe so they do not read as gaps.
PROBE_DEPS = ("org.jetbrains.compose.material:material-icons-extended:1.7.3",
              "org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.9.6")
SKIP = {"build", ".gradle", ".kotlin", "node_modules", "web", "test", "tests", "androidTest", "testDebug", "testRelease", "detox", "target"}
IMPORT = re.compile(r"^\s*import\s+(?:static\s+)?([\w.]+)")


def load(path):
    return json.load(open(path, encoding="utf-8"))


def families():
    return [(f, re.compile(f["match"])) for f in load(os.path.join(HERE, "capabilities.json"))["families"]]


def sources(base, exts):
    for d, dirs, files in os.walk(base):
        dirs[:] = sorted(x for x in dirs if x not in SKIP)
        for f in sorted(files):
            if f.endswith(exts):
                yield os.path.join(d, f)


def own_package(fqn, cfg):
    own = (cfg.get("android") or {}).get("application_id")
    return bool(own) and fqn.startswith(own + ".")


def gaps(app):
    """[{id,title,web,files,example}] of the families the app's own sources import; libraries it merely links are not scanned."""
    cfg = load(os.path.join(ROOT, app, "build.json"))
    fams, hit, own = families(), {}, set()
    files = list(sources(os.path.join(ROOT, app), (".kt", ".java")))
    for path in files:
        m = re.search(r"^\s*package\s+([\w.]+)", open(path, encoding="utf-8", errors="replace").read(), re.M)
        if m:
            own.add(m.group(1))
    for path in files:
        for line in open(path, encoding="utf-8", errors="replace"):
            m = IMPORT.match(line)
            if not m:
                continue
            fqn = m.group(1)
            if fqn.startswith(("kotlin.", "kotlinx.", "androidx.compose.")) or fqn.rsplit(".", 1)[0] in own or own_package(fqn, cfg):
                continue
            fam = next(f for f, rx in fams if rx.search(fqn))
            entry = hit.setdefault(fam["id"], {"files": set(), "example": fqn})
            entry["files"].add(path)
    return [{"id": f["id"], "title": f["title"], "web": f["web"], "files": len(hit[f["id"]]["files"]), "example": hit[f["id"]]["example"]}
            for f, _ in fams if f["id"] in hit]


def app_doc(app):
    cfg = load(os.path.join(ROOT, app, "build.json"))
    ui = cfg.get("ui") if isinstance(cfg.get("ui"), dict) else {}
    pages = [str(s.get("label") or s.get("id")) for s in ui.get("sections") or [] if isinstance(s, dict) and s.get("id")]
    return {"name": cfg.get("display_name") or cfg["name"], "pages": pages, "gaps": gaps(app),
            "commit": os.environ.get("GITHUB_SHA", "")[:8]}


def package(dist, out):
    os.makedirs(out, exist_ok=True)
    for entry in load(os.path.join(HERE, "apps.json"))["apps"]:
        doc = app_doc(entry["dir"])
        doc.pop("commit")   # equal content is not uploaded again, so the zip carries no commit
        js = "window.__APP__ = %s;\n" % json.dumps(doc, ensure_ascii=False, sort_keys=True).replace("<", "\\u003c")
        files = {os.path.relpath(p, dist): open(p, "rb").read() for p in sources(dist, ("",))}
        files["app.js"] = js.encode()
        files["index.html"] = files["index.html"].replace(b"@TITLE@", doc["name"].encode())
        with zipfile.ZipFile(os.path.join(out, entry["asset"]), "w", zipfile.ZIP_DEFLATED) as z:
            for name in sorted(files):
                z.writestr(zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0)), files[name], zipfile.ZIP_DEFLATED)
        print("%s: %d page(s), %d gap family(ies)" % (entry["asset"], len(doc["pages"]), len(doc["gaps"])))


def probe(app, out):
    """The shell's own gradle root with the app's Kotlin added: its sources, the commonMain/wasmJsMain of its modules, libs:platform, the android-shim."""
    sys.path.insert(0, os.path.join(ROOT, "1_cicd/src/scripts"))
    sys.dont_write_bytecode = True
    import importlib.util
    spec = importlib.util.spec_from_file_location("web_root", os.path.join(ROOT, "1_cicd/src/scripts/cloud-android-web-root.py"))
    wr = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(wr)
    dirs = set(wr.source_dirs(ROOT, app))
    for d, sub, _ in os.walk(os.path.join(ROOT, app)):
        sub[:] = [x for x in sub if x not in SKIP]
        parts = d.split(os.sep)
        if len(parts) > 3 and parts[-3] == "src" and parts[-2] in ("main", "commonMain") and parts[-1] in ("kotlin", "java"):
            dirs.add(os.path.relpath(d, ROOT))
    shutil.copytree(HERE, out, dirs_exist_ok=True, ignore=shutil.ignore_patterns("*.py", "*.json"))
    # the libs' own R and BuildConfig, generated as every web root does: without them the shared libs' errors would read as the app's
    wr.libgen(ROOT, os.path.join(os.path.abspath(out), "libgen"), [d for n, d in wr.module_dirs(ROOT, app) if n != "app" and os.path.isdir(os.path.join(ROOT, d))])
    dirs.add(os.path.join(os.path.abspath(out), "libgen"))
    gradle = os.path.join(out, "build.gradle.kts")
    text = open(gradle, encoding="utf-8").read()
    add = "".join('            kotlin.srcDir("%s")\n' % os.path.join(ROOT, d) for d in sorted(dirs) if "/ui-kit/" not in d)
    text = text.replace("            // @PROBE_SOURCES@\n", add)
    open(gradle, "w", encoding="utf-8").write(text.replace("            // @PROBE_DEPS@\n", "".join('            implementation("%s")\n' % d for d in PROBE_DEPS)))
    settings = os.path.join(out, "settings.gradle.kts")
    text = open(settings, encoding="utf-8").read()
    open(settings, "w", encoding="utf-8").write(text.replace('"../web/gradle/libs.versions.toml"', '"%s/ab_cloud-libs-shared/web/gradle/libs.versions.toml"' % ROOT))
    text = open(gradle, encoding="utf-8").read()
    open(gradle, "w", encoding="utf-8").write(text.replace('"../libs/', '"%s/ab_cloud-libs-shared/libs/' % ROOT))


def report(app, log, out):
    fams, found, lines, total, lib = families(), {}, {}, 0, 0
    for row in open(log, encoding="utf-8", errors="replace"):
        m = re.match(r"e: (?:file://)?(/[^:]+):(\d+):(\d+):? (.*)", row.strip())
        if not m:
            continue
        if "/%s/" % app not in m.group(1):
            lib += 1    # a shared lib's own source: the lib's gap, not this app's
            continue
        total += 1
        path, n, message = m.group(1), int(m.group(2)), m.group(4)
        if path not in lines:
            lines[path] = open(path, encoding="utf-8", errors="replace").read().split("\n") if os.path.isfile(path) else []
        src = lines[path][n - 1] if n - 1 < len(lines[path]) else ""
        imp = IMPORT.match(src)
        if not imp:
            continue   # a use of a name whose import already failed: counted in total only
        fqn = imp.group(1)
        fam = next(f for f, rx in fams if rx.search(fqn))
        e = found.setdefault(fam["id"], {"errors": 0, "imports": {}, "sample": "%s:%d import %s -> %s" % (os.path.relpath(path, ROOT), n, fqn, message)})
        e["errors"] += 1
        e["imports"][fqn] = e["imports"].get(fqn, 0) + 1
    for e in found.values():
        e["imports"] = [k for k, _ in sorted(e["imports"].items(), key=lambda kv: (-kv[1], kv[0]))[:8]]
    json.dump({"app": app, "errors": total, "shared_lib_errors": lib, "families": found, "kotlin_files": sum(1 for _ in sources(os.path.join(ROOT, app), (".kt",))),
               "gaps": gaps(app)}, open(out, "w"), indent=1)


if __name__ == "__main__":
    a = sys.argv[1:]
    if len(a) == 2 and a[0] == "gaps":
        print(json.dumps(gaps(a[1]), indent=1))
    elif len(a) == 3 and a[0] in ("package", "probe"):
        (package if a[0] == "package" else probe)(a[1], a[2])
    elif len(a) == 4 and a[0] == "report":
        report(a[1], a[2], a[3])
    else:
        print(__doc__); sys.exit(2)
