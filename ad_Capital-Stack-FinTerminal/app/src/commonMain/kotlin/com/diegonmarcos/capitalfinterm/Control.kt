package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.fleet.platform.FleetIOException
import kotlinx.serialization.json.JsonObject

enum class CState { RUNNING, STOPPED, UNHEALTHY, UNKNOWN }

/** One action of the container control (data/control.json): its id, label, whether it asks first, and the states it is available in. */
data class ControlAction(val id: String, val label: String, val confirm: Boolean, val enabledWhen: Set<String>)

/** The container control declaration (data/control.json). */
data class ControlDecl(
    val vm: String,
    val name: String,
    val label: String,
    val source: String,
    val fleetEndpoint: String,
    val healthPath: String,
    val statusPath: String,
    val actionPath: String,
    val runningPrefix: String,
    val unhealthyMarker: String,
    val actions: List<ControlAction>,
)

/** Start / Stop / Restart of a container through c3-infra-api over the private mesh only. Pure apart from the [Http] it is given. */
object Control {
    fun parse(json: String): ControlDecl? {
        val o = runCatching { Js.obj(json) }.getOrNull() ?: return null
        val c = o.optObj("container") ?: return null
        val api = o.optObj("api") ?: return null
        val st = o.optObj("states") ?: return null
        val acts = o.optArr("actions").orEmpty()
        return ControlDecl(
            vm = Catalog.str(c, "vm"), name = Catalog.str(c, "name"), label = Catalog.str(c, "label"), source = Catalog.str(c, "source"),
            fleetEndpoint = Catalog.str(api, "fleet_endpoint"), healthPath = Catalog.str(api, "health_path"),
            statusPath = Catalog.str(api, "status_path"), actionPath = Catalog.str(api, "action_path"),
            runningPrefix = Catalog.str(st, "running_prefix"), unhealthyMarker = Catalog.str(st, "unhealthy_marker"),
            actions = acts.filterIsInstance<JsonObject>().map { a ->
                val w = a.optArr("enabled_when")
                ControlAction(Catalog.str(a, "id"), Catalog.str(a, "label"), a.optBoolean("confirm", true),
                    w?.strings.orEmpty().toSet())
            },
        )
    }

    /** The container's state from one status body: [{vm, containers:[{name, status}], error?}] (docker ps's status text). */
    fun state(d: ControlDecl, body: String): CState {
        val arr = runCatching { Js.arr(body) }.getOrNull() ?: return CState.UNKNOWN
        val entry = arr.filterIsInstance<JsonObject>().firstOrNull { Catalog.str(it, "vm") == d.vm } ?: return CState.UNKNOWN
        if (Catalog.str(entry, "error").isNotBlank()) return CState.UNKNOWN
        val cs = entry.optArr("containers") ?: return CState.UNKNOWN
        val me = cs.filterIsInstance<JsonObject>().firstOrNull { Catalog.str(it, "name") == d.name } ?: return CState.UNKNOWN
        val text = Catalog.str(me, "status")
        return when {
            text.startsWith(d.runningPrefix) -> if (d.unhealthyMarker.isNotEmpty() && d.unhealthyMarker in text) CState.UNHEALTHY else CState.RUNNING
            text.startsWith("Restarting") -> CState.UNHEALTHY
            text.isBlank() -> CState.UNKNOWN
            else -> CState.STOPPED
        }
    }

    fun action(d: ControlDecl, id: String): ControlAction? = d.actions.firstOrNull { it.id == id }

    /** MESH ONLY: an action is available only on the mesh, and only in a state it is declared for. */
    fun enabled(d: ControlDecl, actionId: String, state: CState, onMesh: Boolean): Boolean {
        if (!onMesh) return false
        val a = action(d, actionId) ?: return false
        return state.name.lowercase() in a.enabledWhen
    }

    /** Whether the action asks before it runs (data/control.json: Stop and Restart do). An undeclared action always asks. */
    fun needsConfirm(d: ControlDecl, actionId: String): Boolean = action(d, actionId)?.confirm ?: true

    fun statusUrl(d: ControlDecl, base: String): String = Requests.url(base, d.statusPath, emptyList(), mapOf("vm" to d.vm))

    fun actionUrl(d: ControlDecl, base: String, actionId: String): String =
        Requests.url(base, d.actionPath, emptyList(), mapOf("vm" to d.vm, "name" to d.name, "action" to actionId))

    suspend fun readState(d: ControlDecl, base: String, http: Http): CState = try {
        state(d, http.get(statusUrl(d, base)))
    } catch (e: FleetIOException) {
        CState.UNKNOWN
    }

    /** Runs [actionId] and reads the state back; the call's failure is reported, never assumed done. */
    suspend fun run(d: ControlDecl, base: String, http: Http, actionId: String): Pair<Boolean, CState> {
        val ok = try {
            http.post(actionUrl(d, base, actionId))
            true
        } catch (e: FleetIOException) {
            false
        }
        return ok to readState(d, base, http)
    }
}
