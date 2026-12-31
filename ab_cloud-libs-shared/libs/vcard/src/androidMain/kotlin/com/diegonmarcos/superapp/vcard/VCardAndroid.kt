package com.diegonmarcos.superapp.vcard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import java.io.File

/** The declaration as this APK holds it. */
fun vcardDeclaration(ctx: Context): String = ctx.assets.open(VCards.ASSET).bufferedReader().use { it.readText() }

@Composable
actual fun rememberVCardActions(): VCardActions {
    val ctx = LocalContext.current
    return remember(ctx) { AndroidVCardActions(ctx) }
}

private class AndroidVCardActions(private val ctx: Context) : VCardActions {
    private fun start(intent: Intent): String? =
        runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.exceptionOrNull()?.let { "No app can open this" }

    override fun open(url: String): String? = start(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    override fun copy(label: String, text: String): String {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))
        return "Copied $label"
    }

    /** Downloads through MediaStore (Android 10 on), else the app's own download folder. */
    override fun save(name: String, mime: String, bytes: ByteArray): String = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, mime) }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
            ctx.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
            "Saved $name to Downloads"
        } else {
            val f = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), name)
            f.writeBytes(bytes)
            "Saved ${f.path}"
        }
    }.getOrElse { "Could not save $name" }

    override fun share(name: String, mime: String, text: String): String? =
        start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, name).putExtra(Intent.EXTRA_TEXT, text), null))

    @Composable
    override fun FullBrightness() {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
        DisposableEffect(window) {
            window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
            onDispose {}
        }
    }
}
