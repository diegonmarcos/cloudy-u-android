package com.diegonmarcos.superapp.ai

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.PickedFile
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.jetbrains.skia.Image

/* #2367 the browser half of AiAttachUi: the file input for the three pickers (a phone browser offers its camera there), Skia's decode, a download for Save and Share. */

private val exports: CoroutineScope = MainScope()

@Composable
internal actual fun rememberAttachActions(chat: AiChatState, theme: AiTheme, attach: AiAttachHost): AiAttachActions {
    val scope = rememberCoroutineScope()
    fun take(mimes: List<String>) {
        if (!FleetPlatform.isInstalled) return
        scope.launch {
            val f = FleetPlatform.current.files.pick(mimes) ?: return@launch
            val name = AiMime.safeName(f.name)
            if (f.bytes.size > attach.maxBytes) {
                chat.error = aiFormat(theme.strings.attachFailed, "$name is larger than ${attach.maxBytes / 1_000_000} MB")
                return@launch
            }
            val id = "web-" + Random.nextLong().toULong().toString(16)
            val file = AiFile(AiFile(AiAttachments.DIR), "$id-$name")
            file.writeBytes(f.bytes)
            chat.attach(AiAttachment(id, name, AiMime.mimeOf(name, f.mime), file.path, f.bytes.size.toLong()))
        }
    }
    return remember(attach) {
        AiAttachActions(files = { take(emptyList()) }, images = { take(listOf("image/*")) }, camera = { take(listOf("image/*")) })
    }
}

internal actual fun aiScreenWidth(@Suppress("UNUSED_PARAMETER") ctx: AiCtx): Int = 1080

internal actual fun aiDecodeImage(path: String, @Suppress("UNUSED_PARAMETER") target: Int): ImageBitmap? = runCatching {
    Image.makeFromEncoded(AiFile(path).readBytes()).toComposeImageBitmap()
}.getOrNull()

private fun export(a: AiAttachment): Boolean {
    if (!FleetPlatform.isInstalled) return false
    val bytes = runCatching { a.file.readBytes() }.getOrNull() ?: return false
    exports.launch { FleetPlatform.current.files.export(PickedFile(a.name, a.mime, bytes)) }
    return true
}

internal actual fun aiSaveImage(@Suppress("UNUSED_PARAMETER") ctx: AiCtx, a: AiAttachment): String? = if (export(a)) "Downloads" else null

internal actual fun aiShareImage(@Suppress("UNUSED_PARAMETER") ctx: AiCtx, a: AiAttachment): Boolean = export(a)
