package app.sterna.ui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.io.File

/** #2183 The bottom nav is the 7 items Sender, Proj, Pipes, Home, Task, Contacts, Chat, in that order; Mail, Alerts and Video left the bar and stay declared. */
class BottomNavSevenItemsTest {
    private val ui by lazy {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "build.json").isFile && File(it, "app").isDirectory }
        Json.parseToJsonElement(File(root, "build.json").readText()).jsonObject["ui"]!!.jsonObject
    }

    @Test fun `seven items, in the owner's order`() {
        assertEquals(
            listOf("sender", "proj", "pipes", "tasks", "contacts", "chat"),
            ui["bottom_nav"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
    }

    @Test fun `Home draws the generated grid above everything it had`() {
        val dir = listOf("src/main", "app/src/main").map { java.io.File(it) }.first { it.isDirectory }
        val home = java.io.File(dir, "kotlin/app/sterna/ui/home/HomeScreen.kt").readText()
        for (kept in listOf("header = homeGridHeader(", "Hero(ui.accounts, motionOn)", "ShortcutsRow(", "QuickmarksRow(", "SubpagesList(sections, HOME_SECTION_TAG)", "NoAccounts(")) {
            assertEquals(kept, true, home.contains(kept))
        }
        assertEquals(true, java.io.File(dir, "kotlin/app/sterna/ui/home/HomeSections.kt").readText().contains("FleetHomeGrid(mailNav.sections"))
    }

    @Test fun `each item has its own label and a section that says what it does`() {
        val sections = ui["sections"]!!.jsonArray.associateBy { it.jsonObject["id"]!!.jsonPrimitive.content }
        for (id in listOf("sender", "proj", "pipes", "mail", "rss", "tasks", "home", "chat", "video", "contacts")) {
            val pages = sections.getValue(id).jsonObject["pages"]!!.jsonArray
            assertEquals("one page opens $id", true, pages.isNotEmpty())
            if (id != "home") assertNotEquals("$id has its own label", itemDescription("home"), itemDescription(id))
        }
        assertEquals("launch:com.diegonmarcos.cloudagenda", sections.getValue("tasks").jsonObject["pages"]!!.jsonArray[0].jsonObject["action"]!!.jsonPrimitive.content)
        assertEquals("launch:com.diegonmarcos.cloudcontacts", sections.getValue("contacts").jsonObject["pages"]!!.jsonArray[0].jsonObject["action"]!!.jsonPrimitive.content)
    }

    /** NEVER SIMPLIFY: every section the bar had still exists, with its pages and its action; Video only left the bar. */
    @Test fun `the sections that left the bar are still declared and reachable`() {
        val sections = ui["sections"]!!.jsonArray.associateBy { it.jsonObject["id"]!!.jsonPrimitive.content }
        val bar = ui["bottom_nav"]!!.jsonArray.map { it.jsonPrimitive.content }
        for (id in listOf("mail", "rss", "video")) {
            assertEquals("$id is off the bar", false, id in bar)
            assertEquals("$id is still a declared section", true, id in sections)
        }
        assertEquals("inbox", sections.getValue("mail").jsonObject["pages"]!!.jsonArray[0].jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals("rss", sections.getValue("rss").jsonObject["pages"]!!.jsonArray[0].jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals("launch:com.whatsapp.w4b", sections.getValue("video").jsonObject["pages"]!!.jsonArray[0].jsonObject["action"]!!.jsonPrimitive.content)
    }

    /** #1760 Home > Webmail is a declared page with a route of its own: it belongs to Home, so the shared chrome (title path, pill) is drawn for it. */
    @Test fun `a declared sub-page that is not a bar item belongs to its section`() {
        val pagesBySection = ui["sections"]!!.jsonArray.associate { sec ->
            sec.jsonObject["id"]!!.jsonPrimitive.content to (sec.jsonObject["pages"]?.jsonArray ?: emptyList()).map { it.jsonObject["id"]!!.jsonPrimitive.content }
        }
        assertEquals("home", subpageSection("webmail", pagesBySection))
        assertEquals(null, subpageSection("home", pagesBySection))
        assertEquals(null, subpageSection("inbox", pagesBySection))
        assertEquals(null, subpageSection("no-such-route", pagesBySection))
    }
}
