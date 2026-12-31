package com.diegonmarcos.cgomniverse

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream

/**
 * #2501 our galaxy worlds on the device: each release zip (with its .sha256) unpacked under [root]/site/<id> and served from
 * there, never from the APK. The published sha256 decides an update; a download that does not match it, or does not unpack to a
 * page, leaves the held copy as it was. Plain java.io, so the JVM suite runs it without a device or a network.
 */
class WorldBundles(private val root: File, private val open: (String) -> InputStream = { url -> httpOpen(url) }) {
    sealed interface Update {
        data object Current : Update
        data object Installed : Update
        data class Failed(val why: String) : Update
    }

    private val site = File(root, "site")
    private fun marker(id: String) = File(root, "$id.sha256")

    /** The sha256 of the copy held, or null when there is none to serve. */
    fun held(id: String): String? = marker(id).takeIf { it.isFile && File(File(site, id), "index.html").isFile }?.readText()?.trim()

    fun bytes(id: String): Long = File(site, id).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** Drops the held bundle of [id]. */
    fun delete(id: String) = synchronized(locks.getOrPut(id) { Any() }) { marker(id).delete(); File(site, id).deleteRecursively() }

    fun update(id: String, zipUrl: String, shaUrl: String): Update = synchronized(locks.getOrPut(id) { Any() }) {
        val work = File(root, "tmp/$id")
        try {
            val want = parseSha(open(shaUrl).use { it.readBytes().decodeToString() }) ?: return@synchronized Update.Failed("no sha256 published")
            if (held(id) == want) return@synchronized Update.Current
            work.deleteRecursively()
            val pages = File(work, "site")
            if (!pages.mkdirs()) return@synchronized Update.Failed("cannot write to the app's storage")
            val zip = File(work, "world.zip")
            val digest = MessageDigest.getInstance("SHA-256")
            open(zipUrl).use { input -> zip.outputStream().use { out -> copy(input, MAX_ZIP) { b, n -> digest.update(b, 0, n); out.write(b, 0, n) } } }
            if (digest.digest().joinToString("") { "%02x".format(it) } != want) return@synchronized Update.Failed("the download does not match its sha256")
            unzip(zip, pages)
            if (!File(pages, "index.html").isFile) return@synchronized Update.Failed("the bundle has no index.html")
            val held = File(site, id)
            marker(id).delete()
            held.deleteRecursively()
            site.mkdirs()
            if (!pages.renameTo(held)) return@synchronized Update.Failed("cannot move the new copy into place")
            marker(id).writeText(want)
            Update.Installed
        } catch (e: IOException) {
            Update.Failed(e.message ?: e.javaClass.simpleName)
        } finally {
            work.deleteRecursively()
        }
    }

    /** The file [path] ("/<id>/...") names; a folder is its index.html. Null outside the held sites or when there is none. */
    fun file(path: String): File? {
        val parts = path.split('/').filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.any { it == ".." || it == "." || '\\' in it }) return null
        val base = site.canonicalFile
        var f = File(base, parts.joinToString(File.separator)).canonicalFile
        if (f.isDirectory) f = File(f, "index.html")
        return f.takeIf { it.path.startsWith(base.path + File.separator) && it.isFile }
    }

    private fun unzip(zip: File, into: File) {
        val base = into.canonicalPath + File.separator
        var left = MAX_UNPACKED
        ZipInputStream(zip.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.isDirectory) continue
                val f = File(into, e.name)
                if (!f.canonicalPath.startsWith(base)) throw IOException("an entry leaves the bundle: ${e.name}")
                f.parentFile?.mkdirs()
                f.outputStream().use { out -> left -= copy(z, left) { b, n -> out.write(b, 0, n) } }
            }
        }
    }

    private fun copy(input: InputStream, limit: Long, sink: (ByteArray, Int) -> Unit): Long {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) return total
            total += n
            if (total > limit) throw IOException("the bundle is larger than ${limit shr 20} MB")
            sink(buf, n)
        }
    }

    companion object {
        private const val MAX_ZIP = 300L shl 20
        private const val MAX_UNPACKED = 800L shl 20
        private val locks = ConcurrentHashMap<String, Any>()
        private val SHA = Regex("[0-9a-f]{64}")

        /** `<sha256>  <name>`, as sha256sum writes it. */
        fun parseSha(text: String): String? = text.trim().substringBefore(' ').lowercase().takeIf { SHA.matches(it) }

        fun mime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "html", "htm" -> "text/html"
            "css" -> "text/css"
            "js", "mjs" -> "text/javascript"
            "json", "gltf", "map" -> "application/json"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "woff2" -> "font/woff2"
            "woff" -> "font/woff"
            "ttf" -> "font/ttf"
            "wasm" -> "application/wasm"
            "glb" -> "model/gltf-binary"
            "txt" -> "text/plain"
            "mp3" -> "audio/mpeg"
            "mp4" -> "video/mp4"
            else -> "application/octet-stream"
        }

        internal fun httpOpen(url: String): InputStream {
            if (!url.startsWith("https://")) throw IOException("not an https address")
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.useCaches = false
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}").also { c.disconnect() }
            return c.inputStream
        }
    }
}
