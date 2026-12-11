package com.diegonmarcos.superapp.boards

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.diegonmarcos.superapp.launcher.BoardReportTags
import com.diegonmarcos.superapp.launcher.InboxesReportView
import com.diegonmarcos.superapp.launcher.Sections
import com.diegonmarcos.superapp.launcher.ShadeCard
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * #2017 (owner order 2026-12-11) Notify > Boards > Inboxes is a dense report of unread counts for the communication apps only.
 *   I1 the app set is exactly Cloud Mail, Cloud Chat, Messenger, Cloud Dialer, Cloud SI, and their packages are the ones
 *      ui.external_apps declares; the board's stack is the report alone (planted: a sixth app, a lost one, red)
 *   I2 every other app is removed: its items reach no table (planted: a table for a non-communication app, red)
 *   I3 no card composable is drawn on the board: no NotifyCard container, no inbox card (planted: a card drawn inside, red)
 *   I4 every row has its deep link: the header opens the app's root, each child opens extapp:<app>#page:<kind>/<child>;
 *      measured by tapping every row (planted: a child that links to the root, red)
 * test-inboxes-board-2017.sh holds the sources to it with mutations.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h3000dp-xhdpi")
class InboxesBoard2017Test : KitPageHarness() {
    private val five = listOf("cloud-mail" to "Cloud Mail", "cloud-chat" to "Cloud Chat", "cloud-matrix" to "Messenger",
        "cloud-dialer" to "Cloud Dialer", "cloud-superintel" to "Cloud SI")

    private fun item(pkg: String, unread: Boolean = true, acc: String = "", folder: String = "", ts: Long = 1_000L) =
        InboxItem(pkg, pkg, "s", "p", ts, unread, "t", account = acc, folder = folder)

    private val items = listOf(
        item(Boards.MAIL_PKG, acc = "me@x", folder = "INBOX", ts = 5_000L), item(Boards.MAIL_PKG, acc = "me@x", folder = "INBOX"),
        item(Boards.MAIL_PKG, acc = "me@x", folder = "Receipts"), item(Boards.MAIL_PKG, unread = false, acc = "me@x", folder = "Old"),
        item("com.diegonmarcos.comms.chat", folder = "town-square"), item("io.element.android.x", folder = "Family"),
        item("com.diegonmarcos.comms.dialer", folder = "+34 600"), item("com.diegonmarcos.cloudsuperintel", acc = "C3 bot", folder = "alerts"),
        item("com.diegonmarcos.cloudsuperintel"),
        // non-communication apps: removed from this board
        item("com.whatsapp", folder = "Mamá"), item("com.diegonmarcos.cloudagenda", folder = "Gym"), item("io.heckel.ntfy", folder = "c3"),
    )

    // ── pure checks (the planted defects run through them) ──
    private fun appSetViolations(apps: List<InboxesBoard.App>): List<String> = buildList {
        if (apps.map { it.extId to it.label } != five) add("app set ${apps.map { it.extId }}")
        val ext = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONArray("external_apps")
        for (a in apps) {
            val e = (0 until ext.length()).map { ext.getJSONObject(it) }.firstOrNull { it.optString("id") == a.extId }
            if (e == null) { add("${a.extId} not in ui.external_apps"); continue }
            val declared = listOf("package", "hub_package", "alt_package", "install_package").map { e.optString(it) }.filter { it.isNotBlank() }.toSet()
            if (a.packages.toSet() != declared) add("${a.extId} packages ${a.packages} vs declared $declared")
        }
    }

    private fun foreignViolations(tables: List<InboxesBoard.Table>): List<String> =
        tables.filter { t -> InboxesBoard.APPS.none { it.extId == t.app.extId } }.map { "a table for ${it.app.extId}" } +
            (if (tables.sumOf { it.unread } != items.count { it.unread && InboxesBoard.appOf(it.pkg) != null }) listOf("a foreign item was counted") else emptyList())

    private fun linkViolations(tables: List<InboxesBoard.Table>): List<String> = buildList {
        for (t in tables) {
            if (t.target != "extapp:${t.app.extId}") add("${t.app.extId} header -> ${t.target}")
            for (r in t.rows) if (r.account.isNotBlank() || r.folder.isNotBlank()) {
                val want = "extapp:${t.app.extId}#page:${t.app.childKind}/"
                if (!r.target.startsWith(want) || r.target == want) add("${t.app.extId}/${r.label} -> ${r.target}")
            }
        }
    }

    @Test fun `I1 the app set is exactly the five communication apps and the stack is the report alone`() {
        assertEquals(emptyList<String>(), appSetViolations(InboxesBoard.APPS))
        assertEquals(listOf("board_unread_report"), Sections.byId("boards")!!.stackByPage["msgs"]!!.map { it.kind })
        // planted: a sixth app, and one of the five lost
        assertTrue(appSetViolations(InboxesBoard.APPS + InboxesBoard.App("cloud-news", "Cloud News", listOf("x"), "feed")).isNotEmpty())
        assertTrue(appSetViolations(InboxesBoard.APPS.dropLast(1)).isNotEmpty())
    }

    @Test fun `I2 every other app is removed from the board`() {
        val t = InboxesBoard.tables(items)
        assertEquals(five.map { it.first }, t.map { it.app.extId })
        assertEquals(emptyList<String>(), foreignViolations(t))
        assertEquals(listOf("me@x / INBOX" to 2, "me@x / Receipts" to 1), t[0].rows.map { it.label to it.unread })
        assertEquals(3, t[0].unread)
        assertEquals(listOf("C3 bot / alerts", "No folder"), t[4].rows.map { it.label })
        // planted: a table for a non-communication app
        val planted = t + InboxesBoard.Table(InboxesBoard.App("whatsapp", "WhatsApp", listOf("com.whatsapp"), "chat"), 1, 1L, false, emptyList())
        assertTrue(foreignViolations(planted).isNotEmpty())
    }

    private fun nodes() = compose.onAllNodes(hasAnyAncestor(hasTestTag("board")), useUnmergedTree = true).fetchSemanticsNodes()

    /** Card composables: a NotifyCard container (ShadeCard.View), the old inbox cards' tags, or a node tagged as a card. */
    private fun cardViolations(): List<String> = nodes().mapNotNull { n ->
        val tag = n.config.getOrNull(SemanticsProperties.TestTag).orEmpty()
        when {
            n.config.getOrNull(ShadeCard.View) != null -> "a NotifyCard: $tag"
            tag.startsWith("board:group:") || tag == "board:inbox" || tag.startsWith("class-inbox") || "card" in tag -> "a card: $tag"
            else -> null
        }
    }

    @Test fun `I3 no card composable is drawn on the board`() {
        showKit { Column(Modifier.verticalScroll(rememberScrollState()).testTag("board")) { InboxesReportView(InboxesBoard.tables(items), 10_000L) } }
        compose.waitForIdle()
        for ((id, _) in five) compose.onNodeWithTag(BoardReportTags.table(id), useUnmergedTree = true).assertExists()
        assertEquals(emptyList<String>(), cardViolations())
        // planted: a card drawn on the board
        showKit {
            Column(Modifier.verticalScroll(rememberScrollState()).testTag("board")) {
                InboxesReportView(InboxesBoard.tables(items), 10_000L)
                com.diegonmarcos.superapp.launcher.NotifyCard(ShadeCard.OTHER, glyph = {}, appName = "WhatsApp",
                    stage = com.diegonmarcos.superapp.launcher.CardStage.EXPANDED_1, onStage = {}, chevronTag = "planted:toggle",
                    rows = listOf(com.diegonmarcos.superapp.launcher.textRow("Mamá")))
            }
        }
        compose.waitForIdle()
        assertTrue(cardViolations().any { it.startsWith("a NotifyCard") })
    }

    @Test fun `I4 every row opens its app, the header the root and each child its page`() {
        val tables = InboxesBoard.tables(items)
        assertEquals(emptyList<String>(), linkViolations(tables))
        val opened = ArrayList<String>()
        showKit { Column(Modifier.verticalScroll(rememberScrollState()).testTag("board")) { InboxesReportView(tables, 10_000L) { opened += it } } }
        compose.waitForIdle()
        for (t in tables) {
            compose.onNodeWithTag(BoardReportTags.header(t.app.extId), useUnmergedTree = true).performScrollTo().performClick()
            compose.waitForIdle()
            assertEquals("${t.app.extId} header", t.target, opened.last())
            for (r in t.rows) {
                compose.onNodeWithTag(BoardReportTags.child(t.app.extId, r.label), useUnmergedTree = true).performScrollTo().performClick()
                compose.waitForIdle()
                assertEquals("${t.app.extId}/${r.label}", r.target, opened.last())
            }
        }
        assertEquals("extapp:cloud-mail#page:folder/me%40x/INBOX", tables[0].rows[0].target)
        assertEquals("extapp:cloud-superintel#page:group/C3%20bot/alerts", tables[4].rows[0].target)
        // planted: a child that links to the app's root instead of its page
        val planted = tables.map { t -> t.copy(rows = t.rows.map { it.copy(target = t.target) }) }
        assertTrue(linkViolations(planted).isNotEmpty())
        assertEquals(items.count { it.unread && InboxesBoard.appOf(it.pkg) != null }, tables.sumOf { it.unread })
    }
}
