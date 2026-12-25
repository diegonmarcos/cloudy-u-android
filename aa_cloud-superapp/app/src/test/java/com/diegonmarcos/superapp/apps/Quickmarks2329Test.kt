package com.diegonmarcos.superapp.apps

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.ColorDrawable
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.apps.Quickmarks.Installed
import com.diegonmarcos.superapp.apps.SuitePhoneAppsFragment.Entry
import com.diegonmarcos.superapp.apps.SuitePhoneAppsFragment.Folder
import com.diegonmarcos.superapp.apps.SuitePhoneAppsFragment.Group
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * #2329 Phone ▸ Apps ▸ Quickmarks: every installed third-party app is a Quickmark until its star is tapped; the Undo, the Removed list
 * and the outline star on the Phone page bring it back. The quickmarks-2329-mutation workflow breaks each property once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w1600dp-h4000dp-mdpi")
class Quickmarks2329Test : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val zeta = "org.third.zeta"
    private fun e(p: String, l: String = p) = Entry(p, l)
    private val declared = listOf(
        Group("Social", listOf(e("a.curated")), listOf(Folder("Chat", listOf(e("a.inFolder"))))),
        Group("Tools", listOf(e("t.one")), emptyList()),
    )
    private val none = Quickmarks.State()

    @After fun clean() { Quickmarks.save(ctx, none); PhoneAppsFragment.seeded = null; PhoneAppsFragment.invalidateCache() }

    private fun fill(st: Quickmarks.State, vararg apps: Installed) = Quickmarks.fill(Quickmarks.apply(declared, st), declared, st, apps.toList())
    private fun rest(g: List<Group>) = g.associate { it.title to it.rest.map { e -> e.pkg } }.filterValues { it.isNotEmpty() }

    @Test fun `an uncurated installed app is a Quickmark by default`() {
        assertTrue(Quickmarks.isQuickmark(none, "x.app"))
        assertEquals(mapOf("Others" to listOf("x.app")), rest(fill(none, Installed("x.app", "X", null))))
    }

    @Test fun `removing and undoing round-trips`() {
        val st = Quickmarks.State(added = mapOf("x.app" to Quickmarks.Add("Tools", "X")))
        val off = Quickmarks.remove(st, "x.app")
        assertFalse(Quickmarks.isQuickmark(off, "x.app"))
        assertEquals(emptyMap<String, List<String>>(), rest(fill(off, Installed("x.app", "X", null))))
        assertEquals(st, Quickmarks.restore(off, "x.app"))
        assertEquals(mapOf("Tools" to listOf("x.app")), rest(fill(Quickmarks.restore(off, "x.app"), Installed("x.app", "X", null))))
    }

    @Test fun `apps are filed by folder, curated first, the rest alphabetically, Others last`() {
        val out = fill(Quickmarks.State(added = mapOf("m.mine" to Quickmarks.Add("Tools", "Mine"))),
            Installed("z.app", "zulu", "Chat"), Installed("b.app", "Bravo", "Social"), Installed("o.app", "Odd", "Games"),
            Installed("m.mine", "Alpha", "Games"), Installed("d.app", "delta", "tools"), Installed("a.curated", "A", "Games"))
        assertEquals(listOf("Social", "Tools", "Others"), out.map { it.title })
        assertEquals(listOf("a.curated"), out[0].entries.map { it.pkg })
        assertEquals(listOf("b.app", "z.app"), out[0].rest.map { it.pkg })
        assertEquals(listOf("t.one"), out[1].entries.map { it.pkg })
        assertEquals(listOf("m.mine", "d.app"), out[1].rest.map { it.pkg })
        assertEquals(listOf("o.app"), out[2].rest.map { it.pkg })
    }

    @Test fun `an old state file migrates - removed stays removed, added keeps its group`() {
        val st = Quickmarks.parse("""{"added":[{"pkg":"x.app","group":"Tools","label":"X"}],"removed":["t.one","gone.app"]}""")
        val out = fill(st, Installed("x.app", "X", "Chat"), Installed("t.one", "T", null), Installed("gone.app", "G", null))
        assertEquals(mapOf("Tools" to listOf("x.app")), rest(out))
        assertEquals(emptyList<String>(), out[1].entries.map { it.pkg })
    }

    @Test fun `a new package becomes a Quickmark`() {
        val before = rest(fill(none, Installed("x.app", "X", null)))
        val after = rest(fill(none, Installed("x.app", "X", null), Installed("new.app", "New", null)))
        assertEquals(listOf("x.app"), before["Others"])
        assertEquals(listOf("new.app", "x.app"), after["Others"])
    }

    @Test fun `a fleet app keeps the old rule, a third-party app is marked until removed`() {
        assertFalse(Quickmarks.isQuickmark(ctx, ctx.packageName))
        assertTrue(Quickmarks.isQuickmark(ctx, zeta))
        assertFalse(Quickmarks.toggle(ctx, zeta, "Zeta"))
        assertEquals(setOf(zeta), Quickmarks.load(ctx).removed)
        assertTrue(Quickmarks.toggle(ctx, zeta, "Zeta"))
        assertEquals(none, Quickmarks.load(ctx))
    }

    private fun seedZeta() {
        val main = ComponentName(zeta, "$zeta.Main")
        shadowOf(ctx.packageManager).addActivityIfNotPresent(main)
        shadowOf(ctx.packageManager).addIntentFilterForActivity(main, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        PhoneAppsFragment.seeded = listOf(PhoneApp(zeta, main, "Zeta", ColorDrawable(0), android.os.Process.myUserHandle()))
    }

    private val tile = SuitePhoneAppsFragment.tileTag(zeta)
    private val star = Quickmarks.buttonTag(zeta)
    private fun count(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().size

    @Test fun `the star removes without launching, Undo restores, the Removed list restores`() {
        seedZeta()
        // the group the page files Zeta in: its cell sits after the folders, beyond the screen edge, so the strip is scrolled to it
        val fleet = PhonePageFleet.forContext(ctx)
        val real = SuitePhoneAppsFragment.parseGroups()
        val group = Quickmarks.fill(PhonePageFleet.groups(real, fleet), real, none, Quickmarks.installed(allApps(ctx, exclude = fleet)))
            .single { g -> g.rest.any { it.pkg == zeta } }.title
        fun seek() = runCatching {
            compose.onNodeWithTag(SuitePhoneAppsFragment.TAG_LIST).performScrollToNode(hasTestTag(SuitePhoneAppsFragment.strip(group)))
            compose.onNodeWithTag(SuitePhoneAppsFragment.strip(group)).performScrollToNode(hasTestTag(tile))
        }.isSuccess
        show(SuitePhoneAppsFragment.newInstance())
        // #2422 the same wait; a timeout also says what the page held, so a red run names the missing piece
        runCatching { compose.waitUntil(60_000) { seek() } }.onFailure {
            fun has(m: androidx.compose.ui.test.SemanticsMatcher) =
                runCatching { compose.onNodeWithTag(SuitePhoneAppsFragment.TAG_LIST).performScrollToNode(m) }.isSuccess
            System.err.println("group=$group list-has-strip=${has(hasTestTag(SuitePhoneAppsFragment.strip(group)))} " +
                "list-has-All-Apps=${has(androidx.compose.ui.test.hasText("All Apps"))} seeded=${PhoneAppsFragment.seeded?.map { it.packageName }}")
            val again = runCatching { Quickmarks.installed(allApps(ctx, exclude = fleet)) }
            System.err.println("state=${Quickmarks.load(ctx)} installed-now=${again.map { l -> l.map { it.pkg + " in " + it.folder } }}")
            has(androidx.compose.ui.test.hasText("All Apps"))
            System.err.println(compose.onRoot(useUnmergedTree = true).printToString(Int.MAX_VALUE).lines()
                .filter { "Tag:" in it || "Text =" in it }.joinToString("\n") { it.trim(' ', '|') })
            Thread.getAllStackTraces().filterKeys { it.name.startsWith("DefaultDispatcher") || it.name.startsWith("Phone") }
                .forEach { (th, st) -> System.err.println("${th.name} ${th.state}\n  " + st.take(14).joinToString("\n  ")) }
        }.getOrThrow()
        val s = compose.onNodeWithTag(star).getUnclippedBoundsInRoot()
        val t = compose.onNodeWithTag(tile).getUnclippedBoundsInRoot()
        assertTrue("hit target", s.right - s.left >= 48.dp && s.bottom - s.top >= 48.dp)
        assertTrue("the star covers the icon's centre: ${s.bottom - t.top}", s.bottom - t.top < 24.dp)
        val started = shadowOf(ctx)
        compose.onNodeWithTag(tile).performClick()
        compose.waitForIdle()
        assertEquals(zeta, started.nextStartedActivity?.component?.packageName)

        compose.onNodeWithTag(star).performClick()
        compose.waitForIdle()
        assertNull(started.nextStartedActivity)
        compose.onAllNodesWithTag(tile).assertCountEquals(0)
        assertEquals(setOf(zeta), Quickmarks.load(ctx).removed)
        compose.onNodeWithText("Removed Zeta from Quickmarks").assertExists()
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(none, Quickmarks.load(ctx))
        assertTrue("Undo did not bring the tile back", seek())

        compose.onNodeWithTag(star).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(SuitePhoneAppsFragment.TAG_LIST).performScrollToNode(hasTestTag(SuitePhoneAppsFragment.TAG_REMOVED))
        compose.onNodeWithText("Removed (1)  ▸").assertExists()
        compose.onAllNodesWithTag(star).assertCountEquals(0)
        compose.onNodeWithTag(SuitePhoneAppsFragment.TAG_REMOVED).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(star).performClick()
        compose.waitForIdle()
        assertEquals(none, Quickmarks.load(ctx))
        compose.onAllNodesWithTag(SuitePhoneAppsFragment.TAG_REMOVED).assertCountEquals(0)
        assertTrue("the Removed list's star did not bring the tile back", seek())
    }

    @Test fun `a star in a folder sheet removes the app from the folder and Undo brings it back`() {
        val fleet = PhonePageFleet.forContext(ctx)
        val page = PhonePageFleet.groups(SuitePhoneAppsFragment.parseGroups(), fleet)
        val times = PhonePageFleet.renderedPackages(page).groupingBy { it }.eachCount()
        // a member listed once on the page, so its tags are unambiguous
        val (folder, pkg) = page.flatMap { it.folders }.filter { it.opensFolder.isEmpty() }
            .firstNotNullOf { f -> f.entries.firstOrNull { times[it.pkg] == 1 }?.let { f to it.pkg } }
        val inSheet = SuitePhoneAppsFragment.tileTag("sheet:$pkg")
        show(SuitePhoneAppsFragment.newInstance())
        compose.onAllNodesWithTag(SuitePhoneAppsFragment.folderTileTag(folder.label))[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(Quickmarks.buttonTag(pkg)).performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag(inSheet).assertCountEquals(0)
        assertTrue(pkg in Quickmarks.load(ctx).removed)
        compose.onAllNodesWithText("Undo")[0].performClick()
        compose.waitForIdle()
        assertEquals(none, Quickmarks.load(ctx))
        compose.onAllNodesWithTag(inSheet).assertCountEquals(1)
    }

    @Test fun `the outline star on the Phone page adds a removed app back`() {
        Quickmarks.save(ctx, Quickmarks.State(removed = setOf(zeta)))
        val app = PhoneApp(zeta, null, "Zeta", ColorDrawable(0), android.os.Process.myUserHandle())
        showKit { PhoneFolderSheet(OpenFolder("All", listOf(app))) {} }
        compose.onNodeWithText("☆").assertExists()
        compose.onNodeWithTag(star).performClick()
        compose.waitForIdle()
        assertEquals(none, Quickmarks.load(ctx))
        compose.onAllNodesWithTag(star).assertCountEquals(0)
    }
}
