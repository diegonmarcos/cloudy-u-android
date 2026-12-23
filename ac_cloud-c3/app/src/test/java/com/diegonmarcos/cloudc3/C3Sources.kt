package com.diegonmarcos.cloudc3

import java.io.File

/**
 * #2216 step 6: a Kotlin source of this app is in app/src/main/java or, when the wasm page compiles it too, in
 * app/src/commonMain/kotlin. The source-reading tests name the src/main/java path and read it through these.
 */
private fun File.commonTwin() = File(path.replace("/src/main/java/", "/src/commonMain/kotlin/"))

/** The file's commonMain twin when it is there, else the file as named. */
internal fun File.src(): File = commonTwin().takeIf { it.isFile } ?: this

/** The entries of one package in both source sets, so a scan loses nothing when a file moves. */
internal fun File.sources(): List<File> = listOf(this, commonTwin()).distinct().flatMap { it.listFiles()?.toList().orEmpty() }

/** walkTopDown over a source directory of both source sets. */
internal fun File.walkSources(): Sequence<File> = listOf(this, commonTwin()).distinct().asSequence().flatMap { it.walkTopDown() }
