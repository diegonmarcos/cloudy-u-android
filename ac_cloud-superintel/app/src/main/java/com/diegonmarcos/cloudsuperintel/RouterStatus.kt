package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.cloudsuperintel.specialists.SpecialistsCore
import org.json.JSONObject

/* The phone's probe of [RouterStatus]: its doors are the mesh and the public address. */

fun RouterStatus.Companion.probe(doors: List<SpecialistsCore.Door>, open: (url: String, headers: Map<String, String>) -> SpecialistsCore.Answer): RouterStatus {
    val states = doors.map { d -> RouterStatus.DoorState(d.name, runCatching { open(d.base + "/health", d.headers).code }.getOrDefault(0)) }
    val up = doors.filterIndexed { i, _ -> states[i].up }
    fun read(path: String): JSONObject? = runCatching { SpecialistsCore.getThrough(up, path, open).body?.let { JSONObject(it) } }.getOrNull()
    val models = read("/v1/models")?.optJSONArray("data")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).optString("id") } }
    val experts = read("/v1/experts")?.optJSONArray("experts")?.length()
    return RouterStatus(states, models, experts)
}
