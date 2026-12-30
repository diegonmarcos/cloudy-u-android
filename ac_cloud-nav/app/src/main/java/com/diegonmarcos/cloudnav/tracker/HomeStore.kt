package com.diegonmarcos.cloudnav.tracker

import android.content.Context

/** The owner's home-city override, kept in the app's own preferences. Blank = detect. */
class HomeStore(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("tracker_home", Context.MODE_PRIVATE)
    fun get(): String? = sp.getString("city", null)?.trim()?.takeIf { it.isNotEmpty() }
    fun set(city: String?) { sp.edit().putString("city", city?.trim()?.takeIf { it.isNotEmpty() }).apply() }
}
