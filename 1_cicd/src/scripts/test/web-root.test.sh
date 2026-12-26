#!/usr/bin/env bash
# #2216 mutation test of 1_cicd/src/scripts/cloud-android-web-root.py: the generated web root renders the fixture app, and it REFUSES each input a
# public wasm may not carry or cannot derive. Each case stages the fixture in a throwaway tree, breaks one thing, and needs the generator to say no.
set -u
ROOT="$(cd "$(dirname "$0")/../../../.." && pwd)"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
pass=0; fail=0
ok() { pass=$((pass + 1)); echo "ok   $1"; }
no() { fail=$((fail + 1)); echo "FAIL $1"; }
FIX=ab_cloud-libs-shared/web/web-root/fixture

stage() {
    rm -rf "$T/t"; mkdir -p "$T/t/.git" "$T/t/1_cicd/src/scripts" "$T/t/1_cicd/src/data" "$T/t/ab_cloud-libs-shared/web" "$T/t/ab_cloud-libs-shared/libs" "$T/t/fleet-private-data"
    cp "$ROOT/1_cicd/src/scripts/cloud-android-web-root.py" "$ROOT/1_cicd/src/scripts/cloud_android_fleet_configs.py" "$T/t/1_cicd/src/scripts/"
    cp "$ROOT/1_cicd/src/data/version-floor.json" "$ROOT/1_cicd/src/data/fleet-private-paths.json" "$T/t/1_cicd/src/data/"
    cp -r "$ROOT/ab_cloud-libs-shared/web/web-root" "$ROOT/ab_cloud-libs-shared/web/android-shim" "$ROOT/ab_cloud-libs-shared/web/gradle" "$T/t/ab_cloud-libs-shared/web/"
    cp "$ROOT/ab_cloud-libs-shared/web/gradlew" "$ROOT/ab_cloud-libs-shared/web/gradlew.bat" "$T/t/ab_cloud-libs-shared/web/"
    cp -r "$ROOT/ab_cloud-libs-shared/libs/platform" "$ROOT/ab_cloud-libs-shared/libs/ui-kit" "$T/t/ab_cloud-libs-shared/libs/"
    mkdir -p "$T/t/aa_cloud-superapp/data"; cp "$ROOT/aa_cloud-superapp/data/fleet-endpoints.json" "$T/t/aa_cloud-superapp/data/"
    echo '{"secret": "x"}' > "$T/t/fleet-private-data/ai.json"
    # the base-64 document field the fleet's apps declare (the fixture itself carries none: the runtime-data guard counts such sites per tree)
    sed -i 's|buildConfigField "String", "UI_BOTTOM_NAV"|buildConfigField "String", "UI_SECTIONS_B64",    "x"\n        &|' "$T/t/$FIX/app/build.gradle"
}
render() { (cd "$T/t" && python3 -I 1_cicd/src/scripts/cloud-android-web-root.py render "$FIX" "$T/out" >"$T/log" 2>&1); }
refused() {  # $1 case name, $2 text the refusal must name
    if render; then no "$1: rendered (must be refused)"; elif grep -q "$2" "$T/log"; then ok "$1"; else no "$1: refused without naming '$2'"; cat "$T/log"; fi
}
edit_json() { python3 - "$T/t/$FIX/build.json" "$1" <<'PY'
import json, sys
p, code = sys.argv[1], sys.argv[2]; d = json.load(open(p)); exec(code); json.dump(d, open(p, "w"), indent=1)
PY
}

stage
if render; then ok "the fixture renders"; else no "the fixture does not render"; cat "$T/log"; fi
for f in settings.gradle.kts build.gradle.kts gradlew src/wasmJsMain/resources/index.html src/generated/kotlin/Main.kt src/generated/kotlin/BuildConfig.kt \
         src/generated/kotlin/GeneratedResources.kt src/generated/kotlin/R_com_diegonmarcos_webrootfixture.kt src/generated/composeResources/files/app-bundle.json; do
    [ -f "$T/out/$f" ] && ok "renders $f" || no "no $f"
done
grep -q '"  kept spaces  "' "$T/out/src/generated/kotlin/GeneratedResources.kt" && ok "a quoted string keeps its spaces (aapt2)" || no "quoted string"
grep -q "It's a" "$T/out/src/generated/kotlin/GeneratedResources.kt" && ok "escapes resolved (aapt2)" || no "escapes"
grep -q 'Brush.linearGradient' "$T/out/src/generated/kotlin/GeneratedResources.kt" && ok "gradient fill converted" || no "gradient"
grep -q 'clipPathData' "$T/out/src/generated/kotlin/GeneratedResources.kt" && ok "clip-path converted" || no "clip-path"
grep -q 'com.diegonmarcos.webrootfixture.AppRoot(platform, startRoute())' "$T/out/src/generated/kotlin/Main.kt" && ok "the host calls web.entry" || no "entry call"
python3 - "$T/t/aa_cloud-superapp/data/fleet-endpoints.json" "$T/out/src/generated/kotlin/Main.kt" <<'PY' && ok "the host passes the declared secret origins (#2387)" || no "secret origins"
import json, sys
o = json.load(open(sys.argv[1]))["fleet_endpoints"]["web_secret_origins"]["origins"]
assert o and "WebSecrets.load(declared = setOf(%s))" % ", ".join('"%s"' % x for x in o) in open(sys.argv[2]).read()
PY
grep -q 'const val UI_BOTTOM_NAV: String = "main"' "$T/out/src/generated/kotlin/BuildConfig.kt" && ok "BuildConfig derived from build.json" || no "BuildConfig"
python3 -c "import json,sys; b=json.load(open(sys.argv[1])); assert 'data/rows.csv' in b['assets'] and 'ui' in b['docs']" "$T/out/src/generated/composeResources/files/app-bundle.json" \
    && ok "assets and docs bundled" || no "bundle"
b64="$(sed -n 's/.*UI_SECTIONS_B64: String = "\(.*\)"/\1/p' "$T/out/src/generated/kotlin/BuildConfig.kt")"
[ "$(printf '%s' "$b64" | base64 -d 2>/dev/null | python3 -c 'import json,sys; print(json.load(sys.stdin)[0]["id"])')" = main ] && ok "UI_SECTIONS_B64 is the base-64 of build.json::ui.sections" || no "json_b64 encoding"
(cd "$T/t" && python3 -I 1_cicd/src/scripts/cloud-android-web-root.py inputs "$FIX" | grep -qx "$FIX/app/src/commonMain") && ok "inputs name the app's commonMain" || no "inputs"

stage; sed -i 's|"web_secret_origins"|"web_secret_origins_gone"|' "$T/t/aa_cloud-superapp/data/fleet-endpoints.json"
refused "a fleet declaration with no secret origins (#2387)" "web_secret_origins"
stage; ln -s "$T/t/fleet-private-data/ai.json" "$T/t/$FIX/app/src/main/assets/data/leak.json"
refused "G6 an asset that is a symlink into fleet-private-data" "G6 asset"
(cd "$T/t" && python3 -I 1_cicd/src/scripts/cloud-android-web-root.py audit "$FIX" >/dev/null 2>&1) && no "G6 audit passed a private asset" || ok "G6 audit fails on it"

stage; mkdir -p "$T/t/$FIX/conf"; ln -s "$T/t/fleet-private-data/ai.json" "$T/t/$FIX/conf/ai.json"; edit_json 'd["web"]["docs"]["ai"] = "conf/ai.json"'
refused "G6 a document read from a fleet-private dataset" "G6 document"

stage; sed -i 's|buildConfigField "String", "GIT_SHORT_SHA"|buildConfigField "String", "SIGNING_KEY", "x"\n        &|' "$T/t/$FIX/app/build.gradle"
refused "a BuildConfig field the catalogue does not derive" "BuildConfig.SIGNING_KEY is not derived"

stage; printf '\x89PNG' > "$T/t/$FIX/app/src/main/res/drawable/photo.png"; sed -i 's|R.drawable.ic_fixture|R.drawable.photo|' "$T/t/$FIX/app/src/commonMain/kotlin/com/diegonmarcos/webrootfixture/AppRoot.kt"
refused "a used drawable that is not a vector" "R.drawable.photo"

stage; edit_json 'd["web"]["entry"] = "AppRoot"'
refused "an entry that is not a fully qualified root composable" "web.entry must be"

stage; edit_json 'd["web"]["shared"] = False'
refused "an app whose wasm is not shared source" "web.shared true"

stage; printf '<resources><color name="x">@color/missing</color></resources>\n' > "$T/t/$FIX/app/src/main/res/values/bad.xml"
refused "an @color reference to nothing" "@color/missing"

stage; sed -i 's|resValue "string", "fixture_literal", "From gradle"|resValue "string", "fixture_literal", someGroovy()|' "$T/t/$FIX/app/build.gradle"
refused "a resValue the generator cannot evaluate" "resValue fixture_literal"

# #2216 the title names the app as the phone does: the manifest's application label, resolved from the app's res/
MF="$FIX/app/src/main/AndroidManifest.xml"
stage; printf '<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application android:label="Fixture App"/></manifest>\n' > "$T/t/$MF"
render && grep -q 'ShimHost.appLabel = "Fixture App"' "$T/out/src/generated/kotlin/GeneratedBuildConfig.kt" && ok "the manifest label reaches the page (ShimHost.appLabel)" || { no "manifest label"; cat "$T/log"; }
stage; printf '<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application android:label="@string/no_such_label"/></manifest>\n' > "$T/t/$MF"
refused "a manifest label naming no string" "names no string"
# #2216 the host's fallback font: bundled when the host preloads it, refused when the host preloads one the template lacks
WR=ab_cloud-libs-shared/web/web-root
stage; echo '// FALLBACK_FONT' >> "$T/t/$WR/Main.kt.in"; rm -rf "$T/t/$WR/fonts"
refused "the host preloads a fallback font the template does not carry" "fallback font"
stage; echo '// FALLBACK_FONT' >> "$T/t/$WR/Main.kt.in"; mkdir -p "$T/t/$WR/fonts"; rm -f "$T/t/$WR/fonts/"*.ttf; printf 'ttf' > "$T/t/$WR/fonts/Fallback.ttf"
render && [ -f "$T/out/src/generated/composeResources/files/fleet-fallback-symbols.ttf" ] && ok "the fallback font is bundled into the page's files" || { no "fallback font not bundled"; cat "$T/log"; }

# #2351 partial mode: the generated navigation lists every screen from build.json::ui and draws only the ones in screens_on_web through web.entry
stage; edit_json 'd["web"].update(partial=True, screens_on_web=[]); d["web"].pop("entry")'
render && grep -q 'PartialApp(startRoute()) { }' "$T/out/src/generated/kotlin/Main.kt" && grep -q 'setOf<String>()' "$T/out/src/generated/kotlin/Partial.kt" \
    && grep -q 'on the APK only' "$T/out/src/generated/kotlin/Partial.kt" && ok "partial with no screen on the web: navigation only, no entry call" || { no "partial, empty"; cat "$T/log"; }
stage; edit_json 'd["web"].update(partial=True, screens_on_web=["main"]); d["ui"]["sections"] = [{"id": "main", "label": "Main"}, {"id": "later", "label": "Later"}]'
render && grep -q 'PartialApp(startRoute()) { page -> com.diegonmarcos.webrootfixture.AppRoot(platform, page) }' "$T/out/src/generated/kotlin/Main.kt" \
    && grep -q 'WebSection("later", "Later"' "$T/out/src/generated/kotlin/Partial.kt" && grep -q 'setOf<String>("main")' "$T/out/src/generated/kotlin/Partial.kt" \
    && ok "partial: the migrated screen through web.entry, the other listed from the declaration" || { no "partial, one screen"; cat "$T/log"; }
# web.apk_link: the template is bundled as a document and the "on the APK only" state draws it as a link
linked() { grep -q 'testTag("web_apk_link")' "$T/out/src/generated/kotlin/Partial.kt" && grep -q 'docs.document("apk_link")' "$T/out/src/generated/kotlin/Partial.kt" \
    && python3 -c 'import json,sys; assert json.load(open(sys.argv[1]))["docs"]["apk_link"] == "c3://{section}/{page}"' "$T/out/src/generated/composeResources/files/app-bundle.json" 2>/dev/null; }
partial_link() { edit_json 'd["web"].update(partial=True, screens_on_web=[], apk_link="c3://{section}/{page}"); d["web"]["docs"]["apk_link"]="build.json::web.apk_link"; d["web"].pop("entry")'; }
stage; partial_link; render && linked && ok "web.apk_link is bundled and drawn as a link where a screen is on the APK only" || { no "apk_link"; cat "$T/log"; }
stage; partial_link; sed -i 's|testTag("web_apk_link")|testTag("other")|' "$T/t/ab_cloud-libs-shared/web/web-root/Partial.kt.in"
if render && linked; then no "mutant survived: the link missing from the navigation"; else ok "mutant: the link missing from the navigation is caught"; fi
stage; render && [ ! -f "$T/out/src/generated/kotlin/Partial.kt" ] && ok "a full app gets no partial navigation" || no "Partial.kt in a full app"

echo "web-root generator: $pass passed, $fail failed"
[ "$fail" -eq 0 ]
