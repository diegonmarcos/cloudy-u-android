package com.diegonmarcos.superapp.launcher

import android.app.Application
import android.graphics.drawable.ColorDrawable
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.apps.OpenFolder
import com.diegonmarcos.superapp.apps.PhoneApp
import com.diegonmarcos.superapp.apps.PhoneFolderSheet
import com.diegonmarcos.superapp.apps.Quickmarks
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * #2329 Cloud ▸ Apps ▸ Quickmarks: every app tile is a Quickmark by default; its star removes it (Undo, the Removed list, or the
 * outline star on the app's All Apps tile bring it back), and everything declared is still on the page while nothing is removed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class CloudQuickmarks2329Test : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val groups get() = Sections.byId("cloud")!!.tileGroups
    private val nav = "extapp:cloud-nav"
    private val navStar = "cloudqm:star:$nav"

    @After fun clean() = CloudQuickmarks.save(ctx, emptySet())

    private fun t(id: String, target: String = "extapp:$id", sep: Boolean = false, soon: Boolean = false) =
        Sections.AggTile(id = id, label = id, iconName = "ic_settings", target = if (sep) "" else target, separator = sep, comingSoon = soon)

    private fun fake() = listOf(
        Sections.TileGroup("One", listOf(t("a"), t("s1", sep = true), t("b"), t("c"), t("page", "page:config/x"), t("soon", "", soon = true))),
        Sections.TileGroup("Two", listOf(t("d"), t("s2", sep = true), t("e"))),
    )

    private fun ids(g: List<Sections.TileGroup>) = g.map { it.title + ":" + it.tiles.joinToString(",") { x -> x.id } }

    @Test fun `nothing removed keeps every declared group and tile in order`() {
        val bj = JSONObject(File(System.getProperty("user.dir"), "../build.json").readText())
        val cloud = bj.getJSONObject("ui").getJSONArray("sections").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("id") == "cloud" } }
        val declared = cloud.getJSONArray("tile_groups").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.map { g ->
            g.getString("title") to g.getJSONArray("tiles").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("label") } }
        }
        val shown = CloudQuickmarks.layout(groups, emptySet())
        assertEquals(declared, shown.map { g -> g.title to g.tiles.map { it.label } })
        assertTrue(shown.flatMap { it.tiles }.count(CloudQuickmarks::isApp) > 20)
        assertEquals(emptyList<Sections.AggTile>(), CloudQuickmarks.removedTiles(groups, emptySet()))
        val keys = groups.flatMap { it.tiles }.filter(CloudQuickmarks::isApp).map(CloudQuickmarks::key)
        assertEquals("one tile, one Quickmark", keys.distinct(), keys)
    }

    @Test fun `an app tile is a Quickmark by default and removing round-trips`() {
        assertTrue(CloudQuickmarks.isQuickmark(emptySet(), "extapp:declared-tomorrow"))
        val gone = CloudQuickmarks.remove(emptySet(), "extapp:a")
        assertFalse(CloudQuickmarks.isQuickmark(gone, "extapp:a"))
        assertNotEquals(ids(fake()), ids(CloudQuickmarks.layout(fake(), gone)))
        assertEquals(emptySet<String>(), CloudQuickmarks.restore(gone, listOf("extapp:a")))
        assertEquals(listOf("a"), CloudQuickmarks.removedTiles(fake(), gone).map { it.id })
    }

    @Test fun `removal drops the tile, a lone separator and an emptied group, never a non-app tile`() {
        val f = fake()
        assertEquals(listOf("One:b,c,page,soon", "Two:d,s2,e"), ids(CloudQuickmarks.layout(f, setOf("extapp:a"))))
        assertEquals(listOf("Two:d"), ids(CloudQuickmarks.layout(f.drop(1), setOf("extapp:e"))))
        assertEquals(listOf("One:page,soon"), ids(CloudQuickmarks.layout(f, setOf("extapp:a", "extapp:b", "extapp:c", "extapp:d", "extapp:e", "page:config/x", "soon"))))
    }

    @Test fun `a folder carries a star only when everything in it is an app`() {
        val apps = t("f", "").copy(children = listOf(t("a"), t("b")))
        assertTrue(CloudQuickmarks.isApp(apps))
        assertEquals("f", CloudQuickmarks.key(apps))
        assertFalse(CloudQuickmarks.isApp(apps.copy(children = listOf(t("a"), t("p", "page:x/y")))))
    }

    @Test fun `the state persists in its own file and leaves the Phone quickmarks alone`() {
        val phone = Quickmarks.State(removed = setOf("a.phone"))
        Quickmarks.save(ctx, phone)
        CloudQuickmarks.save(ctx, setOf(nav))
        assertEquals(setOf(nav), CloudQuickmarks.load(ctx))
        assertTrue(File(ctx.filesDir, "launcher/cloud-quickmarks.json").isFile)
        assertEquals(phone, Quickmarks.load(ctx))
        assertEquals(emptySet<String>(), CloudQuickmarks.parse("not json"))
        Quickmarks.save(ctx, Quickmarks.State())
    }

    @Test fun `a tile target resolves to the packages it opens`() {
        val app = Sections.ExternalApp("x", "X", "p.hub", "p.alt", "", "p.hub", mapOf("f" to "p.fork"))
        val find = { id: String -> app.takeIf { id == "x" } }
        assertEquals(setOf("p.hub", "p.alt"), CloudQuickmarks.packagesOf("extapp:x#page:a/b", find))
        assertEquals(setOf("p.fork"), CloudQuickmarks.packagesOf("extapp:x/f", find))
        assertEquals(setOf("com.a"), CloudQuickmarks.packagesOf("app://com.a", find))
        assertEquals(emptySet<String>(), CloudQuickmarks.packagesOf("page:config/x", find))
    }

    @Test fun `the star removes without launching, the icon still launches, and Undo restores`() {
        val clicks = mutableListOf<String>()
        showKit { GroupedTilesPage("cloud") { clicks += it } }
        val star = compose.onNodeWithTag(navStar).getUnclippedBoundsInRoot()
        val icon = compose.onNodeWithTag(tileIconTag(nav), useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("hit target ${star.right - star.left}", star.right - star.left >= 48.dp && star.bottom - star.top >= 48.dp)
        val cx = (icon.left + icon.right) / 2
        val cy = (icon.top + icon.bottom) / 2
        assertFalse("the star covers the icon's centre", cx >= star.left && cx <= star.right && cy >= star.top && cy <= star.bottom)

        compose.onNodeWithTag(GroupedTilesFragment.tileTag(nav)).performClick()
        assertEquals(listOf(nav), clicks)

        compose.onNodeWithTag(navStar).performClick()
        compose.waitForIdle()
        assertEquals(listOf(nav), clicks)
        compose.onAllNodesWithTag(GroupedTilesFragment.tileTag(nav)).assertCountEquals(0)
        assertEquals(setOf(nav), CloudQuickmarks.load(ctx))
        compose.onNodeWithText("Removed Navigation from Quickmarks").assertExists()

        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag(GroupedTilesFragment.tileTag(nav)).assertCountEquals(1)
        assertEquals(emptySet<String>(), CloudQuickmarks.load(ctx))
    }

    @Test fun `the Removed list is collapsed and its outline star restores`() {
        CloudQuickmarks.save(ctx, setOf(nav))
        showKit { GroupedTilesPage("cloud") {} }
        compose.onNodeWithTag(GroupedTilesFragment.TAG_LIST).performScrollToNode(hasTestTag(GroupedTilesFragment.TAG_REMOVED))
        compose.onNodeWithText("Removed (1)  ▸").assertExists()
        compose.onAllNodesWithTag(navStar).assertCountEquals(0)
        compose.onNodeWithTag(GroupedTilesFragment.TAG_REMOVED).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(GroupedTilesFragment.TAG_LIST).performScrollToNode(hasTestTag(navStar))
        compose.onNodeWithTag(navStar).performClick()
        compose.waitForIdle()
        assertEquals(emptySet<String>(), CloudQuickmarks.load(ctx))
        compose.onAllNodesWithTag(GroupedTilesFragment.TAG_REMOVED).assertCountEquals(0)
    }

    @Test fun `a removed app carries the outline star on its All Apps tile, and the tap restores it`() {
        val pkg = Sections.externalApp("cloud-nav")!!.hubPackage
        CloudQuickmarks.save(ctx, setOf(nav))
        val app = PhoneApp(pkg, null, "Nav", ColorDrawable(0), android.os.Process.myUserHandle())
        val declared = groups
        showKit { PhoneFolderSheet(OpenFolder("Primary", listOf(app)), cloudStars = declared) {} }
        compose.onNodeWithTag("cloudqm:star:app:$pkg").performClick()
        compose.waitForIdle()
        assertEquals(emptySet<String>(), CloudQuickmarks.load(ctx))
        compose.onAllNodesWithTag("cloudqm:star:app:$pkg").assertCountEquals(0)
    }
}
