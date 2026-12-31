package com.diegonmarcos.clouddrive.runtime

import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetRoute

/**
 * #2490 the lists a host that does not bake them reads at runtime (the public web page: connections, remotes and the repository registry),
 * over the declared https leg of build.json::web.runtime, with the fleet sign-in the host already holds. Nothing here signs anyone in:
 * without a sign-in nothing is asked for, and the state says so. Parsing is [Declarations]', the one the APK's baked copies go through.
 */
sealed class Listed<out T> {
    data object Loading : Listed<Nothing>()
    data object SignedOut : Listed<Nothing>()
    data class Failed(val why: String) : Listed<Nothing>()
    data class Rows<T>(val rows: List<T>) : Listed<T>()
}

/** build.json::web.runtime: the request path ({dataset} in it) and the dataset name of each list. The base is the route's. */
data class RuntimeDecl(val path: String, val connections: String, val remotes: String, val repos: String)

object RuntimeLists {

    suspend fun <T> read(
        route: FleetRoute, http: FleetHttpEngine, bearer: String, path: String, dataset: String, parse: (String) -> List<T>,
    ): Listed<T> {
        if (bearer.isBlank()) return Listed.SignedOut
        if (path.isBlank() || dataset.isBlank()) return Listed.Failed("no route is declared for this list")
        return when (val r = route.get(http, path.replace("{dataset}", dataset), bearer)) {
            is FleetRoute.Result.Failed -> Listed.Failed(r.why)
            is FleetRoute.Result.Body -> runCatching { parse(r.text) }
                .fold({ rows -> if (rows.isEmpty()) Listed.Failed("the answer holds no row of this list") else Listed.Rows(rows) }, { Listed.Failed("the answer could not be read") })
        }
    }

    /** Declared connections of one side: the container ones (Configs ▸ Mounts) or the host-level ones (Explorer ▸ Cloud). */
    fun connections(text: String, container: Boolean): List<Declarations.ConnectionDecl> =
        Declarations.parseConnections(text).filter { (it.machine == Declarations.MACHINE_CONTAINER) == container }

    /** Configs ▸ Fsync, on the APK and the page: the declared connections whose kind a folder rule can use (ui.sync.config_fsync). */
    fun fsyncServers(all: List<Declarations.ConnectionDecl>, kinds: List<String>): List<Declarations.ConnectionDecl> = all.filter { it.kind in kinds }

    fun remotes(text: String): List<Declarations.RemoteDecl> = Declarations.parseRemotes(text)

    fun repos(text: String): List<Declarations.RepoSotEntry> = Declarations.parseRepoSot(text).listed
}
