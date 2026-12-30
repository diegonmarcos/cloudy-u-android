package com.diegonmarcos.cloudcalc.ui

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import com.diegonmarcos.cloudcalc.BuildConfig
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.R
import com.diegonmarcos.cloudcalc.audio.Mic
import com.diegonmarcos.cloudcalc.audio.WavWriter
import com.diegonmarcos.superapp.light.Light
import com.diegonmarcos.superapp.light.LightPanel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ── Light: libs:light's page, the one the SuperApp's Primary Tools Light opens ───────────────────

@Composable
fun LightMode(@Suppress("UNUSED_PARAMETER") mode: Declarations.Mode) {
    val ctx = LocalContext.current
    val engine = remember { Light.engine(ctx) }
    LightPanel(engine, textColor = MaterialTheme.colorScheme.onSurface, background = Color.Transparent)
}

// ── Voice Recorder ───────────────────────────────────────────────────────────────────────────────

@Composable
fun RecorderMode(mode: Declarations.Mode) {
    val ctx = LocalContext.current
    RecorderPage(mode, remember { AndroidRecorderHost(ctx) })
}

/** The APK's recorder: the one microphone reader into the fleet's WAV writer, in the app's own storage, shared through the FileProvider. */
internal class AndroidRecorderHost(private val ctx: Context) : RecorderHost {
    private var player: MediaPlayer? = null

    private fun folder(dir: String) = File(ctx.filesDir, dir).apply { mkdirs() }

    @Composable override fun MicGate(content: @Composable () -> Unit) = com.diegonmarcos.cloudcalc.ui.MicGate(R.string.recorder_why) { content() }

    override suspend fun recordings(dir: String): List<Recording> = folder(dir).listFiles { f -> f.isFile && f.name.endsWith(".wav") }.orEmpty()
        .sortedByDescending { it.lastModified() }.map { Recording(it.name, it.length()) }

    override suspend fun capture(dir: String, rate: Int, onSamples: (Long) -> Unit) = withContext(Dispatchers.IO) {
        val target = File(folder(dir), "rec_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date()) + ".wav")
        try {
            // The writer is closed (its header patched) however the recording ends: Stop, the time limit, or leaving the page.
            WavWriter(target, rate).use { w -> Mic.stream(ctx, rate, rate / 10) { pcm -> w.write(pcm); onSamples(w.samples) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            target.delete()
            throw e
        }
    }

    override suspend fun play(dir: String, name: String, onEnd: () -> Unit) {
        stopPlay()
        val mp = MediaPlayer()
        try {
            mp.setDataSource(File(folder(dir), name).path)
            mp.prepare()
            mp.setOnCompletionListener { stopPlay(); onEnd() }
            mp.start()
            player = mp
        } catch (e: Exception) {
            mp.release()
            throw e
        }
    }

    override fun stopPlay() {
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
    }

    override suspend fun share(dir: String, name: String) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", File(folder(dir), name))
        val send = Intent(Intent.ACTION_SEND).setType("audio/x-wav").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, ctx.getString(R.string.recorder_share_title)))
    }

    override suspend fun delete(dir: String, name: String) { File(folder(dir), name).delete() }
}

// ── Tracker: a deep link into Cloud Navigation, not a second tracker ──────────────────────────────

@Composable
fun TrackerLinkMode(mode: Declarations.Mode) {
    val ctx = LocalContext.current
    val launch = remember(mode.id) { ctx.packageManager.getLaunchIntentForPackage(BuildConfig.TRACKER_PACKAGE) }
    val open = launch?.let { intent -> { extra: String, target: String -> ctx.startActivity(Intent(intent).putExtra(extra, target)) } }
    TrackerPage(mode, open, stringResource(R.string.tracker_missing))
}
