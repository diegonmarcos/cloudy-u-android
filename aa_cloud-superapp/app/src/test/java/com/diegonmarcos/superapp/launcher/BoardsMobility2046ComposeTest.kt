package com.diegonmarcos.superapp.launcher

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.location.NavLocation
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * #2046 Boards > Mobility with a fake location (Cloud Nav's answer), a fake geocoder and a fake map:
 *   B1 From auto-fills with the current place name and coordinates on open, and says so
 *   B2 Pick on map: a tap on the map fills To (and From) with the reverse-geocoded name and the coordinates
 *   B3 swap still exchanges the fields; the trip site gets the names, never the coordinates of a named place
 *   B4 no position (Cloud Nav refused / missing): From stays empty and the reason is shown; nothing is invented
 *   B5 pure: label / forTrip / coordsOf, with mutations (a name-less place is coordinates; a typed name is sent as typed)
 *   B6 screenshot app/build/board-shots/board-2046-mobility.png
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h1400dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BoardsMobility2046ComposeTest : KitPageHarness() {
    private val realLocate = MobilityPlaces.locate
    private val realName = MobilityPlaces.name
    private val realView = MobilityMap.view

    @After fun restore() { MobilityPlaces.locate = realLocate; MobilityPlaces.name = realName; MobilityMap.view = realView }

    private fun fakes(ok: Boolean = true) {
        MobilityPlaces.locate = {
            if (ok) NavLocation.Answer.Ok(NavLocation.Fix(40.4168, -3.7038, 12f, 1L, 0L, "gps", false))
            else NavLocation.Answer.Unavailable(NavLocation.Why.DENIED, NavLocation.reasonLine(NavLocation.Why.DENIED))
        }
        MobilityPlaces.name = { _, lat, _ -> if (lat > 41.0) "Barcelona" else "Calle Mayor 5, Madrid" }
        MobilityMap.view = { _, _, onTap ->
            Button(onClick = { onTap(41.3874, 2.1686) }, modifier = Modifier.testTag("fake-map")) { Text("map") }
        }
    }

    private fun show(opened: MutableList<String>) = showKit {
        Column(Modifier.fillMaxWidth().background(Color(0xFF101013)).padding(8.dp)) {
            BoardMobilityBody(Sections.byId("boards")!!.stackByPage["mobility"]!!.first { it.kind == "board_mobility" }) { opened += it }
        }
    }

    private fun field(tag: String): String =
        compose.onAllNodes(hasSetTextAction() and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).fetchSemanticsNodes()
            .firstOrNull()?.config?.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun waitFor(what: () -> Boolean) { compose.waitUntil(5_000) { what() }; compose.waitForIdle() }

    @Test fun `B1 to B3 From auto-fills, the map fills To, swap works, the trip gets names`() {
        fakes()
        val opened = ArrayList<String>()
        show(opened)
        waitFor { field(MobilityTags.FROM).isNotEmpty() }
        assertEquals("Calle Mayor 5, Madrid (40.41680,-3.70380)", field(MobilityTags.FROM))
        compose.onNodeWithTag(MobilityTags.AUTO, useUnmergedTree = true).assertExists()
        // B2: pick To on the map
        compose.onNodeWithTag(MobilityTags.PICK_TO, useUnmergedTree = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(MobilityMapTags.DIALOG, useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("fake-map", useUnmergedTree = true).performClick()
        waitFor { field(MobilityTags.TO) == "Barcelona (41.38740,2.16860)" }
        compose.onNodeWithTag(MobilityMapTags.DONE, useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag(MobilityMapTags.DIALOG, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        // the trip site gets the names
        compose.onNodeWithTag(MobilityTags.OPEN).performClick()
        compose.waitForIdle()
        assertEquals(listOf("https://www.rome2rio.com/map/Calle%20Mayor%205%2C%20Madrid/Barcelona"), opened)
        // B3: swap
        compose.onNodeWithTag(MobilityTags.SWAP).performClick()
        compose.waitForIdle()
        assertEquals("Barcelona (41.38740,2.16860)", field(MobilityTags.FROM))
        assertEquals("Calle Mayor 5, Madrid (40.41680,-3.70380)", field(MobilityTags.TO))
        // Pick From on the map replaces From the same way
        compose.onNodeWithTag(MobilityTags.PICK_FROM, useUnmergedTree = true).performClick()
        compose.waitForIdle()
        MobilityPlaces.name = { _, _, _ -> null }   // a place the geocoder cannot name: the coordinates alone
        compose.onNodeWithTag("fake-map", useUnmergedTree = true).performClick()
        waitFor { field(MobilityTags.FROM) == "41.38740,2.16860" }
        compose.onNodeWithTag(MobilityMapTags.DONE, useUnmergedTree = true).performClick()
        compose.waitForIdle()
        shot()
    }

    @Test fun `B4 no position - From stays empty and the reason shows`() {
        fakes(ok = false)
        show(ArrayList())
        waitFor { compose.onAllNodesWithTag(MobilityTags.HERE_WHY, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("", field(MobilityTags.FROM))
        assertTrue(compose.onAllNodesWithTag(MobilityTags.AUTO, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    @Test fun `B5 labels, what the trip site gets, coordinates of a field`() {
        assertEquals("Madrid (40.41680,-3.70380)", MobilityModel.label("Madrid", 40.4168, -3.7038))
        assertEquals("40.41680,-3.70380", MobilityModel.label(null, 40.4168, -3.7038))
        assertEquals("40.41680,-3.70380", MobilityModel.label("40.42, -3.70", 40.4168, -3.7038))   // a coordinates "name" is no name
        assertEquals("Madrid", MobilityModel.forTrip("Madrid (40.41680,-3.70380)"))
        assertEquals("Lisbon (old town)", MobilityModel.forTrip(" Lisbon (old town) "))           // typed text is sent as typed
        assertEquals("40.41680,-3.70380", MobilityModel.forTrip("40.41680,-3.70380"))
        assertEquals(40.4168 to -3.7038, MobilityModel.coordsOf("Madrid (40.41680,-3.70380)"))
        assertEquals(40.4168 to -3.7038, MobilityModel.coordsOf("40.41680,-3.70380"))
        assertEquals(null, MobilityModel.coordsOf("Madrid"))
        assertEquals(null, MobilityModel.coordsOf("123.0,4.0"))
        assertEquals("Calle Mayor 5, Madrid", MobilityPlaces.addressName("Calle Mayor", "5", "Madrid", null, "Comunidad de Madrid", "Spain"))
        assertEquals("Madrid", MobilityPlaces.addressName(null, null, "Madrid", null, null, "Spain"))
        assertEquals(null, MobilityPlaces.addressName(null, null, null, null, null, null))
        // the trip URL of labelled fields sends the names only
        assertEquals("https://example.org/map/Madrid/Porto", MobilityModel.tripUrl("https://example.org/map/{from}/{to}", "Madrid (40.41680,-3.70380)", "Porto"))
    }

    private fun shot() {
        var drawn: android.graphics.Bitmap? = null
        compose.runOnUiThread {
            val v = compose.activity.window.decorView
            drawn = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(drawn!!))
        }
        val bmp = drawn!!
        File("build/board-shots").apply { mkdirs() }.let { File(it, "board-2046-mobility.png") }.outputStream()
            .use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val seen = HashSet<Int>()
        for (x in 0 until bmp.width step 9) for (y in 0 until bmp.height step 9) seen += bmp.getPixel(x, y)
        assertTrue("board-2046-mobility.png is blank (${seen.size} colours)", seen.size > 8)
    }
}
