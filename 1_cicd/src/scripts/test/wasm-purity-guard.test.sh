#!/usr/bin/env bash
# ╔══════════════════════════════════════════════════════════════════════╗
# ║ wasm-purity-guard.test — prove the guard FAILS on each rule it holds  ║
# ╚══════════════════════════════════════════════════════════════════════╝
#
# #876. (1) the real tree must pass. (2) a synthetic fleet (the real guard, the real
# data file, the real ui-kit commonMain) is required to pass, then broken one rule
# at a time; each break is proven to have landed and the guard must go red NAMING
# the rule. A comment or a string that merely mentions android.* must stay green
# (the guard reads code, not prose).
#
# python3 and coreutils only; no network, no build.
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
GUARD="$ROOT/1_cicd/src/scripts/cloud-android-wasm-purity-guard.py"
DATA=1_cicd/src/data/wasm-migration.json
LIB=ab_cloud-libs-shared/libs/ui-kit
KT=$LIB/src/commonMain/kotlin/com/diegonmarcos/superapp/uikit/CloudKit.kt
LIB2=ab_cloud-libs-shared/libs/bottomnav
KT2=$LIB2/src/commonMain/kotlin/com/diegonmarcos/superapp/bottomnav/BottomNavBar.kt
for f in "$GUARD" "$ROOT/$DATA" "$ROOT/$KT" "$ROOT/$KT2"; do
    [ -f "$f" ] || { echo "ERROR missing source: $f — this test is unrun, not passing"; exit 1; }
done
export PYTHONDONTWRITEBYTECODE=1
MOD=ac_cloud-calc/num
MKT=$MOD/src/commonMain/kotlin/com/diegonmarcos/cloudcalc/num/Dec.kt
APP=ac_cloud-c3
KAPP=ac_cloud-calc   # #2463 the app and module on the fleet convention plugins
BL=ab_cloud-libs-shared/build-logic
DAPP=ac_cloud-mail   # #2490 an app applying the plugin in the Kotlin DSL
AKT=$APP/app/src/commonMain/kotlin/com/diegonmarcos/cloudc3/Declarations.kt

FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
T="$WORK/t"

# ── (1) the real tree ───────────────────────────────────────────────────────
out="$(python3 "$GUARD" "$ROOT")"; rc=$?
if [ "$rc" -eq 0 ]; then ok "the real tree passes ($(tail -1 <<<"$out"))"
else fail "the real tree is red (rc=$rc)"; printf '%s\n' "$out" | grep FAIL; fi

# ── (2) the synthetic fleet ─────────────────────────────────────────────────
stage() {
    rm -rf "$T"; mkdir -p "$T/1_cicd/src/data" "$T/$LIB" "$T/ab_cloud-libs-shared/web" "$T/ac_cloud-fix/web/src/wasmJsMain/kotlin" "$T/ab_cloud-libs-shared/libs/other"
    cp "$ROOT/$DATA" "$T/$DATA"; cp "$ROOT/1_cicd/src/data/app-families.json" "$T/1_cicd/src/data/"
    # the synthetic fleet holds two libs: the baseline of the others (a lib joins web.json when it moves its pure files to commonMain) is not part of it
    python3 - "$T/$DATA" <<'PY'
import json, sys
p = sys.argv[1]; d = json.load(open(p))
d["baseline"]["libs"] = {k: v for k, v in d["baseline"]["libs"].items() if k in ("ui-kit", "bottomnav")}
d["baseline"]["total"] = sum(d["baseline"]["libs"].values())
d["baseline"]["apps"] = {k: v for k, v in d["baseline"]["apps"].items() if k in ("ac_cloud-c3", "ac_cloud-calc", "ac_cloud-mail")}   # the only apps the fleet holds; the real tree holds the rest
d["baseline"]["modules"] = {k: v for k, v in d["baseline"]["modules"].items() if k == "ac_cloud-calc/num"}   # #2350 the one module the fleet holds
d["handmade"] = []   # #2539 the synthetic fleet ships no hand-written page
json.dump(d, open(p, "w"), indent=2)
PY
    mkdir -p "$T/$MOD/src"; cp -r "$ROOT/$MOD/src/commonMain" "$T/$MOD/src/"; cp "$ROOT/$MOD/build.gradle" "$T/$MOD/"; cp "$ROOT/ac_cloud-calc/build.json" "$T/ac_cloud-calc/"
    cp -r "$ROOT/$LIB/src" "$ROOT/$LIB/build.gradle" "$T/$LIB/"
    mkdir -p "$T/$LIB2/src/androidMain"; cp -r "$ROOT/$LIB2/src/commonMain" "$T/$LIB2/src/"; cp -r "$ROOT/$LIB2/src/androidMain/res" "$T/$LIB2/src/androidMain/"; cp "$ROOT/$LIB2/build.gradle" "$T/$LIB2/"   # #2216 its res: the generated R
    mkdir -p "$T/$KAPP/app/src"; cp -r "$ROOT/$KAPP/app/src/commonMain" "$T/$KAPP/app/src/"; cp "$ROOT/$KAPP/app/build.gradle" "$T/$KAPP/app/"; cp -r "$ROOT/$BL" "$T/$BL"
    mkdir -p "$T/$DAPP/app/src"; cp -r "$ROOT/$DAPP/app/src/commonMain" "$T/$DAPP/app/src/"; cp "$ROOT/$DAPP/app/build.gradle.kts" "$T/$DAPP/app/"
    printf '{"libs": ["ui-kit", "bottomnav"]}\n' > "$T/ab_cloud-libs-shared/web/web.json"
    mkdir -p "$T/$APP/app/src" "$T/$APP/web"; cp -r "$ROOT/$APP/app/src/commonMain" "$T/$APP/app/src/"; cp "$ROOT/$APP/app/build.gradle" "$T/$APP/app/"; mkdir -p "$T/$APP/app/src/main/java"; echo "class MainActivity" > "$T/$APP/app/src/main/java/MainActivity.kt"; printf 'wasmJsMain { kotlin.srcDir("../app/src/commonMain/kotlin") }\n' > "$T/$APP/web/build.gradle.kts"   # #2216 step 6: the app held by baseline.apps; a synthetic web/ project (W3, W5), #2358 removed the real one
    touch "$T/ab_cloud-libs-shared/web/settings.gradle.kts" "$T/ac_cloud-fix/web/settings.gradle.kts"
    printf 'package fix\n// a comment may name android.util.Log and java.io.File and BuildConfig freely\nval s = "R.string.x android.os"\nfun main() {}\n' \
        > "$T/ac_cloud-fix/web/src/wasmJsMain/kotlin/Main.kt"
}

# mutate <label> <file> <python-edit-of-s> <expected-substring>
mutate() {
    stage
    local before after out rc
    before="$(cat "$T/$2")"
    python3 -c "import re,json,sys; p=sys.argv[1]; s=open(p).read(); $3; open(p,'w').write(s)" "$T/$2"
    after="$(cat "$T/$2")"
    if [ "$before" = "$after" ]; then fail "$1: the mutation did not land — the fixture moved"; return; fi
    out="$(python3 "$GUARD" "$T")"; rc=$?
    if [ "$rc" -eq 1 ] && grep -qF -- "$4" <<<"$out"; then ok "$1 goes red ($4)"
    else fail "$1 stayed green or named the wrong thing (rc=$rc)"; printf '%s\n' "$out" | tail -4; fi
}

stage
out="$(python3 "$GUARD" "$T")"; rc=$?
if [ "$rc" -eq 0 ]; then ok "the unbroken synthetic fleet passes, prose naming android.* included ($(tail -1 <<<"$out"))"
else fail "the unbroken synthetic fleet is red (rc=$rc)"; printf '%s\n' "$out" | grep FAIL; fi

mutate "an android import in a lib's commonMain"  "$KT" "s=s.replace('import androidx.compose.ui.Modifier','import android.os.PowerManager\nimport androidx.compose.ui.Modifier')" "W1 $KT"
mutate "a fully qualified shim name in commonMain (only an import is a T2 name)" "$KT" "s+='\nval l = android.util.Log.d(\"a\", \"b\")\n'" "W1 $KT"
mutate "an androidx.fragment import"              "$KT" "s=s.replace('import androidx.compose.ui.Modifier','import androidx.fragment.app.Fragment\nimport androidx.compose.ui.Modifier')" "androidx.(activity|fragment|core|lifecycle|navigation|appcompat)"
mutate "an android import in bottomnav's commonMain" "$KT2" "s=s.replace('import androidx.compose.ui.Modifier','import android.os.PowerManager\nimport androidx.compose.ui.Modifier')" "W1 $KT2"
mutate "the framework's R in bottomnav's commonMain (only the lib's own R is generated)" "$KT2" "s+='\nval r = android.R.string.ok\n'" "R.<resource>"
mutate "bottomnav's commonMain lines go DOWN"     "$KT2" "s=s.replace('internal const val TAG_CONTENT = \"bottomnav_content\"\n','')" "W2 bottomnav"
mutate "java.io.File in commonMain"               "$KT" "s+='\nval f = java.io.File(\"x\")\n'" "java.io.File"
mutate "org.json in commonMain"                   "$KT" "s+='\nval j = org.json.JSONObject()\n'" "org.json"
mutate "BuildConfig in commonMain"                "$KT" "s+='\nval v = BuildConfig.DEBUG\n'" "BuildConfig"
mutate "a resource id in commonMain"              "$KT" "s+='\nval r = R.string.app_name\n'" "R.<resource>"
mutate "android in the wasm web root"             "ac_cloud-fix/web/src/wasmJsMain/kotlin/Main.kt" "s+='\nval c: android.content.Context? = null\n'" "W1 ac_cloud-fix/web"
mutate "commonMain lines go DOWN"                 "$KT" "s=s.replace('const val DIALOG_DISMISS: String = \"kit:dialog:dismiss\"\n','')" "W2 ui-kit"
mutate "commonMain lines go UP unrecorded"        "$KT" "s+='\nval extra = 1\n'" "raise baseline.libs.ui-kit"
# #2539 W6: a hand-written page beyond the handmade list goes red, and so does a listed page that is gone
w6() {  # <label> <setup> <expected-substring>
    stage; eval "$2"
    out="$(python3 "$GUARD" "$T")"; rc=$?
    if [ "$rc" -eq 1 ] && grep -qF -- "$3" <<<"$out"; then ok "$1 goes red ($3)"
    else fail "$1 stayed green or named the wrong thing (rc=$rc)"; printf '%s\n' "$out" | tail -4; fi
}
w6 "a new hand-written page in an app's assets" 'mkdir -p "$T/ac_cloud-fix/app/src/main/assets"; echo "<html></html>" > "$T/ac_cloud-fix/app/src/main/assets/page.html"' "W6 ac_cloud-fix/app/src/main/assets/page.html is a new hand-written page"
w6 "a new hand-written page in an app's data/web" 'mkdir -p "$T/ac_cloud-fix/data/web/sub"; echo "<html></html>" > "$T/ac_cloud-fix/data/web/sub/p.html"' "W6 ac_cloud-fix/data/web/sub/p.html is a new hand-written page"
w6 "a new hand-written page in a lib's assets" 'mkdir -p "$T/$LIB/src/main/assets/x"; echo "<html></html>" > "$T/$LIB/src/main/assets/x/v.html"' "W6 $LIB/src/main/assets/x/v.html is a new hand-written page"
w6 "a listed page that no longer ships (the list only shrinks)" 'python3 -c "import json,sys; p=sys.argv[1]; d=json.load(open(p)); d[\"handmade\"]=[\"ac_cloud-fix/data/web/gone.html\"]; json.dump(d,open(p,\"w\"))" "$T/$DATA"' "W6 stale handmade entry ac_cloud-fix/data/web/gone.html"
stage; mkdir -p "$T/ac_cloud-fix/data/web"; echo "<html></html>" > "$T/ac_cloud-fix/data/web/kept.html"; python3 -c "import json,sys; p=sys.argv[1]; d=json.load(open(p)); d['handmade']=['ac_cloud-fix/data/web/kept.html']; json.dump(d,open(p,'w'))" "$T/$DATA"
out="$(python3 "$GUARD" "$T")"; rc=$?
if [ "$rc" -eq 0 ]; then ok "a listed hand-written page stays green until it moves"; else fail "a listed page went red (rc=$rc)"; printf '%s\n' "$out" | grep FAIL; fi
stage; mkdir -p "$T/ac_cloud-fix/web/build"; echo "<html></html>" > "$T/ac_cloud-fix/web/build/index.html"; mkdir -p "$T/ac_cloud-fix/app/build/intermediates/assets"; echo "<html></html>" > "$T/ac_cloud-fix/app/build/intermediates/assets/x.html"
out="$(python3 "$GUARD" "$T")"; rc=$?
if [ "$rc" -eq 0 ]; then ok "a generated page under build/ is not hand-written"; else fail "a build output went red (rc=$rc)"; printf '%s\n' "$out" | grep FAIL; fi
# #2216 S3: what every wasm root provides is not forbidden in a LIB's commonMain (a T2 file moves unchanged); each green case is proven green
green() {  # <label> <file> <python-edit-of-s>
    stage; [ -n "${4:-}" ] && eval "$4"
    python3 -c "import re,json,sys; p=sys.argv[1]; s=open(p).read(); $3; open(p,'w').write(s)" "$T/$2"
    python3 - "$T" <<'PY'
import json, os, re, sys
t = sys.argv[1]; d = json.load(open(os.path.join(t, "1_cicd/src/data/wasm-migration.json")))
tot = 0
for lib in d["baseline"]["libs"]:
    n = 0
    for dp, _, fs in os.walk(os.path.join(t, "ab_cloud-libs-shared/libs", lib, "src/commonMain")):
        n += sum(sum(1 for l in open(os.path.join(dp, f)) if l.strip()) for f in fs if f.endswith(".kt"))
    d["baseline"]["libs"][lib] = n; tot += n
d["baseline"]["total"] = tot
json.dump(d, open(os.path.join(t, "1_cicd/src/data/wasm-migration.json"), "w"), indent=2)
PY
    out="$(python3 "$GUARD" "$T")"; rc=$?
    if [ "$rc" -eq 0 ]; then ok "$1 stays green"; else fail "$1 went red (rc=$rc)"; printf '%s\n' "$out" | grep FAIL | head -3; fi
}
green "an import of a shim name (android.content.Context, org.json.JSONObject) in a lib's commonMain" "$KT2" "s=s.replace('import androidx.compose.ui.Modifier','import android.content.Context\nimport org.json.JSONObject\nimport androidx.compose.ui.Modifier')"
green "R.<type> in a lib with src/main/res (the generated R)" "$KT2" "s+='\nval r = R.dimen.bottom_nav_pill_inset\n'"
mutate "a lib outside BUILDCONFIG_DEBT importing its own BuildConfig (the debt list only shrinks)" "$KT2" "s=s.replace('import androidx.compose.ui.Modifier','import com.diegonmarcos.superapp.bottomnav.BuildConfig\nimport androidx.compose.ui.Modifier')+'\nval b = BuildConfig.DEBUG\n'" "BuildConfig"

stage
mkdir -p "$T/ab_cloud-libs-shared/libs/other/src/commonMain/kotlin"; echo 'package o' > "$T/ab_cloud-libs-shared/libs/other/src/commonMain/kotlin/O.kt"
out="$(python3 "$GUARD" "$T")"; rc=$?
if [ "$rc" -eq 1 ] && grep -qF "W3 other has src/commonMain but is not in" <<<"$out" && grep -qF "W4 other" <<<"$out"; then ok "a lib with commonMain, not in web.libs and without the gradle line goes red (W3, W4)"
else fail "an unlisted commonMain lib stayed green (rc=$rc)"; printf '%s\n' "$out" | tail -4; fi
mutate "the web root forgets the lib"             "ab_cloud-libs-shared/web/web.json" "s=s.replace('\"ui-kit\"','\"nope\"')" "W3 ab_cloud-libs-shared/web/web.json::libs names nope"
mutate "bottomnav stops being multiplatform, so nothing compiles its commonMain" "$LIB2/build.gradle" "s=s.replace(\"apply plugin: 'org.jetbrains.kotlin.multiplatform'\",'')" "W4 bottomnav"
mutate "ui-kit stops being multiplatform, so nothing compiles its commonMain" "$LIB/build.gradle" "s=s.replace(\"apply plugin: 'org.jetbrains.kotlin.multiplatform'\",'')" "W4 ui-kit"

# #2216 step 6: the app's commonMain (no allowance at all), its ratchet, its web build and its APK sources
mutate "an android import in the app's commonMain (no shim allowance for an app)" "$AKT" "s='import android.content.Context\n'+s" "W1 $AKT"
mutate "BuildConfig in the app's commonMain"      "$AKT" "s+='\nval v = BuildConfig.DEBUG\n'" "BuildConfig"
mutate "a resource id in the app's commonMain"    "$AKT" "s+='\nval r = R.string.app_name\n'" "R.<resource>"
mutate "the app's commonMain lines go DOWN"       "$AKT" "s='\n'.join(l for l in s.split('\n') if not l.startswith('import '))" "W2 ac_cloud-c3"
mutate "the app's commonMain lines go UP unrecorded" "$AKT" "s+='\nval extra = 1\n'" "raise baseline.apps.ac_cloud-c3"
mutate "a module's commonMain lines go UP unrecorded"  "$MKT" "s+='\nval extra = 1\n'" "raise baseline.modules.ac_cloud-calc/num"
mutate "a module's commonMain names java.*"            "$MKT" "s+='\nval extra = java.util.Random()\n'" "is not wasm-pure"
mutate "a module drops fleet.kmp.lib"                  "$MOD/build.gradle" "s=s.replace(\"id 'fleet.kmp.lib'\",'')" "W4 ac_cloud-calc/num"
mutate "a module declares fleet.kmp.lib apply false"   "$MOD/build.gradle" "s=s.replace(\"id 'fleet.kmp.lib'\",\"id 'fleet.kmp.lib' apply false\")" "W4 ac_cloud-calc/num"
mutate "the app drops fleet.kmp.app"                   "$KAPP/app/build.gradle" "s=s.replace(\"id 'fleet.kmp.app'\",'')" "W4 ac_cloud-calc"
mutate "the app takes fleet.kmp.lib (no androidTarget)" "$KAPP/app/build.gradle" "s=s.replace(\"id 'fleet.kmp.app'\",\"id 'fleet.kmp.lib'\")" "W4 ac_cloud-calc"
mutate "the app declares fleet.kmp.app apply false"    "$KAPP/app/build.gradle" "s=s.replace(\"id 'fleet.kmp.app'\",\"id 'fleet.kmp.app' apply false\")" "W4 ac_cloud-calc"
G='id("fleet.kmp.app")'
mutate "the Kotlin DSL app drops fleet.kmp.app"         "$DAPP/app/build.gradle.kts" "s=s.replace('$G','')" "W4 ac_cloud-mail"
mutate "the Kotlin DSL app comments the plugin out"     "$DAPP/app/build.gradle.kts" "s=s.replace('$G','// $G')" "W4 ac_cloud-mail"
mutate "the Kotlin DSL app takes fleet.kmp.lib"         "$DAPP/app/build.gradle.kts" "s=s.replace('$G','id(\"fleet.kmp.lib\")')" "W4 ac_cloud-mail"
mutate "the Kotlin DSL app declares it apply false"     "$DAPP/app/build.gradle.kts" "s=s.replace('$G','$G apply false')" "W4 ac_cloud-mail"
mutate "the Kotlin DSL app declares it .apply(false)"   "$DAPP/app/build.gradle.kts" "s=s.replace('$G','$G.apply(false)')" "W4 ac_cloud-mail"
mutate "build-logic unmaps fleet.kmp.app"              "$BL/build.gradle" "s=s.replace(\"'fleet.KmpAppPlugin'\",\"'fleet.KmpLibPlugin'\")" "no longer maps fleet.kmp.app"
mutate "build-logic unmaps fleet.kmp.lib"              "$BL/build.gradle" "s=s.replace(\"'fleet.KmpLibPlugin'\",\"'fleet.KmpAppPlugin'\")" "no longer maps fleet.kmp.lib"
mutate "Kmp.groovy stops applying multiplatform"       "$BL/src/main/groovy/fleet/Kmp.groovy" "s=s.replace('org.jetbrains.kotlin.multiplatform','org.jetbrains.kotlin.jvm')" "no longer applies org.jetbrains.kotlin.multiplatform"
mutate "KmpAppPlugin stops calling androidTarget()"    "$BL/src/main/groovy/fleet/KmpAppPlugin.groovy" "s=s.replace('kotlin.androidTarget()','kotlin.jvm()')" "no longer calls androidTarget()"
mutate "the app's Android build stops adding commonMain" "$APP/app/build.gradle" "s=s.replace(\"id 'fleet.kmp.app'\",\"id 'fleet.kmp.app' apply false\")" "W4 ac_cloud-c3"
mutate "the app's web build stops compiling commonMain" "$APP/web/build.gradle.kts" "s=s.replace('\"../app/src/commonMain/kotlin\"','\"nowhere\"')" "W3 ac_cloud-c3"
mutate "String.format in the app's commonMain"    "$AKT" "s+='\nval f = \"%d\".format(1)\n'" "is not wasm-pure: .format("
mutate "a JVM import in the app's commonMain"      "$AKT" "s='import java.util.UUID\n'+s" "is not wasm-pure: import java."
mutate "an unshared fleet lib in the app's commonMain" "$AKT" "s='import com.diegonmarcos.superapp.perms.PermsPlan\n'+s" "is not wasm-pure: import com.diegonmarcos."
mutate "compose resources in the app's commonMain" "$AKT" "s='import androidx.compose.ui.res.stringResource\n'+s" "is not wasm-pure: androidx.compose.ui.res"
mutate "System in the app's commonMain"            "$AKT" "s+='\nval t = System.currentTimeMillis()\n'" "is not wasm-pure: System."
mutate "the web build takes a file of app/src/main" "$APP/web/build.gradle.kts" "s+='\nval extra = \"MainActivity.kt\"\n'" "W5 ac_cloud-c3"
mutate "the web build compiles app/src/main"       "$APP/web/build.gradle.kts" "s+='\nval extra = \"../app/src/main/java\"\n'" "W5 ac_cloud-c3"
# #2463 libs:ui-nav-bars is multiplatform: its bar and Configs packages are shared, no exemption is left and none may be added
ANAV=$APP/app/src/commonMain/kotlin/com/diegonmarcos/cloudc3/C3BottomNav.kt
ATILES=$APP/app/src/commonMain/kotlin/com/diegonmarcos/cloudc3/cloud/IndexTiles.kt
mutate "a second forbidden hit in C3BottomNav"   "$ANAV" "s='import com.diegonmarcos.superapp.perms.PermsPlan\n'+s" "C3BottomNav.kt is not wasm-pure"
mutate "a forbidden hit in IndexTiles"            "$ATILES" "s+='\nval t = System.currentTimeMillis()\n'" "IndexTiles.kt is not wasm-pure"
mutate "another compose resource in IndexTiles"   "$ATILES" "s+='\nimport androidx.compose.ui.res.stringResource\n'" "IndexTiles.kt is not wasm-pure"
mutate "painterResource back in IndexTiles (#2267)" "$ATILES" "s='import androidx.compose.ui.res.painterResource\n'+s" "IndexTiles.kt is not wasm-pure"
mutate "an exemption entry"                 "$DATA" "d=json.loads(s); d['app_exempt'].append({'file':'$AKT','line':'import java.util.UUID','why':'x'}); s=json.dumps(d,indent=2)" "is not an approved line"
green "an import of superapp.navbarbottom.NavBarBottom in the app's commonMain" "$AKT" "s=re.sub(r'(?m)^import .*$', 'import com.diegonmarcos.superapp.navbarbottom.NavBarBottom', s, count=1)"
green "an import of superapp.fleetconfigs in the app's commonMain" "$AKT" "s=re.sub(r'(?m)^import .*$', 'import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsMenu', s, count=1)"
# #2490 libs:cgc-3d and libs:cad-core are fleet.kmp.lib with commonMain: their two packages pass, a still-Android neighbour does not
green "an import of superapp.cgc in the app's commonMain" "$AKT" "s=re.sub(r'(?m)^import .*$', 'import com.diegonmarcos.superapp.cgc.CgcSpec', s, count=1)"
green "an import of superapp.cad in the app's commonMain" "$AKT" "s=re.sub(r'(?m)^import .*$', 'import com.diegonmarcos.superapp.cad.ModelTable', s, count=1)"
mutate "a still-Android lib (superapp.core) in the app's commonMain stays forbidden" "$AKT" "s=re.sub(r'(?m)^import .*$', 'import com.diegonmarcos.superapp.core.BackgroundNet', s, count=1)" "is not wasm-pure: import com.diegonmarcos."
mutate "a package that only starts like an allowed one (superapp.cadmesh) stays forbidden" "$AKT" "s=re.sub(r'(?m)^import .*$', 'import com.diegonmarcos.superapp.cadmesh.MeshOps', s, count=1)" "is not wasm-pure: import com.diegonmarcos."
# #2490 libs:contacts is Kotlin Multiplatform (merge, channels, import in commonMain)
green "an import of superapp.contacts in the app's commonMain" "$AKT" "s=re.sub(r'(?m)^import .*$', 'import com.diegonmarcos.superapp.contacts.MergeEngine', s, count=1)"
# #2490 libs:appstore is Kotlin Multiplatform (fleet manifest, catalogue and the Store's shared pages in commonMain)
green "an import of superapp.appstore in the app's commonMain" "$AKT" "s=re.sub(r'(?m)^import .*$', 'import com.diegonmarcos.superapp.appstore.FleetManifest', s, count=1)"
mutate "a package that only starts like it (superapp.appstorex) stays forbidden" "$AKT" "s=re.sub(r'(?m)^import .*$', 'import com.diegonmarcos.superapp.appstorex.Page', s, count=1)" "is not wasm-pure: import com.diegonmarcos."
# #2490 libs:news-core (the news models and readers, Kotlin Multiplatform); libs:news stays the Android engine
green "an import of superapp.news.core in the app's commonMain" "$AKT" "s=re.sub(r'(?m)^import .*$', 'import com.diegonmarcos.superapp.news.core.GdeltArticle', s, count=1)"
mutate "the still-Android engine package (superapp.news) stays forbidden" "$AKT" "s=re.sub(r'(?m)^import .*$', 'import com.diegonmarcos.superapp.news.NewsEngine', s, count=1)" "is not wasm-pure: import com.diegonmarcos."
mutate "a package that only starts like it (superapp.news.corex) stays forbidden" "$AKT" "s=re.sub(r'(?m)^import .*$', 'import com.diegonmarcos.superapp.news.corex.Page', s, count=1)" "is not wasm-pure: import com.diegonmarcos."
# #2490 :search-core (Cloud Search's module, linked by reference; its commonMain is held by baseline.modules and compiled by search-logic-wasm.yml)
green "an import of cloudsearch.core in the app's commonMain" "$AKT" "s=re.sub(r'(?m)^import .*$', 'import com.diegonmarcos.cloudsearch.core.SearchEngine', s, count=1)"
mutate "a package that only starts like it (cloudsearch.coreui) stays forbidden" "$AKT" "s=re.sub(r'(?m)^import .*$', 'import com.diegonmarcos.cloudsearch.coreui.Page', s, count=1)" "is not wasm-pure: import com.diegonmarcos."
mutate "superapp.perms.* in the app's commonMain stays forbidden" "$AKT" "s=re.sub(r'(?m)^import .*$', 'import com.diegonmarcos.superapp.perms.PermsPlan', s, count=1)" "is not wasm-pure: import com.diegonmarcos."
stage; rm -rf "$T/$APP/app/src/commonMain"
out="$(python3 "$GUARD" "$T")"; rc=$?
if [ "$rc" -eq 1 ] && grep -qF "W2 ac_cloud-c3: 0 app commonMain lines" <<<"$out"; then ok "the app's commonMain gone goes red (W2)"
else fail "a deleted app commonMain stayed green (rc=$rc)"; printf '%s\n' "$out" | tail -4; fi

# #2361 the package an app may import is its OWN namespace; #2463 an app with no web root declared is clean
FIX=ac_cloud-fix2
FKT=$FIX/app/src/commonMain/kotlin/Fix.kt
stage_fix() {
    stage
    mkdir -p "$T/$FIX/app/src/commonMain/kotlin"
    printf "android {\n    namespace 'com.diegonmarcos.fixtwo'\n    sourceSets.main.kotlin.srcDirs += 'src/commonMain/kotlin'\n}\n" > "$T/$FIX/app/build.gradle"
    printf '{"web": {"kind": "none", "reason": "x"}}\n' > "$T/$FIX/build.json"
    printf 'package com.diegonmarcos.fixtwo\nimport com.diegonmarcos.fixtwo.ui.Page\nimport com.diegonmarcos.fleet.platform.FleetDate\nfun root() {}\n' > "$T/$FKT"
    python3 - "$T/$DATA" <<'PY'
import json, sys
p = sys.argv[1]; d = json.load(open(p)); d["baseline"]["apps"]["ac_cloud-fix2"] = 4
json.dump(d, open(p, "w"), indent=2)
PY
}
# mutfix <label> <file> <python-edit-of-s> <expected-substring>
mutfix() {
    local out rc before
    stage_fix; before="$(cat "$T/$2")"
    python3 -c "import sys; p=sys.argv[1]; s=open(p).read(); $3; open(p,'w').write(s)" "$T/$2"
    [ "$before" != "$(cat "$T/$2")" ] || { fail "$1: the mutation did not land"; return; }
    out="$(python3 "$GUARD" "$T")"; rc=$?
    if [ "$rc" -eq 1 ] && grep -qF -- "$4" <<<"$out"; then ok "$1 goes red ($4)"
    else fail "$1 stayed green or named the wrong thing (rc=$rc)"; printf '%s\n' "$out" | tail -4; fi
}
stage_fix
out="$(python3 "$GUARD" "$T")"; rc=$?
if [ "$rc" -eq 0 ]; then ok "an app importing its own package and libs:platform, with no web root declared, passes"
else fail "an app with no web root is red (rc=$rc)"; printf '%s\n' "$out" | grep FAIL; fi
# #2490 libs:ai has commonMain and wasmJs sources: an app's commonMain may name it (as libs:chat's json and libs:news.core); an Android-only lib stays refused
stage_fix; python3 -c "import sys; p=sys.argv[1]; s=open(p).read().replace('fixtwo.ui.Page','superapp.ai.AiChatState'); open(p,'w').write(s)" "$T/$FKT"
out="$(python3 "$GUARD" "$T")"; rc=$?
if [ "$rc" -eq 0 ] && grep -qF 'superapp.ai.AiChatState' "$T/$FKT"; then ok "an app importing the multiplatform libs:ai passes"
else fail "libs:ai in an app's commonMain is red (rc=$rc)"; printf '%s\n' "$out" | grep FAIL; fi
stage_fix; python3 -c "import sys; p=sys.argv[1]; s=open(p).read().replace('fixtwo.ui.Page','superapp.notificationcenter.AiUsageModel'); open(p,'w').write(s)" "$T/$FKT"
out="$(python3 "$GUARD" "$T")"; rc=$?
if [ "$rc" -eq 0 ] && grep -qF 'superapp.notificationcenter.AiUsageModel' "$T/$FKT"; then ok "an app importing libs:ai-usage's shared model passes"
else fail "libs:ai-usage's AiUsageModel in an app's commonMain is red (rc=$rc)"; printf '%s\n' "$out" | grep FAIL; fi
mutfix "the Android half of libs:ai-usage (AiUsageClient)" "$FKT" "s=s.replace('fixtwo.ui.Page','superapp.notificationcenter.AiUsageClient')" "is not wasm-pure: import com.diegonmarcos."
mutfix "a lib package that only starts like libs:ai (libs:ai-engine)" "$FKT" "s=s.replace('fixtwo.ui.Page','superapp.aiengine.AiEngine')" "is not wasm-pure: import com.diegonmarcos."
mutfix "another app's package in this app's commonMain" "$FKT" "s=s.replace('fixtwo.ui.Page','cloudc3.Declarations')" "is not wasm-pure: import com.diegonmarcos."
mutfix "a package that only starts like the app's own" "$FKT" "s=s.replace('fixtwo.ui.Page','fixtwomore.Page')" "is not wasm-pure: import com.diegonmarcos."
mutfix "the app's own R imported into commonMain" "$FKT" "s=s.replace('fixtwo.ui.Page','fixtwo.R')" "is not wasm-pure: import com.diegonmarcos.fixtwo.R"
mutfix "no namespace: the app has no package of its own" "$FIX/app/build.gradle" "s=s.replace('namespace','other')" "is not wasm-pure: import com.diegonmarcos."

[ "$FAILURES" -eq 0 ] && { echo "wasm purity guard test: all rules proven"; exit 0; }
echo "wasm purity guard test: $FAILURES failure(s)"; exit 1
