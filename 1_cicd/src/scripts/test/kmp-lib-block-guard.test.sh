#!/usr/bin/env bash
# Mutants of cloud-android-kmp-lib-block-guard.py over a fixture tree: the clean tree passes, each mutation turns it red.
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/../../../.." && pwd)"
GUARD="$ROOT/1_cicd/src/scripts/cloud-android-kmp-lib-block-guard.py"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
L=ab_cloud-libs-shared/libs
FAILS=0

fresh() {
    rm -rf "${T:?}/r"; mkdir -p "$T/r/$L/one" "$T/r/$L/two" "$T/r/ac_a/app" "$T/r/ac_b/app"
    for lib in one two; do
        printf "def lib_namespace = 'fx.%s'\n// BEGIN fleet-kmp-android\napply plugin: 'com.android.kotlin.multiplatform.library'\n// END fleet-kmp-android\n" "$lib" > "$T/r/$L/$lib/build.gradle"
    done
    for app in ac_a ac_b; do
        echo '{}' > "$T/r/$app/build.json"
        printf "dependencies { implementation project(':libs:one'); implementation project(':libs:two') }\n" > "$T/r/$app/app/build.gradle"
    done
}
expect() {  # exit code, message fragment, case name
    out="$(PYTHONDONTWRITEBYTECODE=1 python3 "$GUARD" "$T/r")"; rc=$?
    if [ "$rc" = "$1" ] && grep -qF -- "$2" <<<"$out"; then echo "ok     $3"; else echo "FAIL   $3 (rc=$rc): $out"; FAILS=$((FAILS + 1)); fi
}
convert() { printf "plugins { id 'com.android.application'\n    id 'fleet.kmp.app'\n}\n" >> "$T/r/$1/app/build.gradle"; }

fresh; expect 0 "2 lib(s) carry the block" "the clean tree holds"
fresh; sed -i 's/multiplatform.library/multiplatform.library\x27 \/\/ x/' "$T/r/$L/two/build.gradle"; expect 1 "B1 the blocks differ" "one byte of one block differs"
fresh; sed -i '/END fleet-kmp-android/d' "$T/r/$L/two/build.gradle"; expect 1 "B1 two: a fleet-kmp-android marker is missing" "an END marker is lost"
fresh; sed -i '/fleet-kmp-android/d' "$T/r/$L/two/build.gradle"; expect 1 "outside the markers" "both markers are lost"
fresh; convert ac_a; expect 0 "1 app(s) on fleet.kmp.app: HELD" "one consumer of two converted: still deferred"
fresh; convert ac_a; convert ac_b; expect 1 "B2 one: all 2 consumers" "every consumer converted, the block remains"

# B3: an AGP 9 module (Cloud Camera's :shared) no module map names
agp9() {  # agp9 <lib build script body>
    fresh; mkdir -p "$T/r/$L/three" "$T/r/ac_b/shared"
    printf "%s\n" "$1" > "$T/r/$L/three/build.gradle"
    printf "plugins {\n    id 'com.android.kotlin.multiplatform.library'\n}\ndependencies { implementation project(':libs:three') }\n" > "$T/r/ac_b/shared/build.gradle"
}
agp9 "plugins { id 'fleet.kmp.lib' apply false }
apply plugin: 'fleet.kmp.lib'"; expect 0 "HELD" "a lib that leaves the Android plugin to fleet.kmp.lib holds under AGP 9"
agp9 "plugins {
    id 'com.android.library'
    id 'fleet.kmp.lib'
}"; expect 1 "B3 three: applies com.android.library" "a multiplatform lib hardwired to com.android.library under an AGP 9 consumer"

[ "$FAILS" = 0 ] || { echo "kmp-lib-block-guard.test: $FAILS case(s) failed"; exit 1; }
echo "kmp-lib-block-guard.test: all cases passed"
