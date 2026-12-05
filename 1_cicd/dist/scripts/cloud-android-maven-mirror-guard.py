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

gradlePluginPortal() counts as Central: it redirects every Central-hosted artifact to
repo.maven.apache.org, so the mirror goes before it too, and it goes before mavenCentral() like
JitPack (plugin markers are on the portal only). A buildSrc that applies plugins with no settings
file resolves them through the portal alone (Ship cloud-media-center 47441379502: kotlin-dsl's
classpath, 429): it needs a settings file whose pluginManagement asks the mirror first (`fix`
writes one when there is none; an existing settings file is a hand edit).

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
PORTAL = "gradlePluginPortal()"
BEHIND = (JITPACK, PORTAL)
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


def first_central(body):
    """Offset in body of the first repository that answers from Maven Central: mavenCentral(), or
    gradlePluginPortal(), which redirects every Central-hosted artifact to repo.maven.apache.org
    (Ship cloud-media-center 47441379502: buildSrc's kotlin-dsl classpath through the portal, 429)."""
    offs = [o for o in (body.find(CENTRAL), body.find(PORTAL)) if o >= 0]
    return min(offs) if offs else -1


def findings(text, kind="mirror"):
    """kind "mirror": offsets of the first mavenCentral()/gradlePluginPortal() of each block with no
    mirror before it.
    kind "behind": offsets of each JitPack or gradlePluginPortal() listed AFTER the block's
    mavenCentral(). Their artifacts (com.github.<user> on JitPack; plugin markers and the
    kotlin-dsl plugins on the portal) are not in the mirror, so behind Central every lookup of one
    still reaches repo.maven.apache.org, and a 429 there ends the resolution before the right
    repository is asked (Ship Cloud-C3-WebServer 47426655094:
    com.github.MuntashirAkon:libadb-android:3.1.1)."""
    code = blank_comments(text)
    found = []
    for s, e in repo_blocks(code):
        body = code[s:e]
        if kind == "mirror":
            c = first_central(body)
            if c >= 0 and MIRROR_URL not in body[:c]:
                found.append(s + c)
            continue
        c = body.find(CENTRAL)
        if c < 0:
            continue
        for tok in BEHIND:
            j = body.find(tok, c)
            while j >= 0:
                found.append(s + j)
                j = body.find(tok, j + 1)
    return sorted(set(found))


def all_findings(text):
    return ([(o, "mirror") for o in findings(text, "mirror")] + [(o, "behind") for o in findings(text, "behind")]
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


def one_line_stmt(text, off):
    """(start, end) of the line holding off when that line is one whole statement, else None."""
    ls, le = line_span(text, off)
    ln = blank_comments(text[ls:le]).strip()
    if not ln or ln.count("{") != ln.count("}") or ln.count("(") != ln.count(")"):
        return None
    return ls, le


def move_line(text, src, after):
    """Move the line starting at src to just after the line ending at after (both line spans)."""
    ss, se = src
    line = text[ss:se + 1] if se < len(text) else text[ss:se] + "\n"
    a = after[1]
    if ss > a:
        return text[:a + 1] + line + text[a + 1:ss] + text[se + 1:]
    return text[:ss] + text[se + 1:a + 1] + line + text[a + 1:]


def fix_text(text, kts):
    decl = DECL_KTS if kts else DECL_GROOVY
    for _ in range(200):
        offs = findings(text, "mirror")
        if not offs:
            break
        off = offs[-1]
        code = blank_comments(text)
        s, e = next((s, e) for s, e in repo_blocks(code) if s <= off < e)
        m = code.find(MIRROR_URL, s, e)
        ls, le = line_span(text, off)
        line = text[ls:le]
        tgt = one_line_stmt(text, off)
        if m >= 0:
            # the mirror is declared in this block, but after Central/the portal: move its line up
            src = one_line_stmt(text, m)
            if src is None or tgt is None or code[tgt[0]:src[0]].count("{") != code[tgt[0]:src[0]].count("}"):
                break
            prev = (ls - 1, ls - 1)
            text = move_line(text, src, prev) if ls > 0 else text[src[0]:src[1] + 1] + text[:src[0]] + text[src[1] + 1:]
        elif line.strip() in (CENTRAL, PORTAL):
            indent = line[: len(line) - len(line.lstrip())]
            text = text[:ls] + indent + decl + "\n" + text[ls:]
        else:
            text = text[:off] + decl + "; " + text[off:]
    # JitPack / the portal behind Central: move the block's mavenCentral() line to just after that line,
    # when both are whole one-line statements at the same depth; anything else is left for a hand edit.
    for _ in range(200):
        js = findings(text, "behind")
        if not js:
            break
        j = js[0]
        code = blank_comments(text)
        block = next((s, e) for s, e in repo_blocks(code) if s <= j < e and CENTRAL in code[s:j])
        c = block[0] + code[block[0]:j].find(CENTRAL)
        cs, ce = line_span(text, c)
        tgt = one_line_stmt(text, j)
        if text[cs:ce].strip() != CENTRAL or tgt is None \
                or not blank_comments(text[tgt[0]:tgt[1]]).strip().startswith(("maven", "gradlePluginPortal")) \
                or code[ce:tgt[0]].count("{") != code[ce:tgt[0]].count("}"):
            break  # e.g. JitPack inside an `if`: moving Central there would make it conditional
        text = move_line(text, (cs, ce), tgt)
    if robo_finding(text):
        text = text.rstrip("\n") + "\n" + (ROBO_KTS if kts else ROBO_GROOVY)
    return text


BUILDSRC_KTS = """// #2050 buildSrc resolves its own plugins (kotlin-dsl) and their classpath. With no settings file Gradle asks only
// the Plugin Portal, which redirects every Central-hosted artifact to repo.maven.apache.org: a Maven Central 429
// failed Ship cloud-media-center 47441379502 there. Same order as the fleet (cloud-android-maven-mirror-guard.py).
pluginManagement {
    repositories {
        google()
        %s
        gradlePluginPortal()
        mavenCentral()
    }
}
""" % DECL_KTS
BUILDSRC_GROOVY = BUILDSRC_KTS.replace(DECL_KTS, DECL_GROOVY)


def buildsrc_findings(root):
    """buildSrc directories whose build applies plugins but which have no settings file pointing pluginManagement at
    the mirror: (dir, kts)."""
    out = []
    for d, dirs, files in os.walk(root):
        dirs[:] = sorted(x for x in dirs if x not in SKIP_DIRS)
        if os.path.basename(d) != "buildSrc":
            continue
        build = next((f for f in ("build.gradle.kts", "build.gradle") if f in files), None)
        if build is None:
            continue
        with open(os.path.join(d, build), encoding="utf-8") as fh:
            if not re.search(r"\bplugins\s*\{", blank_comments(fh.read())):
                continue
        sett = next((f for f in ("settings.gradle.kts", "settings.gradle") if f in files), None)
        if sett:
            with open(os.path.join(d, sett), encoding="utf-8") as fh:
                code = blank_comments(fh.read())
            if "pluginManagement" in code and MIRROR_URL in code:
                continue
            out.append((d, None))  # a settings file exists: a hand edit, never overwritten
        else:
            out.append((d, build.endswith(".kts")))
    return out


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
                    bad.append("%s:%d: mavenCentral()/gradlePluginPortal() with no %s before it in this repositories block"
                               % (rel, text.count("\n", 0, o) + 1, MIRROR_URL))
                elif kind == "behind":
                    what = "JitPack" if text.startswith(JITPACK, o) else "gradlePluginPortal()"
                    bad.append("%s:%d: %s listed after mavenCentral(): its artifacts are looked up on Maven Central first"
                               % (rel, text.count("\n", 0, o) + 1, what))
                else:
                    bad.append("%s:%d: Robolectric dependency, but %s is not set to %s: android-all comes from Maven Central"
                               % (rel, text.count("\n", 0, o) + 1, ROBO_PROP, MIRROR_URL))
    for d, kts in buildsrc_findings(root):
        rel = os.path.relpath(d, root)
        if mode == "fix" and kts is not None:
            name = "settings.gradle.kts" if kts else "settings.gradle"
            with open(os.path.join(d, name), "w", encoding="utf-8") as fh:
                fh.write(BUILDSRC_KTS if kts else BUILDSRC_GROOVY)
            fixed.append("%s/%s (buildSrc pluginManagement)" % (rel, name))
        else:
            bad.append("%s: buildSrc applies plugins without a settings file whose pluginManagement asks %s first "
                       "(Gradle falls back to the Plugin Portal, which redirects to Maven Central)" % (rel, MIRROR_URL))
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
