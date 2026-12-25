package com.diegonmarcos.superapp.apps

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.view.ViewGroup
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.core.StoreNotifyGate
import com.diegonmarcos.superapp.ui.KitPageHarness
import com.diegonmarcos.superapp.updater.VersionPreflight
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * #2430 The launch check is silent (no dialog) and still asks Cloud Store; the manual Versions check still lists every row and
 * opens Cloud Store. The quickmarks-2329-mutation workflow breaks each property once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w800dp-h2000dp-mdpi")
class VersionsDialog2430Test : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val held = VersionsDialog.held
    private val check = VersionsDialog.check
    private val kick = VersionsDialog.kick
    private val spawn = VersionsDialog.spawn
    private var checks = 0
    private var kicks = 0
    private val rows = listOf(
        VersionPreflight.Row("Cloud Old", "cld.old", VersionPreflight.Version("0.1", 1), VersionPreflight.Version("0.2", 2)),
        VersionPreflight.Row("Cloud New", "cld.new", VersionPreflight.Version("0.2", 2), VersionPreflight.Version("0.2", 2)),
    )

    @Before fun seams() {
        shadowOf(ctx.packageManager).installPackage(PackageInfo().apply {
            packageName = StoreNotifyGate.STORE_PKG
            applicationInfo = ApplicationInfo().apply { packageName = StoreNotifyGate.STORE_PKG; enabled = true }
        })
        VersionsDialog.checkedAt = 0L
        VersionsDialog.held = { false }
        VersionsDialog.check = { checks++; rows }
        VersionsDialog.kick = { kicks++ }
        VersionsDialog.spawn = { it() }
    }

    @After fun restore() {
        VersionsDialog.checkedAt = 0L
        VersionsDialog.held = held; VersionsDialog.check = check; VersionsDialog.kick = kick; VersionsDialog.spawn = spawn
    }

    private fun views() = compose.activity.findViewById<ViewGroup>(android.R.id.content).childCount

    @Test fun `a stale check on launch shows no dialog`() {
        val before = views()
        compose.runOnUiThread { VersionsDialog.onLaunch(compose.activity) }
        compose.waitForIdle()
        assertEquals(1, checks)
        assertEquals("a view was added to the window", before, views())
    }

    @Test fun `the launch asks Cloud Store when something is stale, once per six hours`() {
        compose.runOnUiThread { VersionsDialog.onLaunch(compose.activity); VersionsDialog.onLaunch(compose.activity) }
        assertEquals(1, checks)
        assertEquals(1, kicks)
        VersionsDialog.checkedAt -= 6L * 60 * 60 * 1000 + 1
        compose.runOnUiThread { VersionsDialog.onLaunch(compose.activity) }
        assertEquals(2, checks)
    }

    @Test fun `the manual check lists every row and opens Cloud Store`() {
        compose.runOnUiThread { VersionsDialog.show(compose.activity) }
        compose.waitForIdle()
        compose.onNodeWithText("1 stale of 2 installed").assertExists()
        compose.onAllNodesWithText(rows.joinToString("\n") { it.line })[0].assertExists()
        compose.onNodeWithText("Update in Cloud Store").performClick()
        compose.waitForIdle()
        val started = shadowOf(ctx).nextStartedActivity
        assertEquals(StoreNotifyGate.STORE_PKG, started?.`package`)
        assertEquals("cloud", started?.getStringExtra("tab"))
    }
}
