# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-fleet-hashes.py ───
#!/usr/bin/env python3
"""#2306 content-addressed copies of the served fleet datasets (raw.githubusercontent cannot send our Cache-Control).

Usage: cloud-android-fleet-hashes.py write|check [ROOT]
  write  for every dataset data/fleet/manifest.json serves: data/fleet/<name>.<sha256>.json beside the plain name (which keeps
         resolving for older builds), older hashed copies removed, and data/fleet/hashes.json rewritten
  check  exit 1 when the index or a hashed copy differs from what `write` would produce
data/fleet/hashes.json holds names, hashes and sizes only. A client reads it, then fetches the hashed file and verifies it, so a
dataset is at most as stale as the index (raw caches 300 s). Never edit either by hand.
"""
import hashlib
import json
import os
import re
import sys

INDEX = "data/fleet/hashes.json"
HASHED = re.compile(r"\.[0-9a-f]{64}\.json$")


def datasets(root):
    """(index key, hashed-copy stem, source path) of every served dataset."""
    with open(os.path.join(root, "data/fleet/manifest.json"), encoding="utf-8") as f:
        m = json.load(f)
    for name, e in m["shared"].items():
        yield "shared/" + name, "data/fleet/" + name, e.get("source") or "data/fleet/%s.json" % name
    for pkg, names in m.get("apps", {}).items():
        for name in names:
            stem = "data/fleet/app/%s/%s" % (pkg, name)
            yield "app/%s/%s" % (pkg, name), stem, stem + ".json"


def expected(root):
    """(index text, {hashed path: bytes})."""
    files, copies = {}, {}
    for key, stem, src in datasets(root):
        with open(os.path.join(root, src), "rb") as f:
            body = f.read()
        sha = hashlib.sha256(body).hexdigest()
        files[key] = {"sha256": sha, "size": len(body)}
        copies["%s.%s.json" % (stem, sha)] = body
    return json.dumps({"schemaVersion": 1, "files": files}, indent=1, sort_keys=True) + "\n", copies


def present(root):
    for d, _, names in os.walk(os.path.join(root, "data/fleet")):
        for n in names:
            if HASHED.search(n):
                yield os.path.relpath(os.path.join(d, n), root).replace(os.sep, "/")


def read(path):
    try:
        with open(path, "rb") as f:
            return f.read()
    except OSError:
        return None


def main():
    cmd = sys.argv[1] if len(sys.argv) > 1 else ""
    if cmd not in ("write", "check"):
        sys.exit("usage: cloud-android-fleet-hashes.py write|check [ROOT]")
    root = sys.argv[2] if len(sys.argv) > 2 else "."
    index, copies = expected(root)
    stale = sorted(set(present(root)) - set(copies))
    drift = sorted(p for p, b in copies.items() if read(os.path.join(root, p)) != b)
    if read(os.path.join(root, INDEX)) != index.encode():
        drift.append(INDEX)
    if cmd == "check":
        for p in drift:
            print("DRIFT %s differs from its dataset" % p)
        for p in stale:
            print("DRIFT %s is a hashed copy of no current dataset" % p)
        if drift or stale:
            print("run: python3 1_cicd/src/scripts/cloud-android-fleet-hashes.py write")
        return 1 if drift or stale else 0
    for p in stale:
        os.remove(os.path.join(root, p))
    for p in drift:
        os.makedirs(os.path.dirname(os.path.join(root, p)), exist_ok=True)   # #2525 a nested shared name (tools/sensors)
        with open(os.path.join(root, p), "wb") as f:
            f.write(index.encode() if p == INDEX else copies[p])
    print("fleet hashes: %d datasets, %d written, %d removed" % (len(copies), len(drift), len(stale)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
