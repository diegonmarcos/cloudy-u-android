package com.diegonmarcos.superapp.fleetxray.export

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** #2271 The parts of Configs > X-Ray App > Export. [ALL] is every other part in one zip. */
public enum class XrayPart(public val id: String, public val label: String) {
    ALL("all", "All (one zip)"),
    PROFILE("profile", "Profile Data"),
    APP_DATA("data", "App Data"),
    CACHE("cache", "App Cache"),
    LOGS("logs", "Logs"),
    DEVICE("device", "Device info");

    /** The concrete parts this choice writes. */
    public fun parts(): List<XrayPart> = if (this == ALL) entries.filter { it != ALL } else listOf(this)
}

/** One file of an export: its path inside the zip and how to read it. */
public class XrayEntry(public val path: String, public val open: () -> InputStream)

/** The zip writer of the export. Pure (no Android), so a JVM test covers it over a temp directory. */
public object XrayBundle {
    public const val INDEX: String = "export-index.txt"

    public fun text(path: String, body: String): XrayEntry = XrayEntry(path) { body.byteInputStream() }

    /**
     * Every regular file under [root], as `[prefix]/relative/path`. [skip] names direct children of [root] that belong to another
     * part (cache under the data directory). Symbolic links are never followed.
     */
    public fun tree(root: File?, prefix: String, skip: Set<String> = emptySet()): Sequence<XrayEntry> {
        if (root == null || !root.isDirectory) return emptySequence()
        return root.walkTopDown()
            .onEnter { !java.nio.file.Files.isSymbolicLink(it.toPath()) && !(it.parentFile == root && it.name in skip) }
            .filter { it.isFile && !java.nio.file.Files.isSymbolicLink(it.toPath()) }
            .map { f -> XrayEntry(prefix + "/" + f.relativeTo(root).invariantSeparatorsPath) { f.inputStream() } }
    }

    /**
     * Writes [entries] to [out] and ends with [INDEX]: how many files and bytes went in, and every file that could not be read
     * (never silently dropped). Returns (files, failures).
     */
    public fun write(out: OutputStream, header: String, entries: Sequence<XrayEntry>): Pair<Int, Int> {
        var files = 0
        var bytes = 0L
        val failed = ArrayList<String>()
        val seen = HashSet<String>()
        ZipOutputStream(out.buffered()).use { zip ->
            val buf = ByteArray(64 * 1024)
            for (e in entries) {
                if (!seen.add(e.path)) continue
                // no `continue` inside a lambda: apps on a Kotlin before 2.2 compile this file too
                val opened = runCatching { e.open() }
                val input = opened.getOrNull()
                if (input == null) {
                    failed += e.path + ": " + opened.exceptionOrNull()?.javaClass?.simpleName
                    continue
                }
                input.use { src ->
                    zip.putNextEntry(ZipEntry(e.path))
                    // a read error mid-file keeps what was read and is listed; a write error is the zip's own and propagates
                    while (true) {
                        val n = runCatching { src.read(buf) }.getOrElse { failed += e.path + ": truncated, " + it.javaClass.simpleName; -1 }
                        if (n < 0) break
                        zip.write(buf, 0, n)
                        bytes += n
                    }
                    zip.closeEntry()
                    files++
                }
            }
            zip.putNextEntry(ZipEntry(INDEX))
            zip.write((header + "\nfiles: $files\nbytes: $bytes\nunreadable: ${failed.size}\n" + failed.joinToString("") { "  $it\n" }).toByteArray())
            zip.closeEntry()
        }
        return files to failed.size
    }
}
