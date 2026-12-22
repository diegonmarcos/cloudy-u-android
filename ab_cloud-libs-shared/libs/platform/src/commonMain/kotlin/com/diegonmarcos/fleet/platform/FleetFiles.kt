package com.diegonmarcos.fleet.platform

/**
 * #2216 S4 the app's own files, suspend only. Android: java.io.File under the app's files dir (and the system picker / share sheet for [pick] and [export]).
 * Browser: the Origin Private File System for the app's files, the file picker for [pick] and a download for [export]. Paths are relative to the app's root
 * ("notes/today.md"); "..", absolute paths and empty segments are refused on both sides, so a page cannot leave its own store.
 */
data class FleetFile(val path: String, val size: Long, val directory: Boolean)

/** A file the user picked or that is exported: its name, its media type and its bytes. */
class PickedFile(val name: String, val mime: String, val bytes: ByteArray)

interface FleetFiles {
    suspend fun read(path: String): ByteArray?
    suspend fun write(path: String, bytes: ByteArray)
    suspend fun delete(path: String): Boolean
    suspend fun list(dir: String = ""): List<FleetFile>
    suspend fun exists(path: String): Boolean = read(path) != null
    suspend fun readText(path: String): String? = read(path)?.decodeToString()
    suspend fun writeText(path: String, text: String) = write(path, text.encodeToByteArray())

    /** The user picks one file ([mimes] filter, empty = any); null when they cancel or the platform cannot ask. */
    suspend fun pick(mimes: List<String> = emptyList()): PickedFile?

    /** Hands [file] to the user (Android: the share sheet; browser: a download). False when nothing could take it. */
    suspend fun export(file: PickedFile): Boolean
}

object FleetPaths {
    /** The normalised relative path, or an IllegalArgumentException for one that would leave the app's root. */
    fun safe(path: String): String {
        val parts = path.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
        require(parts.none { it == ".." }) { "path leaves the app's files: $path" }
        require(!path.startsWith("/")) { "absolute path: $path" }
        return parts.joinToString("/")
    }
}

/** In-memory files: the fixture platform's. */
open class MemoryFiles(initial: Map<String, ByteArray> = emptyMap()) : FleetFiles {
    private val map = LinkedHashMap<String, ByteArray>().also { m -> initial.forEach { (k, v) -> m[FleetPaths.safe(k)] = v } }
    override suspend fun read(path: String): ByteArray? = map[FleetPaths.safe(path)]
    override suspend fun write(path: String, bytes: ByteArray) { map[FleetPaths.safe(path)] = bytes }
    override suspend fun delete(path: String): Boolean = map.remove(FleetPaths.safe(path)) != null
    override suspend fun list(dir: String): List<FleetFile> {
        val d = FleetPaths.safe(dir).let { if (it.isEmpty()) "" else "$it/" }
        val out = LinkedHashMap<String, FleetFile>()
        for ((k, v) in map) {
            if (!k.startsWith(d)) continue
            val rest = k.removePrefix(d)
            val head = rest.substringBefore('/')
            out[head] = if (rest.contains('/')) FleetFile(d + head, 0, true) else FleetFile(k, v.size.toLong(), false)
        }
        return out.values.sortedBy { it.path }
    }
    override suspend fun pick(mimes: List<String>): PickedFile? = null
    override suspend fun export(file: PickedFile): Boolean = false
}
