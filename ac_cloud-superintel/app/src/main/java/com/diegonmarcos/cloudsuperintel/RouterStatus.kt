package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.cloudsuperintel.specialists.SpecialistsCore
import org.json.JSONObject

/** #2503 One declared model API (build.json::api_providers) as Models > Router shows it. */
data class RouterDecl(val id: String, val label: String, val service: String, val auth: String, val endpoints: List<Endpoint>, val routes: List<String>) {
    data class Endpoint(val method: String, val path: String, val what: String)

    companion object {
        /** The providers in the Models section's `data` of the baked ui.sections array; empty when unreadable. */
        fun fromSections(sectionsJson: String): List<RouterDecl> = runCatching {
            val sections = org.json.JSONArray(sectionsJson)
            val models = (0 until sections.length()).map { sections.getJSONObject(it) }.first { it.optString("id") == Decl.SECTION_MODELS }
            val list = models.getJSONObject("data").getJSONObject("api_providers").getJSONArray("providers")
            (0 until list.length()).map { parse(list.getJSONObject(it)) }
        }.getOrDefault(emptyList())

        private fun parse(o: JSONObject): RouterDecl {
            val e = o.getJSONArray("endpoints")
            val r = o.getJSONArray("routes")
            return RouterDecl(
                o.getString("id"), o.getString("label"), o.getString("service"), o.optString("auth"),
                (0 until e.length()).map { e.getJSONObject(it) }.map { Endpoint(it.getString("method"), it.getString("path"), it.optString("what")) },
                (0 until r.length()).map { r.getString(it) },
            )
        }
    }
}

/**
 * #2503 The router's live state, from real round trips through its doors (mesh, then public with the bearer): a door is up only when
 * its own /health answered 2xx. Models and experts are what the first door that is up lists; null = it did not answer the list.
 */
data class RouterStatus(val doors: List<DoorState>, val models: List<String>?, val experts: Int?) {
    /** [code] is the HTTP status of /health; 0 = no answer. */
    data class DoorState(val name: String, val code: Int) {
        val up: Boolean get() = code in 200..299
    }

    companion object {
        fun probe(doors: List<SpecialistsCore.Door>, open: (url: String, headers: Map<String, String>) -> SpecialistsCore.Answer): RouterStatus {
            val states = doors.map { d -> DoorState(d.name, runCatching { open(d.base + "/health", d.headers).code }.getOrDefault(0)) }
            val up = doors.filterIndexed { i, _ -> states[i].up }
            fun read(path: String): JSONObject? = runCatching { SpecialistsCore.getThrough(up, path, open).body?.let { JSONObject(it) } }.getOrNull()
            val models = read("/v1/models")?.optJSONArray("data")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).optString("id") } }
            val experts = read("/v1/experts")?.optJSONArray("experts")?.length()
            return RouterStatus(states, models, experts)
        }
    }
}
