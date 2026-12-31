package com.diegonmarcos.cloudc3.cloud

import com.diegonmarcos.cloudc3.pages.GitProxy
import com.diegonmarcos.cloudc3.pages.StoresDecls
import com.diegonmarcos.cloudc3.pages.TicketSources
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.FleetRequest

/** #2207 the browser engine of [C3Http]: the platform's fetch, with the session cookie for the fleet's own hosts and without it for third-party public APIs; unreachable is code -1. */
actual fun platformHttp(): C3HttpEngine = object : C3HttpEngine {
    override suspend fun get(url: String, bearer: String?, accept: String?, ifNoneMatch: String?): C3Reply {
        // a page served over https may not call the phone's plain-http mesh addresses: the declared https leg is asked instead, and without one the
        // answer is unreachable and the callers go on to their next source
        val target = if (url.startsWith("http://")) httpsLeg(url) ?: return C3Reply(-1, "plain http mesh address with no https route", emptyMap()) else url
        val headers = ifNoneMatch?.let { mapOf("If-None-Match" to it) } ?: emptyMap()
        val r = FleetPlatform.current.http.send(FleetRequest(target, bearer = bearer, accept = accept, headers = headers, anonymous = "diegonmarcos.com" !in target))
        return C3Reply(r.code, r.body, r.headers)
    }
}

/** The declared https leg of a mesh URL: the service's public URL, and for git-proxy-api (mesh only there) the public route of data/routes.json. */
private fun httpsLeg(url: String): String? = StoresDecls.fleetEndpoints.services.firstNotNullOfOrNull { s ->
    val mesh = s.meshUrl?.trimEnd('/')?.takeIf { url.startsWith("$it/") } ?: return@firstNotNullOfOrNull null
    // the public edge serves git-proxy under /git, which the direct mesh paths drop ([GitProxy.direct])
    val public = s.publicUrl ?: TicketSources.publicBase(StoresDecls.routes)?.takeIf { s.id == GitProxy.SERVICE_ID }?.let { "$it/git" }
    public?.let { it.trimEnd('/') + url.removePrefix(mesh) }
}
