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

    // ── #2274 ──

    /** The row facts of #2219, frozen: none may leave the sheet. */
    private val factsBefore = listOf("id", "status", "priority", "area", "project", "family", "repos", "blocks", "blocked by", "progress entries", "created", "updated", "status date", "shipped", "waiting on the owner", "active form")

    @Test
    fun `field parity - every fact, section, filter and view of the previous Tickets page is still there`() {
        val all = StoresTickets.board("all", reads, 2_000L)
        all.rows.forEach { r -> assertEquals(emptyList<String>(), factsBefore - r.facts.map { it.key }.toSet()) }
        all.rows.forEach { r -> assertTrue(r.sections.any { it.title == "Last progress entry" }) }
        assertEquals(emptyList<Pair<String, String>>(), listOf("project" to "By project", "repo" to "By repo") - all.views.toSet())
        assertEquals(listOf("group", "project", "repo", "status", "scope", "priority", "batch", "effort", "model"), all.views.map { it.first })
        assertTrue(all.searchable && all.chips.isNotEmpty())
        // every view has a group key on every row (the default view is the row's own group)
        all.views.drop(1).forEach { (v, _) -> all.rows.forEach { assertTrue("$v of ${it.id}", !it.meta[v].isNullOrBlank()) } }
        assertEquals(1, all.flagCount("high")); assertEquals(1, all.flagCount("blocked"))
    }

    @Test
    fun `every status has its state and the pages Owner-pending, Awaiting phone check and Completed list their tickets`() {
        assertEquals("shipped", StoresTickets.stateOf("SHIPPED (awaiting owner phone check); listener not deployed"))
        assertEquals("completed", StoresTickets.stateOf("DONE"))
        assertEquals("owner_pending", StoresTickets.stateOf("owner-pending"))
        assertEquals("other", StoresTickets.stateOf("blocked"))
        // #2311 the delivery states: each has a chip; BUILT and ON DEVICE await the phone, ACCEPTED is closed
        assertEquals(listOf("built", "on_device", "accepted"), listOf("BUILT", "ON DEVICE", "ACCEPTED").map { StoresTickets.stateOf(it) })
        assertEquals(emptyList<String>(), listOf("built", "on_device", "accepted") - StoresTickets.STATES.map { it.first }.toSet())
        fun at(status: String) = StoresTickets.parseShard(contents(shard0)).first { it.id == "2" }.copy(status = status)
        assertEquals(listOf(true, true, false), listOf("BUILT", "ON DEVICE", "ACCEPTED").map { StoresTickets.inPage("phone", at(it)) })
        assertEquals(listOf(false, false, true), listOf("BUILT", "ON DEVICE", "ACCEPTED").map { StoresTickets.inPage("done", at(it)) })
        fun ids(page: String) = StoresTickets.board(page, reads, 2_000L).rows.map { it.id.removePrefix("ticket:") }
        assertEquals(listOf("2"), ids("owner")); assertEquals(listOf("3"), ids("phone")); assertEquals(listOf("1"), ids("done"))
    }

    // ── #2480 status groups ──

    /** Every stored status (with the refinement its ticket may carry) and the one group it shows in. */
    private val grouping = listOf(
        Triple("pending", "" to "", "0 Idle"), Triple("in_progress", "" to "", "1a Doing"),
        Triple("owner-pending", "" to "question", "1b Issues Questions"), Triple("owner-pending", "" to "action", "1c Issues Actions"), Triple("owner-pending", "" to "", "1c Issues Actions"),
        Triple("in_progress", "lint" to "", "2 Linters & Testers Pre"), Triple("in_progress", "compile" to "", "3 Compiling"), Triple("in_progress", "post_test" to "", "4 Testers Post"),
        Triple("BUILT", "" to "", "5 Completed"), Triple("BUILT", "post_test" to "", "5 Completed"), Triple("ON DEVICE", "" to "", "5 Completed"), Triple("ACCEPTED", "" to "", "5 Completed"),
        Triple("SHIPPED (awaiting owner phone check)", "" to "", "5 Completed"), Triple("completed", "" to "", "5 Completed"), Triple("DONE", "" to "", "5 Completed"),
        Triple("blocked", "" to "", "Other status"),
    )

    /** What the grouped page lost against the flat one: a ticket not in exactly one group, a count that does not add up, a row without its raw status. */
    private fun groupingFaults(b: StoresBoard.Board, expected: Map<String, String>): List<String> {
        val ids = expected.keys.toList()
        val groups = StoresBoard.sectioned(b.sections, StoresBoard.grouped(b.rows))
        val listed = groups.flatMap { g -> g.second.map { it.id } }
        return ids.filter { id -> listed.count { it == "ticket:$id" } != 1 }.map { "$it not in exactly one group" } +
            groups.flatMap { (name, rows) -> rows.filter { expected[it.id.removePrefix("ticket:")] != name }.map { "${it.id} in the wrong group $name" } } +
            listOfNotNull("counts do not sum to the total".takeIf { groups.sumOf { it.second.size } != ids.size }) +
            b.rows.filter { r -> val raw = r.facts.first { it.key == "status" }.value; raw !in r.badges || raw !in r.chips }.map { "${it.id} lost its status chip" }
    }

    @Test
    fun `every stored status lands in exactly one group and nothing of the flat page is lost`() {
        assertEquals(emptyList<String>(), grouping.filter { (s, m, g) -> StoresTickets.groupOf(s, m.first, m.second) != g }.map { "${it.first} ${it.second} -> ${StoresTickets.groupOf(it.first, it.second.first, it.second.second)}" })
        val entries = grouping.mapIndexed { n, (s, m, _) -> """{"id":"$n","subject":"#$n t","status":"$s","stage":"${m.first}","issueKind":"${m.second}","projectName":"Cloudy","project":"1.1"}""" }
        val shard = """{"schema":"tickets-index/v1","shard":"000","count":${entries.size},"tickets":[${entries.joinToString(",")}]}"""
        val b = StoresTickets.board("all", reads + (StoresTickets.shardKey("tickets-index/000.json") to StoresBoard.Read(contents(shard), 1_000L)), 2_000L)
        val ids = grouping.mapIndexed { n, g -> n.toString() to g.third }.toMap()
        assertEquals(emptyList<String>(), groupingFaults(b, ids))
        val groups = StoresBoard.sectioned(b.sections, StoresBoard.grouped(b.rows))
        assertEquals(StoresTickets.GROUPS + "Other status", groups.map { it.first })
        assertEquals(listOf(1, 1, 1, 2, 1, 1, 1, 7, 1), groups.map { it.second.size })
        // the project grouping of the previous page is still a view, and no raw status, fact or filter pill went away
        assertEquals(listOf("Cloudy"), b.rows.map { it.meta["project"] }.distinct())
        assertEquals(grouping.map { it.first }, b.rows.map { r -> r.facts.first { it.key == "status" }.value })
        assertEquals(emptyList<String>(), listOf("stage", "issue kind", "installed version", "screenshot") - b.rows.first().facts.map { it.key }.toSet())
        assertEquals(StoresTickets.STATES.map { it.first }.filter { s -> b.rows.any { it.state == s } }, b.states.map { it.first })
        // mutants: a dropped status, a wrong group, a missing chip
        assertTrue(groupingFaults(b.copy(rows = b.rows.drop(1)), ids).isNotEmpty())
        assertTrue(groupingFaults(b.copy(rows = b.rows.map { if (it.id == "ticket:0") it.copy(group = StoresTickets.GROUPS[1]) else it }), ids).isNotEmpty())
        assertTrue(groupingFaults(b.copy(rows = b.rows.map { it.copy(badges = emptyList()) }), ids).isNotEmpty())
    }

    @Test
    fun `a BUILT ticket is Completed and its phone check is a badge, never a group`() {
        val t = StoresTickets.parseShard(contents(shard0)).first { it.id == "2" }.copy(status = "BUILT", stage = "post_test")
        assertEquals("5 Completed", t.section)
        assertEquals(listOf("BUILT", "phone check pending"), StoresTickets.row(t).badges)
        assertEquals(listOf("ON DEVICE", "on phone 1.2"), StoresTickets.row(t.copy(status = "ON DEVICE", installedVersion = "1.2")).badges)
        assertEquals(listOf("ACCEPTED", "phone checked"), StoresTickets.row(t.copy(status = "ACCEPTED", screenshot = "4___ASSETS___/2/a.jpg")).badges)
        assertEquals(listOf("pending"), StoresTickets.row(t.copy(status = "pending")).badges)
    }

    private val shard9 = """{"schema":"tickets-index/v1","shard":"000","count":2,"tickets":[
{"id":"4","subject":"#4 four","status":"pending","repos":["cloudy-u-android","cloudy-u-containers"],"blocks":["5"],"blockedBy":[],"file":"tasks/s/4.json"},
{"id":"5","subject":"#5 five","status":"completed","repos":[],"blocks":[],"blockedBy":["4"],"file":"tasks/s/5.json"}]}"""
    private val doc = """{"id":"4","subject":"#4 four","description":"What is wrong.\n\nWhat is wanted.","status":"pending","activeForm":"a","blocks":["5"],"blockedBy":[],"owner":"x",
"metadata":{"progress":"2026-12-01 opened | 2026-12-02 cloudy-u-containers 2e6c8a04 and 5d2c4e34f done","scope":{"area":"1"},"phone_check":"pending"}}"""
    private val manifest9 = """{"schema":"tickets-index/v1","shards":[{"file":"tickets-index/000.json","count":2}],"text":[{"file":"tickets-text/open-000.json","kind":"open","count":1},{"file":"tickets-text/done-000.json","kind":"done","count":1}]}"""
    private val reads9 = mapOf(
        StoresTickets.MANIFEST to StoresBoard.Read(contents(manifest9), 1_000L),
        StoresTickets.shardKey("tickets-index/000.json") to StoresBoard.Read(contents(shard9), 1_000L),
    )

    @Test
    fun `an opened ticket shows its whole file, the dated timeline, links, commits and assets`() {
        val listing = """{"type":"dir","entries":[{"type":"file","name":"a.jpg","path":"4___ASSETS___/4/a.jpg","size":2048,"html_url":"https://github.com/x"},{"type":"dir","name":"d","path":"4___ASSETS___/4/d"}]}"""
        val opened = reads9 + (StoresTickets.fileKey("tasks/s/4.json") to StoresBoard.Read(contents(doc), 1_000L)) + (StoresTickets.assetsKey("4") to StoresBoard.Read(listing, 1_000L))
        val r = StoresTickets.board("open", opened, 2_000L).rows.single()
        val sections = r.sections.associate { s -> s.title to s.lines.map { it.text } }
        assertEquals(listOf("What is wrong.", "What is wanted."), sections["Description"])
        assertEquals(listOf("2026-12-01", "2026-12-02"), StoresTickets.timeline(listOf("2026-12-01 a | 2026-12-02 b")).map { it.date })
        assertEquals(2, sections.getValue("Progress timeline").size)
        assertEquals("row:ticket:5", r.sections.first { it.title == "Blocks" }.lines.single().act)
        val commits = r.sections.first { it.title == "Commits" }.lines.map { it.url }
        assertEquals(listOf("https://github.com/diegonmarcos/cloudy-u-containers/commit/2e6c8a04", "https://github.com/diegonmarcos/cloudy-u-containers/commit/5d2c4e34f"), commits)
        assertEquals("4___ASSETS___/4/a.jpg", r.meta["assets"])
        val facts = r.facts.associate { it.key to it.value }
        assertEquals("x", facts["file.owner"]); assertEquals("pending", facts["metadata.phone_check"]); assertTrue("metadata.scope" in facts)
        // the Completed ticket it blocks is not listed on Open but can be opened
        assertTrue(StoresTickets.board("open", opened, 2_000L).linked.any { it.id == "ticket:5" })
    }

    @Test
    fun `a search reads the text shards of the page and finds words of the description`() {
        assertEquals(3, StoresTickets.keys(contents(manifest9), "open", true).size)
        assertEquals(4, StoresTickets.keys(contents(manifest9), "all", true).size)
        assertEquals(2, StoresTickets.keys(contents(manifest9), "open", false).size)
        val text = """{"schema":"tickets-text/v1","count":1,"tickets":[{"id":"4","text":"Zebra crossing"}]}"""
        val b = StoresTickets.board("open", reads9 + (StoresTickets.shardKey("tickets-text/open-000.json") to StoresBoard.Read(contents(text), 1_000L)), 2_000L)
        assertEquals(listOf("ticket:4"), StoresBoard.search(b.rows, "zebra").map { it.id })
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

    private val nestedSessions = """{"sessions":[
{"session_id":"p1","kind":"session","agent":"claude","host":"vm","repo":"git-repos-master","first_seen":1789990000,"last_activity":1789999990,"state":"active","ended":false,"subagent_count":3,"subagents":[
 {"agent_id":"a1","agent_type":"Explore","repo":"cloudy-u-android","status":"working","tool":"Bash","started_at":1789999000,"last_activity":1789999990,"state":"active","ended":false},
 {"agent_id":"a2","agent_type":"general-purpose","status":"started","started_at":1789999100,"last_activity":1789999980,"state":"active","ended":false},
 {"agent_id":"a3","agent_type":"Explore","status":"completed","started_at":1789999000,"last_activity":1789999500,"state":"history","ended":true}]}]}"""

    @Test
    fun `subagents are nested under their session and counted with it`() {
        val reads = mapOf(StoresAgents.SOURCE to StoresBoard.Read(nestedSessions, 1_000L))
        val active = StoresAgents.board("active", reads, 1_790_000_000_000L)
        assertEquals("Active 3 (1 session \u00B7 2 subagents)", active.headline)
        assertEquals(3, active.count("active"))
        val session = active.rows.single()
        assertEquals(listOf("subagent:p1:a1", "subagent:p1:a2"), session.children.map { it.id })
        assertTrue(session.reason, session.reason.endsWith(", 2 running of 3 subagents this session"))
        // #2435 a subagent waiting on its own background command is running, and says so
        val waiting = StoresAgents.board("active", mapOf(StoresAgents.SOURCE to StoresBoard.Read(nestedSessions.replace("\"status\":\"started\"", "\"status\":\"waiting\""), 1_000L)), 1_790_000_000_000L)
        assertTrue(waiting.rows.single().children.single { it.id == "subagent:p1:a2" }.reason.endsWith("(waiting on its own background work)"))
        val f = session.children.first().facts.associate { it.key to it.value }
        assertEquals("Explore", f["type"]); assertEquals("active", f["state"]); assertEquals("cloudy-u-android", f["repo"]); assertEquals("vm", f["host"])
        listOf("description", "started", "last activity").forEach { assertTrue(it, it in f) }
        // every field the session row had before (#2219) is still there
        val old = listOf("session", "agent", "host", "repo", "state", "first seen", "last activity", "ended")
        assertEquals(old, session.facts.map { it.key }.filter { it in old })
        // a finished subagent is on the History page, under its still active session, and only it is counted
        val history = StoresAgents.board("history", reads, 1_790_000_000_000L)
        assertEquals("History 1 (0 sessions \u00B7 1 subagent)", history.headline)
        assertEquals(listOf("subagent:p1:a3"), history.rows.single().children.map { it.id })
        assertEquals(1, history.count("history"))
        assertTrue(StoresAgents.board("idle", reads, 1_790_000_000_000L).rows.isEmpty())
    }

    @Test
    fun `by host, repo and type and the search reach the nested rows`() {
        val b = StoresAgents.board("active", mapOf(StoresAgents.SOURCE to StoresBoard.Read(nestedSessions, 1_000L)), 1_790_000_000_000L)
        assertEquals(listOf("all", "host", "repo", "type"), b.views.map { it.first })
        assertEquals(setOf("session", "Explore", "general-purpose"), b.all.map { it.meta.getValue("type") }.toSet())
        val found = StoresBoard.nested(b.rows, null, "general-purpose") { true }.single()
        assertEquals(listOf("subagent:p1:a2"), found.children.map { it.id })
        // a1 runs in cloudy-u-android; a2 names no repo, so it takes its session's: only the matching child stays (nested's declared rule)
        assertEquals(listOf("subagent:p1:a2"), StoresBoard.nested(b.rows, "active", "git-repos-master") { true }.single().children.map { it.id })
        assertTrue(StoresBoard.nested(b.rows, null, "nothing like this") { true }.isEmpty())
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
        listOf("tickets_open", "tickets_all", "tickets_owner", "tickets_phone", "tickets_done", "agents_active", "agents_idle", "agents_history").forEach { assertTrue("$it is built", frag.contains("\"$it\"")) }
    }
}
