package com.diegonmarcos.cloudcalc.ui

import android.content.Context
import androidx.compose.ui.graphics.Color
import com.diegonmarcos.fleet.platform.FleetResources

/** [PadPalette] over a bare Context's res/values/colors.xml (the pad's contrast tests read it outside a composition). */
fun PadPalette.Companion.of(ctx: Context, dark: Boolean): PadPalette = of(object : FleetResources {
    override fun string(name: String): String? = null
    override fun color(name: String): Color? =
        ctx.resources.getIdentifier(name, "color", ctx.packageName).takeIf { it != 0 }?.let { Color(ctx.getColor(it)) }
}, dark)
