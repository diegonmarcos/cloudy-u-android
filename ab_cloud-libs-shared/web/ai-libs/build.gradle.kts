import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// #2367 the shared AI libs on wasm (libs:ai, model-catalogue, text-tools, decisions): each lib's src/commonMain (the very files its Android
// build compiles) with its browser twins (src/wasmJsMain), over libs:platform
// (no android-shim: nothing of android.*, java.* or org.json). `wasmJsBrowserTest` (foundation root, run by wasm-platform-compile.yml) runs their tests in headless Chrome.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

group = "com.diegonmarcos.fleet"

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser {
            testTask {
                useKarma { useChromeHeadless() }
            }
        }
    }

    sourceSets {
        wasmJsMain {
            listOf("decisions", "text-tools", "terminal-core").forEach { lib ->
                kotlin.srcDir("../../libs/$lib/src/commonMain/kotlin")
                if (file("../../libs/$lib/src/wasmJsMain/kotlin").isDirectory) kotlin.srcDir("../../libs/$lib/src/wasmJsMain/kotlin")
            }
        }
        // #2463 libs:platform has expect declarations: its commonMain must sit in commonMain, apart from the actuals. Sources, not a project
        // dependency: the logic-wasm roots that include this project hold no Android module.
        commonMain {
            kotlin.srcDir("../../libs/platform/src/commonMain/kotlin")
            kotlin.srcDir("../../libs/ui-kit/src/commonMain/kotlin")
            // #2490 libs:model-catalogue and libs:ai declare expects too
            kotlin.srcDir("../../libs/ai/src/commonMain/kotlin")
            kotlin.srcDir("../../libs/model-catalogue/src/commonMain/kotlin")
        }
        wasmJsMain {
            kotlin.srcDir("../../libs/platform/src/wasmJsMain/kotlin")
            kotlin.srcDir("../../libs/model-catalogue/src/wasmJsMain/kotlin")
            kotlin.srcDir("../../libs/ai/src/wasmJsMain/kotlin")
        }
        commonMain.dependencies {
            api(libs.compose.runtime)
            api(libs.compose.foundation)
            api(compose.material3)
            api(libs.compose.ui)
            api(libs.kotlinx.serialization.json)
            // #2361 libs:platform: FleetCalendar (+ the browser zone database) and FleetBig
            api(libs.kotlinx.datetime)
            api(libs.bignum)
            implementation(npm("@js-joda/timezone", "2.22.0"))
        }
        // the tests sit with the lib (the purity guard reads every file of a web root)
        wasmJsTest { kotlin.srcDir("../../libs/ai/src/wasmJsTest/kotlin") }
        // #2357 the terminal emulator core's one test set
        wasmJsTest { kotlin.srcDir("../../libs/terminal-core/src/commonTest/kotlin") }
        wasmJsTest.dependencies { implementation(kotlin("test")); implementation(libs.kotlinx.coroutines.test) }
    }
}
