package com.diegonmarcos.superapp.shellclient

import com.diegonmarcos.superapp.shellclient.AdbWifiWrite.Why
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2118 the one writer of adb_wifi_enabled: an implicit 1 only through the owner's gate; an owner's tap and any 0 always. */
class AdbWifiWriteTest {
    @Test fun `a keeper write of 1 with the gate off is refused`() {
        assertFalse(AdbWifiWrite.allowed(on = true, why = Why.KEEPER, gateOn = false))
        assertNull(AdbWifiWrite.command(true, Why.KEEPER, false))
    }

    @Test fun `a keeper write of 1 with the gate on goes through`() {
        assertTrue(AdbWifiWrite.allowed(true, Why.KEEPER, true))
        assertEquals("settings put global adb_wifi_enabled 1", AdbWifiWrite.command(true, Why.KEEPER, true))
    }

    @Test fun `the owner's tap is never blocked by the keep-alive (never simplify)`() {
        assertTrue(AdbWifiWrite.allowed(true, Why.OWNER_TAP, false))
        assertEquals("settings put global adb_wifi_enabled 1", AdbWifiWrite.command(true, Why.OWNER_TAP, false))
    }

    @Test fun `a mode restoring the owner's own captured ON is the owner's state, not a re-arm`() =
        assertTrue(AdbWifiWrite.allowed(true, Why.OWNER_STATE_RESTORE, false))

    @Test fun `turning it off is always allowed (it never raises the trust dialog)`() {
        for (why in Why.values()) for (gate in listOf(true, false)) {
            assertTrue(AdbWifiWrite.allowed(false, why, gate))
            assertEquals("settings put global adb_wifi_enabled 0", AdbWifiWrite.command(false, why, gate))
        }
    }
}
