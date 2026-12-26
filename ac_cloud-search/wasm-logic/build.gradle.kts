import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// #2353 the same sources the APK's :search-core compiles (src/commonMain, plus the browser halves in src/wasmJsMain), as one wasm compilation,
// the way the generated web root compiles them, with the android-shim's org.json.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        nodejs()
    }

    sourceSets {
        wasmJsMain {
            kotlin.srcDir("../core/src/commonMain/kotlin")
            kotlin.srcDir("../core/src/wasmJsMain/kotlin")
            kotlin.srcDir("../../ab_cloud-libs-shared/web/android-shim/src/wasmJsMain/kotlin/org")
        }
        wasmJsTest.dependencies { implementation(kotlin("test")) }
    }
}
