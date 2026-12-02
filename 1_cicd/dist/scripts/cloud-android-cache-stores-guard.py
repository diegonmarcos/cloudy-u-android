# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-cache-stores-guard.py ───
#!/usr/bin/env python3
"""
cloud-android-cache-stores-guard — #2030 every app's on-device stores are declared in build.json::background_network.stores[]
and shown by name in Configs > Cache & Data (libs:ui-nav-bars FleetCacheStores).

DECLARATION  1_cicd/src/data/cache-stores.json (rollout order, the apps whose declaration is done, the path roots, the lib needles)

  S0  the lib still holds the declared-stores page: FleetCacheStores (1 MB undeclared threshold, undeclared()), the detail hook,
      CacheStoreDecl parsed from the baked `cache_stores`, fleet-configs.gradle baking build.json::background_network.stores
  S1  every declared store (any app): id a unique lower-case slug; path relative, no `..`, first segment a path root or another
      first-level folder of the data directory; what, refetch_cost and invalidation non-empty text; survives_update a boolean
  S2  every app named in `required` declares at least one store
  S3  UNDECLARED FOLDER: in an app that declares stores, every folder or database its main sources name literally
      (File(cacheDir|filesDir|noBackupFilesDir|externalCacheDir, "x"), getDir("x"), getDatabasePath("x"),
      Room.databaseBuilder(.., "x"), getExternalFilesDir("x")) is covered by a declared store. CI cannot measure the phone, so this
      is the static half of the rule; the page marks any folder over 1 MB that no store covers as 'undeclared' on the device.
  S4  every app named in `order` and `required` is a real app

USAGE  cloud-android-cache-stores-guard.py [ROOT]      EXIT 0 ok · 1 at least one violation
"""
import json
import os
import re
import sys

DATA = "1_cicd/src/data/cache-stores.json"
SKIP_DIRS = {"build", ".git", "node_modules", ".gradle", "test", "androidTest", "target", "dist", "upstream", "vendor"}
SLUG = re.compile(r"^[a-z0-9][a-z0-9_-]*$")
SEGMENT = re.compile(r"^[A-Za-z0-9._*-]+$")

BASE = r"(?:[\w.]+\.)?"
PATTERNS = [
    (re.compile(r"File\(\s*" + BASE + r"(?:cacheDir|getCacheDir\(\))\s*,\s*\"([^\"$]+)\""), "cache/"),
    (re.compile(r"File\(\s*" + BASE + r"(?:filesDir|getFilesDir\(\))\s*,\s*\"([^\"$]+)\""), "files/"),
    (re.compile(r"File\(\s*" + BASE + r"(?:noBackupFilesDir|getNoBackupFilesDir\(\))\s*,\s*\"([^\"$]+)\""), "no_backup/"),
    (re.compile(r"File\(\s*" + BASE + r"(?:externalCacheDir|getExternalCacheDir\(\))!*\s*,\s*\"([^\"$]+)\""), "external_cache/"),
    (re.compile(r"\bgetDir\(\s*\"([^\"$/]+)\""), "app_"),
    (re.compile(r"\bgetDatabasePath\(\s*\"([^\"$]+)\""), "databases/"),
    # the name is the builder's own last argument: no block or statement in between (a thread named "db-warmup" further on is not a database)
    (re.compile(r"\bdatabaseBuilder\([^;{}]*?,\s*\"([^\"$]+)\"\s*,?\s*\)", re.S), "databases/"),
    (re.compile(r"\bgetExternalFilesDir\(\s*\"([^\"$]+)\""), "external_files/"),
]


def load(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def apps_of(root):
    return [d for d in sorted(os.listdir(root)) if re.match(r"^a[acd]_", d) and os.path.isfile(os.path.join(root, d, "build.json"))]


def stores_of(app_json):
    bn = app_json.get("background_network")
    if not isinstance(bn, dict):
        return None
    st = bn.get("stores")
    return st if isinstance(st, list) else None


def glob_match(pat, seg):
    return re.fullmatch("[^/]*".join(re.escape(p) for p in pat.split("*")), seg) is not None


def covers(decl, path):
    d = [s for s in decl.strip("/").split("/") if s]
    p = [s for s in path.strip("/").split("/") if s]
    if not d or not p:
        return False
    return all(glob_match(d[i], p[i]) for i in range(min(len(d), len(p))))


def named_paths(app_dir):
    """Every folder or database the app's main sources name literally, with the file that names it."""
    out = []
    for base, dirs, files in os.walk(app_dir):
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS and not d.startswith(".")]
        for fn in files:
            if not fn.endswith((".kt", ".java")):
                continue
            p = os.path.join(base, fn)
            try:
                src = open(p, encoding="utf-8", errors="replace").read()
            except OSError:
                continue
            for rx, prefix in PATTERNS:
                for m in rx.finditer(src):
                    out.append((prefix + m.group(1).strip("/"), os.path.relpath(p, app_dir)))
    return out


def check(root):
    errs = []
    data = load(os.path.join(root, DATA))
    roots = set(data.get("path_roots", []))
    apps = apps_of(root)

    # S0 the lib
    for rel, needles in data.get("lib_needles", {}).items():
        try:
            src = open(os.path.join(root, rel), encoding="utf-8").read()
        except OSError:
            errs.append(f"S0 {rel} is missing")
            continue
        for n in needles:
            if n not in src:
                errs.append(f"S0 {rel} no longer holds `{n}`")

    # S4 names
    for key in ("order", "required"):
        for a in data.get(key, []):
            if a not in apps:
                errs.append(f"S4 {DATA}::{key} names {a}, which is no app")

    for app in apps:
        try:
            aj = load(os.path.join(root, app, "build.json"))
        except (OSError, ValueError) as e:
            errs.append(f"S1 {app}/build.json does not parse: {e}")
            continue
        stores = stores_of(aj)
        if stores is None:
            if app in data.get("required", []):
                errs.append(f"S2 {app} is required to declare background_network.stores and declares none")
            continue
        if not stores and app in data.get("required", []):
            errs.append(f"S2 {app} is required to declare background_network.stores and the list is empty")
        seen = set()
        for i, st in enumerate(stores):
            where = f"S1 {app}/build.json::background_network.stores[{i}]"
            if not isinstance(st, dict):
                errs.append(f"{where} is not an object")
                continue
            sid = st.get("id", "")
            if not isinstance(sid, str) or not SLUG.match(sid):
                errs.append(f"{where}: id {sid!r} is not a lower-case slug")
            elif sid in seen:
                errs.append(f"{where}: id {sid} is declared twice")
            seen.add(sid)
            path = st.get("path", "")
            segs = [s for s in path.strip("/").split("/")] if isinstance(path, str) else []
            if not isinstance(path, str) or not path.strip("/"):
                errs.append(f"{where} ({sid}): no path")
            elif path.startswith("/") or ".." in segs or not all(SEGMENT.match(s) for s in segs):
                errs.append(f"{where} ({sid}): path {path!r} must be relative to the data directory, plain segments, no ..")
            elif segs[0] not in roots and not re.match(r"^[A-Za-z0-9._*-]+$", segs[0]):
                errs.append(f"{where} ({sid}): path {path!r} starts outside the data directory")
            for k in ("what", "refetch_cost", "invalidation"):
                v = st.get(k)
                if not isinstance(v, str) or not v.strip():
                    errs.append(f"{where} ({sid}): {k} is empty")
            if not isinstance(st.get("survives_update"), bool):
                errs.append(f"{where} ({sid}): survives_update must be true or false")
        # S3 undeclared folders named by the sources
        decls = [st.get("path", "") for st in stores if isinstance(st, dict) and isinstance(st.get("path"), str)]
        reported = set()
        for path, src in named_paths(os.path.join(root, app)):
            if path in reported or any(covers(d, path) for d in decls):
                continue
            reported.add(path)
            errs.append(f"S3 {app}: {src} names {path}, which no store in background_network.stores covers (undeclared folder)")
    return errs


def main():
    root = sys.argv[1] if len(sys.argv) > 1 else os.getcwd()
    errs = check(root)
    for e in errs:
        print("FAIL " + e)
    if errs:
        print(f"cache-stores guard: {len(errs)} violation(s)")
        return 1
    data = load(os.path.join(root, DATA))
    declared = [a for a in apps_of(root) if stores_of(load(os.path.join(root, a, "build.json"))) is not None]
    print(f"cache-stores guard: ok ({len(declared)} app(s) declare stores; required: {len(data.get('required', []))})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
