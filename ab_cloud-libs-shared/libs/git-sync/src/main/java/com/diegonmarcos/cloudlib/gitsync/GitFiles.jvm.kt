package com.diegonmarcos.cloudlib.gitsync

import java.io.File

internal actual fun repoPathKey(path: String): String = File(path).absolutePath.trimEnd('/')

/** [GitDisk] on the device's file system; [read] is what a test replaces. */
class FileDisk(private val read: (String) -> String? = { p -> File(p).takeIf { it.isFile }?.readText() }) : GitDisk {
    override fun readText(path: String): String? = read(path)
    override fun writeText(path: String, text: String) {
        val f = File(path)
        f.parentFile?.mkdirs()
        f.writeText(text)
    }
}

/** [TextStore] over a [File]: written beside, then renamed, so a half-file never reads as "no repositories". */
class FileTextStore(private val file: File) : TextStore {
    override fun read(): String? = if (file.isFile) file.readText() else null
    override fun write(text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText())
            tmp.delete()
        }
    }
}

/** The registry in one JSON file: the host hands in `File(filesDir, "git-sync/repos.json")`. */
fun RepoRegistry(file: File): RepoRegistry = RepoRegistry(FileTextStore(file))
