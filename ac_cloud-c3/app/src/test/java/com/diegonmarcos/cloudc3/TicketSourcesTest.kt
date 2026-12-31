package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.cloud.C3Reply
import com.diegonmarcos.cloudc3.pages.StoresBoard
import com.diegonmarcos.cloudc3.pages.StoresTickets
import com.diegonmarcos.cloudc3.pages.StoreToken
import com.diegonmarcos.cloudc3.pages.TicketSources
import java.io.File
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2327 the ticket address chain (mesh, public bearer, GitHub with GH_TOKEN_REPO), the ETag, the kept copy, and the parser and filter counts on a copy of the real
 * index pages (test/fixtures/tickets-index-real: cloud-me-pvt-tasks 42d27472, up to 8 tickets per page, every key kept, the free text replaced).
 */
@OptIn(ExperimentalEncodingApi::class)
class TicketSourcesTest {
    private val path = StoresTickets.MANIFEST.removePrefix("gp:")
    private val answer = """{"type":"file","encoding":"base64","content":"e30="}"""
    private val asked = mutableListOf<List<String?>>()

    private fun env(bearer: String = "BEARER-SECRET", token: String = "GH-SECRET", reply: (String) -> C3Reply) = TicketSources.Env(
        "http://mesh:8123", "https://api.example", { bearer }, { token to if (token.isBlank()) "no token entered" else "" },
        { url, b, _, etag -> asked += listOf(url, b, etag); reply(url) },
    )
    private fun read(e: TicketSources.Env, body: String? = null, source: String = "", etag: String = "") = runBlocking { TicketSources.read(e, path, body, source, etag) }
    private val down = C3Reply(-1, "UnknownHostException", emptyMap())
    private fun ok(etag: String = "") = C3Reply(200, answer, if (etag.isBlank()) emptyMap() else mapOf("etag" to etag))

    @Test
    fun `the mesh answers first and no token leaves the app`() {
        val got = read(env { ok() })
        assertEquals("mesh", got.source); assertEquals(emptyList<String>(), got.tried)
        assertEquals(listOf<List<String?>>(listOf("http://mesh:8123" + path.removePrefix("/git"), null, null)), asked)
    }

    @Test
    fun `mesh down, the public route answers with the fleet bearer`() {
        val got = read(env { if ("mesh" in it) down else ok() })
        assertEquals("public", got.source)
        assertEquals(listOf<String?>("https://api.example$path", "BEARER-SECRET", null), asked[1])
        assertEquals(2, asked.size)
        assertTrue(got.tried.single().startsWith("mesh: unreachable (UnknownHostException"))
    }

    @Test
    fun `mesh and public down, GitHub answers and only it gets GH_TOKEN_REPO`() {
        val got = read(env { if ("api.github.com" in it) ok("W/\"a\"") else down })
        assertEquals("GitHub", got.source); assertEquals("W/\"a\"", got.etag)
        assertTrue((asked[2][0]!!).startsWith("https://api.github.com/repos/diegonmarcos/cloud-me-pvt-tasks/contents/1___BACKLOG___/1.1.Product-Backlog/dist/tickets-index.json"))
        assertEquals(listOf("GH-SECRET"), asked.filter { it[1] == "GH-SECRET" }.map { it[1] })
        assertTrue(asked.filter { "api.github.com" !in it[0]!! }.none { it[1] == "GH-SECRET" })
        assertEquals(listOf("mesh", "public"), got.tried.map { it.substringBefore(':') })
    }

    @Test
    fun `all down says one line per source with its reason and never a token`() {
        val got = read(env { if ("api.example" in it) C3Reply(401, "no", emptyMap()) else down })
        assertNull(got.body)
        assertEquals(listOf("mesh", "public", "GitHub"), got.tried.map { it.substringBefore(':') })
        assertTrue(got.tried[1].contains("HTTP 401"))
        assertTrue(got.tried.none { "SECRET" in it })
        val none = read(env(bearer = "", token = "") { down })
        assertTrue(none.tried[1].contains("no fleet bearer")); assertEquals("GitHub: no token entered", none.tried[2])
    }

    @Test
    fun `a sign-in page is not an answer and a GitHub directory reads as entries`() {
        val got = read(env { if ("api.github.com" in it) C3Reply(200, """[{"type":"file","name":"a.png","path":"p/a.png","size":1}]""", emptyMap()) else C3Reply(200, "<html>sign in</html>", emptyMap()) })
        assertEquals("GitHub", got.source)
        assertEquals(listOf("a.png"), StoresTickets.assets(got.body).map { it.name })
        assertEquals("mesh: unreadable answer", got.tried[0])
    }

    @Test
    fun `the ETag goes back only to the source that gave it and a 304 keeps the copy`() {
        val got = read(env { if ("api.github.com" in it) C3Reply(304, "", emptyMap()) else down }, answer, "GitHub", "W/\"a\"")
        assertEquals(answer, got.body); assertEquals("W/\"a\"", got.etag); assertEquals("GitHub", got.source)
        assertEquals(listOf(null, null, "W/\"a\""), asked.map { it[2] })
    }

    // ── #2435 Cloud Drive's clone ──

    private fun driven(drive: C3Reply, net: (String) -> C3Reply = { ok() }) = TicketSources.Env("http://mesh:8123", "https://api.example", { "BEARER-SECRET" }, { "GH-SECRET" to "" },
        { url, b, _, etag -> asked += listOf(url, b, etag); net(url) }, { rel -> asked += listOf("drive", rel, null); drive })

    @Test
    fun `Cloud Drive's clone answers first and no network is asked`() {
        val got = read(driven(C3Reply(200, answer, emptyMap())))
        assertEquals("Cloud Drive", got.source); assertEquals(emptyList<String>(), got.tried)
        assertEquals(listOf<List<String?>>(listOf("drive", "1___BACKLOG___/1.1.Product-Backlog/dist/tickets-index.json", null)), asked)
        assertEquals("4___ASSETS___/7/a #1 100%.png", StoresTickets.relOf(StoresTickets.assetKey("4___ASSETS___/7/a #1 100%.png")))
    }

    @Test
    fun `a file the clone does not hold is not looked for on the network`() {
        val got = read(driven(C3Reply(404, "HTTP 404: not in the clone", emptyMap())))
        assertNull(got.body); assertEquals(listOf("Cloud Drive: HTTP 404"), got.tried); assertEquals(1, asked.size)
    }

    @Test
    fun `without a clone the network routes are the fallback and Drive's reason is said first`() {
        val got = read(driven(C3Reply(-1, "no clone of cloud-me-pvt-tasks", emptyMap())))
        assertEquals("mesh", got.source)
        assertEquals(listOf("Cloud Drive: no clone of cloud-me-pvt-tasks"), got.tried)
    }

    @Test
    fun `the page shows the clone's commit and age, a button only without a sign-in, and never a count of nothing`() {
        fun page(state: String, shards: Boolean = true) = StoresTickets.board("open", (if (shards) reads() else reads().filterKeys { it == StoresTickets.MANIFEST }) +
            (TicketSources.DRIVE_STATE to StoresBoard.Read(state, 1_000L)), 7_200_000L)
        val cloned = page("""{"ok":true,"cloned":true,"commit":"0123456789abcdef","synced_ms":3600000}""")
        assertTrue(cloned.sources.toString(), cloned.sources.any { it.startsWith("source: clone commit 01234567, last pull 1h ago") })
        assertEquals("", cloned.button)
        assertTrue(page("""{"cloned":true,"pull_error":"conflict"}""").sources.contains("Cloud Drive pull failed: conflict"))
        assertEquals("Sign in to GitHub in Cloud Drive", page("""{"cloned":false,"signed_in":false}""").button)
        assertEquals("", page("""{"cloned":false,"cloning":true}""").button)
        assertEquals("", page("""{"cloned":false,"error":"not installed"}""").button)
        assertEquals("Open tickets (not read)", page("""{"cloned":false}""", shards = false).headline)
    }

    // ── the real pages ──

    private val dir get() = File(FleetFixtures.moduleDir(), "test/fixtures/tickets-index-real")
    private fun contents(text: String) = """{"type":"file","encoding":"base64","content":"${Base64.Mime.encode(text.encodeToByteArray()).replace("\r\n", "\\n")}"}"""
    private val manifest get() = contents(File(dir, "tickets-index.json").readText())
    private fun reads(): Map<String, StoresBoard.Read> = mapOf(StoresTickets.MANIFEST to StoresBoard.Read(manifest, 1_000L, source = "mesh")) +
        StoresTickets.shards(manifest).associate { StoresTickets.shardKey(it.file) to StoresBoard.Read(contents(File(dir, it.file.substringAfter('/')).readText()), 1_000L, source = "mesh") }

    @Test
    fun `every page of the real index parses with every key and the filter counts are right`() {
        val refs = StoresTickets.shards(manifest)
        assertEquals(7, refs.size)
        refs.forEach { r ->
            val text = File(dir, r.file.substringAfter('/')).readText()
            assertEquals(r.file, r.count, StoresTickets.parseShard(contents(text)).size)
            Json.parseToJsonElement(text).jsonObject["tickets"]!!.jsonArray.forEach { e ->
                val known = setOf("id", "ticket", "subject", "activeForm", "status", "priority", "area", "areaName", "project", "projectName", "family", "familyName", "repos", "blocks", "blockedBy",
                    "progressLast", "progressCount", "created", "updated", "statusDate", "shipped", "ownerPending", "effort", "complexity", "agentModel", "agentSlot", "batch", "icon", "note", "tags", "file")
                assertEquals(emptySet<String>(), e.jsonObject.keys - known)
            }
        }
        val pages = StoresTickets.PAGES.associate { it.first to StoresTickets.board(it.first, reads(), 2_000L) }
        assertEquals(mapOf("open" to 22, "all" to 52, "owner" to 9, "phone" to 5, "done" to 30, "summary" to 52, "hold" to 0, "backlog" to 22, "history" to 52), pages.mapValues { it.value.rows.size })
        val all = pages.getValue("all")
        assertEquals("All tickets (52)", all.headline)
        assertEquals(listOf(30, 8, 7, 5, 2), listOf("completed", "owner_pending", "in_progress", "built", "pending").map { all.count(it) })
        assertEquals(listOf(12, 12, 4), listOf("high", "blocked", "batched").map { all.flagCount(it) })
        assertEquals(listOf(44, 6, 2), listOf("1.1", "1.2", "0").map { all.chipCount(it) })
        assertEquals(listOf("source: mesh"), all.sources)
    }

    @Test
    fun `all sources down shows the kept copy with its age, and with no copy says why instead of an empty list`() {
        val failed = listOf("mesh: unreachable (x)", "public: HTTP 401", "GitHub: no token entered")
        val kept = reads().mapValues { StoresBoard.keep(it.value, null, failed.joinToString("; "), 7_300_000L, tried = failed) }
        val b = StoresTickets.board("all", kept, 7_300_000L)
        assertEquals(52, b.rows.size)
        assertEquals(listOf("source: kept copy, read from mesh") + failed, b.sources)
        assertEquals(emptyList<String>(), b.stamp.errors)
        assertTrue(StoresBoard.stampText(b.stamp, 7_300_000L).contains("2h ago"))
        val none = StoresTickets.board("all", mapOf(StoresTickets.MANIFEST to StoresBoard.keep(null, null, "x", 1L, tried = failed)), 2L)
        assertEquals("All tickets (not read)", none.headline)
        failed.forEach { assertTrue(it, it in none.empty) }
    }

    @Test
    fun `the public route comes from the declared routes and every ticket key takes the chain`() {
        assertEquals("https://api.diegonmarcos.com", TicketSources.publicBase(com.diegonmarcos.cloudc3.pages.RoutesTableModel.parse(Json.parseToJsonElement(File(FleetFixtures.moduleDir(), "data/routes.json").readText()))))
        assertTrue(listOf(StoresTickets.MANIFEST, StoresTickets.shardKey("tickets-index/000.json"), StoresTickets.fileKey("tasks/s/1.json"), StoresTickets.assetsKey("1")).all { StoresTickets.isTicketKey(it) })
        assertTrue(!StoresTickets.isTicketKey("gp:/git/ci/queues"))
    }

    @Test
    fun `Cloud Store's door is signature protected, answers only Cloud C3 and speaks the same names`() {
        val store = File(FleetFixtures.moduleDir().parentFile, "ac_cloud-store/app/src/main")
        val provider = File(store, "AndroidManifest.xml").readText().substringAfter("android:name=\".FleetTokenProvider\"").substringBefore("/>")
        assertTrue("android:authorities=\"${StoreToken.AUTHORITY}\"" in provider)
        assertTrue("android:permission=\"com.diegonmarcos.cloud.permission.CONSTELLATION_DATA\"" in provider)
        val src = File(store, "java/com/diegonmarcos/cloudstore/FleetTokenProvider.kt").readText()
        assertTrue("callingPackage != CALLER) return null" in src)
        listOf("METHOD = \"${StoreToken.METHOD}\"", "KEY = \"${StoreToken.KEY}\"", "CALLER = \"com.diegonmarcos.cloudc3\"").forEach { assertTrue(it, it in src) }
    }
}
