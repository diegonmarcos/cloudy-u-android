package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetContext

/** #1786 what the CB Homepage's live sources answered: the merged curves (null = none answered) and why not, when they did not. */
data class SovLive(val curves: SovCurves?, val why: String)

/**
 * #1786 asks the live sources of the CB Homepage boxes (data/cb-indicators.json `live`, the FinTerm API sovereign curves): the declared fleet source's
 * mesh base (data/sources.json `fleet_endpoint`, baked FLEET_MESH_B64) and its health path, exactly like the other finterm-api calls (/v1/curves/...,
 * the sovereign returns): no key, WireGuard is the auth. Asked once per process (again after a minute while nothing answered); never throws.
 */
object SovCurvesStore {
    private val served = platformCache<Unit, SovLive>()
    private val askedAt = platformCache<Unit, Long>()
    private val last = platformCache<Unit, SovLive>()

    /** Blocking: call off the main thread. [notMesh] / [noAnswer] are the declared words of the two failures. */
    suspend fun load(ctx: FleetContext, decl: CbDecl, indicators: List<String>, notMesh: String, noAnswer: String): SovLive {
        served[Unit]?.let { return it }
        val now = FleetClock.nowMs()
        if (now - (askedAt[Unit] ?: 0L) < 60_000L) return last[Unit] ?: SovLive(null, "")
        askedAt[Unit] = now
        val rules = SovCurvesApi.liveRules(decl, indicators)
        if (rules.isEmpty()) return SovLive(null, "").also { last[Unit] = it }
        val fleet = runCatching { AssetData.sources(ctx) }.getOrDefault(emptyList())
        var why = ""
        val got = rules.map { it.src }.distinct().mapNotNull { id ->
            val src = decl.sources[id] ?: return@mapNotNull null
            val primary = fleet.firstOrNull { it.id == src.fleetSource }
            val base = primary?.let { Decl.fleetMesh[it.fleetEndpoint] }.orEmpty()
            if (primary == null || base.isEmpty()) { why = notMesh; return@mapNotNull null }
            runCatching {
                val mesh = platformMeshHttp(connectMs = 4_000, readMs = 20_000, hosts = Decl.fleetMesh.values.map { Mesh.hostOf(it) }.toSet())
                if (!Mesh.reachable(mesh, base, primary.paths["health"].orEmpty())) { why = notMesh; null }
                else SovCurvesApi.parse(mesh.get(base.trimEnd('/') + SovCurvesApi.path(src, rules))).also { if (it == null) why = noAnswer }
            }.getOrElse { why = noAnswer; null }
        }
        val merged = merge(got)
        val r = SovLive(merged, if (merged == null) why.ifEmpty { noAnswer } else "")
        last[Unit] = r
        if (merged != null) served[Unit] = r
        return r
    }

    /** The answers of the live sources as one set of curves; null when none answered. */
    internal fun merge(got: List<SovCurves>): SovCurves? = if (got.isEmpty()) null else got.reduce { a, b ->
        SovCurves(a.asOf.ifEmpty { b.asOf }, a.generatedAt.ifEmpty { b.generatedAt }, (a.tenors + b.tenors).distinct(), a.curves + b.curves, a.unavailable + b.unavailable, a.meta + b.meta)
    }
}
