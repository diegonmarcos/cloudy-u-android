package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * The live half, shared by the five pages so one open costs one read: `docker ps` and disk per mesh VM (the same per-VM
 * c3-infra-api routes the Home down list and the Infra pages use) and the declared workflow's runs. Every failure is kept as a
 * note and the page says it; nothing absent is drawn as a zero.
 */
class TopologyLiveState {
    var live by mutableStateOf(TopologyModel.Live())
    private var loadedAt = 0L

    suspend fun refresh(slice: FleetModel.Slice, src: FleetLive, runs: suspend () -> Pair<List<TopologyModel.Run>, String?>, force: Boolean = false) {
        if (!force && com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs() - loadedAt < TTL_MS && live.deployed.isNotEmpty()) return
        coroutineScope {
            val vms = slice.vms.filter { it.wgIp != null }
            val dep = vms.map { v -> async { v to src.get("/health/deployed/${v.id}") } }
            val disk = vms.map { v -> async { v to src.get("/health/tier3/${v.id}") } }
            val runsJob = async { runs() }
            val deployed = dep.awaitAll().associate { (v, r) ->
                v.alias to when (r) {
                    is FleetLive.Result.Body -> TopologyModel.parseDeployed(v.id, r.text)
                    is FleetLive.Result.Failed -> TopologyModel.Deployed.Blind(r.why)
                }
            }
            val disks = mutableMapOf<String, FleetModel.DiskUsage>()
            disk.awaitAll().forEach { (_, r) -> if (r is FleetLive.Result.Body) disks.putAll(FleetModel.parseDisks(r.text)) }
            val (r, note) = runsJob.await()
            live = TopologyModel.Live(deployed, disks, r, note)
        }
        loadedAt = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
    }

    companion object {
        private const val TTL_MS = 60_000L
        val shared = TopologyLiveState()
    }
}
