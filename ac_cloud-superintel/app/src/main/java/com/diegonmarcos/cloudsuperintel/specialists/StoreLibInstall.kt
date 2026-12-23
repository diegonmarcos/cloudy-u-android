package com.diegonmarcos.cloudsuperintel.specialists

import android.content.Context
import com.diegonmarcos.cloudsuperintel.Specialists
import com.diegonmarcos.superapp.appstore.FleetInstall
import com.diegonmarcos.superapp.updater.Fleet

/**
 * #2217 A3 the Store's lib APKs on Models > Specialists Lite / Tiny (the two real ones today: lib-ml-l-image-mlkit and
 * lib-ml-l-sound-yamnet) are installed and updated through libs:appstore's ONE per-app path, [FleetInstall.run]: the
 * Store's own download (release, then GHCR), sha256 verification and one PackageInstaller session (libs:updater
 * UpdateInstaller), exactly as Cloud Store's Install / Update and the SuperApp's long-press Update. Nothing here
 * downloads or installs by itself, and no APK is ever handed to Android through an intent (apk-intent guard scope).
 *
 * The fleet rows are the catalogue libs:appstore bakes (its BuildConfig.CONSTELLATION_FLEET_B64, from
 * aa_cloud-superapp/data/constellation-fleet.json), the same declaration the page's rows come from.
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

    /** Install or update [r] through [FleetInstall.run]. "" when it went through (or the person cancelled), else the reason. */
    fun run(ctx: Context, r: Specialists.Row): String {
        val a = app(r.id) ?: return "${r.id} is not in this build's fleet catalogue"
        return FleetInstall.run(ctx.applicationContext, a).orEmpty()
    }
}
