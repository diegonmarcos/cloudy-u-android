package com.diegonmarcos.cloudc3

import java.io.File

/**
 * #2216 step 6: a Kotlin source of this app is in app/src/main/java or, when the wasm page compiles it too, in
 * app/src/commonMain/kotlin. The source-reading tests name the src/main/java path and read it through these.
 */
private fun File.commonTwin() = File(path.replace("/src/main/java/", "/src/commonMain/kotlin/"))

/** #2503 the same package path in libs:c3-stores (beside the app's directory); null for a path that is not one of the app's sources. */
private fun File.libTwin(): File? {
    val tail = listOf("app/src/main/java/", "app/src/commonMain/kotlin/").firstNotNullOfOrNull { m -> absolutePath.indexOf(m).takeIf { it >= 0 }?.let { i -> absolutePath.substring(0, i) to absolutePath.substring(i + m.length) } } ?: return null
    return File(tail.first, "../ab_cloud-libs-shared/libs/c3-stores/src/commonMain/kotlin/${tail.second}")
}

/** The file's commonMain or library twin when it is there, else the file as named. */
internal fun File.src(): File = commonTwin().takeIf { it.isFile } ?: libTwin()?.takeIf { it.isFile } ?: this

private fun File.roots(): List<File> = listOfNotNull(this, commonTwin(), libTwin()).distinct()

/** The entries of one package in all source sets, so a scan loses nothing when a file moves. */
internal fun File.sources(): List<File> = roots().flatMap { it.listFiles()?.toList().orEmpty() }

/** walkTopDown over a source directory of all source sets. */
internal fun File.walkSources(): Sequence<File> = roots().asSequence().flatMap { it.walkTopDown() }
