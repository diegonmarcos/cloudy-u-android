package com.diegonmarcos.cloudagenda

import com.diegonmarcos.cloudagenda.ui.Declarations
import com.diegonmarcos.cloudagenda.ui.Ids
import com.diegonmarcos.superapp.bottomnav.TabSurface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The declared navigation (build.json::ui, baked into BuildConfig) against the ids Kotlin dispatches on. */
class NavDeclTest {
    private val nav = Declarations.nav

    @Test fun `the declaration is valid and opens on Home`() {
        assertEquals(emptyList<String>(), nav.problems())
        assertEquals(Ids.HOME, nav.default()?.id)
    }

    // #1964 the island has Clock in Library's place; #1974 Files has Backlog's slot
    @Test fun `the island is Inbox, Files, Home, Tasks, Clock`() {
        assertEquals(listOf("inboxes", "files", "home", "tasks", "clock"), nav.bottomNav)
        assertTrue("library" !in nav.bottomNav && "backlogs" !in nav.bottomNav)
        assertEquals("clock", nav.bottomSections().last().icon)
    }

    // #1974 Home is the Overview only (Projects and Library are owner-named removals); every old route still resolves
    @Test fun `old routes resolve and Home has no Projects or Library page`() {
        assertEquals(listOf(Ids.PAGE_OVERVIEW), nav.section(Ids.HOME)!!.pages.map { it.id })
        assertEquals(Ids.FILES to Ids.PAGE_ASSETS, Ids.resolve("library").let { it.first to it.second })
        assertEquals(Ids.FILES to Ids.PAGE_ASSETS, Ids.resolve("home", "library").let { it.first to it.second })
        assertEquals(Ids.TASKS to Ids.PAGE_BACKLOG, Ids.resolve("backlogs").let { it.first to it.second })
        assertEquals(Ids.TASKS to Ids.PAGE_BACKLOG, Ids.resolve("backlogs", "backlogs").let { it.first to it.second })
        // #2054 the Clock's old single page (and the route that reached it) lands on the World clock, the bar's first page
        assertEquals(Ids.CLOCK to Ids.PAGE_CLOCK_WORLD, Ids.resolve("tasks", "clock").let { it.first to it.second })
        assertEquals(Ids.CLOCK to Ids.PAGE_CLOCK_WORLD, Ids.resolve("clock", Ids.PAGE_CLOCK).let { it.first to it.second })
        assertEquals(Ids.CLOCK to Ids.PAGE_CLOCK_WORLD, Ids.resolve("clock", "worldclock").let { it.first to it.second })
        for ((_, target) in Ids.ALIASES) assertTrue(nav.section(target.first)!!.pages.any { it.id == target.second })
    }

    // #1964 the Clock's subpages are Cloud Calc's Tools > Clock modes, declared once in the lib
    @Test fun `the Clock subpages equal Cloud Calc's Tools Clock`() {
        val calc = java.io.File("../../ac_cloud-calc/build.json")
        assertTrue("Cloud Calc's build.json must be readable from the checkout: " + calc.absolutePath, calc.isFile)
        val modes = org.json.JSONObject(calc.readText()).getJSONObject("ui").getJSONArray("modes")
        val calcClock = (0 until modes.length()).map { modes.getJSONObject(it) }.filter { it.optString("tab") == "clock" }.map { it.getString("id") }
        // #1987 Calc keeps only the World clock (owner-named removal); Cloud Tasks keeps every page, unchanged
        assertEquals(listOf("world"), calcClock)
        assertEquals(com.diegonmarcos.clocktools.ClockSubpages.CALC, calcClock)
        assertEquals(listOf("world", "alarms", "timers", "stopwatch", "interval", "bedtime", "pomodoro"), com.diegonmarcos.clocktools.ClockSubpages.IDS)
    }

    // #2054 the Clock's subpages are the section's top subpage bar: World clock, Alarms, then the island's order; every page of the
    // island (ClockSubpages.IDS) is on it once (rule 16 parity), each with a label and a catalog icon, and every old Clock id lands
    @Test fun `the Clock's top subpage bar is World clock, Alarms, then the rest, and holds every Clock page`() {
        val clock = nav.section(Ids.CLOCK)!!
        assertEquals(listOf("world", "alarms", "stopwatch", "timers", "interval", "bedtime", "pomodoro"), clock.pages.map { it.id })
        assertEquals(com.diegonmarcos.clocktools.ClockSubpages.BAR, clock.pages.map { it.id })
        assertEquals(com.diegonmarcos.clocktools.ClockSubpages.IDS.sorted(), clock.pages.map { it.id }.sorted())
        assertEquals("Clock", clock.label); assertEquals("clock", clock.icon)
        for (p in clock.pages) {
            assertTrue("${p.id} has a label", p.label.isNotBlank())
            assertTrue("${p.id} icon ${p.icon} is in the catalog", com.diegonmarcos.superapp.uiicons.UiIcons.has(p.icon))
        }
        assertEquals(Ids.PAGE_CLOCK_WORLD, clock.page(null)?.id)
        assertEquals(Ids.PAGE_CLOCK_WORLD, clock.page(Ids.PAGE_CLOCK)?.id)
        for (old in listOf("clock", "worldclock", "0", "1", "6") + com.diegonmarcos.clocktools.ClockSubpages.IDS) {
            val id = com.diegonmarcos.clocktools.ClockSubpages.resolve(old)
            assertTrue("old id $old lands on a declared page ($id)", clock.pages.any { it.id == id })
        }
    }

    // #1987 the Clock pages Calc handed over are declared here (ui.clock_modes) with Calc's numbers, which are the lib's DEFAULT this app runs on
    @Test fun `the Clock pages Calc handed over are declared in Cloud Tasks with the numbers the lib uses`() {
        val ui = org.json.JSONObject(java.io.File("../build.json").readText()).getJSONObject("ui")
        val modes = ui.getJSONArray("clock_modes").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        assertEquals(com.diegonmarcos.clocktools.ClockSubpages.MOVED_TO_TASKS, modes.map { it.getString("id") })
        val parsed = com.diegonmarcos.clocktools.ClockConfig.parse(modes.associate { it.getString("kind") to it.getJSONObject("clock").toString() })
        assertEquals(com.diegonmarcos.clocktools.ClockConfig.DEFAULT, parsed.copy(zones = com.diegonmarcos.clocktools.ClockConfig.DEFAULT.zones))
    }

    @Test fun `every id Kotlin dispatches on is declared and every declared section is dispatched`() {
        assertEquals(setOf(Ids.INBOXES, Ids.FILES, Ids.HOME, Ids.TASKS, Ids.CLOCK, Ids.SETTINGS), nav.sections.map { it.id }.toSet())
        assertEquals(listOf(Ids.PAGE_BACKLOG, Ids.PAGE_CALENDAR, Ids.PAGE_LIST, Ids.PAGE_GANTT, Ids.PAGE_KANBAN, Ids.PAGE_MINDMAP), nav.section(Ids.TASKS)!!.pages.map { it.id })
        assertEquals(
            listOf(Ids.PAGE_APPEARANCE, Ids.PAGE_AGENT, Ids.PAGE_INBOX, Ids.PAGE_FEEDS, Ids.PAGE_GENERAL, Ids.PAGE_PERMS, Ids.PAGE_ABOUT),   // #1852 own pages first
            nav.section(Ids.SETTINGS)!!.pages.map { it.id },
        )
        assertEquals(listOf(Ids.PAGE_NOTES, Ids.PAGE_SYNCED), nav.section(Ids.INBOXES)!!.pages.map { it.id })
        assertEquals(listOf(Ids.PAGE_ROADMAP, Ids.PAGE_ASSETS), nav.section(Ids.FILES)!!.pages.map { it.id })
        assertEquals(Ids.CLOCK_PAGES, nav.section(Ids.CLOCK)!!.pages.map { it.id })
        assertEquals(listOf(Ids.PAGE_OVERVIEW), nav.section(Ids.HOME)!!.pages.map { it.id })
    }

    @Test fun `Inboxes has the sub-pages Notes then Synced, and opens on Notes`() {
        val pages = nav.section(Ids.INBOXES)!!.pages
        assertEquals(listOf("Notes", "Synced"), pages.map { it.label })
        assertEquals(Ids.PAGE_NOTES, nav.section(Ids.INBOXES)!!.page(null)?.id)
    }

    @Test fun `Settings is declared but not on the island`() {
        assertTrue(Ids.SETTINGS !in nav.bottomNav)
        assertTrue(nav.bottomSections().none { it.id == Ids.SETTINGS })
    }

    @Test fun `strips follow the app's light and dark mode`() {
        assertEquals(TabSurface.Dark, nav.stripSurface(Ids.TASKS, darkTheme = true))
        assertEquals(TabSurface.Light, nav.stripSurface(Ids.TASKS, darkTheme = false))
        assertEquals(TabSurface.Light, nav.stripSurface(Ids.SETTINGS, darkTheme = false, pageId = Ids.PAGE_AGENT))
    }
}
