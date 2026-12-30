package com.diegonmarcos.cloudagenda

import com.diegonmarcos.cloudagenda.agent.ExtractionProtocol
import com.diegonmarcos.cloudagenda.agent.GatewayHealth
import com.diegonmarcos.cloudagenda.data.Backlog
import com.diegonmarcos.cloudagenda.data.BacklogTicket
import com.diegonmarcos.cloudagenda.data.CheckItem
import com.diegonmarcos.cloudagenda.data.MockStatus
import com.diegonmarcos.cloudagenda.data.MockTask
import com.diegonmarcos.cloudagenda.data.MockTasks
import com.diegonmarcos.cloudagenda.data.Node
import com.diegonmarcos.cloudagenda.data.NoteCard
import com.diegonmarcos.cloudagenda.data.NotePage
import com.diegonmarcos.cloudagenda.data.NoteSection
import com.diegonmarcos.cloudagenda.data.Notebook
import com.diegonmarcos.cloudagenda.data.NotesData
import com.diegonmarcos.cloudagenda.data.NotesDecl
import com.diegonmarcos.cloudagenda.data.NotesJson
import com.diegonmarcos.cloudagenda.data.ProposalKind
import com.diegonmarcos.cloudagenda.data.SampleProjects
import com.diegonmarcos.cloudagenda.data.Structure
import com.diegonmarcos.cloudagenda.data.TripBlock
import com.diegonmarcos.cloudagenda.data.TripLink
import com.diegonmarcos.cloudagenda.data.TripRoadmap
import com.diegonmarcos.cloudagenda.data.parse
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * #2490 the data layer moved from org.json to kotlinx.serialization: every field each parser read before is read the same now.
 * The "old" side here is the org.json reading this app shipped with, run over the same real files.
 */
@RunWith(RobolectricTestRunner::class)
class OrgJsonParityTest {
    private fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun JSONArray?.texts(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }

    private fun text(path: String) = File(path).readText()

    @Test fun `the mock fixture reads field for field`() {
        val raw = text("src/debug/assets/mock-tasks.json")
        val old = JSONObject(raw).optJSONArray("items").objs().map { o ->
            MockTask(
                o.getString("id"), o.optString("kind"), o.optString("title"), o.optString("subject"), MockStatus.of(o.optString("status")),
                if (o.has("startDay")) o.optInt("startDay") else null, o.optInt("days", 1), o.optInt("progress", 0),
                o.optString("parent").ifBlank { null }, o.optString("detail"), o.optString("project"), o.optString("category"),
            )
        }
        assertEquals(old, MockTasks.parse(raw))
    }

    @Test fun `the sample projects and the calendar configs read field for field`() {
        val raw = text("src/main/assets/projects.json")
        val old = JSONObject(raw).optJSONArray("samples").objs().map { o ->
            listOf(o.getString("id"), o.getString("name"), o.optInt("startOffset", 0)) to o.optJSONArray("lists").objs().map { l ->
                l.getString("name") to l.optJSONArray("tasks").objs().map { t ->
                    listOf(t.getString("name"), t.optInt("start"), t.optInt("days", 1), t.optString("location"), t.optString("status"), t.optString("details"))
                }
            }
        }
        val new = SampleProjects.parse(raw).map { p ->
            listOf(p.id, p.name, p.startOffset) to p.lists.map { l ->
                l.name to l.tasks.map { t -> listOf(t.name, t.start, t.days, t.location, t.status.id, t.details) }
            }
        }
        assertEquals(old, new)
        val configs = JSONObject(raw).getJSONObject("configs")
        val parsed = SampleProjects.parseConfigs(raw)
        for (name in configs.keys()) {
            val c = configs.getJSONObject(name)
            assertEquals(name, c.optString("calendar_mode").ifBlank { null }, parsed.of(name)?.calendarMode)
            assertEquals(name, c.optJSONArray("lane_order").texts(), parsed.of(name)?.laneOrder)
        }
    }

    @Test fun `the trip roadmap reads field for field`() {
        val raw = text("src/main/assets/trip-roadmap.json")
        fun link(o: JSONObject) = TripLink(o.optString("label").ifBlank { o.optString("title") }, o.optString("subtitle"), o.optString("icon"), o.optString("accent"), o.optString("target"))
        val root = JSONObject(raw)
        val apps = root.getJSONObject("apps").let { a -> a.keys().asSequence().associateWith { a.optString(it) } }
        val blocks = root.optJSONArray("blocks").objs().mapNotNull { b ->
            when (b.optString("kind")) {
                "link_grid" -> TripBlock.Grid(b.optString("title"), b.optString("subtitle"), b.optJSONArray("links").objs().map { link(it) })
                "note" -> TripBlock.Note(b.optString("title"), b.optString("body"))
                "cards" -> TripBlock.Cards(b.optJSONArray("items").objs().map { link(it) })
                else -> null
            }
        }
        val new = TripRoadmap.parse(raw)
        assertEquals(apps, new.apps)
        assertEquals(blocks, new.blocks)
    }

    @Test fun `the vault and registry trees read node for node`() {
        val rows = text("../test/data/vault-rows.synthetic.json")
        val outline = text("../../ac_cloud-me/data/repos/repos.outline.json")
        val decl = text("../../ac_cloud-me/build.json")
        fun chip(o: JSONObject): Node = Node(o.optString("label"), o.optJSONArray("children").objs().map { chip(it) })
        fun row(id: String) = JSONObject(rows).optJSONArray("rows").objs().firstOrNull { it.optString("id") == id }?.optJSONArray("chips").objs().map { chip(it) }
        fun label(o: JSONObject) = o.optString("label").ifBlank { o.optString("name") }
        fun families(n: JSONObject): List<Node> = n.optJSONArray("children").objs().filter { it.optString("kind") == "family" }.map { Node(label(it), families(it)) }
        val projects = JSONObject(outline).optJSONArray("areas").objs().filter { "lnktree" in it.optJSONArray("show_in").texts() }
            .map { a -> Node(label(a), a.optJSONArray("children").objs().filter { it.optString("kind") == "project" }.map { Node(label(it), families(it)) }) }
        val new = Structure.parse(rows, outline, decl)
        assertEquals(row("inboxes"), new.tree("inboxes"))
        assertEquals(row("library"), new.tree("library"))
        assertEquals(projects, new.tree("projects"))
        val backlogs = new.tree("backlogs")
        val roadmaps = backlogs.last()
        assertEquals(row("backlogs"), backlogs.dropLast(1).takeLast(row("backlogs").size))
        assertEquals(row("roadmaps"), roadmaps.children.takeLast(row("roadmaps").size))
    }

    @Test fun `the backlog tickets read field for field`() {
        val raw = text("src/debug/assets/backlog-fixture.json")
        val old = JSONObject(raw).optJSONArray("tickets").objs().map { o ->
            val scope = o.optJSONObject("metadata")?.optJSONObject("scope")
            val names = scope?.optJSONObject("names")
            BacklogTicket(
                o.optString("id"), o.optString("subject"), o.optString("status"), scope?.optString("project").orEmpty(), scope?.optString("family").orEmpty(),
                names?.optString("project").orEmpty(), names?.optString("family").orEmpty(), scope?.optJSONArray("repos").texts(),
            )
        }.filter { it.id.isNotBlank() }
        val new = Backlog.parseFixture(raw)
        assertEquals(old, new.tickets)
        val assets = JSONObject(raw).optJSONArray("assets").objs().map { Backlog.assetEntry(it.getString("path"), it.optLong("size"), 0L) }
        assertEquals(assets, new.assets)
    }

    @Test fun `the notes declaration reads field for field`() {
        val raw = text("../data/notes/notes.json")
        val j = JSONObject(raw)
        val d = NotesDecl.parse(raw)
        assertEquals(j.optJSONObject("store")?.optString("key"), d.prefsKey)
        assertEquals(j.optJSONArray("columns").objs().map { it.getInt("min_dp") to it.getInt("columns") }, d.columns.map { it.minDp to it.columns })
        assertEquals(j.optInt("rail_min_dp", 600), d.railMinDp)
        assertEquals(j.optInt("preview_blocks", 4), d.previewBlocks)
        assertEquals(j.optInt("preview_checks", 3), d.previewChecks)
        assertEquals(j.optString("default_sort"), d.defaultSort)
        assertEquals(j.optString("default_filter"), d.defaultFilter)
        assertEquals(j.optJSONArray("colors").objs().map { it.getString("id") }, d.colors.map { it.id })
        assertEquals(j.optJSONArray("sorts").objs().map { it.getString("id") to it.optString("label") }, d.sorts.map { it.id to it.label })
        assertEquals(j.optJSONArray("filters").objs().map { it.getString("id") to it.optString("label") }, d.filters.map { it.id to it.label })
        val labels = j.getJSONObject("labels")
        for (k in labels.keys()) assertEquals(k, labels.optString(k), d.t(k))
        val nbs = j.getJSONObject("seed").optJSONArray("notebooks").objs()
        assertEquals(nbs.map { Notebook(it.getString("id"), it.optString("name")) }, d.seed().notebooks)
        val sections = nbs.flatMap { n -> n.optJSONArray("sections").objs().map { NoteSection(it.getString("id"), n.getString("id"), it.optString("name"), it.optString("color")) } }
        assertEquals(sections, d.seed().sections)
        val pages = nbs.flatMap { n -> n.optJSONArray("sections").objs() }
            .flatMap { s -> s.optJSONArray("pages").objs().map { NotePage(it.getString("id"), s.getString("id"), it.optString("name")) } }
        assertEquals(pages, d.seed().pages)
    }

    private val notes = NotesData(
        listOf(Notebook("n", "Book")), listOf(NoteSection("s", "n", "Sec", "c")), listOf(NotePage("p", "s", "Page")),
        listOf(
            NoteCard(
                "k", "p", "Title </x> \"q\"", "line one\nline two \\ / è 😀", "c", "label", true, listOf("a", "b"),
                listOf(CheckItem("one", true), CheckItem("two")), 1_700_000_000_000L, 1_800_000_000_000L,
            ),
            NoteCard("e", "p"),
        ),
    )

    /** The document a phone already holds, written by the org.json encoder, with every field. */
    private fun oldEncode(d: NotesData): String = JSONObject()
        .put("notebooks", JSONArray(d.notebooks.map { JSONObject().put("id", it.id).put("name", it.name) }))
        .put("sections", JSONArray(d.sections.map { JSONObject().put("id", it.id).put("notebook", it.notebookId).put("name", it.name).put("color", it.color) }))
        .put("pages", JSONArray(d.pages.map { JSONObject().put("id", it.id).put("section", it.sectionId).put("name", it.name) }))
        .put(
            "cards",
            JSONArray(d.cards.map { c ->
                JSONObject().put("id", c.id).put("page", c.pageId).put("title", c.title).put("body", c.body).put("color", c.color).put("label", c.label)
                    .put("pinned", c.pinned).put("created", c.created).put("updated", c.updated)
                    .put("tags", JSONArray(c.tags))
                    .put("checklist", JSONArray(c.checklist.map { JSONObject().put("text", it.text).put("done", it.done) }))
            }),
        )
        .toString()

    @Test fun `stored notes survive the change of encoder in both directions`() {
        assertEquals(notes, NotesJson.decode(oldEncode(notes)))
        val written = NotesJson.encode(notes)
        assertEquals(notes, NotesJson.decode(written))
        // an older build installed over this one reads the same document
        assertEquals(JSONObject(oldEncode(notes)).asPlainMap(), JSONObject(written).asPlainMap())
    }

    private fun JSONObject.asPlainMap(): Map<String, Any> = keys().asSequence().associateWith { plain(get(it)) }

    private fun plain(v: Any): Any = when (v) {
        is JSONObject -> v.asPlainMap()
        is JSONArray -> (0 until v.length()).map { plain(v.get(it)) }
        is Number -> v.toLong()
        else -> v
    }

    @Test fun `a model reply reads as before, loose JSON included`() {
        val reply = "Sure:\n[{\"kind\":\"invoice\",\"title\":\"Pay\",\"details\":null,\"date_target\":\"2026-13-40\",\"date_deadline\":\"2026-11-05\",\"location\":7,\"confidence\":\"0.4\",},]"
        val d = ExtractionProtocol.parse(reply, ProposalKind.entries.toSet(), "r", "s").single()
        assertEquals("Pay", d.title)
        assertEquals("", d.details)
        assertEquals(null, d.dateTarget)
        assertEquals("2026-11-05", d.dateDeadline)
        assertEquals("7", d.location)
        assertEquals(0.4, d.confidence, 0.0001)
    }

    @Test fun `the gateway health answer reads its three shapes`() {
        assertEquals(setOf("a", "b"), GatewayHealth.liveModes("""{"modes":["a",{"id":"b"},3,{}]}"""))
        assertEquals(setOf("a"), GatewayHealth.liveModes("""{"modes":{"a":{}}}"""))
        assertEquals(null, GatewayHealth.liveModes("""{"status":"ok"}"""))
    }
}
