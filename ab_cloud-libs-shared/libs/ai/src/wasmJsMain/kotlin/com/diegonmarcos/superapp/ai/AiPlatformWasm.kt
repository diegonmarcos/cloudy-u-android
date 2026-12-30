package com.diegonmarcos.superapp.ai

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.diegonmarcos.fleet.platform.FleetFmt
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.KvStore
import com.diegonmarcos.superapp.modelcatalogue.CatalogueStore
import com.diegonmarcos.superapp.modelcatalogue.KvCatalogueStore
import com.diegonmarcos.fleet.platform.MemoryKvStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/* #2367 the browser twins of src/main/kotlin/.../AiPlatformAndroid.kt and AiServed.kt. */

/** The gateway's address on the web: the host sets it before the first page; "" = not declared, and the page says so. */
object AiWeb {
    var gatewayUrl: String = ""

    /** The packed assets by path ("ai/ai-design.json"): the host fills them before the first page. */
    var assets: Map<String, ByteArray> = emptyMap()

    /** The one "Context" of the page. */
    val context: AiCtx = object : AiCtx() {}

    private const val SECRETS = "fleet-ai"
    private const val BEARER = "fleet.bearer"

    /** The fleet bearer the person gave this page, "" without one: kept in the browser's secret store, never packed in the build. */
    fun bearer(): String = if (FleetPlatform.isInstalled) FleetPlatform.current.secure(SECRETS).getString(BEARER).orEmpty() else ""

    fun saveBearer(value: String) {
        if (!FleetPlatform.isInstalled) return
        val store = FleetPlatform.current.secure(SECRETS)
        if (value.isBlank()) store.remove(BEARER) else store.putString(BEARER, value.trim())
    }
}

/** The browser has no Context: one value stands for "this page" wherever the phone passes one. */
actual abstract class AiCtx {
    val applicationContext: AiCtx get() = this
}

@Composable
internal actual fun aiContext(): AiCtx = AiWeb.context

/** Not on web: the browser has no back key to intercept. */
@Composable
internal actual fun AiBackHandler(@Suppress("UNUSED_PARAMETER") onBack: () -> Unit) = Unit

/** Not on web: no toast; the download the browser shows is the feedback. */
internal actual fun aiToast(@Suppress("UNUSED_PARAMETER") ctx: AiCtx, @Suppress("UNUSED_PARAMETER") text: String) = Unit

private val memoryStores = HashMap<String, MemoryKvStore>()
private fun prefs(file: String): KvStore = if (FleetPlatform.isInstalled) FleetPlatform.current.kv(file) else memoryStores.getOrPut(file) { MemoryKvStore() }
internal actual fun aiBarBoolean(@Suppress("UNUSED_PARAMETER") ctx: AiCtx, key: String, default: Boolean): Boolean = prefs(BAR_PREFS).getBoolean(key, default)
internal actual fun aiPutBarBoolean(@Suppress("UNUSED_PARAMETER") ctx: AiCtx, key: String, value: Boolean) = prefs(BAR_PREFS).putBoolean(key, value)
internal actual fun aiGroupsString(@Suppress("UNUSED_PARAMETER") ctx: AiCtx, key: String): String = prefs(GROUPS_PREFS).getString(key).orEmpty()
internal actual fun aiPutGroupsString(@Suppress("UNUSED_PARAMETER") ctx: AiCtx, key: String, value: String) = prefs(GROUPS_PREFS).putString(key, value)

// crypto.randomUUID exists on https pages only; Uuid.random works on any page
@OptIn(ExperimentalUuidApi::class)
internal actual fun aiUuid(): String = Uuid.random().toString()

internal actual fun aiFormat(pattern: String, vararg args: Any?): String = FleetFmt.format(pattern, *args)

internal actual fun aiMlRoutingUrl(): String = AiWeb.gatewayUrl

internal actual fun aiAsset(@Suppress("UNUSED_PARAMETER") ctx: AiCtx, name: String): String = (AiWeb.assets[name] ?: throw NoSuchElementException("asset $name is not packed in this page")).decodeToString()

internal actual fun aiFilesFile(@Suppress("UNUSED_PARAMETER") ctx: AiCtx, name: String): AiFile = AiFile(name)

internal actual fun aiCatalogueStore(@Suppress("UNUSED_PARAMETER") ctx: AiCtx): CatalogueStore =
    KvCatalogueStore(if (FleetPlatform.isInstalled) FleetPlatform.current.kv("model-catalogue") else MemoryKvStore())

/** Not on web: fleet/ai is a fleet-private served dataset, and a public page may not carry it (guard G6). */
internal actual fun aiServedConfig(@Suppress("UNUSED_PARAMETER") ctx: AiCtx): AiConfig? = null

internal actual fun aiObserveComposer(@Suppress("UNUSED_PARAMETER") ctx: AiCtx): Flow<AiComposerDecl?> = flowOf(null)

/** The shared declarations on the web: the seed assets this build packs (Cloud Store serves newer ones to the phone only). */
actual object AiServed {
    actual const val DESIGN = "ai-design"
    actual const val TASKS = "ai-tasks"
    actual const val CATALOGUE = "ai-catalogue"
    actual const val TABS = "model-tabs"
    actual const val SNAPSHOT = "models-snapshot"

    actual val SEED: Map<String, String> = mapOf(
        DESIGN to "ai/ai-design.json", TASKS to "ai/ai-tasks.json", CATALOGUE to "ai/ai-catalogue.json",
        TABS to "ai/model-tabs.json", SNAPSHOT to "ai/models-snapshot.json",
    )

    actual fun <T> value(ctx: AiCtx, dataset: String, parse: (String) -> T): T = parse(aiAsset(ctx, SEED.getValue(dataset)))

    actual fun watch(@Suppress("UNUSED_PARAMETER") ctx: AiCtx) = Unit

    @Composable
    actual fun <T> rememberLive(ctx: AiCtx, initial: () -> T, @Suppress("UNUSED_PARAMETER") load: () -> T): State<T> = remember(ctx) { mutableStateOf(initial()) }
}

/** The pure half of the phone's AiAttachments; importing, capturing, the gallery and the share sheet are [AiAttachHost]'s below. */
object AiAttachments {
    const val DIR = "ai-attach"
    const val IMAGES = "ai-images"
    val TEXT_MIMES: Set<String> get() = AiMime.TEXT_MIMES
    fun mimeOf(name: String, declared: String?): String = AiMime.mimeOf(name, declared)
    fun safeName(n: String): String = AiMime.safeName(n)
    fun imageStore(@Suppress("UNUSED_PARAMETER") ctx: AiCtx) = AiImageStore(AiFile(IMAGES))
}

/** The browser page draws with DejaVu, which has no emoji: each composer glyph it lacks takes a symbol it has. */
internal actual fun aiGlyph(glyph: String): String = WEB_GLYPHS[glyph] ?: glyph

private val WEB_GLYPHS = mapOf(
    "🤖" to "☺", "✨" to "✦", "🎚" to "☰", "🔌" to "⌘", "🎓" to "★", "📁" to "▤",
    "🌎" to "◉", "🌐" to "◎", "🧩" to "❖", "🪝" to "⚓",
)
