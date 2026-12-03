#!/bin/sh
# #2030 this app's Configs > Cache & Data names its stores: build.json::background_network.stores[] declares every on-device folder
# the app's sources name, each with what it holds, refetch cost, invalidation rule and whether it survives an update, and the
# stores this app is known for are there by id.
#
#   D  declaration: at least one store; ids unique lower-case slugs; paths relative to the data directory; what, refetch_cost and
#      invalidation non-empty; survives_update a boolean (the same rules as 1_cicd/src/scripts/cloud-android-cache-stores-guard.py)
#   C  coverage: every folder or file the app's main sources name (the guard's own scan) is covered by a declared store
#   K  the app's known stores (KNOWN below) are declared by id
#   MUT each property, broken on a copy of build.json, turns this tester red; a mutation that leaves it green fails it ("hollow").
#
# The SAME file is in every app that has no JVM test of its declaration; it picks its app from the directory it lives in.
set -u
DIR="$(cd "$(dirname "$0")/.." && pwd)"
exec python3 - "$DIR" <<'PY'
import copy, importlib.util, json, os, re, sys

DIR = sys.argv[1]
APP = os.path.basename(DIR)
ROOT = os.path.dirname(DIR)
KNOWN = {
    "ac_cloud-myterminal": ["ssh-key", "self-update-apk", "webview", "crashes", "telemetry"],
    "ac_cloud-dialer": ["mms-staging", "crashes", "telemetry"],
}
spec = importlib.util.spec_from_file_location("g", os.path.join(ROOT, "1_cicd/src/scripts/cloud-android-cache-stores-guard.py"))
g = importlib.util.module_from_spec(spec); spec.loader.exec_module(g)
roots = set(json.load(open(os.path.join(ROOT, g.DATA), encoding="utf-8")).get("path_roots", []))
named = sorted(set(p for p, _ in g.named_paths(DIR)))
known = KNOWN.get(APP, [])

def problems(bj):
    out = []
    st = g.stores_of(bj)
    if not st:
        return ["D no background_network.stores"]
    ids = [s.get("id") for s in st if isinstance(s, dict)]
    for s in st:
        sid = s.get("id", "")
        if not isinstance(sid, str) or not g.SLUG.match(sid): out.append(f"D id {sid!r} is not a slug")
        p = s.get("path", "")
        segs = p.strip("/").split("/") if isinstance(p, str) else []
        if not isinstance(p, str) or not p.strip("/") or p.startswith("/") or ".." in segs or not all(g.SEGMENT.match(x) for x in segs):
            out.append(f"D {sid}: path {p!r}")
        for k in ("what", "refetch_cost", "invalidation"):
            if not isinstance(s.get(k), str) or not s.get(k).strip(): out.append(f"D {sid}: {k} is empty")
        if not isinstance(s.get("survives_update"), bool): out.append(f"D {sid}: survives_update is not a boolean")
    if len(ids) != len(set(ids)): out.append("D an id is declared twice")
    decls = [s.get("path", "") for s in st if isinstance(s, dict)]
    for n in named:
        if not any(g.covers(d, n) for d in decls): out.append(f"C {n} is named by the sources and no store covers it")
    for k in known:
        if k not in ids: out.append(f"K {k} is not declared")
    return out

bj = json.load(open(os.path.join(DIR, "build.json"), encoding="utf-8"))
fails = 0
real = problems(bj)
for p in real: print("FAIL   " + p)
print(("ok     " if not real else "FAIL   ") + f"{APP}: {len(g.stores_of(bj) or [])} store(s) declared, {len(named)} named folder(s) covered, {len(known)} known store(s)")
fails += len(real)

def mutant(label, fn):
    global fails
    m = copy.deepcopy(bj); fn(m["background_network"]["stores"])
    if problems(m): print("ok     MUT " + label)
    else: print("FAIL   MUT " + label + " left the tester green (hollow)"); fails += 1

st0 = g.stores_of(bj) or []
if st0:
    mutant("a store's what blanked", lambda st: st[0].__setitem__("what", " "))
    mutant("survives_update as a string", lambda st: st[0].__setitem__("survives_update", "yes"))
    mutant("a path that leaves the data directory", lambda st: st[0].__setitem__("path", "../x"))
    mutant("an id declared twice", lambda st: st.append(copy.deepcopy(st[0])))
    if named:
        n0 = named[0]
        mutant(f"the store covering {n0} dropped", lambda st: st.__init__([s for s in st if not g.covers(s.get("path", ""), n0)]))
    if known:
        mutant(f"known store {known[0]} dropped", lambda st: st.__init__([s for s in st if s.get("id") != known[0]]))
    mutant("every store dropped", lambda st: st.clear())
print(f"test-cache-stores-2030 ({APP}): {fails} failure(s)")
sys.exit(1 if fails else 0)
PY
