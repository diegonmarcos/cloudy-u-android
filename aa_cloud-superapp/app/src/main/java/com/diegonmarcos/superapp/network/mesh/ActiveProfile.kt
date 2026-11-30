package com.diegonmarcos.superapp.network.mesh

import com.diegonmarcos.superapp.network.WireGuardProfiles

/**
 * #1996 Which listed profile is the tunnel that is RUNNING right now.
 *
 * Derived from the engine's live state, never from "the last profile tapped": [up] is the backend's own
 * answer (GoBackend/AidlBackend getState of the one tunnel), [runningName] is the name that tunnel runs
 * under, and [appliedName] is the config name the app applied. The applied name is only used to read the
 * running tunnel's full name back (the engine name is cut to 15 characters, so `wg-cloudflare-warp` runs as
 * `wg-cloudflare-w`); when the two disagree the running name wins. A tunnel that is down marks nothing.
 */
object ActiveProfile {
    sealed interface Result {
        /** No tunnel is up: nothing is active. [applied] is the last applied config name, for context only. */
        data class Down(val applied: String) : Result
        /** The running tunnel is listed profile [id]; [configName] is the config name it runs. */
        data class Match(val id: String, val configName: String) : Result
        /** The running tunnel [configName] maps to no listed profile. */
        data class Unlisted(val configName: String) : Result
    }

    private fun base(n: String) = n.substringAfterLast('/').removeSuffix(".conf")

    /** The config names a listed profile can run under: its stored file name and its `wg-<id>` tunnel name. */
    fun namesOf(p: WireGuardProfiles.Profile): List<String> = listOf("config-${p.id}", "wg-${p.id}")

    private fun matches(p: WireGuardProfiles.Profile, name: String) =
        namesOf(p).any { it == name || it.take(15) == name }

    fun resolve(up: Boolean, runningName: String, appliedName: String, profiles: List<WireGuardProfiles.Profile>): Result {
        val applied = base(appliedName)
        if (!up) return Result.Down(applied)
        val running = base(runningName)
        val name = if (applied.isNotBlank() && (running.isBlank() || applied.take(15) == running.take(15))) applied else running
        val hit = profiles.firstOrNull { matches(it, name) }
        return if (hit != null) Result.Match(hit.id, name) else Result.Unlisted(name.ifBlank { "?" })
    }

    /** The live result for [s] (null before the first poll). */
    fun of(s: MeshSnapshot?, profiles: List<WireGuardProfiles.Profile> = WireGuardProfiles.all): Result =
        resolve(s?.up == true, s?.runningTunnel.orEmpty(), s?.cfg?.activeProfile.orEmpty(), profiles)

    /** [profiles] with the active one first (stable otherwise). */
    fun pinned(profiles: List<WireGuardProfiles.Profile>, r: Result): List<WireGuardProfiles.Profile> =
        if (r is Result.Match) profiles.sortedBy { if (it.id == r.id) 0 else 1 } else profiles
}
