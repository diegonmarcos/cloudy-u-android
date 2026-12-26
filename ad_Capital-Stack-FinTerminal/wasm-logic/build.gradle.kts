import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// #2354 the app's src/commonMain (the very files the APK compiles) as one wasm compilation over the android-shim and libs:platform,
// the way the generated web root compiles it. The browser tests run in headless Chrome.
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
        wasmJsMain {
            kotlin.srcDir("../app/src/commonMain/kotlin")
            kotlin.srcDir("../app/src/wasmJsMain/kotlin")
            dependencies { implementation(project(":android-shim")) }
        }
        wasmJsTest.dependencies { implementation(kotlin("test")) }
    }
}
