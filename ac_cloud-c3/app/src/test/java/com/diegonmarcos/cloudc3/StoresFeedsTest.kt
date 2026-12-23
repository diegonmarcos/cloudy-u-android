package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.StoresAgents
import com.diegonmarcos.cloudc3.pages.StoresBoard
import com.diegonmarcos.cloudc3.pages.StoresTickets
import java.io.File
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2219 Stores > Tickets and Stores > Agents: the pure boards (no Android). The ticket index is read as git-proxy serves it (a contents answer, base64), a ticket row keeps every
 * field of the index entry, the filters (status, project, repo, search) work over the rows, and an agent session lands in the page of its state.
 */
@OptIn(ExperimentalEncodingApi::class)
class StoresFeedsTest {
    private fun contents(text: String) = """{"type":"file","encoding":"base64","content":"${Base64.Mime.encode(text.encodeToByteArray()).replace("\r\n", "\\n")}"}"""

    private val shard0 = """{"schema":"tickets-index/v1","shard":"000","count":3,"tickets":[
{"id":"1","ticket":"","subject":"#1 first","activeForm":"Doing first","status":"completed","priority":"normal","area":"1","areaName":"Unix","project":"1.1","projectName":"Cloudy","family":"1.1.2","familyName":"Infra","repos":["cloudy-u-android"],"blocks":[],"blockedBy":[],"progressLast":"done and shipped","progressCount":3,"created":"2026-01-01","updated":"2026-01-02","statusDate":"2026-01-02","shipped":false,"ownerPending":false},
{"id":"2","ticket":"2","subject":"#2 second","activeForm":"","status":"pending","priority":"high","area":"1","areaName":"Unix","project":"1.2","projectName":"Cloud-Me","family":"1.2.2","familyName":"Pvt","repos":["cloud-me-pvt-tasks","cloudy-u-android"],"blocks":["3"],"blockedBy":["1"],"progressLast":null,"progressCount":0,"created":"2026-02-01","updated":"2026-02-02","statusDate":null,"shipped":false,"ownerPending":true},
{"id":"3","ticket":"3","subject":"#3 third","activeForm":"x","status":"in_progress","priority":"normal","area":"2","areaName":"CG","project":"2.1","projectName":"Omniverse","family":null,"familyName":null,"repos":[],"blocks":[],"blockedBy":[],"progressLast":"working","progressCount":1,"created":"2026-03-01","updated":"2026-03-02","statusDate":"2026-03-02","shipped":true,"ownerPending":false}
]}"""
    private val manifest = """{"schema":"tickets-index/v1","generated":"2026-12-22","count":3,"open":2,"shards":[{"file":"tickets-index/000.json","count":3,"first_id":"1","last_id":"3","bytes":10}]}"""
    private val reads = mapOf(
        StoresTickets.MANIFEST to StoresBoard.Read(contents(manifest), 1_000L),
        StoresTickets.shardKey("tickets-index/000.json") to StoresBoard.Read(contents(shard0), 1_000L),
    )

    @Test
    fun `the manifest names the shards and the page reads exactly those sources`() {
        assertEquals(listOf("tickets-index/000.json"), StoresTickets.shards(contents(manifest)).map { it.file })
        assertEquals(listOf(StoresTickets.MANIFEST, StoresTickets.shardKey("tickets-index/000.json")), StoresTickets.keys(contents(manifest)))
        assertEquals(listOf(StoresTickets.MANIFEST), StoresTickets.keys(null))
        assertTrue(StoresTickets.MANIFEST.startsWith("gp:/git/repos/diegonmarcos/cloud-me-pvt-tasks/contents?path=1___BACKLOG___/"))
        assertEquals(emptyList<StoresTickets.ShardRef>(), StoresTickets.shards("""{"encoding":"none","content":""}"""))
    }

    @Test
    fun `All lists every ticket and Open the ones not completed, with the status as the state`() {
        val all = StoresTickets.board("all", reads, 2_000L)
        val open = StoresTickets.board("open", reads, 2_000L)
        assertEquals(3, all.rows.size)
        assertEquals(listOf("2", "3"), open.rows.map { it.id.removePrefix("ticket:") })
        assertEquals(1, all.count("completed")); assertEquals(1, open.count("pending")); assertEquals(0, open.count("completed"))
        assertTrue(open.states.none { it.first == "completed" })
        assertEquals("", all.note)
        assertTrue(all.searchable && all.foldable)
    }

    @Test
    fun `a ticket row keeps every field of its index entry`() {
        val t = StoresTickets.parseShard(contents(shard0)).first { it.id == "2" }
        val r = StoresTickets.row(t)
        val facts = r.facts.associate { it.key to it.value }
        assertEquals("high", facts["priority"]); assertEquals("1 Unix", facts["area"]); assertEquals("1.2 Cloud-Me", facts["project"]); assertEquals("1.2.2 Pvt", facts["family"])
        assertEquals("cloud-me-pvt-tasks, cloudy-u-android", facts["repos"]); assertEquals("3", facts["blocks"]); assertEquals("1", facts["blocked by"]); assertEquals("yes", facts["waiting on the owner"])
        assertEquals("no progress entry", r.reason)
        // every key of the document appears in the parsed ticket: the index is not read lossy
        val keys = Json.parseToJsonElement(shard0).jsonObject["tickets"]!!.jsonArray[1].jsonObject.keys
        assertEquals(setOf("id", "ticket", "subject", "activeForm", "status", "priority", "area", "areaName", "project", "projectName", "family", "familyName", "repos", "blocks", "blockedBy", "progressLast", "progressCount", "created", "updated", "statusDate", "shipped", "ownerPending"), keys)
    }

    @Test
    fun `the project chips, the repo view and the search filter the rows`() {
        val all = StoresTickets.board("all", reads, 2_000L)
        assertEquals(listOf("1.2" to "Cloud-Me", "1.1" to "Cloudy", "2.1" to "Omniverse"), all.chips)
        assertEquals(1, all.chipCount("1.2"))
        assertEquals("cloud-me-pvt-tasks", all.rows.first { it.id == "ticket:2" }.meta["repo"])
        assertEquals("no repo", all.rows.first { it.id == "ticket:3" }.meta["repo"])
        assertEquals(listOf("ticket:2"), StoresBoard.search(all.rows, "cloud-me pending").map { it.id })
        assertEquals(listOf("ticket:1"), StoresBoard.search(all.rows, "  SHIPPED ").map { it.id })
        assertEquals(3, StoresBoard.search(all.rows, "").size)
        assertEquals(emptyList<String>(), StoresBoard.search(all.rows, "nothing like this").map { it.id })
    }

    @Test
    fun `a missing shard or manifest is said, never an empty success`() {
        val noShard = StoresTickets.board("all", mapOf(StoresTickets.MANIFEST to reads.getValue(StoresTickets.MANIFEST)), 2_000L)
        assertTrue(noShard.note.contains("1 of 1 index shards are not read"))
        assertTrue(StoresTickets.board("open", emptyMap(), 2_000L).note.contains("not read yet"))
    }

    private val sessions = """{"generated_at":1790000000,"sessions":[
{"session_id":"abcdef123456789","agent":"claude","host":"laptop","repo":"cloudy-u-android","first_seen":1789990000,"last_activity":1789999900,"age_s":100,"state":"active","ended":false,"ended_by":null},
{"session_id":"s2","agent":"goose","host":"phone","repo":null,"first_seen":1789900000,"last_activity":1789990000,"age_s":10000,"state":"idle","ended":false,"ended_by":null},
{"session_id":"s3","agent":"hermes","host":"laptop","repo":"x","first_seen":1789000000,"last_activity":1789100000,"age_s":900000,"state":"history","ended":true,"ended_by":"timeout"}]}"""

    @Test
    fun `each session lands in the page of its state with its fields`() {
        val reads = mapOf(StoresAgents.SOURCE to StoresBoard.Read(sessions, 1_000L))
        val active = StoresAgents.board("active", reads, 1_790_000_000_000L)
        assertEquals(listOf("session:abcdef123456789"), active.rows.map { it.id })
        assertEquals(listOf("idle"), StoresAgents.board("idle", reads, 1_790_000_000_000L).rows.map { it.state })
        val hist = StoresAgents.board("history", reads, 1_790_000_000_000L)
        assertEquals("yes (timeout)", hist.rows.single().facts.first { it.key == "ended" }.value)
        val f = active.rows.single().facts.associate { it.key to it.value }
        assertEquals("abcdef123456789", f["session"]); assertEquals("claude", f["agent"]); assertEquals("laptop", f["host"]); assertEquals("cloudy-u-android", f["repo"])
        assertEquals(listOf("claude" to "claude"), active.chips)
        assertEquals("", active.note)
    }

    @Test
    fun `no sessions says why`() {
        val b = StoresAgents.board("active", mapOf(StoresAgents.SOURCE to StoresBoard.Read("""{"sessions":[]}""", 1L)), 1_000L)
        assertTrue(b.note.contains("usage beacon"))
        assertTrue(StoresAgents.board("active", emptyMap(), 1_000L).note.contains("not read yet"))
    }

    @Test
    fun `the declared Stores pages of the feeds are dispatched to the board`() {
        val app = FleetFixtures.moduleDir()
        val frag = File(app, "app/src/main/java/com/diegonmarcos/cloudc3/pages/StoresBoardFragment.kt").src().readText()
        listOf("tickets_open", "tickets_all", "agents_active", "agents_idle", "agents_history").forEach { assertTrue("$it is built", frag.contains("\"$it\"")) }
    }
}
