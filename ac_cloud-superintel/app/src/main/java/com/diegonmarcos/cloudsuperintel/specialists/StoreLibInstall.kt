package com.diegonmarcos.cloudsuperintel.specialists

import android.content.Context
import com.diegonmarcos.cloudsuperintel.Specialists
import com.diegonmarcos.superapp.updater.Fleet

/**
 * #2217 A3 the fleet rows of the lib APKs on Models > Specialists (the catalogue libs:appstore bakes, from
 * aa_cloud-superapp/data/constellation-fleet.json) and the check for a newer release. Installing is [MlLibs].
 * Blocking calls: run off the main thread.
 */
object StoreLibInstall {
    fun fleet(): List<Fleet.App> = Fleet.parse(com.diegonmarcos.superapp.appstore.BuildConfig.CONSTELLATION_FLEET_B64)

    /** The fleet row of a Store-group row (by its id), or null when this build's catalogue has none. */
    fun app(id: String, fleet: List<Fleet.App> = fleet()): Fleet.App? = fleet.firstOrNull { it.id == id }

    /**
     * The installed Store rows whose fleet release is newer than the phone's copy ([Fleet.status] UpdateAvailable,
     * the check Cloud Store's Update runs). A row whose check fails is left out: no Update is offered on a guess.
     */
    fun updates(ctx: Context, rows: List<Specialists.Row>): Set<String> {
        val fleet = fleet()
        return rows.filter { it.source == "store" && it.installable && it.state == Specialists.State.INSTALLED }
            .mapNotNull { r ->
                val a = app(r.id, fleet) ?: return@mapNotNull null
                r.id.takeIf { runCatching { Fleet.status(ctx, a) is Fleet.State.UpdateAvailable }.getOrDefault(false) }
            }.toSet()
    }
}
