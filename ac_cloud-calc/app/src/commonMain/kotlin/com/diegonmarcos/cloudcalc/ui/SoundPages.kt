package com.diegonmarcos.cloudcalc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.audio.Generated
import com.diegonmarcos.cloudcalc.audio.Knobs
import com.diegonmarcos.cloudcalc.audio.Live
import com.diegonmarcos.cloudcalc.audio.SessionFile
import com.diegonmarcos.cloudcalc.audio.SoundDecl
import com.diegonmarcos.cloudcalc.audio.SoundMaths
import com.diegonmarcos.cloudcalc.num.fmt
import com.diegonmarcos.cloudcalc.sound.Analysis
import com.diegonmarcos.cloudcalc.sound.Generator
import com.diegonmarcos.cloudcalc.sound.Notes
import com.diegonmarcos.cloudcalc.sound.Session
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.fleetFormat
import com.diegonmarcos.fleet.platform.fleetString
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What the Sound pages need of the device: the microphone, the speaker, the knobs and the saved sessions. */
interface SoundHost {
    /** [ms] of 16-bit mono audio at [rate]. */
    suspend fun record(rate: Int, ms: Int): ShortArray

    /** Chunks of [chunk] samples until the caller is cancelled. */
    suspend fun stream(rate: Int, chunk: Int, onChunk: (ShortArray) -> Unit)

    /** [content] once the microphone may be used. */
    @Composable fun MicGate(content: @Composable () -> Unit) = content()

    /** The Chladni plate of libs:cymatics: a frequency's mode, the weighted blend of partials, and its drawing. */
    fun plateMode(hz: Double): Pair<Int, Int>
    fun plateBlend(partials: List<Pair<Double, Double>>, size: Int): FloatArray
    @Composable fun Plate(field: FloatArray, grid: Int, modifier: Modifier)

    fun knobs(): Knobs
    fun setKnobs(knobs: Knobs)

    /** Guard the volume, render [spec] and play it. */
    fun generate(spec: Generator.Spec): Generated
    fun stop()

    /** The media volume as a fraction of its maximum, null where the platform does not say. */
    fun volume(): Double?

    var live: Live?
    suspend fun sessions(): List<SessionFile>

    /** Write [session] as CSV (and WAV when audio was kept); the file names. */
    suspend fun save(session: Live): List<String>

    /** The export action of a saved file; [onNote] reports how it went. */
    @Composable fun rememberSessionExport(onNote: (String) -> Unit): (String) -> Unit

    /** #770 a result's follow-up question, where the host can ask a model. */
    @Composable fun AskAboutResult(modeId: String, calculation: String, result: String) {}
}

private fun JsonObject.number(key: String): Double? = get(key)?.takeIf { it !is JsonNull }?.jsonPrimitive?.content?.toDoubleOrNull()
private fun JsonObject.text(key: String): String = get(key)?.takeIf { it !is JsonNull }?.jsonPrimitive?.content.orEmpty()

/** The three per-device knobs every sound screen shares: calibration, tuning reference, temperature. */
@Composable
fun SoundKnobs(host: SoundHost) {
    val k = remember { host.knobs() }
    var cal by rememberSaveable { mutableStateOf(k.calibrationDb.toString()) }
    var a4 by rememberSaveable { mutableStateOf(k.a4Hz.toString()) }
    var temp by rememberSaveable { mutableStateOf(k.temperatureC.toString()) }
    fun save() {
        val n = Knobs(cal.toDoubleOrNull() ?: return, a4.toDoubleOrNull()?.takeIf { it > 0 } ?: return, temp.toDoubleOrNull()?.takeIf { it > -273.15 } ?: return)
        host.setKnobs(n)
    }
    val num = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
        OutlinedTextField(cal, { cal = it; save() }, Modifier.weight(1f).testTag(SoundTags.CALIBRATION), label = { Text(fleetString("calibration")) }, singleLine = true, keyboardOptions = num)
        OutlinedTextField(a4, { a4 = it; save() }, Modifier.weight(1f), label = { Text(fleetString("sound_a4")) }, singleLine = true, keyboardOptions = num)
        OutlinedTextField(temp, { temp = it; save() }, Modifier.weight(1f), label = { Text(fleetString("sound_temperature")) }, singleLine = true, keyboardOptions = num)
    }
}

@Composable
internal fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = CalcMetrics.hairline), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

internal fun hz(f: Double?): String = f?.let { if (it >= 1000) "%.2f kHz".fmt(it / 1000) else "%.1f Hz".fmt(it) } ?: "—"
internal fun noteText(n: Notes.Note?): String = n?.let { it.label + " %+d¢".fmt(it.cents.roundToLong()) } ?: "—"
internal fun metres(m: Double?): String = m?.let { if (it < 1) "%.1f cm".fmt(it * 100) else "%.2f m".fmt(it) } ?: "—"
internal fun db(v: Double): String = "%.1f dB".fmt(v)

// ── Wave detection ──────────────────────────────────────────────────────────────────────────

@Composable
fun SoundEventsPage(mode: Declarations.Mode, host: SoundHost) {
    val cfg = SoundDecl.config
    val scope = rememberCoroutineScope()
    var seconds by rememberSaveable { mutableStateOf((cfg.recordMs / 1000.0).toString()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<Pair<Analysis.Result, JsonObject>?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(CalcMetrics.gutter)) {
        SoundKnobs(host)
        OutlinedTextField(seconds, { seconds = it }, Modifier.fillMaxWidth(), label = { Text(fleetString("sound_listen_seconds")) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        Button(enabled = !busy, modifier = Modifier.probed(SoundTags.LISTEN), onClick = {
            val ms = ((seconds.toDoubleOrNull() ?: (cfg.recordMs / 1000.0)) * 1000).toInt().coerceIn(100, cfg.maxRecordMs)
            scope.launch {
                busy = true; error = ""
                runCatching {
                    val pcm = host.record(cfg.sampleRate, ms)
                    val r = io { SoundMaths.analyze(pcm, cfg.sampleRate) }
                    result = r to SoundMaths.summary(r, host.knobs())
                }.onFailure { error = it.message ?: it.toString() }
                busy = false
            }
        }) { Text(fleetString(if (busy) "sound_listening" else "sound_listen")) }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        result?.let { (r, s) ->
            AnalysisView(r, s)
            host.AskAboutResult(mode.id, fleetString("sound_events_calc").fleetFormat(s.number("duration_s").toString()), detected(r, s))
        }
    }
}

/** The line a result is asked about and kept as: frequency and the events' kinds. */
internal fun detected(r: Analysis.Result, s: JsonObject): String =
    if (r.events.isEmpty()) "no events (${db(r.levelDb)})"
    else hz(s.number("frequency_hz")) + ", " + r.events.groupingBy { it.kind }.eachCount().entries.joinToString { "${it.value} ${it.key}" }

@Composable
internal fun AnalysisView(r: Analysis.Result, s: JsonObject) {
    Column(Modifier.fillMaxWidth().testTag(CalcTags.RESULT)) {
        Fact(fleetString("sound_level"), db(s.number("level_db") ?: Double.NaN))
        Fact(fleetString("sound_frequency"), hz(s.number("frequency_hz")) + "  " + s.text("note"))
        Fact(fleetString("sound_dominant"), hz(r.peakHz))
        Fact(fleetString("sound_wavelength"), metres(s.number("wavelength_m")))
        Fact(fleetString("sound_onsets"), r.onsets.size.toString())
        Fact(fleetString("sound_periodic"), r.periodicity.periodS?.let { "%.3f s (%.2f Hz)".fmt(it, 1 / it) } ?: fleetString("sound_not_periodic"))
        HorizontalDivider(Modifier.padding(vertical = CalcMetrics.gap))
        if (r.events.isEmpty()) Text(fleetString("sound_no_events"))
        r.events.forEachIndexed { i, e ->
            Text("${i + 1}. ${e.kind}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag(SoundTags.event(i)))
            Fact(fleetString("sound_start_duration"), "%.3f s · %.0f ms".fmt(e.start, e.duration * 1000))
            Fact(fleetString("sound_fundamental"), hz(e.f0) + "  " + noteText(e.f0?.let { Notes.of(it, SoundDecl.config.a4Hz) }))
            Fact(fleetString("sound_bandwidth"), hz(e.bandwidth) + " · " + fleetString("sound_noisiness").fleetFormat("%.2f".fmt(e.flatness)))
            Fact(fleetString("sound_envelope"), fleetString("sound_attack_decay").fleetFormat("%.0f".fmt(e.attackMs), "%.0f".fmt(e.decayMs)))
            if (e.harmonicsDb.size > 1) Fact(fleetString("sound_harmonics"), e.harmonicsDb.drop(1).joinToString(" ") { "%.0f".fmt(it) } + " dB")
            Sparkline(e.envelope)
        }
    }
}

@Composable
private fun Sparkline(values: List<Double>, floorDb: Double = SoundMaths.FLOOR_DB) {
    val colour = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(CalcMetrics.keyHeight)) {
        if (values.size < 2) return@Canvas
        val p = Path()
        values.forEachIndexed { i, v ->
            val x = i * size.width / (values.size - 1)
            val y = size.height * (1 - ((v - floorDb) / -floorDb).coerceIn(0.0, 1.0).toFloat())
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        drawPath(p, colour, style = Stroke(CalcMetrics.stroke.toPx()))
    }
}

// ── History: waterfall + graphs, save and export ────────────────────────────────────────────

@Composable
fun SoundHistoryPage(@Suppress("UNUSED_PARAMETER") mode: Declarations.Mode, host: SoundHost) {
    val cfg = SoundDecl.config
    val h = cfg.history
    var running by remember { mutableStateOf(host.live?.running == true) }
    var tick by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var sessions by remember { mutableStateOf(emptyList<SessionFile>()) }
    val export = host.rememberSessionExport { note = it }
    val scope = rememberCoroutineScope()
    val savedText = fleetString("sound_saved")
    // a store the device cannot open is said on the page, never left to end the app
    LaunchedEffect(Unit) { runCatching { sessions = host.sessions() }.onFailure { note = it.message ?: it.toString() } }

    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val live = Live(cfg.sampleRate, h.maxSamples, cfg.sampleRate * h.maxWavSeconds, h.rows, h.bands)
        host.live = live
        live.running = true
        val n = max(256, cfg.sampleRate * h.refreshMs / 1000).takeHighestOneBit()
        // Leaving the tab cancels this effect: the session is kept (host.live) but stops.
        try {
            error = withContext(Dispatchers.Default) {
                try {
                    host.stream(cfg.sampleRate, n) { pcm ->
                        live.keep(pcm)
                        val r = SoundMaths.reading(pcm, cfg.sampleRate, cfg, host.knobs())
                        val t = (FleetClock.nowMs() - live.startedAt) / 1000.0
                        live.add(Session.Sample(t, r.levelDb, r.aDb, r.cDb, r.dominantHz, r.f0, r.note?.label, r.wavelengthM))
                        live.spectrogram.push(Session.logBands(r.spectrumDb, cfg.sampleRate, h.bands, h.fminHz))
                        tick++
                    }
                    ""
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e.message.orEmpty()
                }
            }
        } finally {
            live.running = false
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(CalcMetrics.gutter)) {
        SoundKnobs(host)
        Row(horizontalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
            Button(onClick = { running = !running }, modifier = Modifier.probed(SoundTags.RUN)) { Text(fleetString(if (running) "sound_stop" else "sound_start")) }
            OutlinedButton(enabled = !running && host.live != null, onClick = {
                val live = host.live ?: return@OutlinedButton
                scope.launch {
                    note = runCatching { savedText.fleetFormat(host.save(live).joinToString()) }.getOrElse { it.message ?: it.toString() }
                    runCatching { sessions = host.sessions() }.onFailure { note = it.message ?: it.toString() }
                }
            }) { Text(fleetString("sound_save")) }
        }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall)
        val live = host.live
        val samples = remember(tick, live) { live?.snapshot().orEmpty() }
        samples.lastOrNull()?.let { s ->
            Fact(fleetString("sound_level"), db(s.levelDb) + " · " + db(s.aDb) + "(A) · " + db(s.cDb) + "(C)")
            Fact(fleetString("sound_frequency"), hz(s.f0 ?: s.peakHz) + "  " + (s.note ?: ""))
            Fact(fleetString("sound_wavelength"), metres(s.wavelengthM))
        }
        if (live != null) Waterfall(live, tick)
        Text(fleetString("sound_graph_level"), style = MaterialTheme.typography.labelLarge)
        Graph(samples.map { it.t to it.levelDb }, log = false)
        Text(fleetString("sound_graph_frequency"), style = MaterialTheme.typography.labelLarge)
        Graph(samples.map { it.t to (it.f0 ?: it.peakHz) }, log = true)
        Text(fleetString("sound_graph_wavelength"), style = MaterialTheme.typography.labelLarge)
        Graph(samples.mapNotNull { s -> s.wavelengthM?.let { s.t to it } }, log = true)
        HorizontalDivider(Modifier.padding(vertical = CalcMetrics.gap))
        Text(fleetString("sound_sessions"), style = MaterialTheme.typography.titleMedium)
        if (sessions.isEmpty()) Text(fleetString("sound_no_sessions"), style = MaterialTheme.typography.bodySmall)
        sessions.forEach { f ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${f.name} · ${f.bytes / 1024} KiB", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { export(f.name) }) { Text(fleetString("sound_export")) }
            }
        }
    }
}

@Composable
private fun Waterfall(live: Live, tick: Int) {
    val scheme = MaterialTheme.colorScheme
    val quiet = scheme.background.toArgb()
    val px = remember(tick) { live.spectrogram.pixels(quiet, scheme.primary.toArgb(), scheme.onBackground.toArgb(), SoundMaths.FLOOR_DB) }
    val rows = live.spectrogram.rows
    val bands = live.spectrogram.bands
    Canvas(Modifier.fillMaxWidth().height(CalcMetrics.spectrumHeight).testTag(SoundTags.WATERFALL)) {
        val w = size.width / bands
        val h = size.height / rows
        drawRect(Color(quiet))
        // only the cells that differ from the quiet ground are drawn
        px.forEachIndexed { i, c -> if (c != quiet) drawRect(Color(c), Offset((i % bands) * w, (i / bands) * h), Size(w + 1f, h + 1f)) }
    }
}

/** A polyline of (t, y) over its own range; [log] plots y on a log axis (frequency, wavelength). */
@Composable
private fun Graph(points: List<Pair<Double, Double>>, log: Boolean) {
    val colour = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outline
    Canvas(Modifier.fillMaxWidth().height(CalcMetrics.keyHeight * 2)) {
        drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height))
        val pts = points.filter { !it.second.isNaN() && (!log || it.second > 0) }
        if (pts.size < 2) return@Canvas
        fun y(v: Double) = if (log) ln(v) else v
        val t0 = pts.first().first; val t1 = pts.last().first
        val lo = pts.minOf { y(it.second) }; val hi = pts.maxOf { y(it.second) }
        val span = if (hi > lo) hi - lo else 1.0
        val p = Path()
        pts.forEachIndexed { i, (t, v) ->
            val x = if (t1 > t0) ((t - t0) / (t1 - t0)).toFloat() * size.width else 0f
            val yy = size.height * (1 - ((y(v) - lo) / span).toFloat())
            if (i == 0) p.moveTo(x, yy) else p.lineTo(x, yy)
        }
        drawPath(p, colour, style = Stroke(CalcMetrics.stroke.toPx()))
    }
}

// ── Generator ───────────────────────────────────────────────────────────────────────────────

@Composable
fun SoundGeneratorPage(@Suppress("UNUSED_PARAMETER") mode: Declarations.Mode, host: SoundHost) {
    val cfg = SoundDecl.config
    val d = cfg.generatorDefaults
    val scope = rememberCoroutineScope()
    var kind by rememberSaveable { mutableStateOf(d.kind) }
    var wave by rememberSaveable { mutableStateOf(d.wave) }
    var colour by rememberSaveable { mutableStateOf(Generator.COLOURS.first()) }
    var f1 by rememberSaveable { mutableStateOf(d.f1.toString()) }
    var f2 by rememberSaveable { mutableStateOf(d.f2.toString()) }
    var amp by rememberSaveable { mutableStateOf(d.amplitude.toString()) }
    var ms by rememberSaveable { mutableStateOf(d.ms.toString()) }
    var logSweep by rememberSaveable { mutableStateOf(d.logSweep) }
    var last by remember { mutableStateOf<Generated?>(null) }
    var error by remember { mutableStateOf("") }
    val num = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(CalcMetrics.gutter)) {
        Chips(Generator.KINDS, kind) { kind = it }
        if (kind != Generator.NOISE) Chips(Generator.WAVES, wave) { wave = it } else Chips(Generator.COLOURS, colour) { colour = it }
        if (kind != Generator.NOISE) OutlinedTextField(f1, { f1 = it }, Modifier.fillMaxWidth().testTag(SoundTags.F1), label = { Text(fleetString("sound_f1")) }, singleLine = true, keyboardOptions = num)
        val second = when (kind) { Generator.SWEEP -> "sound_f_end"; Generator.DUAL -> "sound_f_second"; Generator.BEATS -> "sound_f_beat"; else -> null }
        if (second != null) OutlinedTextField(f2, { f2 = it }, Modifier.fillMaxWidth(), label = { Text(fleetString(second)) }, singleLine = true, keyboardOptions = num)
        if (kind == Generator.SWEEP) Row(horizontalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
            Switch(checked = logSweep, onCheckedChange = { logSweep = it }); Text(fleetString("sound_log_sweep"))
        }
        OutlinedTextField(amp, { amp = it }, Modifier.fillMaxWidth(), label = { Text(fleetString("sound_amplitude").fleetFormat("%.2f".fmt(cfg.limits.maxAmplitude))) }, singleLine = true, keyboardOptions = num)
        OutlinedTextField(ms, { ms = it }, Modifier.fillMaxWidth(), label = { Text(fleetString("sound_duration_ms")) }, singleLine = true, keyboardOptions = num)
        Row(horizontalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
            Button(modifier = Modifier.probed(SoundTags.PLAY), onClick = {
                val spec = Generator.Spec(kind, wave, f1.toDoubleOrNull() ?: d.f1, f2.toDoubleOrNull() ?: d.f2, amp.toDoubleOrNull() ?: d.amplitude, ms.toIntOrNull() ?: d.ms, colour, logSweep)
                scope.launch {
                    error = ""
                    runCatching { last = io { host.generate(spec) } }.onFailure { error = it.message ?: it.toString() }
                }
            }) { Text(fleetString("sound_play")) }
            OutlinedButton(onClick = { host.stop() }) { Text(fleetString("sound_stop")) }
        }
        val volume = host.volume()
        val limits = arrayOf("%.2f".fmt(cfg.limits.maxAmplitude), (cfg.limits.loudVolume * 100).roundToInt().toString(), "%.2f".fmt(cfg.limits.loudAmplitude))
        Text(
            if (volume == null) fleetString("sound_volume_unread").fleetFormat(*limits) else fleetString("sound_volume_guard").fleetFormat((volume * 100).roundToInt().toString(), *limits),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        last?.let { g ->
            g.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(SoundTags.GUARD_NOTE)) }
            Text(fleetString("sound_played").fleetFormat(g.spec.kind, g.spec.wave, hz(g.spec.f1), "%.2f".fmt(g.spec.amplitude), g.spec.ms.toString()), modifier = Modifier.testTag(CalcTags.RESULT))
            Scope(g.pcm, g.sampleRate / 50)
        }
    }
}

@Composable
private fun Chips(options: List<String>, selected: String, onPick: (String) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(CalcMetrics.gap)) {
        items(options) { o -> FilterChip(selected = o == selected, onClick = { onPick(o) }, label = { Text(o) }, modifier = Modifier.testTag(SoundTags.chip(o))) }
    }
}

/** An oscilloscope trace of the first [count] samples. */
@Composable
internal fun Scope(pcm: ShortArray, count: Int, colour: Color = MaterialTheme.colorScheme.primary) {
    Canvas(Modifier.fillMaxWidth().height(CalcMetrics.keyHeight * 2).testTag(SoundTags.SCOPE)) {
        val n = minOf(count, pcm.size)
        if (n < 2) return@Canvas
        val p = Path()
        for (i in 0 until n) {
            val x = i * size.width / (n - 1)
            val y = size.height / 2 * (1 - pcm[i] / 32768f)
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        drawPath(p, colour, style = Stroke(CalcMetrics.hairline.toPx()))
    }
}

/** The tags the Robolectric suites drive the Sound screens by. */
object SoundTags {
    const val LISTEN = "sound_listen"
    const val RUN = "sound_run"
    const val PLAY = "sound_play"
    const val F1 = "sound_f1"
    const val CALIBRATION = "sound_calibration"
    const val WATERFALL = "sound_waterfall"
    const val SCOPE = "sound_scope"
    const val VERDICT = "sound_verdict"
    const val ANSWERED = "sound_answered"
    const val GUARD_NOTE = "sound_guard_note"
    fun route(id: String) = "sound_route_$id"
    fun event(i: Int) = "sound_event_$i"
    fun chip(id: String) = "sound_chip_$id"
}
