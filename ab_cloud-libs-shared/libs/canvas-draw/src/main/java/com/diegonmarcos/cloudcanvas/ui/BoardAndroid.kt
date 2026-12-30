package com.diegonmarcos.cloudcanvas.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

private fun BoardController.importUri(ctx: Context, uri: Uri) {
    val bytes = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
    if (bytes == null) message = "That file could not be read." else importImage(bytes, ctx.contentResolver.getType(uri) ?: "image/png")
}

/** The phone: the system picker, the export folder the Draw page uses, and the system clipboard. */
@Composable
actual fun rememberBoardHost(ctl: BoardController): BoardHost {
    val ctx = LocalContext.current
    var waiting by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
    fun write(tree: Uri, name: String, png: ByteArray) {
        ctl.message = if (Folders.write(ctx, tree, name, "image/png", png) != null) "Saved $name" else "The export folder refused the file."
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val w = waiting
        if (uri != null && w != null) { Folders.remember(ctx, "draw", uri); write(uri, w.first, w.second) }
        waiting = null
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris -> uris.forEach { ctl.importUri(ctx, it) } }
    val clip = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    return BoardHost(
        pickImages = { pick.launch("image/*") },
        savePng = { name, png ->
            val tree = Folders.saved(ctx, "draw")
            if (tree == null) { waiting = name to png; folder.launch(null) } else write(tree, name, png)
        },
        copyPng = { png ->
            val uri = Folders.share(ctx, png, "board.png", "image/png")
                ?.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            if (uri == null) ctl.message = "The picture could not be copied." else clip.setPrimaryClip(ClipData.newUri(ctx.contentResolver, "Board", uri))
        },
        copyText = { clip.setPrimaryClip(ClipData.newPlainText("Board", it)) },
        paste = { onText ->
            val item = runCatching { clip.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0) }.getOrNull()
            val uri = item?.uri
            if (uri != null && ctx.contentResolver.getType(uri)?.startsWith("image/") == true) ctl.importUri(ctx, uri)
            else item?.text?.let { onText(it.toString()) }
        },
    )
}
