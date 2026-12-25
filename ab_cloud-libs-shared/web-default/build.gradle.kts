import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// #2275 ONE compilation for every app of apps.json: the shell (Main.kt) and the shared kit (libs:ui-kit). What differs per app is app.js (default.py package).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("shell")
        browser {
            commonWebpackConfig {
                outputFileName = "shell.js"
            }
        }
        binaries.executable()
    }

    sourceSets {
        wasmJsMain {
            kotlin.srcDir("../libs/ui-kit/src/commonMain/kotlin")
            // @PROBE_SOURCES@
        }
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.kotlinx.serialization.json)
            // @PROBE_DEPS@
        }
    }
}
