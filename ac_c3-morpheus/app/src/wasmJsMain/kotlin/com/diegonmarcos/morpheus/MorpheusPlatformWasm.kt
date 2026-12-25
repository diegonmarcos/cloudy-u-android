package com.diegonmarcos.morpheus

import android.content.Context
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.superapp.bottomnav.BottomNavCollapse

/** #2294 the browser twins: no Cloud Account provider and no SuperApp on a page; the web view is an iframe of the same page. */
internal fun platformProbeRegistry(ctx: Context): String? = null

internal fun platformOpenFleetPanel(ctx: Context): (() -> Unit)? = null

internal fun platformMorpheusHost(ctx: Context, state: MorpheusState, collapse: BottomNavCollapse, surfaceArgb: Int): WebHost = object : WebHost {
    override val url: String? get() = state.load.url
    override val html: String? get() = state.load.html
    override fun create(context: Any): Any = error("a browser builds no Android view")
}
