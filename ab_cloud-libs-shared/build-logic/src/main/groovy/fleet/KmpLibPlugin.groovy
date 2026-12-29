package fleet

import org.gradle.api.Plugin
import org.gradle.api.Project

/** fleet.kmp.lib: a plain-Kotlin module with no Android in it is a Kotlin Multiplatform module with a jvm() target (and wasmJs when the
 *  build asks). `test` stays the name CI and the build engine run: it runs jvmTest. */
class KmpLibPlugin implements Plugin<Project> {
    void apply(Project project) {
        Kmp.jvm17(Kmp.apply(project).jvm())
        project.tasks.register('test') { it.dependsOn('jvmTest') }
    }
}
