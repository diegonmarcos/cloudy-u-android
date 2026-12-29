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
 *   L1 newest first and the 28 cap, L2 non-launchable excluded, L3 Phone's component and data function
 *   L4 the usage events are the source: only MOVE_TO_FOREGROUND counts, per package the last time, system packages out
 *   L5 nav order Projects < Last Apps < Actions (declared groups end at Projects; the page draws Last Apps then Actions)
 *   L7 every tile carries its Cloud or Phone mark and last-opened time
 *   L6 no custom tab or chip row: the rows are plain list rows, the page keeps every group it had
 */
class CloudLastApps2173Test {
    private val fleet = setOf("com.diegonmarcos.cloudmail", "com.diegonmarcos.cloudchat")
    private fun label(p: String): String? = p.substringAfterLast('.')
    private val app = File(System.getProperty("user.dir"))

    private fun info(p: String) = com.diegonmarcos.superapp.apps.SuitePhoneAppsFragment.AppInfo(p, p, icon = null, installed = false)
    private fun src(rel: String) = File(app, "src/main/java/com/diegonmarcos/superapp/$rel").readText()

    @Test fun `L1 newest first and the 28 cap`() {
        val opened = (60 downTo 1).map { "p.app$it" }   // loadLastOpened order: newest first
        val tiles = com.diegonmarcos.superapp.apps.lastAppTiles(opened, CloudLastApps.CAP) { info(it) }
        assertEquals(28, tiles.size)
        assertEquals("p.app60", tiles.first().pkg)
        assertEquals("p.app33", tiles.last().pkg)
        assertEquals(5, com.diegonmarcos.superapp.apps.lastAppTiles(opened.take(5), CloudLastApps.CAP) { info(it) }.size)
    }

    @Test fun `L2 a package with no launcher activity gets no tile`() {
        val launchable = setOf("x.mail", "com.whatsapp")
        val tiles = com.diegonmarcos.superapp.apps.lastAppTiles(listOf("com.android.packageinstaller", "x.mail", "com.google.android.gms", "com.whatsapp", "com.android.emergency"), 28) { if (it in launchable) info(it) else null }
        assertEquals(listOf("x.mail", "com.whatsapp"), tiles.map { it.pkg })
        // the Cloud lookup is the launcher snapshot only: no PackageManager fallback that would resurrect a non-launchable package
        assertTrue(src("launcher/CloudLastApps.kt").contains("pmFallback = false"))
    }

    @Test fun `L3 Cloud Last Apps is Phone's component and data function, one sideways line`() {
        val cloud = src("launcher/GroupedTilesFragment.kt")
        val phone = src("apps/SuitePhoneAppsFragment.kt")
        assertTrue("Cloud draws usageSection", cloud.contains("usageSection(CloudLastApps.TITLE"))
        assertTrue("Phone draws usageSection", phone.contains("usageSection(BuildConfig.UI_SUITE_LAST_APPS_TITLE"))
        assertTrue("same data function", src("launcher/CloudLastApps.kt").contains("RunningApps.loadLastOpened(") && phone.contains("RunningApps.loadLastOpened("))
        assertTrue("same tile resolver and cap function", src("launcher/CloudLastApps.kt").contains("lastAppTiles(") && phone.contains("lastAppTiles("))
        // one line that scrolls sideways, one tile high: usageSection draws a TileStrip, which is a LazyRow of AppTile
        assertTrue(phone.contains("internal fun TileStrip(tag: String, content: LazyListScope.() -> Unit) {\n    LazyRow("))
        assertTrue(phone.contains("TileStrip(SuitePhoneAppsFragment.strip(title)) { for (a in apps) item(key = \"t:\${a.pkg}\") { AppTile(a) } }"))
        // the fleet (Cloud) apps are not excluded here; Phone's page excludes them
        assertTrue(src("launcher/CloudLastApps.kt").contains("loadLastOpened(ctx, emptySet())"))
        // the old text-row path is gone
        val own = src("launcher/CloudLastApps.kt")
        for (gone in listOf("CloudLastAppsRows", "rowTag", "LazyColumn", "Text(")) assertFalse("$gone", own.contains(gone))
        assertFalse(cloud.contains("CloudLastAppsRows"))
    }

    @Test fun `L7 each tile is marked Cloud or Phone with its last-opened time`() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val now = 1_797_604_320_000L   // Dec 18 2026, 14:32 UTC
        assertEquals(listOf("Cloud", "Dec 18, 14:27", "5 min ago"), CloudLastApps.caption("com.diegonmarcos.cloudmail", now - 300_000L, fleet, now, utc))
        assertEquals(listOf("Phone", "Dec 17, 14:32", "1 d ago"), CloudLastApps.caption("com.whatsapp", now - 86_400_000L, fleet, now, utc))
        assertEquals(listOf("Phone"), CloudLastApps.caption("com.whatsapp", null, fleet, now, utc))
        assertTrue(src("launcher/CloudLastApps.kt").contains("caption(it.pkg, at[it.pkg], fleet, now)"))
        assertTrue(src("apps/SuitePhoneAppsFragment.kt").contains("for (line in app.caption) Text(line"))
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
        val last = src.indexOf("key = \"g:lastapps\")")
        val actions = src.indexOf("item(key = \"g:actions\")")
        assertTrue(groupsLoop in 0 until last && last < actions)
    }

    @Test fun `L6 no custom tab or chip row and nothing removed from the page`() {
        val own = File(app, "src/main/java/com/diegonmarcos/superapp/launcher/CloudLastApps.kt").readText()
        for (banned in listOf("PageTabs", "FilterChip", "AssistChip", "TabRow", "ScrollableTabRow")) assertFalse("custom row $banned", own.contains(banned))
        val page = File(app, "src/main/java/com/diegonmarcos/superapp/launcher/GroupedTilesFragment.kt").readText()
        for (kept in listOf("\"Quickmarks\"", "GroupTitle(\"Actions\")", "\"All Apps\"", "\"Smart Folders\"", "\"Recently Used\"")) assertTrue("$kept lost", page.contains(kept))
    }
}
