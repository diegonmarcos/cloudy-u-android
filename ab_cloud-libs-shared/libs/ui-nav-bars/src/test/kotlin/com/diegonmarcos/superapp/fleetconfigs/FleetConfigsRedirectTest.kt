package com.diegonmarcos.superapp.fleetconfigs

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** #2484 the old Configs screen is only an address once the app has a window with the shared scaffold. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FleetConfigsRedirectTest {
    private val app = RuntimeEnvironment.getApplication()

    private fun open(): FleetConfigsActivity {
        val component = ComponentName(app, FleetConfigsActivity::class.java)
        shadowOf(app.packageManager).addActivityIfNotPresent(component)
        val intent = FleetConfigsActivity.intent(app, FleetConfigsPage.About)
        return Robolectric.buildActivity(FleetConfigsActivity::class.java, intent).create().get()
    }

    private fun host(name: String?) =
        app.getSharedPreferences(CONFIGS_HOST_STORE, Context.MODE_PRIVATE).edit().putString(CONFIGS_HOST_KEY, name).commit()

    @Test fun `with a scaffold window kept, the asked tab is handed to it and the screen closes`() {
        val name = "com.example.HostActivity"
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app.packageName, name))
        host(name)
        val activity = open()
        val next: Intent = shadowOf(activity).nextStartedActivity
        assertEquals(name, next.component?.className)
        assertEquals(FleetConfigsPage.About.id, next.getStringExtra(FleetConfigsActivity.EXTRA_PAGE))
        assertTrue(activity.isFinishing)
    }

    @Test fun `with no window kept, or one that is gone, the screen is drawn itself`() {
        for (name in listOf(null, "com.example.Gone")) {
            host(name)
            val activity = open()
            assertNull(shadowOf(activity).nextStartedActivity)
            assertFalse(activity.isFinishing)
        }
    }
}
