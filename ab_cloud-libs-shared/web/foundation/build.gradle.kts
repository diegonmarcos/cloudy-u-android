// Root: plugin versions only (applied false); modules apply them.
plugins {
    // #2463 the KMP libs included here build their Android target too: the CI probe of AGP with Kotlin and Compose Multiplatform
    id("com.android.library") version "8.7.3" apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.compose.multiplatform) apply false
}
