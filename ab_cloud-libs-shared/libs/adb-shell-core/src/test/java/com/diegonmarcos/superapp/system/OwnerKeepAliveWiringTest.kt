package com.diegonmarcos.superapp.system

import com.diegonmarcos.superapp.adbdebug.ChannelAutoArm
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * #1833 whichever app owns ADB, its implicit-trigger gate (ChannelAutoArm) reads and writes the keeper switch the fleet clients see
 * (keeper_get / keeper_set). Before, the webserver owner never installed the host switch, so its gate followed an undeclared ON
 * default while the SuperApp showed the keep-alive OFF, and the pairing notification kept coming.
 */
class OwnerKeepAliveWiringTest {
    /** #2118 ONE store: the gate's own. No host switch (a second store, and pointing it at Prefs would read itself); the gate drives
     *  the keeper lifecycle instead, so every flip (owner page, a client's keeper_set, the parent switch) starts or stops the keepers. */
    @Test fun theOwnerWiresOneKeepAliveSwitch() {
        ChannelAutoArm.hostSwitch = { true }
        ChannelAutoArm.hostSet = { _, _ -> }
        ChannelAutoArm.lifecycle = null
        AdbReadinessOwner.wireKeepAlive()
        assertNull("no second store: the gate reads its own", ChannelAutoArm.hostSwitch)
        assertNull("no second store: the gate writes its own", ChannelAutoArm.hostSet)
        assertNotNull("the gate drives the keeper lifecycle", ChannelAutoArm.lifecycle)
    }
}
