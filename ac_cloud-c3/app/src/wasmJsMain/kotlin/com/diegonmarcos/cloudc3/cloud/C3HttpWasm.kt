package com.diegonmarcos.cloudc3.cloud

import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.FleetRequest

/** #2207 the browser engine of [C3Http]: the platform's fetch, without cookies (these are third-party public APIs); unreachable is code -1. */
actual fun platformHttp(): C3HttpEngine = object : C3HttpEngine {
    override suspend fun get(url: String, bearer: String?, accept: String?, ifNoneMatch: String?): C3Reply {
        // a page served over https may not call the phone's plain-http mesh addresses: say so without asking, the callers go on to their https route
        if (url.startsWith("http://")) return C3Reply(-1, "plain http mesh address, not callable from the web page", emptyMap())
        val headers = ifNoneMatch?.let { mapOf("If-None-Match" to it) } ?: emptyMap()
        val r = FleetPlatform.current.http.send(FleetRequest(url, bearer = bearer, accept = accept, headers = headers, anonymous = true))
        return C3Reply(r.code, r.body, r.headers)
    }
}
