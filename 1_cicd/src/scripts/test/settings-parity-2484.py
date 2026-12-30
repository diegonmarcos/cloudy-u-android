#!/usr/bin/env python3
"""#2484 field-by-field parity of Profile and Apps Configs against the pages before Settings took them in.
The baseline (1_cicd/src/data/settings-parity-2484.json) holds every text literal of the Profile and Configs sources at the commit
before the shared Settings landed; each must still be in the Profile and Configs sources (a move between files is fine).
  settings-parity-2484.py          check
  settings-parity-2484.py write REF   rewrite the baseline from a git ref (once, at the pre-Settings commit)
"""
import json, os, re, subprocess, sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), *[".."] * 4))
DATA = "1_cicd/src/data/settings-parity-2484.json"
PICK = re.compile(r"/fleetconfigs/|/configs/|(Profile|Configs)[A-Za-z]*\.kt$")
SKIP = re.compile(r"/test/|androidTest|Test/|z_archive")
TOKEN = re.compile(r'//[^\n]*|/\*.*?\*/|"""(.*?)"""|"((?:\\.|[^"\\\n])*)"|\'(?:\\.|[^\'\\\n])+\'', re.S)


def literals(text):
    for m in TOKEN.finditer(text):
        s = m.group(1) if m.group(1) is not None else m.group(2)
        if s and re.search(r"[A-Za-z]{2}", s):
            yield s


def git(*a):
    return subprocess.run(["git", "-C", ROOT, *a], capture_output=True, text=True, check=True).stdout


def sources(ref=None):
    names = git(*(["ls-tree", "-r", "--name-only", ref] if ref else ["ls-files"])).splitlines()
    for n in names:
        if n.endswith(".kt") and PICK.search("/" + n) and not SKIP.search("/" + n):
            if ref:
                yield n, git("show", f"{ref}:{n}")
            elif os.path.isfile(os.path.join(ROOT, n)):
                yield n, open(os.path.join(ROOT, n), encoding="utf-8").read()


def missing(baseline, current):
    have = {s for _, t in current for s in literals(t)}
    return [(f, s) for f, ss in baseline.items() for s in ss if s not in have]


# texts whose page was removed on purpose, each with its ticket (never a way to hide a lost field)
REMOVED = {
    "home_configs": "#2499 Cloud Keyboard's Home tab left the bar: its rows are Apps Configs > Keyboard rows",
    "kb.home": "#2499 the Home tab's host page id",
}


def main():
    path = os.path.join(ROOT, DATA)
    if sys.argv[1:2] == ["write"]:
        base = {n: sorted(set(literals(t))) for n, t in sources(sys.argv[2])}
        with open(path, "w", encoding="utf-8") as f:
            json.dump({"_doc": f"#2484 Profile and Configs texts at {git('rev-parse', sys.argv[2]).strip()}", "files": base}, f, indent=1, ensure_ascii=False)
            f.write("\n")
        return 0
    base = json.load(open(path, encoding="utf-8"))["files"]
    now = list(sources())
    total = sum(len(v) for v in base.values())
    assert total > 500, f"baseline holds only {total} texts"
    # the check must still fail when a field goes missing
    probe = {"probe.kt": ["a field no page draws 2484"]}
    assert missing(probe, now), "a missing field is not reported"
    gone = [(f, s) for f, s in missing(base, now) if s not in REMOVED]
    for f, s in gone:
        print(f"FAIL {f}: {s!r} is in no Profile or Configs source")
    print(f"settings parity: {total} texts of {len(base)} files, {len(gone)} missing")
    return 1 if gone else 0


if __name__ == "__main__":
    sys.exit(main())
