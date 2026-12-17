package com.diegonmarcos.superapp.media

import android.app.Application
import android.content.Intent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The Samsung-style media card (rounded, blurred art, device + output switch, "Title - Artist", wavy seek bar, controls).
 *
 *   C1 parity: every field and action of the previous card is still there
 *   C2 the card renders title / artist / device / times from a fake session
 *   C3 prev / play / pause / next / seek / shuffle reach the right transport call
 *   C4 the wavy bar's fraction is position / duration
 *   C5 paused flattens the wave, playing keeps its 3dp sine
 *   C6 like and output-switch routing
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MediaCardTest : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    @Before fun clean() = MediaHub.reset()

    private fun fake(playing: Boolean = false, pos: Long = 191_000, dur: Long = 497_000) = MediaCardUi(
        title = "Amoriri", artist = "Ape Chimba, Eby\u00e4n", art = null, dimmed = false, iconPkg = "com.aspiro.tidal", appIcon = null,
        live = true, playing = playing, routeIcon = R.drawable.ic_route_bluetooth, routeLabel = "Test Buds Pro", volume = "Vol 40%",
        positionMs = pos, durationMs = dur, likeSupported = true,
    )

    @Test fun `C1 parity - every old field and action is still drawn`() {
        showKit { MediaCardBody(ctx, fake(), MediaCardActions()) {} }
        for (t in listOf("music:card", "music:scrim", "music:app-icon", "music:title", "music:progress", "music:elapsed", "music:volume",
            "music:route-row", "music:route", "music:shazam", "music:heart", "music:prev", "music:play", "music:next", "music:idle-apps",
            "music:shuffle", "music:output")) compose.onNodeWithTag(t, useUnmergedTree = t == "music:route").assertExists()   // the Bluetooth route row is a tap target (the buds app), so its text merges into it: read the label in the unmerged tree
        for (pkg in MusicControlsPopup.IDLE_LAUNCH_PKGS) compose.onNodeWithTag("music:idle:$pkg").assertExists()
        for (a in listOf(MediaHub.Action.PLAY_PAUSE, MediaHub.Action.PLAY, MediaHub.Action.PAUSE, MediaHub.Action.NEXT, MediaHub.Action.PREV,
            MediaHub.Action.SEEK, MediaHub.Action.OPEN)) assertTrue(MediaHub.Action.values().contains(a))
    }

    @Test fun `C2 the card renders title artist device and times from a fake session`() {
        showKit { MediaCardBody(ctx, fake(), MediaCardActions()) {} }
        compose.onNodeWithText("Amoriri \u2022 Ape Chimba, Eby\u00e4n").assertExists()
        compose.onNodeWithText("Test Buds Pro").assertExists()
        compose.onNodeWithText("03:11").assertExists()
        compose.onNodeWithText("08:17").assertExists()
    }

    @Test fun `C2b idle keeps the empty state text and no device row`() {
        showKit { MediaCardBody(ctx, fake().copy(title = "Nothing playing", artist = "", live = false, positionMs = 0, durationMs = 0), MediaCardActions()) {} }
        compose.onNodeWithText("Nothing playing").assertExists()
        compose.onNodeWithTag("music:route-row").assertDoesNotExist()
        compose.onNodeWithText("--:--").assertExists()
    }

    @Test fun `C3 the buttons call the card actions and the actions hit the right transport call`() {
        val seen = mutableListOf<String>()
        val on = MediaCardActions(onPrev = { seen += "prev" }, onPlay = { seen += "play" }, onNext = { seen += "next" },
            onShuffle = { seen += "shuffle" }, onLike = { seen += "like" }, onSeek = { seen += "seek:$it" })
        showKit { MediaCardBody(ctx, fake(), on) {} }
        for (t in listOf("prev", "play", "next", "shuffle", "heart")) compose.onNodeWithTag("music:$t").performClick()
        compose.onNodeWithTag("music:progress").performTouchInput { click(center) }
        assertEquals(listOf("prev", "play", "next", "shuffle", "like"), seen.take(5))
        val sk = seen.last()
        assertTrue(sk, sk.startsWith("seek:") && kotlin.math.abs(sk.removePrefix("seek:").toLong() - 248_500L) < 2_000L)
    }

    private class Rec : MediaHub.Transport {
        val calls = mutableListOf<String>()
        override fun play() { calls += "play" }
        override fun pause() { calls += "pause" }
        override fun next() { calls += "next" }
        override fun prev() { calls += "prev" }
        override fun seekTo(ms: Long) { calls += "seek:$ms" }
        override fun shuffle(on: Boolean) { calls += "shuffle:$on" }
    }

    @Test fun `C3b transport dispatch`() {
        fun run(a: MediaHub.Action, playing: Boolean = false, seek: Long = 0) = Rec().also { MediaHub.dispatch(a, playing, it, seek) }.calls
        assertEquals(listOf("pause"), run(MediaHub.Action.PLAY_PAUSE, playing = true))
        assertEquals(listOf("play"), run(MediaHub.Action.PLAY_PAUSE, playing = false))
        assertEquals(listOf("next"), run(MediaHub.Action.NEXT))
        assertEquals(listOf("prev"), run(MediaHub.Action.PREV))
        assertEquals(listOf("seek:12000"), run(MediaHub.Action.SEEK, seek = 12_000))
        assertEquals(listOf("seek:0"), run(MediaHub.Action.SEEK, seek = -5))
        assertEquals(listOf("shuffle:true"), run(MediaHub.Action.SHUFFLE_ON))
        assertEquals(listOf("shuffle:false"), run(MediaHub.Action.SHUFFLE_OFF))
        // No session: shuffle and seek need one, so nothing is sent.
        assertEquals(MediaHub.Route.NONE, MediaHub.route(MediaHub.Action.SHUFFLE_ON, hasController = false, hasLast = true))
        assertEquals(MediaHub.Route.CONTROLLER, MediaHub.route(MediaHub.Action.SHUFFLE_ON, hasController = true, hasLast = false))
    }

    @Test fun `C4 the wavy bar fraction is position over duration`() {
        assertEquals(191_000f / 497_000f, WavyBar.fraction(191_000, 497_000), 1e-6f)
        assertEquals(0f, WavyBar.fraction(5, 0), 0f)
        assertEquals(1f, WavyBar.fraction(900, 500), 0f)
        showKit { MediaCardBody(ctx, fake(), MediaCardActions()) {} }
        val info = compose.onNodeWithTag("music:progress").fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertEquals(191_000f / 497_000f, info.current, 1e-6f)
    }

    @Test fun `C5 paused flattens the wave and playing is a 3dp sine of 20dp`() {
        assertEquals(0f, WavyBar.amplitudeDp(false), 0f)
        assertEquals(3f, WavyBar.amplitudeDp(true), 0f)
        assertEquals(20f, WavyBar.WAVELENGTH_DP, 0f)
        for (x in listOf(0f, 3f, 7.5f, 19f)) assertEquals(0f, WavyBar.yAt(x, 1.2f, WavyBar.amplitudeDp(false), 20f), 0f)
        assertEquals(3f, WavyBar.yAt(5f, 0f, 3f, 20f), 1e-4f)          // quarter wavelength = crest
        assertEquals(0f, WavyBar.yAt(10f, 0f, 3f, 20f), 1e-4f)         // half wavelength = zero crossing
        showKit { MediaCardBody(ctx, fake(playing = false), MediaCardActions()) {} }
        assertEquals("paused", compose.onNodeWithTag("music:progress").fetchSemanticsNode().config[SemanticsProperties.StateDescription])
    }

    @Test fun `C6 like kinds and the output switcher intents`() {
        assertEquals(MediaHub.Like.Custom("com.x.LIKE"), MediaHub.likeOf(0, listOf("com.x.SHARE", "com.x.LIKE")))
        assertEquals(MediaHub.Like.Rating, MediaHub.likeOf(android.media.Rating.RATING_HEART, emptyList()))
        assertEquals(MediaHub.Like.None, MediaHub.likeOf(0, listOf("com.x.SHARE")))
        assertTrue(!MediaHub.Like.None.supported)
        val i = MediaHub.outputSwitcherIntents("com.aspiro.tidal")
        assertEquals("com.android.settings.panel.action.MEDIA_OUTPUT", i.first().action)
        assertEquals("com.aspiro.tidal", i.first().getStringExtra("com.android.settings.panel.extra.PACKAGE_NAME"))
        assertTrue(i.size >= 3 && i.last().action == android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
        assertTrue(MediaHub.openOutputSwitcher(ctx, "x") || true)   // never throws, even with nothing to resolve
    }

    @Test fun `C7 the card uses the shared kit and no custom tab or chip navigation`() {
        val src = listOf("src/main/java", "app/src/main/java").map { File(it, "com/diegonmarcos/superapp/media/MediaCard.kt") }.first { it.exists() }.readText()
        assertTrue(!src.contains("TabRow") && !src.contains("NavigationBar"))
    }
}
