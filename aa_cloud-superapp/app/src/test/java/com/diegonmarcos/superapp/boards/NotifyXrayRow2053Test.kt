package com.diegonmarcos.superapp.boards

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onNodeWithTag
import com.diegonmarcos.superapp.bottomnav.PageTabsTags
import com.diegonmarcos.superapp.launcher.SectionRowStrips
import com.diegonmarcos.superapp.launcher.SectionRowTags
import com.diegonmarcos.superapp.launcher.Sections
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * #2053 point 4 (owner order): Notify's last row, the X-Ray pages, is its own subsection titled X-Ray Device, so Notify has
 * three subsections: Cards, Boards, X-Ray Device.
 *   X1 field parity with the row as it was (#2033 Boards row B): the same pages in the same order, each with its id, label,
 *      icon, mirror and the | before X-Ray Device; only the row's title changed (and its id, boards_b -> xray_device)
 *   X2 every old link to those pages (page:communication/boards-network and the other five, the mirrored page:boards/network
 *      and its siblings, page:config/xray) opens
 *      the same page, which now sits under X-Ray Device
 *   X3 mutations: the row titled Boards again, a page dropped, the order changed, a page id renamed, the row folded back
 *      into Boards: each is caught by the same check
 *   X4 render: the three strip titles read Cards, Boards, X-Ray Device; screenshot app/build/board-shots/board-2053-notify-rows.png
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h400dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotifyXrayRow2053Test : KitPageHarness() {
    private val notify get() = Sections.byId("communication")!!

    /** The row as #2033 left it (main d5f00de1): page id to (label, icon, mirror). */
    private val before = linkedMapOf(
        "boards-network" to Triple("Network", "ic_wifi", "boards/network"),
        "boards-mesh" to Triple("Mesh", "ic_hub", "boards/mesh"),
        "boards-data" to Triple("Data", "ic_database", "boards/data"),
        "boards-device" to Triple("Device", "ic_devices", "boards/device"),
        "boards-battery" to Triple("Battery", "ic_battery", "boards/battery"),
        "boards-xray" to Triple("X-Ray Device", "ic_monitor_heart", "config/xray"),
    )

    /** Defects of a Notify row layout against the owner order; empty = right. */
    private fun defects(rows: List<Sections.RowGroup>, pages: List<Sections.Page>): List<String> {
        val out = ArrayList<String>()
        val titles = rows.map { it.label }.distinct()
        if (titles != listOf("Cards", "Boards", "X-Ray Device")) out += "subsections $titles"
        val x = rows.filter { it.label == "X-Ray Device" }
        if (x.size != 1) out += "${x.size} X-Ray Device rows"
        val row = x.firstOrNull() ?: return out
        if (row.id != "xray_device") out += "row id ${row.id}"
        if (row !== rows.last()) out += "X-Ray Device is not the last row"
        if (row.pageIds != before.keys.toList()) out += "pages ${row.pageIds}"
        for ((id, f) in before) {
            val p = pages.firstOrNull { it.id == id }
            if (p == null) { out += "page $id gone"; continue }
            if (Triple(p.label, p.iconName, p.mirrorPage) != f) out += "page $id is ${Triple(p.label, p.iconName, p.mirrorPage)}"
        }
        val boards = rows.filter { it.label == "Boards" }.flatMap { it.pageIds }
        if (boards.any { it in before.keys }) out += "an X-Ray page is still under Boards"
        if (pages.firstOrNull { it.id == "boards-xray" }?.separatorBefore != true) out += "no | before X-Ray Device"
        return out
    }

    @Test fun `X1 the last row is its own X-Ray Device subsection with every page kept`() {
        assertEquals(listOf("cards" to "Cards", "boards_a" to "Boards", "xray_device" to "X-Ray Device"), notify.rowGroups.map { it.id to it.label })
        assertEquals(emptyList<String>(), defects(notify.rowGroups, notify.allPages))
    }

    @Test fun `X2 every old link opens the same page, now under X-Ray Device`() {
        val xray = notify.rowGroups.first { it.id == "xray_device" }.pageIds
        for (id in before.keys) {
            assertEquals("communication" to id, Sections.canonicalPage("communication", id))
            assertTrue("$id under X-Ray Device", id in xray)
        }
        // the mirrored targets keep their own sections and ids
        for ((_, f) in before) {
            val (sec, page) = f.third.split('/')
            val (s2, p2) = Sections.canonicalPage(sec, page)
            assertTrue("${f.third} resolves", Sections.byId(s2)?.allPages?.any { it.id == p2 } == true)
        }
        // the alias #2017 declared still lands on Device, which is under X-Ray Device now
        assertEquals("communication" to "boards-device", Sections.canonicalPage("communication", "boards-resources"))
    }

    @Test fun `X3 mutations - each departure from the owner order is caught`() {
        val rows = notify.rowGroups
        val pages = notify.allPages
        val x = rows.last()
        fun swap(r: Sections.RowGroup) = rows.dropLast(1) + r
        assertTrue(defects(swap(x.copy(label = "Boards")), pages).isNotEmpty())
        assertTrue(defects(swap(x.copy(pageIds = x.pageIds - "boards-battery")), pages).isNotEmpty())
        assertTrue(defects(swap(x.copy(pageIds = x.pageIds.reversed())), pages).isNotEmpty())
        assertTrue(defects(swap(x.copy(id = "boards_b")), pages).isNotEmpty())
        assertTrue(defects(rows, pages.map { if (it.id == "boards-mesh") it.copy(id = "xray-mesh") else it }).isNotEmpty())
        assertTrue(defects(rows, pages.map { if (it.id == "boards-xray") it.copy(label = "X-Ray") else it }).isNotEmpty())
        val folded = rows.dropLast(1).mapIndexed { i, r -> if (i == 1) r.copy(pageIds = r.pageIds + x.pageIds) else r }
        assertTrue(defects(folded, pages).isNotEmpty())
    }

    @Test fun `X4 the strips are titled Cards, Boards, X-Ray Device`() {
        val pages = notify.allPages.filter { !it.hidden }
        showKit { Column(Modifier.background(Color(0xFF101013))) { SectionRowStrips(notify.rowGroups, pages, "boards-weather", onTab = {}, align = true) } }
        compose.waitForIdle()
        fun text(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
        assertEquals(listOf("Cards", "Boards", "X-Ray Device"), notify.rowGroups.map { text(SectionRowTags.label(it.id)) })
        for (id in before.keys) compose.onNodeWithTag(PageTabsTags.tab(id), useUnmergedTree = true).assertExists()
        var drawn: android.graphics.Bitmap? = null
        compose.runOnUiThread {
            val v = compose.activity.window.decorView
            drawn = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(drawn!!))
        }
        File(File("build/board-shots").apply { mkdirs() }, "board-2053-notify-rows.png").outputStream()
            .use { drawn!!.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
