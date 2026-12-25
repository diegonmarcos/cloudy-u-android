package com.diegonmarcos.cloudlib.webengine

import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBinder

/** #2359 the IPC refuses an untrusted caller: call() checks the fleet signature permission itself. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebAppsProviderTest {
    private val provider = Robolectric.buildContentProvider(WebAppsProvider::class.java).create().get()

    @After fun reset() = ShadowBinder.reset()

    @Test fun `a caller without the permission is refused, every method`() {
        ShadowBinder.setCallingUid(android.os.Process.myUid() + 1)
        for (m in listOf("status", "measure", "update", "clear_cache", "clear_data"))
            assertThrows(m, SecurityException::class.java) { provider.call(m, "cloud-calc", null) }
    }

    @Test fun `this app reads the status, and clearing needs a named app`() {
        assertTrue(provider.call("status", null, null).getString("json")!!.contains("\"busy\""))
        assertThrows(IllegalArgumentException::class.java) { provider.call("clear_data", "*", null) }
        assertThrows(IllegalArgumentException::class.java) { provider.call("clear_cache", "../x", null) }
    }
}
