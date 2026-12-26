import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// #2353 the same sources the APK's :tools-core compiles (src/commonMain, plus the browser twins in src/wasmJsMain), as one wasm compilation,
// the way the generated web root compiles them: libs:decisions' protocol and the android-shim's org.json with them.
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
            kotlin.srcDir("../tools-core/src/commonMain/kotlin")
            kotlin.srcDir("../tools-core/src/wasmJsMain/kotlin")
            kotlin.srcDir("../../ab_cloud-libs-shared/libs/decisions/src/commonMain/kotlin")
            kotlin.srcDir("../../ab_cloud-libs-shared/web/android-shim/src/wasmJsMain/kotlin/org")
        }
        wasmJsTest.dependencies { implementation(kotlin("test")) }
    }
}
