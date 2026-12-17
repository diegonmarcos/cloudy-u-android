package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.chat.C3BotFeedClient
import com.diegonmarcos.superapp.chat.FeedException
import com.diegonmarcos.superapp.fleetendpoints.EndpointPolicy
import com.diegonmarcos.superapp.fleetendpoints.EndpointRouter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList

/**
 * #2103 P1b the C3 Bot feed on the fleet's shared transport, end to end over real sockets: [C3BotFeedClient] with [FleetFeedTransport]
 * over a real [EndpointRouter]. Planted defects: mesh up means no public call; a dead mesh or a mesh 4xx means the public call, with the
 * bearer; no redirect is followed; the bases are the catalogue's (not built by hand). The public server answers on 127.0.0.1, the mesh one
 * on localhost: two hosts, as in production.
 */
class FleetFeedTest {
    private val servers = mutableListOf<ServerSocket>()
    @After fun stop() { servers.forEach { runCatching { it.close() } } }

    private class Seen { val calls = CopyOnWriteArrayList<List<String>>() }   // path, Authorization

    private fun server(status: Int, body: String, extra: String = ""): Pair<Int, Seen> {
        val seen = Seen()
        val s = ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1")); servers += s
        Thread {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (e: Exception) { break }
                c.use {
                    val r = it.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    val first = r.readLine().orEmpty().split(" ")
                    var auth = ""; var len = 0
                    while (true) {
                        val h = r.readLine() ?: break; if (h.isEmpty()) break
                        if (h.startsWith("Authorization:", true)) auth = h.substringAfter(":").trim()
                        if (h.startsWith("Content-Length:", true)) len = h.substringAfter(":").trim().toIntOrNull() ?: 0
                    }
                    repeat(len) { _ -> r.read() }
                    seen.calls += listOf(first.getOrElse(1) { "" }, auth)
                    val b = body.toByteArray()
                    it.getOutputStream().apply { write("HTTP/1.1 $status X\r\n${extra}Content-Type: application/json\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() }
                }
            }
        }.also { it.isDaemon = true }.start()
        return s.localPort to seen
    }

    private val page = """{"ok":true,"head":1,"cursor":1,"items":[{"seq":1,"id":"a","ts":1,"kind":"text","surface":"dm","chat_id":"1","from":"c3-bot","text":"hi"}]}"""
    private var meshUp = true
    private val router = EndpointRouter(probe = { _, _, _ -> meshUp }, requireHttpsPublic = false, log = { })

    private fun client(pubPort: Int, meshPort: Int): C3BotFeedClient {
        assertTrue(FleetFeedPair.ensure(router, "http://127.0.0.1:$pubPort/c3-public-api", "http://localhost:$meshPort", "/c3bot/feed"))
        return C3BotFeedClient(FleetFeedPair.bases("http://127.0.0.1:$pubPort/c3-public-api", "", "/c3bot/feed"), FleetFeedTransport(router)) { "tok-1" }
    }

    @Test fun meshUpMeansNoPublicCallAndTheBearerRidesTheMeshLeg() {
        val (pub, pubSeen) = server(200, page); val (mesh, meshSeen) = server(200, page)
        assertEquals(1, client(pub, mesh).read(0).items.size)
        assertEquals(listOf("/c3bot/feed?after=0&wait=0&limit=200", "Bearer tok-1"), meshSeen.calls.single())
        assertTrue(pubSeen.calls.isEmpty())
    }

    @Test fun aMeshFourHundredFallsThroughToThePublicLegWithTheBearer() {
        val (pub, pubSeen) = server(200, page); val (mesh, meshSeen) = server(404, """{"error":"not found"}""")
        assertEquals(1, client(pub, mesh).read(0).items.size)
        assertEquals(1, meshSeen.calls.size)
        assertEquals(listOf("/c3-public-api/c3bot/feed?after=0&wait=0&limit=200", "Bearer tok-1"), pubSeen.calls.single())
    }

    @Test fun aDeadMeshMeansThePublicCallWithTheBearer() {
        meshUp = false
        val (pub, pubSeen) = server(200, page)
        assertEquals(1, client(pub, 1).read(0).items.size)
        assertEquals("Bearer tok-1", pubSeen.calls.single()[1])
    }

    @Test fun theEdgesSignInRedirectIsNeverFollowed() {
        meshUp = false
        val (signIn, signInSeen) = server(200, "<html/>")
        val (pub, _) = server(302, "", "Location: http://127.0.0.1:$signIn/login\r\n")
        try { client(pub, 1).read(0); fail("a sign-in page is not the feed") } catch (e: FeedException) {
            assertTrue(e.signIn); assertTrue(FeedBackend.line("C3 Bot", e).contains("bearer is missing or not accepted"))
        }
        assertTrue(signInSeen.calls.isEmpty())
    }

    @Test fun theFeedPairIsTheCatalogueOneAndTheBasesAreNotBuiltByHand() {
        assertEquals("/c3bot", FleetFeedPair.routePath("/c3bot/feed"))
        assertEquals(listOf("https://c3-pvt.example.org/c3-public-api/c3bot/feed", "https://api.example.org/pub/c3bot/feed"),
            FleetFeedPair.bases("https://c3-pvt.example.org/c3-public-api/", "https://api.example.org/pub", "/c3bot/feed"))
        assertFalse("blank addresses register nothing", FleetFeedPair.ensure(router, "", "http://localhost:1", "/c3bot/feed"))
        // an existing pair (Cloud Account's published one) is kept as it is
        router.set("http://127.0.0.1:9/c3-public-api", "http://localhost:8", EndpointPolicy.MESH_FIRST, listOf("/health", "/c3bot"))
        assertTrue(FleetFeedPair.ensure(router, "http://127.0.0.1:9/c3-public-api", "http://localhost:7", "/c3bot/feed"))
        assertTrue(router.routes(okhttp3.HttpUrl.Builder().scheme("http").host("127.0.0.1").port(9).encodedPath("/c3-public-api/health").build()))
    }

    /** The real build config: both feed addresses come from the fleet catalogue's c3-public-api entry (the c3-pvt tier for the public one). */
    @Test fun theBuildBakesBothAddressesFromTheCatalogue() {
        val decl = TopicsDecl.parse(Data.buildJson().getJSONObject("topics").toString())
        val svc = org.json.JSONObject(java.io.File("../../aa_cloud-superapp/data/fleet-endpoints.json").readText()).getJSONObject("fleet_endpoints").getJSONArray("services")
            .let { a -> (0 until a.length()).map { a.getJSONObject(it) }.single { it.optString("id") == decl.feedService } }
        assertEquals("c3-pvt.diegonmarcos.com", svc.getString("public_domain"))
        assertTrue((0 until svc.getJSONArray("route_paths").length()).map { svc.getJSONArray("route_paths").getString(it) }.contains(FleetFeedPair.routePath(decl.feedPath)))
        assertEquals("${svc.getString("public_scheme")}://${svc.getString("public_domain")}${svc.optString("public_path")}", BuildConfig.FEED_PUBLIC_URL)
        assertEquals("${svc.getString("mesh_scheme")}://${svc.getString("mesh_dns")}:${svc.getInt("mesh_port")}", BuildConfig.FEED_MESH_URL)
    }
}
