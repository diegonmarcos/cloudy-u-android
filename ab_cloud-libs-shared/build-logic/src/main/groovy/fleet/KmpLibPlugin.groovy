package fleet

import org.gradle.api.Plugin
import org.gradle.api.Project

/** fleet.kmp.lib: a shared Kotlin Multiplatform module (wasmJs when the build asks). After com.android.library it is an Android library with
 *  an androidTarget (AGP 8). With no Android plugin it is plain Kotlin with a jvm() target, and `test` stays the name CI and the build
 *  engine run: it runs jvmTest.
 *
 *  A lib whose consumers build with either AGP names its Android side instead of the plugin, before applying this one:
 *  ext.fleetAndroidLib = [namespace: '...', agp: com.android.Version.ANDROID_GRADLE_PLUGIN_VERSION]. AGP 9 refuses androidTarget() beside
 *  com.android.library, so there the Android plugin is com.android.kotlin.multiplatform.library. A module that applied that one itself
 *  declares its own androidLibrary {} block. */
class KmpLibPlugin implements Plugin<Project> {
    void apply(Project project) {
        def kotlin = Kmp.apply(project)
        def lib = project.hasProperty('fleetAndroidLib') ? project.property('fleetAndroidLib') : null
        if (lib != null)
            project.pluginManager.apply(lib.agp.tokenize('.')[0].toInteger() >= 9 ? 'com.android.kotlin.multiplatform.library' : 'com.android.library')
        // #2490 AGP 9's Kotlin Multiplatform library plugin: the module's own kotlin.androidLibrary block declares the Android target
        if (project.pluginManager.hasPlugin('com.android.kotlin.multiplatform.library')) {
            if (lib == null) return
            def target = kotlin.androidLibrary
            target.namespace = lib.namespace
            target.compileSdk = 36
            target.minSdk = 26
            Kmp.jvm17(target)
            return
        }
        if (project.pluginManager.hasPlugin('com.android.library')) {
            if (lib != null) {
                def android = project.extensions.getByName('android')
                android.namespace = lib.namespace
                android.compileSdk = 36
                android.defaultConfig.minSdk = 26
                android.buildFeatures.compose = true
                android.compileOptions.sourceCompatibility = org.gradle.api.JavaVersion.VERSION_17
                android.compileOptions.targetCompatibility = org.gradle.api.JavaVersion.VERSION_17
            }
            Kmp.jvm17(kotlin.androidTarget())
            // Kotlin's source set layout moves the main manifest to src/androidMain; a module that keeps AGP's src/main keeps its manifest there.
            if (project.file('src/main/AndroidManifest.xml').exists() && !project.file('src/androidMain/AndroidManifest.xml').exists())
                project.extensions.getByName('android').sourceSets.main.manifest.srcFile('src/main/AndroidManifest.xml')
            return
        }
        Kmp.jvm17(kotlin.jvm())
        project.tasks.register('test') { it.dependsOn('jvmTest') }
    }
}
