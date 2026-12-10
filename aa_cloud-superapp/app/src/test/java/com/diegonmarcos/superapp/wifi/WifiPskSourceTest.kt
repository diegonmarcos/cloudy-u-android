package com.diegonmarcos.superapp.wifi

import com.diegonmarcos.superapp.configs.WifiPskSource
import com.diegonmarcos.superapp.fleetendpoints.AppCredentialsContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2074 where the Link share block's password comes from: the `wifi.psk.<ssid>` App credential, granted to the SuperApp by default. Fake values only. */
class WifiPskSourceTest {
    @Test fun `the id is wifi psk plus the slugged ssid and is a catalogued credential`() {
        assertEquals("wifi.psk.My_Fake_Net", WifiPskSource.id("My Fake Net"))
        val e = AppCredentialsContract.entry(WifiPskSource.id("My Fake Net"))
        assertNotNull(e); assertTrue(e!!.secret); assertEquals(listOf(AppCredentialsContract.PKG_SUPERAPP), e.packages)
        assertTrue(AppCredentialsContract.defaultGrants(AppCredentialsContract.PKG_SUPERAPP).contains("cred.wifi.psk.*"))
        assertFalse(AppCredentialsContract.defaultGrants(AppCredentialsContract.PKG_DRIVE).contains("cred.wifi.psk.*"))
    }

    @Test fun `a filed value is shown with its source, an absent one with the reason and where to file it`() {
        val got = WifiPskSource.of("FakeNet", AppCredentialsContract.Credential("wifi.psk.FakeNet", "fake-pass", "from Cloud Account"))
        assertTrue(got.present); assertEquals("fake-pass", got.value); assertTrue(got.source.contains("Cloud Account")); assertFalse(got.toString().contains("fake-pass"))
        val none = WifiPskSource.of("FakeNet", AppCredentialsContract.Credential("wifi.psk.FakeNet", "", AppCredentialsContract.missing("Wi-Fi password for FakeNet")))
        assertFalse(none.present); assertTrue(none.reason.contains("not set")); assertEquals("Cloud Account > App credentials > wifi.psk.FakeNet", none.fileAs)
    }
}
