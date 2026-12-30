import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// #2354 the app's src/commonMain (the very files the APK compiles) as one wasm compilation, until the app is a shared wasm app (the
// generated web root then compiles it).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs { browser() }

    // #2490 the app's shared files plus the timeline rules of libs:maps they read, and the shared tests (compiled, run by the APK's job)
    sourceSets {
        wasmJsMain {
            kotlin.srcDir("../app/src/commonMain/kotlin")
            kotlin.srcDir("../app/src/wasmJsMain/kotlin")   // the browser's requests and stores
            kotlin.srcDir("../../ab_cloud-libs-shared/libs/maps/src/commonMain/kotlin")
            dependencies {
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.10.0")
                implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.7.1")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
            }
        }
        wasmJsTest {
            kotlin.srcDir("../app/src/commonTest/kotlin")
            dependencies { implementation(kotlin("test")) }
        }
    }
}
