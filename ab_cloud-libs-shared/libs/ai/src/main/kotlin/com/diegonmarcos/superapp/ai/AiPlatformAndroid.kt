package com.diegonmarcos.superapp.ai

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.superapp.fleetdata.FleetData
import com.diegonmarcos.superapp.modelcatalogue.CatalogueStore
import com.diegonmarcos.superapp.modelcatalogue.FileCatalogueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/*
 * #2367 the Android twins of what src/commonMain names (same package and signature in src/wasmJsMain/kotlin): the JVM's own types and
 * the phone's own calls, the very code the lib ran before it moved. The typealiases keep every public signature the apps compile against.
 */
actual typealias AiCtx = android.content.Context
actual typealias AiFile = java.io.File
actual typealias AiZone = java.time.ZoneId
actual typealias AiDay = java.time.LocalDate

internal actual typealias AiSynchronized = kotlin.jvm.Synchronized

internal actual class AiFuture<T> actual constructor() {
    private val future = CompletableFuture<T>()
    actual fun complete(v: T): Boolean = future.complete(v)
    actual fun get(): T = future.get()
}

internal actual class AiThreadLocal<T> actual constructor() {
    private val local = java.lang.ThreadLocal<T?>()
    actual fun get(): T? = local.get()
    actual fun set(v: T?) = local.set(v)
}

internal actual fun aiNow(): Long = java.lang.System.currentTimeMillis()
internal actual fun <R> aiLocked(lock: Any, block: () -> R): R = synchronized(lock, block)
internal actual fun aiAppContext(ctx: AiCtx): AiCtx = ctx.applicationContext

internal actual fun aiFile(path: String): AiFile = File(path)
internal actual fun aiFileIn(dir: AiFile, name: String): AiFile = File(dir, name)
internal actual fun aiFileName(file: AiFile): String = file.name
internal actual fun aiFilePath(file: AiFile): String = file.path
internal actual fun aiMakeDirs(file: AiFile) { file.mkdirs() }
internal actual fun aiMakeParentDirs(file: AiFile) { file.parentFile?.mkdirs() }
internal actual fun aiReadText(file: AiFile): String = file.readText()
internal actual fun aiWriteText(file: AiFile, text: String) = file.writeText(text)
internal actual fun aiReadBytes(file: AiFile): ByteArray = file.readBytes()
internal actual fun aiWriteBytes(file: AiFile, bytes: ByteArray) = file.writeBytes(bytes)

internal actual fun aiSystemZone(): AiZone = java.time.ZoneId.systemDefault()

internal actual fun aiDay(atMs: Long, zone: AiZone): AiDay = Instant.ofEpochMilli(atMs).atZone(zone).toLocalDate()

internal actual fun aiEpochDay(day: AiDay): Long = day.toEpochDay()

internal actual fun aiDayMinus(day: AiDay, days: Long): AiDay = day.minusDays(days)

// Locale.ENGLISH (not ROOT): the CLDR root locale renders "MMMM" as a numeric form, not "September".
private val monthDay: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM d", Locale.ENGLISH)
private val hhmm: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

internal actual fun aiMonthDay(day: AiDay): String = day.format(monthDay)

internal actual fun aiClock(atMs: Long, zone: AiZone): String = Instant.ofEpochMilli(atMs).atZone(zone).format(hhmm)

internal actual fun <K : Any, V : Any> aiSharedMap(): MutableMap<K, V> = ConcurrentHashMap<K, V>()

internal actual fun <T> aiSharedList(): MutableList<T> = CopyOnWriteArrayList<T>()

/** A blocking call off the main thread. */
internal actual suspend fun <T> aiIo(block: () -> T): T = withContext(Dispatchers.IO) { block() }

internal actual fun aiBase64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

internal actual fun aiMimeDecode(text: String): ByteArray = Base64.getMimeDecoder().decode(text)

internal actual fun aiDownload(url: String): ByteArray? = runCatching {
    val c = URL(url).openConnection()
    c.connectTimeout = 10_000; c.readTimeout = 30_000
    c.getInputStream().use { it.readBytes() }
}.getOrNull()

internal actual fun aiPublicGet(url: String): String? = runCatching {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 10_000
    c.readTimeout = 20_000
    try { if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null } finally { c.disconnect() }
}.getOrNull()

internal actual fun aiCatalogueStore(ctx: Context): CatalogueStore = FileCatalogueStore(File(ctx.filesDir, "model-catalogue"))

internal actual fun aiMlRoutingUrl(): String = BuildConfig.ML_ROUTING_URL

internal actual fun aiAsset(ctx: Context, name: String): String = ctx.assets.open(name).bufferedReader().use { it.readText() }

internal actual fun aiServedConfig(ctx: Context): AiConfig? = FleetData.get(ctx.applicationContext, AiConfig.DATASET) { AiConfig.parse(it) }

internal actual fun aiObserveComposer(ctx: Context): Flow<AiComposerDecl?> {
    val design = runCatching { AiDesign.load(ctx) }.getOrNull() ?: return flowOf(null)
    return FleetData.observe(ctx, AiComposerDecl.DATASET, own = true) { text -> runCatching { AiComposerDecl.parse(text, design) }.getOrNull() }
}

internal actual fun aiFilesFile(ctx: Context, name: String): AiFile = File(ctx.filesDir, name)

@Composable
internal actual fun aiContext(): AiCtx = LocalContext.current

@Composable
internal actual fun AiBackHandler(onBack: () -> Unit) = BackHandler { onBack() }

internal actual fun aiToast(ctx: AiCtx, text: String) = Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()

// one function per store, so each name is a constant the fleet config guard reads
private fun barPrefs(ctx: AiCtx) = ctx.getSharedPreferences(BAR_PREFS, Context.MODE_PRIVATE)
private fun groupPrefs(ctx: AiCtx) = ctx.getSharedPreferences(GROUPS_PREFS, Context.MODE_PRIVATE)
internal actual fun aiBarBoolean(ctx: AiCtx, key: String, default: Boolean): Boolean = barPrefs(ctx).getBoolean(key, default)
internal actual fun aiPutBarBoolean(ctx: AiCtx, key: String, value: Boolean) = barPrefs(ctx).edit().putBoolean(key, value).apply()
internal actual fun aiGroupsString(ctx: AiCtx, key: String): String = groupPrefs(ctx).getString(key, "").orEmpty()
internal actual fun aiPutGroupsString(ctx: AiCtx, key: String, value: String) = groupPrefs(ctx).edit().putString(key, value).apply()

internal actual fun aiUuid(): String = java.util.UUID.randomUUID().toString()

/** A number printed the same on every phone (Locale.ROOT). */
internal actual fun aiFormat(pattern: String, vararg args: Any?): String = java.lang.String.format(Locale.ROOT, pattern, *args)

/** A control's glyph as this platform can draw it: the phone's fonts draw every one. */
internal actual fun aiGlyph(glyph: String): String = glyph
