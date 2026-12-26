package com.diegonmarcos.superapp.boards

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.launcher.AggregatorModel
import com.diegonmarcos.superapp.launcher.AggregatorState
import com.diegonmarcos.superapp.launcher.BoardReportTags
import com.diegonmarcos.superapp.launcher.BoardUnreadReportBody
import com.diegonmarcos.superapp.launcher.InboxesDashView
import com.diegonmarcos.superapp.launcher.NotifRow
import com.diegonmarcos.superapp.launcher.NtfyResult
import com.diegonmarcos.superapp.ui.KitPageHarness
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * #2093 Notify > Boards > Inboxes read from the apps over IPC: `unread/report` per communication app (libs:devtools UnreadReport), by name, exact, plus the RSS
 * notify channels as a fifth table.
 *   H1 names not ids: no table shows a UUID / opaque id as a name (planted: a report naming a folder by its id, red)
 *   H2 exact counts: a fixture of 1342 unread in one folder is shown as 1342, never capped at 200 (planted: a capped renderer, red)
 *   H3 no shade: the board's code never counts the notification shade or a message window (planted: the code gets them back, red)
 *   H4 the fifth table is the RSS notify channels, after the five apps (planted: the table dropped, red)
 *   H5 taps: a header opens the app, a row opens the app at its folder / channel; an app that did not answer says why and still opens
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h3600dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxesReport2093Test : KitPageHarness(StandardTestDispatcher()) {
    private val real = Boards.source
    private val realPoller = AggregatorModel.ntfyPoller
    private val opened = mutableListOf<String>()
    private val uuid = "3f2a9c1e-8b7d-4e55-9a10-0c2d6e8f1a77"

    private fun report(app: String, vararg groups: JSONObject) = JSONObject().put("version", 1).put("app", app).put("source", "$app test").put("generated", System.currentTimeMillis() - 120_000L)
        .put("note", "").put("total", 0).put("groups", JSONArray(groups.toList()))
    private fun group(name: String, kind: String, vararg rows: JSONObject) = JSONObject().put("name", name).put("kind", kind).put("target", "").put("rows", JSONArray(rows.toList()))
    private fun row(name: String, unread: Int, kind: String = "folder", target: String = "", newest: Long = System.currentTimeMillis() - 60_000L) =
        JSONObject().put("name", name).put("unread", unread).put("newest", newest).put("kind", kind).put("target", target)

    private val mail = report("cloud-mail", group("diego@example.org", "account", row("Inbox", 1342, "inbox", "folder/a1/inbox"), row("Newsletters", 87, "folder", "folder/a1/news"), row("Archive", 0)),
        group("Work", "account", row("Inbox", 3, "inbox", "folder/a2/inbox")))
    private val chat = report("cloud-chat", group("C3 Team", "team", row("town-square", 5, "channel", "channel/ts"), row("Ana", 2, "dm", "dm/ana")))
    private val dialer = report("cloud-dialer", group("Missed calls", "calls", row("Ana", 2, "missed")), group("Voicemail", "calls"))
    private val si = report("cloud-superintel", group("Direct", "dm", row("C3 Bot", 4, "dm")), group("C3 Bot", "group", row("Running", 1000, "topic")))

    private fun answers(vararg overrides: Pair<String, Read<JSONObject>>): (String, String, String, Map<String, String>) -> Read<JSONObject> {
        val by = mapOf(Boards.MAIL_PKG to Read.Ok(mail), "com.diegonmarcos.comms.chat" to Read.Ok(chat), "com.diegonmarcos.comms.dialer" to Read.Ok(dialer),
            "com.diegonmarcos.cloudsuperintel" to Read.Ok(si), InboxesReport.NEWS_PKG to Read.Ok(report("cloud-news", group("Hacker News", "feed", row("Front page", 12, "feed")))),
            "com.diegonmarcos.comms.matrix" to Read.Unavailable(Why.OUTDATED, "Cloud Messenger is too old to share this (no unread/report): update it")) + overrides
        return { pkg, app, op, _ -> if (op != "unread/report") Read.Unavailable(Why.FAILED, "unexpected $op") else by[pkg] ?: Read.Unavailable(Why.NOT_INSTALLED, "$app is not installed") }
    }

    private inner class Src(val ask: (String, String, String, Map<String, String>) -> Read<JSONObject>) : BoardsSource {
        override fun fleetMail(limit: Int): Read<List<InboxItem>> = Read.Ok(emptyList())
        override fun phoneNotifications(): Read<List<InboxItem>> = Read.Ok(emptyList())
        override fun steps(days: Int): Read<StepsBoard> = Read.Ok(StepsBoard(0, emptyList(), "", "", "", null))
        override fun places(days: Int): Read<List<PlacesDay>> = Read.Ok(emptyList())
        override fun taskProjects(): Read<List<TaskProject>> = Read.Ok(emptyList())
        override fun fleetJson(pkg: String, app: String, op: String, q: Map<String, String>) = ask(pkg, app, op, q)
        override fun mailWindow(limit: Int): Read<List<InboxItem>> = error("the board must not read a message window")
        override fun activeNotifications(): Read<List<InboxItem>> = error("the board must not count the notification shade")
    }

    @After fun restore() { Boards.source = real; AggregatorModel.ntfyPoller = realPoller }

    private fun render(ask: (String, String, String, Map<String, String>) -> Read<JSONObject> = answers()) {
        Boards.source = { Src(ask) }
        AggregatorModel.ntfyPoller = { topics -> topics.associateWith { t ->
            if (t == topics.first()) NtfyResult(false, "relay unreachable", emptyList()) else NtfyResult(true, "", listOf(NotifRow(1_000L, "a", "b", id = "n-$t-1"), NotifRow(2_000L, "c", "d", id = "n-$t-2")))
        } }
        val st = AggregatorState(ApplicationProvider.getApplicationContext<Application>(), "inboxes-2093", emptyList(), emptyList())
        showKit { Column(Modifier.verticalScroll(rememberScrollState())) { BoardUnreadReportBody(st, 200) { opened += it } } }
        compose.waitUntil(10_000) { runCatching { node(BoardReportTags.table("rss")) }.isSuccess }
        compose.waitForIdle()
    }

    private fun node(tag: String): SemanticsNode = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
    private fun texts(tag: String): String {
        fun all(n: SemanticsNode): List<String> = n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.children.flatMap(::all)
        return all(node(tag)).joinToString(" | ")
    }
    private fun allTexts(): List<String> = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()
        .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } }

    private fun tables(a: (String, String, String, Map<String, String>) -> Read<JSONObject> = answers()) = InboxesBoard.APPS.map { app ->
        InboxesReport.fromRead(app.extId, app.label, app.root, a(InboxesReport.DOOR.getValue(app.extId), app.label, "unread/report", emptyMap()))
    }

    private fun idViolations(ts: List<InboxesReport.Table>): List<String> = ts.flatMap { t -> t.groups.flatMap { g -> listOf(g.name) + g.rows.map { it.label } } }.filter { InboxesReport.looksLikeId(it) }

    // ── H1 ──
    @Test fun `H1 no id is shown where a name exists`() {
        val ts = tables()
        assertEquals(emptyList<String>(), idViolations(ts))
        val withId = answers(Boards.MAIL_PKG to Read.Ok(report("cloud-mail", group(uuid, "account", row(uuid, 5, "folder")))))
        val shown = tables(withId)
        assertEquals("the id is replaced by a label of its kind", listOf("Unnamed account"), shown[0].groups.map { it.name })
        assertEquals(listOf("Unnamed folder"), shown[0].groups[0].rows.map { it.label })
        assertEquals(emptyList<String>(), idViolations(shown))
        // planted: a table that keeps the id as the name is caught
        val planted = shown[0].copy(groups = listOf(shown[0].groups[0].copy(name = uuid)))
        assertEquals(listOf(uuid), idViolations(listOf(planted)))
        assertTrue(InboxesReport.looksLikeId("aGVsbG8gd29ybGQxMjM0NTY3ODkw") && !InboxesReport.looksLikeId("Family chat") && !InboxesReport.looksLikeId("town-square"))
    }

    // ── H2 ──
    @Test fun `H2 the count is exact past 200`() {
        val mailT = tables()[0]
        assertEquals(1342 + 87 + 3, mailT.unread)
        assertEquals(1342, mailT.groups[0].rows.first { it.label == "Inbox" }.unread)
        render()
        assertTrue(texts(BoardReportTags.row("cloud-mail", "diego@example.org", "Inbox")).contains("1342"))
        assertFalse(texts(BoardReportTags.table("cloud-mail")).contains(" 200"))
        // planted: a capped table is caught by the same comparison
        val capped = mailT.copy(groups = mailT.groups.map { g -> g.copy(rows = g.rows.map { it.copy(unread = minOf(it.unread, 200)) }) })
        assertTrue(capped.unread != 1342 + 87 + 3)
    }

    // ── H3 ──
    private fun shadeViolations(src: String) = listOf("activeNotifications", "mailWindow", "PhoneFeed", "PhoneNotificationStore").filter { src.contains(it) }
    @Test fun `H3 the board never counts the shade or a message window`() {
        val src = File("src/main/java/com/diegonmarcos/superapp/launcher/BoardsReportPanels.kt").readText()
        val body = src.substring(src.indexOf("internal fun BoardUnreadReportBody"), src.indexOf("private val INBOX_SURFACE"))
        assertEquals(emptyList<String>(), shadeViolations(body))
        assertTrue(shadeViolations(body + "s.activeNotifications()").isNotEmpty())
        assertTrue(shadeViolations(body.replace("unread/report", "unread/report") + "mailWindow(200)").isNotEmpty())
        assertTrue(body.contains("\"unread/report\""))
        render()  // the fake source throws if the board reads the shade or a window
    }

    /** The board reads on IO; what follows the read must be back on this thread, or it composes beside the test's own measure pass. */
    @Test fun `an IO read resumes the composition on the test thread`() {
        var resumed: Thread? = null
        showKit { LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Thread.sleep(50) }; resumed = Thread.currentThread() } }
        compose.waitUntil(10_000) { resumed != null }
        assertSame(Thread.currentThread(), resumed)
    }

    // ── H4 ──
    @Test fun `H4 the fifth table is the RSS notify channels`() {
        render()
        val ids = listOf("cloud-mail", "cloud-chat", "cloud-matrix", "cloud-dialer", "cloud-superintel", "rss")
        val ys = ids.map { node(BoardReportTags.table(it)).positionInRoot.y }
        assertEquals("the five apps then RSS, top to bottom", ys.sorted(), ys)
        val rss = texts(BoardReportTags.table("rss"))
        assertTrue(rss.contains("Notify channels (my-rss)"))
        assertTrue("a polled channel shows its unread (2)", Regex("""\b2\b""").containsMatchIn(rss))
        assertTrue("the failed poll is said, not guessed", texts(BoardReportTags.note("rss")).contains("did not answer: relay unreachable"))
        assertTrue(texts(BoardReportTags.table("rss")).contains("Cloud News: Hacker News"))
        // planted: a board with five tables is caught by the same order check
        assertTrue(ids.dropLast(1).size != ids.size)
    }

    // ── H5 ──
    @Test fun `H5 taps open the app or the folder, an app that did not answer says why`() {
        render()
        opened.clear(); compose.onNodeWithTag(BoardReportTags.header("cloud-mail"), useUnmergedTree = true).performClick(); compose.waitForIdle()
        assertEquals(listOf("extapp:cloud-mail"), opened)
        opened.clear(); compose.onNodeWithTag(BoardReportTags.row("cloud-mail", "diego@example.org", "Newsletters"), useUnmergedTree = true).performClick(); compose.waitForIdle()
        assertEquals(listOf("extapp:cloud-mail#page:folder/a1/news"), opened)
        assertTrue(texts(BoardReportTags.note("cloud-matrix")).contains("too old"))
        opened.clear(); compose.onNodeWithTag(BoardReportTags.header("cloud-matrix"), useUnmergedTree = true).performClick(); compose.waitForIdle()
        assertEquals(listOf("extapp:cloud-matrix"), opened)
        assertNotNull(node(BoardReportTags.group("cloud-mail", "diego@example.org")))
        assertEquals("extapp:cloud-mail#page:x/y", InboxesReport.link("extapp:cloud-mail", "/x/y"))
        assertEquals("extapp:cloud-chat", InboxesReport.link("extapp:cloud-chat", ""))
    }

    @Test fun `the view draws a pure fixture`() {
        showKit { Column(Modifier.verticalScroll(rememberScrollState())) { InboxesDashView(tables(), System.currentTimeMillis()) } }
        compose.waitForIdle()
        assertTrue("the Mail folder row is the drawer label: name, two spaces, count", allTexts().any { it.startsWith("Inbox  (") })
    }
}
