package com.diegonmarcos.fleet.platform

/**
 * #2216 S4 the one HTTP seam of the fleet, promoted from Cloud C3 (C3Http / C3Reply, #2207). Suspend only: a browser has no blocking I/O, so a
 * screen file that calls the network through this seam compiles for both targets. The engine is the platform's:
 *
 *   Android  libs/platform/src/main/.../FleetPlatformAndroid.kt    HttpURLConnection, the C3 timeouts and user agent
 *   Browser  libs/platform/src/wasmJsMain/.../FleetPlatformWasm.kt  fetch (credentials: include, so the Authelia session reaches the public route)
 *
 * Never throws: an unreachable server is code -1 with the error's name as the body, as the Android C3 client always answered.
 */
/** One answer: the HTTP code (-1 = unreachable), the body, the response headers (lower-cased names). */
data class FleetReply(val code: Int, val body: String, val headers: Map<String, String> = emptyMap()) {
    val ok: Boolean get() = code in 200..299
}

/** One request: [method] GET, POST, PUT, PATCH, DELETE or HEAD; [body] is sent as is with [contentType]. */
data class FleetRequest(
    val url: String,
    val method: String = "GET",
    val bearer: String? = null,
    val accept: String? = null,
    val body: String? = null,
    val contentType: String? = null,
    val headers: Map<String, String> = emptyMap(),
    /** A third-party public API: a browser sends no cookie (a wildcard-CORS answer is refused with one). Android ignores it. */
    val anonymous: Boolean = false,
    /** Android: connect and read timeout; null = the engine's own. A browser keeps its own. */
    val timeoutMs: Int? = null,
) {
    /** A request that is logged never shows its credential, headers or body. */
    override fun toString(): String = "FleetRequest($method $url bearer=${if (bearer == null) "none" else "<redacted>"})"
}

interface FleetHttpEngine {
    suspend fun send(request: FleetRequest): FleetReply
}

suspend fun FleetHttpEngine.get(url: String, bearer: String? = null, accept: String? = null): FleetReply =
    send(FleetRequest(url, bearer = bearer, accept = accept))

/**
 * The declared legs of one fleet service, mesh first (no credential: a device on the mesh reaches the WireGuard names), then the public route with the
 * bearer or the session (Authelia forward_auth); the bearer is sent to the public leg only; the pattern of WasmFleetLive (#2207). Every leg that failed says why; none is hidden behind an empty answer.
 */
class FleetRoute(val mesh: List<String>, val public: String?) {
    sealed class Result {
        data class Body(val text: String, val leg: String) : Result()
        data class Failed(val why: String) : Result()
    }

    fun legs(): List<String> = (mesh + listOfNotNull(public)).map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }

    suspend fun get(http: FleetHttpEngine, path: String, bearer: String? = null): Result {
        val why = mutableListOf<String>()
        for (base in legs()) {
            val r = http.send(FleetRequest(base + path, bearer = bearer.takeIf { base == public?.trim()?.trimEnd('/') }))
            if (r.ok) return Result.Body(r.body, base)
            why += base.substringAfter("://").substringBefore('/') + ": " + (if (r.code < 0) r.body.ifEmpty { "unreachable" } else "HTTP ${r.code}")
        }
        return Result.Failed(if (why.isEmpty()) "no endpoint declared for this route" else why.joinToString("; "))
    }
}
