package com.diegonmarcos.superapp.ai

import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetDate
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.MemoryKvStore
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/* #2367 the browser twins of the types src/main/kotlin aliases to the JVM's (AiPlatformAndroid.kt). */

private val memory = HashMap<String, ByteArray>()
private val fallbackText = MemoryKvStore()

/**
 * A file of the chat on the web. Text (the sessions file) is kept in the platform's key/value store, so the conversations survive a
 * reload; bytes (attachments, drawn images) are held for the life of the page.
 */
actual class AiFile(val path: String) {
    constructor(dir: AiFile, name: String) : this(dir.path.trimEnd('/') + "/" + name)

    private val kv get() = if (FleetPlatform.isInstalled) FleetPlatform.current.kv("ai-files") else fallbackText
    val name: String get() = path.substringAfterLast('/')
    val parentFile: AiFile? get() = if ('/' in path) AiFile(path.substringBeforeLast('/')) else null
    fun mkdirs(): Boolean = true
    fun exists(): Boolean = path in memory || kv.getString(path) != null
    fun length(): Long = memory[path]?.size?.toLong() ?: kv.getString(path)?.encodeToByteArray()?.size?.toLong() ?: 0L
    fun delete(): Boolean { val had = exists(); memory.remove(path); kv.remove(path); return had }
    fun readText(): String = kv.getString(path) ?: memory[path]?.decodeToString() ?: throw NoSuchElementException(path)
    fun writeText(text: String) = kv.putString(path, text)
    fun readBytes(): ByteArray = memory[path] ?: kv.getString(path)?.encodeToByteArray() ?: throw NoSuchElementException(path)
    fun writeBytes(bytes: ByteArray) { memory[path] = bytes }
}

/** The browser's zone: its UTC offset at an instant. A named zone is a JVM thing; [offsetMs] is what the chat's dates need. */
actual abstract class AiZone(val offsetMs: (Long) -> Long)

fun aiWebZone(offsetMs: (Long) -> Long): AiZone = object : AiZone(offsetMs) {}

actual typealias AiDay = FleetDate

/** An answer someone gives later. A browser cannot block for it: asked before it is given, the answer is false. */
internal actual class AiFuture<T> actual constructor() {
    private var value: T? = null
    actual fun complete(v: T): Boolean { if (value != null) return false; value = v; return true }
    @Suppress("UNCHECKED_CAST")
    actual fun get(): T = value ?: (false as T)
}

/** A browser has one thread: one value is one value per thread. */
internal actual class AiThreadLocal<T> actual constructor() {
    private var value: T? = null
    actual fun get(): T? = value
    actual fun set(v: T?) { value = v }
}

internal actual fun aiNow(): Long = FleetClock.nowMs()
internal actual fun <R> aiLocked(lock: Any, block: () -> R): R = block()
internal actual fun aiAppContext(ctx: AiCtx): AiCtx = ctx

internal actual fun aiFile(path: String): AiFile = AiFile(path)
internal actual fun aiFileIn(dir: AiFile, name: String): AiFile = AiFile(dir, name)
internal actual fun aiFileName(file: AiFile): String = file.name
internal actual fun aiFilePath(file: AiFile): String = file.path
internal actual fun aiMakeDirs(file: AiFile) = Unit
internal actual fun aiMakeParentDirs(file: AiFile) = Unit
internal actual fun aiReadText(file: AiFile): String = file.readText()
internal actual fun aiWriteText(file: AiFile, text: String) = file.writeText(text)
internal actual fun aiReadBytes(file: AiFile): ByteArray = file.readBytes()
internal actual fun aiWriteBytes(file: AiFile, bytes: ByteArray) = file.writeBytes(bytes)

internal actual fun aiSystemZone(): AiZone = aiWebZone { FleetClock.offsetMs(it) }

internal actual fun aiDay(atMs: Long, zone: AiZone): AiDay = FleetDate.ofEpochDay((atMs + zone.offsetMs(atMs)).floorDiv(86_400_000L))

internal actual fun aiEpochDay(day: AiDay): Long = day.toEpochDay

internal actual fun aiDayMinus(day: AiDay, days: Long): AiDay = FleetDate.ofEpochDay(day.toEpochDay - days)

private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")

internal actual fun aiMonthDay(day: AiDay): String = MONTHS[day.monthValue - 1] + " " + day.dayOfMonth

internal actual fun aiClock(atMs: Long, zone: AiZone): String {
    val minutes = ((atMs + zone.offsetMs(atMs)).floorDiv(60_000L)).mod(1440L)
    return (minutes / 60).toString().padStart(2, '0') + ":" + (minutes % 60).toString().padStart(2, '0')
}

internal actual fun <K : Any, V : Any> aiSharedMap(): MutableMap<K, V> = LinkedHashMap<K, V>()

internal actual fun <T> aiSharedList(): MutableList<T> = ArrayList<T>()

@OptIn(ExperimentalEncodingApi::class)
internal actual fun aiBase64(bytes: ByteArray): String = Base64.encode(bytes)

@OptIn(ExperimentalEncodingApi::class)
internal actual fun aiMimeDecode(text: String): ByteArray = Base64.decode(text.filterNot { it.isWhitespace() })
