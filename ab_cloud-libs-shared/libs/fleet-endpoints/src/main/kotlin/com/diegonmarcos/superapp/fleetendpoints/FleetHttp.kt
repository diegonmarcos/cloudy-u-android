package com.diegonmarcos.superapp.fleetendpoints

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * #1093 The blocking HTTP exchange of a caller that has no OkHttp of its own (Cloud Account's forge client): the
 * same [EndpointRouteInterceptor] and [FleetBearerInterceptor] Cloud Mail's JMAP client wears, over the
 * process-wide [FleetTransport]. A host that is not a registered fleet endpoint passes through untouched.
 */
object FleetHttp {
    private val JSON = "application/json".toMediaType()

    /** A client wearing the fleet interceptors; [base] carries the caller's own timeouts and pins. */
    fun client(
        router: EndpointRouter = FleetTransport.router,
        bearers: FleetBearers = FleetTransport.bearers,
        base: OkHttpClient.Builder = OkHttpClient.Builder(),
    ): OkHttpClient = base
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(EndpointRouteInterceptor(router))
        .addNetworkInterceptor(FleetBearerInterceptor(router, bearers))
        .build()

    /** The client the app's calls share. */
    val shared: OkHttpClient by lazy { client() }

    /** True when a request to [url] would be routed over a fleet endpoint pair. */
    fun routes(url: String, router: EndpointRouter = FleetTransport.router): Boolean =
        url.toHttpUrlOrNull()?.let { router.routes(it) } == true

    private fun request(method: String, url: String, headers: Map<String, String>, body: String?): Request {
        val rb = when {
            body != null -> body.toRequestBody(JSON)
            method == "GET" || method == "HEAD" -> null
            else -> ByteArray(0).toRequestBody(null)
        }
        return Request.Builder().url(url).method(method, rb).also { b -> headers.forEach { (k, v) -> b.header(k, v) } }.build()
    }

    /**
     * One exchange: (status, body). Never follows a failure into a message: the caller sees the status and the
     * server's own body, and an [java.io.IOException] for a transport failure (its message names no header).
     */
    fun call(
        client: OkHttpClient, method: String, url: String, headers: Map<String, String>, body: String?,
    ): Pair<Int, String> = client.newCall(request(method, url, headers, body)).execute().use { it.code to it.body?.string().orEmpty() }

    /** What a server said, redirect left alone: [location] is its `Location` header, "" when absent. */
    data class Reply(val code: Int, val body: String, val location: String)

    /** A client that never follows a redirect (a login page is not the answer), wearing the fleet interceptors. */
    val noRedirects: OkHttpClient by lazy { client(base = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)) }

    /**
     * One exchange for a caller that reads redirects and sets its own timeouts, or null when [url] is not a registered
     * fleet endpoint (the caller then makes its plain request). An [java.io.IOException] when the request could not be made.
     */
    fun exchange(
        method: String, url: String, headers: Map<String, String>, body: String?, connectMs: Int, readMs: Int,
        router: EndpointRouter = FleetTransport.router, client: OkHttpClient = noRedirects,
    ): Reply? {
        if (!routes(url, router)) return null
        val c = client.newBuilder().connectTimeout(connectMs.toLong(), TimeUnit.MILLISECONDS).readTimeout(readMs.toLong(), TimeUnit.MILLISECONDS).build()
        return c.newCall(request(method, url, headers, body)).execute().use { Reply(it.code, it.body?.string().orEmpty(), it.header("Location").orEmpty()) }
    }

    /** #2103 What [routed] got back: the raw bytes (a file survives), the `Location` of a redirect left alone, and the leg that answered (null = not a fleet endpoint, one plain leg). */
    class RoutedReply(val code: Int, val body: ByteArray, val location: String, val route: EndpointRoute?)

    /** #2103 The client of [routed]: never follows a redirect, wears only the per-hop bearer interceptor (the legs are planned by [routed] itself). */
    fun legClient(router: EndpointRouter = FleetTransport.router, bearers: FleetBearers = FleetTransport.bearers): OkHttpClient =
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).addNetworkInterceptor(FleetBearerInterceptor(router, bearers)).build()

    private val legShared: OkHttpClient by lazy { legClient() }

    /**
     * #2103 One exchange for a service whose MESH gate wants the caller's own credential too (c3-public-api's C3 Bot feed: the bearer
     * is checked on both legs). The legs are the router's plan for [url], mesh first while the mesh answers, then public:
     * - the caller's [headers] (its `Authorization`) ride EVERY leg; [FleetBearerInterceptor] still adds the fleet bearer on the exact
     *   public origin only and strips it on the mesh host;
     * - a redirect is never followed (a sign-in page is not the answer): a 3xx is returned with its `Location`;
     * - a leg moves on to the next when it fails at the transport (any failure for an [idempotent] call, else only one the server
     *   cannot have seen), when it answers a 5xx, and on the MESH leg when it answers anything but 2xx (a mesh 4xx or 3xx is a mesh
     *   name that is not the service, or its gate; the public leg decides). The last leg's answer is returned as it is;
     * - an [java.io.IOException] when no leg answered.
     * A [url] that is not a registered fleet endpoint is one plain leg with the same rules. The router learns each leg's outcome (the
     * Status rows and the error report say how the service was reached).
     */
    fun routed(
        method: String, url: String, headers: Map<String, String>, body: ByteArray?, contentType: String?, connectMs: Int, readMs: Int,
        idempotent: Boolean = method == "GET" || method == "HEAD",
        router: EndpointRouter = FleetTransport.router, client: OkHttpClient = legShared,
    ): RoutedReply {
        val c = client.newBuilder().connectTimeout(connectMs.toLong(), TimeUnit.MILLISECONDS).readTimeout(readMs.toLong(), TimeUnit.MILLISECONDS).build()
        val target = url.toHttpUrlOrNull() ?: throw java.io.IOException("not a URL")
        fun once(u: String): RoutedReply {
            val rb = when {
                body != null -> body.toRequestBody(contentType?.toMediaType())
                method == "GET" || method == "HEAD" -> null
                else -> ByteArray(0).toRequestBody(null)
            }
            val req = Request.Builder().url(u).method(method, rb).also { b -> headers.forEach { (k, v) -> b.header(k, v) } }.build()
            return c.newCall(req).execute().use { RoutedReply(it.code, it.body?.bytes() ?: ByteArray(0), it.header("Location").orEmpty(), null) }
        }
        val (handle, routes) = router.plan(target) ?: return once(url)
        var error: java.io.IOException? = null
        for ((i, route) in routes.withIndex()) {
            val last = i == routes.lastIndex
            val leg = router.rebase(handle, route, target).toString()
            val r = try {
                once(leg)
            } catch (e: java.io.IOException) {
                router.failed(handle, route, last, e)
                if (last || !(idempotent || EndpointRouter.neverReached(e))) throw e
                error = e; continue
            }
            val moveOn = !last && (r.code >= 500 || (route == EndpointRoute.MESH && r.code !in 200..299))
            if (moveOn) { router.failed(handle, route, false, java.io.IOException("the ${route.name.lowercase()} leg answered HTTP ${r.code}")); continue }
            router.succeeded(handle, route)
            return RoutedReply(r.code, r.body, r.location, route)
        }
        throw error ?: java.io.IOException("no route to the endpoint")
    }
}
