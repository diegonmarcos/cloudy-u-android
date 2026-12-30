package com.diegonmarcos.superapp.ai

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/* #2367 the Android half of AiAttachUi: the system pickers and camera, the bitmap decode, the gallery and the share sheet. */

@Composable
internal actual fun rememberAttachActions(chat: AiChatState, theme: AiTheme, attach: AiAttachHost): AiAttachActions {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = theme.strings
    fun take(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            val r = withContext(Dispatchers.IO) { AiAttachments.import(ctx, uri, attach.maxBytes) }
            r.onSuccess { chat.attach(it) }.onFailure { chat.error = s.attachFailed.format(it.message.orEmpty()) }
        }
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { take(it) }
    val images = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { take(it) }
    var shot by remember { mutableStateOf<AiAttachments.Capture?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val c = shot
        shot = null
        if (c != null) {
            val a = if (ok) AiAttachments.fromCapture(c) else null
            if (a != null) chat.attach(a) else c.file.delete()
        }
    }
    return remember(attach) {
        AiAttachActions(
            files = { files.launch(arrayOf("*/*")) },
            images = { images.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            camera = { val c = AiAttachments.capture(ctx); shot = c; camera.launch(c.uri) },
        )
    }
}

internal actual fun aiScreenWidth(ctx: Context): Int = ctx.resources.displayMetrics.widthPixels

internal actual fun aiSaveImage(ctx: Context, a: AiAttachment): String? = AiAttachments.saveToGallery(ctx, a)

internal actual fun aiShareImage(ctx: Context, a: AiAttachment): Boolean = AiAttachments.share(ctx, a)

/** The picture at roughly the screen's width: a power-of-two subsample, never the full bitmap of a large answer. */
internal actual fun aiDecodeImage(path: String, target: Int): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= target && bounds.outHeight / (sample * 2) >= target) sample *= 2
    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()
