package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.chat.FeedReply
import com.diegonmarcos.superapp.chat.FeedTransport
import com.diegonmarcos.superapp.fleetendpoints.EndpointPolicy
import com.diegonmarcos.superapp.fleetendpoints.EndpointRouter
import com.diegonmarcos.superapp.fleetendpoints.FleetHttp
import com.diegonmarcos.superapp.fleetendpoints.FleetTransport

/**
 * #2103 P1b THE C3 BOT FEED ON THE FLEET'S SHARED TRANSPORT. The feed client ([com.diegonmarcos.superapp.chat.C3BotFeedClient]) no
 * longer builds its own mesh/public list: every exchange goes through libs:fleet-endpoints [FleetHttp.routed] over the process router
 * ([FleetTransport.router]), so the mesh address is tried first while it answers and the c3-pvt public address is the fallback. The
 * caller's bearer rides both legs (c3-public-api's mesh gate checks it too), a mesh 4xx falls through to the public leg, and no redirect
 * is ever followed (a sign-in page is not the feed). Every feed call is idempotent (each write carries its own id, the relay stores an id
 * once), so a leg that failed mid-request may be retried on the next.
 */
class FleetFeedTransport(private val router: EndpointRouter = FleetTransport.router) : FeedTransport {
    override fun exchange(method: String, url: String, headers: Map<String, String>, body: ByteArray?, contentType: String?, readTimeoutMs: Int): FeedReply =
        FleetHttp.routed(method, url, headers, body, contentType, CONNECT_MS, readTimeoutMs, idempotent = true, router = router)
            .let { FeedReply(it.code, it.body, it.location) }

    companion object { const val CONNECT_MS = 8_000 }
}

/**
 * #2103 P1b The feed's endpoint pair, from the SAME fleet catalogue Cloud Account publishes (baked by the build from
 * build.json::topics.feed.service): registered on the shared router until Account's published pairs arrive (FleetBoot replaces it with
 * the identical one), so the feed is mesh first from the first call even before Account answered. Nothing is typed.
 */
object FleetFeedPair {
    /** The route path of the feed (`/c3bot` of `/c3bot/feed`): the only part of the service this pair is registered for. */
    fun routePath(feedPath: String): String = "/" + feedPath.trim('/').substringBefore('/')

    /** Registers [publicUrl] / [meshUrl] mesh first for [feedPath] unless the router already routes the feed; true when the feed is routed after. */
    fun ensure(router: EndpointRouter, publicUrl: String, meshUrl: String, feedPath: String): Boolean {
        if (publicUrl.isBlank() || meshUrl.isBlank() || feedPath.isBlank()) return false
        val feed = publicUrl.trimEnd('/') + feedPath
        if (FleetHttp.routes(feed, router)) return true
        router.set(publicUrl.trimEnd('/'), meshUrl.trimEnd('/'), EndpointPolicy.MESH_FIRST, listOf(routePath(feedPath)))
        return FleetHttp.routes(feed, router)
    }

    /** The bases of the feed client, in order: the catalogue's public address (routed mesh first by the transport), then the older edge route. */
    fun bases(publicUrl: String, legacyPublicBase: String, feedPath: String): List<String> =
        listOf(publicUrl, legacyPublicBase).map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }.map { it + feedPath }.distinct()
}
