# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-vault-names-guard.py ───
#!/usr/bin/env python3
"""#2475 no name of the private notes vault in the public tree (and so in no public APK or web bundle, which are built from it).

The names are read from the PRIVATE copies cloud-me-api serves (cloud-me-pvt-configs fleet-data/1/personal/repos-{roadmap-tree,
vault-rows}.json, checked out by the fleet-private action); none is written here, and a finding prints file and line only,
never the name (CI logs are public). Checked: every numbered folder name (`1.2_x`), and every folder label long and specific
enough not to be an ordinary word (12+ characters with a hyphen or a space).

  cloud-android-vault-names-guard.py [--root DIR] [--data DIR]      exit 1 on a finding or on private data it cannot read
"""
import json, os, re, subprocess, sys

FILES = ("repos-roadmap-tree.json", "repos-vault-rows.json")
NUMBERED = re.compile(r"^\d+(\.\d+)*_.")


def names(data):
    found = set()

    def walk(o):
        if isinstance(o, dict):
            for k, v in o.items():
                if isinstance(v, str):
                    last = v.split("/")[-1]
                    if k in ("name", "path", "separator") and NUMBERED.match(last):
                        found.add(last)
                    if k == "label" and len(v) >= 12 and ("-" in v or " " in v):
                        found.add(v)
                walk(v)
        elif isinstance(o, list):
            for v in o:
                walk(v)

    for f in FILES:
        walk(json.load(open(os.path.join(data, f), encoding="utf-8")))
    return found


def findings(root, found):
    ls = subprocess.run(["git", "-C", root, "ls-files", "-z"], capture_output=True, text=True, check=True).stdout
    for rel in filter(None, ls.split("\0")):
        path = os.path.join(root, rel)
        if not os.path.isfile(path) or os.path.islink(path):
            continue
        with open(path, encoding="utf-8", errors="ignore") as fh:
            text = fh.read()
        # a plain substring test first: one regex over every name and every file takes minutes on this tree
        here = [n for n in found if n in text or n in rel]
        if not here:
            continue
        rx = re.compile(r"(?<![A-Za-z0-9.])(?:" + "|".join(map(re.escape, sorted(here, key=len, reverse=True))) + r")(?![A-Za-z0-9_-])")
        if rx.search(rel):
            yield rel, 0
        for m in rx.finditer(text):
            yield rel, text.count("\n", 0, m.start()) + 1


def main(argv):
    root = argv[argv.index("--root") + 1] if "--root" in argv else os.getcwd()
    data = argv[argv.index("--data") + 1] if "--data" in argv else os.path.join(root, ".fleet-private", "fleet-data", "1", "personal")
    try:
        found = names(data)
    except (OSError, ValueError) as e:
        print("vault-names-guard: the private names cannot be read (%s): nothing was checked" % type(e).__name__)
        return 1
    if len(found) < 20:
        print("vault-names-guard: only %d private names read: the data is not the vault's" % len(found))
        return 1
    hits = sorted(set(findings(root, found)))
    for rel, line in hits:
        print("FAIL %s:%d holds a private vault folder name" % (rel, line))
    print("vault-names-guard: %d name(s) checked, %d finding(s)" % (len(found), len(hits)))
    return 1 if hits else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
