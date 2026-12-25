import groovy.json.JsonSlurper
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// fleet-ui: the wasm compile of every shared lib's pure-Compose sources. The lib list is data:
// ab_cloud-libs-shared/web/web.json::libs. Each entry <lib> contributes
// ../libs/<lib>/src/commonMain/kotlin to wasmJsMain, the same directory the Android lib
// build adds with `android.sourceSets.main.kotlin.srcDirs += 'src/commonMain/kotlin'`, and its
// src/wasmJsMain/kotlin (#2216: the browser twins of the lib's platform*() seams sit next to the lib).
// #2216 a lib's commonMain may name what the generated web root provides (the android-shim's names, the lib's own R and BuildConfig): this
// build compiles the same android-shim and libs:platform, and generates R / BuildConfig for its libs with the generator the app roots use
// (1_cicd/src/scripts/cloud-android-web-root.py libgen), so a lib reads the same on every wasm root.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

group = "com.diegonmarcos.fleet"

@Suppress("UNCHECKED_CAST")
val webLibs: List<String> = (JsonSlurper().parse(file("../web.json")) as Map<String, Any?>)["libs"] as List<String>

// R, the resource table and each lib's BuildConfig of the web.json libs, generated (never committed) before the compile.
val libGenDir = layout.buildDirectory.dir("generated/libgen/kotlin")
val repoRoot = rootDir.resolve("../..").canonicalFile
val libGen = tasks.register<Exec>("fleetLibGen") {
    val libDirs = webLibs.map { "ab_cloud-libs-shared/libs/$it" }
    inputs.files(webLibs.map { fileTree("../../libs/$it") { include("build.gradle", "src/main/res/**", "src/commonMain/**", "src/wasmJsMain/**") } })
    inputs.file("../../../1_cicd/src/scripts/cloud-android-web-root.py")
    inputs.file("../../../1_cicd/src/scripts/cloud_android_fleet_configs.py")
    inputs.file("../web-root/buildconfig.json")
    outputs.dir(libGenDir)
    workingDir = repoRoot
    commandLine(listOf("python3", "1_cicd/src/scripts/cloud-android-web-root.py", "libgen", libGenDir.get().asFile.absolutePath) + libDirs)
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
    }

    sourceSets {
        // The libs' commonMain is compiled as part of wasmJsMain, not commonMain: the libs are Android
        // libraries, not multiplatform ones, so their drawing code reaches the platform through
        // functions the platform defines (libs/<lib>/src/commonMain/.../NavPlatform.kt names them,
        // src/wasmJsMain/ here defines them), and common code may not see a platform declaration.
        wasmJsMain {
            webLibs.forEach { lib ->
                kotlin.srcDir("../../libs/$lib/src/commonMain/kotlin")
                if (file("../../libs/$lib/src/wasmJsMain/kotlin").isDirectory) kotlin.srcDir("../../libs/$lib/src/wasmJsMain/kotlin")
            }
            if ("platform" !in webLibs) {
                kotlin.srcDir("../../libs/platform/src/commonMain/kotlin")
                kotlin.srcDir("../../libs/platform/src/wasmJsMain/kotlin")
            }
            kotlin.srcDir("../android-shim/src/wasmJsMain/kotlin")
            kotlin.srcDir(libGen)
        }
        commonMain {
            dependencies {
                api(libs.compose.runtime)
                api(libs.compose.foundation)
                api(compose.material3)
                api(libs.compose.ui)
                api(libs.compose.resources)
                api(libs.kotlinx.serialization.json)   // #2207 the updater report model (PhoneStoreReport) reads JSON
                // #2361 libs:platform: FleetCalendar (+ the browser zone database) and FleetBig
                api(libs.kotlinx.datetime)
                api(libs.bignum)
                implementation(npm("@js-joda/timezone", "2.22.0"))
            }
        }
    }
}
