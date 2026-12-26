import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// #2355 the same sources the APK compiles (the src/commonMain of the app and of its core modules), as one wasm compilation, the way the
// generated web root compiles them.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    id("org.jetbrains.kotlin.plugin.serialization") version "2.3.20"
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        nodejs()
    }

    sourceSets {
        wasmJsMain {
            listOf("app", "core/data", "core/imap", "core/jmap").forEach { m -> kotlin.srcDir("../$m/src/commonMain/kotlin") }
            // the screens (Compose, libs:platform) are compiled for wasm by the generated web root (ship-cloud-mail.yml)
            kotlin.exclude { it.file.isFile && (it.file.parentFile.name == "theme" ||
                Regex("(?m)^import (androidx\\.compose|com\\.diegonmarcos)\\.").containsMatchIn(it.file.readText())) }
            dependencies {
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
                implementation(libs.kotlinx.serialization.json)
            }
        }
        wasmJsTest.dependencies { implementation(kotlin("test")) }
    }
}
