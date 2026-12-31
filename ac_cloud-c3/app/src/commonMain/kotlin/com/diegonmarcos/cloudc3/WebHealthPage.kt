package com.diegonmarcos.cloudc3

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.diegonmarcos.cloudc3.cloud.C3Data
import com.diegonmarcos.cloudc3.cloud.C3Doc
import com.diegonmarcos.cloudc3.cloud.FleetDown
import com.diegonmarcos.cloudc3.cloud.OpsKind
import com.diegonmarcos.cloudc3.cloud.OpsOutcome
import com.diegonmarcos.cloudc3.pages.EnginesModel
import com.diegonmarcos.cloudc3.pages.FleetLive
import com.diegonmarcos.cloudc3.pages.FleetModel
import com.diegonmarcos.cloudc3.pages.HealthActions
import com.diegonmarcos.cloudc3.pages.HealthBoard
import com.diegonmarcos.cloudc3.pages.HealthBoardPage
import com.diegonmarcos.cloudc3.pages.HealthHeadroom
import com.diegonmarcos.cloudc3.pages.HealthHost
import com.diegonmarcos.cloudc3.pages.HealthKeep
import com.diegonmarcos.cloudc3.pages.HealthReads
import com.diegonmarcos.cloudc3.pages.StoresNet
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.FleetRoute
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** #2490 the Health pages' page ids: ops_health_<page>, or ops_health_<infra|network>_<view>; null = not one of the board pages. */
internal fun healthPage(id: String): Pair<String, String>? {
    val rest = id.removePrefix("${HealthBoard.PARENT}_").takeIf { it != id } ?: return null
    val page = rest.substringBefore('_')
    val view = rest.substringAfter('_', "")
    // only Infra and Network have second-row views; Apps by Proj and Apps by Host (ops_health_apps_*) are the apps catalogue, not a board
    return if (page in HealthBoard.PAGES && (view == "" || page == HealthBoard.INFRA || page == HealthBoard.NETWORK)) page to view else null
}

/** The reads every Health page of this visit shares, as the APK's HealthStore does. */
private val webHealth = HealthReads()

/** #2490 Obsv > Health in the browser: the APK's [HealthBoardPage]; the answers are kept in the browser's storage under the phone's keys. */
@Composable
internal fun WebHealth(page: String, view: String, platform: AppPlatform, live: FleetLive, onOpen: (String) -> Unit) {
    val host = remember(platform, live) { WebHealthHost(platform, live, onOpen) }
    HealthBoardPage(page, view, host)
}

private class WebHealthHost(private val platform: AppPlatform, private val live: FleetLive, private val onOpen: (String) -> Unit) : HealthHost {
    override val store: HealthReads = webHealth
    override val keep: HealthKeep = object : HealthKeep {
        private val kv = platform.kv("c3_health_report")
        override fun kept(path: String): HealthBoard.Read? = kv.getString("b:$path")?.let { HealthBoard.Read(it, kv.getString("t:$path")?.toLongOrNull() ?: 0L) }
        override fun keep(path: String, body: String, at: Long) {
            kv.putString("b:$path", body)
            kv.putString("t:$path", at.toString())
        }
        override fun live(): FleetLive = live
        override suspend fun workflow(file: String): Pair<String?, String?> =
            StoresNet.githubText("/repos/${EnginesModel.INFRA_OWNER}/${EnginesModel.INFRA_NAME}/actions/workflows/$file/runs?per_page=10", false).let { (body, why) -> body to why.ifBlank { null } }
    }

    override fun openPage(pageId: String) = onOpen(pageId)
    override fun openUrl(url: String) {
        platform.actions.openUrl(url)
    }
    override fun copy(text: String) {
        platform.actions.copy("evidence", text)
    }

    /** The APK's allow-listed run, over the session's https legs: a POST moves to the next leg only when a leg could not be reached. */
    override suspend fun run(row: HealthBoard.Row): String {
        val e = HealthActions.engineOf(row) ?: return "refused here: ${row.title} has no action"
        val kind = e.kind
        val xray = EnginesModel.xrayRun(kind, EnginesModel.XRAY_FULL_SUBJECT, emptyList())
        val workflow = EnginesModel.dispatchArgs(e.dispatch)
        val body = EnginesModel.runBody(kind)
        return when {
            xray != null -> HealthActions.say("${xray.first} (${xray.second})", post("/reports/run", "{\"report\":\"${xray.first}\",\"subject\":\"${xray.second}\"}", "run ${xray.first}"))
            body != null -> HealthActions.say("${e.dir} ($kind)", post("/reports/run", body, "run $kind"))
            workflow != null -> {
                val r = post("/workflows/dispatch", "{\"repo\":\"${workflow.first}\",\"workflow\":\"${workflow.second}\",\"ref\":\"${workflow.third}\"}", "dispatch ${workflow.second}")
                HealthActions.say("the dispatch of ${workflow.second}", if (r is OpsOutcome.Ok && "\"ok\":true" !in r.body) OpsOutcome.Failed(OpsKind.SERVER, "The dispatch proxy answered 2xx but did not confirm the run started. ${r.body.take(160)}") else r)
            }
            else -> "refused here: ${e.id} has no allow-listed trigger"
        }
    }

    private suspend fun post(path: String, json: String, what: String): OpsOutcome {
        val route = FleetRoute(C3Data.document(C3Doc.C3_OPS_MESH_URLS).split(','), C3Data.document(C3Doc.C3_OPS_BASE_URL))
        val why = mutableListOf<String>()
        for (base in route.legs()) {
            val r = platform.http.send(FleetRequest(base + path, method = "POST", accept = "application/json", body = json, contentType = "application/json"))
            if (r.ok) return OpsOutcome.Ok("HTTP ${r.code} $what", r.body, "public")
            if (r.code >= 0) return OpsOutcome.Failed(if (r.code == 401) OpsKind.UNAUTHORIZED else if (r.code == 403) OpsKind.FORBIDDEN else OpsKind.SERVER, "HTTP ${r.code} for $what ${r.body.take(160)}")
            why += base.substringAfter("://").substringBefore('/') + ": " + r.body.ifEmpty { "unreachable" }
        }
        return OpsOutcome.Failed(OpsKind.NETWORK, why.joinToString("; ").ifBlank { "No ops endpoint in this build." })
    }

    override fun onDemand(): Set<String> =
        FleetDown.lifecycleFrom(runCatching { Json.parseToJsonElement(C3Data.document(C3Doc.CONTAINER_PROJECTS)).jsonObject["lifecycle"].toString() }.getOrDefault("")).filterValues { it.kind == "on_demand" }.keys

    /** A browser opens no TCP connection of its own, so it is no source of the path matrix. */
    override suspend fun phoneSource(vms: List<FleetModel.Vm>, publicUrl: String): HealthHeadroom.Source? = null

    override suspend fun trace(host: String): List<HealthHeadroom.Hop> =
        HealthHeadroom.HOPS.mapIndexed { i, name -> HealthHeadroom.Hop(name, if (i == 0) "a browser cannot resolve or trace a name: the trace runs from the Android app" else "not reached", null, null) }
}
