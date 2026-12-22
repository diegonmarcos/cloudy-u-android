# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-openrouter-callers-guard.py ───
#!/usr/bin/env python3
"""cloud-android-openrouter-callers-guard -- #2217 slice A1: the inventory of every file that reaches OpenRouter.

The fleet is moving every OpenRouter call to the C3 ML Routing gateway (c3-ml-routing-api). A grep is not proof that the
list of callers is complete, so the list is DATA (1_cicd/src/data/openrouter-callers.json) and this guard holds it:

  R1  every tracked file matching one of the declared patterns (the openrouter.ai host, the key's names, the backend
      classes that send it) is listed, so a NEW caller fails the push until it is declared (and switched);
  R2  every listed file exists and still matches, so a caller that was switched is removed from the list;
  R3  every entry has a declared class (direct, relay, catalogue, key, mention, reference);
  R4  the runtime classes are RATCHETED: their counts equal the declared ceilings, so the list may only shrink
      (more = a new caller; fewer = lower the ceiling in the same commit);
  R5  a test, doc or CI path is never a runtime class, and a main-source Kotlin/Java file is never `reference`;
  R6  every direct, relay or key entry says where its key comes from today (key_source) and which slice switches it;
  R7  no path is listed twice, and the list is sorted.

  cloud-android-openrouter-callers-guard.py [ROOT] [--data FILE]    exit 1 naming every violation
Files come from `git ls-files` when ROOT is a git checkout, else from a directory walk (the tester's fixtures).
"""
import json
import os
import re
import subprocess
import sys

RUNTIME = ("direct", "relay", "catalogue", "key")
CLASSES = RUNTIME + ("mention", "reference")
NEEDS_SOURCE = ("direct", "relay", "key")


def files_of(root):
    if os.path.exists(os.path.join(root, ".git")):
        out = subprocess.run(["git", "ls-files", "-z"], cwd=root, check=True, capture_output=True).stdout
        return [f for f in out.decode().split("\0") if f]
    acc = []
    for d, _, fs in os.walk(root):
        for f in fs:
            acc.append(os.path.relpath(os.path.join(d, f), root).replace(os.sep, "/"))
    return sorted(acc)


def hits(root, rel, pat):
    p = os.path.join(root, rel)
    if not os.path.isfile(p) or os.path.islink(p):
        return False
    try:
        with open(p, "rb") as h:
            data = h.read()
    except OSError:
        return False
    if b"\0" in data[:4096]:
        return False
    return pat.search(data.decode("utf-8", "replace")) is not None


def main(argv):
    a = list(argv)
    data_path = None
    if "--data" in a:
        i = a.index("--data")
        data_path = a[i + 1]
        del a[i:i + 2]
    root = a[0] if a else "."
    data_path = data_path or os.path.join(root, "1_cicd", "src", "data", "openrouter-callers.json")
    d = json.load(open(data_path))
    pat = re.compile("|".join("(?:%s)" % p for p in d["patterns"]))
    excl = re.compile(d["exclude_re"])
    test_re = re.compile(d["test_path_re"])
    main_code_re = re.compile(d["main_code_re"])
    own = {os.path.relpath(os.path.abspath(data_path), os.path.abspath(root)).replace(os.sep, "/"),
           "1_cicd/src/scripts/cloud-android-openrouter-callers-guard.py",
           "1_cicd/src/scripts/test/openrouter-callers-guard.test.sh"}
    bad = []

    found = {f for f in files_of(root) if not excl.search(f) and f not in own and hits(root, f, pat)}
    entries = d["callers"]
    paths = [e["path"] for e in entries]
    listed = set(paths)

    for f in sorted(found - listed):
        bad.append("R1 %s names OpenRouter (host, key or backend) and is not in openrouter-callers.json: declare it with its class, "
                   "or switch it to the gateway" % f)
    for e in entries:
        if e["path"] not in found:
            bad.append("R2 %s is listed but no longer reaches OpenRouter (or is gone): remove the entry and lower its class ceiling" % e["path"])
        if e.get("class") not in CLASSES:
            bad.append("R3 %s has class %r, not one of %s" % (e["path"], e.get("class"), ", ".join(CLASSES)))
            continue
        if e["class"] in RUNTIME and test_re.search(e["path"]):
            bad.append("R5 %s is a test, doc or CI path and cannot be the runtime class %s" % (e["path"], e["class"]))
        if e["class"] == "reference" and main_code_re.search(e["path"]):
            bad.append("R5 %s is main-source code and cannot be `reference` (use mention when it only names OpenRouter in a comment)" % e["path"])
        if e["class"] in NEEDS_SOURCE:
            for k in ("key_source", "switch"):
                if not str(e.get(k, "")).strip():
                    bad.append("R6 %s (%s) must say %s" % (e["path"], e["class"], k))
    for c in RUNTIME:
        n = sum(1 for e in entries if e.get("class") == c)
        ceil = d["ratchet"].get(c)
        if ceil is None:
            bad.append("R4 no ceiling declared for class %s" % c)
        elif n > ceil:
            bad.append("R4 %d %s entries, ceiling %d: a new OpenRouter caller (the list only shrinks; route it through the gateway)" % (n, c, ceil))
        elif n < ceil:
            bad.append("R4 %d %s entries, ceiling %d: lower the ceiling to %d in the same commit (the ratchet only goes down)" % (n, c, ceil, n))
    for p in sorted({p for p in paths if paths.count(p) > 1}):
        bad.append("R7 %s is listed twice" % p)
    if paths != sorted(paths):
        bad.append("R7 callers are not sorted by path")

    for b in bad:
        print("FAIL " + b)
    counts = {c: sum(1 for e in entries if e.get("class") == c) for c in CLASSES}
    print("openrouter-callers: %d files reach OpenRouter, %d listed; %s; %d problem(s)"
          % (len(found), len(entries), ", ".join("%s %d" % kv for kv in counts.items()), len(bad)))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
