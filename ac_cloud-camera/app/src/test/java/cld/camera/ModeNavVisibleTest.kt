package cld.camera

import android.app.Application
import android.content.ComponentName
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import cld.camera.ui.ModeNav
import cld.camera.ui.modePicker
import com.diegonmarcos.superapp.bottomnav.BottomNavIslandView
import com.diegonmarcos.superapp.bottomnav.BottomNavTags
import com.diegonmarcos.superapp.bottomnav.ChromeScrollPolicy
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.PageTabsTags
import com.diegonmarcos.superapp.bottomnav.PageTabsView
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
import org.robolectric.shadows.ShadowToast

/**
 * #2099 the camera's mode nav is ALWAYS fully drawn: the island shows all five declared items (QR scan, Objects, Camera, Video,
 * Scanner) and the strip all six photo pages, whatever the camera runtime offers (none, one mode, every mode), and a mode the
 * device cannot run is greyed and disabled with a reason, never dropped.
 *
 * Why these assertions: on the Samsung A37 the modes were no longer visible. ModeNav sets `island.collapsed = true` (the compact,
 * icons-only island) and since #2045 the fleet's default scroll policy (Hide) turns `collapsed` into "the island slid away".
 * So these tests render the REAL ModeNav in the REAL libs:bottomnav island and read the island back: its items, its measured
 * size, the policy it runs under and the semantics of every item. Nothing here restates the nav: the declaration is the
 * BuildConfig the app bakes from build.json.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ModeNavVisibleTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    // The app manifest declares no ComponentActivity: register it in Robolectric's package manager instead of shipping ui-test-manifest.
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

    private lateinit var nav: ModeNav
    private lateinit var island: BottomNavIslandView
    private lateinit var strip: PageTabsView
    private val picked = mutableListOf<CameraMode>()

    private fun show() {
        val activity = compose.activity
        compose.runOnUiThread {
            val themed = ContextThemeWrapper(activity, R.style.Theme_Camera)
            val tabs = LinearLayout(themed).apply { orientation = LinearLayout.VERTICAL }
            strip = PageTabsView(themed)
            island = BottomNavIslandView(themed)
            tabs.addView(strip, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            tabs.addView(island, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            nav = ModeNav(
                tabs, island, strip,
                NavDecl.fromBuildConfig(BuildConfig.UI_SECTIONS_B64, BuildConfig.UI_BOTTOM_NAV, BuildConfig.UI_DEFAULT_SECTION),
            ) { mode -> picked += mode }
            activity.setContentView(tabs)
        }
        compose.waitForIdle()
    }

    private fun offer(modes: Set<CameraMode>, current: CameraMode?) {
        compose.runOnUiThread { nav.setModes(modes, current) }
        compose.waitForIdle()
    }

    /** Every declared item is on the island, drawn with a real size, under a policy that never slides the island away. */
    private fun assertAllDeclaredItemsDrawn(why: String) {
        assertEquals("$why: the island items", DECLARED_ITEMS, island.items.map { it.id })
        assertEquals("$why: the items ModeNav reports", DECLARED_ITEMS, nav.itemIds)
        assertEquals("$why: the island runs under the Pinned policy", ChromeScrollPolicy.Pinned, island.scrollPolicy)
        assertFalse("$why: the island has slid away (collapsed under the fleet's Hide policy, the 2026-12 defect)", island.hidden)
        val size = compose.onNodeWithTag(BottomNavTags.ISLAND).fetchSemanticsNode().size
        assertTrue("$why: the island has no size ($size)", size.width > 0 && size.height > 0)
        for (id in DECLARED_ITEMS) {
            val node = compose.onNodeWithTag(BottomNavTags.item(id)).fetchSemanticsNode()
            assertTrue("$why: item $id has no size", node.size.width > 0 && node.size.height > 0)
        }
    }

    private fun isGreyed(id: String): Boolean =
        compose.onNodeWithTag(BottomNavTags.item(id)).fetchSemanticsNode().config.contains(SemanticsProperties.Disabled)

    @Test
    fun `the island shows all five declared items before the camera has said anything`() {
        show()
        assertAllDeclaredItemsDrawn("before the first setModes")
        assertEquals("nothing is greyed before the camera reported", emptySet<String>(), nav.disabledItems)
    }

    @Test
    fun `the island shows all five declared items when the runtime offers no mode`() {
        show()
        offer(emptySet(), null)
        assertAllDeclaredItemsDrawn("no mode offered")
        // the Scanner is a page of its own, never a camera mode: it stays live even with no camera mode
        assertEquals(setOf("qr_scan", "objects", "photo", "video"), nav.disabledItems)
        for (id in nav.disabledItems) assertTrue("item $id must be greyed", isGreyed(id))
        assertFalse("the Scanner is never greyed", isGreyed("scanner"))
    }

    @Test
    fun `the island shows all five declared items when the runtime offers exactly one mode`() {
        show()
        offer(setOf(CameraMode.CAMERA), CameraMode.CAMERA)
        assertAllDeclaredItemsDrawn("only CAMERA offered")
        assertEquals(setOf("qr_scan", "objects", "video"), nav.disabledItems)
        assertFalse("the Camera family can run", isGreyed("photo"))
        assertTrue("QR scan cannot run", isGreyed("qr_scan"))
        assertEquals(listOf(CameraMode.CAMERA), nav.modes)
    }

    @Test
    fun `the island shows all five declared items when every mode is offered and nothing is greyed`() {
        show()
        offer(CameraMode.entries.toSet(), CameraMode.CAMERA)
        assertAllDeclaredItemsDrawn("every mode offered")
        assertEquals(emptySet<String>(), nav.disabledItems)
        assertEquals(emptySet<String>(), nav.disabledPages)
        for (id in DECLARED_ITEMS) assertFalse("item $id must not be greyed", isGreyed(id))
    }

    @Test
    fun `the strip lists every declared photo page even when the device offers only Camera and Video`() {
        show()
        offer(setOf(CameraMode.CAMERA, CameraMode.VIDEO), CameraMode.CAMERA)
        assertEquals(DECLARED_PAGES, nav.pageIds)
        assertEquals(View.VISIBLE, strip.visibility)
        assertEquals(setOf("auto", "face_retouch", "portrait", "night", "hdr"), nav.disabledPages)
        offer(emptySet(), null)
        assertEquals("the strip stays on the default family with nothing offered", DECLARED_PAGES, nav.pageIds)
        assertEquals(View.VISIBLE, strip.visibility)
    }

    /** #2433 the Modes tool shows [modePicker]'s copy of the strip: every page from any mode, same highlight, same greying. */
    @Test
    fun `the Modes tool picker holds every page in a mode of another family and picks a live one`() {
        show()
        offer(setOf(CameraMode.CAMERA, CameraMode.VIDEO), CameraMode.VIDEO)
        var closed = 0
        lateinit var picker: PageTabsView
        compose.runOnUiThread { picker = modePicker(compose.activity, strip) { closed++ } }
        assertEquals(DECLARED_PAGES, picker.pages.map { it.id })
        assertEquals(strip.pages, picker.pages)
        assertEquals("camera" !in nav.disabledPages, picker.pages.last().enabled)
        compose.runOnUiThread { picker.onSelect(picker.pages.last()) }
        assertEquals(listOf(CameraMode.CAMERA), picked)
        assertEquals(1, closed)
    }

    @Test
    fun `a tap on a greyed item says why and picks nothing, a tap on a live one picks its mode`() {
        show()
        offer(setOf(CameraMode.CAMERA, CameraMode.VIDEO), CameraMode.CAMERA)
        compose.onNodeWithTag(BottomNavTags.item("qr_scan")).performClick()
        compose.waitForIdle()
        assertTrue("a greyed item picked a mode: $picked", picked.isEmpty())
        assertEquals(
            compose.activity.getString(R.string.mode_unavailable_secure),
            ShadowToast.getTextOfLatestToast(),
        )
        compose.onNodeWithTag(BottomNavTags.item("video")).performClick()
        compose.waitForIdle()
        assertEquals(listOf(CameraMode.VIDEO), picked)
    }

    @Test
    fun `an extension page that cannot run is greyed with the extension reason`() {
        show()
        offer(setOf(CameraMode.CAMERA, CameraMode.VIDEO), CameraMode.CAMERA)
        // #2099 CAM4 the strip dims the page itself and a tap on it toasts the reason from the lib
        assertEquals("the night page is dimmed on the strip", false, strip.pages.first { it.id == "night" }.enabled)
        compose.onNodeWithTag(PageTabsTags.tab("night"), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertTrue("a greyed page picked a mode: $picked", picked.isEmpty())
        assertEquals(
            compose.activity.getString(R.string.mode_unavailable_extension),
            ShadowToast.getTextOfLatestToast(),
        )
    }

    private companion object {
        /** build.json::ui.bottom_nav, as it stood when #2099 was written. */
        val DECLARED_ITEMS = listOf("qr_scan", "objects", "photo", "video", "scanner")
        val DECLARED_PAGES = listOf("auto", "face_retouch", "portrait", "night", "hdr", "camera")
    }
}
