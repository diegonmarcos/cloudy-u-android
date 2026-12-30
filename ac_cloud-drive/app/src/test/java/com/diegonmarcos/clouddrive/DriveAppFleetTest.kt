package com.diegonmarcos.clouddrive

import com.diegonmarcos.superapp.fleetconfig.FleetHttpSeam
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The log upload got 401 because this app installed no fleet transport, so the public leg went without the bearer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = DriveApp::class)
class DriveAppFleetTest {
    @Test fun theAppPutsTheFleetTransportBehindTheSeam() {
        assertNotNull(RuntimeEnvironment.getApplication())
        assertNotNull(FleetHttpSeam.transport)
    }
}
