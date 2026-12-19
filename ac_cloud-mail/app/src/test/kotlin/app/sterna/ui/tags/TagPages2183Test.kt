package app.sterna.ui.tags

import app.sterna.core.jmap.model.Mailbox
import app.sterna.ui.inbox.GroupMode
import app.sterna.ui.inbox.ListView
import app.sterna.ui.inbox.ListViewPrefs
import app.sterna.ui.inbox.ListFilter
import app.sterna.ui.inbox.TagReadScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2183 Sender, Proj and Pipes: the pages' rows are declared in build.json and chosen by [TagPages]; this proves the two agree, what
 * each option selects, and the defaults (the Sender page opens grouped by sender).
 */
class TagPages2183Test {
    private val ui: JsonObject by lazy {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "build.json").isFile && File(it, "app").isDirectory }
        Json.parseToJsonElement(File(root, "build.json").readText()).jsonObject["ui"]!!.jsonObject
    }

    private fun section(id: String) = ui["sections"]!!.jsonArray.map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == id }
    private fun labels(id: String) = section(id)["pages"]!!.jsonArray.associate { it.jsonObject["id"]!!.jsonPrimitive.content to it.jsonObject["label"]!!.jsonPrimitive.content }
    private fun rows(id: String) = section(id)["groups"]!!.jsonArray.map { g -> g.jsonObject["pages"]!!.jsonArray.map { it.jsonPrimitive.content } }

    private fun box(id: String, name: String, parent: String? = null, role: String? = null) = Mailbox(id = id, name = name, parentId = parent, role = role)

    // -- nav order and row contents ------------------------------------------------------------------------------

    @Test fun `the bar is Sender Proj Pipes Home Task Contacts Chat and the three pages are the first three`() {
        assertEquals(listOf("sender", "proj", "pipes", "home", "tasks", "contacts", "chat"), ui["bottom_nav"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf("sender", "proj", "pipes"), TagPages.ALL.map { it.section })
        assertEquals("Task", labels("tasks")["tasks"])
    }

    @Test fun `each page's declared rows are exactly the rows of its spec, in order`() {
        for (spec in TagPages.ALL) {
            assertEquals(spec.section, spec.rows.map { r -> r.options.map { it.pageId } }, rows(spec.section))
            assertEquals("the route is the first page", spec.section, section(spec.section)["pages"]!!.jsonArray[0].jsonObject["id"]!!.jsonPrimitive.content)
            assertEquals("two-row nav mode", "horizontal_two_rows", section(spec.section)["nav_mode"]!!.jsonPrimitive.content)
            assertEquals("every declared page has a pick", labels(spec.section).keys, spec.rows.flatMap { r -> r.options.map { it.pageId } }.toSet())
        }
    }

    @Test fun `row labels follow the ticket`() {
        val sender = labels("sender")
        assertEquals(
            listOf("All", "Travel", "Gov", "Socials", "Bank/Finance", "Work", "Dev & Tech", "Shopping", "Subscriptions", "Utilities", "Personal", "Education", "House", "Others"),
            rows("sender")[0].map { sender.getValue(it) },
        )
        // #2204 the State row (All | Unread | Read) is gone: read and unread are filters of the list
        assertEquals(1, rows("sender").size)
        assertEquals(1, TagPages.SENDER.rows.size)
        val proj = labels("proj")
        assertEquals(listOf("All", "Me", "Work", "C3", "Others"), rows("proj")[0].map { proj.getValue(it) })
        assertEquals(listOf("All", "Newsletters", "Alerts", "Informs", "Others"), rows("proj")[1].map { proj.getValue(it) })
        assertEquals(listOf("All", "Ads", "Spam"), rows("proj")[2].map { proj.getValue(it) })
        val pipes = labels("pipes")
        assertEquals(listOf("Questions", "Waiting", "Done"), rows("pipes")[0].map { pipes.getValue(it) })
        assertEquals(listOf("Lead", "Proposed", "Neg", "Closed"), rows("pipes")[1].map { pipes.getValue(it) })
    }

    // -- what an option selects ----------------------------------------------------------------------------------------

    private val tree = listOf(
        box("s", "a___ 📇 SENDER"), box("aa", "aa ✈️ Travel", "s"), box("sk", "skyscanner.net", "aa"), box("ad", "ad 💰 Finance", "s"), box("bk", "bank.com", "ad"),
        box("p", "00___ 📁 PROJ"), box("p10", "10    👤 Me", "p"), box("p30", "30 ☁️ C3", "p"), box("p41", "41    ⚙️ CI & CD", "p30"),
        box("ia", "Ia ❓ Questions"), box("ib", "Ib ⏳ Waiting on Me"),
        box("iic", "IIc 📰 Newsletters"), box("iiib", "IIIb 🏷️ Ads"), box("junk", "Spam", role = "junk"),
    )

    private fun ids(pageId: String): List<String> {
        val spec = TagPages.ALL.first { s -> s.option(pageId) != null }
        return resolveTagIds(spec.option(pageId)!!.pick as TagPick.Tags, tree)
    }

    @Test fun `a family title selects the whole family, a tag selects itself and what is filed below it`() {
        assertEquals(setOf("s", "aa", "sk", "ad", "bk"), ids("sender").toSet())
        assertEquals(setOf("aa", "sk"), ids("sender-travel").toSet())
        assertEquals(setOf("p30", "p41"), ids("proj-c3").toSet())
        assertEquals(setOf("ia"), ids("pipes").toSet())
        assertEquals(setOf("iiib"), ids("proj-ads").toSet())
        assertEquals(setOf("junk"), ids("proj-spam").toSet())
        assertEquals(setOf("iiib", "junk"), ids("proj-bulk-all").toSet())
    }

    @Test fun `a tag the server has not shipped yet selects nothing, so its row shows the empty state`() {
        assertEquals(emptyList<String>(), ids("pipes-lead"))
        assertEquals(emptyList<String>(), ids("pipes-closed"))
        assertEquals(emptyList<String>(), resolveTagIds(TagPick.Tags(listOf("IVa")), emptyList()))
    }

    @Test fun `the declared code is the first word of the folder name, whatever the emoji`() {
        assertEquals("Ia", tagCode("Ia ❓ Questions"))
        assertEquals("10", tagCode("10    👤 Me"))
        assertEquals("a___", tagCode("a___ 📇 SENDER"))
        assertEquals("IIIb", tagCode("  IIIb 🏷️ Ads"))
    }

    // -- selection state -------------------------------------------------------------------------------------------------

    @Test fun `tag rows are one selection group, a row without the active option shows its All, the read row is independent`() {
        var st = TagPageState(TagPages.PROJ.rootId)
        assertEquals(setOf("proj", "proj-info-all", "proj-bulk-all"), st.selectedIds(TagPages.PROJ))
        st = st.picked(TagPages.PROJ, "proj-newsletters")
        assertEquals(setOf("proj-newsletters", "proj", "proj-bulk-all"), st.selectedIds(TagPages.PROJ))
        // an independent read row (the state a page can still declare): its pick is never the active tag, and the tag's own All stays on
        val spec = TagPageSpec("x", listOf(
            TagRow("tags", listOf(TagOption("x", TagPick.Tags(listOf("aa"))), TagOption("x-a", TagPick.Tags(listOf("ab")))), allId = "x"),
            TagRow("state", listOf(TagOption("x-all", TagPick.Read(TagReadScope.ALL)), TagOption("x-unread", TagPick.Read(TagReadScope.UNREAD))), allId = "x-all"),
        ))
        val withRead = TagPageState("x").picked(spec, "x-unread").picked(spec, "x-a")
        assertEquals(TagReadScope.UNREAD, withRead.read)
        assertEquals("x-a", withRead.active)
        assertEquals(setOf("x-a", "x-unread"), withRead.selectedIds(spec))
        // Pipes has no All: nothing is invented for a row the active option is not in.
        assertEquals(setOf("pipes"), TagPageState("pipes").selectedIds(TagPages.PIPES))
    }

    // -- default grouping + the read scope ----------------------------------------------------------------------------

    @Test fun `the Sender page opens grouped by sender, every other view on the declared default`() {
        assertEquals(GroupMode.SENDER, ListViewPrefs.defaultFor("acc|tags:sender").group)
        assertEquals(ListView(), ListViewPrefs.defaultFor("acc|tags:proj"))
        assertEquals(ListView(), ListViewPrefs.defaultFor("acc|inbox"))
    }

    @Test fun `Unread behaves as Unread Mails and Read narrows to read mails, neither written to the saved view`() {
        val unread = ListView(read = TagReadScope.UNREAD)
        assertTrue(unread.hidesReadMails()); assertTrue(unread.shape().unreadMails)
        val read = ListView(read = TagReadScope.READ)
        assertTrue(read.shape().readMails); assertFalse(read.hidesReadMails())
        assertEquals(ListView().encode(), read.encode())
        assertTrue(ListView(filters = setOf(ListFilter.UNREAD_MAILS)).hidesReadMails())
        assertFalse(ListView(filters = setOf(ListFilter.UNREAD)).hidesReadMails())
    }

    // -- parity: nothing the app reached before is lost ----------------------------------------------------------------

    @Test fun `every section of the bar before is still declared, with the same first page`() {
        for ((id, first) in mapOf("mail" to "inbox", "rss" to "rss", "tasks" to "tasks", "home" to "home", "chat" to "chat", "video" to "whatsapp", "contacts" to "contacts")) {
            assertEquals(id, first, section(id)["pages"]!!.jsonArray[0].jsonObject["id"]!!.jsonPrimitive.content)
        }
    }

    // -- the first-row dropdown must never navigate to a row option as if it were a route (the emulator walk crashed on it) ----------

    @Test fun `a page of a tag section opens its section, never a route of its own`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "build.json").isFile && File(it, "app").isDirectory }
        val bar = File(root, "app/src/main/kotlin/app/sterna/ui/MailBottomNav.kt").readText()
        assertTrue(bar.contains("app.sterna.ui.tags.TagPages.of(e.sectionId) == null"))
        val app = File(root, "app/src/main/kotlin/app/sterna/ui/SternaApp.kt").readText()
        for (spec in TagPages.ALL) {
            assertTrue("${spec.section} is a route", app.contains("composable(\"${spec.section}\")"))
            for (row in spec.rows) for (o in row.options.filter { it.pageId != spec.section }) {
                assertFalse("${o.pageId} is a row option, not a route", app.contains("composable(\"${o.pageId}\")"))
            }
        }
    }

    @Test fun `a section that left the bar is still opened from the dropdown`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "build.json").isFile && File(it, "app").isDirectory }
        val bar = File(root, "app/src/main/kotlin/app/sterna/ui/MailBottomNav.kt").readText()
        assertTrue(bar.contains("?: offBarItem(e.sectionId)?.let { item ->"))
        val nav = File(root, "app/src/main/kotlin/app/sterna/ui/BottomNav.kt").readText()
        assertTrue(nav.contains("internal fun offBarItem(id: String): BottomNavItem?"))
    }

    @Test fun `the strip reports the page tapped last, in any row, so the title path follows the read row too`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "build.json").isFile && File(it, "app").isDirectory }
        val rows = File(root, "app/src/main/kotlin/app/sterna/ui/tags/TagPageRows.kt").readText()
        assertTrue(rows.contains("selectedId = last,"))
        assertTrue(rows.contains("last = page.id"))
    }
}
