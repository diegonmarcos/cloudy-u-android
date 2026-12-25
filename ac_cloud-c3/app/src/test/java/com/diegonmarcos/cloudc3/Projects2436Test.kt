package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.toSize
import com.diegonmarcos.cloudc3.pages.ProjectsHome
import com.diegonmarcos.cloudc3.pages.ProjectsHomeScreen
import com.diegonmarcos.cloudc3.pages.ProjectsNav
import com.diegonmarcos.cloudc3.pages.c3KitPalette
import com.diegonmarcos.cloudc3.pages.cachedBannerFetch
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
 * #2436 Projects > Home: every area's animated banner is fetched from its declared url, kept on the phone and drawn (a panel until then), the cards hold no divider line, and Notify sits under Cloudy-C3 > Obsv.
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

    /** The network of the test: the very files the declared urls serve (Cloud Me's banner folder), by file name. */
    private val served: (String) -> ByteArray? = { url -> File(FleetFixtures.moduleDir(), "../ac_cloud-me/data/web/banners/" + url.substringAfterLast('/')).takeIf { it.isFile }?.readBytes() }

    private fun node(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)
    private fun rect(tag: String) = node(tag).fetchSemanticsNode().let { Rect(it.positionInWindow, it.size.toSize()) }
    /** A banner that draws its image says so; the placeholder panel does not. */
    private fun drawn(tag: String) = node(tag).fetchSemanticsNode().config.toString().contains("banner:")
    /** The window drawn into a bitmap (software draw of the real view tree); captureToImage can time out under Robolectric. */
    private fun window(): android.graphics.Bitmap {
        lateinit var shot: android.graphics.Bitmap
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            shot = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(shot))
        }
        return shot
    }
    private fun save() {
        val out = File(FleetFixtures.moduleDir(), "app/build/c3-1983").apply { mkdirs() }
        java.io.FileOutputStream(File(out, "c3-2436-projects-home.png")).use { window().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun page(palette: (android.content.Context) -> KitPalette) = compose.setContent {
        androidx.compose.runtime.CompositionLocalProvider(LocalBannerLoadContext provides kotlin.coroutines.EmptyCoroutineContext, LocalBannerFetch provides served) {
            CloudKitTheme(palette(LocalContext.current)) { ProjectsHomeScreen {} }
        }
    }

    /** The pixel rows of [area] that are one line of [color] from side to side. */
    private fun lines(b: android.graphics.Bitmap, area: Rect, color: Int): List<Int> = (area.top.toInt() until area.bottom.toInt()).filter { y ->
        val xs = area.left.toInt() until area.right.toInt()
        xs.count { b.getPixel(it, y) == color } > xs.count() * 9 / 10
    }

    @Test
    fun `every banner url serves an image the loader animates`() {
        val banners = ProjectsHome.banners(sections)
        assertEquals(8, banners.size)
        for ((id, e) in banners) {
            assertEquals("$id: nothing is bundled", "", e.asset)
            assertTrue(id, e.url.startsWith("https://linktree.diegonmarcos.com/public/images/banners/"))
            val bytes = ProjBanners.bytes(e, { null }, served)
            assertTrue("$id has no image at ${e.url}", bytes != null && ProjBanners.decode(bytes) != null)
            // an animated GIF declares a delay per frame (graphic control extension 21 F9 04): more than one is more than one frame
            if (e.url.endsWith(".gif")) assertTrue("$id is a still image", (0 until bytes!!.size - 2).count { bytes[it] == 0x21.toByte() && bytes[it + 1] == 0xF9.toByte() && bytes[it + 2] == 4.toByte() } > 1)
        }
    }

    @Test
    fun `a fetched banner is kept on the phone and served when the network is gone`() {
        val dir = File(RuntimeEnvironment.getApplication().cacheDir, "banners-2436").apply { deleteRecursively() }
        val url = "https://linktree.diegonmarcos.com/public/images/banners/cloud.gif"
        val gif = served(url)!!
        var asked = 0
        assertTrue(gif.contentEquals(cachedBannerFetch(dir) { asked++; gif }(url)))
        assertTrue(gif.contentEquals(cachedBannerFetch(dir) { asked++; null }(url)))
        assertEquals("a copy of today is not asked for again", 1, asked)
        File(dir, "cloud.gif").setLastModified(0)
        assertTrue("an old copy is served when the network does not answer", gif.contentEquals(cachedBannerFetch(dir) { asked++; null }(url)))
        assertEquals(2, asked)
        // broken copy: an error page is neither kept nor shown
        assertEquals(null, cachedBannerFetch(dir) { "<html>not an image</html>".toByteArray() }("https://x.invalid/other.gif"))
        assertFalse(File(dir, "other.gif").exists())
    }

    @Test
    fun `every area draws its banner at full height and the page is captured`() {
        page { c3KitPalette(it) }
        compose.waitForIdle()
        assertTrue(groups.size >= 8)
        for (g in groups) {
            val tag = ProjHomeTags.banner(g.id)
            assertTrue("${g.id} banner is not drawn", drawn(tag))
            assertEquals(g.id, ProjBanners.HEIGHT_DP.toFloat(), rect(tag).height, 0f)
        }
        save()
        assertTrue(File(FleetFixtures.moduleDir(), "app/build/c3-1983/c3-2436-projects-home.png").length() > 10_000)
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
        val shot = window()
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
