// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.keylogger

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File

/**
 * #1991 Keylogger: the typed text store. ONE record = one [KeylogEntry] (when, which app, what), each sealed by a
 * [KeylogCipher] (Android Keystore AES-GCM in production) before it touches the disk: the file holds no plaintext, not the
 * text, not the app name, not the time. LOCAL ONLY: this package has no network, no logging and no export code, and a test
 * (KeyloggerTest) fails the build if any appears. Nothing here ever prints an entry.
 */
data class KeylogEntry(val ts: Long, val pkg: String, val text: String)

/** Seals and opens one record. The production one is [KeystoreCipher]; the JVM tests use a software AES-GCM key. */
interface KeylogCipher {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(blob: ByteArray): ByteArray
}

/** The 7-day rolling retention, declared once. An entry is kept while it is YOUNGER than 7 days and purged at exactly 7 days. */
object KeylogPolicy {
    const val RETENTION_DAYS = 7
    const val RETENTION_MS = RETENTION_DAYS * 24L * 60L * 60L * 1000L
    /** Longest text one entry holds; a longer burst is split into several entries. */
    const val MAX_TEXT = 2000
    @JvmStatic fun expired(ts: Long, now: Long): Boolean = now - ts >= RETENTION_MS
}

class KeylogStore(private val file: File, private val cipher: KeylogCipher) {
    private var lastPurgeAt = 0L

    private fun seal(e: KeylogEntry): ByteArray {
        val b = ByteArrayOutputStream()
        DataOutputStream(b).use { o ->
            o.writeLong(e.ts)
            val p = e.pkg.toByteArray(Charsets.UTF_8); o.writeInt(p.size); o.write(p)
            val t = e.text.toByteArray(Charsets.UTF_8); o.writeInt(t.size); o.write(t)
        }
        return cipher.encrypt(b.toByteArray())
    }

    private fun open(blob: ByteArray): KeylogEntry? = runCatching {
        DataInputStream(ByteArrayInputStream(cipher.decrypt(blob))).use { i ->
            val ts = i.readLong()
            val p = ByteArray(i.readInt()).also { i.readFully(it) }
            val t = ByteArray(i.readInt()).also { i.readFully(it) }
            KeylogEntry(ts, String(p, Charsets.UTF_8), String(t, Charsets.UTF_8))
        }
    }.getOrNull()

    /** Every record of the file as sealed blobs (a torn tail is ignored). */
    private fun blobs(): List<ByteArray> {
        if (!file.isFile) return emptyList()
        val out = ArrayList<ByteArray>()
        DataInputStream(file.inputStream().buffered()).use { i ->
            while (true) {
                try { val n = i.readInt(); if (n <= 0 || n > 1 shl 20) break; out += ByteArray(n).also { i.readFully(it) } }
                catch (_: EOFException) { break }
            }
        }
        return out
    }

    @Synchronized fun append(entries: List<KeylogEntry>, now: Long) {
        if (entries.isEmpty()) return
        file.parentFile?.mkdirs()
        DataOutputStream(java.io.FileOutputStream(file, true).buffered()).use { o ->
            for (e in entries) { val b = seal(e); o.writeInt(b.size); o.write(b) }
        }
        // the purge also rides every append (at most every 10 minutes), so a phone that is only typed on still purges
        if (now - lastPurgeAt >= 10 * 60_000L) purge(now)
    }

    /** Drops every entry that is 7 days old or older (and any record that cannot be opened); returns how many went. */
    @Synchronized fun purge(now: Long): Int {
        lastPurgeAt = now
        val all = blobs()
        val keep = all.filter { b -> open(b)?.let { !KeylogPolicy.expired(it.ts, now) } == true }
        if (keep.size == all.size) return 0
        rewrite(keep)
        return all.size - keep.size
    }

    private fun rewrite(blobs: List<ByteArray>) {
        if (blobs.isEmpty()) { file.delete(); return }
        val tmp = File(file.path + ".tmp")
        DataOutputStream(tmp.outputStream().buffered()).use { o -> for (b in blobs) { o.writeInt(b.size); o.write(b) } }
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    /** The live entries, newest first, after the purge. */
    @Synchronized fun load(now: Long): List<KeylogEntry> {
        purge(now)
        return blobs().mapNotNull { open(it) }.sortedByDescending { it.ts }
    }

    @Synchronized fun count(now: Long): Int = load(now).size

    /** "Clear now": every entry, at once. The file goes. */
    @Synchronized fun clear() { file.delete(); File(file.path + ".tmp").delete() }
}

/**
 * Typed text arrives a word at a time; the buffer joins what one app received in one burst (same app, gaps under
 * [GAP_MS]) into one entry, so the store holds sentences, not single characters. Pure, no clock of its own.
 */
class KeylogBuffer {
    companion object { const val GAP_MS = 30_000L }
    private var pkg = ""
    private var start = 0L
    private var last = 0L
    private val sb = StringBuilder()

    /** Adds [text]; returns the entries that are complete because of it (the previous burst, or a full one). */
    fun add(text: CharSequence, pkgName: String, now: Long): List<KeylogEntry> {
        if (text.isEmpty()) return emptyList()
        val out = ArrayList<KeylogEntry>(1)
        if (sb.isNotEmpty() && (pkgName != pkg || now - last > GAP_MS)) drainInto(out)
        if (sb.isEmpty()) { pkg = pkgName; start = now }
        sb.append(text); last = now
        if (sb.length >= KeylogPolicy.MAX_TEXT) drainInto(out)
        return out
    }

    /** Whatever is pending, as entries (an idle timer or the end of the field calls this). */
    fun drain(): List<KeylogEntry> = ArrayList<KeylogEntry>(1).also { drainInto(it) }

    fun isEmpty() = sb.isEmpty()

    private fun drainInto(out: MutableList<KeylogEntry>) {
        if (sb.isEmpty()) return
        out += KeylogEntry(start, pkg, sb.toString()); sb.setLength(0)
    }
}
