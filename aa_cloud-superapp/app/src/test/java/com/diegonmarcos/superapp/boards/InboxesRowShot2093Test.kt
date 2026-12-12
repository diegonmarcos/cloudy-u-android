package com.diegonmarcos.superapp.boards

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.launcher.BoardReportTags
import com.diegonmarcos.superapp.launcher.InboxesDashView
import com.diegonmarcos.superapp.ui.KitPageHarness
import com.diegonmarcos.superapp.uikit.KitChatRow
import com.diegonmarcos.superapp.uikit.KitChatRowColors
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.roundToInt

/**
 * #2093 The Inboxes board draws the fleet's one chat row, not a lookalike: the row of the board and a KitChatRow (libs:ui-kit, the row Cloud
 * SuperIntel's own Topics list draws) given the same words and colours are the same pixels.
 *   R1 the board's row = KitChatRow pixel for pixel (planted: a row with one more unread, red; the comparison must see it)
 *   R2 the board's source calls KitChatRow and draws no glyph box of its own (planted: the old hand-drawn row text, red)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h3600dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxesRowShot2093Test : KitPageHarness() {
    private val accent = Color(0xFFFFB74D)
    private val now = 1_800_000_000_000L
    private val table = InboxesReport.Table("cloud-superintel", "Cloud SI", "extapp:cloud-superintel",
        listOf(InboxesReport.Group("Engineering", "group", listOf(InboxesReport.Row("Town Square", 1342, now - 3_600_000L, "topic", "extapp:cloud-superintel#page:topic/eng/town-square")), "extapp:cloud-superintel")),
        now, "", "test", true)
    private val rowTag = BoardReportTags.row("cloud-superintel", "Engineering", "Town Square")
    private val card = RoundedCornerShape(14.dp)

    /** Every pixel equal, except the card's two bottom corners: outside the rounded clip they show the window's gradient, which differs by a shade at two heights of the screen. */
    private fun same(a: Bitmap, b: Bitmap): Boolean {
        if (a.width != b.width || a.height != b.height) return false
        val corner = (14 * compose.activity.resources.displayMetrics.density).roundToInt()
        for (y in 0 until a.height) for (x in 0 until a.width) {
            if (y >= a.height - corner && (x < corner || x >= a.width - corner)) continue
            if (a.getPixel(x, y) != b.getPixel(x, y)) return false
        }
        return true
    }

    /** One node's pixels: the window drawn into a software bitmap (captureToImage() waits for a hardware redraw Robolectric never delivers), cropped to the node. */
    private fun shot(tag: String, name: String): Bitmap {
        var full: Bitmap? = null
        compose.runOnUiThread {
            val v = compose.activity.window.decorView
            full = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            v.draw(Canvas(full!!))
        }
        val b = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInWindow
        val crop = Bitmap.createBitmap(full!!, b.left.roundToInt(), b.top.roundToInt(), b.width.roundToInt(), b.height.roundToInt())
        File("build/board-shots").apply { mkdirs() }.let { dir -> File(dir, "$name.png").outputStream().use { crop.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        return crop
    }

    private fun shots(extraUnread: Int): Pair<Bitmap, Bitmap> {
        showKit {
            Column(Modifier.fillMaxWidth()) {
                InboxesDashView(listOf(table), now)
                Column(Modifier.fillMaxWidth().clip(card).background(Color(0xFF1B1B22)).border(1.dp, Color(0xFF34343F), card)) {
                    Box(Modifier.fillMaxWidth().height(40.dp))   // the board's row sits under its header: keep the card's top border and rounded corners off the compared row
                    KitChatRow(
                        name = "Town Square", avatar = "T", avatarColor = accent.copy(alpha = 0.18f), time = com.diegonmarcos.superapp.launcher.unreadAge(now - 3_600_000L, now), line = "", unread = 1342 + extraUnread, onClick = {},
                        modifier = Modifier.testTag("std-row"),
                        colors = KitChatRowColors(title = com.diegonmarcos.superapp.launcher.NotifCard.title, meta = com.diegonmarcos.superapp.launcher.NotifCard.meta, badge = accent, onBadge = Color(0xFF0B0B10), avatarText = accent),
                    )
                }
            }
        }
        return shot(rowTag, "inboxes-row-board") to shot("std-row", "inboxes-row-kit")
    }

    @Test fun `R1 the board's row is the shared chat row, pixel for pixel`() {
        val (board, std) = shots(0)
        assertTrue("the board's row differs from KitChatRow given the same words (${board.width}x${board.height} vs ${std.width}x${std.height})", same(board, std))
    }

    @Test fun `R1 planted - the comparison sees one more unread`() {
        val (board, std) = shots(1)
        assertFalse("a row with a different badge must not compare equal", same(board, std))
    }

    @Test fun `R2 the board's source draws KitChatRow and no row of its own`() {
        val src = File("src/main/java/com/diegonmarcos/superapp/launcher/BoardsReportPanels.kt").readText()
        val dash = src.substringAfter("internal fun InboxesDashView").substringBefore("private val GRID")
        assertTrue("InboxesDashView must call KitChatRow", dash.contains("KitChatRow("))
        assertFalse("InboxesDashView must not draw a glyph box of its own", dash.contains("Modifier.size(26.dp)"))
        assertFalse("planted old row: the hand-drawn badge", dash.contains(".clip(RoundedCornerShape(50)).background(accent)"))
    }
}
