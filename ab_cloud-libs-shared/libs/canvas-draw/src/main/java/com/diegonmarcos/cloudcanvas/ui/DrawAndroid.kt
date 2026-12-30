package com.diegonmarcos.cloudcanvas.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFontFamilyResolver
import com.diegonmarcos.fleet.platform.SharedPreferencesStore

/** The Draw page's Android side: its settings file, the system pickers, the export folder and the share sheet. */
@Composable
fun rememberDrawController(): DrawController {
    val ctx = LocalContext.current.applicationContext
    val fonts = LocalFontFamilyResolver.current
    return remember { DrawController(SharedPreferencesStore(ctx.getSharedPreferences("canvas_draw", Context.MODE_PRIVATE)), fonts) }
}

private fun decode(ctx: Context, uri: Uri): ImageBitmap? =
    runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    }.getOrNull()?.asImageBitmap()

private fun DrawController.writeInto(ctx: Context, tree: Uri) = exportTo { name, png -> Folders.write(ctx, tree, name, "image/png", png) != null }

@Composable
actual fun rememberDrawFiles(ctl: DrawController): DrawFiles {
    val ctx = LocalContext.current
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { Folders.remember(ctx, "draw", uri); ctl.writeInto(ctx, uri) }
    }
    val openImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) ctl.openImage { decode(ctx, uri) } }
    return DrawFiles(
        open = { openImage.launch("image/*") },
        export = { val t = Folders.saved(ctx, "draw"); if (t == null) pickFolder.launch(null) else ctl.writeInto(ctx, t) },
        folder = { pickFolder.launch(null) },
        share = { ctl.shareIntent { png -> Folders.share(ctx, png, "cloud-canvas.png", "image/png")?.let { ctx.startActivity(it) } } },
    )
}
