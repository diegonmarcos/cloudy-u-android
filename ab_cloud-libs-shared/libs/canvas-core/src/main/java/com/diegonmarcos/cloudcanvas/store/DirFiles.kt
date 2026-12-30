package com.diegonmarcos.cloudcanvas.store

import java.io.File

/** [CanvasFiles] in a directory of app storage. A write goes to a temp file and is renamed over, so a kill mid-save keeps the previous version. */
class DirFiles(private val dir: File) : CanvasFiles {
    init { dir.mkdirs() }

    override fun read(name: String): String? = File(dir, name).takeIf { it.isFile }?.readText()

    override fun write(name: String, text: String) {
        dir.mkdirs()
        val f = File(dir, name)
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.delete(); check(tmp.renameTo(f)) { "cannot write $name" } }
    }

    override fun delete(name: String) { File(dir, name).delete() }
}
