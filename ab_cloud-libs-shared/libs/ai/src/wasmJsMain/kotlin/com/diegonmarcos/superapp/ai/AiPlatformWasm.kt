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

/* #2367 the browser twins of src/main/kotlin/.../AiPlatformAndroid.kt and AiServed.kt. */

/** The gateway's address on the web: the host sets it before the first page; "" = not declared, and the page says so. */
object AiWeb {
    var gatewayUrl: String = ""

    /** The packed assets by path ("ai/ai-design.json"): the host fills them before the first page. */
    var assets: Map<String, ByteArray> = emptyMap()
}

/** The browser has no Context: one value stands for "this page" wherever the phone passes one. */
class AiCtx {
    val applicationContext: AiCtx get() = this
}

private val page = AiCtx()

@Composable
internal fun aiContext(): AiCtx = page

/** Not on web: the browser has no back key to intercept. */
@Composable
internal fun AiBackHandler(@Suppress("UNUSED_PARAMETER") onBack: () -> Unit) = Unit

/** Not on web: no toast; the download the browser shows is the feedback. */
internal fun aiToast(@Suppress("UNUSED_PARAMETER") ctx: AiCtx, @Suppress("UNUSED_PARAMETER") text: String) = Unit

private val memoryStores = HashMap<String, MemoryKvStore>()
private fun prefs(file: String): KvStore = if (FleetPlatform.isInstalled) FleetPlatform.current.kv(file) else memoryStores.getOrPut(file) { MemoryKvStore() }
internal fun aiPrefBoolean(@Suppress("UNUSED_PARAMETER") ctx: AiCtx, file: String, key: String, default: Boolean): Boolean = prefs(file).getBoolean(key, default)
internal fun aiPutPrefBoolean(@Suppress("UNUSED_PARAMETER") ctx: AiCtx, file: String, key: String, value: Boolean) = prefs(file).putBoolean(key, value)
internal fun aiPrefString(@Suppress("UNUSED_PARAMETER") ctx: AiCtx, file: String, key: String): String = prefs(file).getString(key).orEmpty()
internal fun aiPutPrefString(@Suppress("UNUSED_PARAMETER") ctx: AiCtx, file: String, key: String, value: String) = prefs(file).putString(key, value)

private fun jsUuid(): String = js("crypto.randomUUID()")
internal fun aiUuid(): String = jsUuid()

internal fun aiFormat(pattern: String, vararg args: Any?): String = FleetFmt.format(pattern, *args)

internal fun aiMlRoutingUrl(): String = AiWeb.gatewayUrl

internal fun aiAsset(@Suppress("UNUSED_PARAMETER") ctx: AiCtx, name: String): String = (AiWeb.assets[name] ?: throw NoSuchElementException("asset $name is not packed in this page")).decodeToString()

internal fun aiFilesFile(@Suppress("UNUSED_PARAMETER") ctx: AiCtx, name: String): AiFile = AiFile(name)

internal fun aiCatalogueStore(@Suppress("UNUSED_PARAMETER") ctx: AiCtx): CatalogueStore =
    KvCatalogueStore(if (FleetPlatform.isInstalled) FleetPlatform.current.kv("model-catalogue") else MemoryKvStore())

/** Not on web: fleet/ai is a fleet-private served dataset, and a public page may not carry it (guard G6). */
internal fun aiServedConfig(@Suppress("UNUSED_PARAMETER") ctx: AiCtx): AiConfig? = null

internal fun aiObserveComposer(@Suppress("UNUSED_PARAMETER") ctx: AiCtx): Flow<AiComposerDecl?> = flowOf(null)

/** The shared declarations on the web: the seed assets this build packs (Cloud Store serves newer ones to the phone only). */
object AiServed {
    const val DESIGN = "ai-design"
    const val TASKS = "ai-tasks"
    const val CATALOGUE = "ai-catalogue"
    const val TABS = "model-tabs"
    const val SNAPSHOT = "models-snapshot"

    val SEED: Map<String, String> = mapOf(
        DESIGN to "ai/ai-design.json", TASKS to "ai/ai-tasks.json", CATALOGUE to "ai/ai-catalogue.json",
        TABS to "ai/model-tabs.json", SNAPSHOT to "ai/models-snapshot.json",
    )

    fun <T> value(ctx: AiCtx, dataset: String, parse: (String) -> T): T = parse(aiAsset(ctx, SEED.getValue(dataset)))

    fun watch(@Suppress("UNUSED_PARAMETER") ctx: AiCtx) = Unit

    @Composable
    fun <T> rememberLive(ctx: AiCtx, initial: () -> T, @Suppress("UNUSED_PARAMETER") load: () -> T): State<T> = remember(ctx) { mutableStateOf(initial()) }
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
