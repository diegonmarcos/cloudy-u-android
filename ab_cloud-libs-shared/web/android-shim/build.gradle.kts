import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// #2216 S3 the fleet's Android compatibility layer for Kotlin/Wasm: the platform names first-party screen files use (android.content.Context,
// SharedPreferences, Intent, Uri, Log, Base64, Toast, Bundle / Handler / Build / SystemClock, the androidx.compose.ui.res resource functions,
// LocalContext / LocalConfiguration, BackHandler, org.json, java.util / java.net / java.io), under their ORIGINAL package names, so a file that names
// only those compiles unchanged for the browser. Capped by data (1_cicd/src/data/wasm-migration.json::shim_allowed): a name outside it is a device API
// (T3) and goes behind a libs:platform seam. The generated web root compiles these sources into the app's own compilation; this project compiles them
// alone and runs their tests in headless Chrome (`wasmJsBrowserTest`, in the foundation root ab_cloud-libs-shared/web/foundation).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

group = "com.diegonmarcos.fleet"

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        // The tests run in headless Chrome (Karma): the shim and the seams sit on Compose UI, whose Skia (skiko.wasm) loads only in a browser,
        // and a browser is the target they are written for.
        browser {
            testTask {
                useKarma { useChromeHeadless() }
            }
        }
    }

    sourceSets {
        wasmJsMain { kotlin.srcDir("../../libs/platform/src/wasmJsMain/kotlin") }
        // #2463 libs:platform has expect declarations: its commonMain must sit in commonMain, apart from the actuals. Sources, not a project
        // dependency: the logic-wasm roots that include this project hold no Android module.
        commonMain {
            kotlin.srcDir("../../libs/platform/src/commonMain/kotlin")
            kotlin.srcDir("../../libs/ui-kit/src/commonMain/kotlin")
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
        wasmJsTest.dependencies { implementation(kotlin("test")); implementation(libs.kotlinx.coroutines.test) }
    }
}
