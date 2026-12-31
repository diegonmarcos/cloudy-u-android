#!/usr/bin/env bash
# licence-inventory-guard.test.sh — #805: proves cloud-android-licence-inventory.py
# `check` fails on every kind of unrecorded subject and stays green on changes
# that must not need a new entry. Runs on a throw-away fixture repository, never
# on the real tree, and touches no network (refresh --offline).
set -euo pipefail
here="$(cd "$(dirname "$0")/.." && pwd)"
inv="$here/cloud-android-licence-inventory.py"
work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT
fail=0

fixture() {
  rm -rf "$work/r"; mkdir -p "$work/r"; cd "$work/r"
  git init -q . && git config user.email t@t && git config user.name t
  mkdir -p licenses app/src fork/sub libs/x
  cat > licenses/curated.json <<'J'
{"scan_skip_prefixes":["z_archive/"],"asset_extensions":[".so",".jar",".ttf"],"maven_repos":[],
 "maven_group_licences":{"androidx":{"licence":"Apache-2.0"}},
 "directories":{"app":{"licence":"LicenseRef-NoLicenseGranted"},"fork":{"licence":"MIT"},
                "libs":{"licence":"LicenseRef-NoLicenseGranted"},"licenses":{"licence":"LicenseRef-NoLicenseGranted"}},"assets":{}}
J
  echo '{"modules":[{"id":"fork","path":"fork","upstream":"F","licence":"MIT","repo":"x","ref":""}]}' > licenses/upstreams.json
  printf 'dependencies {\n    implementation "androidx.core:core:1.0.0"\n}\n' > app/build.gradle
  echo '{"name":"app","dependencies":{"left-pad":"1.0.0","fork-internal":"workspace:*"}}' > app/package.json
  echo '{"name":"fork-internal"}' > fork/package.json
  echo MIT > fork/LICENSE; echo MIT > fork/sub/LICENSE.md
  echo bin > fork/lib.so; echo x > app/src/a.kt; echo x > libs/x/a.kt
  git add -A && git commit -qm base
  python3 "$inv" refresh . --offline 2>/dev/null
  git add -A && git commit -qm inv
}

expect() {  # expect <0|1> <label>
  local rc=0; python3 "$inv" check . >/dev/null 2>&1 || rc=$?
  if [ "$rc" = "$1" ]; then echo "ok   $2"; else echo "FAIL $2 (exit $rc, wanted $1)"; fail=1; fi
}

fixture; expect 0 "baseline fixture is clean"

# ── mutations the guard must catch ──
fixture; printf 'dependencies {\n    implementation("com.example:new-lib:2.0")\n}\n' > libs/x/build.gradle; git add -A
expect 1 "new Maven coordinate in a build.gradle"

fixture; mkdir -p app/gradle; printf '[versions]\nv = "1"\n[libraries]\nfoo = { module = "org.foo:foo", version.ref = "v" }\n' > app/gradle/libs.versions.toml; git add -A
expect 1 "new library in a version catalog"

fixture; echo '{"name":"app","dependencies":{"left-pad":"1.0.0","is-odd":"3.0.0","fork-internal":"workspace:*"}}' > app/package.json; git add -A
expect 1 "new npm dependency"

fixture; mkdir -p libs/vendored; echo GPL > libs/vendored/COPYING; git add -A
expect 1 "new vendored directory carrying a licence file"

fixture; echo bin > libs/x/libfoo.so; git add -A
expect 1 "new native library binary"

fixture; mkdir -p newtop; echo x > newtop/a.txt; git add -A
expect 1 "new top-level directory"

fixture; python3 - <<'P'
import json; p="licenses/inventory.json"; d=json.load(open(p)); d["entries"].pop("npm:left-pad"); json.dump(d,open(p,"w"))
P
expect 1 "inventory entry deleted"

fixture; python3 - <<'P'
import json; p="licenses/curated.json"; d=json.load(open(p)); d["directories"].pop("libs"); json.dump(d,open(p,"w"))
P
python3 "$inv" refresh . --offline 2>/dev/null
expect 1 "top-level directory with no curated licence (refreshed anyway)"

# ── files fetched at build time from another repository (store.json::linux_tools) ──
fetched_fixture() {
  fixture; mkdir -p ab_cloud-terminal-store
  cat > ab_cloud-terminal-store/store.json <<'J'
{"linux_tools":{"repo":"o/r","ref":"92e02c639966048c428e55cea1a204ef495115b3",
 "licence":{"spdx":"PolyForm-Noncommercial-1.0.0","holder":"H"},
 "files":{"a":{"path":"d/a"},"b":{"path":"d/b"}}}}
J
  python3 - <<'P'
import json; p="licenses/curated.json"; d=json.load(open(p)); d["directories"]["ab_cloud-terminal-store"]={"licence":"LicenseRef-NoLicenseGranted"}; json.dump(d,open(p,"w"))
P
  git add -A
}
fetched_fixture
expect 1 "files fetched at build time with no inventory entry"
python3 "$inv" refresh . --offline 2>/dev/null; git add -A
expect 0 "fetched files recorded by refresh"
lic="$(python3 -c 'import json; print(json.load(open("licenses/inventory.json"))["entries"]["fetched:o/r:d/a"]["licence"])')"
if [ "$lic" = "PolyForm-Noncommercial-1.0.0" ]; then echo "ok   a fetched file carries the licence declared beside its pin"; else echo "FAIL fetched licence is '$lic'"; fail=1; fi
python3 - <<'P'
import json; p="ab_cloud-terminal-store/store.json"; d=json.load(open(p)); d["linux_tools"]["files"]["c"]={"path":"d/c"}; json.dump(d,open(p,"w"))
P
git add -A
expect 1 "a further fetched file added to the declaration"

# ── changes that must NOT need an entry ──
fixture; rm app/build.gradle
expect 0 "a tracked build file deleted and not yet staged reads as removed"

fixture; rm app/build.gradle; echo bin > libs/x/libfoo.so; git add libs/x/libfoo.so
expect 1 "a deletion does not hide a new subject"

fixture; sed -i 's/core:1.0.0/core:1.1.0/' app/build.gradle; git add -A
expect 0 "version bump of a recorded coordinate"

fixture; mkdir -p fork/deeper; echo MIT > fork/deeper/LICENSE; git add -A
expect 0 "licence file inside a declared upstream module"

fixture; echo x > app/licence-guard.yml; git add -A
expect 0 "a file merely named like a licence is not a vendored directory"

# ── a full refresh rewrites only what moved; a registry that does not answer never records NOASSERTION ──
fixture
printf 'dependencies {\n    implementation "org.a:kept:1.0"\n    implementation "org.a:moves:from-bom"\n}\n' > libs/x/build.gradle
git add -A
if python3 - "$inv" <<'P'
import functools, importlib.util, io, json, sys, urllib.error
spec = importlib.util.spec_from_file_location("inv", sys.argv[1]); inv = importlib.util.module_from_spec(spec); spec.loader.exec_module(inv)
cur = json.load(open("licenses/curated.json")); cur["maven_repos"] = ["https://repo.invalid"]; json.dump(cur, open("licenses/curated.json", "w"))
state = {"mode": "ok", "release": "1.0", "asked": []}
def opener(request, timeout=0):
    url = request.full_url
    state["asked"].append(url)
    if state["mode"] != "ok":
        raise urllib.error.HTTPError(url, int(state["mode"]), "x", {}, None)
    if url.endswith("maven-metadata.xml"):
        return io.BytesIO(f"<m><release>{state['release']}</release></m>".encode())
    if url.endswith(".pom"):
        return io.BytesIO(b"<project><licenses><license><name>MIT</name></license></licenses></project>")
    return io.BytesIO(b'{"license":"MIT","version":"%s"}' % state["release"].encode())
# the real helper, so its retries are exercised; only the wire is faked
inv.cloud_ci_fetch.ci_fetch = functools.partial(inv.cloud_ci_fetch.ci_fetch, opener=opener, sleep=lambda s: None)
read = lambda: open("licenses/inventory.json").read()
def want(cond, what):
    if not cond: sys.exit("refresh: " + what)
want(inv.refresh(".", False) == 0, "first run failed")
first = read()
want(json.loads(first)["entries"]["maven:org.a:kept"]["licence"] == "MIT", "not resolved")
state.update(release="2.0", asked=[])
want(inv.refresh(".", False) == 0 and read() == first and not state["asked"], "an upstream release rewrote a recorded entry")
for code in ("429", "503"):
    state["mode"] = code
    want(inv.refresh(".", False, True) == 0 and read() == first, f"HTTP {code} under --recheck changed a recorded licence")
cur["maven_repos"] = ["https://repo.invalid"]
open("libs/x/build.gradle", "a").write('dependencies {\n    implementation "org.a:new:3.0"\n}\n')
want(inv.refresh(".", False) == 1 and read() == first, "an unreachable new subject was written")
state["mode"] = "404"
want(inv.refresh(".", False) == 0, "404 must still refresh")
want(json.loads(read())["entries"]["maven:org.a:new"]["licence"] == "NOASSERTION", "404 is not NOASSERTION")
P
then echo "ok   a full refresh keeps recorded licences, fails on no answer, records only a real absence"
else echo "FAIL full refresh"; fail=1; fi

exit $fail
