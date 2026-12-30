package com.diegonmarcos.cloudcalc.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.num.fmt
import com.diegonmarcos.fleet.platform.fleetFormat
import com.diegonmarcos.fleet.platform.fleetString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The test tags the Toolkit pages are driven by. */
object ToolkitTags {
    const val RECORD = "recorder_record"
    const val ELAPSED = "recorder_elapsed"
    const val LIST = "recorder_list"
    const val TRACKER_MISSING = "tracker_missing"
    fun trackerPage(target: String) = "tracker_open_$target"
    fun play(name: String) = "recorder_play_$name"
    fun share(name: String) = "recorder_share_$name"
    fun delete(name: String) = "recorder_delete_$name"
}

// ── Voice Recorder ───────────────────────────────────────────────────────────────────────────────

/** One kept recording: its file name and size. */
data class Recording(val name: String, val bytes: Long)

/** What the recorder page needs of the device: the microphone into a WAV file, the files, and playing and handing one over. */
interface RecorderHost {
    /** [content] once the microphone may be used. */
    @Composable fun MicGate(content: @Composable () -> Unit) = content()

    /** The recordings kept in [dir], newest first. */
    suspend fun recordings(dir: String): List<Recording>

    /** Record into [dir] until the caller is cancelled; [onSamples] reports the samples written. The file is complete however it ends. */
    suspend fun capture(dir: String, rate: Int, onSamples: (Long) -> Unit)

    /** Play the recording; [onEnd] when it finishes by itself. */
    suspend fun play(dir: String, name: String, onEnd: () -> Unit)
    fun stopPlay()
    suspend fun share(dir: String, name: String)
    suspend fun delete(dir: String, name: String)
}

internal fun recorderClock(ms: Long): String = "${ms / 60_000}:" + (ms / 1000 % 60).toString().padStart(2, '0')

/** Whole seconds of a 16-bit mono WAV of [bytes] bytes (a 44-byte header). */
internal fun recordingSeconds(bytes: Long, rate: Int): Long = if (bytes <= 44) 0 else (bytes - 44) / (rate * 2L)

@Composable
fun RecorderPage(mode: Declarations.Mode, host: RecorderHost) = host.MicGate { RecorderBody(mode, host) }

@Composable
private fun RecorderBody(mode: Declarations.Mode, host: RecorderHost) {
    val spec = remember(mode.id) { Json.parseToJsonElement(mode.spec).jsonObject }
    val rate = spec.getValue("sample_rate").jsonPrimitive.int
    val maxMs = spec.getValue("max_minutes").jsonPrimitive.int * 60_000L
    val dir = spec.getValue("dir").jsonPrimitive.content
    var files by remember(mode.id) { mutableStateOf(emptyList<Recording>()) }
    var job by remember(mode.id) { mutableStateOf<Job?>(null) }
    var elapsedMs by remember(mode.id) { mutableLongStateOf(0L) }
    var error by remember(mode.id) { mutableStateOf("") }
    var playing by remember(mode.id) { mutableStateOf<String?>(null) }
    var changes by remember(mode.id) { mutableLongStateOf(0L) }
    val scope = rememberCoroutineScope()

    fun failed(e: Throwable) { error = e.message ?: e.toString() }
    fun stopPlay() {
        host.stopPlay()
        playing = null
    }
    DisposableEffect(mode.id) { onDispose { job?.cancel(); host.stopPlay() } }
    LaunchedEffect(mode.id, changes) { runCatching { files = host.recordings(dir) }.onFailure(::failed) }

    fun start() {
        error = ""
        elapsedMs = 0L
        stopPlay()
        val j = scope.launch {
            try {
                withTimeoutOrNull(maxMs) { host.capture(dir, rate) { samples -> elapsedMs = samples * 1000 / rate } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(e)
            }
        }
        j.invokeOnCompletion { job = null; changes++ }
        job = j
    }

    fun play(name: String) {
        stopPlay()
        playing = name
        scope.launch { runCatching { host.play(dir, name) { playing = null } }.onFailure { playing = null; failed(it) } }
    }

    val recording = job != null
    Column(Modifier.fillMaxSize().padding(CalcMetrics.gutter), verticalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
        Text(
            if (recording) fleetString("recorder_recording").fleetFormat(recorderClock(elapsedMs)) else recorderClock(0),
            style = MaterialTheme.typography.displaySmall,
            modifier = Modifier.probed(ToolkitTags.ELAPSED),
        )
        Button(onClick = { if (recording) job?.cancel() else start() }, modifier = Modifier.fillMaxWidth().probed(ToolkitTags.RECORD)) {
            Text(fleetString(if (recording) "recorder_stop" else "recorder_record"))
        }
        if (error.isNotEmpty()) Text(fleetString("recorder_error").fleetFormat(error), color = MaterialTheme.colorScheme.error)
        if (files.isEmpty()) Text(fleetString("recorder_none"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag(ToolkitTags.LIST), verticalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
            items(files, key = { it.name }) { f ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(CalcMetrics.gutter), verticalArrangement = Arrangement.spacedBy(CalcMetrics.small)) {
                        Text(f.name.removePrefix("rec_").removeSuffix(".wav"), style = MaterialTheme.typography.titleSmall)
                        Text(recorderClock(recordingSeconds(f.bytes, rate) * 1000) + " · " + "%.1f MB".fmt(f.bytes / 1_048_576.0), style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
                            OutlinedButton(onClick = { if (playing == f.name) stopPlay() else play(f.name) }, modifier = Modifier.testTag(ToolkitTags.play(f.name))) {
                                Text(fleetString(if (playing == f.name) "recorder_pause" else "recorder_play"))
                            }
                            OutlinedButton(onClick = { scope.launch { runCatching { host.share(dir, f.name) }.onFailure(::failed) } },
                                modifier = Modifier.testTag(ToolkitTags.share(f.name))) { Text(fleetString("recorder_share")) }
                            OutlinedButton(onClick = {
                                if (playing == f.name) stopPlay()
                                scope.launch { runCatching { host.delete(dir, f.name) }.onFailure(::failed); changes++ }
                            }, modifier = Modifier.testTag(ToolkitTags.delete(f.name))) { Text(fleetString("recorder_delete")) }
                        }
                    }
                }
            }
        }
    }
}

// ── Tracker: a deep link into Cloud Navigation, not a second tracker ──────────────────────────────

/**
 * The declared Tracker pages. [open] hands one page (the mode's extra name and its target) to Cloud Navigation; null where this
 * device cannot, and then [missing] says why. [listWhenMissing] still lists the declared pages, disabled, for a host that never can.
 */
@Composable
fun TrackerPage(mode: Declarations.Mode, open: ((String, String) -> Unit)?, missing: String, listWhenMissing: Boolean = false) {
    val spec = remember(mode.id) { Json.parseToJsonElement(mode.spec).jsonObject }
    val extra = spec.getValue("extra").jsonPrimitive.content
    val pages = remember(mode.id) { spec.getValue("pages").jsonArray.map { it.jsonObject } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(CalcMetrics.gutter), verticalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
        Text(fleetString("tracker_why"))
        if (open == null) Text(missing, color = MaterialTheme.colorScheme.error, modifier = Modifier.probed(ToolkitTags.TRACKER_MISSING))
        if (open != null || listWhenMissing) pages.forEach { p ->
            val target = p.getValue("target").jsonPrimitive.content
            Button(onClick = { open?.invoke(extra, target) }, enabled = open != null, modifier = Modifier.fillMaxWidth().testTag(ToolkitTags.trackerPage(target))) {
                Text(p.getValue("label").jsonPrimitive.content)
            }
        }
    }
}
