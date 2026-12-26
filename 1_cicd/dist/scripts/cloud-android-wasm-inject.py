# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-wasm-inject.py ───
#!/usr/bin/env python3
"""cloud-android-wasm-inject -- #2216 S6: ONE ship builds both artifacts. The wasm job of every shared app lives in that app's own ship workflow.

  cloud-android-wasm-inject.py inject <repo-root>   rewrite 1_cicd/src/cicd/ship-<name>.yml of every shared app
  cloud-android-wasm-inject.py check  <repo-root>   exit 1 if any would change

Called by cloud-android-ship-repo-workflow-engine.sh, before the lint injection. An app whose build.json::web declares kind wasm with shared true
(its wasm is compiled from its own src/commonMain through the generated web root) gets, in its ship-<name>.yml:
  - the fenced job block (`# ── WASM-MANAGED` .. `# ── end WASM-MANAGED ──`) at the end of `jobs:`: one job that calls the reusable
    1_cicd/src/cicd/_ship-wasm.yml (build, parity, publish) with the app's declared asset, portal slug and size budget;
  - one `on.push.paths` line per wasm input no positive entry already watches (cloud-android-web-root.py inputs), each ending in `# wasm-managed`.
An app that is not shared is stripped of both. The fence and the marked lines are dropped from the APK publish identity
(cloud-android-source-identity.sh) and from the engine's trigger sync, so injecting or changing them republishes no APK.
"""
import glob, importlib.util, json, os, re, sys

BEG = "  # ── WASM-MANAGED"
END = "  # ── end WASM-MANAGED ──"
MARK = "# wasm-managed"
BLOCK = """  # ── WASM-MANAGED: injected by cloud-android-wasm-inject.py from @APP_DIR@/build.json::web (#2216); edit that, never this block ──
  # The Kotlin/Wasm of the same commit, compiled from the app's own source; it publishes only when its parity job is green and never holds the APK back.
  wasm:
    name: "Kotlin/Wasm of the same commit (@APP_NAME@)"
    uses: ./.github/workflows/_ship-wasm.yml
    with:
      app_dir: @APP_DIR@
      app_name: @APP_NAME@
      asset: @ASSET@
      portal_slug: @PORTAL_SLUG@
      size_budget_mb: @SIZE_BUDGET@
    secrets: inherit
  # ── end WASM-MANAGED ──
"""


def web_root_module(root):
    spec = importlib.util.spec_from_file_location("web_root", os.path.join(root, "1_cicd/src/scripts/cloud-android-web-root.py"))
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    return m


def strip(lines):
    out, i = [], 0
    while i < len(lines):
        if lines[i].startswith(BEG):
            while i < len(lines) and not lines[i].startswith(END):
                i += 1
            i += 1
            continue
        if lines[i].rstrip().endswith(MARK):
            i += 1
            continue
        out.append(lines[i]); i += 1
    return out


def glob_re(p):
    out, i = "", 0
    while i < len(p):
        if p.startswith("**", i):
            out += ".*"; i += 2; continue
        out += {"*": "[^/]*", "?": "[^/]"}.get(p[i], re.escape(p[i])); i += 1
    return re.compile(out + r"\Z")


def watched(entries, path):
    """True when a positive entry already fires for a change under [path] (the last matching entry decides, as on GitHub)."""
    probe = path.rstrip("/") + "/x"
    hit = False
    for e in entries:
        neg = e.startswith("!")
        rx = glob_re(e[1:] if neg else e)
        if rx.match(probe) or rx.match(path):
            hit = not neg
    return hit


def render(root, wr, name, lines):
    base = strip(lines)
    text = "\n".join(base)
    m = re.search(r"^  WORK_DIR:\s*(\S+)\s*$", text, re.M)
    app = m.group(1) if m else None
    if not app or not os.path.isfile(os.path.join(root, app, "build.json")):
        return base
    cfg = json.load(open(os.path.join(root, app, "build.json")))
    if not wr.is_shared(cfg) or name != "ship-%s.yml" % cfg.get("name"):
        return base
    web = cfg["web"]
    missing = [k for k in ("gh_asset", "portal_slug", "size_budget_mb", "entry") if not web.get(k)
               # #2351 a partial app with no screen on the web yet has no root composable to call
               and not (k == "entry" and web.get("partial") is True and not web.get("screens_on_web"))]
    if missing:
        raise SystemExit("cloud-android-wasm-inject: %s/build.json::web (shared) needs %s" % (app, ", ".join(missing)))
    # the paths: every wasm input no positive entry watches yet
    start = next((i for i, l in enumerate(base) if l.strip() == "paths:" and i > 0), None)
    if start is None:
        raise SystemExit("cloud-android-wasm-inject: %s has no on.push.paths" % name)
    end = next((i for i in range(start + 1, len(base)) if base[i].strip() and not base[i].startswith("      ")), len(base))
    entries = [mm.group(1) for mm in (re.match(r'^      - "([^"]+)"', l) for l in base[start + 1:end]) if mm]
    add = []
    # #870 shared fleet data is hashed into the page, never watched (the isolation guard refuses it) unless the app declares it explicit
    iso = os.path.join(root, "1_cicd/src/data/rebuild-isolation.json")
    explicit = (json.load(open(iso)).get("explicit_inputs") or {}).get(app, []) if os.path.isfile(iso) else []
    for p in wr.inputs(root, app):
        if p.startswith(("aa_cloud-superapp/data/", "data/")) and p not in explicit:
            continue
        if not watched(entries, p):
            add.append('      - "%s"  %s' % (p if os.path.isfile(os.path.join(root, p)) else p.rstrip("/") + "/**", MARK))
    # before the trailing `!` exclusions, so an exclusion still applies after them
    first_neg = next((i for i in range(start + 1, end) if re.match(r'^      - "!', base[i])), end)
    base = base[:first_neg] + add + base[first_neg:]
    block = BLOCK
    for k, v in {"APP_DIR": app, "APP_NAME": cfg["name"], "ASSET": web["gh_asset"], "PORTAL_SLUG": web["portal_slug"],
                 "SIZE_BUDGET": str(web["size_budget_mb"])}.items():
        block = block.replace("@%s@" % k, v)
    while base and base[-1] == "":
        base.pop()
    return base + block.rstrip("\n").split("\n")


def main(a):
    if len(a) != 2 or a[0] not in ("inject", "check"):
        print(__doc__); return 2
    root = a[1]
    wr = web_root_module(root)
    bad = 0
    for f in sorted(glob.glob(os.path.join(root, "1_cicd/src/cicd/ship-*.yml"))):
        old = open(f).read()
        lines = old.split("\n")[:-1] if old.endswith("\n") else old.split("\n")
        new = "\n".join(render(root, wr, os.path.basename(f), lines)) + "\n"
        if new != old:
            if a[0] == "check":
                print("wasm inject: %s would change" % os.path.basename(f)); bad = 1
            else:
                open(f, "w").write(new)
    return bad


if __name__ == "__main__":
    sys.dont_write_bytecode = True
    sys.exit(main(sys.argv[1:]))
