package com.diegonmarcos.superapp.launcher

import android.app.usage.UsageEvents
import com.diegonmarcos.superapp.apps.RunningApps
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2173 Cloud > Apps > Last Apps: the 28 most recently opened apps, fleet (Cloud) and phone (Phone) together, from the usage history.
 *   L1 newest first, one row per package, the time kept
 *   L2 the 28 cap
 *   L3 both kinds present, each marked from the declared fleet
 *   L4 the usage events are the source: only MOVE_TO_FOREGROUND counts, per package the last time, system packages out
 *   L5 nav order Projects < Last Apps < Actions (declared groups end at Projects; the page draws Last Apps then Actions)
 *   L6 no custom tab or chip row: the rows are plain list rows, the page keeps every group it had
 */
class CloudLastApps2173Test {
    private val fleet = setOf("com.diegonmarcos.cloudmail", "com.diegonmarcos.cloudchat")
    private fun label(p: String): String? = p.substringAfterLast('.')
    private val app = File(System.getProperty("user.dir"))

    @Test fun `L1 newest first with the time`() {
        val rows = CloudLastApps.rows(listOf("a.one" to 100L, "a.two" to 300L, "a.three" to 200L, "a.one" to 400L), fleet, label = ::label)
        assertEquals(listOf("a.one", "a.two", "a.three"), rows.map { it.pkg })
        assertEquals(listOf(400L, 300L, 200L), rows.map { it.openedAt })
    }

    @Test fun `L2 the list holds 28 when there are more`() {
        val opened = (1..60).map { "p.app$it" to it * 1000L }
        val rows = CloudLastApps.rows(opened, fleet, label = ::label)
        assertEquals(28, rows.size)
        assertEquals("p.app60", rows.first().pkg)
        assertEquals("p.app33", rows.last().pkg)
        assertEquals(5, CloudLastApps.rows(opened.take(5), fleet, label = ::label).size)
    }

    @Test fun `L3 Cloud and Phone rows both appear and a package that is not installed has no row`() {
        val rows = CloudLastApps.rows(listOf("com.diegonmarcos.cloudmail" to 3L, "com.whatsapp" to 2L, "com.diegonmarcos.cloudchat.debug" to 1L, "gone.app" to 9L), fleet) { if (it == "gone.app") null else label(it) }
        assertEquals(listOf(CloudLastApps.Kind.CLOUD, CloudLastApps.Kind.PHONE, CloudLastApps.Kind.CLOUD), rows.map { it.kind })
        assertEquals(setOf("Cloud", "Phone"), rows.map { it.kind.label }.toSet())
    }

    @Test fun `L4 usage events feed the list`() {
        val ev = listOf(
            RunningApps.Ev(UsageEvents.Event.MOVE_TO_FOREGROUND, "x.a", "A", 10), RunningApps.Ev(UsageEvents.Event.MOVE_TO_FOREGROUND, "x.a", "A", 50),
            RunningApps.Ev(UsageEvents.Event.MOVE_TO_FOREGROUND, "x.b", "B", 30), RunningApps.Ev(UsageEvents.Event.ACTIVITY_PAUSED, "x.c", "C", 99),
            RunningApps.Ev(UsageEvents.Event.MOVE_TO_FOREGROUND, "com.android.systemui", "S", 70),
        )
        val out = RunningApps.lastOpenedAt(ev, RunningApps.excluded("self", emptySet()))
        assertEquals(listOf("x.a" to 50L, "x.b" to 30L), out)
        assertEquals(RunningApps.lastOpened(ev, RunningApps.excluded("self", emptySet())), out.map { it.first })
    }

    @Test fun `L5 nav order Projects before Last Apps before Actions`() {
        val bj = JSONObject(File(app.parentFile, "build.json").readText())
        val groups = bj.getJSONObject("ui").getJSONArray("sections").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("id") == "cloud" } }
            .getJSONArray("tile_groups").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("title") } }
        val order = CloudLastApps.order(groups)
        assertTrue(order.indexOf("Projects") < order.indexOf("Last Apps"))
        assertTrue(order.indexOf("Last Apps") < order.indexOf("Actions"))
        assertEquals("Projects", groups.last())
        val src = File(app, "src/main/java/com/diegonmarcos/superapp/launcher/GroupedTilesFragment.kt").readText()
        val groupsLoop = src.indexOf("groups.forEachIndexed")
        val last = src.indexOf("item(key = \"g:lastapps\")")
        val actions = src.indexOf("item(key = \"g:actions\")")
        assertTrue(groupsLoop in 0 until last && last < actions)
    }

    @Test fun `L6 no custom tab or chip row and nothing removed from the page`() {
        val own = File(app, "src/main/java/com/diegonmarcos/superapp/launcher/CloudLastApps.kt").readText()
        for (banned in listOf("PageTabs", "FilterChip", "AssistChip", "TabRow", "ScrollableTabRow")) assertFalse("custom row $banned", own.contains(banned))
        val page = File(app, "src/main/java/com/diegonmarcos/superapp/launcher/GroupedTilesFragment.kt").readText()
        for (kept in listOf("\"Quickmarks\"", "GroupTitle(\"Actions\")", "\"All Apps\"", "\"Smart Folders\"", "\"Recently Used\"")) assertTrue("$kept lost", page.contains(kept))
    }

    @Test fun `stamp shows the absolute and the relative time`() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val t = 1_766_068_320_000L   // 2025-12-18 14:32 UTC
        assertEquals("Dec 18, 14:32 \u00b7 5 min ago", CloudLastApps.stamp(t, t + 5 * 60_000L, utc))
        assertTrue(CloudLastApps.stamp(t, t + 3 * 3_600_000L, utc).endsWith("3 h ago"))
        assertTrue(CloudLastApps.stamp(t, t + 2 * 86_400_000L, utc).endsWith("2 d ago"))
    }
}
