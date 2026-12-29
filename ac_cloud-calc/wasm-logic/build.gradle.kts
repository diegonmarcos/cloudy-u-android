import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// #2350 the same sources the APK's modules compile (src/commonMain, plus their browser twins in src/wasmJsMain), as one wasm compilation,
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
        // the app's own shared files: common sources (@Volatile is only allowed there)
        // The declaration and the screens need the app's libs (libs:bottomnav's NavDecl, libs:platform, Compose): the wasm job of ship-cloud-calc.yml compiles them.
        commonMain { kotlin.srcDir("../app/src/commonMain/kotlin"); kotlin.exclude("**/cloudcalc/Declarations.kt", "**/cloudcalc/AppRoot.kt", "**/cloudcalc/ui/**") }
        wasmJsMain {
            listOf("num", "jev", "sheet", "sound", "tools", "measure").forEach { m ->
                kotlin.srcDir("../$m/src/commonMain/kotlin")
                if (file("../$m/src/wasmJsMain/kotlin").isDirectory) kotlin.srcDir("../$m/src/wasmJsMain/kotlin")
            }
            kotlin.srcDir("../../ab_cloud-libs-shared/libs/decisions/src/commonMain/kotlin")
            kotlin.srcDir("../../ab_cloud-libs-shared/web/android-shim/src/wasmJsMain/kotlin/org")
            dependencies {
                implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.7.1")
                implementation("com.ionspin.kotlin:bignum:0.3.10")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")   // #2463 libs:decisions' public types
            }
        }
        wasmJsTest.dependencies { implementation(kotlin("test")) }
    }
}
