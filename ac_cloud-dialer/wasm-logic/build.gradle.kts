import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// #2354 the app's src/commonMain (the very files the APK compiles) as one wasm compilation, until the app is a shared wasm app (the
// generated web root then compiles it).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { browser() }

    sourceSets {
        wasmJsMain {
            kotlin.srcDir("../app/src/commonMain/kotlin")
            // the APK's app/build.gradle.kts declares the same library for these files
            dependencies { implementation(libs.kotlinx.serialization.json) }
        }
    }
}
