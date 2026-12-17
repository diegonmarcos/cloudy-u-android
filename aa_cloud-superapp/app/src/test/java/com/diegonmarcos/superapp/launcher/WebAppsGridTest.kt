package com.diegonmarcos.superapp.launcher

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import com.diegonmarcos.superapp.bottomnav.PageTabsTags
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * #2148 - Cloud ▸ WebApps IS the Cloud ▸ Apps page (same groups, titles, glyphs, folders, tile composable and style), narrowed to the Cloud
 * APKs that have a Kotlin/Wasm web build, each tile opening its web build. No child pages, no second tab row. Phone ▸ WebApps is a different
 * page (the site route phone/webapps/) and declares the same "no child pages".
 *
 *   G1 field parity: all 17 web builds are present, each with the label and glyph of its Apps tile and its web link
 *   G2 every group of the page is a group of Cloud ▸ Apps (same title, glyph, relative order), every tile an Apps tile with only its target changed
 *   G3 the page is drawn by the SAME composable as Cloud ▸ Apps (TileStrip / TileCell in GroupedTilesFragment): same banner, group title, tile
 *      and cell bounds, no Actions / All Apps; and the source has one strip call site, no wrap or style switch for the page's own groups
 *   G4 no second tab row: the page draws no tab strip, and Sections parses Cloud and Phone WebApps with no child pages, tabs or hub
 *   G5 Cloud and Phone WebApps are different pages with different sources
 *   P1..P3 Phone ▸ WebApps: native, every app and group of phone-webapps.json, each app's own icon asset, same strip, no tab row
 *   S1 writes build/configs-screens/webapps-vs-apps@{apps,webapps,pre-regression-chips,phone-webapps,side-by-side}.png (uploaded by configs-screens.yml)
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w384dp-h832dp-450dpi")
class WebAppsGridTest : KitPageHarness() {

    /** (app id, label, glyph): the Cloud APKs with a Kotlin/Wasm web build (the cloud-webapps site's wasm list, pre-regression). */
    private val expected = listOf(
        Triple("cloud-dialer", "Dialer", "ic_p_dialer"), Triple("cloud-myterminal", "MyTerm.", "ic_code"), Triple("cloud-code", "Code", "ic_ide"),
        Triple("cloud-nav", "Navigation", "ic_nav"), Triple("cloud-news", "News", "ic_rss"), Triple("cloud-wallet", "Wallet", "ic_wallet"),
        Triple("cloud-me", "Me", "ic_vcard"), Triple("cloud-browser", "Browser", "ic_world"), Triple("cloud-vault", "Vault", "ic_vault"),
        Triple("cloud-office", "Office", "ic_sheets"), Triple("cloud-camera", "Camera", "ic_camera"), Triple("cloud-notes", "Notes", "ic_notes"),
        Triple("cloud-search", "Search", "ic_cloud_search"), Triple("cloud-tools-small-llms", "Tools", "ic_tools_small_llms"),
        Triple("cloud-store", "Store", "ic_refresh"), Triple("cloud-drive", "Drive", "ic_drive"),   // #2159 no Account web build: Account is a page of the SuperApp, not an app tile
    )
    private val base = "https://diegonmarcos.github.io/cloud-web/apps/"
    private val cloud get() = Sections.byId("cloud")!!
    private val groups get() = cloud.tileGroupsByPage["webapps"].orEmpty()
    private fun leaves(g: Sections.TileGroup) = g.tiles.filter { !it.separator }.flatMap { it.destinations }
    private val tiles get() = groups.flatMap { leaves(it) }
    private val appsLeaves get() = cloud.tileGroups.flatMap { leaves(it) }

    @Test fun `G1 every Cloud APK web build is there with its Apps label, glyph and link`() {
        for ((app, label, icon) in expected) {
            val t = tiles.filter { it.target == "$base$app/" }
            assertTrue("$app has a web build tile", t.isNotEmpty())
            val src = appsLeaves.filter { it.target == "extapp:$app" }
            assertTrue("$app is a Cloud Apps tile", src.isNotEmpty())
            assertTrue("$app keeps the label and glyph of an Apps tile ($label/$icon)", t.any { w -> src.any { it.label == w.label && it.iconName == w.iconName } })
            assertEquals("$app first tile", label to icon, t.first().label to t.first().iconName)
        }
        assertTrue("only web builds of the Cloud APKs", tiles.all { it.target.startsWith(base) && it.target.removePrefix(base).trimEnd('/') in expected.map { e -> e.first } })
        assertEquals("every one of the apps is on the page", expected.map { it.first }.toSet(), tiles.map { it.target.removePrefix(base).trimEnd('/') }.toSet())
    }

    @Test fun `G2 the groups are the Apps groups, narrowed, in the same order, with the same glyphs`() {
        val apps = cloud.tileGroups
        var at = -1
        for (g in groups) {
            val i = apps.indexOfFirst { it.title == g.title && it.glyph == g.glyph }
            assertTrue("group '${g.title}' is a Cloud Apps group", i >= 0)
            assertTrue("group '${g.title}' keeps the Apps order", i > at); at = i
            for (t in leaves(g)) assertTrue("${t.label} is an Apps tile with only its target changed",
                apps[i].tiles.flatMap { it.destinations }.any { a -> a.label == t.label && a.iconName == t.iconName && a.tint == t.tint && a.target.startsWith("extapp:") })
        }
        assertTrue("several Apps groups survive, not one flat list", groups.size >= 3)
    }

    @Test fun `G3 the page uses the Cloud Apps composable, banner, group title and tile bounds`() {
        val first = groups.first()
        val tile = leaves(first).first()
        val appsTarget = appsLeaves.first { it.label == tile.label && it.iconName == tile.iconName }.target
        show(GroupedTilesFragment.newInstance("cloud"))
        val appsTitle = compose.onNodeWithTag(GroupedTilesFragment.groupTag(first.title)).getUnclippedBoundsInRoot()
        val appsTile = compose.onNodeWithTag(GroupedTilesFragment.tileTag(appsTarget)).getUnclippedBoundsInRoot()
        val appsBanner = compose.onNodeWithTag(GroupedTilesFragment.groupTag("Quickmarks")).getUnclippedBoundsInRoot()
        compose.runOnUiThread { compose.activity.supportFragmentManager.fragments.forEach { compose.activity.supportFragmentManager.beginTransaction().remove(it).commitNow() } }
        show(GroupedTilesFragment.newInstance("cloud", pageId = "webapps"))
        compose.onNodeWithTag(GroupedTilesFragment.TAG_LIST).assertExists()
        assertEquals("banner bounds", appsBanner, compose.onNodeWithTag(GroupedTilesFragment.groupTag("Quickmarks")).getUnclippedBoundsInRoot())
        assertEquals("'${first.title}' title bounds", appsTitle, compose.onNodeWithTag(GroupedTilesFragment.groupTag(first.title)).getUnclippedBoundsInRoot())
        val webTile = compose.onNodeWithTag(GroupedTilesFragment.tileTag(tile.target)).getUnclippedBoundsInRoot()
        // Same cell, same place: left, top and width are identical. The height is identical too, except for the one line #571 adds to an Apps tile
        // whose app is not on the phone ("not installed", a state a web build tile does not have): then the Apps tile is that line taller, never shorter.
        assertEquals("tile left (same cell, same place)", appsTile.left, webTile.left)
        assertEquals("tile top (same cell, same place)", appsTile.top, webTile.top)
        assertEquals("tile width (same cell, same size)", appsTile.right - appsTile.left, webTile.right - webTile.left)
        if (Sections.extappMissing(compose.activity, appsTarget)) assertTrue("an Apps tile whose app is missing is taller by its placeholder line only", appsTile.bottom > webTile.bottom)
        else assertEquals("tile bounds (same cell, same size, same place)", appsTile, webTile)
        for (extra in listOf("Actions", "All Apps", "Smart Folders")) compose.onAllNodesWithTag(GroupedTilesFragment.groupTag(extra)).assertCountEquals(0)
        compose.onAllNodesWithTag(GroupedTilesFragment.TAG_RECENT_EMPTY).assertCountEquals(0)
        // source: ONE strip call site draws every page's groups, and nothing switches the style for the page's own groups
        val src = File(System.getProperty("user.dir"), "src/main/java/com/diegonmarcos/superapp/launcher/GroupedTilesFragment.kt").readText()
        assertEquals("one TileStrip call over the groups", 1, Regex("""TileStrip\(g\.tiles""").findAll(src).count())
        assertFalse("no wrap/size switch for own groups", Regex("""TileStrip\(g\.tiles[^\n]*(wrap|own)""").containsMatchIn(src))
    }

    @Test fun `G4 no second tab row on Cloud or Phone WebApps`() {
        show(GroupedTilesFragment.newInstance("cloud", pageId = "webapps"))
        compose.onAllNodesWithTag(PageTabsTags.STRIP).assertCountEquals(0)
        for (sec in listOf("cloud", "phone")) {
            val p = Sections.byId(sec)!!.allPages.first { it.id == "webapps" }
            assertTrue("$sec/webapps declares no_subtabs", p.noSubtabs)
            assertTrue("$sec/webapps has no child pages", p.subPages.isEmpty())
            assertTrue("$sec/webapps has no tab strip of its own", p.tabs.isEmpty())
            assertTrue("$sec/webapps has no hub", p.hubSections.isEmpty())
        }
        assertEquals(listOf("apps", "webapps", "configs"), cloud.pages.map { it.id })
        assertEquals(listOf("App", "WebApps", "Setup"), cloud.pages.map { it.label })
        assertTrue("Cloud WebApps is the native page, not a site pane", cloud.pages.first { it.id == "webapps" }.let { it.url.isBlank() && it.facet })
    }

    // ---- Phone ▸ WebApps: native too, from data/phone-webapps.json, each app with its own icon -------------------------------------------------
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "aa_cloud-superapp/build.json").exists() }
    private val data = File(root, "aa_cloud-superapp/data")
    private val phoneJson get() = org.json.JSONObject(File(data, "phone-webapps.json").readText())
    private val phoneGroups get() = Sections.byId("phone")!!.tileGroupsByPage["webapps"].orEmpty()

    @Test fun `P1 every phone app and group of phone-webapps json is on the page, with its link or greyed`() {
        val d = phoneJson.getJSONArray("groups")
        val want = (0 until d.length()).map { d.getJSONObject(it) }.filter { it.getJSONArray("apps").length() > 0 }
        assertEquals("groups, in order", want.map { it.getString("title") }, phoneGroups.map { it.title })
        for ((gi, g) in want.withIndex()) {
            val apps = g.getJSONArray("apps"); val tiles = phoneGroups[gi].tiles
            assertEquals("${g.getString("title")} app count", apps.length(), tiles.size)
            for (i in 0 until apps.length()) {
                val a = apps.getJSONObject(i); val t = tiles[i]
                assertEquals(a.getString("pkg"), t.id); assertEquals(a.getString("label"), t.label)
                val url = a.optString("url", "").takeIf { it.isNotBlank() && it != "null" }
                assertEquals("${t.label} link", url.orEmpty(), t.target)
                assertEquals("${t.label}: greyed and disabled exactly when it has no web version", url == null, t.comingSoon)
                assertEquals("${t.label} icon asset", "webapp-icons/${a.getString("pkg")}.png", t.iconAsset)
            }
        }
        assertEquals("the known 106 apps", 106, phoneGroups.sumOf { it.tiles.size })
        val labels = phoneGroups.flatMap { it.tiles }.map { it.label }.toSet()
        for (n in listOf("Maps", "Organic Maps", "Camera", "SketchBook", "Gmail", "Slack", "Telegram", "GitHub", "Strava", "Santander", "Revolut", "Spotify", "YouTube", "Claude", "Termux", "Google")) assertTrue("$n is on the page", n in labels)
    }

    @Test fun `P2 every app with a web version has its own icon asset, none shares an image, the rest draw a letter tile`() {
        val mf = org.json.JSONObject(File(data, "phone-webapp-icons.json").readText()).getJSONObject("icons")
        val assets = File(root, "aa_cloud-superapp/app/src/main/assets/webapp-icons")
        val hashes = HashMap<String, String>()
        for (t in phoneGroups.flatMap { it.tiles }.filter { !it.comingSoon }) {
            val f = File(assets, "${t.id}.png")
            if (!mf.has(t.id)) { assertFalse("${t.id}: no asset when it has no icon entry", f.exists()); continue }
            assertTrue("${t.id} has its icon asset", f.exists() && f.length() > 200)
            assertTrue("${t.id} declares its source and licence", mf.getJSONObject(t.id).let { it.getString("source").startsWith("https://") && it.getString("licence").isNotBlank() })
            val h = java.security.MessageDigest.getInstance("MD5").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
            assertFalse("${t.id} shares its image with ${hashes[h]}", h in hashes); hashes[h] = t.id
        }
        assertTrue("most web apps have a real icon", hashes.size >= 40)
    }

    @Test fun `P3 Phone WebApps is the Cloud Apps tile strip and cell, with no second tab row`() {
        show(GroupedTilesFragment.newInstance("phone", pageId = "webapps"))
        compose.onNodeWithTag(GroupedTilesFragment.TAG_LIST).assertExists()
        compose.onAllNodesWithTag(PageTabsTags.STRIP).assertCountEquals(0)
        compose.onNodeWithTag(GroupedTilesFragment.groupTag(phoneGroups.first().title)).assertExists()
        val first = phoneGroups.first().tiles.first()
        compose.onNodeWithTag(GroupedTilesFragment.tileTag(first.target.ifBlank { first.id })).assertExists()
    }

    @Test fun `G5 Cloud WebApps and Phone WebApps are different pages with different sources`() {
        val phone = Sections.byId("phone")!!.pages.first { it.id == "webapps" }
        assertTrue("Phone WebApps is the native page, not a site pane", phone.facet && phone.url.isBlank() && phone.noSubtabs)
        assertTrue(phoneGroups.flatMap { it.tiles }.none { it.target.startsWith(base) })
        assertTrue(tiles.all { it.target.startsWith(base) })
        assertEquals(listOf("apps", "webapps", "configs"), Sections.byId("phone")!!.pages.map { it.id })
    }

    private fun snap(): Bitmap {
        val root = compose.activity.findViewById<View>(android.R.id.content)
        lateinit var b: Bitmap
        compose.runOnUiThread {
            b = Bitmap.createBitmap(root.width.coerceAtLeast(1), root.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            Canvas(b).also { it.drawColor(android.graphics.Color.BLACK); root.draw(it) }
        }
        return b
    }

    private fun clear() = compose.runOnUiThread {
        compose.activity.supportFragmentManager.fragments.forEach { compose.activity.supportFragmentManager.beginTransaction().remove(it).commitNow() }
    }

    @Test fun `S1 side by side screenshots of Cloud Apps, Cloud WebApps and the pre-regression chip grid`() {
        val out = File(System.getProperty("user.dir"), "build/configs-screens").apply { mkdirs() }
        show(GroupedTilesFragment.newInstance("cloud")); val apps = snap(); clear()
        show(GroupedTilesFragment.newInstance("cloud", pageId = "webapps")); val web = snap(); clear()
        // the #1062 native version before the site pane (596c1935d: the Configs chip grid, fit mode, one chip per web app)
        show(TileGridFragment.newInstance("WebApps", tiles.map { TileGridFragment.Tile(it.target, it.label, Sections.iconResFor(compose.activity, it.iconName)) },
            columns = TileGridFragment.CHIP_COLUMNS, fit = true)); val old = snap(); clear()
        show(GroupedTilesFragment.newInstance("phone", pageId = "webapps")); val phoneShot = snap(); clear()
        fun png(n: String, b: Bitmap) = File(out, "webapps-vs-apps@$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        png("apps", apps); png("webapps", web); png("pre-regression-chips", old); png("phone-webapps", phoneShot)
        val w = apps.width + web.width + old.width + phoneShot.width + 60
        val side = Bitmap.createBitmap(w, maxOf(apps.height, web.height, old.height, phoneShot.height), Bitmap.Config.ARGB_8888)
        Canvas(side).also { c -> c.drawColor(android.graphics.Color.GRAY); c.drawBitmap(apps, 0f, 0f, null); c.drawBitmap(web, apps.width + 20f, 0f, null); c.drawBitmap(old, apps.width + web.width + 40f, 0f, null); c.drawBitmap(phoneShot, apps.width + web.width + old.width + 60f, 0f, null) }
        png("side-by-side", side)
        assertTrue(File(out, "webapps-vs-apps@side-by-side.png").length() > 0)
    }
}
