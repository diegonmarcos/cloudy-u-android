#!/usr/bin/env bash
# #2490 no private data in the page: app/build.gradle's allowlist is the checker's, and the checker goes red on each way a private
# value could reach the generated DriveBuild. The real generated file is checked by the drive-wasm-compile workflow.
set -u
cd "$(dirname "${BASH_SOURCE[0]}")/.." || exit 1
python3 - <<'PY'
import base64, importlib.util, re, sys
sys.dont_write_bytecode = True
spec = importlib.util.spec_from_file_location("c", "test/check-web-drivebuild.py"); c = importlib.util.module_from_spec(spec); spec.loader.exec_module(c)
failed = 0
def check(ok, what):
    global failed
    print("  %s  %s" % ("PASS" if ok else "FAIL", what)); failed += not ok
g = open("app/build.gradle").read()
m = re.search(r"def publicNames = \[([^\]]*)\]", g)
check(bool(m) and set(re.findall(r"'(\w+)'", m.group(1))) == c.PUBLIC, "app/build.gradle bakes exactly the checker's public fields into the page")
check("publicNames.contains(it) ? android.defaultConfig.buildConfigFields[it].value" in g and "seeds: Map<String, String> = emptyMap()" in g, "every other field is empty and no seed is embedded")
def page(extra="", seeds="emptyMap()", title="aGVsbG8="):
    return 'actual object DriveBuild {\n    actual val CONNECTIONS_B64: String = "%s"\n    actual val UI_SECTIONS_B64: String = "%s"\n    private val seeds: Map<String, String> = %s\n}\n' % (extra, title, seeds)
check(c.problems(page()) == [], "a page with public values only is green")
check(c.problems(page(extra="W10=")) != [], "a private field with a value goes red")
check(c.problems(page(title=base64.b64encode(b"http://10.0.0.6:3002").decode())) != [], "a mesh address inside a public field goes red")
check(c.problems(page(seeds='mapOf("decl-sync" to "{}")')) != [], "an embedded seed goes red")
print("test-drive-web-public: %d FAILED" % failed)
sys.exit(1 if failed else 0)
PY
