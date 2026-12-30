# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-kmp-lib-block-guard.py ───
#!/usr/bin/env python3
"""
cloud-android-kmp-lib-block-guard — #2463. The Android half of a multiplatform shared lib (AGP 8 androidTarget, AGP 9
com.android.kotlin.multiplatform.library) is written in each lib until fleet.kmp.lib carries it (ruling: deferred, a
binary plugin id needs includeBuild(build-logic) in every consumer). Two rules hold the deferral:

  B1  the block between the BEGIN and END fleet-kmp-android markers is byte-equal in every lib that carries it (by sha256)
  B2  a lib whose consumers have ALL converted to fleet.kmp.app no longer carries the block: its consumers include
      build-logic by then, so the lib takes the plugin and the deferral cannot become permanent
  B3  a multiplatform lib compiled into an AGP 9 module (one applying com.android.kotlin.multiplatform.library, as Cloud Camera's
      :shared, which no build.json module map names) does not apply com.android.library itself: AGP 9 refuses it beside androidTarget()

Usage: cloud-android-kmp-lib-block-guard.py [ROOT]   exit 0 held, 1 violated
"""
import glob, hashlib, os, re, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import cloud_android_lib_closure as closure

BEGIN, END = "// BEGIN fleet-kmp-android", "// END fleet-kmp-android"
BLOCK = re.compile(r"^%s.*?^%s\n" % (re.escape(BEGIN), re.escape(END)), re.M | re.S)
AGP9 = re.compile(r"""^\s*(?:id\b[\s(]*|apply\s+plugin:\s*)['"]com\.android\.kotlin\.multiplatform\.library['"]""", re.M)
ANDROID_LIB = re.compile(r"""^\s*(?:id\b[\s(]*|apply\s+plugin:\s*)['"]com\.android\.library['"]""", re.M)
MULTIPLATFORM = re.compile(r"""['"](?:fleet\.kmp\.lib|org\.jetbrains\.kotlin\.multiplatform)['"]""")
PROJECT = re.compile(r"""project\(\s*['"]:libs:([\w-]+)['"]\s*\)""")
APPLIES = re.compile(r"""^\s*(?:id\b[\s(]*|apply\s+plugin:\s*)['"]fleet\.kmp\.app['"]""", re.M)


def main(argv):
    root = os.path.abspath(argv[0] if argv else ".")
    bad, hashes = [], {}
    for path in sorted(glob.glob(os.path.join(root, closure.SHARED_LIBS, "*", "build.gradle*"))):
        lib, text = os.path.basename(os.path.dirname(path)), closure.read(path)
        blocks = BLOCK.findall(text)
        if len(blocks) != (1 if BEGIN in text or END in text else 0):
            bad.append("B1 %s: a fleet-kmp-android marker is missing or doubled" % lib)
        elif blocks:
            hashes[lib] = hashlib.sha256(blocks[0].encode()).hexdigest()
        elif "com.android.kotlin.multiplatform.library" in text:
            bad.append("B1 %s: carries the Android multiplatform boilerplate outside the markers" % lib)
    if len(set(hashes.values())) > 1:
        bad.append("B1 the blocks differ: " + " ".join("%s=%s" % (lib, h[:12]) for lib, h in sorted(hashes.items())))

    apps = sorted(os.path.basename(os.path.dirname(b)) for b in glob.glob(os.path.join(root, "a[acd]_*", "build.json")))
    edges, libs = closure.lib_edges(root), closure.shared_libs(root)
    converted = {a for a in apps if any(APPLIES.search(closure.read(p)) for p in closure.scripts(os.path.join(root, a)))}
    used = {a: set(closure.inputs(root, a, edges, libs)) for a in apps}
    for lib in sorted(hashes):
        consumers = {a for a in apps if lib in used[a]}
        if consumers and consumers <= converted:
            bad.append("B2 %s: all %d consumers apply fleet.kmp.app, so give fleet.kmp.lib its Android branch and drop the block"
                       % (lib, len(consumers)))

    # B3: what each AGP 9 module compiles, its multiplatform libs' own lib dependencies included
    def libfile(lib):
        return "".join(closure.read(p) for p in glob.glob(os.path.join(root, closure.SHARED_LIBS, lib, "build.gradle*")))
    for script in sorted(glob.glob(os.path.join(root, "a[acd]_*", "*", "build.gradle*"))):
        text = closure.read(script)
        if not AGP9.search(text):
            continue
        todo, seen = PROJECT.findall(text), set()
        while todo:
            lib = todo.pop()
            if lib in seen:
                continue
            seen.add(lib)
            own = libfile(lib)
            if not MULTIPLATFORM.search(own) or BEGIN in own:
                continue
            if ANDROID_LIB.search(own):
                bad.append("B3 %s: applies com.android.library and is compiled into the AGP 9 module %s -- name its Android side in "
                           "ext.fleetAndroidLib instead" % (lib, os.path.relpath(os.path.dirname(script), root)))
            todo += PROJECT.findall(own)

    for line in bad:
        print("FAIL " + line)
    print("kmp lib block guard: %d lib(s) carry the block, %d app(s) on fleet.kmp.app: %s"
          % (len(hashes), len(converted), "FAILED" if bad else "HELD"))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
