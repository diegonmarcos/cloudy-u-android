package com.diegonmarcos.cloudcalc.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.R
import com.diegonmarcos.cloudcalc.measure.Sensors
import com.diegonmarcos.cloudcalc.sensors.SensorDecl
import com.diegonmarcos.cloudcalc.sensors.SensorHub
import com.diegonmarcos.superapp.perms.PermsChip
import com.diegonmarcos.superapp.perms.PermsLink
import com.diegonmarcos.superapp.perms.PermsNeeds
import com.diegonmarcos.superapp.perms.rememberPermsResumes
import java.text.DateFormat
import java.util.Date

/** The APK's [SensorHost]: SensorHub over the phone, grants made in Configs > Perms. */
internal class AndroidSensorHost(private val ctx: Context) : SensorHost {
    override val catalog: Sensors.Catalog get() = SensorDecl.catalog

    override fun present(d: Sensors.Decl): Boolean = SensorHub.present(ctx, d)

    // #1515 a grant is made in Configs > Perms; the screen re-reads it each time it resumes.
    @Composable
    override fun rememberGrants(): (Sensors.Decl) -> Boolean {
        val resumes = rememberPermsResumes()
        return { d -> resumes >= 0 && SensorHub.granted(ctx, d) }
    }

    override fun allow(d: Sensors.Decl) {
        PermsLink.open(ctx, "sensors", PermsNeeds.idsFor(ctx, listOf(SensorHub.permissionOf(d.permission))))
    }

    override val allowText: String get() = PermsChip.TEXT

    override fun listen(d: Sensors.Decl, onValues: (DoubleArray) -> Unit): () -> Unit = SensorHub.listen(ctx, d, onValues)

    override fun all(): List<DeviceSensor> = SensorHub.all(ctx).map { s ->
        val details = ctx.getString(R.string.sensor_all_props, s.vendor, s.stringType, "%.4g".format(s.maximumRange), "%.4g".format(s.resolution), "%.3g".format(s.power))
        DeviceSensor("${s.type}/${s.name}/${s.id}", s.name, s.type, details)
    }

    override fun timeText(): String = DateFormat.getTimeInstance().format(Date())
}

@Composable
private fun rememberSensorHost(): SensorHost {
    val ctx = LocalContext.current
    return remember { AndroidSensorHost(ctx) }
}

@Composable
fun SensorGroupMode(mode: Declarations.Mode) = SensorGroupPage(mode, rememberSensorHost())

@Composable
fun SensorAllMode(@Suppress("UNUSED_PARAMETER") mode: Declarations.Mode) = SensorAllPage(rememberSensorHost())

@Composable
fun SensorCompassMode(mode: Declarations.Mode) = SensorCompassPage(mode, rememberSensorHost())

@Composable
fun SensorSeismoMode(mode: Declarations.Mode) = SensorSeismoPage(mode, rememberSensorHost())

@Composable
fun SensorMetalMode(mode: Declarations.Mode) = SensorMetalPage(mode, rememberSensorHost())

@Composable
fun RulerMode(mode: Declarations.Mode) = RulerPage(mode, LocalContext.current.resources.displayMetrics.ydpi.toDouble(), stringResource(R.string.ruler_hint))

@Composable
fun ProtractorMode(@Suppress("UNUSED_PARAMETER") mode: Declarations.Mode) = ProtractorPage()
