# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-robolectric-cache.py ───
#!/usr/bin/env python3
"""Inject (or check) the robolectric-cache step before every JVM unit-test step.

  inject ROOT   rewrite 1_cicd/src/cicd/ship-*.yml so every step that runs the JVM unit
                suite is preceded by the managed block below (idempotent)
  check  ROOT   fail, naming the file, when any ship workflow under 1_cicd/src/cicd,
                1_cicd/dist/cicd or .github/workflows has such a step without the
                block right before it
  sync   ROOT   `inject` applied to all three directories in place (for a change of
                this injector alone: the copies follow without a full regeneration)

Why: see 1_cicd/src/actions/robolectric-cache/action.yml (#2024). Robolectric
fetches android-all from Maven Central at test time, outside every CI cache, and a
429 there failed the SuperApp arm64 ship four times in one morning. Run by
cloud-android-ship-repo-workflow-engine.sh, so a new ship workflow gets the step on
generation, and `check` runs in generated-up-to-date.

A unit-test step is one whose `run:` calls the test engine's `unit` mode or names a
*UnitTest build task. Comment lines do not count.
"""
import glob, os, re, sys

BEG = "      # ── MANAGED-ROBOLECTRIC-CACHE: injected by cloud-android-robolectric-cache.py ──"
END = "      # ── end MANAGED-ROBOLECTRIC-CACHE ──"
BLOCK = [
    BEG,
    "      # Robolectric downloads android-all from Maven Central at TEST time, into ~/.m2 (no build",
    "      # cache holds it). Restored here so the unit step fetches nothing; keyed on the app's declared",
    "      # Robolectric versions and SDK levels. Edit 1_cicd/src/scripts/cloud-android-robolectric-cache.py",
    "      # and 1_cicd/src/actions/robolectric-cache/action.yml, never this block.",
    "      - name: Cache Robolectric android-all (fetched from Maven Central at test time)",
    "        uses: ./.github/actions/robolectric-cache",
    END,
]
UNIT = re.compile(r"cloud-android-test-engine\.sh\s+unit\b|\b[A-Za-z:]*UnitTest\b")
DIRS = ("1_cicd/src/cicd", "1_cicd/dist/cicd", ".github/workflows")


def strip_managed(lines):
    out, i = [], 0
    while i < len(lines):
        if lines[i] == BEG:
            while i < len(lines) and lines[i] != END:
                i += 1
            i += 1
            continue
        out.append(lines[i]); i += 1
    return out


def unit_steps(lines):
    """Start index of every 6-space step that runs the JVM unit suite."""
    starts = [i for i, l in enumerate(lines) if l.startswith("      - ")]
    found = []
    for n, s in enumerate(starts):
        e = starts[n + 1] if n + 1 < len(starts) else len(lines)
        # the step ends where the indentation falls back (the next job, the end of `steps:`)
        k = s + 1
        while k < e and (not lines[k].strip() or lines[k].startswith("        ") or lines[k].startswith("      #")):
            k += 1
        body = [l for l in lines[s:k] if not l.lstrip().startswith("#")]
        if any(UNIT.search(l) for l in body):
            found.append(s)
    return found


def render(text):
    lines = strip_managed(text.split("\n"))
    for s in reversed(unit_steps(lines)):
        # above the step's own leading comment lines, so the comment stays with its step
        at = s
        while at > 0 and lines[at - 1].startswith("      #"):
            at -= 1
        lines[at:at] = BLOCK
    return "\n".join(lines)


def guarded(text):
    """True when every unit-test step has the block before it (comments between them allowed)."""
    lines = text.split("\n")
    for s in unit_steps(lines):
        k = s - 1
        while k >= 0 and lines[k].startswith("      #") and lines[k] != END:
            k -= 1
        if k < 0 or lines[k] != END:
            return False
    return True


def main(argv):
    if len(argv) != 3 or argv[1] not in ("inject", "check", "sync"):
        sys.exit("usage: cloud-android-robolectric-cache.py inject|check|sync <repo-root>")
    mode, root = argv[1], argv[2]
    if mode == "check":
        bad = []
        for d in DIRS:
            for wf in sorted(glob.glob(os.path.join(root, d, "ship-*.yml"))):
                if not guarded(open(wf).read()):
                    bad.append(os.path.relpath(wf, root))
        for b in bad:
            print("  %s: a JVM unit-test step has no robolectric-cache block before it (run ./build.sh workflow)" % b, file=sys.stderr)
        return 1 if bad else 0
    for d in (DIRS if mode == "sync" else DIRS[:1]):
        for wf in sorted(glob.glob(os.path.join(root, d, "ship-*.yml"))):
            text = open(wf).read()
            new = render(text)
            if new != text:
                open(wf, "w").write(new)
                print("  robolectric cache before the unit step: %s" % os.path.relpath(wf, root))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
