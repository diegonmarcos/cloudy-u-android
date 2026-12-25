package com.diegonmarcos.superapp.apps

import android.app.Application
import android.graphics.drawable.ColorDrawable
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.apps.Quickmarks.Installed
import com.diegonmarcos.superapp.apps.SuitePhoneAppsFragment.Group
import com.diegonmarcos.superapp.launcher.AppLongPressMenu
import com.diegonmarcos.superapp.ui.KitPageHarness
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.coroutines.EmptyCoroutineContext

/**
 * #2431 Phone ▸ Apps ▸ Quickmarks: every filed app sits inside a predefined folder, over the REAL declarations and the served
 * filing dataset's source (data/fleet/quickmark-filing.json).
 * The quickmarks-2329-mutation workflow breaks each property once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w800dp-h2000dp-mdpi")
class Quickmarks2431Test : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val declared = SuitePhoneAppsFragment.parseGroups()
    private val curated = Quickmarks.curatedPkgs(declared)
    private val none = Quickmarks.State()
    private val filing = Quickmarks.parseFiling(File(System.getProperty("user.dir"), "../../data/fleet/quickmark-filing.json").readText())

    private val loadContext = SuitePhoneAppsFragment.loadContext
    private val beforeLoad = SuitePhoneAppsFragment.beforeLoad

    @After fun clean() {
        Quickmarks.save(ctx, none)
        SuitePhoneAppsFragment.loadContext = loadContext
        SuitePhoneAppsFragment.beforeLoad = beforeLoad
        PhoneAppsFragment.seeded = null
        PhoneAppsFragment.invalidateCache()
    }

    @Test fun `apps that load after the page is drawn still get their folder`() {
        val pkg = "org.third.late"
        PhoneAppsFragment.seeded = listOf(PhoneApp(pkg, null, "Late", ColorDrawable(0), android.os.Process.myUserHandle()))
        val gate = CompletableDeferred<Unit>()
        SuitePhoneAppsFragment.loadContext = EmptyCoroutineContext
        SuitePhoneAppsFragment.beforeLoad = { gate.await() }
        show(SuitePhoneAppsFragment.newInstance())
        val others = SuitePhoneAppsFragment.strip("Others")
        compose.onAllNodesWithTag(others).assertCountEquals(0)
        compose.runOnUiThread { gate.complete(Unit) }
        compose.waitForIdle()
        compose.onNodeWithTag(SuitePhoneAppsFragment.TAG_LIST).performScrollToNode(hasTestTag(others))
        compose.onAllNodesWithTag(others).assertCountEquals(1)
    }

    /** package to (All Apps folder, category) as the owner's phone has them */
    private val phone = listOf(
        "com.google.android.calculator" to ("Calc" to null), "com.google.earth" to ("Nav" to null),
        "com.beeper.android" to ("Chat" to null), "com.trianguloy.openInWhatsapp" to ("Messenger" to null),
        "com.airbnb.android" to ("Hotels" to null), "com.mo2o.alsa" to ("Transports" to null),
        "ee.mtakso.client" to ("City Mobility" to null), "com.bodybike.bbsmartplus" to ("Health" to null),
        "com.oceanwing.soundcore" to ("Media Center" to null), "com.samsung.android.game.gamehome" to ("Games" to null),
        "x.plan" to ("Agenda" to null), "x.game" to ("Others" to "game"), "x.unknown" to (null to null),
    )
    private val expected = mapOf(
        "com.google.android.calculator" to "Primary/Calc", "com.google.earth" to "Primary/Nav",
        "com.beeper.android" to "Communication/Messenger", "com.trianguloy.openInWhatsapp" to "Communication/Messenger",
        "com.airbnb.android" to "Services · City/Hotels", "com.mo2o.alsa" to "Services · City/Transports",
        "ee.mtakso.client" to "Services · City/City Mobility", "com.bodybike.bbsmartplus" to "Services · City/City Mobility",
        "com.oceanwing.soundcore" to "Services · Leisure/Media Center", "com.samsung.android.game.gamehome" to "Services · Leisure/Games",
        "x.plan" to "Data/Tasks", "x.game" to "Services · Leisure/Games", "x.unknown" to "Others/Others",
    )
    private val apps = phone.map { (pkg, at) -> Installed(pkg, pkg, at.first, at.second) }

    private fun fill(st: Quickmarks.State, apps: List<Installed> = this.apps) = Quickmarks.fill(Quickmarks.apply(declared, st), declared, st, apps, filing)
    private fun placed(g: List<Group>): Map<String, String> =
        g.flatMap { grp -> grp.folders.flatMap { f -> f.filed.map { it.pkg to "${grp.title}/${f.label}" } } }.toMap()

    @Test fun `no third-party app is a loose tile in a group row`() {
        val st = Quickmarks.State(added = mapOf("x.mine" to Quickmarks.Add("Primary", "Mine"), "x.old" to Quickmarks.Add("Gone group", "Old")))
        val loose = fill(st).flatMap { g -> g.entries.map { it.pkg } }.filter { it !in curated }
        assertEquals(emptyList<String>(), loose)
        assertTrue(placed(fill(st)).keys.containsAll(listOf("x.mine", "x.old")))
    }

    @Test fun `each app is filed in the expected folder`() {
        assertTrue("the fixture names curated apps", apps.none { it.pkg in curated })
        assertEquals(expected, placed(fill(none)))
    }

    @Test fun `every declared filing target exists`() {
        val f = filing
        val keys = Quickmarks.targets(declared, f).flatMap { (g, fs) -> fs.map { "$g/${it.label}" } }.toSet()
        assertEquals(emptyList<String>(), (f.apps.values + f.phoneFolders.values + f.categories.values + f.fallback).filter { it !in keys })
    }

    @Test fun `a Move to folder is remembered, for a filed and for a curated app`() {
        val cur = "com.spotify.music"
        assertTrue(cur in curated)
        Quickmarks.move(ctx, "x.unknown", "Primary/Calc")
        Quickmarks.move(ctx, cur, "Data/Drive")
        val out = fill(Quickmarks.load(ctx))
        assertEquals("Primary/Calc", placed(out)["x.unknown"])
        assertEquals("Data/Drive", placed(out)[cur])
        assertTrue("moved app still in its old folder", out.flatMap { it.folders }.none { f -> f.entries.any { it.pkg == cur } })
    }

    @Test fun `the set of quickmarked packages is unchanged, only the place differs`() {
        val st = Quickmarks.State(added = mapOf("x.mine" to Quickmarks.Add("Gone group", "Mine")), removed = setOf("x.game", "com.slack.none", "com.spotify.music"),
            moved = mapOf("com.Slack" to "Primary/Nav", "x.plan" to "Gone/Folder"))
        val before = (PhonePageFleet.renderedPackages(Quickmarks.apply(declared, st)) +
            apps.filter { Quickmarks.isQuickmark(st, it.pkg) }.map { it.pkg }).toSet()
        assertEquals(before, PhonePageFleet.renderedPackages(fill(st)).toSet())
    }

    @Test fun `long-press offers Move to folder and the picker remembers the choice`() {
        fun rows(pkg: String) = AppLongPressMenu.sectionsFor(ctx, pkg, "App") {}.flatMap { s -> s.rows.map { it.label } }
        assertTrue("Move to folder" in rows("x.unknown"))
        assertTrue("a Cloud app is not on the Phone page", "Move to folder" !in rows(ctx.packageName))
        var closed = false
        showKit { Quickmarks.MovePicker(ctx, "x.unknown") { closed = true } }
        compose.onNodeWithTag("quickmark:move:Services · City/Hotels").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(closed)
        assertEquals("Services · City/Hotels", Quickmarks.load(ctx).moved["x.unknown"])
    }
}
