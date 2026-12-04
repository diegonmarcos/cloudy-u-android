# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-maven-mirror-guard.py ───
#!/usr/bin/env python3
"""maven mirror guard: every Gradle `repositories {}` block that lists mavenCentral() lists
Google's Maven Central mirror BEFORE it, and lists no JitPack repository AFTER it; and every
module that declares a Robolectric dependency sends Robolectric's own android-all download to the
same mirror (robolectric.dependency.repo.url).

WHY (#2050 fan-out reds, 2026-12-04). A lib change starts dozens of ship workflows at once and
every one of them asked repo.maven.apache.org for the same artifacts. Maven Central answered
HTTP 429 to about one ship per fan-out all day (News, Wiki, Matrix, Terminal, Code, Morpheus,
KG Store, Gallery, Test Clock, Vault). Gradle fails a resolution on a 429 instead of moving to
the next repository, and a Gradle cache saved after it can carry the failure into the rerun
(Cloud Vault 47398158754: the Hilt 2.60 plugin, published, reported unresolvable). Google's
mirror (maven-central.storage-download.googleapis.com) serves the same artifacts without that
limit; mavenCentral() stays right behind it for anything the mirror does not have yet. Cloud
Vault 4e009871f was the first app on it (ship 47415325139 green).

There is no shared settings template in this repository: every app and vendored fork writes
its own settings.gradle(.kts) and build.gradle(.kts). This file is the one source of the
declaration instead: `check` (the guard) and `fix` (inserts the declaration in front of the
first mavenCentral() of every block that lacks it, in the file's own DSL).

Robolectric fetches org.robolectric:android-all-instrumented itself at TEST time
(MavenArtifactFetcher), outside Gradle's repositories, from repo.maven.apache.org unless the test
JVM sets robolectric.dependency.repo.url: c3-webserver ADB owner verify 47426655236 lost
OpenArmPageTest to that download. A Gradle file whose code declares a Robolectric dependency
(org.robolectric:robolectric, libs.<..>.robolectric) must set that property to the mirror in the
same file (`fix` appends a tasks.withType(Test) block); a build-logic Kotlin source tree
(plugins/src/main, buildSrc/src, build-logic) that adds the dependency must set it in one of
its sources (a hand edit: `fix` reports it).

Usage: cloud-android-maven-mirror-guard.py check|fix [ROOT]
Scans every *.gradle and *.gradle.kts under ROOT (default: the repository root), skipping
build output, node_modules and VCS directories. Comments are ignored, so a mirror named only
in a comment does not count and a mavenCentral() named only in a comment is not a finding.
"""
import os
import re
import sys

MIRROR_URL = "https://maven-central.storage-download.googleapis.com/maven2/"
MIRROR_NAME = "MavenCentralGoogleMirror"
DECL_KTS = 'maven { name = "%s"; url = uri("%s") }' % (MIRROR_NAME, MIRROR_URL)
DECL_GROOVY = 'maven { name = "%s"; url = "%s" }' % (MIRROR_NAME, MIRROR_URL)
SKIP_DIRS = {".git", "node_modules", "build", ".gradle", ".idea", ".cxx", ".fleet-private", ".vault"}
CENTRAL = "mavenCentral()"
JITPACK = "jitpack.io"
ROBO_USE = re.compile(r"org\.robolectric:robolectric\b|\blibs\.[\w.]*\brobolectric\b")
ROBO_PROP = "robolectric.dependency.repo.url"
ROBO_GROOVY = """
// #2050 Robolectric downloads android-all itself at test time (MavenArtifactFetcher), outside Gradle's
// repositories: it asks Google's Maven Central mirror too (1_cicd/src/scripts/cloud-android-maven-mirror-guard.py).
tasks.withType(Test).configureEach {
    systemProperty 'robolectric.dependency.repo.url', '%s'
    systemProperty 'robolectric.dependency.repo.id', '%s'
}
""" % (MIRROR_URL, MIRROR_NAME)
ROBO_KTS = """
// #2050 Robolectric downloads android-all itself at test time (MavenArtifactFetcher), outside Gradle's
// repositories: it asks Google's Maven Central mirror too (1_cicd/src/scripts/cloud-android-maven-mirror-guard.py).
tasks.withType<Test>().configureEach {
    systemProperty("robolectric.dependency.repo.url", "%s")
    systemProperty("robolectric.dependency.repo.id", "%s")
}
""" % (MIRROR_URL, MIRROR_NAME)
BUILD_LOGIC = ("/plugins/src/main/", "/buildSrc/src/", "/build-logic/")


def robo_sets(code):
    # the LAST setting: a later configureEach overrides an earlier systemProperty of the same name
    i = code.rfind(ROBO_PROP)
    return i >= 0 and MIRROR_URL in code[i:i + 400]


def robo_finding(text):
    """Offset of the first Robolectric dependency in a file that does not point Robolectric at the mirror."""
    code = blank_comments(text)
    m = ROBO_USE.search(code)
    if m is None or robo_sets(code):
        return []
    return [m.start()]


def blank_comments(text):
    """Same length and line breaks, comments replaced by spaces; string literals kept."""
    out = list(text)
    i, n = 0, len(text)
    quote = None
    while i < n:
        c = text[i]
        if quote:
            if c == "\\":
                i += 2
                continue
            if c == quote:
                quote = None
            i += 1
            continue
        if c in "\"'":
            quote = c
            i += 1
            continue
        if text.startswith("//", i):
            j = text.find("\n", i)
            j = n if j < 0 else j
            for k in range(i, j):
                out[k] = " "
            i = j
            continue
        if text.startswith("/*", i):
            j = text.find("*/", i + 2)
            j = n if j < 0 else j + 2
            for k in range(i, j):
                if out[k] != "\n":
                    out[k] = " "
            i = j
            continue
        i += 1
    return "".join(out)


def repo_blocks(code):
    """(start, end) of the body of every `repositories {` block, nested ones included."""
    for m in re.finditer(r"\brepositories\s*\{", code):
        depth, i = 1, m.end()
        while i < len(code) and depth:
            if code[i] == "{":
                depth += 1
            elif code[i] == "}":
                depth -= 1
            i += 1
        yield m.end(), i - 1


def findings(text, kind="mirror"):
    """kind "mirror": offsets of the first mavenCentral() of each block with no mirror before it.
    kind "jitpack": offsets of each JitPack repository listed AFTER the block's mavenCentral(). A
    JitPack-only artifact (com.github.<user>) is in neither Google's Maven nor the mirror, so with
    JitPack behind Central every lookup of it still reaches repo.maven.apache.org, and a 429 there
    ends the resolution before JitPack is asked (Ship Cloud-C3-WebServer 47426655094:
    com.github.MuntashirAkon:libadb-android:3.1.1)."""
    code = blank_comments(text)
    found = []
    for s, e in repo_blocks(code):
        body = code[s:e]
        c = body.find(CENTRAL)
        if c < 0:
            continue
        if kind == "mirror":
            if MIRROR_URL not in body[:c]:
                found.append(s + c)
        else:
            j = body.find(JITPACK, c)
            while j >= 0:
                found.append(s + j)
                j = body.find(JITPACK, j + 1)
    return sorted(set(found))


def all_findings(text):
    return ([(o, "mirror") for o in findings(text, "mirror")] + [(o, "jitpack") for o in findings(text, "jitpack")]
            + [(o, "robolectric") for o in robo_finding(text)])


def gradle_files(root):
    for d, dirs, files in os.walk(root):
        dirs[:] = sorted(x for x in dirs if x not in SKIP_DIRS)
        for f in sorted(files):
            if f.endswith(".gradle") or f.endswith(".gradle.kts"):
                yield os.path.join(d, f)


def line_span(text, off):
    ls = text.rfind("\n", 0, off) + 1
    le = text.find("\n", off)
    return ls, (len(text) if le < 0 else le)


def fix_text(text, kts):
    decl = DECL_KTS if kts else DECL_GROOVY
    for off in reversed(findings(text, "mirror")):
        ls, le = line_span(text, off)
        line = text[ls:le]
        if line.strip() == CENTRAL:
            indent = line[: len(line) - len(line.lstrip())]
            text = text[:ls] + indent + decl + "\n" + text[ls:]
        else:
            text = text[:off] + decl + "; " + text[off:]
    # JitPack behind Central: move the block's mavenCentral() line to just after the JitPack line,
    # when both are whole one-line statements; anything else is left for a hand edit (reported).
    for _ in range(100):
        js = findings(text, "jitpack")
        if not js:
            break
        j = js[0]
        code = blank_comments(text)
        block = next((s, e) for s, e in repo_blocks(code) if s <= j < e and CENTRAL in code[s:j])
        c = block[0] + code[block[0]:j].find(CENTRAL)
        cs, ce = line_span(text, c)
        js_, je = line_span(text, j)
        jl = blank_comments(text[js_:je]).strip()
        between = code[ce:js_]
        if text[cs:ce].strip() != CENTRAL or not jl.startswith("maven") \
                or jl.count("{") != jl.count("}") or jl.count("(") != jl.count(")") \
                or between.count("{") != between.count("}"):
            break  # e.g. JitPack inside an `if`: moving Central there would make it conditional
        central_line = text[cs:ce + 1]
        text = text[:je + 1] + central_line + text[je + 1:]
        text = text[:cs] + text[ce + 1:]
    if robo_finding(text):
        text = text.rstrip("\n") + "\n" + (ROBO_KTS if kts else ROBO_GROOVY)
    return text


def build_logic_findings(root):
    """(file, offset) of a build-logic Kotlin source adding Robolectric where no source of its tree sets the mirror."""
    trees = {}
    for d, dirs, files in os.walk(root):
        dirs[:] = sorted(x for x in dirs if x not in SKIP_DIRS)
        for f in sorted(files):
            if not f.endswith(".kt"):
                continue
            p = os.path.join(d, f)
            norm = p.replace(os.sep, "/")
            mark = next((m for m in BUILD_LOGIC if m in norm), None)
            if mark is None:
                continue
            with open(p, encoding="utf-8") as fh:
                code = blank_comments(fh.read())
            t = trees.setdefault(norm[: norm.index(mark) + len(mark)], {"uses": [], "sets": False})
            m = ROBO_USE.search(code)
            if m:
                t["uses"].append((p, m.start(), code))
            t["sets"] = t["sets"] or robo_sets(code)
    return [(p, o, c) for t in trees.values() if not t["sets"] for p, o, c in t["uses"]]


def main(argv):
    if len(argv) < 2 or argv[1] not in ("check", "fix"):
        print(__doc__.strip().splitlines()[-6])
        return 2
    mode = argv[1]
    root = os.path.abspath(argv[2] if len(argv) > 2 else os.path.join(os.path.dirname(__file__), "..", "..", ".."))
    bad, fixed, scanned = [], [], 0
    for p in gradle_files(root):
        with open(p, encoding="utf-8") as fh:
            text = fh.read()
        scanned += 1
        offs = all_findings(text)
        if not offs:
            continue
        rel = os.path.relpath(p, root)
        if mode == "fix":
            new = fix_text(text, p.endswith(".kts"))
            if all_findings(new):
                bad.append("%s: fix could not place the mirror before, or JitPack ahead of, every mavenCentral(), or point Robolectric at the mirror; edit it by hand" % rel)
                continue
            with open(p, "w", encoding="utf-8") as fh:
                fh.write(new)
            fixed.append("%s (%d block(s))" % (rel, len(offs)))
        else:
            for o, kind in sorted(offs):
                if kind == "mirror":
                    bad.append("%s:%d: mavenCentral() with no %s before it in this repositories block"
                               % (rel, text.count("\n", 0, o) + 1, MIRROR_URL))
                elif kind == "jitpack":
                    bad.append("%s:%d: JitPack listed after mavenCentral(): its artifacts are looked up on Maven Central first"
                               % (rel, text.count("\n", 0, o) + 1))
                else:
                    bad.append("%s:%d: Robolectric dependency, but %s is not set to %s: android-all comes from Maven Central"
                               % (rel, text.count("\n", 0, o) + 1, ROBO_PROP, MIRROR_URL))
    for p, o, code in build_logic_findings(root):
        bad.append("%s:%d: build logic adds Robolectric, but no source of its tree sets %s to %s (hand edit: unitTests.all)"
                   % (os.path.relpath(p, root), code.count("\n", 0, o) + 1, ROBO_PROP, MIRROR_URL))
    for f in fixed:
        print("fixed  " + f)
    for b in bad:
        print("FAIL   " + b)
    if bad:
        print("maven mirror guard: %d finding(s) in %d Gradle file(s). Run: python3 %s fix"
              % (len(bad), scanned, os.path.relpath(os.path.abspath(__file__), root)))
        return 1
    print("ok     maven mirror guard: every repositories block that lists mavenCentral() asks %s first, no JitPack sits behind it, and Robolectric fetches from the mirror (%d Gradle files)"
          % (MIRROR_URL, scanned))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
