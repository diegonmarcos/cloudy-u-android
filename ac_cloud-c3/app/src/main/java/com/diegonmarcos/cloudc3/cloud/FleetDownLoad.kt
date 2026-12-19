package com.diegonmarcos.cloudc3.cloud

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * #2207 stage B: the Android-bound half of [FleetDown] (the declared estate from the baked mesh and services, the lifecycle from BuildConfig, the
 * OpsClient reads). [FleetDown] itself is pure and shared with the wasm page (data/web_shared.json); this object stays in the app until the wasm
 * page has its own fleet source.
 */
object FleetDownLoad {
    private val json = Json { ignoreUnknownKeys = true }

    /** The declared estate: every service entry whose vm is a node of the declared mesh. */
    fun declared(): List<FleetDown.Declared> {
        val vms = MeshDecl.mesh().nodes.map { it.name }.toSet()
        return (Services.publicServices().map { FleetDown.Declared(it.name, it.vm) } +
            Services.privateServices().map { FleetDown.Declared(it.name, it.vm) })
            .filter { it.vm in vms }
            .distinct()
    }

    /** data/container_lifecycle.json (baked inside CONTAINER_PROJECTS_B64 under "lifecycle"): container name -> its declared lifecycle; an unreadable bake means none declared (every missing box stays down). */
    fun lifecycle(): Map<String, FleetDown.Lifecycle> = FleetDown.lifecycleFrom(runCatching { json.parseToJsonElement(String(android.util.Base64.decode(com.diegonmarcos.cloudc3.BuildConfig.CONTAINER_PROJECTS_B64, android.util.Base64.NO_WRAP))).jsonObject["lifecycle"].toString() }.getOrDefault(""))

    fun state(vm: String, name: String, bearer: String): FleetDown.State =
        FleetDown.stateFrom(OpsClient.get("/vms/$vm/containers/$name/inspect", bearer, "inspect $name"))

    /** Blocking; call off the main thread. One /health/deployed/{vm} per declared VM:
     *  the fleet-wide route waits on every VM's SSH timeout and outlasts OpsClient's read. */
    fun load(bearer: String): FleetDown.Report = FleetDown.measure(
        declared(),
        deployed = { vm -> OpsClient.get("/health/deployed/$vm", bearer, "containers on $vm") },
        stateOf = { vm, name -> state(vm, name, bearer) },
        lifecycle = lifecycle(),
    )

    /** The container's recent log, ANSI colour codes stripped. */
    fun logs(vm: String, name: String, bearer: String): OpsOutcome =
        when (val r = OpsClient.get("/files/logs/$vm/$name?lines=$LOG_LINES", bearer, "logs $name")) {
            is OpsOutcome.Failed -> r
            is OpsOutcome.Ok -> {
                val text = runCatching { json.parseToJsonElement(r.body).jsonObject.str("content") }
                    .getOrNull() ?: r.body
                OpsOutcome.Ok(r.message, text.replace(ANSI, ""))
            }
        }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    // ponytail: fixed tail length; make it a build.json knob if a longer read is ever needed.
    private const val LOG_LINES = 200
    private val ANSI = Regex("\u001B\\[[0-9;]*m")
}
