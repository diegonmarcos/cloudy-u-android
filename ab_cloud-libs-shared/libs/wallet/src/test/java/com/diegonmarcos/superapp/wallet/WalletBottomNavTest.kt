package com.diegonmarcos.superapp.wallet

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import java.io.File
import org.json.JSONObject
import com.diegonmarcos.superapp.bottomnav.NavDecl
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.diegonmarcos.superapp.bottomnav.BottomNavTags
import kotlin.math.abs
import org.junit.Assert.assertEquals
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
import com.diegonmarcos.superapp.bottomnav.R as NavR

/**
 * #531/#533 — Cloud Wallet's top-level tabs are the fleet's bottom nav, MEASURED.
 *
 * Renders the real [WalletBottomNav] the way WalletScreen places it (at the bottom of the
 * screen) and reads back what it draws. Expected values come from build.json::ui through
 * [NavDecl] (the one item table), libs:bottomnav (the fleet palette)'s dimens — nothing is restated here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WalletBottomNavTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    // A library has no manifest entry for the activity the compose rule launches.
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

    /** The declaration the wallet app bakes: ac_cloud-wallet/build.json::ui, read the way NavDecl reads it. */
    private val nav: NavDecl = run {
        val ui = JSONObject(File("../../../ac_cloud-wallet/build.json").readText()).getJSONObject("ui")
        NavDecl.parse(ui.getJSONArray("sections"), ui.getJSONArray("bottom_nav").toString(), ui.getString("default_section"))
    }

    /** One bar item as the declaration lists it: [name] is the section id the island tags it with. */
    private class Item(val name: String, val label: String, val tab: WalletTab?)
    private val items = nav.bottomSections().map { Item(it.id, it.label, walletTabOf(it.id)) }

    private var tab by mutableStateOf(WalletTab.Pay)
    private var collapsed by mutableStateOf(false)
    private val picked = mutableListOf<WalletTab>()
    private lateinit var host: View

    private val res get() = RuntimeEnvironment.getApplication().resources

    private fun show(start: WalletTab) {
        tab = start
        compose.setContent {
            host = LocalView.current
            // Cloud Wallet's fragment_container (fitsSystemWindows) already pads for the system bars, so
            // what the Compose island sees is consumed: it must clear them none a second time.
            Box(Modifier.fillMaxSize().consumeWindowInsets(androidx.compose.foundation.layout.WindowInsets.systemBars).testTag(ROOT)) {
                WalletBottomNav(
                    nav = nav,
                    selected = tab,
                    onSelect = { picked += it; tab = it },
                    collapsed = collapsed,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                )
            }
        }
        compose.waitForIdle()
    }

    private fun bounds(tag: String): Rect =
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    private fun cell(item: Item) = bounds(BottomNavTags.item(item.name))
    private fun paint(): Bitmap = compose.runOnUiThread {
        Bitmap.createBitmap(host.width, host.height, Bitmap.Config.ARGB_8888).also { host.draw(Canvas(it)) }
    }
    private fun probe(bmp: Bitmap, item: Item): Color {
        val c = cell(item)
        return Color(bmp.getPixel((c.left + 3 * res.displayMetrics.density).toInt(), c.center.y.toInt()))
    }
    private fun same(a: Color, b: Color) =
        maxOf(abs(a.red - b.red), abs(a.green - b.green), abs(a.blue - b.blue), abs(a.alpha - b.alpha)) <= 3f / 255f
    private val pill get() = androidx.compose.ui.graphics.Color(com.diegonmarcos.superapp.bottomnav.FleetChrome.palette(RuntimeEnvironment.getApplication()).pill)
    private val fill get() = Color(res.getColor(NavR.color.bottom_nav_island_fill, null))
    private fun near(msg: String, expected: Float, actual: Float) =
        assertEquals("$msg: expected $expected px, measured $actual px", expected, actual, 1f)
    private fun of(t: WalletTab) = items.first { it.tab == t }

    @Test
    fun `the tabs are the item table, left to right, labelled by it`() {
        show(WalletTab.Pay)
        val xs = items.map { cell(it).left }
        assertEquals("the items are not drawn in ui.bottom_nav order: $xs", xs.sorted(), xs)
        for (item in items) {
            compose.onNodeWithTag(BottomNavTags.label(item.name), useUnmergedTree = true).assertTextEquals(item.label)
        }
    }

    @Test
    fun `the bar is the declared bottom_nav, in order, and the wallet knows every one`() {
        assertEquals(listOf("ids", "pay", "home", "vcards", "events"), items.map { it.name })
        assertTrue("an item has no wallet destination: ${items.filter { it.tab == null }.map { it.name }}",
            items.all { it.tab != null })
        assertEquals("the wallet opens on ui.default_section", WalletTab.Pay, nav.default()?.id?.let(::walletTabOf))
    }

    @Test
    fun `the Events strip is the declared pages, each a sub-tab`() {
        val pages = nav.section(WalletTab.Tickets.section)?.pages.orEmpty().map { it.id }
        assertEquals(TicketsSubTab.entries.map { it.page }, pages)
    }

    @Test
    fun `the bar sits at the bottom, 80 percent wide, clearing one dimen and no inset`() {
        show(WalletTab.Pay)
        val margin = res.getDimension(NavR.dimen.bottom_nav_island_bottom_margin)
        val fraction = res.getFraction(NavR.fraction.bottom_nav_width_fraction, 1, 1)
        for (inset in listOf(0, 48)) {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, inset))
                .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
                .build()
            compose.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(host, insets) }
            compose.waitForIdle()
            near("island clearance above the screen's bottom edge ($inset px nav-bar inset)",
                margin, bounds(ROOT).bottom - bounds(BottomNavTags.ISLAND).bottom)
        }
        near("island width", bounds(ROOT).width * fraction, bounds(BottomNavTags.ISLAND).width)
    }

    @Test
    fun `only the selected tab wears the light pill`() {
        show(WalletTab.Pay)
        assertTrue("the pill IS the island fill, the probe cannot tell them apart", !same(pill, fill))
        val bmp = paint()
        for (item in items) {
            val got = probe(bmp, item)
            if (item.tab == WalletTab.Pay) assertTrue("${item.name} painted $got, not the pill $pill", same(got, pill))
            else assertTrue("${item.name} painted $got, not the island fill $fill", same(got, fill))
        }
    }

    @Test
    fun `a tab tap moves the pill`() {
        show(WalletTab.Pay)
        val target = items.last { it.tab != WalletTab.Pay }
        compose.onNodeWithTag(BottomNavTags.item(target.name), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertEquals("a tap on ${target.name} did not select its tab", listOf(target.tab), picked)
        assertTrue("the pill did not move to ${target.name}", same(probe(paint(), target), pill))
    }

    @Test
    fun `Config lights no item, and returning to a tab lights exactly that one`() {
        show(WalletTab.Config)
        compose.onAllNodes(isSelected()).assertCountEquals(0)
        compose.runOnUiThread { tab = WalletTab.IDs }
        compose.waitForIdle()
        compose.onAllNodes(isSelected()).assertCountEquals(1)
        assertEquals("the lit item is not IDs' capsule", cell(of(WalletTab.IDs)),
            compose.onAllNodes(isSelected())[0].fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun `collapsing the bar drops every label and shrinks the island (#532 reaches the wallet)`() {
        show(WalletTab.Pay)
        val expanded = bounds(BottomNavTags.ISLAND).height
        compose.runOnUiThread { collapsed = true }
        compose.waitForIdle()
        for (item in items) {
            compose.onAllNodesWithTag(BottomNavTags.label(item.name), useUnmergedTree = true).assertCountEquals(0)
        }
        val icons = bounds(BottomNavTags.ISLAND).height
        assertTrue("collapsing did not shrink the island: $expanded px expanded, $icons px collapsed", icons < expanded - 1f)
    }

    private companion object { const val ROOT = "wallet_root" }
}
