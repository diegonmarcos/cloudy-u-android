package cld.camera

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import cld.camera.shared.GalleryColors
import cld.camera.shared.GalleryEvents
import cld.camera.shared.GalleryScreenState
import cld.camera.shared.GallerySlideItem
import cld.camera.shared.galleryScreenView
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

/**
 * #2490 field and gesture parity of the gallery screen, which replaced ViewPager2 around ZoomableImageView: the pages with their
 * names, play mark and unreadable notes, the shade, the message, and every zoom gesture (pinch, drag, double tap, single tap).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GalleryScreenTest {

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

    private val state = GalleryScreenState()
    private val seen = mutableListOf<String>()

    private val photo = GallerySlideItem("photo", false, "Photo 1 is inaccessible")
    private val video = GallerySlideItem("video", true, "Video 2 is inaccessible")
    private val broken = GallerySlideItem("broken", false, "Photo 3 is inaccessible")

    private fun open(vararg slides: GallerySlideItem) {
        val events = GalleryEvents(
            toggleUi = { seen += "toggle" }, showUi = { seen += "show" }, hideUi = { seen += "hide" },
            unzoomed = { seen += "unzoomed" }, play = { seen += "play $it" },
        )
        compose.runOnUiThread {
            val context = ContextThemeWrapper(compose.activity, R.style.Theme_Camera)
            compose.activity.setContentView(
                galleryScreenView(
                    context, state, { slides.toList() }, "Preview", "Play video", R.drawable.play_button_circle,
                    GalleryColors(-0xe7e3e1, -0x1000000, -0x1, -0x1000000), events,
                ) { key -> if (key == "broken") null else Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888) },
            )
        }
        compose.waitForIdle()
    }

    private fun touch(key: String = "photo", gesture: TouchInjectionScope.() -> Unit) {
        compose.onNodeWithTag("gallery_slide:$key").performTouchInput(gesture)
        compose.waitForIdle()
    }

    private fun doubleTap() {
        touch {
            down(center)
            up()
            advanceEventTime(100)
            down(center)
            up()
        }
    }

    /** Past the double tap window, so a waiting single tap has happened and the next tap is a first one. */
    private fun settle() {
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
    }

    private fun swipe() {
        compose.onNodeWithTag("gallery_pager").performTouchInput { swipeLeft() }
        compose.waitForIdle()
    }

    @Test
    fun everyPageNamesItselfAndASwipeTurnsIt() {
        open(photo, video, broken)
        compose.onNodeWithTag("gallery_slide:photo").assertContentDescriptionEquals("Preview")
        swipe()
        assertEquals(1, state.current)
        compose.onNodeWithTag("gallery_slide:video").assertContentDescriptionEquals("Play video")
        compose.onNodeWithTag("gallery_play", useUnmergedTree = true).assertIsDisplayed()
        swipe()
        assertEquals(2, state.current)
        compose.onNodeWithText("Photo 3 is inaccessible").assertIsDisplayed()
        compose.runOnUiThread { state.jumpTo(0) }
        compose.waitForIdle()
        compose.onNodeWithTag("gallery_slide:photo").assertIsDisplayed()
        assertEquals(0, state.current)
    }

    @Test
    fun aSingleTapTogglesTheChromeOnceAndADoubleTapDoesNot() {
        open(photo)
        touch { down(center); up() }
        settle()
        assertEquals(listOf("toggle"), seen)
        seen.clear()
        doubleTap()
        settle()
        assertTrue("toggle" !in seen)
    }

    @Test
    fun aDoubleTapZoomsInADragPansWithinThePictureAndADoubleTapZoomsOut() {
        open(photo, video)
        doubleTap()
        assertEquals(1.75f, state.scale, 0.001f)
        assertEquals(listOf("hide"), seen)
        val zoomed = state.offset
        swipe()
        assertEquals("a zoomed capture keeps its page", 0, state.current)
        settle()
        val before = state.offset
        touch { down(center); moveBy(Offset(100f, 100f)); up() }
        assertTrue("the drag pans sideways: $before ${state.offset}", state.offset.x > before.x)
        assertEquals("the picture does not overflow downwards, so it does not move", before.y, state.offset.y, 0.5f)
        touch { down(center); moveBy(Offset(5000f, 0f)); up() }
        assertEquals("never past its left edge", 0f, state.offset.x, 0.5f)
        assertTrue(zoomed.x < 0f)
        settle()
        seen.clear()
        doubleTap()
        settle()
        assertEquals(1f, state.scale, 0f)
        assertEquals(listOf("show", "unzoomed"), seen)
        swipe()
        assertEquals(1, state.current)
    }

    @Test
    fun aPinchZoomsUpToThreeTimesAndBack() {
        open(photo, video)
        touch {
            pinch(center + Offset(-60f, 0f), center + Offset(-500f, 0f), center + Offset(60f, 0f), center + Offset(500f, 0f))
        }
        assertEquals(3f, state.scale, 0.001f)
        assertEquals(listOf("hide"), seen)
        seen.clear()
        settle()
        touch {
            pinch(center + Offset(-500f, 0f), center + Offset(-20f, 0f), center + Offset(500f, 0f), center + Offset(20f, 0f))
        }
        settle()
        assertEquals(1f, state.scale, 0f)
        assertEquals(listOf("show", "unzoomed"), seen)
        swipe()
        assertEquals(1, state.current)
    }

    @Test
    fun aVideoPlaysOnATapAndAPinchOnlyBringsTheChromeBack() {
        open(video)
        touch("video") {
            pinch(center + Offset(-60f, 0f), center + Offset(-500f, 0f), center + Offset(60f, 0f), center + Offset(500f, 0f))
        }
        settle()
        assertEquals(1f, state.scale, 0f)
        assertEquals(listOf("show"), seen)
        seen.clear()
        touch("video") { down(center); up() }
        settle()
        assertEquals(listOf("play 0", "toggle"), seen)
    }

    @Test
    fun theShadeCoversTheStatusBarAndTheBarAndAMessageGoesByItself() {
        open(photo)
        compose.runOnUiThread { state.topInset = 100 }
        compose.waitForIdle()
        // 100 px of status bar and the 60 dp action bar at 3 px per dp
        assertEquals(280, compose.onNodeWithTag("gallery_shade").fetchSemanticsNode().size.height)
        compose.runOnUiThread { state.show("Deleted successfully") }
        compose.onNodeWithText("Deleted successfully").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(3000)
        compose.waitForIdle()
        compose.onNodeWithText("Deleted successfully").assertDoesNotExist()
    }
}
