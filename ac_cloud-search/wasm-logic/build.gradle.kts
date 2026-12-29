import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// #2353 the same sources the APK's :search-core compiles (src/commonMain, plus the browser halves in src/wasmJsMain), as one wasm compilation,
// the way the generated web root compiles them.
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
            dependencies { implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3") }
        }
        wasmJsTest.dependencies { implementation(kotlin("test")) }
    }
}
