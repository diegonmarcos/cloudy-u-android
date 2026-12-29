package fleet

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project

/** fleet.kmp.app: the app module (after com.android.application) is a Kotlin Multiplatform module. src/commonMain is its shared source set,
 *  and build.json::app_config ({constant: dotted path into build.json}) becomes the commonMain object AppConfig in the app's namespace.
 *  Only the listed values are generated: everything else in build.json stays out of the shared code, and so out of a public wasm. */
class KmpAppPlugin implements Plugin<Project> {
    void apply(Project project) {
        // AGP 9 does not allow com.android.application beside Kotlin Multiplatform: an app on AGP 9 needs a separate shared module.
        if (!project.pluginManager.hasPlugin('com.android.application'))
            throw new GradleException('fleet.kmp.app goes after com.android.application in the plugins block')
        def kotlin = Kmp.apply(project)
        Kmp.jvm17(kotlin.androidTarget())
        // Kotlin's source set layout moves the main manifest to src/androidMain; a module that keeps AGP's src/main keeps its manifest there.
        if (!project.file('src/androidMain/AndroidManifest.xml').exists())
            project.extensions.getByName('android').sourceSets.main.manifest.srcFile('src/main/AndroidManifest.xml')

        // The Compose Multiplatform pin (1.11 raised Jetpack Compose and failed the shared-lib lint).
        project.pluginManager.withPlugin('org.jetbrains.kotlin.plugin.compose') {
            ['runtime:runtime:1.9.3', 'ui:ui:1.9.3', 'foundation:foundation:1.9.3', 'material3:material3:1.9.0'].each {
                project.dependencies.add('commonMainImplementation', "org.jetbrains.compose.$it")
            }
        }

        def buildJson = new JsonSlurper().parse(project.file('../build.json'))
        def declared = (buildJson.app_config ?: [:]).findAll { k, v -> !k.startsWith('_') }
        if (!declared) return
        def resolved = declared.collectEntries { name, path ->
            def value = path.tokenize('.').inject(buildJson) { node, key -> node?.get(key) }
            if (value == null) throw new GradleException("build.json::app_config.$name points at '$path', which is not declared")
            [(name): value]
        }
        def generate = project.tasks.register('fleetAppConfig', AppConfigTask) { task ->
            task.packageName.set(project.provider { project.extensions.getByName('android').namespace })
            task.constants.set(resolved.collect { name, value -> "    const val $name = ${literal(value)}".toString() })
            task.outputDir.set(project.layout.buildDirectory.dir('generated/fleet/commonMain'))
        }
        kotlin.sourceSets.getByName('commonMain').kotlin.srcDir(generate.flatMap { it.outputDir })
    }

    private static String literal(Object value) {
        if (value instanceof Boolean || value instanceof Integer) return value.toString()
        // an object, or a list of objects, is baked as its JSON text; a list of plain values stays comma-separated
        def json = value instanceof Map || (value instanceof List && value.any { it instanceof Map })
        def text = json ? JsonOutput.toJson(value) : value instanceof List ? value.join(',') : value.toString()
        return '"' + text.replace('\\', '\\\\').replace('"', '\\"').replace('$', '\\$').replace('\n', '\\n') + '"'
    }
}
