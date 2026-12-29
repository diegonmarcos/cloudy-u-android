# ─── GENERATED: do not edit — edit 1_cicd/src/scripts/cloud-android-web-bridge-guard.py ───
#!/usr/bin/env python3
"""cloud-android-web-bridge-guard -- #2463 (owner order): the web bridge stays deleted.

An app's wasm is built by its own Kotlin Multiplatform module. The bridge that compiled the app's sources through a generated web project over
faked Android APIs never comes back:
  B1  1_cicd/src/scripts/cloud-android-web-root.py (the generator), under any scripts directory
  B2  ab_cloud-libs-shared/web/web-root (its templates)
  B3  a directory named android-shim anywhere else, or a file in ab_cloud-libs-shared/web/android-shim that is not in SHIM_KEPT
  B4  a build.json::web.shared declaration, in any app

USAGE  cloud-android-web-bridge-guard.py [ROOT]      EXIT 0 gone - 1 back
"""
import json, os, sys

SKIP = {".git", "build", "dist", "node_modules", ".gradle", "z_archive"}
# B3: what is left of the shim, only until the ai libs and the logic-wasm jobs no longer compile over it (the KMP libs work retires it,
# file by file). The list only shrinks: a file outside it, or a directory named android-shim anywhere else, is the bridge coming back.
SHIM = "ab_cloud-libs-shared/web/android-shim/"
SHIM_KEPT = {
    "build.gradle.kts",
    "src/wasmJsMain/kotlin/android/content/ClipboardManager.kt",
    "src/wasmJsMain/kotlin/android/content/Context.kt",
    "src/wasmJsMain/kotlin/android/content/Intent.kt",
    "src/wasmJsMain/kotlin/android/content/SharedPreferences.kt",
    "src/wasmJsMain/kotlin/android/content/res/Resources.kt",
    "src/wasmJsMain/kotlin/android/net/Uri.kt",
    "src/wasmJsMain/kotlin/android/os/Os.kt",
    "src/wasmJsMain/kotlin/android/util/Base64.kt",
    "src/wasmJsMain/kotlin/android/widget/Toast.kt",
    "src/wasmJsMain/kotlin/androidx/activity/compose/BackHandler.kt",
    "src/wasmJsMain/kotlin/androidx/compose/ui/platform/AndroidCompositionLocals.kt",
    "src/wasmJsMain/kotlin/com/diegonmarcos/fleet/shim/ShimHost.kt",
    "src/wasmJsMain/kotlin/com/diegonmarcos/fleet/shim/ShimJs.kt",
    "src/wasmJsMain/kotlin/com/diegonmarcos/fleet/shim/ShimResources.kt",
    "src/wasmJsMain/kotlin/java/io/IOException.kt",
    "src/wasmJsMain/kotlin/java/net/UrlCodec.kt",
    "src/wasmJsMain/kotlin/java/util/JavaUtil.kt",
    "src/wasmJsTest/kotlin/com/diegonmarcos/fleet/shim/ShimTest.kt",
}


def main(root):
    bad = []
    for d, dirs, files in os.walk(root):
        dirs[:] = [x for x in dirs if x not in SKIP]
        rel = os.path.relpath(d, root)
        if "cloud-android-web-root.py" in files:
            bad.append("B1 %s: the web-root generator is back" % os.path.join(rel, "cloud-android-web-root.py"))
        if os.path.basename(d) == "android-shim" and rel + "/" != SHIM:
            bad.append("B3 %s: an android-shim is back" % rel)
        if (rel + "/").startswith(SHIM):
            for f in files:
                path = os.path.join(rel, f)[len(SHIM):]
                if path not in SHIM_KEPT:
                    bad.append("B3 %s%s: the shim only shrinks" % (SHIM, path))
        if "build.json" in files:
            try:
                web = json.load(open(os.path.join(d, "build.json"), encoding="utf-8")).get("web")
            except (ValueError, AttributeError):
                continue   # not an app declaration
            if isinstance(web, dict) and "shared" in web:
                bad.append("B4 %s: web.shared is declared" % os.path.join(rel, "build.json"))
    if os.path.exists(os.path.join(root, "ab_cloud-libs-shared/web/web-root")):
        bad.append("B2 ab_cloud-libs-shared/web/web-root is back")
    for b in bad:
        print("FAIL " + b)
    print("web bridge: %s" % ("GONE" if not bad else "%d failure(s)" % len(bad)))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), "../../.."))))
