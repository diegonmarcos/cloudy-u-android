plugins {
    alias(libs.plugins.android.application) apply false
}

buildscript {
    dependencies {
        classpath(libs.kotlin.gradle.plugin)
        classpath(libs.ksp.gradle.plugin)
        // #868 libs:bottomnav is Compose: its compose-compiler plugin resolves from this classpath.
        classpath(libs.kotlin.compose.gradle.plugin)
        // #2490 puts skiko.mjs beside the web page; the web build only
        if (providers.gradleProperty("fleet.wasm").orNull == "true") classpath("org.jetbrains.compose:compose-gradle-plugin:1.9.3")
    }
}

allprojects {
    tasks.withType<JavaCompile> {
        options.compilerArgs.addAll(listOf("-Xlint", "-Xlint:-cast", "-Xlint:-classfile", "-Xlint:-rawtypes", "-Xlint:-serial"))
    }
}
