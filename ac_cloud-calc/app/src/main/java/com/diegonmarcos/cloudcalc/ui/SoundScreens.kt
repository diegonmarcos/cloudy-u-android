package com.diegonmarcos.cloudcalc.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.R
import com.diegonmarcos.cloudcalc.audio.Generated
import com.diegonmarcos.cloudcalc.audio.Knobs
import com.diegonmarcos.cloudcalc.audio.Live
import com.diegonmarcos.cloudcalc.audio.Mic
import com.diegonmarcos.cloudcalc.audio.Player
import com.diegonmarcos.cloudcalc.audio.SessionFile
import com.diegonmarcos.cloudcalc.audio.SoundDecl
import com.diegonmarcos.cloudcalc.audio.SoundFlow
import com.diegonmarcos.cloudcalc.audio.SoundMaths
import com.diegonmarcos.cloudcalc.audio.SoundStore
import com.diegonmarcos.cloudcalc.jev.JevConfig
import com.diegonmarcos.cloudcalc.sound.Analysis
import com.diegonmarcos.cloudcalc.sound.Generator
import com.diegonmarcos.cloudlib.cymatics.Cymatics
import com.diegonmarcos.cloudlib.cymatics.CymaticsPlate
import com.diegonmarcos.superapp.decisions.Decision
import com.diegonmarcos.superapp.image.mlkit.Recognition
import com.diegonmarcos.superapp.image.mlkit.RecognitionRoutes
import com.diegonmarcos.superapp.perms.PermsFixChip
import com.diegonmarcos.superapp.perms.rememberPermsMissing
import com.diegonmarcos.superapp.sound.SoundConfig
import com.diegonmarcos.superapp.sound.SoundPrefs
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/** Microphone and file work block: always off the main thread. */
private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

/**
 * The microphone gate (#1515): a sound mode that listens composes its content through it; while RECORD_AUDIO is
 * missing it shows the compact "Fix in Perms" chip (Configs > Perms asks and grants, nothing is asked here).
 */
@Composable
fun MicGate(why: Int = R.string.mic_needed, content: @Composable () -> Unit) {
    if (rememberPermsMissing(listOf("microphone")).isEmpty()) content()
    else Column(Modifier.fillMaxSize().padding(CalcMetrics.gutter)) {
        Text(stringResource(why))
        PermsFixChip(listOf("microphone"), "sound")
    }
}

/** The APK's [SoundHost]: AudioRecord and AudioTrack (audio/), the knobs' preferences and the sessions in app storage. */
class AndroidSoundHost(private val ctx: Context) : SoundHost {
    @Composable override fun MicGate(content: @Composable () -> Unit) = com.diegonmarcos.cloudcalc.ui.MicGate(content = content)
    override suspend fun record(rate: Int, ms: Int): ShortArray = io { Mic.record(ctx, rate, ms) }
    override suspend fun stream(rate: Int, chunk: Int, onChunk: (ShortArray) -> Unit) = Mic.stream(ctx, rate, chunk, onChunk)
    override fun plateMode(hz: Double): Pair<Int, Int> = Cymatics.modeOf(hz)
    override fun plateBlend(partials: List<Pair<Double, Double>>, size: Int): FloatArray = Cymatics.blend(partials, size)
    @Composable override fun Plate(field: FloatArray, grid: Int, modifier: Modifier) = CymaticsPlate(field, grid, modifier)
    override fun knobs(): Knobs = SoundStore.knobs(ctx)
    override fun setKnobs(knobs: Knobs) = SoundStore.setKnobs(ctx, knobs)
    override fun generate(spec: Generator.Spec): Generated = SoundFlow.generate(ctx, spec, play = true)
    override fun stop() = Player.stop()
    override fun volume(): Double = Player.deviceVolume(ctx)
    override var live: Live?
        get() = SoundStore.live
        set(v) { SoundStore.live = v }
    override suspend fun sessions(): List<SessionFile> = io { SoundStore.sessions(ctx).map { SessionFile(it.name, it.length()) } }
    override suspend fun save(session: Live): List<String> = io { SoundStore.save(ctx, session).map { it.name } }

    /** The system file picker: the Cloud Drive store is one tap away there. */
    @Composable
    override fun rememberSessionExport(onNote: (String) -> Unit): (String) -> Unit {
        var exporting by remember { mutableStateOf<File?>(null) }
        val scope = rememberCoroutineScope()
        val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri: Uri? ->
            val f = exporting ?: return@rememberLauncherForActivityResult
            if (uri != null) scope.launch {
                onNote(
                    runCatching { io { ctx.contentResolver.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } } }; ctx.getString(R.string.sound_exported, f.name) }
                        .getOrElse { it.message ?: it.javaClass.simpleName },
                )
            }
            exporting = null
        }
        return { name -> exporting = File(SoundStore.dir(ctx), name); export.launch(name) }
    }

    @Composable
    override fun AskAboutResult(modeId: String, calculation: String, result: String) =
        com.diegonmarcos.cloudcalc.ui.AskAboutResult(modeId, calculation, result)
}

@Composable
private fun rememberSoundHost(): SoundHost {
    val ctx = LocalContext.current
    return remember(ctx) { AndroidSoundHost(ctx) }
}

@Composable
fun SoundEventsMode(mode: Declarations.Mode) = MicGate { SoundEventsPage(mode, rememberSoundHost()) }

@Composable
fun SoundHistoryMode(mode: Declarations.Mode) = MicGate { SoundHistoryPage(mode, rememberSoundHost()) }

@Composable
fun SoundGeneratorMode(mode: Declarations.Mode) = SoundGeneratorPage(mode, rememberSoundHost())

@Composable
fun MeterMode(mode: Declarations.Mode) = MicGate { MeterPage(mode, rememberSoundHost()) }

// ── What is it? ─────────────────────────────────────────────────────────────────────────────

@Composable
fun SoundIdentifyMode(mode: Declarations.Mode) = MicGate {
    val ctx = LocalContext.current
    val cfg = SoundDecl.config
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var measured by remember { mutableStateOf<Pair<Analysis.Result, JsonObject>?>(null) }
    var decision by remember { mutableStateOf<Decision?>(null) }
    // #799 the route: Model (Jev) by default, On-device ML (YAMNet, offline) when picked or when the model cannot answer.
    var route by remember { mutableStateOf(SoundPrefs.route(ctx)) }
    var heard by remember { mutableStateOf<Recognition?>(null) }
    var answered by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(CalcMetrics.gutter)) {
        SoundConfig.routes().forEach { (id, label) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().selectable(selected = route == id, role = Role.RadioButton, onClick = {
                    route = id
                    SoundPrefs.set(ctx, id)
                }).testTag(SoundTags.route(id)),
            ) {
                RadioButton(selected = route == id, onClick = null)
                Text(label)
            }
        }
        Text(
            if (route == SoundConfig.ML) stringResource(R.string.sound_identify_on_device_doc) else stringResource(R.string.sound_identify_doc, SoundFlow.model(ctx)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(enabled = !busy, modifier = Modifier.testTag(SoundTags.LISTEN), onClick = {
            scope.launch {
                busy = true; error = ""; decision = null; heard = null; answered = ""
                runCatching {
                    val pcm = io { Mic.record(ctx, cfg.sampleRate, cfg.recordMs) }
                    val knobs = SoundStore.knobs(ctx)
                    val r = io { SoundFlow.analyze(pcm, cfg.sampleRate) }
                    measured = r to SoundMaths.summary(r, knobs)
                    // #799 the user's route with the fallback rule: the model's decision when it answered, else YAMNet's, saying why.
                    val id = io { SoundFlow.identifyRouted(ctx, pcm, cfg.sampleRate, r, knobs, route) }
                    answered = RecognitionRoutes.answeredBy(id.result, SoundConfig.routes())
                    if (id.decision != null) decision = id.decision else heard = id.result
                }.onFailure { error = it.message ?: it.javaClass.simpleName }
                busy = false
            }
        }) { Text(stringResource(if (busy) R.string.sound_listening else R.string.sound_identify)) }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        if (answered.isNotBlank()) Text(stringResource(R.string.sound_answered_by, answered), style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag(SoundTags.ANSWERED))
        heard?.let { h -> HeardBars(h) }
        decision?.let { d -> DecisionBars(d) }
        measured?.let { (r, s) ->
            HorizontalDivider(Modifier.padding(vertical = CalcMetrics.gap))
            Text(stringResource(R.string.sound_measured), style = MaterialTheme.typography.titleMedium)
            AnalysisView(r, s)
            val top = heard?.labels?.firstOrNull()?.let { it.label to it.p }
                ?: decision?.options(JevConfig.IDENTIFY_CLASS)?.firstOrNull()?.let { it.label to it.p }
            AskAboutResult(mode.id, detected(r, s), top?.let { "${it.first} ${Math.round(it.second * 100)}%" } ?: detected(r, s))
        }
    }
}

/** #798 what the on-device model heard: every class over the declared floor with its probability, then when. */
@Composable
internal fun HeardBars(h: Recognition) {
    if (!h.ok) {
        Text(stringResource(R.string.sound_identify_unavailable, h.error.orEmpty()), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(SoundTags.VERDICT))
        return
    }
    Column(Modifier.fillMaxWidth().testTag(SoundTags.VERDICT)) {
        if (h.labels.isEmpty()) Text(stringResource(R.string.sound_heard_nothing))
        h.labels.forEach { o ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
                Text(o.label, Modifier.weight(1f))
                LinearProgressIndicator(progress = { o.p.toFloat() }, modifier = Modifier.weight(1f).padding(vertical = CalcMetrics.gap))
                Text("${Math.round(o.p * 100)}%")
            }
        }
        if (h.segments.isNotEmpty()) Text(
            h.segments.joinToString("  ·  ") { "%.1f–%.1f s %s".format(java.util.Locale.ROOT, it.startMs / 1000.0, it.endMs / 1000.0, it.label) },
            style = MaterialTheme.typography.bodySmall,
        )
        Text(stringResource(R.string.sound_on_device_meta, h.model, h.latencyMs.toString()), style = MaterialTheme.typography.bodySmall)
    }
}

/** Every answer of a decision with every option's probability; the model never decides alone. */
@Composable
internal fun DecisionBars(d: Decision) {
    if (!d.ok) {
        Text(stringResource(R.string.sound_identify_unavailable, d.error), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(SoundTags.VERDICT))
        return
    }
    Column(Modifier.fillMaxWidth().testTag(SoundTags.VERDICT)) {
        val ids = (d.answers?.keys.orEmpty()).sortedBy { if (it == JevConfig.IDENTIFY_CLASS) 0 else 1 }
        ids.forEach { q ->
            Text(if (q == JevConfig.IDENTIFY_CLASS) stringResource(R.string.sound_class) else q, style = MaterialTheme.typography.titleSmall)
            d.options(q).take(6).forEach { o ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
                    Text(o.label, Modifier.weight(1f))
                    LinearProgressIndicator(progress = { o.p.toFloat() }, modifier = Modifier.weight(1f).padding(vertical = CalcMetrics.gap))
                    Text("${Math.round(o.p * 100)}%")
                }
            }
        }
        Text(stringResource(R.string.sound_decision_meta, d.model, d.latencyMs.toString(), d.cost?.let { "$%.6f".format(it) } ?: "—"), style = MaterialTheme.typography.bodySmall)
    }
}

