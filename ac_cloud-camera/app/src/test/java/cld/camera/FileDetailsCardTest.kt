package cld.camera

import android.app.Application
import android.content.ComponentName
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import cld.camera.shared.FileDetailLabels
import cld.camera.shared.FileDetails
import cld.camera.shared.fileDetailRows
import cld.camera.shared.fileDetailsView
import cld.camera.shared.megabytes
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.junit.Assert.assertEquals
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
 * #2490 field parity of the File Details dialog, whose message became the shared FileDetailsCard. The message it replaces had, in order:
 * file name, path, size, resolution, duration (videos only), created on and last modified on, each under its label, "Not Found" for a fact
 * the storage cannot give.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FileDetailsCardTest {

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

    private fun labels(): FileDetailLabels = with(RuntimeEnvironment.getApplication()) {
        FileDetailLabels(
            getString(R.string.file_name_generic), getString(R.string.file_path), getString(R.string.file_size),
            getString(R.string.resolution), getString(R.string.duration), getString(R.string.file_created_on),
            getString(R.string.last_modified_on), getString(R.string.not_found_generic),
        )
    }

    private val video = FileDetails("VID_1.mp4", "DCIM/Camera/VID_1.mp4", 2_345_000, "1920x1080", true, "00:07", "today", null)

    @Test
    fun aVideoHasEveryFactInOrderAndAPictureHasNoDuration() {
        val l = labels()
        assertEquals(
            listOf(
                l.name to "VID_1.mp4", l.path to "DCIM/Camera/VID_1.mp4", l.size to "2.35 MB", l.resolution to "1920x1080",
                l.duration to "00:07", l.created to "today", l.modified to l.notFound,
            ),
            fileDetailRows(video, l),
        )
        val picture = fileDetailRows(video.copy(video = false, bytes = null, resolution = null), l)
        assertEquals(listOf(l.name, l.path, l.size, l.resolution, l.created, l.modified), picture.map { it.first })
        assertEquals(listOf(l.notFound, l.notFound), listOf(picture[2].second, picture[3].second))
        assertEquals("0.05 MB", megabytes(50_000))
    }

    @Test
    fun theDialogDrawsEveryRow() {
        val rows = fileDetailRows(video, labels())
        val activity = compose.activity
        compose.runOnUiThread {
            val builder = MaterialAlertDialogBuilder(ContextThemeWrapper(activity, R.style.Theme_Camera))
            builder.setView(fileDetailsView(builder.context, rows, android.graphics.Color.WHITE))
            builder.show()
        }
        compose.waitForIdle()
        rows.forEachIndexed { i, (_, value) -> compose.onNodeWithTag("file_detail_$i").assertTextEquals(value) }
    }
}
