package com.diegonmarcos.clouddrive.manage

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.clouddrive.ui.DriveTags
import com.diegonmarcos.clouddrive.ui.DriveTheme
import java.io.File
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
 * #2062 the storage map drawn at the owner's phone size (A37, 384 x 832 dp): the four top blocks with labels, the legend
 * with size and percent, a tap on Local Data goes in (crumb, Up, Open), a tap on a block with nothing inside opens Local
 * Data filtered to it, Up comes back. Writes app/build/drive-screens/storage-map@a37.png and storage-map-data@a37.png.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w384dp-h832dp-450dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StorageMapScreen2062Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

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

    private val gb = 1L shl 30

    private fun idle() = repeat(3) { compose.runOnUiThread { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300)) }; compose.waitForIdle() }

    private fun shot(name: String) {
        val root = compose.activity.findViewById<View>(android.R.id.content)
        val bmp = compose.runOnUiThread {
            Bitmap.createBitmap(root.width.coerceAtLeast(1), root.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { b -> Canvas(b).also { it.drawColor(android.graphics.Color.BLACK); root.draw(it) } }
        }
        val out = File(System.getProperty("user.dir"), "build/drive-screens").apply { mkdirs() }
        File(out, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun model(): StorageMapModel {
        val rows = listOf(
            AppRow("cld.a", "A", false, 2 * gb, gb, gb / 2, null, null, "1", "☁", null),
            AppRow("com.x", "X", false, 3 * gb, 4 * gb, gb, null, null, "1", null, null),
        )
        val items = listOf(
            DataScanner.Item("/s/a.jpg", 6 * gb, DataKind.PICTURES, "/s"), DataScanner.Item("/s/b.mp4", 9 * gb, DataKind.VIDEOS, "/s"),
            DataScanner.Item("/s/c.pdf", 2 * gb, DataKind.PDF, "/s"), DataScanner.Item("/s/d.zip", 3 * gb, DataKind.ARCHIVES, "/s"),
        )
        return StorageMap.build(VolumeUsage("emulated", "Emulated", "smartphone", false, used = 70 * gb, free = 58 * gb, total = 128 * gb), LocalAppsApi.aggregate(rows), items)
    }

    @Test fun drawsTheMapAndDrillsIntoLocalDataThenOpensTheSubpage() {
        val opened = ArrayList<Pair<String, DataFilter?>>()
        compose.setContent { DriveTheme { Column(Modifier.verticalScroll(rememberScrollState())) { StorageMapView(model(), onOpen = { p, f -> opened += p to f }) } } }
        idle()
        for (id in listOf("apps", "data", "system", "free")) compose.onNodeWithTag(DriveTags.mapCell(id)).assertIsDisplayed()
        compose.onNodeWithTag(DriveTags.mapCell("data.MEDIA")).assertIsDisplayed()          // nested inside Local Data
        compose.onNodeWithTag(DriveTags.mapLegend("free")).performScrollTo().assertIsDisplayed()
        assertTrue("Free is labelled on its block and in the legend", compose.onAllNodesWithText("Free").fetchSemanticsNodes().size >= 2)
        compose.onNodeWithText("45.3%").assertIsDisplayed()           // Free: 58 of 128 GB, the legend's percent column
        shot("storage-map@a37.png")

        compose.onNodeWithTag(DriveTags.mapCell("data")).performClick(); idle()
        compose.onNodeWithTag(DriveTags.mapCrumb(1)).assertIsDisplayed()
        compose.onNodeWithTag(DriveTags.MAP_UP).assertIsDisplayed()
        compose.onNodeWithTag(DriveTags.MAP_OPEN).assertIsDisplayed()
        compose.onNodeWithTag(DriveTags.mapCell("data.MEDIA")).assertIsDisplayed()
        assertTrue("no top-level block is drawn inside Local Data", compose.onAllNodesWithTag(DriveTags.mapCell("free")).fetchSemanticsNodes().isEmpty())
        shot("storage-map-data@a37.png")

        compose.onNodeWithTag(DriveTags.mapCell("data.MEDIA")).performClick(); idle()
        compose.onNodeWithTag(DriveTags.mapCrumb(2)).assertIsDisplayed()
        compose.onNodeWithTag(DriveTags.mapCell("data.MEDIA.VIDEOS")).performClick(); idle()
        assertEquals(listOf(Declarations.PAGE_LOCAL_DATA to DataFilter(setOf(DataKind.VIDEOS))), opened)

        compose.onNodeWithTag(DriveTags.MAP_UP).performClick(); idle()
        compose.onNodeWithTag(DriveTags.mapCell("data.MEDIA")).assertIsDisplayed()
        compose.onNodeWithTag(DriveTags.mapCrumb(0)).performClick(); idle()
        compose.onNodeWithTag(DriveTags.mapCell("apps")).performClick(); idle()
        compose.onNodeWithTag(DriveTags.MAP_OPEN).performClick(); idle()
        assertEquals(Declarations.PAGE_LOCAL_APPS to null, opened.last())
    }
}
