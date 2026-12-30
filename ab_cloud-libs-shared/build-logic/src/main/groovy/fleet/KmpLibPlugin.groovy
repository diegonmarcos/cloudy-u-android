package fleet

import org.gradle.api.Plugin
import org.gradle.api.Project

/** fleet.kmp.lib: a shared Kotlin Multiplatform module (wasmJs when the build asks). After com.android.library it is an Android library with
 *  an androidTarget (AGP 8; every consumer is a fleet.kmp.app root, which is AGP 8). With no Android plugin it is plain Kotlin with a jvm()
 *  target, and `test` stays the name CI and the build engine run: it runs jvmTest. */
class KmpLibPlugin implements Plugin<Project> {
    void apply(Project project) {
        def kotlin = Kmp.apply(project)
        // #2490 AGP 9's Kotlin Multiplatform library plugin: the module's own kotlin.androidLibrary block declares the Android target
        if (project.pluginManager.hasPlugin('com.android.kotlin.multiplatform.library')) return
        if (project.pluginManager.hasPlugin('com.android.library')) {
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
