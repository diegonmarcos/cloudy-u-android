package fleet

import org.gradle.api.Project

/** What fleet.kmp.app and fleet.kmp.lib share. */
class Kmp {
    /** Applies Kotlin Multiplatform and returns its extension. The web side exists only for a build that asks (fleet.wasm=true): the wasm
     *  toolchain plugin applies `base` to the consumer's root project, which an Android root with its own `clean` task refuses. */
    static Object apply(Project project) {
        project.pluginManager.apply('org.jetbrains.kotlin.multiplatform')
        def kotlin = project.extensions.getByName('kotlin')
        if (project.findProperty('fleet.wasm') == 'true') kotlin.wasmJs().browser()
        return kotlin
    }

    static void jvm17(Object target) {
        def jvmTarget = target.compilerOptions.jvmTarget
        jvmTarget.set(Enum.valueOf(jvmTarget.get().declaringClass, 'JVM_17'))
    }
}
