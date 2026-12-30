package com.diegonmarcos.cloudcalc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.audio.SoundDecl
import com.diegonmarcos.cloudcalc.audio.SoundMaths
import com.diegonmarcos.cloudcalc.num.fmt
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.fleetString
import kotlin.math.log10
import kotlin.math.pow
import kotlinx.coroutines.CancellationException
import com.diegonmarcos.cloudcalc.sound.CymaticsMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * The sound meter and oscilloscope (#767, #772): waveform, log spectrum, level in dB (calibrated)
 * with A and C weighting, sample peak, the dominant frequency, the fundamental with its note and
 * cents, and its wavelength at the declared temperature. The host asks for the microphone.
 */
@Composable
fun MeterPage(mode: Declarations.Mode, host: SoundHost) {
    val meter = mode.meter ?: return
    val cfg = SoundDecl.config
    var reading by remember { mutableStateOf<SoundMaths.Reading?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(meter) {
        error = withContext(Dispatchers.Default) {
            try {
                var last = 0L
                host.stream(cfg.sampleRate, meter.fftSize) { pcm ->
                    val now = FleetClock.nowMs()
                    if (now - last >= meter.refreshMs) {
                        last = now
                        reading = SoundMaths.reading(pcm, cfg.sampleRate, cfg, host.knobs())
                    }
                }
                ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.message.orEmpty()
            }
        }
    }
    val r = reading
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(CalcMetrics.gutter)) {
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        Text(if (r == null) "—" else db(r.levelDb), style = MaterialTheme.typography.displayMedium, modifier = Modifier.probed(CalcTags.RESULT))
        if (r != null) {
            if (meter.aWeighting) Text("${db(r.aDb)}(A) · ${db(r.cDb)}(C)", style = MaterialTheme.typography.headlineSmall)
            Fact(fleetString("sound_peak"), "%.1f dBFS".fmt(r.peakDb))
            Fact(fleetString("sound_dominant"), hz(r.dominantHz))
            Fact(fleetString("sound_fundamental"), hz(r.f0) + "  " + noteText(r.note))
            Fact(fleetString("sound_wavelength"), metres(r.wavelengthM))
            // #770 a reading is a result too: score it (asked about the level at the moment of asking).
            host.AskAboutResult(mode.id, mode.label, db(r.levelDb) + if (meter.aWeighting) ", ${db(r.aDb)}(A)" else "")
            Scope(r.pcm, r.pcm.size / 4)
        }
        Text(fleetString("meter_relative"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SoundKnobs(host)
        val bar = MaterialTheme.colorScheme.primary
        Canvas(Modifier.fillMaxWidth().height(CalcMetrics.spectrumHeight)) {
            val s = r?.spectrumDb ?: return@Canvas
            val floor = SoundMaths.FLOOR_DB
            // Log-spaced columns, one per pixel step: a linear axis spends 90% of the width above 2 kHz.
            val cols = max(1, (size.width / CalcMetrics.stroke.toPx()).toInt())
            val lo = log10(20.0); val hi = log10(cfg.sampleRate / 2.0)
            for (c in 0 until cols) {
                val f = 10.0.pow(lo + (hi - lo) * c / cols)
                val k = (f * s.size * 2 / cfg.sampleRate).toInt().coerceIn(1, s.size - 1)
                val h = ((s[k] - floor) / -floor).coerceIn(0.0, 1.0).toFloat() * size.height
                val x = c * size.width / cols
                drawLine(bar, Offset(x, size.height), Offset(x, size.height - h), strokeWidth = CalcMetrics.stroke.toPx())
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("20 Hz", style = MaterialTheme.typography.labelSmall)
            Text("%.0f kHz".fmt(cfg.sampleRate / 2000.0), style = MaterialTheme.typography.labelSmall)
        }
        // #1892 below the frequency graphic: the Cymatics figure of the live spectrum (the plate Cloud Canvas Play draws)
        MeterCymatics(r, cfg.sampleRate, host)
    }
}

/**
 * #1892 the Cymatics figure of the meter: the dominant frequency and the strongest partials of the live spectrum pick the plate's modes,
 * the level its amplitude (CymaticsMap, shared plate math and drawing in libs:cymatics), eased between readings so it
 * does not flicker. Silence is a flat plate.
 */
@Composable
private fun MeterCymatics(r: SoundMaths.Reading?, sampleRate: Int, host: SoundHost) {
    val grid = 64
    val smoother = remember { CymaticsMap.Smoother() }
    var drive by remember { mutableStateOf(CymaticsMap.SILENT) }
    var field by remember { mutableStateOf(FloatArray(0)) }
    LaunchedEffect(r) {
        val d = smoother.update(if (r == null) CymaticsMap.SILENT else CymaticsMap.drive(r.spectrumDb, sampleRate, r.levelDb))
        field = withContext(Dispatchers.Default) { CymaticsMap.field(d, grid, host::plateBlend) }
        drive = d
    }
    Text(fleetString("meter_cymatics"), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = CalcMetrics.gutter))
    Box(Modifier.fillMaxWidth().testTag(CalcTags.METER_CYMATICS), contentAlignment = Alignment.Center) {
        host.Plate(field, grid, Modifier.height(CalcMetrics.spectrumHeight * 2).aspectRatio(1f))
    }
    val lead = drive.partials.firstOrNull()
    Text(
        if (lead == null) fleetString("meter_cymatics_silent")
        else drive.partials.zip(drive.partials.map { host.plateMode(it.first) }).joinToString("  ·  ") { (p, m) -> "%.0f Hz → %d,%d".fmt(p.first, m.first, m.second) },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
