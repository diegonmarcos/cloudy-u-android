package com.diegonmarcos.fleet.platform

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

@Composable
internal actual fun platformFleetResources(): FleetResources {
    val context = LocalContext.current
    return remember(context) { AndroidFleetResources(context) }
}

@SuppressLint("DiscouragedApi")
private class AndroidFleetResources(private val context: Context) : FleetResources {
    // #2355 any string or colour of the host app, by name: a host that shrinks resources keeps them all (res/raw keep rule).
    // shrink-keep: @string/* @color/*
    private fun id(name: String, type: String) = context.resources.getIdentifier(name, type, context.packageName)
    override fun string(name: String): String? = id(name, "string").takeIf { it != 0 }?.let { context.getString(it) }
    override fun color(name: String): Color? = id(name, "color").takeIf { it != 0 }?.let { Color(context.getColor(it)) }
}

/** java.time on Android carries the zone database. */
internal actual fun platformZoneData() {}
