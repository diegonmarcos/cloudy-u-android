package com.diegonmarcos.cloudc3

import android.graphics.Bitmap
import com.diegonmarcos.testshots.Shots
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #2445 the shared screenshot helper is red on every screenshot that did not happen (libs test-shots/Shots.kt). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShotsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun bitmap() = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888)

    @Test fun `a drawn bitmap is written and reads back at its size`() {
        val f = Shots.save(bitmap(), File(tmp.root, "a/shot.png"))
        assertEquals(40, Shots.verify(f, 40, 30).width)
    }

    @Test fun `mutant - a 0-byte screenshot is red`() {
        val f = tmp.newFile("empty.png")
        assertThrows(AssertionError::class.java) { Shots.verify(f, 40, 30) }
    }

    @Test fun `mutant - a missing, torn or wrong-size screenshot is red`() {
        assertThrows(AssertionError::class.java) { Shots.verify(File(tmp.root, "never-written.png"), 40, 30) }
        val torn = tmp.newFile("torn.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        assertThrows(AssertionError::class.java) { Shots.verify(torn, 40, 30) }
        val f = Shots.save(bitmap(), File(tmp.root, "shot.png"))
        assertThrows(AssertionError::class.java) { Shots.verify(f, 41, 30) }
    }

    @Test fun `mutant - a capture that writes nothing is red and leaves no file behind`() {
        val f = File(tmp.root, "none.png")
        assertThrows(AssertionError::class.java) { Shots.record(f, 40, 30) {} }
        assertEquals(emptyList<String>(), tmp.root.list()!!.toList())
    }

    @Test fun `mutant - a capture that fails throws, it is not swallowed`() {
        val gone = bitmap().apply { recycle() }
        assertThrows(Throwable::class.java) { Shots.save(gone, File(tmp.root, "gone.png")) }
    }
}
