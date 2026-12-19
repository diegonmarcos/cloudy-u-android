package com.diegonmarcos.superapp.media

import android.app.Application
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.R
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * #2205 The Island Media Card: sharp artwork background, and a Repeat button after Shuffle.
 *   R1 the cycle is one -> all -> off (and off -> one)
 *   R2 the icon per state, and the button sits right after Shuffle
 *   R3 the state is READ from the player (compat repeat mode) and WRITTEN back through the transport
 *   R4 an external change of the player's mode is what the card shows next
 *   R5 a player with no repeat is disabled, says why, and sends nothing
 *   R6 the art is drawn without a blur
 */
@RunWith(RobolectricTestRunner::class)
// w411dp: the phone's width, so the seven-glyph controls row (322dp) is inside the card, as it is on the device
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h900dp")
class MediaRepeat2205Test : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    @Before fun clean() = MediaHub.reset()

    private fun ui(r: MediaHub.Repeat = MediaHub.Repeat.OFF, reason: String? = null) = MediaCardUi(
        title = "Amoriri", artist = "Ape Chimba", art = null, dimmed = false, iconPkg = null, appIcon = null,
        live = true, playing = true, repeat = r, repeatReason = reason,
    )

    private fun src(rel: String) = listOf("src/main/java", "app/src/main/java").map { File(it, "com/diegonmarcos/superapp/$rel") }.first { it.exists() }.readText()

    @Test fun `R1 the repeat cycle is one then all then off`() {
        var s = MediaHub.Repeat.OFF
        val seen = mutableListOf<MediaHub.Repeat>()
        repeat(4) { s = s.next(); seen += s }
        assertEquals(listOf(MediaHub.Repeat.ONE, MediaHub.Repeat.ALL, MediaHub.Repeat.OFF, MediaHub.Repeat.ONE), seen)
    }

    @Test fun `R2 the icon follows the state and the button follows Shuffle`() {
        assertEquals(R.drawable.ic_repeat_one, repeatIcon(MediaHub.Repeat.ONE))
        assertEquals(R.drawable.ic_repeat, repeatIcon(MediaHub.Repeat.ALL))
        assertEquals(R.drawable.ic_repeat_off, repeatIcon(MediaHub.Repeat.OFF))
        assertEquals("three distinct glyphs", 3, MediaHub.Repeat.values().map { repeatIcon(it) }.toSet().size)
        val s = src("media/MediaCard.kt")
        assertTrue("Repeat is drawn right after Shuffle", s.indexOf("\"music:shuffle\"") in 1 until s.indexOf("\"music:repeat\""))
        assertTrue("and before nothing else in the row", s.indexOf("\"music:repeat\"") - s.indexOf("\"music:shuffle\"") < 600)
        showKit { MediaCardBody(ctx, ui(MediaHub.Repeat.ONE), MediaCardActions()) {} }
        compose.onNodeWithTag("music:repeat").assertExists()
    }

    @Test fun `R3 the state is read from the player's mode and the tap writes the next mode back`() {
        assertEquals(MediaHub.Repeat.OFF, MediaHub.Repeat.fromCompat(0)); assertEquals(MediaHub.Repeat.ONE, MediaHub.Repeat.fromCompat(1))
        assertEquals(MediaHub.Repeat.ALL, MediaHub.Repeat.fromCompat(2)); assertEquals(MediaHub.Repeat.ALL, MediaHub.Repeat.fromCompat(3))
        assertNull(MediaHub.Repeat.fromCompat(-1)); assertNull(MediaHub.Repeat.fromCompat(null))
        assertEquals(listOf(0, 1, 2), MediaHub.Repeat.values().map { it.compat })
        val calls = mutableListOf<String>()
        val t = object : MediaHub.Transport {
            override fun play() {}; override fun pause() {}; override fun next() {}; override fun prev() {}; override fun seekTo(ms: Long) {}
            override fun shuffle(on: Boolean) {}
            override fun repeat(mode: MediaHub.Repeat) { calls += mode.name }
        }
        var cur = MediaHub.Repeat.OFF
        repeat(3) { cur = cur.next(); MediaHub.dispatch(cur.action(), true, t) }
        assertEquals(listOf("ONE", "ALL", "OFF"), calls)
        // no controller: a repeat action goes nowhere (it needs a session)
        for (a in listOf(MediaHub.Action.REPEAT_OFF, MediaHub.Action.REPEAT_ONE, MediaHub.Action.REPEAT_ALL))
            assertEquals(MediaHub.Route.NONE, MediaHub.route(a, hasController = false, hasLast = true))
        // the card button hands the tap to the popup, which writes next() back
        val taps = mutableListOf<String>()
        showKit { MediaCardBody(ctx, ui(), MediaCardActions(onRepeat = { taps += "repeat" })) {} }
        compose.onNodeWithTag("music:repeat").performClick()
        assertEquals(listOf("repeat"), taps)
        val p = src("media/MusicControlsPopup.kt")
        assertTrue(p.contains("repeat = repeat.next()") && p.contains("MediaHub.send(ctx, repeat.action(), controller)"))
        assertTrue("the transport writes setRepeatMode", src("media/MediaHub.kt").contains("setRepeatMode(mode.compat)"))
    }

    @Test fun `R4 a change made in the player itself is read back into the card`() {
        val p = src("media/MusicControlsPopup.kt")
        assertTrue("the ticker reads the player's repeat mode", p.contains("MediaHub.repeatOf(ctx, c)") && p.contains("rp?.let { repeat = it }"))
        assertTrue(src("media/MediaHub.kt").contains("fun repeatOf(ctx: Context, c: MediaController): Repeat?"))
        showKit { MediaCardBody(ctx, ui(MediaHub.Repeat.ALL), MediaCardActions()) {} }   // the card draws whatever state the player reports
        compose.onNodeWithTag("music:repeat").assertExists()
    }

    @Test fun `R5 a player without repeat disables the button and says why`() {
        assertFalse(MediaHub.repeatSupported(0L, null)); assertFalse(MediaHub.repeatSupported(null, null))
        assertTrue(MediaHub.repeatSupported(MediaHub.ACTION_SET_REPEAT_MODE, null))
        assertTrue(MediaHub.repeatSupported(0L, MediaHub.Repeat.ALL))
        assertEquals(262144L, MediaHub.ACTION_SET_REPEAT_MODE)
        val taps = mutableListOf<String>()
        showKit { MediaCardBody(ctx, ui(reason = "tidal does not support repeat"), MediaCardActions(onRepeat = { taps += "repeat" })) {} }
        compose.onNodeWithTag("music:repeat").performClick()
        assertTrue("a disabled button sends nothing", taps.isEmpty())
        assertTrue(src("media/MusicControlsPopup.kt").contains("does not support repeat"))
    }

    @Test fun `R6 the artwork is drawn sharp, no blur anywhere on the card`() {
        val s = src("media/MediaCard.kt")
        assertFalse("no blur modifier", s.contains(".blur(") || s.contains("import androidx.compose.ui.draw.blur"))
        assertFalse("no render effect", s.contains("renderEffect", ignoreCase = true) || s.contains("BlurEffect") || s.contains("RenderEffect"))
        assertTrue("the art still fills and crops", s.contains("ContentScale.Crop") && s.contains("music:art"))
        assertTrue("a gradient scrim keeps the text legible", s.contains("Brush.verticalGradient") && s.contains("music:scrim"))
        assertFalse("the old flat 65% scrim that greyed the picture is gone", s.contains("0xA6000000"))
    }
}
