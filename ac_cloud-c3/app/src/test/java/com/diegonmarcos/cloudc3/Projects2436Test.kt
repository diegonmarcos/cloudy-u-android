package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.toSize
import com.diegonmarcos.cloudc3.pages.ProjectsHome
import com.diegonmarcos.cloudc3.pages.ProjectsHomeScreen
import com.diegonmarcos.cloudc3.pages.ProjectsNav
import com.diegonmarcos.cloudc3.pages.c3KitPalette
import com.diegonmarcos.cloudlib.projhome.LocalBannerFetch
import com.diegonmarcos.cloudlib.projhome.LocalBannerLoadContext
import com.diegonmarcos.cloudlib.projhome.ProjBannerImage
import com.diegonmarcos.cloudlib.projhome.ProjBanners
import com.diegonmarcos.cloudlib.projhome.ProjHome
import com.diegonmarcos.cloudlib.projhome.ProjHomeGroup
import com.diegonmarcos.cloudlib.projhome.ProjHomeTags
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #2436 Projects > Home: every area's animated banner is drawn from the APK with no network, the cards hold no divider line, and Notify sits under Cloudy-C3 > Obsv.
 * Each rule is also run on a broken copy and must fail there. The screenshot is written to app/build/c3-1983/, which the ship uploads.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h4200dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Projects2436Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private val sections by lazy { Declarations.decodeChunks(BuildConfig.UI_SECTIONS_B64) }
    private val groups by lazy { ProjHome.visibleGroups(ProjectsHome.groups(Declarations.projectsDocsPages) { ProjectsNav.str(ProjectsNav.attrs(it), "short_label") }, ProjectsHome.banners(sections)) }

    private fun node(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)
    private fun rect(tag: String) = node(tag).fetchSemanticsNode().let { Rect(it.positionInRoot, it.size.toSize()) }
    /** A banner that draws its image says so; the placeholder panel does not. */
    private fun drawn(tag: String) = node(tag).fetchSemanticsNode().config.toString().contains("banner:")
    private fun save() {
        val out = File(FleetFixtures.moduleDir(), "app/build/c3-1983").apply { mkdirs() }
        java.io.FileOutputStream(File(out, "c3-2436-projects-home.png")).use { compose.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun page(palette: (android.content.Context) -> KitPalette) = compose.setContent {
        androidx.compose.runtime.CompositionLocalProvider(LocalBannerLoadContext provides kotlin.coroutines.EmptyCoroutineContext, LocalBannerFetch provides { _: String -> null }) {
            CloudKitTheme(palette(LocalContext.current)) { ProjectsHomeScreen {} }
        }
    }

    /** The pixel rows of [area] that are one line of [color] from side to side. */
    private fun lines(b: android.graphics.Bitmap, area: Rect, color: Int): List<Int> = (area.top.toInt() until area.bottom.toInt()).filter { y ->
        val xs = area.left.toInt() until area.right.toInt()
        xs.count { b.getPixel(it, y) == color } > xs.count() * 9 / 10
    }

    @Test
    fun `every banner is a file in the APK, the gifs animated`() {
        val banners = ProjectsHome.banners(sections)
        assertEquals(8, banners.size)
        val assets = RuntimeEnvironment.getApplication().assets
        for ((id, e) in banners) {
            val bytes = ProjBanners.bytes(e, { assets.open(it) }) { null }
            assertTrue("$id has no bundled image: ${e.asset}", bytes != null && ProjBanners.decode(bytes) != null)
            // an animated GIF declares a delay per frame (graphic control extension 21 F9 04): more than one is more than one frame
            if (e.asset.endsWith(".gif")) assertTrue("$id is a still image", (0 until bytes!!.size - 2).count { bytes[it] == 0x21.toByte() && bytes[it + 1] == 0xF9.toByte() && bytes[it + 2] == 4.toByte() } > 1)
        }
        // broken copy: an asset that is not there and no network gives nothing
        assertEquals(null, ProjBanners.bytes(ProjBanners.Entry("https://x.invalid/a.gif", "banners/nothing.gif"), { assets.open(it) }) { null })
    }

    @Test
    fun `every area draws its banner at full height with no network`() {
        page { c3KitPalette(it) }
        compose.waitForIdle()
        for (g in groups) {
            val tag = ProjHomeTags.banner(g.id)
            assertTrue("${g.id} banner is not drawn", drawn(tag))
            assertEquals(g.id, ProjBanners.HEIGHT_DP.toFloat(), rect(tag).height, 0f)
        }
        save()
    }

    @Test
    fun `mutant - a banner that cannot be read is a placeholder, never a drawn banner`() {
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalBannerLoadContext provides kotlin.coroutines.EmptyCoroutineContext, LocalBannerFetch provides { _: String -> null }) {
                CloudKitTheme(KitPalette(Color.Black, Color.DarkGray, Color.White, Color.LightGray, Color.Cyan, Color.Red, Color.Black)) {
                    Column { ProjBannerImage(ProjBanners.Entry("https://x.invalid/a.gif", ""), "Unix", "broken") }
                }
            }
        }
        compose.waitForIdle()
        node("broken").assertExists()
        assertFalse(drawn("broken"))
    }

    @Test
    fun `no divider line between the project rows of a card`() {
        page { KitPalette(Color.Black, Color.DarkGray, Color.White, Color.LightGray, Color.Cyan, Color.Red, Color.Black) }
        compose.waitForIdle()
        val shot = compose.onRoot().captureToImage().asAndroidBitmap().copy(android.graphics.Bitmap.Config.ARGB_8888, true)
        val red = android.graphics.Color.RED
        val cards = groups.filter { it.leaves.size > 1 }.map { g ->
            val first = rect(ProjHomeTags.row(g.leaves.first().id))
            val last = rect(ProjHomeTags.row(g.leaves.last().id))
            // inside the card's own 1dp frame
            Rect(first.left + 2f, first.top + 1f, first.right - 2f, last.bottom - 1f)
        }
        assertTrue(cards.size >= 6)
        for (c in cards) assertEquals("a line across the card", emptyList<Int>(), lines(shot, c, red))
        // broken copy: one divider drawn back between two rows is caught
        val y = rect(ProjHomeTags.row(groups.first { it.leaves.size > 1 }.leaves[1].id)).top.toInt()
        android.graphics.Canvas(shot).drawRect(cards.first().left - 2f, y.toFloat(), cards.first().right + 2f, y + 1f, android.graphics.Paint().apply { color = red })
        assertEquals(listOf(y), lines(shot, cards.first(), red))
    }

    /** The project whose row lists [id]. */
    private fun holder(gs: List<ProjHomeGroup>, id: String) = gs.flatMap { it.leaves }.filter { l -> l.services.any { it.id == id } }.map { it.id }

    @Test
    fun `Notify sits under Cloudy-C3 Obsv and nowhere under FinTerm`() {
        assertEquals(listOf("prj-unix-cloudy"), holder(groups, Notify2436.ID))
        val cloudy = groups.flatMap { it.leaves }.first { it.id == "prj-unix-cloudy" }
        assertEquals(listOf("svc_network", "svc_agi", "svc_stores", "svc_obsv", Notify2436.ID), cloudy.services.map { it.id })
        assertEquals("Notify", cloudy.services.last().label)
        val pages = Declarations.projectsDocsPages.flatMap { it.pages }
        val obsv = pages.first { it.id == "prj-unix-cloudy" }.pages.first { it.id == "svc_obsv" }
        assertTrue(obsv.pages.any { it.id == Notify2436.ID })
        fun all(p: com.diegonmarcos.superapp.bottomnav.NavPage): List<String> = listOf(p.id) + p.pages.flatMap { all(it) }
        assertTrue(all(pages.first { it.id == "prj-capital-finterm" }).none { "ntfy" in it })
        // broken copy: Notify listed back on FinTerm is caught
        val back = groups.map { g -> g.copy(leaves = g.leaves.map { l -> if (l.id == "prj-capital-finterm") l.copy(services = l.services + cloudy.services.last()) else l }) }
        assertEquals(listOf("prj-unix-cloudy", "prj-capital-finterm"), holder(back, Notify2436.ID))
    }
}
