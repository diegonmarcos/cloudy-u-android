package com.diegonmarcos.cloudme

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2538 Personal Cards and the Personal hub over the shipped declarations. Robolectric only for org.json. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PersCards2538Test {
    private fun json(p: String) = JSONObject(BuroLlcTestData.text(p))
    private fun block(p: String) = JSONArray(BuroLlcTestData.text(p)).getJSONObject(0)
    private val decl = block("data/ui/pers/pers-cards.json")
    private val snapshot = json("data/web/personal-portfolio.json")
    private val css = BuroLlcTestData.text("data/web/pers-cards.css")
    private val doc = PersCards.doc(decl, snapshot, "2027-01-02")
    private fun ids(d: PersCards.Doc) = d.tables.flatMap { t -> t.rows.map { it.id } } + d.refs.map { it.id } + d.connect.map { it.id }

    @Test fun `every portfolio entry is one row`() {
        val skip = setOf("personal-hub", "pers-cards", "dd")
        val want = snapshot.getJSONArray("entries").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } }.filter { it !in skip }
        assertEquals(want.sorted(), ids(doc).sorted())
        assertEquals(listOf(14, 4, 7, 4), doc.tables.map { it.rows.size })
        for (c in doc.refs) assertTrue(c.id, c.items.isNotEmpty())
    }

    /** The approved A4 mock, byte for byte, but for the three Instagram rows: the mock listed the accounts in feed order, the app lists each page's own account. */
    @Test fun `the exported file is the approved mock`() {
        val rows = Regex("<tr><td>Instagram <small>ig[012]</small></td>.*?</tr>")
        val mock = BuroLlcTestData.text("test/fixtures/pers-cards-a4-2538.html")
        val got = PersCards.html(doc, css)
        assertEquals(mock.replace(rows, "IG").trim(), got.replace(rows, "IG").trim())
        assertTrue(got.contains("ig0</small></td><td>@diegocnmarcos_</td>"))
        assertTrue(got.contains("ig2</small></td><td>@diegonmarcos</td>"))
    }

    @Test fun `the screen draws the same two pages, one A4 wide`() {
        val screen = PersCards.screenHtml(doc, css)
        for (p in PersCards.pages(doc)) assertTrue(screen.contains(p))
        assertTrue(screen.contains("width=818") && screen.contains("page 1 of 2 · pinch to zoom"))
        assertFalse(screen.contains("<script"))
    }

    @Test fun `the scope and the text filter rows and items`() {
        val device = PersCards.filtered(doc, "", PersCards.Scope.DEVICE)
        assertTrue(ids(device).containsAll(listOf("geo", "trk-money", "pers-id-es")))
        assertTrue(device.tables[0].rows.isEmpty() && device.refs.all { it.items.isEmpty() })
        val public = PersCards.filtered(doc, "", PersCards.Scope.PUBLIC)
        assertTrue(public.tables[2].rows.isEmpty() && public.tables[0].rows.size == 14)
        assertEquals(listOf("prakriti", "astro", "heritage"), public.tables[1].rows.map { it.id })
        val kubrick = PersCards.filtered(doc, "  kubrick ", PersCards.Scope.ALL)
        assertEquals(2, kubrick.refs.sumOf { it.items.size })
        assertFalse("a section with no row is not drawn", PersCards.pages(kubrick)[0].contains("<h3"))
    }

    @Test fun `CSV holds one line per row shown and quotes what needs it`() {
        val lines = PersCards.csv(doc).trimEnd().split("\r\n")
        val rows = doc.tables.sumOf { it.rows.size } + doc.refs.sumOf { it.items.size } + doc.connect.size
        assertEquals(rows + 1, lines.size)
        assertEquals("Section,Item,Detail,Value,Seen", lines[0])
        assertTrue(lines.contains("Socials,Instagram ig0,@diegocnmarcos_,74 posts,public"))
        assertTrue(lines.any { it.startsWith("Refs,Theater,\"Synecdoche, New York\",") })
        assertEquals(1 + 1, PersCards.csv(PersCards.filtered(doc, "MySocials", PersCards.Scope.ALL)).trimEnd().split("\r\n").size)
    }

    @Test fun `a private ledger shows its mock until the phone holds records`() {
        fun record(d: PersCards.Doc, id: String) = d.tables.flatMap { it.rows }.first { it.id == id }.cells[2]
        assertTrue(record(doc, "endurance").mock)
        val synced = PersCards.doc(decl, snapshot, "2027-01-02") { if (it == "endurance") 3 to 5 else 0 to 0 }
        assertEquals("3 done · 5 to do", record(synced, "endurance").plain)
        assertTrue(record(synced, "growth").mock)
    }

    @Test fun `the hub has one tile per category with its pages and count`() {
        val pers = json("build.json").getJSONObject("ui").getJSONArray("sections").getJSONObject(0)
        val groups = pers.getJSONArray("groups").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        val tiles = PersHub.tiles(block("data/ui/pers/personal-hub.json").getJSONArray("categories"), groups.map { it.getString("id") to it.getString("label") }) { g ->
            groups.first { it.getString("id") == g }.getJSONArray("pages").let { a -> (0 until a.length()).map { a.getString(it) to a.getString(it) } }
        }
        assertEquals(listOf("Socials", "Scanners", "Achieves", "Trackers", "Refs", "Connect"), tiles.map { it.label })
        assertEquals(listOf(14, 4, 7, 4, 6, 3), tiles.map { it.count })
    }
}
