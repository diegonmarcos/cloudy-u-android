package com.diegonmarcos.superapp.ai

import android.content.Context
import android.content.res.AssetManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.superapp.modelcatalogue.CatalogueStore
import com.diegonmarcos.superapp.modelcatalogue.KvCatalogueStore
import com.diegonmarcos.fleet.platform.MemoryKvStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/* #2367 the browser twins of src/main/kotlin/.../AiPlatformAndroid.kt and AiServed.kt. */

/** The gateway's address on the web: the host sets it before the first page; "" = not declared, and the page says so. */
object AiWeb {
    var gatewayUrl: String = ""
}

internal fun aiMlRoutingUrl(): String = AiWeb.gatewayUrl

internal fun aiAsset(@Suppress("UNUSED_PARAMETER") ctx: Context, name: String): String = AssetManager.read(name).decodeToString()

internal fun aiFilesFile(@Suppress("UNUSED_PARAMETER") ctx: Context, name: String): AiFile = AiFile(name)

internal fun aiCatalogueStore(@Suppress("UNUSED_PARAMETER") ctx: Context): CatalogueStore =
    KvCatalogueStore(if (FleetPlatform.isInstalled) FleetPlatform.current.kv("model-catalogue") else MemoryKvStore())

/** Not on web: fleet/ai is a fleet-private served dataset, and a public page may not carry it (guard G6). */
internal fun aiServedConfig(@Suppress("UNUSED_PARAMETER") ctx: Context): AiConfig? = null

internal fun aiObserveComposer(@Suppress("UNUSED_PARAMETER") ctx: Context): Flow<AiComposerDecl?> = flowOf(null)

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

    fun <T> value(ctx: Context, dataset: String, parse: (String) -> T): T = parse(aiAsset(ctx, SEED.getValue(dataset)))

    fun watch(@Suppress("UNUSED_PARAMETER") ctx: Context) = Unit

    @Composable
    fun <T> rememberLive(ctx: Context, initial: () -> T, @Suppress("UNUSED_PARAMETER") load: () -> T): State<T> = remember(ctx) { mutableStateOf(initial()) }
}

/** The pure half of the phone's AiAttachments; importing, capturing, the gallery and the share sheet are [AiAttachHost]'s below. */
object AiAttachments {
    const val DIR = "ai-attach"
    const val IMAGES = "ai-images"
    val TEXT_MIMES: Set<String> get() = AiMime.TEXT_MIMES
    fun mimeOf(name: String, declared: String?): String = AiMime.mimeOf(name, declared)
    fun safeName(n: String): String = AiMime.safeName(n)
    fun imageStore(@Suppress("UNUSED_PARAMETER") ctx: Context) = AiImageStore(AiFile(IMAGES))
}
