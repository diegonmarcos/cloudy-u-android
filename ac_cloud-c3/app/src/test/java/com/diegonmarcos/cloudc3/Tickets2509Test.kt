package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.StoresBoard
import com.diegonmarcos.cloudc3.pages.StoresRoadmap
import com.diegonmarcos.cloudc3.pages.StoresTickets
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2509 Stores > Tickets (Summary, On Hold, Backlog, History) and Stores > RoadMaps: History keeps every field of the All page it replaces and its chips list exactly what
 * the former pages listed; the summary counts are the lists they open; the stage of a ticket that stores none follows the declared mapping.
 */
@OptIn(ExperimentalEncodingApi::class)
class Tickets2509Test {
    private fun contents(text: String) = """{"type":"file","encoding":"base64","content":"${Base64.Mime.encode(text.encodeToByteArray()).replace("\r\n", "\\n")}"}"""

    private fun entry(id: Int, status: String, more: String = "") =
        """{"id":"$id","subject":"#$id t","status":"$status","priority":"normal","area":"1","areaName":"Unix","project":"1.1","projectName":"Cloudy","familyName":"Android","repos":["cloudy-u-android"]$more}"""

    private val entries = listOf(
        entry(1, "pending", ""","roadmap":"libs""""),
        entry(2, "in_progress", ""","roadmap":"libs","ownerPending":true,"blockedBy":["1"]"""),
        entry(3, "on_hold", ""","roadmap":"talk","holdReason":"tokens short""""),
        entry(4, "BUILT", ""","roadmap":"talk","awaitingPhoneCheck":true,"easyWin":true"""),
        entry(5, "completed", ""","roadmap":"libs""""),
        entry(6, "completed"),
        entry(7, "pending", ""","roadmap":"no-such-item""""),
    )

    private fun reads(mapping: String = """{"in_progress":"doing","built":"post_tests","completed":"completed"}"""): Map<String, StoresBoard.Read> {
        val manifest = """{"schema":"tickets-index/v1","count":7,"roadmap":[{"id":"talk","title":"Communication","target":"","order":2,"depends":["libs"]},{"id":"libs","title":"Shared libs","target":"2027-02","order":1,"depends":[]}],""" +
            """"board":{"status_stage":$mapping,"views":[{"id":"items","label":"Items"},{"id":"project","label":"By project"}]},"shards":[{"file":"tickets-index/000.json","count":7}]}"""
        val shard = """{"schema":"tickets-index/v1","shard":"000","count":7,"tickets":[${entries.joinToString(",")}]}"""
        return mapOf(StoresTickets.MANIFEST to StoresBoard.Read(contents(manifest), 1_000L), StoresTickets.shardKey("tickets-index/000.json") to StoresBoard.Read(contents(shard), 1_000L))
    }

    private fun page(name: String) = StoresTickets.board(name, reads(), 2_000L)
    private fun ids(rows: List<StoresBoard.Row>) = rows.map { it.id.removePrefix("ticket:") }
    private fun holding(b: StoresBoard.Board, key: String, id: String) = b.rows.filter { id in it.meta["f_$key"].orEmpty().split(' ') }

    @Test
    fun `parity - History keeps every field, grouping, filter and line of the page it replaces`() {
        val b = page("history")
        assertEquals((1..7).map { "$it" }, ids(b.rows))
        val facts = listOf("id", "ticket", "status", "priority", "area", "project", "family", "repos", "blocks", "blocked by", "progress entries", "created", "updated", "status date", "shipped",
            "waiting on the owner", "active form", "effort", "complexity", "agent model", "agent slot", "batch", "assignment", "tags", "ticket file", "stage", "state", "stage switched", "commit")
        val meta = listOf("chip", "project", "repo", "status", "scope", "priority", "batch", "effort", "model", "ord_status", "ord_scope", "ord_priority", "ord_batch", "ord_effort", "ord_model",
            "flags", "f_stage", "f_state", "search", "file", "ticket")
        for (r in b.rows) {
            assertEquals("${r.id} facts", emptyList<String>(), facts - r.facts.map { it.key }.toSet())
            assertEquals("${r.id} meta", emptySet<String>(), meta.toSet() - r.meta.keys)
            assertTrue(r.id, r.sections.map { it.title }.containsAll(listOf("Last progress entry", "CI runs", "Description", "Blocked by", "Blocks")))
            assertEquals(StoresTickets.STAGES, r.choices)
        }
        assertEquals(listOf("group", "project", "repo", "status", "scope", "priority", "batch", "effort", "model"), b.views.map { it.first })
        assertTrue(b.searchable && b.foldable && b.chips.isNotEmpty())
        assertEquals(listOf("page", "stage", "state"), b.filters.map { it.first })
        assertEquals(StoresTickets.GROUPS, b.sections)
        // the former pages are the chips: each lists what the page listed
        assertEquals(listOf("Open", "Owner-pending", "Awaiting phone check", "Completed"), b.filters.first().second.map { it.second })
        assertEquals(listOf("1", "2", "3", "4", "7"), ids(holding(b, "page", "open")))
        assertEquals(listOf("2"), ids(holding(b, "page", "owner")))
        assertEquals(listOf("4"), ids(holding(b, "page", "phone")))
        assertEquals(listOf("5", "6"), ids(holding(b, "page", "done")))
        for ((old, _) in StoresTickets.LISTS) assertEquals(old, ids(page(old).rows), ids(holding(b, "page", old)))
    }

    @Test
    fun `On Hold says why, Backlog is every opened ticket not on hold, each row has its three badges and its roadmap item`() {
        val hold = page("hold")
        assertEquals(listOf("3"), ids(hold.rows))
        assertEquals("Hold: tokens short", hold.rows.single().reason)
        assertEquals(listOf("STATUS on_hold", "STAGE Idle", "STATE Green", "RoadMap: Communication"), hold.rows.single().badges)
        val backlog = page("backlog")
        assertEquals(listOf("1", "2", "4", "7"), ids(backlog.rows))
        assertEquals(StoresTickets.STAGES.dropLast(1), backlog.filters.first { it.first == "stage" }.second)
        assertTrue("an id that is no item reads as none", "No roadmap" in backlog.rows.last().badges)
    }

    @Test
    fun `every summary count is the list a tap on it opens`() {
        val b = page("summary")
        assertEquals("Summary: 7 tickets \u00B7 4 opened (Backlog) \u00B7 1 on hold", b.headline)
        assertEquals(listOf("Status", "Stage", "State", "Flags"), b.tiles.map { it.title })
        for (g in b.tiles) for (t in g.tiles) assertEquals("${g.key} ${t.id}", holding(b, g.key, t.id).size, t.count)
        fun count(key: String, id: String) = b.tiles.first { it.key == key }.tiles.first { it.id == id }.count
        assertEquals(1, count("status", "on_hold")); assertEquals(2, count("status", "completed"))
        assertEquals(2, count("sumstage", "idle")); assertEquals(2, count("sumstage", "completed"))
        assertEquals(1, count("flag", "owner")); assertEquals(1, count("flag", "phone")); assertEquals(1, count("flag", "batched")); assertEquals(1, count("flag", "blocked"))
    }

    @Test
    fun `the stage of a ticket that stores none is the declared one - mutant - another declaration moves it`() {
        fun stage(r: Map<String, StoresBoard.Read>) = StoresTickets.board("all", r, 2_000L).rows.first { it.id == "ticket:2" }.meta["f_stage"]
        assertEquals("doing", stage(reads()))
        assertEquals("compiling", stage(reads("""{"in_progress":"compiling"}""")))
        assertEquals("idle", stage(reads("{}")))
        assertNotEquals(stage(reads()), stage(reads("""{"in_progress":"post_tests"}""")))
    }

    @Test
    fun `RoadMaps adds each item's progress from its tickets and cuts the same tickets by the declared groupings`() {
        val b = StoresRoadmap.board("items", reads(), 2_000L)
        assertEquals(listOf("items", "project"), b.views.map { it.first })
        assertTrue(b.split && b.view == "items")
        val items = b.rows.filter { it.meta["v"] == "items" }
        assertEquals(listOf("Shared libs", "Communication", StoresRoadmap.NONE), items.map { it.title })
        assertEquals(listOf("done" to 1, "doing" to 1, "idle" to 1), items[0].bar)
        assertEquals(listOf("doing" to 1, "hold" to 1), items[1].bar)
        assertEquals(listOf("idle" to 1), items[2].bar) // the closed ticket with no item is history
        assertEquals(listOf("row:ticket:3", "row:ticket:4"), items[1].sections.first { it.title == "Tickets" }.lines.map { it.act }.sorted())
        assertTrue(b.linked.any { it.id == "ticket:3" })
        val project = b.rows.single { it.meta["v"] == "project" }
        assertEquals("Cloudy", project.title)
        assertEquals("6 tickets", project.metric)
        val timeline = StoresRoadmap.board("timeline", reads(), 2_000L)
        assertEquals(listOf("2027-02" to "Shared libs", "No target month" to "Communication"), timeline.rows.map { it.group to it.title })
        assertEquals(listOf("Shared libs"), timeline.rows[1].sections.first { it.title == "Depends on" }.lines.map { it.text })
    }
}
