package com.diegonmarcos.cloudbrowser

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.diegonmarcos.superapp.browser.BrowserConfig
import com.diegonmarcos.superapp.browser.BrowserFavBar
import com.diegonmarcos.superapp.browser.BrowserStripRules
import com.diegonmarcos.superapp.browser.BrowserTab
import com.diegonmarcos.superapp.browser.BrowserTabPrefs
import com.diegonmarcos.superapp.browser.BrowserTabStrip
import com.diegonmarcos.superapp.browser.DefaultTab
import com.diegonmarcos.superapp.browser.FavBarItem
import com.diegonmarcos.superapp.browser.FavBarRules
import com.diegonmarcos.superapp.browser.FavBarStore
import com.diegonmarcos.superapp.browser.RowDrag
import com.diegonmarcos.superapp.browser.StripStyle
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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
import java.io.File

/** #2372 the favourites bar, the default tab, and the tab strip's Pin / Close / Move. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrowserTabsFavBarTest {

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

    private val cfg = BrowserConfig.parse(JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONObject("browser").toString())
    private val dark = KitPalette.fromArgb(0xFF1A0033.toInt(), 0xFF2D0A55.toInt(), 0xFFFFFFFF.toInt(), 0x99FFFFFF.toInt(), 0xFF7C3AED.toInt(), 0x33FFFFFF, 0xFF000000.toInt())
    private val light = KitPalette.fromArgb(0xFFFFFFFF.toInt(), 0xFFEDE7F6.toInt(), 0xFF000000.toInt(), 0x99000000.toInt(), 0xFF7C3AED.toInt(), 0x33000000, 0xFFFFFFFF.toInt())

    private fun nodes(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true)
    private fun count(tag: String) = nodes(tag).fetchSemanticsNodes().size

    @Test
    fun `the declaration carries the four favourites and the default tab`() {
        assertEquals("https://search.diegonmarcos.com", cfg.defaultTabUrl)
        assertEquals(listOf("Cloud Search", "DuckDuckGo", "Qwant", "Google"), cfg.favouritesBar.map { it.title })
        assertEquals(listOf("https://search.diegonmarcos.com", "https://duckduckgo.com", "https://www.qwant.com", "https://www.google.com"), cfg.favouritesBar.map { it.url })
        assertEquals("Add to favourites bar", cfg.menu.item("favbar_add")?.label)
    }

    @Test
    fun `a new tab and a fresh install open the default tab, a homepage setting wins`() {
        assertEquals(cfg.defaultTabUrl, DefaultTab.url("", cfg.defaultTabUrl))
        assertEquals("https://mine.example", DefaultTab.url("https://mine.example", cfg.defaultTabUrl))
        assertTrue(DefaultTab.openOnStart(firstStart = true, hasLastTab = false, declared = cfg.defaultTabUrl))
        assertFalse(DefaultTab.openOnStart(firstStart = false, hasLastTab = false, declared = cfg.defaultTabUrl))
        assertFalse(DefaultTab.openOnStart(firstStart = true, hasLastTab = true, declared = cfg.defaultTabUrl))
        assertFalse(DefaultTab.openOnStart(firstStart = true, hasLastTab = false, declared = ""))
    }

    @Test
    fun `the bar draws one round chip per favourite, without a close, and a tap opens its url`() {
        val opened = ArrayList<String>()
        val held = ArrayList<String>()
        compose.setContent { CloudKitTheme(dark) { BrowserFavBar(cfg.favouritesBar, { null }, onOpen = { opened += it.url }, onLongPress = { held += it.url }) } }
        compose.waitForIdle()
        assertEquals(4, count("browser:favbar:chip"))
        assertEquals(0, count("browser:strip:close"))
        cfg.favouritesBar.indices.forEach { nodes("browser:favbar:chip")[it].performClick() }
        assertEquals(cfg.favouritesBar.map { it.url }, opened)
        nodes("browser:favbar:chip")[2].performTouchInput { longClick() }
        assertEquals(listOf("https://www.qwant.com"), held)
    }

    @Test
    fun `add, remove and move are kept across restarts`() {
        val app = RuntimeEnvironment.getApplication()
        val declared = cfg.favouritesBar
        var list = FavBarStore(app).items(declared)
        assertEquals(declared, list)
        list = FavBarRules.add(list, "Mine", "https://mine.example")
        assertEquals(list, FavBarRules.add(list, "Again", "https://mine.example"))
        assertEquals(list, FavBarRules.add(list, "Not web", "about:blank"))
        list = FavBarRules.remove(list, "https://duckduckgo.com")
        list = FavBarRules.reorder(list, listOf("https://mine.example"))
        FavBarStore(app).save(list)
        assertEquals(listOf("Mine", "Cloud Search", "Qwant", "Google"), FavBarStore(app).items(declared).map { it.title })
    }

    @Test
    fun `a favicon is looked for where declared, then on the site itself`() {
        assertEquals(listOf("https://x.example/apple-touch-icon.png", "https://x.example/favicon.ico"), FavBarRules.iconCandidates(FavBarItem("X", "https://x.example/a/b")))
        assertEquals("https://y.example/i.png", FavBarRules.iconCandidates(FavBarItem("X", "https://x.example/", "https://y.example/i.png")).first())
    }

    @Test
    fun `the fleet's own favourite is never requested by the app`() {
        assertEquals(emptyList<String>(), FavBarRules.iconCandidates(cfg.favouritesBar.first()))
    }

    @Test
    fun `pin, close and move persist, pinned tabs stay first`() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = BrowserTabPrefs(app)
        val a = prefs.addNew("https://a.example")
        val b = prefs.addNew("https://b.example")
        val c = prefs.addNew("https://c.example")
        prefs.setPinnedById(a.key, true)
        var shown = BrowserStripRules.visible(prefs.all(), prefs.byId(c.key))
        assertEquals(a.key, shown.first().key)
        val from = shown.indexOfFirst { it.key == c.key }
        val other = shown.indexOfFirst { it.key == b.key }
        prefs.reorder(BrowserStripRules.reordered(prefs.all().map { it.key }, RowDrag.moved(shown.map { it.key }, from, other)))
        val want = shown.map { it.key }.let { RowDrag.moved(it, from, other) }
        assertEquals(want, BrowserTabPrefs(app).all().map { it.key })
        assertTrue(BrowserTabPrefs(app).byId(a.key)!!.pinned)
        assertFalse("a pinned tab is not closed", prefs.removeById(a.key))
        shown = BrowserStripRules.visible(prefs.all(), prefs.byId(b.key))
        assertEquals(shown[2].key, BrowserStripRules.neighbour(shown, shown[1].key)?.key)
        assertEquals(shown[1].key, BrowserStripRules.neighbour(shown, shown[2].key)?.key)
        assertTrue(prefs.removeById(b.key))
        assertEquals(listOf(a.key, c.key), BrowserTabPrefs(app).all().map { it.key })
    }

    @Test
    fun `the strip holds the pinned tabs and never mixes private ones`() {
        val pin = BrowserTab("https://p.example", "P", 1L, pinned = true, group = "G", id = "p")
        val loose = BrowserTab("https://l.example", "L", 2L, id = "l")
        val grouped = BrowserTab("https://g.example", "G", 3L, group = "G", id = "g")
        val secret = BrowserTab("https://s.example", "S", 4L, isPrivate = true, id = "s")
        val all = listOf(pin, loose, grouped, secret)
        assertEquals(listOf("p", "l"), BrowserStripRules.visible(all, loose).map { it.id })
        assertEquals(listOf("p", "g"), BrowserStripRules.visible(all, grouped).map { it.id })
        assertEquals(listOf("s"), BrowserStripRules.visible(all, secret).map { it.id })
        assertEquals(listOf("c", "x", "b", "a"), BrowserStripRules.reordered(listOf("a", "x", "b", "c"), listOf("c", "b", "a")))
        assertNull(BrowserStripRules.neighbour(listOf(loose), "l"))
    }

    @Test
    fun `a drag passes a neighbour past its middle and never crosses the pinned boundary`() {
        val w = listOf(40f, 100f, 100f)
        assertEquals(1, RowDrag.target(w, 1, 40f) { true })
        assertEquals(2, RowDrag.target(w, 1, 60f) { true })
        assertEquals(0, RowDrag.target(w, 1, -30f) { true })
        assertEquals(1, RowDrag.target(w, 1, -300f) { it != 0 })
    }

    private val tabs = listOf(
        BrowserTab("https://p.example", "Pinned", 1L, pinned = true, id = "p"),
        BrowserTab("https://a.example", "Alpha", 2L, id = "a"),
        BrowserTab("https://b.example", "Beta", 3L, id = "b"),
    )

    @Test
    fun `tabs are cards with a title, a close and an underline, pinned ones an icon, and a long-press opens the menu`() {
        val closed = ArrayList<String>()
        val held = ArrayList<String>()
        compose.setContent {
            CloudKitTheme(dark) {
                BrowserTabStrip(tabs, "a", "", 0, onSelect = {}, onNew = {}, onLongPress = { held += it.key }, onClose = { closed += it.key })
            }
        }
        compose.waitForIdle()
        assertEquals(3, count("browser:strip:tab"))
        assertEquals("the pinned tab has no close", 2, count("browser:strip:close"))
        assertEquals("only the active tab is underlined", 1, count("browser:strip:underline"))
        val pinned = nodes("browser:strip:tab")[0].fetchSemanticsNode().size.width
        val card = nodes("browser:strip:tab")[1].fetchSemanticsNode().size.width
        assertTrue("pinned is compact", pinned < card)
        nodes("browser:strip:close")[0].performClick()
        assertEquals(listOf("a"), closed)
        nodes("browser:strip:tab")[2].performTouchInput { longClick() }
        assertEquals(listOf("b"), held)
    }

    @Test
    fun `in move mode dragging the lifted tab and dropping it commits the new order`() {
        var order: List<String>? = null
        compose.setContent { CloudKitTheme(dark) { BrowserTabStrip(tabs, "a", "", 0, onSelect = {}, onNew = {}, movingKey = "a", onMoved = { order = it }) } }
        compose.waitForIdle()
        // one press, one fixed move, one release: no gesture duration or frame timing decides where it lands
        nodes("browser:strip:tab")[1].performTouchInput { down(center); moveBy(Offset(150f, 0f)); up() }
        compose.waitForIdle()
        assertEquals(listOf("p", "b", "a"), order)
    }

    @Test
    fun `the two rows differ in height, shape and colour in a dark and a light palette`() {
        assertTrue(StripStyle.TAB_DP > StripStyle.BAR_DP && StripStyle.BAR_DP > StripStyle.CHIP_DP)
        assertNotEquals(StripStyle.tabShape, StripStyle.chipShape)
        for (p in listOf(dark, light)) assertNotEquals(StripStyle.tabRow(p), StripStyle.favBar(p))
    }
}
