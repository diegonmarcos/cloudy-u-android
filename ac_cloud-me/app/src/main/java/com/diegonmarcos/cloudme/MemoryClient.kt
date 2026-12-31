package com.diegonmarcos.cloudme

import com.diegonmarcos.superapp.fleetconfig.FleetHttpSeam

/** #2098 the GET-only half of [MemoryModel] that needs the phone: the shared fleet transport. */
object MemoryClient {
    /** One GET through the shared fleet transport (mesh first, public + fleet bearer second). A test hands in its own. */
    @Volatile var http: (String, Map<String, String>) -> Pair<Int, String>? = { url, headers ->
        FleetHttpSeam.exchange(MemoryModel.METHOD, url, headers, null, 15_000, 30_000)?.let { it.code to it.body }
    }

    /** GET base+path with the read-only client header; (status, body) or null when the transport has no route. */
    fun get(base: String, path: String, bearer: String = ""): Pair<Int, String>? {
        require(MemoryModel.READ_PATHS.any { path == it || path.startsWith("$it?") }) { "not a read path: $path" }
        val auth = if (bearer.isBlank()) emptyMap() else mapOf("Authorization" to "Bearer $bearer")
        return http(base.trimEnd('/') + path, mapOf(MemoryModel.CLIENT_HEADER to MemoryModel.CLIENT, "Accept" to "application/json") + auth)
    }

    /**
     * #2496 mesh first with no credential, then the public route with the fleet bearer (left out without one). A leg that does not
     * answer 2xx is named with its reason; the first 2xx wins.
     */
    fun read(mesh: String, public: String, bearer: String, path: String): MemoryRead {
        val tried = mutableListOf<String>()
        var last: Pair<Int, String>? = null
        for ((name, base) in listOf("mesh" to mesh, "public" to public)) {
            val token = if (name == "public") bearer else ""
            val why = when {
                base.isBlank() -> "not declared"
                name == "public" && token.isBlank() -> "no fleet bearer"
                else -> {
                    val got = runCatching { get(base, path, token) }.getOrNull()
                    if (got != null && got.first in 200..299) return MemoryRead(got.first, got.second, "HTTP ${got.first} from $name $base$path")
                    if (got != null) last = got
                    got?.let { "HTTP ${it.first}" } ?: "unreachable"
                }
            }
            tried += "$name: $why"
        }
        return MemoryRead(last?.first, last?.second, "am-api ${tried.joinToString("; ")}")
    }
}
