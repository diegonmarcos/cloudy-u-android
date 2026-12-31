#!/usr/bin/env bash
# ╔══════════════════════════════════════════════════════════════════════╗
# ║ lib-usage.test -- #2181: an app is rebuilt only when a library part  ║
# ║ it uses changed                                                      ║
# ╚══════════════════════════════════════════════════════════════════════╝
#
# Builds a throw-away git repo with two shared libs and one app, then asks cloud-android-lib-usage.py decide
# what each kind of edit does to the app, judging from the commit the app was last built from:
#   - a body-only edit in libs:account's door code, which the app does not use      -> skip
#   - a public API signature change in the same unused file                         -> rebuild
#   - an UNMAPPED file of a lib the app links (an .aidl, a text file)               -> rebuild
#   - a used file, a file only a used file reaches (same package, wildcard import, fully-qualified name, manifest)  -> rebuild
#   - a lib build file, manifest, res/, assets/, an added or deleted source file    -> rebuild
#   - a merge commit is judged by its real diff against the last built commit       -> skip when only door code moved
#   - a test source set and a declared never-shipping file                          -> skip
#   - a file that cannot be parsed, a missing base commit, a non-lib file           -> rebuild (nothing unknown is skipped)
# Then the dataset side: the committed lib-usage.json goes red on drift. python3, git, bash only; no network.
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
TOOL="$ROOT/1_cicd/src/scripts/cloud-android-lib-usage.py"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }

W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
R="$W/repo"; mkdir -p "$R"; cd "$R"
git init -q -b main . && git config user.email t@t && git config user.name t && git config commit.gpgsign false
L=ab_cloud-libs-shared/libs
mkdir -p $L/account/src/main/java/com/fx/account $L/account/src/main/res/values $L/account/src/test/kotlin \
         $L/bottomnav/src/androidMain/kotlin/com/fx/bottomnav $L/core/src/main/java/com/fx/core $L/core/src/main/assets ac_fx/src/main/java/com/fx/app ac_fx/src/main/res/layout
cat > $L/account/build.gradle <<'EOF'
android { namespace 'com.fx.account' }
EOF
cat > $L/account/src/main/AndroidManifest.xml <<'EOF'
<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application/></manifest>
EOF
cat > $L/account/src/main/java/com/fx/account/DoorCode.kt <<'EOF'
package com.fx.account

class DoorCode {
    fun open(pin: String): Boolean {
        val tries = 3
        return pin.length == tries
    }
}
EOF
cat > $L/account/src/main/res/values/strings.xml <<'EOF'
<resources><string name="door">Door</string></resources>
EOF
cat > $L/account/notes.txt <<'EOF'
door notes
EOF
cat > $L/account/src/test/kotlin/DoorTest.kt <<'EOF'
class DoorTest { fun t() {} }
EOF
cat > $L/bottomnav/build.gradle <<'EOF'
android { namespace 'com.fx.bottomnav' }
EOF
cat > $L/bottomnav/src/androidMain/kotlin/com/fx/bottomnav/Nav.kt <<'EOF'
package com.fx.bottomnav

class Nav {
    fun show(): String = Helper.label() + com.fx.core.Qualified.id()
}
EOF
cat > $L/bottomnav/src/androidMain/kotlin/com/fx/bottomnav/Helper.kt <<'EOF'
package com.fx.bottomnav

object Helper {
    fun label(): String { return "nav" }
}
EOF
cat > $L/bottomnav/src/androidMain/kotlin/com/fx/bottomnav/Unused.kt <<'EOF'
package com.fx.bottomnav

class Unused {
    fun spare(): Int { return 1 }
}
EOF
cat > $L/core/build.gradle <<'EOF'
android { namespace 'com.fx.core' }
EOF
cat > $L/core/src/main/java/com/fx/core/Wild.kt <<'EOF'
package com.fx.core

class Wild { fun go(): String { return "w" } }
EOF
cat > $L/core/src/main/java/com/fx/core/Qualified.kt <<'EOF'
package com.fx.core

object Qualified { fun id(): String { return "q" } }
EOF
cat > $L/core/src/main/java/com/fx/core/Spare.kt <<'EOF'
package com.fx.core

class Spare { fun noop() { } }
EOF
cat > $L/core/src/main/assets/a.json <<'EOF'
{}
EOF
cat > $L/core/baseline.txt <<'EOF'
host
EOF
cat > ac_fx/src/main/java/com/fx/app/Main.kt <<'EOF'
package com.fx.app

import com.fx.bottomnav.Nav
import com.fx.core.*

class Main { fun run() = Nav().show() + Wild().go() }
EOF
cat > ac_fx/src/main/AndroidManifest.xml <<'EOF'
<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application/></manifest>
EOF
cat > paths.txt <<EOF
$L/account
$L/bottomnav
$L/core
ac_fx
EOF
cat > $W/config.json <<'EOF'
{"never_ships":[{"path":"ab_cloud-libs-shared/libs/core/baseline.txt","reason":"read by tests only"}]}
EOF
mkdir -p 1_cicd/src/data; cp $W/config.json 1_cicd/src/data/lib-usage-config.json
git add -A && git commit -q -m base && BASE="$(git rev-parse HEAD)"

# decide <label> <skip|rebuild> <grep-pattern>: the working tree edit just made is committed on top of BASE, judged, then dropped
verdict() { python3 -B "$TOOL" decide ac_fx --root "$R" --paths-file "$R/paths.txt" --base "${2:-$BASE}" --head "${3:-HEAD}"; }
expect() {
    local label="$1" want="$2" pat="${3:-.}" got
    git add -A && git commit -q -m "$label"
    got="$(verdict)"
    if [ "${got%%:*}" = "$want" ] && grep -q -- "$pat" <<<"$got"; then ok "$label -> $want"; else fail "$label: wanted $want /$pat/, got: $got"; fi
    git reset -q --hard "$BASE"
}

# 1 the door code (unused by the app): a body-only edit does not rebuild
sed -i 's/val tries = 3/val tries = 4/' $L/account/src/main/java/com/fx/account/DoorCode.kt
expect "a body edit of libs:account door code the app does not use" skip "none reaches the app"
# 2 a public API change rebuilds
sed -i 's/fun open(pin: String): Boolean/fun open(pin: String, retry: Boolean): Boolean/' $L/account/src/main/java/com/fx/account/DoorCode.kt
expect "a public API signature change of the same unused file" rebuild "public API signature"
sed -i 's/^class DoorCode {/open class DoorCode {/' $L/account/src/main/java/com/fx/account/DoorCode.kt
expect "a class modifier change (public API) of an unused file" rebuild "public API signature"
# 3 an unmapped file rebuilds every user of the lib
echo more >> $L/account/notes.txt
expect "an unmapped file of a linked lib" rebuild "unmapped lib file"
echo 'interface IDoor {}' > $L/account/src/main/IDoor.aidl
expect "an .aidl of a linked lib" rebuild "unmapped lib file"
# 4 reached files rebuild
sed -i 's/return "nav"/return "navigation"/' $L/bottomnav/src/androidMain/kotlin/com/fx/bottomnav/Helper.kt
expect "a file only a used file reaches (same package, no import)" rebuild "used by the app"
sed -i 's/return "w"/return "ww"/' $L/core/src/main/java/com/fx/core/Wild.kt
expect "a file reached through a wildcard import" rebuild "used by the app"
sed -i 's/return "q"/return "qq"/' $L/core/src/main/java/com/fx/core/Qualified.kt
expect "a file reached through a fully-qualified name" rebuild "used by the app"
sed -i 's/fun show(): String/fun show(): CharSequence/' $L/bottomnav/src/androidMain/kotlin/com/fx/bottomnav/Nav.kt
expect "a used file" rebuild "used by the app"
# an unused file of a lib the app links: body only skips, signature rebuilds
sed -i 's/return 1/return 2/' $L/bottomnav/src/androidMain/kotlin/com/fx/bottomnav/Unused.kt
expect "a body edit of an unused file in a linked lib" skip
sed -i 's/fun spare(): Int/fun spare(): Long/' $L/bottomnav/src/androidMain/kotlin/com/fx/bottomnav/Unused.kt
expect "a return type change of an unused file in a linked lib" rebuild "public API signature"
# 5 the safe fallbacks
echo "// x" >> $L/account/build.gradle
expect "a lib build file" rebuild "lib build file"
sed -i 's/<application\/>/<application><meta-data android:name="a" android:value="b"\/><\/application>/' $L/account/src/main/AndroidManifest.xml
expect "a lib manifest" rebuild "lib manifest"
sed -i 's/Door</Gate</' $L/account/src/main/res/values/strings.xml
expect "a lib resource" rebuild "lib resource"
echo '{"a":1}' > $L/core/src/main/assets/a.json
expect "a lib asset" rebuild "lib asset"
echo 'package com.fx.account
class Fresh' > $L/account/src/main/java/com/fx/account/Fresh.kt
expect "an added source file" rebuild "added"
git rm -q $L/account/src/main/java/com/fx/account/DoorCode.kt
expect "a deleted source file" rebuild "deleted"
echo 'class Broken { fun x( {' > $L/account/src/main/java/com/fx/account/Broken.kt
git add -A && git commit -q -m broken-base && B2="$(git rev-parse HEAD)"
echo 'class Broken { fun x( { }' > $L/account/src/main/java/com/fx/account/Broken.kt
git add -A && git commit -q -m broken
got="$(verdict x "$B2")"; [ "${got%%:*}" = "rebuild" ] && ok "a file that cannot be parsed rebuilds" || fail "unparsable: $got"
git reset -q --hard "$BASE"
echo "// x" >> ac_fx/src/main/java/com/fx/app/Main.kt
expect "a change of the app's own source" rebuild "not a shared-lib file"
# 6 declared never-shipping file and test source sets
echo more >> $L/core/baseline.txt
expect "a declared never-shipping file" skip
echo "class DoorTest { fun t2() {} }" > $L/account/src/test/kotlin/DoorTest.kt
expect "a test source set of a lib" skip "test source set"
# a mix: one skippable file does not hide a used one
sed -i 's/val tries = 3/val tries = 5/' $L/account/src/main/java/com/fx/account/DoorCode.kt
sed -i 's/return "nav"/return "n2"/' $L/bottomnav/src/androidMain/kotlin/com/fx/bottomnav/Helper.kt
expect "door code plus a used file in one change" rebuild "used by the app"

# #2507 the fan-out engine's unpushed edit: decide(files=...) at HEAD..HEAD judges bare files as body-only edits
bare() {  # bare <label> <True|False = rebuild> <file>
    local got
    got="$(python3 -B -c '
import importlib.util, sys
s = importlib.util.spec_from_file_location("lu", sys.argv[1]); m = importlib.util.module_from_spec(s); s.loader.exec_module(m)
print(m.decide(sys.argv[2], open(sys.argv[2] + "/paths.txt").read().split(), "HEAD", files=[sys.argv[3]])[0])' "$TOOL" "$R" "$3")"
    if [ "$got" = "$2" ]; then ok "bare file: $1"; else fail "bare file: $1: wanted rebuild=$2, got $got"; fi
}
bare "a used file rebuilds its consumer" True $L/bottomnav/src/androidMain/kotlin/com/fx/bottomnav/Helper.kt
bare "an unused file does not" False $L/bottomnav/src/androidMain/kotlin/com/fx/bottomnav/Unused.kt
bare "a lib manifest rebuilds" True $L/account/src/main/AndroidManifest.xml
bare "a lib resource rebuilds" True $L/account/src/main/res/values/strings.xml
bare "a file that is not there rebuilds" True $L/account/src/main/java/com/fx/account/Gone.kt

# 7 merge commits are judged by their real diff against the last built commit
git checkout -q -b side "$BASE"
sed -i 's/val tries = 3/val tries = 6/' $L/account/src/main/java/com/fx/account/DoorCode.kt
git commit -q -am "side: door code"
git checkout -q main
echo "// m" >> $L/bottomnav/src/androidMain/kotlin/com/fx/bottomnav/Unused.kt
git commit -q -am "main: unused file"
git merge -q --no-ff -m "merge side" side
got="$(verdict x "$BASE")"
if [ "${got%%:*}" = "skip" ]; then ok "a merge commit of two unused edits is judged by its real diff -> skip"; else fail "merge of unused edits: $got"; fi
MERGE_OK="$(git rev-parse HEAD)"
git checkout -q -b side2 "$BASE"
sed -i 's/return "nav"/return "n3"/' $L/bottomnav/src/androidMain/kotlin/com/fx/bottomnav/Helper.kt
git commit -q -am "side2: used file"
git checkout -q main
git merge -q --no-ff -m "merge side2" side2
got="$(verdict x "$BASE")"
if [ "${got%%:*}" = "rebuild" ]; then ok "a merge commit that brings a used file -> rebuild"; else fail "merge with used file: $got"; fi
# the judgement is against the LAST BUILT commit, not the previous one: skip, skip, then a used file in between does not vanish
got="$(verdict x "$MERGE_OK")"
if [ "${got%%:*}" = "rebuild" ]; then ok "the used edit after the last built commit still rebuilds"; else fail "later used edit: $got"; fi

# 8 nothing unknown is skipped
got="$(python3 -B "$TOOL" decide ac_fx --root "$R" --paths-file "$R/paths.txt" --base 0000000000000000000000000000000000000000 --head HEAD)"
[ "${got%%:*}" = "rebuild" ] && ok "an unknown base commit rebuilds" || fail "unknown base: $got"
got="$(python3 -B "$TOOL" decide ac_fx --root "$R" --paths-file "$W/nope.txt" --base "$BASE" --head HEAD)"
[ "${got%%:*}" = "rebuild" ] && ok "an unreadable paths file rebuilds" || fail "paths file: $got"

# 8b the identity can move with no changed file under the app's paths (a fleet-private manifest): that is a reason, not a crash
got="$(verdict x "$BASE" "$BASE")"
grep -q "^rebuild: no changed file" <<<"$got" && ok "no changed file under the identity paths rebuilds and says why" || fail "no changed file: $got"
# mutant: without base_repo bound ahead of the early returns the decider crashes into "no decision"
sed '/^    repo_head = Repo(root, head)$/{n;s/^    base_repo = None$/    pass/}' "$TOOL" > "$W/mutant.py"
got="$(PYTHONPATH="$(dirname "$TOOL")" python3 -B "$W/mutant.py" decide ac_fx --root "$R" --paths-file "$R/paths.txt" --base "$BASE" --head "$BASE")"
grep -q "no decision.*base_repo" <<<"$got" && ok "mutant caught: an unbound base_repo" || fail "mutant survived: $got"

# 9 the map: the dataset lists what the app uses, derived from the code
python3 -B - "$TOOL" "$R" <<'PY' && ok "the generated map names the used files and not the unused ones" || fail "the generated map is wrong"
import importlib.util, sys
spec = importlib.util.spec_from_file_location("lu", sys.argv[1]); lu = importlib.util.module_from_spec(spec); spec.loader.exec_module(lu)
root = sys.argv[2]
paths = [l.strip() for l in open(root + "/paths.txt") if l.strip()]
d = lu.generate(root, "HEAD", {"ac_fx": ["ship-fx.yml"]}, lambda a: paths)["apps"]["ac_fx"]
used = {l: set(v["used"]) for l, v in d["libs"].items() if v["used"] != "all"}
want = {"bottomnav": {"src/androidMain/kotlin/com/fx/bottomnav/Nav.kt", "src/androidMain/kotlin/com/fx/bottomnav/Helper.kt"},
        "core": {"src/main/java/com/fx/core/Wild.kt", "src/main/java/com/fx/core/Qualified.kt"}, "account": set()}
assert used == want, (used, want)
assert lu.generate(root, "HEAD", {"ac_fx": ["ship-fx.yml"]}, lambda a: paths) == lu.generate(root, "HEAD", {"ac_fx": ["ship-fx.yml"]}, lambda a: paths), "not deterministic"
PY

# 10 the drift guard goes red on a committed map that differs from the code, and on a header that is gone
cd "$ROOT"
if [ -f 1_cicd/src/data/lib-usage.json ]; then
    python3 -B - "$W" <<'PY'
import json, sys
d = json.load(open("1_cicd/src/data/lib-usage.json"))
app = next(a for a, v in d["apps"].items() if v.get("mapped") and any(isinstance(x["used"], list) and x["used"] for x in v["libs"].values()))
lib = next(l for l, x in d["apps"][app]["libs"].items() if isinstance(x["used"], list) and x["used"])
d["apps"][app]["libs"][lib]["used"].pop()
json.dump(d, open(sys.argv[1] + "/drift.json", "w"), indent=1)
d["_generated"] = "hand edited"
json.dump(d, open(sys.argv[1] + "/hdr.json", "w"), indent=1)
PY
    python3 -B "$TOOL" check "$ROOT" --data "$W/drift.json" >/dev/null && fail "the drift guard passed a map with a used file removed" || ok "the drift guard fails on a map that differs from the code"
    python3 -B "$TOOL" check "$ROOT" --data "$W/hdr.json" >/dev/null && fail "the drift guard passed a map without its DO NOT EDIT header" || ok "the drift guard fails on a lost DO NOT EDIT header"
else
    fail "1_cicd/src/data/lib-usage.json is missing"
fi

echo
[ "$FAILURES" -eq 0 ] && echo "lib usage: all cases held" || { echo "lib usage: $FAILURES case(s) failed"; exit 1; }
