# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-facade-collision-guard.py ───
#!/usr/bin/env python3
"""cloud-android-facade-collision-guard -- #2484: two shared libs must not compile to the same JVM file-facade class.

Kotlin compiles the top-level functions and properties of Foo.kt in package p into the class p.FooKt (or p.<@file:JvmName>).
Two libs with a Foo.kt of top-level declarations in the same package both ship p.FooKt: an app linking both gets one hiding the
other, and it fails only at run time (NoSuchMethodError: libs:home-grid and libs:ui-nav-bars, HomeGrid.kt).

USAGE  cloud-android-facade-collision-guard.py [ROOT]        EXIT 0 none - 1 a collision
"""
import glob, os, re, sys

SETS = ("main", "commonMain", "androidMain")   # what an APK links; test and wasm source sets are other class paths
PACKAGE = re.compile(r"^package\s+([\w.]+)", re.M)
JVM_NAME = re.compile(r"^@file\s*:\s*(?:\[\s*)?(?:kotlin\.jvm\.)?JvmName\(\s*\"(\w+)\"", re.M)
# a declaration at column 0 that lands in the facade: fun / val / var, after any modifiers (not class, object, interface, typealias)
TOP = re.compile(r"^(?:@\w+(?:\([^)\n]*\))?\s+)*(?:(?:public|internal|private|inline|suspend|operator|infix|tailrec|external|const|lateinit|actual)\s+)*(?:fun(?!\s+interface)|val|var)\b", re.M)


def facades(root):
    out = {}
    for base in SETS:
        for path in glob.glob(os.path.join(root, "ab_cloud-libs-shared", "libs", "*", "src", base, "**", "*.kt"), recursive=True):
            text = open(path, encoding="utf-8", errors="replace").read()
            if not TOP.search(text):
                continue
            rel = os.path.relpath(path, root).replace(os.sep, "/")
            pkg = PACKAGE.search(text)
            name = JVM_NAME.search(text)
            stem = os.path.basename(path)[:-3]
            cls = name.group(1) if name else stem[:1].upper() + stem[1:] + "Kt"
            out.setdefault(((pkg.group(1) + "." if pkg else "") + cls), {}).setdefault(rel.split("/")[2], []).append(rel)
    return out


def main(argv):
    bad = 0
    found = facades(argv[0] if argv else ".")
    for cls, libs in sorted(found.items()):
        if len(libs) > 1:
            bad += 1
            print("FAIL %s is compiled by %s: rename one file" % (cls, " and ".join(sorted(p for ps in libs.values() for p in ps))))
    print("facade collision guard: %d facade class(es) over the shared libs, %d collision(s)" % (len(found), bad))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
