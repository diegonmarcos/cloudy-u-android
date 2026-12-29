package com.diegonmarcos.superapp.fleetconfigs

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2030 The per-store refresh hook: only the registered store runs, and its failure is reported, not thrown. */
class FleetStoreRefreshTest {
    @After fun reset() = FleetStoreRefresh.clearForTest()

    @Test fun only_the_registered_store_is_refreshed() {
        var runs = 0
        FleetStoreRefresh.register("feeds") { runs++; "12 items" }
        assertTrue(FleetStoreRefresh.has("feeds"))
        assertFalse(FleetStoreRefresh.has("tiles"))
        assertNull(FleetStoreRefresh.run("tiles"))
        assertEquals("12 items", FleetStoreRefresh.run("feeds"))
        assertEquals(1, runs)
    }

    @Test fun a_failing_hook_is_said_plainly() {
        FleetStoreRefresh.register("feeds") { error("offline") }
        assertEquals("refresh failed: IllegalStateException: offline", FleetStoreRefresh.run("feeds"))
    }
}
