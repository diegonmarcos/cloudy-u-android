#!/usr/bin/env bash
# #2207 THE PARITY LIST that drives the flip: every declared leaf page of build.json::ui.sections against the sections the wasm page renders for real
# (RENDERED_SECTIONS in web/src/wasmJsMain/.../web/Main.kt). Prints "N of M"; `--flip` (the check the flip needs) fails until N == M.
#   test-c3-web-parity.sh          report (exit 0)
#   test-c3-web-parity.sh --flip   exit 1 while a declared page does not render on wasm
set -u
A="$(cd "$(dirname "$0")/.." && pwd)"
python3 - "$A" "${1:-}" <<'PY'
import json, re, sys
a, mode = sys.argv[1], sys.argv[2]
ui = json.load(open(a + "/build.json"))["ui"]
main = open(a + "/web/src/wasmJsMain/kotlin/com/diegonmarcos/cloudc3/web/Main.kt").read()
rendered = set(re.findall(r'"([a-z_0-9]+)"', re.search(r"RENDERED_SECTIONS = setOf\(([^)]*)\)", main).group(1)))
# #2358 the pages the web renders on their own, outside a rendered section (RENDERED_PAGES)
single = set(re.findall(r'"([A-Za-z_0-9-]+)"', re.search(r"RENDERED_PAGES = setOf\(([^)]*)\)", main).group(1)))
def leaves(ps):
    for p in ps:
        if p.get("pages"): yield from leaves(p["pages"])
        else: yield p["id"]
tot, done, rows = 0, 0, []
for s in ui["sections"]:
    ids = list(leaves(s.get("pages", [])))
    n = len(ids)
    if s["id"] == "home": continue
    # #2358 the Containers Table pages are drawn by their declared kind / id (Main.kt tableScope), not listed one by one
    tables = set()
    if "fun tableScope(" in main:
        def kinds(ps):
            for p in ps:
                if p.get("pages"): yield from kinds(p["pages"])
                else: yield p["id"], p.get("kind", "")
        for i, k in kinds(s.get("pages", [])):
            if (s["id"] == "projects" and k == "link" and "LinkPageScreen(" in main) or (s["id"] == "containers" and i.endswith("_table")) or (s["id"] == "projects" and '"%s" -> ' % k in main and k in ("repos", "project_table", "svc_table")):
                tables.add(i)
    alone = [i for i in ids if i in single or i in tables]
    tot += n; ok = s["id"] in rendered; done += n if ok else len(alone)
    rows.append("  %-9s %3d pages  %s" % (s["id"], n, "renders" if ok else "NOT on wasm" + (" (renders alone: %s)" % ", ".join(alone) if alone else "")))
print("\n".join(rows)); print("web parity: %d of %d declared pages render on wasm" % (done, tot))
sys.exit(1 if mode == "--flip" and done != tot else 0)
PY
