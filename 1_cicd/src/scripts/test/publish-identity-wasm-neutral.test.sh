#!/usr/bin/env bash
# #2216 S6: the wasm job of a shared app (cloud-android-wasm-inject.py: the fenced WASM-MANAGED job and the `# wasm-managed` trigger lines) builds
# the wasm, not the APK, so it moves no APK publish identity; a src/wasmJsMain set (the browser twins, never compiled by Android) moves none either.
# Anything else (the build job, a plain trigger line, src/main) still does. Drives the REAL cloud-android-source-identity.sh on a fixture git repo.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
ID="$ROOT/1_cicd/src/scripts/cloud-android-source-identity.sh"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
F="$W/fx"; WF="$F/1_cicd/src/cicd/ship-cloud-a.yml"
mkdir -p "$F/1_cicd/src/cicd" "$F/ac_cloud-a/app/src/main/java" "$F/ab_cloud-libs-shared/web" "$F/ab_cloud-libs-shared/libs/kit/src/main/java"
echo '{}' > "$F/ac_cloud-a/build.json"; echo 'class A' > "$F/ac_cloud-a/app/src/main/java/A.kt"
printf 'android {}\n' > "$F/ac_cloud-a/app/build.gradle"; printf 'android {}\n' > "$F/ab_cloud-libs-shared/libs/kit/build.gradle"
echo 'class K' > "$F/ab_cloud-libs-shared/libs/kit/src/main/java/K.kt"; echo 'x' > "$F/ab_cloud-libs-shared/web/shim.kt"
cat > "$WF" <<'Y'
name: x
env:
  WORK_DIR: ac_cloud-a
on:
  push:
    paths:
      - "ab_cloud-libs-shared/libs/kit/**"
      - "ac_cloud-a/**"
jobs:
  build_and_publish:
    runs-on: ubuntu-latest
    steps:
      - run: echo build
Y
git -C "$F" init -q . && git -C "$F" add -A && git -C "$F" -c user.email=t@t -c user.name=t commit -qm base
export CLOUD_ANDROID_ROOT="$F"
ident() { sh "$ID" compute ac_cloud-a 2>/dev/null; }
commit() { git -C "$F" add -A && git -C "$F" -c user.email=t@t -c user.name=t commit -qm "$1"; }
BASE="$(ident)"; [ -n "$BASE" ] || fail "fixture: empty identity"

python3 - "$WF" <<'PY'
import sys
p = sys.argv[1]; t = open(p).read()
t = t.replace('      - "ac_cloud-a/**"\n', '      - "ac_cloud-a/**"\n      - "ab_cloud-libs-shared/web/**"  # wasm-managed\n', 1)
t += ("  # \u2500\u2500 WASM-MANAGED: injected by cloud-android-wasm-inject.py \u2500\u2500\n  wasm:\n    uses: ./.github/workflows/_ship-wasm.yml\n"
      "    secrets: inherit\n  # \u2500\u2500 end WASM-MANAGED \u2500\u2500\n")
open(p, "w").write(t)
PY
commit "inject wasm"
[ "$(ident)" = "$BASE" ] && ok "injecting the wasm job and its trigger line moves no identity" || fail "N1 injecting the wasm job moved the identity"

echo 'y' > "$F/ab_cloud-libs-shared/web/shim.kt"; commit "edit a wasm-only input"
[ "$(ident)" = "$BASE" ] && ok "an edit under a wasm-managed trigger path moves no identity" || fail "N2 a wasm-managed trigger path is hashed into the APK"

sed -i 's|uses: ./.github/workflows/_ship-wasm.yml|uses: ./.github/workflows/_ship-wasm.yml\n    with: { app_dir: ac_cloud-a }|' "$WF"; commit "edit inside fence"
[ "$(ident)" = "$BASE" ] && ok "editing the wasm job inside the fence moves no identity" || fail "N3 an edit inside the fence moved the identity"

mkdir -p "$F/ab_cloud-libs-shared/libs/kit/src/wasmJsMain/kotlin" "$F/ac_cloud-a/app/src/wasmJsMain/kotlin"
echo 'fun platformX() = 1' > "$F/ab_cloud-libs-shared/libs/kit/src/wasmJsMain/kotlin/T.kt"; echo 'fun platformY() = 1' > "$F/ac_cloud-a/app/src/wasmJsMain/kotlin/T.kt"
commit "browser twins"
# The FIRST src/wasmJsMain of a module changes how its directory is hashed (child by child instead of one tree, exactly as a first src/test
# does), so the identity moves once; from then on nothing inside the set reaches it.
TWINS="$(ident)"
echo 'fun platformX() = 2' > "$F/ab_cloud-libs-shared/libs/kit/src/wasmJsMain/kotlin/T.kt"; echo 'fun platformZ() = 3' > "$F/ac_cloud-a/app/src/wasmJsMain/kotlin/Z.kt"
commit "edit the browser twins"
[ "$(ident)" = "$TWINS" ] && ok "editing a src/wasmJsMain set (lib and app) moves no identity" || fail "N4 an edit inside src/wasmJsMain moved the identity"
# ...but a wasm ASSET's identity (--paths-from: what a wasm gate hashes) is made of those sources and must move
printf 'ac_cloud-a/app\nab_cloud-libs-shared/libs/kit\n' > "$W/wasm-inputs.txt"
ASSET="$(sh "$ID" compute ac_cloud-a --paths-from "$W/wasm-inputs.txt" 2>/dev/null)"
echo 'fun platformZ() = 4' > "$F/ac_cloud-a/app/src/wasmJsMain/kotlin/Z.kt"; commit "edit a twin again"
[ "$(ident)" = "$TWINS" ] && ok "the APK identity still ignores it" || fail "N5 the APK identity moved on a wasmJsMain edit"
[ "$(sh "$ID" compute ac_cloud-a --paths-from "$W/wasm-inputs.txt" 2>/dev/null)" != "$ASSET" ] && ok "M5 the wasm asset identity (--paths-from) moves on a src/wasmJsMain edit" \
    || fail "M5 a wasm asset's own src/wasmJsMain is not in its identity (the page would never republish)"
BASE="$TWINS"

# #2503 the app's script naming a LIBRARY's src/wasmJsMain (its browser twins, compiled into the page) routes nothing of the app's own set
echo "kotlin.sourceSets.wasmJsMain.kotlin.srcDir('../../ab_cloud-libs-shared/libs/kit/src/wasmJsMain/kotlin')" >> "$F/ac_cloud-a/app/build.gradle"; commit "name a library's twins"
FOREIGN="$(ident)"
echo 'fun platformZ() = 5' > "$F/ac_cloud-a/app/src/wasmJsMain/kotlin/Z.kt"; commit "edit the app twin"
[ "$(ident)" = "$FOREIGN" ] && ok "another module's src/wasmJsMain in the app's script keeps the app's twins out of the APK identity" \
    || fail "N6 naming a library's src/wasmJsMain hashed the app's own twins into the APK"
# ...while the module's own set, named through its own directory, is routed in and counts
echo "kotlin.srcDir('../app/src/wasmJsMain/kotlin')" >> "$F/ac_cloud-a/app/build.gradle"; commit "route the own twins in"
OWN="$(ident)"
echo 'fun platformZ() = 6' > "$F/ac_cloud-a/app/src/wasmJsMain/kotlin/Z.kt"; commit "edit the routed twin"
[ "$(ident)" != "$OWN" ] && ok "M7 the module's own set named by a relative path still moves the identity" || fail "M7 a routed src/wasmJsMain was dropped"
git -C "$F" -c user.email=t@t -c user.name=t revert --no-edit HEAD HEAD~1 HEAD~2 HEAD~3 >/dev/null
BASE="$(ident)"

# a Kotlin Multiplatform module (a hand-made web root) is MADE of its wasmJsMain: its own identity (no --paths-from) keeps it
mkdir -p "$F/ac_cloud-a/web/src/wasmJsMain/kotlin"; printf 'plugins { alias(libs.plugins.kotlin.multiplatform) }\n' > "$F/ac_cloud-a/web/build.gradle.kts"
echo 'fun main() {}' > "$F/ac_cloud-a/web/src/wasmJsMain/kotlin/Main.kt"
printf 'name: w\nenv:\n  WORK_DIR: ac_cloud-a/web\non:\n  push:\n    paths:\n      - "ac_cloud-a/web/**"\njobs:\n  b:\n    runs-on: x\n' > "$F/1_cicd/src/cicd/ship-cloud-a-wasm.yml"
commit "a web root"
WEB="$(sh "$ID" compute ac_cloud-a/web 2>/dev/null)"
echo 'fun main() { println() }' > "$F/ac_cloud-a/web/src/wasmJsMain/kotlin/Main.kt"; commit "edit the web root"
[ "$(sh "$ID" compute ac_cloud-a/web 2>/dev/null)" != "$WEB" ] && ok "M6 a multiplatform web root's own wasmJsMain still moves its identity" \
    || fail "M6 a web root's wasmJsMain was dropped (the page would never republish)"
git -C "$F" rm -rq ac_cloud-a/web 1_cicd/src/cicd/ship-cloud-a-wasm.yml && commit "drop the web root"
BASE="$(ident)"

# mutants
echo 'class K2' > "$F/ab_cloud-libs-shared/libs/kit/src/main/java/K.kt"; commit "lib android source"
[ "$(ident)" != "$BASE" ] && ok "M1 an edit of the lib's src/main still moves the identity" || fail "M1 a src/main edit stayed hidden"
git -C "$F" -c user.email=t@t -c user.name=t revert --no-edit HEAD >/dev/null
[ "$(ident)" = "$BASE" ] && ok "reverting it restores the identity" || fail "revert did not restore the identity"

sed -i 's|      - "ab_cloud-libs-shared/web/\*\*"  # wasm-managed|      - "ab_cloud-libs-shared/web/**"|' "$WF"; commit "unmarked trigger"
[ "$(ident)" != "$BASE" ] && ok "M2 the same trigger line without the marker is an APK input again" || fail "M2 an unmarked trigger line stayed hidden"
git -C "$F" -c user.email=t@t -c user.name=t revert --no-edit HEAD >/dev/null

python3 - "$WF" <<'PY'
import sys
p = sys.argv[1]; t = open(p).read()
t = t.replace("      - run: echo build\n", "      - run: echo build2\n", 1)
open(p, "w").write(t)
PY
commit "build step"
[ "$(ident)" != "$BASE" ] && ok "M3 an edit of the build job outside the fence still moves the identity" || fail "M3 a build-step edit stayed hidden"

printf 'android { sourceSets.main.kotlin.srcDirs += "src/wasmJsMain/kotlin" }\n' > "$F/ab_cloud-libs-shared/libs/kit/build.gradle"
git -C "$F" -c user.email=t@t -c user.name=t revert --no-edit HEAD >/dev/null; commit "a gradle that routes wasmJsMain into Android"
[ "$(ident)" != "$BASE" ] && ok "M4 a wasmJsMain an Android build names is hashed again" || fail "M4 a wasmJsMain routed into Android stayed hidden"

[ "$FAILURES" -eq 0 ] && { echo "== RESULT(#2216 wasm-neutral identity): held =="; exit 0; }
echo "== RESULT(#2216 wasm-neutral identity): $FAILURES check(s) failed =="; exit 1
