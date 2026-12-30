import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

// #2350 the same sources the APK's modules compile (src/commonMain, plus their browser twins in src/wasmJsMain), as one wasm compilation,
// libs:decisions' protocol with them. Their JSON is kotlinx.serialization (#2463): no android-shim.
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
        commonMain { kotlin.srcDir("../app/src/commonMain/kotlin"); kotlin.exclude("**/cloudcalc/Declarations.kt", "**/cloudcalc/AppRoot.kt", "**/cloudcalc/ui/**", "**/cloudcalc/sheetui/**", "**/cloudcalc/ExchangeCore.kt", "**/cloudcalc/CurrencyBook.kt",
            // the screens' logic: it reads the declaration or libs:platform, or is an expect the app answers
            "**/cloudcalc/CalcPlatform.kt", "**/cloudcalc/ConvertSearch.kt", "**/cloudcalc/Decimals.kt", "**/cloudcalc/Editor.kt", "**/cloudcalc/Fx.kt",
            "**/cloudcalc/Logic.kt", "**/cloudcalc/DataUnits.kt", "**/cloudcalc/audio/**", "**/cloudcalc/sound/CymaticsMap.kt", "**/cloudcalc/DateForms.kt", "**/cloudcalc/Nutrition.kt", "**/cloudcalc/Rounding.kt", "**/cloudcalc/engine/WebEngine.kt") }
        wasmJsMain {
            listOf("num", "jev", "sheet", "sound", "tools", "measure").forEach { m ->
                kotlin.srcDir("../$m/src/commonMain/kotlin")
                if (file("../$m/src/wasmJsMain/kotlin").isDirectory) kotlin.srcDir("../$m/src/wasmJsMain/kotlin")
            }
            kotlin.srcDir("../../ab_cloud-libs-shared/libs/decisions/src/commonMain/kotlin")
            dependencies {
                implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.7.1")
                implementation("com.ionspin.kotlin:bignum:0.3.10")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")   // #2463 the JSON the modules read and write
            }
        }
        wasmJsTest.dependencies { implementation(kotlin("test")) }
    }
}
