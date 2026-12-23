package com.diegonmarcos.superapp.system

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.io.File

/** #1682 The verify commands run without shell syntax (the broker refuses it): the judging the pipes did is [DeviceTuning.observed]. */
class DeviceTuningMatchTest {
    private val entries = JSONObject(File("../data/device-tuning.json").readText()).getJSONArray("entries")

    private fun entry(id: String): DeviceTuning.Entry {
        val o = (0 until entries.length()).map { entries.getJSONObject(it) }.single { it.getString("id") == id }
        val v = o.getJSONObject("verify")
        return DeviceTuning.Entry(id, id, "", emptyList(), v.getString("cmd"), v.getString("expect"), v.optString("match"))
    }

    private fun says(id: String, output: String) = DeviceTuning.observed(output, entry(id))

    @Test fun theDozeWhitelistCountsTheFleetLines() {
        val all = "system,com.android.shell,2000\nuser,cld.termux,1\nuser,cld.termux.nix,2\n" +
            "user,com.diegonmarcos.superapp,3\nuser,com.diegonmarcos.cloudstore,4\n"
        assertEquals("4", says("fleet_doze_whitelist", all))
        assertEquals("3", says("fleet_doze_whitelist", all.replace("user,cld.termux.nix,2\n", "")))
    }

    @Test fun anActiveStandbyBucketIsOk() {
        for (bucket in listOf("5", "10\n")) assertEquals("ok", says("terminals_standby_active", bucket))
        for (bucket in listOf("20", "45", "Error: unknown command")) assertNotEquals("ok", says("terminals_standby_active", bucket))
    }

    @Test fun theVpnConsentNeedsAllow() {
        assertEquals("ok", says("mesh_engine_vpn_consent", "ACTIVATE_VPN: allow; time=+1d"))
        assertNotEquals("ok", says("mesh_engine_vpn_consent", "No operations."))
    }
}
