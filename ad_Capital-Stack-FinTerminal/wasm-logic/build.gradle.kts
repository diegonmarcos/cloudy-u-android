import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// #2354 the app's src/commonMain (the very files the APK compiles) over libs:platform and libs:ui-kit, compiled for wasm with the app's
// and the platform's browser twins (#2463: no android-shim). The browser tests run in headless Chrome.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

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
        // #2463 libs:platform has expect declarations: its commonMain sits in commonMain, apart from the actuals. Sources, not a project
        // dependency: this root holds no Android module.
        commonMain {
            kotlin.srcDir("../../ab_cloud-libs-shared/libs/platform/src/commonMain/kotlin")
            kotlin.srcDir("../../ab_cloud-libs-shared/libs/ui-kit/src/commonMain/kotlin")
        }
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.kotlinx.serialization.json)
            // #2361 libs:platform: FleetCalendar (+ the browser zone database) and FleetBig
            implementation(libs.kotlinx.datetime)
            implementation(libs.bignum)
        }
        // The app's commonMain calls its twins by name (platformAssetText, ...), not through expect/actual: the APK compiles the two as
        // plain Kotlin until the app is a multiplatform module, so here they are one source set too.
        wasmJsMain {
            kotlin.srcDir("../app/src/commonMain/kotlin")
            kotlin.srcDir("../app/src/wasmJsMain/kotlin")
            kotlin.srcDir("../../ab_cloud-libs-shared/libs/platform/src/wasmJsMain/kotlin")
            dependencies { implementation(npm("@js-joda/timezone", "2.22.0")) }
        }
        wasmJsTest.dependencies { implementation(kotlin("test")) }
    }
}
