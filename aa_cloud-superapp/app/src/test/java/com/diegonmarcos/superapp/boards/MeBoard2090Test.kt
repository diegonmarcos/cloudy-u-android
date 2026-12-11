package com.diegonmarcos.superapp.boards

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.launcher.AggregatorState
import com.diegonmarcos.superapp.launcher.BoardMeTrackersBody
import com.diegonmarcos.superapp.launcher.MeBoardTags
import com.diegonmarcos.superapp.launcher.MeTrackersView
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * #2090 (owner order 2026-12-11) Notify > Boards > Me: exactly FOUR dense tables, Nav, Health, Money, Media, fed from Cloud Me >
 * Pers > Trackers (#2089, Cloud Me's fleet door trackers/<id>). The door's answers here are built from Cloud Me's OWN declaration and
 * assets in the repo (ac_cloud-me/build.json::ui.published_datasets and the files it names), read at test time, never copied.
 *   E1 the tables, their set and order, equal the declaration and the owner's four, drawn top to bottom in that order (planted: a
 *      table missing, two swapped, red); their pages are the pages Cloud Me publishes
 *   E2 every header opens its Trackers page extapp:cloud-me#page:<page>, by tapping it (planted: a wrong link, red)
 *   E3 nothing else is rendered: every text on the board sits in one of the four tables; the Me stack is the one panel (planted: a
 *      stray text on the board, red)
 *   E4 Money shows the mock label while its data is mock; Media is the Gallery summary if published, else ONE link row; Nav
 *      follows the descriptor Cloud Me publishes to Cloud Nav's op (planted: the label without mock, red)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h3000dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MeBoard2090Test : KitPageHarness() {
    private val four = listOf("nav" to "Nav", "health" to "Health", "money" to "Money", "media" to "Media")
    private val me = File("../../ac_cloud-me")
    private val published: List<JSONObject> = JSONObject(File(me, "build.json").readText()).getJSONObject("ui").getJSONObject("published_datasets")
        .getJSONArray("datasets").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    /** Where each published asset lives in Cloud Me's tree (app/build.gradle packs these into its assets). */
    private val assetFile = mapOf("trackers/nav.json" to "data/web/trackers/nav.json", "health_tracked.json" to "data/health/health_tracked.json",
        "trackers/money-mock.json" to "data/web/trackers/money-mock.json", "trackers/media.json" to "data/web/trackers/media.json")
    private val asked = mutableListOf<Pair<String, String>>()
    private val real = Boards.source

    /** Cloud Me's answer to trackers/<id>, exactly as TrackersPublished.answer builds it: {id, title, page, mock, data}. */
    private fun cloudMe(id: String, data: (JSONObject) -> JSONObject = { it }): JSONObject {
        val d = published.first { it.getString("id") == id }
        return JSONObject().put("id", id).put("title", d.optString("title")).put("page", d.getString("page")).put("mock", d.optBoolean("mock", false))
            .put("data", data(JSONObject(File(me, assetFile.getValue(d.getString("asset"))).readText())))
    }
    private val timeline = JSONObject().put("now", 1_760_000_000_000L).put("hours", 72).put("segments", JSONArray()
        .put(JSONObject().put("kind", "stop").put("start", 1L).put("end", 2L).put("place", "Home").put("steps", 40))
        .put(JSONObject().put("kind", "move").put("start", 2L).put("end", 3L).put("steps", 3200).put("distance_m", 2400)))

    private fun ask(pkg: String, app: String, op: String, q: Map<String, String>): Read<JSONObject> {
        asked += pkg to op
        return when {
            pkg == "com.diegonmarcos.cloudme" && op.startsWith("trackers/") -> Read.Ok(cloudMe(op.removePrefix("trackers/")))
            pkg == "com.diegonmarcos.cloudnav" && op == "tracker/timeline" -> Read.Ok(timeline)
            else -> Read.Unavailable(Why.NOT_INSTALLED, "$app is not installed")
        }
    }

    private inner class Src : BoardsSource {
        override fun fleetMail(limit: Int): Read<List<InboxItem>> = Read.Ok(emptyList())
        override fun phoneNotifications(): Read<List<InboxItem>> = Read.Ok(emptyList())
        override fun steps(days: Int): Read<StepsBoard> = Read.Ok(StepsBoard(0, emptyList(), "", "", "", null))
        override fun places(days: Int): Read<List<PlacesDay>> = Read.Ok(emptyList())
        override fun taskProjects(): Read<List<TaskProject>> = Read.Ok(emptyList())
        override fun fleetJson(pkg: String, app: String, op: String, q: Map<String, String>) = ask(pkg, app, op, q)
    }

    @After fun restore() { Boards.source = real }

    private fun meBoardJson(): JSONObject = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONObject("me_board")
    private fun node(tag: String): SemanticsNode = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
    /** Every text the node and its descendants draw, in order. */
    private fun texts(tag: String): String {
        fun all(n: SemanticsNode): List<String> = n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.children.flatMap(::all)
        return all(node(tag)).joinToString(" ")
    }

    private val opened = mutableListOf<String>()
    private fun render() {
        Boards.source = { Src() }
        val st = AggregatorState(ApplicationProvider.getApplicationContext<Application>(), "me-2090", emptyList(), emptyList())
        showKit { Column(Modifier.verticalScroll(rememberScrollState())) { BoardMeTrackersBody(st) { opened += it } } }
        compose.waitUntil(5_000) { runCatching { node(MeBoardTags.table("media")) }.isSuccess }
        compose.waitForIdle()
    }

    private fun drawnOrder(): List<String> = four.map { it.first }.filter { runCatching { node(MeBoardTags.table(it)) }.isSuccess }
        .sortedBy { node(MeBoardTags.table(it)).positionInRoot.y }
    private fun orderViolations(drawn: List<String>): List<String> {
        val declared = meBoardJson().getJSONArray("tables").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } }
        return if (drawn == four.map { it.first } && drawn == declared) emptyList() else listOf("drawn $drawn, declared $declared")
    }
    private fun linkViolations(links: Map<String, String>): List<String> = four.mapNotNull { (id, _) ->
        val page = published.first { it.getString("id") == id }.getString("page")
        if (links[id] == "extapp:cloud-me#page:$page") null else "$id opens ${links[id]}"
    }

    @Test fun `E1 the four tables in the declared order`() {
        val b = MeBoard.declared(org.robolectric.RuntimeEnvironment.getApplication())
        assertEquals(four, b.tables.map { it.id to it.label })
        assertEquals("com.diegonmarcos.cloudme", b.source.pkg)
        for (t in b.tables) assertEquals(published.first { it.getString("id") == t.dataset }.getString("page"), t.page)
        render()
        assertEquals(emptyList<String>(), orderViolations(drawnOrder()))
        for ((id, label) in four) assertTrue(texts(MeBoardTags.header(id)).startsWith(label))
        // planted: a table missing, two swapped
        assertTrue(orderViolations(drawnOrder().drop(1)).isNotEmpty())
        assertTrue(orderViolations(drawnOrder().let { listOf(it[1], it[0]) + it.drop(2) }).isNotEmpty())
    }

    @Test fun `E2 every header opens its Trackers page`() {
        render()
        val links = four.associate { (id, _) ->
            opened.clear(); compose.onNodeWithTag(MeBoardTags.header(id), useUnmergedTree = true).performClick(); compose.waitForIdle()
            id to opened.single()
        }
        assertEquals(emptyList<String>(), linkViolations(links))
        assertEquals("extapp:cloud-me#page:pers/trk-money", links["money"])
        // planted: a header that opens Cloud Me's home
        assertTrue(linkViolations(links + ("nav" to "extapp:cloud-me")).isNotEmpty())
    }

    private val inTable = SemanticsMatcher("in a Me table") { n -> n.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("board:me:table:") == true }
    private fun strayTexts(): Int = compose.onAllNodes(hasAnyAncestor(hasTestTag(MeBoardTags.BOARD)) and
        SemanticsMatcher.keyIsDefined(SemanticsProperties.Text) and !hasAnyAncestor(inTable), useUnmergedTree = true).fetchSemanticsNodes().size

    @Test fun `E3 nothing else is rendered`() {
        val stack = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONArray("sections").let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("id") == "boards" }.getJSONArray("stack_my-pm") }
        assertEquals(listOf("board_me_trackers"), (0 until stack.length()).map { stack.getJSONObject(it).getString("kind") })
        render()
        assertEquals(0, strayTexts())
        assertEquals(4, compose.onAllNodes(hasAnyAncestor(hasTestTag(MeBoardTags.BOARD)) and inTable, useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test fun `E3 planted a stray text on the board is red`() {
        val tables = MeBoard.tables(MeBoard.declared(org.robolectric.RuntimeEnvironment.getApplication()), ::ask)
        showKit { Column(Modifier.testTag(MeBoardTags.BOARD)) { MeTrackersView(tables); Text("MyHealth") } }
        compose.waitForIdle()
        assertEquals(1, strayTexts())
    }

    /** The mock label is shown on exactly the tables whose published data is mock. */
    private fun labelViolations(tables: List<MeBoard.Table>, labelled: List<String>): List<String> =
        tables.mapNotNull { t -> if ((t.decl.id in labelled) != t.mock) "${t.decl.id}: label ${t.decl.id in labelled}, mock ${t.mock}" else null }

    @Test fun `E4 mock label, media link row, nav from the descriptor`() {
        render()
        assertEquals("Mock data", texts(MeBoardTags.mock("money")))
        for (id in listOf("nav", "health", "media")) assertTrue("$id shows a mock label", runCatching { node(MeBoardTags.mock(id)) }.isFailure)
        // Media: Cloud Me publishes no Gallery summary yet -> one link row to Cloud Gallery
        assertTrue(runCatching { node(MeBoardTags.row("media", 1)) }.isFailure)
        opened.clear(); compose.onNodeWithTag(MeBoardTags.row("media", 0), useUnmergedTree = true).performClick(); compose.waitForIdle()
        assertEquals(listOf("extapp:cloud-gallery"), opened)
        // Nav: Cloud Me's descriptor was followed to Cloud Nav's first op
        assertTrue(("com.diegonmarcos.cloudnav" to "tracker/timeline") in asked)
        assertTrue(texts(MeBoardTags.row("nav", 2)).contains("3,240"))
        // Money: the published rows, no number of our own
        assertTrue(texts(MeBoardTags.table("money")).contains("MONTH 2026"))

        // pure: a published Gallery summary is drawn as its rows; money not mock -> no label
        val decl = MeBoard.declared(org.robolectric.RuntimeEnvironment.getApplication()).tables.first { it.id == "media" }
        val withSummary = MeBoard.media(decl, cloudMe("media").getJSONObject("data").put("summary", JSONObject().put("Photos", 1200).put("Videos", 40)))
        assertEquals(listOf("Photos", "Videos"), withSummary.rows.map { it.label })
        val notMock = MeBoard.tables(MeBoard.declared(org.robolectric.RuntimeEnvironment.getApplication())) { p, a, o, q ->
            if (o == "trackers/money") Read.Ok(cloudMe("money") { it.put("mock", false) }.put("mock", false)) else ask(p, a, o, q) }
        val shown = { tables: List<MeBoard.Table> -> tables.filter { it.mock }.map { it.decl.id } }
        assertEquals(emptyList<String>(), labelViolations(notMock, shown(notMock)))
        assertEquals(emptyList<String>(), labelViolations(MeBoard.tables(MeBoard.declared(org.robolectric.RuntimeEnvironment.getApplication()), ::ask), listOf("money")))
        // planted: the label shown without mock data, the label missing on mock data
        assertTrue(labelViolations(notMock, listOf("money")).isNotEmpty())
        assertTrue(labelViolations(MeBoard.tables(MeBoard.declared(org.robolectric.RuntimeEnvironment.getApplication()), ::ask), emptyList()).isNotEmpty())
    }
}
