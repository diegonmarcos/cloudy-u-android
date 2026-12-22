import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// #2216 S4 libs:platform on wasm: the seam catalogue's commonMain (interfaces + pure code) and its browser implementation (src/wasmJsMain), compiled
// together exactly as the generated app web root compiles them (a lib's commonMain sits in wasmJsMain there, so it sees the platform twins).
// `wasmJsBrowserTest` (in the foundation root ab_cloud-libs-shared/web/foundation) runs the pure-code tests (formatting, dates, codec, the fixture platform) in headless Chrome; the browser-API code is compiled, not run, here.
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
        wasmJsMain {
            kotlin.srcDir("../../libs/platform/src/commonMain/kotlin")
            kotlin.srcDir("../../libs/platform/src/wasmJsMain/kotlin")
            kotlin.srcDir("../../libs/ui-kit/src/commonMain/kotlin")
        }
        commonMain.dependencies {
            api(libs.compose.runtime)
            api(libs.compose.foundation)
            api(compose.material3)
            api(libs.compose.ui)
            api(libs.kotlinx.serialization.json)
        }
        wasmJsTest.dependencies { implementation(kotlin("test")); implementation(libs.kotlinx.coroutines.test) }
    }
}
