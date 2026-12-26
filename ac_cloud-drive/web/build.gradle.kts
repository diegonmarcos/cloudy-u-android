import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// Cloud Drive, web edition: the app's own shell (app/src/commonMain: theme, top row, side menu, island)
// over build.json::ui and the app's res/values, compiled to Kotlin/Wasm.
// `./gradlew wasmJsBrowserDistribution` writes build/dist/wasmJs/productionExecutable (what
// ship-cloud-drive-wasm zips and releases).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

// build.json::ui (bottom_nav, sections, default_section) is what the Android shell bakes into
// BuildConfig; the island and the tab strips here read the same three fields, copied (never forked)
// into the compose resources at build time.
val navResources = layout.buildDirectory.dir("generated/drive-res")
val navJson = layout.buildDirectory.file("generated/drive-nav/drive-nav.json")
val genNav by tasks.registering {
    val source = rootProject.file("../build.json")
    inputs.file(source)
    outputs.file(navJson)
    doLast {
        val ui = (JsonSlurper().parse(source) as Map<*, *>)["ui"] as Map<*, *>
        val out = linkedMapOf(
            "sections" to ui["sections"],
            "bottom_nav" to ui["bottom_nav"],
            "default_section" to ui["default_section"],
            "top_bar" to ui["top_bar"],
            "display_name" to (JsonSlurper().parse(source) as Map<*, *>)["display_name"],
        )
        navJson.get().asFile.apply { parentFile.mkdirs() }.writeText(JsonOutput.toJson(out))
    }
}
val copyNav by tasks.registering(Copy::class) {
    from(genNav)
    // the palette and captions the APK reads from its resources, the same files
    from(rootProject.file("../app/src/main/res/values")) { include("colors.xml", "strings.xml") }
    into(navResources.map { it.dir("files") })
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("cloud-drive")
        browser {
            // No wasm browser tests: the page is asserted by test/test-drive-web.sh against the
            // dist (Karma's npm fork comes from a GitHub tarball a locked-down network refuses).
            testTask { enabled = false }
            commonWebpackConfig {
                outputFileName = "cloud-drive.js"
            }
        }
        binaries.executable()
    }

    sourceSets {
        // #2355 (#2351) the app's own wasm-pure Kotlin, the same files the APK compiles; the purity guard holds the directory.
        // In wasmJsMain because the shared libs it draws with are platform code of fleet-ui (see its build file).
        wasmJsMain { kotlin.srcDir("../app/src/commonMain/kotlin") }
        commonMain.dependencies {
            implementation("com.diegonmarcos.fleet:fleet-ui")
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.compose.resources)
            implementation(libs.kotlinx.serialization.json)
        }
    }
}

compose.resources {
    packageOfResClass = "com.diegonmarcos.clouddrive.web.generated"
    customDirectory(
        sourceSetName = "wasmJsMain",
        directoryProvider = copyNav.map { navResources.get() },
    )
}
