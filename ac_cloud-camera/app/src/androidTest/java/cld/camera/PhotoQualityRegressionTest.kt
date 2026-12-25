package cld.camera

import android.Manifest
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import cld.camera.ui.activities.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhotoQualityRegressionTest {

    @get:Rule
    val grantPermissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.CAMERA,
    )

    /** The menu belongs to a resumed camera, which a dozing device cannot provide. */
    @get:Rule
    val screenAwake = ScreenAwakeRule()

    /**
     * NumInputFilter cannot veto a deletion: the empty replacement it returns to reject an edit is
     * the very edit a deletion asks for. Deleting the leading digit of "10" therefore leaves "0"
     * behind, and committing that stored a quality ImageCapture refuses, crashing the next bind
     * with "jpegQuality is out of range of [1, 100]".
     */
    @Test
    fun photoQualityOutOfRange_isNotCommitted() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitUntil(scenario, "camera is bound") { it.camConfig.camera != null }

            val camConfig = camConfigOf(scenario)
            val stored = camConfig.photoQuality

            scenario.onActivity {
                it.settingsDialog.moreSettings.commitPhotoQuality("0")
                assertEquals(stored, camConfig.photoQuality)
            }
        }
    }

    /** The range check may not reject the values it exists to let through. */
    @Test
    fun photoQualityInRange_isCommitted() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitUntil(scenario, "camera is bound") { it.camConfig.camera != null }

            val camConfig = camConfigOf(scenario)
            val stored = camConfig.photoQuality

            try {
                scenario.onActivity {
                    it.settingsDialog.moreSettings.commitPhotoQuality("77")
                    assertEquals(77, camConfig.photoQuality)
                }
            } finally {
                scenario.onActivity { camConfig.photoQuality = stored }
            }
        }
    }

    private fun camConfigOf(scenario: ActivityScenario<MainActivity>): CamConfig {
        lateinit var camConfig: CamConfig
        scenario.onActivity { camConfig = it.camConfig }
        return camConfig
    }
}
