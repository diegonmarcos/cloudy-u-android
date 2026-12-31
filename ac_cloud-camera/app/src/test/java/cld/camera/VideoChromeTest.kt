package cld.camera

import android.app.Application
import android.content.ComponentName
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import cld.camera.shared.VideoChromeState
import cld.camera.shared.VideoControl
import cld.camera.shared.VideoEvents
import cld.camera.shared.videoChromeView
import cld.camera.shared.videoTime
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
 * #2490 field parity of the video player's controls, which replaced android.widget.MediaController: rewind 5 s, play or pause,
 * forward 15 s, the time line with both times, up until asked for a while, a tap on the video toggling them, the shade under the bar.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VideoChromeTest {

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

    private val video = object : VideoControl {
        override var position = 20_000
        override val duration = 3_725_000
        override val buffered = 50
        override var playing = true
        override fun play() { playing = true }
        override fun pause() { playing = false }
        override fun seekTo(ms: Int) { position = ms }
    }
    private val state = VideoChromeState()
    private val seen = mutableListOf<String>()

    private fun open() {
        compose.runOnUiThread {
            val context = ContextThemeWrapper(compose.activity, R.style.Theme_Camera)
            compose.activity.setContentView(
                videoChromeView(
                    context, state, video, "Play", "Pause", "Rewind", "Fast forward", -0x1000000,
                    VideoEvents(shown = { seen += "shown" }, hidden = { seen += "hidden" }),
                ),
            )
        }
        compose.waitForIdle()
    }

    private fun tapVideo() {
        compose.onNodeWithTag("video_chrome").performTouchInput { click(center) }
        compose.waitForIdle()
    }

    private fun pass(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    @Test
    fun theControlsActAndShowWhatMediaControllerShowed() {
        open()
        compose.runOnUiThread { state.ready = true; state.show(0) }
        compose.waitForIdle()
        compose.onNodeWithTag("video_controls").assertIsDisplayed()
        compose.onNodeWithTag("video_time").assertTextEquals("00:20")
        compose.onNodeWithTag("video_duration").assertTextEquals("1:02:05")
        compose.onNodeWithTag("video_seek").assertIsDisplayed()
        // shown without a timeout they stay
        pass(10_000)
        compose.onNodeWithTag("video_play").assertContentDescriptionEquals("Pause").performClick()
        compose.waitForIdle()
        assertEquals(false, video.playing)
        compose.onNodeWithTag("video_play").assertContentDescriptionEquals("Play").performClick()
        assertEquals(true, video.playing)
        compose.onNodeWithTag("video_forward").assertContentDescriptionEquals("Fast forward").performClick()
        compose.waitForIdle()
        assertEquals(35_000, video.position)
        compose.onNodeWithTag("video_rewind").assertContentDescriptionEquals("Rewind").performClick()
        compose.waitForIdle()
        assertEquals(30_000, video.position)
        compose.onNodeWithTag("video_time").assertTextEquals("00:30")
        // an action starts the three seconds again
        pass(4_000)
        compose.onNodeWithTag("video_controls").assertDoesNotExist()
        assertEquals("hidden", seen.last())
    }

    @Test
    fun aTapOnTheVideoTogglesThemOnceItCanBeControlled() {
        open()
        tapVideo()
        compose.onNodeWithTag("video_controls").assertDoesNotExist()
        assertTrue(seen.isEmpty())
        compose.runOnUiThread { state.ready = true }
        tapVideo()
        compose.onNodeWithTag("video_controls").assertIsDisplayed()
        tapVideo()
        compose.onNodeWithTag("video_controls").assertDoesNotExist()
        assertEquals(listOf("shown", "hidden"), seen)
    }

    @Test
    fun theShadeCoversTheStatusBarAndTheBar() {
        open()
        compose.runOnUiThread { state.topInset = 90 }
        compose.waitForIdle()
        assertEquals(270, compose.onNodeWithTag("video_shade").fetchSemanticsNode().size.height)
        assertEquals("mm:ss below an hour", "59:59", videoTime(3_599_999))
    }
}
