#!/usr/bin/env bash
# maven-mirror-guard.test -- prove cloud-android-maven-mirror-guard.py goes RED on every way a
# Gradle repositories block can reach Maven Central without the mirror first, stays GREEN on the
# shapes the fleet really uses, and that its `fix` mode turns every red fixture green. A guard only
# ever watched passing proves nothing (#2050 fan-out reds: Maven Central 429s, the guard's WHY).
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
GUARD="$ROOT/1_cicd/src/scripts/cloud-android-maven-mirror-guard.py"
M="https://maven-central.storage-download.googleapis.com/maven2/"
FAILURES=0
ok()   { printf 'ok     %s\n' "$1"; }
fail() { printf 'FAIL   %s\n' "$1"; FAILURES=$((FAILURES + 1)); }
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

# case <label> <expect green|red> <file name> <content>
case_() {
    local label="$1" want="$2" name="$3" body="$4" d
    d="$WORK/$(printf '%s' "$label" | tr -c 'a-zA-Z0-9' _)"
    mkdir -p "$d/app"
    printf '%s\n' "$body" > "$d/app/$name"
    if python3 -I "$GUARD" check "$d" >"$d/out" 2>&1; then got=green; else got=red; fi
    if [ "$got" = "$want" ]; then ok "$label -> $want"; else fail "$label: expected $want, got $got ($(tail -1 "$d/out"))"; fi
    if [ "$want" = red ]; then
        python3 -I "$GUARD" fix "$d" >/dev/null 2>&1
        if python3 -I "$GUARD" check "$d" >/dev/null 2>&1; then ok "  fix turns it green"
        else fail "  fix left it red: $(cat "$d/app/$name")"; fi
        python3 -I "$GUARD" fix "$d" >/dev/null 2>&1
        cp "$d/app/$name" "$d/once"
        python3 -I "$GUARD" fix "$d" >/dev/null 2>&1
        cmp -s "$d/once" "$d/app/$name" && ok "  fix is idempotent" || fail "  a second fix changed the file again"
    fi
}

# ── green: the shapes the fleet uses once fixed, and what is not a finding ──
case_ "kts, mirror before mavenCentral (multi-line, as Cloud Vault)" green settings.gradle.kts \
"pluginManagement {
    repositories {
        google()
        maven {
            name = \"MavenCentralGoogleMirror\"
            url = uri(\"$M\")
        }
        mavenCentral()
    }
}"
case_ "groovy, one-line mirror before mavenCentral" green build.gradle \
"buildscript {
    repositories {
        google()
        maven { name = \"MavenCentralGoogleMirror\"; url = \"$M\" }
        mavenCentral()
    }
}"
case_ "one-line block, mirror first" green build.gradle \
"allprojects { repositories { maven { url = \"$M\" }; mavenCentral(); google() } }"
case_ "a block without mavenCentral is not a finding" green settings.gradle.kts \
"dependencyResolutionManagement { repositories { google() } }"
case_ "mavenCentral() named only in a comment is not a finding" green build.gradle.kts \
"repositories {
    google() // was: mavenCentral()
    /* mavenCentral() */
}"

# ── red: every way to reach Central without the mirror first ──
case_ "mavenCentral without the mirror" red settings.gradle.kts \
"pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}"
case_ "mirror AFTER mavenCentral" red settings.gradle \
"pluginManagement {
    repositories {
        mavenCentral()
        maven { url = \"$M\" }
    }
}"
case_ "mirror in pluginManagement only, not in dependencyResolutionManagement" red settings.gradle.kts \
"pluginManagement { repositories { maven { url = uri(\"$M\") }; mavenCentral() } }
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}"
case_ "one-line groovy block without the mirror" red build.gradle \
"allprojects { repositories { mavenCentral(); google() } }"
case_ "mirror named only in a comment" red build.gradle.kts \
"repositories {
    // $M
    mavenCentral()
}"
case_ "nested buildscript block without the mirror" red build.gradle \
"buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies { classpath 'com.android.tools.build:gradle:8.0.0' }
}"

# ── JitPack behind Central (a com.github.<user> artifact reaches repo.maven.apache.org first) ──
case_ "JitPack ahead of mavenCentral is green" green settings.gradle \
"dependencyResolutionManagement {
    repositories {
        google()
        maven { url = \"$M\" }
        maven { url 'https://jitpack.io' }
        mavenCentral()
    }
}"
case_ "JitPack after mavenCentral" red settings.gradle \
"dependencyResolutionManagement {
    repositories {
        google()
        maven { url = \"$M\" }
        mavenCentral()
        // JitPack for com.github artifacts
        maven { url 'https://jitpack.io' }
    }
}"
case_ "kts JitPack after mavenCentral, mirror missing too" red settings.gradle.kts \
"dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven(\"https://jitpack.io\")
        mavenLocal()
    }
}"
# A JitPack inside an `if`: moving Central next to it would make Central conditional. The fix must
# refuse (stay red, leave Central unconditional) and name the file for a hand edit.
d="$WORK/jitpack-in-if"; mkdir -p "$d"
printf 'allprojects {\n    repositories {\n        maven { url = uri("%s") }\n        mavenCentral()\n        if (owner) {\n            maven { url = uri("https://jitpack.io") }\n        }\n    }\n}\n' "$M" > "$d/build.gradle.kts"
python3 -I "$GUARD" check "$d" >/dev/null 2>&1 && fail "JitPack inside an if after Central: expected red" || ok "JitPack inside an if after Central -> red"
python3 -I "$GUARD" fix "$d" >"$d/out" 2>&1
if grep -q "edit it by hand" "$d/out" && awk '/if \(owner\)/{f=1} f&&/mavenCentral/{bad=1} /^        }/{f=0} END{exit bad}' "$d/build.gradle.kts"; then
    ok "  fix refuses to move Central into the if and asks for a hand edit"
else
    fail "  fix moved Central into the conditional or did not report: $(cat "$d/build.gradle.kts")"
fi

# ── the Gradle Plugin Portal redirects Central-hosted artifacts to repo.maven.apache.org, and serves
#    plugin markers the mirror does not have: after the mirror, before mavenCentral() ──
case_ "mirror, portal, then Central is green" green settings.gradle \
"pluginManagement {
    repositories {
        google()
        maven { url = \"$M\" }
        gradlePluginPortal()
        mavenCentral()
    }
}"
case_ "portal behind mavenCentral" red settings.gradle \
"pluginManagement {
    repositories {
        google()
        maven { url = \"$M\" }
        mavenCentral()
        gradlePluginPortal()
    }
}"
case_ "portal before the mirror (mirror declared later in the block)" red settings.gradle.kts \
"pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        maven { name = \"MavenCentralGoogleMirror\"; url = uri(\"$M\") }
        mavenCentral()
    }
}"
case_ "portal-only block with no mirror" red build.gradle \
"buildscript {
    repositories {
        google()
        gradlePluginPortal()
    }
}"
# the moved mirror is not duplicated (a second repository of the same name is a Gradle error)
d="$WORK/portal-dup"; mkdir -p "$d"
printf 'pluginManagement {\n    repositories {\n        gradlePluginPortal()\n        maven { name = "MavenCentralGoogleMirror"; url = uri("%s") }\n        mavenCentral()\n    }\n}\n' "$M" > "$d/settings.gradle.kts"
python3 -I "$GUARD" fix "$d" >/dev/null 2>&1
[ "$(grep -c MavenCentralGoogleMirror "$d/settings.gradle.kts")" = 1 ] && python3 -I "$GUARD" check "$d" >/dev/null 2>&1 \
    && ok "  fix moves the declared mirror ahead of the portal without duplicating it" \
    || fail "  the mirror was duplicated or the block stayed red: $(cat "$d/settings.gradle.kts")"

# ── buildSrc with no settings file resolves its plugins (kotlin-dsl) through the Plugin Portal alone ──
d="$WORK/buildsrc"; mkdir -p "$d/android/buildSrc"
printf 'plugins {\n    `kotlin-dsl`\n}\nrepositories {\n    google()\n    maven { url = uri("%s") }\n    mavenCentral()\n}\n' "$M" > "$d/android/buildSrc/build.gradle.kts"
python3 -I "$GUARD" check "$d" >"$d/out" 2>&1 && fail "buildSrc without settings: expected red" \
    || { grep -q "buildSrc applies plugins" "$d/out" && ok "buildSrc without a settings file -> red" || fail "buildSrc: wrong finding: $(cat "$d/out")"; }
python3 -I "$GUARD" fix "$d" >/dev/null 2>&1
[ -f "$d/android/buildSrc/settings.gradle.kts" ] && python3 -I "$GUARD" check "$d" >/dev/null 2>&1 \
    && ok "  fix writes buildSrc/settings.gradle.kts with pluginManagement on the mirror -> green" \
    || fail "  fix did not give buildSrc a mirror pluginManagement"
printf 'rootProject.name = "buildSrc"\n' > "$d/android/buildSrc/settings.gradle.kts"
python3 -I "$GUARD" fix "$d" >/dev/null 2>&1
grep -q '^rootProject.name = "buildSrc"$' "$d/android/buildSrc/settings.gradle.kts" && ! grep -q pluginManagement "$d/android/buildSrc/settings.gradle.kts" \
    && ! python3 -I "$GUARD" check "$d" >/dev/null 2>&1 \
    && ok "  an existing buildSrc settings file without the mirror stays red and is never overwritten" \
    || fail "  fix overwrote or accepted an existing buildSrc settings file: $(cat "$d/android/buildSrc/settings.gradle.kts")"

# ── Robolectric's own android-all fetch (MavenArtifactFetcher) goes to the mirror too ──
case_ "Robolectric module pointing Robolectric at the mirror is green" green build.gradle \
"dependencies { testImplementation 'org.robolectric:robolectric:4.14.1' }
tasks.withType(Test).configureEach {
    systemProperty 'robolectric.dependency.repo.url', '$M'
}"
case_ "Robolectric named only in a comment is not a finding" green build.gradle \
"dependencies {
    // pure JVM tests, no Robolectric (org.robolectric:robolectric is not needed)
    testImplementation 'junit:junit:4.13.2'
}"
case_ "groovy Robolectric dependency without the mirror setting" red build.gradle \
"dependencies { testImplementation 'org.robolectric:robolectric:4.14.1' }"
case_ "kts catalog Robolectric dependency without the mirror setting" red build.gradle.kts \
"dependencies { testImplementation(libs.test.robolectric) }"
case_ "Robolectric setting names Central, not the mirror" red build.gradle \
"dependencies { testImplementation libs.robolectric }
tasks.withType(Test).configureEach { systemProperty 'robolectric.dependency.repo.url', 'https://repo1.maven.org/maven2/' }"
# Build logic (a convention plugin adds Robolectric to every module): one source of the tree must set it.
d="$WORK/build-logic"; mkdir -p "$d/app/plugins/src/main/kotlin/extension"
printf 'fun DependencyHandlerScope.testCommonDependencies(libs: LibrariesForLibs) {\n    testImplementation(libs.test.robolectric)\n}\n' \
    > "$d/app/plugins/src/main/kotlin/extension/DependencyHandleScope.kt"
printf 'fun CommonExtension.androidConfig() {\n    testOptions {\n        unitTests.isReturnDefaultValues = true\n    }\n}\n' \
    > "$d/app/plugins/src/main/kotlin/extension/CommonExtension.kt"
python3 -I "$GUARD" check "$d" >"$d/out" 2>&1 && fail "build logic adding Robolectric with no mirror setting: expected red" \
    || { grep -q "build logic adds Robolectric" "$d/out" && ok "build logic adding Robolectric with no mirror setting -> red" || fail "build logic: wrong finding: $(cat "$d/out")"; }
printf 'fun CommonExtension.androidConfig() {\n    testOptions {\n        unitTests.all {\n            it.systemProperty("robolectric.dependency.repo.url", "%s")\n        }\n    }\n}\n' "$M" \
    > "$d/app/plugins/src/main/kotlin/extension/CommonExtension.kt"
python3 -I "$GUARD" check "$d" >/dev/null 2>&1 && ok "  the same tree with unitTests.all setting the mirror in another source -> green" \
    || fail "  build logic still red once another source of the tree sets the mirror"

# ── the fixed declaration resolves the way each DSL expects ──
d="$WORK/dsl"; mkdir -p "$d"
printf 'repositories {\n    mavenCentral()\n}\n' > "$d/a.gradle.kts"
printf 'repositories {\n    mavenCentral()\n}\n' > "$d/b.gradle"
python3 -I "$GUARD" fix "$d" >/dev/null 2>&1
grep -q "url = uri(\"$M\")" "$d/a.gradle.kts" && ok "kts gets url = uri(...)" || fail "kts fix: $(cat "$d/a.gradle.kts")"
grep -q "url = \"$M\"" "$d/b.gradle" && ! grep -q 'uri(' "$d/b.gradle" && ok "groovy gets url = \"...\"" || fail "groovy fix: $(cat "$d/b.gradle")"

# ── the real tree is green ──
if python3 -I "$GUARD" check "$ROOT" >"$WORK/real" 2>&1; then ok "the repository itself: $(tail -1 "$WORK/real")"
else fail "the repository itself is red: $(grep -c FAIL "$WORK/real") finding(s), first: $(grep -m1 FAIL "$WORK/real")"; fi

[ "$FAILURES" -eq 0 ] && { echo "PASS maven-mirror-guard.test"; exit 0; }
echo "FAIL maven-mirror-guard.test: $FAILURES"; exit 1
