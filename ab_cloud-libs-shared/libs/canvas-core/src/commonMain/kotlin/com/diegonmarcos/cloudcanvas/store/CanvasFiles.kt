package com.diegonmarcos.cloudcanvas.store

/** #2490 the storage seam of the boards and the paintings: a flat directory of small text files. Android: [DirFiles]. Browser: IndexedDB. */
interface CanvasFiles {
    fun read(name: String): String?

    /** Writes the whole of [name] or nothing. */
    fun write(name: String, text: String)

    fun delete(name: String)
}
