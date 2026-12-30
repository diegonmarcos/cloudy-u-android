package com.diegonmarcos.cloudwebserver.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

actual typealias PlatformContext = Context

@Composable
actual fun platformContext(): PlatformContext = LocalContext.current

actual fun toast(ctx: PlatformContext, text: String) {
    runCatching { Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show() }
}

actual fun copyText(ctx: PlatformContext, label: String, text: String) {
    runCatching {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))
        toast(ctx, "Copied")
    }.onFailure { toast(ctx, "Copy failed: ${it.message}") }
}

private const val LINK_PREFS = "c3_links"

actual fun linkPrefGet(ctx: PlatformContext, type: String): String? =
    runCatching { ctx.getSharedPreferences(LINK_PREFS, Context.MODE_PRIVATE).getString(type, null) }.getOrNull()

actual fun linkPrefPut(ctx: PlatformContext, type: String, value: String?) {
    runCatching { ctx.getSharedPreferences(LINK_PREFS, Context.MODE_PRIVATE).edit().apply { if (value == null) remove(type) else putString(type, value) }.apply() }
}

/** The text is written to the app's cache and handed to the share sheet (FileProvider, read grant only). */
actual fun shareMarkdown(ctx: PlatformContext, text: String, name: String) {
    runCatching {
        val f = java.io.File(ctx.cacheDir, name).also { it.writeText(text) }
        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
        val send = Intent(Intent.ACTION_SEND).setType("text/markdown").putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, "Export to Md").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { toast(ctx, "Export failed: ${it.message}") }
}

@Composable
actual fun PlatformBack(onBack: () -> Unit) = BackHandler(onBack = onBack)
