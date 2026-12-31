package com.diegonmarcos.cloudme.health

import android.content.Context

/** The one place the user data touches disk. */
object HealthUserStore {
    /** Declared in ab_cloud-libs-shared/libs/fleetconfig-model/src/main/assets/fleet-config.json (config, migrates). */
    const val PREFS = "health_user"
    private const val KEY = "data"

    fun load(ctx: Context): HealthUserData = HealthUserData.fromJson(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

    fun save(ctx: Context, d: HealthUserData) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, d.toJson()).apply()
    }
}
