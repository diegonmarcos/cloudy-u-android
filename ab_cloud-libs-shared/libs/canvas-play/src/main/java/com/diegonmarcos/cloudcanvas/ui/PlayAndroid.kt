package com.diegonmarcos.cloudcanvas.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.diegonmarcos.cloudcanvas.audio.AndroidPlayAudio
import com.diegonmarcos.fleet.platform.SharedPreferencesStore
import com.diegonmarcos.superapp.perms.PermsLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The Play page's controller over the phone's audio and its own settings file. */
@Composable
fun rememberPlayController(demo: Boolean, defaultEngine: String): PlayController {
    val ctx = LocalContext.current.applicationContext
    return remember { PlayController(AndroidPlayAudio(ctx), SharedPreferencesStore(ctx.getSharedPreferences("canvas_play", Context.MODE_PRIVATE)), demo, defaultEngine) }
}

private fun PlayController.writeInto(ctx: Context, tree: Uri) = exportWav { name, wav -> Folders.write(ctx, tree, name, "audio/wav", wav) != null }

@Composable
actual fun rememberPlayFiles(ctl: PlayController): PlayFiles {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    fun render(tree: Uri) { scope.launch { withContext(Dispatchers.Default) { ctl.writeInto(ctx, tree) } } }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { Folders.remember(ctx, "play", uri); render(uri) }
    }
    return PlayFiles(
        export = { val t = Folders.saved(ctx, "play"); if (t == null) pickFolder.launch(null) else render(t) },
        folder = { pickFolder.launch(null) },
    )
}

/** RECORD_AUDIO: the one place that asks for it is the Permissions page (#1274, libs:perms). */
@Composable
actual fun rememberMicGate(ctl: PlayController): () -> Boolean {
    val ctx = LocalContext.current
    return {
        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!granted) { ctl.message = "Microphone permission is needed to record an audio track. Grant it in Configs > Perms."; PermsLink.open(ctx, "canvas-play", listOf("microphone")) }
        granted
    }
}
