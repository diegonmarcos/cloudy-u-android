package cld.camera

import android.Manifest
import android.view.KeyEvent
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import cld.camera.ui.activities.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Back belongs to an open tool of the strip and to nothing else: it closes the tool and leaves the camera in front. */
@RunWith(AndroidJUnit4::class)
class ToolBackRegressionTest {

    @get:Rule
    val grantPermissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.CAMERA,
    )

    /** A tool dialog only takes keys once its window is visible. */
    @get:Rule
    val screenAwake = ScreenAwakeRule()

    @Test
    fun back_dismissesTheOpenTool_andTheCameraStays() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitUntil(scenario, "camera is bound") { it.camConfig.camera != null }

            lateinit var tool: AlertDialog
            scenario.onActivity {
                assertFalse(it.onBackPressedDispatcher.hasEnabledCallbacks())
                tool = it.openTool("exposure")
                assertTrue(tool.isShowing)
                // the camera registers no back handler of its own for an open tool
                assertFalse(it.onBackPressedDispatcher.hasEnabledCallbacks())
            }
            waitUntil(scenario, "the tool has the focus") { tool.window?.decorView?.hasWindowFocus() == true }

            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)

            waitUntil(scenario, "the tool is dismissed") { !tool.isShowing }
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
        }
    }
}
