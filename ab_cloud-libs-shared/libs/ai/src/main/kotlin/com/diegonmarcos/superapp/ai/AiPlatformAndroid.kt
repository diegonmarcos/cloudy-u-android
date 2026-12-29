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
typealias AiCtx = android.content.Context
typealias AiFile = java.io.File
typealias AiZone = java.time.ZoneId
typealias AiDay = java.time.LocalDate
internal typealias AiFuture<T> = CompletableFuture<T>

internal fun aiSystemZone(): AiZone = java.time.ZoneId.systemDefault()

internal fun aiDay(atMs: Long, zone: AiZone): AiDay = Instant.ofEpochMilli(atMs).atZone(zone).toLocalDate()

internal fun aiEpochDay(day: AiDay): Long = day.toEpochDay()

// Locale.ENGLISH (not ROOT): the CLDR root locale renders "MMMM" as a numeric form, not "September".
private val monthDay: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM d", Locale.ENGLISH)
private val hhmm: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

internal fun aiMonthDay(day: AiDay): String = day.format(monthDay)

internal fun aiClock(atMs: Long, zone: AiZone): String = Instant.ofEpochMilli(atMs).atZone(zone).format(hhmm)

internal fun <K : Any, V : Any> aiSharedMap(): MutableMap<K, V> = ConcurrentHashMap<K, V>()

internal fun <T> aiSharedList(): MutableList<T> = CopyOnWriteArrayList<T>()

/** A blocking call off the main thread. */
internal suspend fun <T> aiIo(block: () -> T): T = withContext(Dispatchers.IO) { block() }

internal fun aiBase64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

internal fun aiMimeDecode(text: String): ByteArray = Base64.getMimeDecoder().decode(text)

internal fun aiDownload(url: String): ByteArray? = runCatching {
    val c = URL(url).openConnection()
    c.connectTimeout = 10_000; c.readTimeout = 30_000
    c.getInputStream().use { it.readBytes() }
}.getOrNull()

internal fun aiPublicGet(url: String): String? = runCatching {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 10_000
    c.readTimeout = 20_000
    try { if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null } finally { c.disconnect() }
}.getOrNull()

internal fun aiCatalogueStore(ctx: Context): CatalogueStore = FileCatalogueStore(File(ctx.filesDir, "model-catalogue"))

internal fun aiMlRoutingUrl(): String = BuildConfig.ML_ROUTING_URL

internal fun aiAsset(ctx: Context, name: String): String = ctx.assets.open(name).bufferedReader().use { it.readText() }

internal fun aiServedConfig(ctx: Context): AiConfig? = FleetData.get(ctx.applicationContext, AiConfig.DATASET) { AiConfig.parse(it) }

internal fun aiObserveComposer(ctx: Context): Flow<AiComposerDecl?> {
    val design = runCatching { AiDesign.load(ctx) }.getOrNull() ?: return flowOf(null)
    return FleetData.observe(ctx, AiComposerDecl.DATASET, own = true) { text -> runCatching { AiComposerDecl.parse(text, design) }.getOrNull() }
}

internal fun aiFilesFile(ctx: Context, name: String): AiFile = File(ctx.filesDir, name)

@Composable
internal fun aiContext(): AiCtx = LocalContext.current

@Composable
internal fun AiBackHandler(onBack: () -> Unit) = BackHandler { onBack() }

internal fun aiToast(ctx: AiCtx, text: String) = Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()

// one function per store, so each name is a constant the fleet config guard reads
private fun barPrefs(ctx: AiCtx) = ctx.getSharedPreferences(BAR_PREFS, Context.MODE_PRIVATE)
private fun groupPrefs(ctx: AiCtx) = ctx.getSharedPreferences(GROUPS_PREFS, Context.MODE_PRIVATE)
internal fun aiBarBoolean(ctx: AiCtx, key: String, default: Boolean): Boolean = barPrefs(ctx).getBoolean(key, default)
internal fun aiPutBarBoolean(ctx: AiCtx, key: String, value: Boolean) = barPrefs(ctx).edit().putBoolean(key, value).apply()
internal fun aiGroupsString(ctx: AiCtx, key: String): String = groupPrefs(ctx).getString(key, "").orEmpty()
internal fun aiPutGroupsString(ctx: AiCtx, key: String, value: String) = groupPrefs(ctx).edit().putString(key, value).apply()

internal fun aiUuid(): String = java.util.UUID.randomUUID().toString()

/** A number printed the same on every phone (Locale.ROOT). */
internal fun aiFormat(pattern: String, vararg args: Any?): String = java.lang.String.format(Locale.ROOT, pattern, *args)
