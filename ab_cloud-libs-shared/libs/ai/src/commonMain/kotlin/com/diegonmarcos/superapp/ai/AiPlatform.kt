package com.diegonmarcos.superapp.ai

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.ImageBitmap
import com.diegonmarcos.superapp.modelcatalogue.CatalogueStore
import kotlinx.coroutines.flow.Flow

/*
 * #2367 what the chat asks of the platform it runs on. The Android answers are src/main/kotlin (AiPlatformAndroid.kt, AiServed.kt,
 * AiUrlHttp.kt, AiAttachUiAndroid.kt), the browser's src/wasmJsMain/kotlin.
 */

/** The phone's Context; in a browser one value that stands for the page. */
expect abstract class AiCtx

/** A file of the chat: the phone's own File; in a browser the platform's store. */
expect class AiFile

expect abstract class AiZone

expect class AiDay

/** JVM-synchronized on the phone; a browser has one thread. */
@OptIn(ExperimentalMultiplatform::class)
@OptionalExpectation
internal expect annotation class AiSynchronized()

internal expect class AiFuture<T>() {
    fun complete(v: T): Boolean
    fun get(): T
}

internal expect class AiThreadLocal<T>() {
    fun get(): T?
    fun set(v: T?)
}

internal expect fun aiNow(): Long

/** A control glyph as this platform can draw it. */
internal expect fun aiGlyph(glyph: String): String

internal expect fun <R> aiLocked(lock: Any, block: () -> R): R

internal expect fun aiAppContext(ctx: AiCtx): AiCtx

internal expect fun aiFile(path: String): AiFile

internal expect fun aiFileIn(dir: AiFile, name: String): AiFile

internal expect fun aiFileName(file: AiFile): String

internal expect fun aiFilePath(file: AiFile): String

internal expect fun aiMakeDirs(file: AiFile)

internal expect fun aiMakeParentDirs(file: AiFile)

internal expect fun aiReadText(file: AiFile): String

internal expect fun aiWriteText(file: AiFile, text: String)

internal expect fun aiReadBytes(file: AiFile): ByteArray

internal expect fun aiWriteBytes(file: AiFile, bytes: ByteArray)

internal expect fun aiSystemZone(): AiZone

internal expect fun aiDay(atMs: Long, zone: AiZone): AiDay

internal expect fun aiEpochDay(day: AiDay): Long
internal expect fun aiDayMinus(day: AiDay, days: Long): AiDay

internal expect fun aiMonthDay(day: AiDay): String

internal expect fun aiClock(atMs: Long, zone: AiZone): String

internal expect fun <K : Any, V : Any> aiSharedMap(): MutableMap<K, V>

internal expect fun <T> aiSharedList(): MutableList<T>

/** [aiIo] for an app's own shared code: the IO dispatcher on the phone; in a browser [block] is re-run as each request it makes is answered. */
suspend fun <T> aiOffMain(block: () -> T): T = aiIo(block)

/** A blocking call off the main thread. */
internal expect suspend fun <T> aiIo(block: () -> T): T

internal expect fun aiBase64(bytes: ByteArray): String

internal expect fun aiMimeDecode(text: String): ByteArray

internal expect fun aiDownload(url: String): ByteArray?

internal expect fun aiPublicGet(url: String): String?

internal expect fun aiCatalogueStore(ctx: AiCtx): CatalogueStore

internal expect fun aiMlRoutingUrl(): String

internal expect fun aiAsset(ctx: AiCtx, name: String): String

internal expect fun aiServedConfig(ctx: AiCtx): AiConfig?

internal expect fun aiObserveComposer(ctx: AiCtx): Flow<AiComposerDecl?>

internal expect fun aiFilesFile(ctx: AiCtx, name: String): AiFile

@Composable
internal expect fun aiContext(): AiCtx

@Composable
internal expect fun AiBackHandler(onBack: () -> Unit)

internal expect fun aiToast(ctx: AiCtx, text: String)

internal expect fun aiBarBoolean(ctx: AiCtx, key: String, default: Boolean): Boolean

internal expect fun aiPutBarBoolean(ctx: AiCtx, key: String, value: Boolean)

internal expect fun aiGroupsString(ctx: AiCtx, key: String): String

internal expect fun aiPutGroupsString(ctx: AiCtx, key: String, value: String)

internal expect fun aiUuid(): String

/** A number printed the same on every phone (Locale.ROOT). */
internal expect fun aiFormat(pattern: String, vararg args: Any?): String

@Composable
internal expect fun rememberAttachActions(chat: AiChatState, theme: AiTheme, attach: AiAttachHost): AiAttachActions

internal expect fun aiScreenWidth(ctx: AiCtx): Int

internal expect fun aiDecodeImage(path: String, target: Int): ImageBitmap?

internal expect fun aiSaveImage(ctx: AiCtx, a: AiAttachment): String?

internal expect fun aiShareImage(ctx: AiCtx, a: AiAttachment): Boolean

/** The plain HTTP client of the platform. */
expect object AiUrlHttp : AiHttp

/** The shared AI declarations: the served dataset on the phone, the packed seed on the web. */
expect object AiServed {
    val DESIGN: String
    val TASKS: String
    val CATALOGUE: String
    val TABS: String
    val SNAPSHOT: String
    val SEED: Map<String, String>

    fun <T> value(ctx: AiCtx, dataset: String, parse: (String) -> T): T

    fun watch(ctx: AiCtx)

    @Composable
    fun <T> rememberLive(ctx: AiCtx, initial: () -> T, load: () -> T): State<T>
}
