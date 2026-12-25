package app.sterna.intel

import com.diegonmarcos.superapp.fleetendpoints.EndpointRouteInterceptor
import com.diegonmarcos.superapp.fleetendpoints.EndpointRouter
import com.diegonmarcos.superapp.fleetendpoints.FleetBearerInterceptor
import com.diegonmarcos.superapp.fleetendpoints.FleetBearers
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * #2214 M9-M11 the ONE transport of the Intelligence pages: the Mail Intelligence service through the communication MCP's
 * `/v1/intel/...` forward, and the C3 ML Routing gateway, both fleet endpoints registered by MailFleetServices.
 *
 * The fleet rule, as it applies here (decided on #2214 after the edge was read):
 *  - READS go mesh first and token-free: [EndpointRouteInterceptor] takes the mesh, and nothing on the mesh host carries a
 *    bearer ([FleetBearerInterceptor] removes X-Fleet-Authorization there, [PublicAuthorization] removes Authorization).
 *  - Every request on the PUBLIC leg carries `Authorization: Bearer <fleet bearer>` (the AiUsageClient plain-leg pattern). The
 *    edge verifies `X-Fleet-Authorization` and then STRIPS it before the upstream, so the forward and the gateway admin plane,
 *    which check the bearer themselves, would see none; `Authorization` passes the edge untouched.
 *  - WRITES (Refile `POST /v1/intel/feedback`, the gateway budget `PUT /v1/admin/budgets`) need the bearer at the service, on
 *    the mesh too, and the bearer never goes to a mesh host: so a write is sent to the PUBLIC origin only, through a client
 *    with no route interceptor (it is never rebased onto the mesh), and is refused before sending when the URL is not a
 *    registered public origin or this device holds no bearer for it.
 *
 * The bearer is never logged and never part of a message or a [Reply].
 */
class IntelHttp(
    private val router: EndpointRouter,
    private val bearers: FleetBearers,
    base: OkHttpClient = OkHttpClient(),
) {
    /** [host] answered (mesh or public); [session] is an MCP's `mcp-session-id`. */
    data class Reply(val code: Int, val body: String, val host: String = "", val session: String? = null) {
        val ok: Boolean get() = code in 200..299
    }

    /** A write that was not sent, and why (no bearer, no public route). Nothing reached the network. */
    class WriteRefused(why: String) : IOException(why)

    private val reads: OkHttpClient = base.newBuilder()
        .callTimeout(20, TimeUnit.SECONDS)
        .addInterceptor(EndpointRouteInterceptor(router))
        .addNetworkInterceptor(FleetBearerInterceptor(router, bearers))
        .addNetworkInterceptor(PublicAuthorization(router, bearers))
        .build()

    private val writes: OkHttpClient = base.newBuilder()
        .callTimeout(20, TimeUnit.SECONDS)
        .addNetworkInterceptor(FleetBearerInterceptor(router, bearers))
        .addNetworkInterceptor(PublicAuthorization(router, bearers))
        .build()

    /** GET [url] mesh first; the public leg with Authorization. Throws only when no route answered. */
    fun get(url: String, headers: Map<String, String> = emptyMap()): Reply {
        val req = Request.Builder().url(url).get().apply { header("Accept", "application/json"); headers.forEach { (k, v) -> header(k, v) } }.build()
        reads.newCall(req).execute().use { return Reply(it.code, it.body?.string().orEmpty()) }
    }

    /**
     * #2406 POST one JSON-RPC message of an MCP read (initialize, tools/list): routed as [get] is, mesh first where the path is
     * routed over the mesh, the fleet bearer on the public leg only. Never for a tool call: nothing here changes anything.
     */
    fun rpc(url: String, json: String, session: String? = null): Reply {
        val req = Request.Builder().url(url).post(json.toRequestBody(JSON)).header("Accept", "application/json, text/event-stream")
            .apply { if (session != null) header("mcp-session-id", session) }.build()
        reads.newCall(req).execute().use { return Reply(it.code, it.body?.string().orEmpty(), it.request.url.host, it.header("mcp-session-id")) }
    }

    /** POST or PUT [json] to [url] on its PUBLIC origin only, with Authorization; [WriteRefused] before sending otherwise. */
    fun write(method: String, url: String, json: String, headers: Map<String, String> = emptyMap()): Reply {
        require(method == "POST" || method == "PUT") { "a write is POST or PUT" }
        return publicOnly(method, url, json.toRequestBody(JSON), headers)
    }

    /**
     * GET [url] on its PUBLIC origin only, with Authorization: for an admin read the service checks the bearer on, also on the
     * mesh (the gateway's `/v1/admin/budgets`), so it can never be read token-free over the mesh.
     */
    fun getAdmin(url: String, headers: Map<String, String> = emptyMap()): Reply = publicOnly("GET", url, null, headers)

    private fun publicOnly(method: String, url: String, body: okhttp3.RequestBody?, headers: Map<String, String>): Reply {
        val u = url.toHttpUrlOrNull() ?: throw WriteRefused("not a URL")
        if (router.isMeshHost(u.host) || !router.isPublicOrigin(u)) throw WriteRefused("this call goes to the public origin only: ${u.host} is not one")
        if (bearers.forHost(u.host) == null) throw WriteRefused("this device holds no fleet bearer for ${u.host}")
        val req = Request.Builder().url(u).method(method, body)
            .apply { header("Accept", "application/json"); headers.forEach { (k, v) -> header(k, v) } }.build()
        writes.newCall(req).execute().use { return Reply(it.code, it.body?.string().orEmpty()) }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}

/**
 * Network interceptor, per hop: `Authorization: Bearer <fleet bearer>` on the EXACT public origin of a registered endpoint
 * (where the edge passes it through to the service), and no Authorization at all on a mesh host. Any other host is untouched.
 */
class PublicAuthorization(private val router: EndpointRouter, private val bearers: FleetBearers) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val url = req.url
        if (router.isMeshHost(url.host)) {
            return if (req.header(AUTHORIZATION) == null) chain.proceed(req) else chain.proceed(req.newBuilder().removeHeader(AUTHORIZATION).build())
        }
        if (!router.isPublicOrigin(url)) return chain.proceed(req)
        val token = bearers.forHost(url.host) ?: return chain.proceed(req)
        return chain.proceed(req.newBuilder().header(AUTHORIZATION, "Bearer $token").build())
    }

    private companion object {
        const val AUTHORIZATION = "Authorization"
    }
}
