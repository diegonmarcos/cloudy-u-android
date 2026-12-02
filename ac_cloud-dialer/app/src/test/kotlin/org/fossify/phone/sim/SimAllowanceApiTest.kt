package org.fossify.phone.sim

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * #2032 the sim/allowances and sim/allowance-set ops the SuperApp's Data Usage page reads and writes: the plan per SIM from
 * the one store (Configs > SIM's dataAllowance), its bytes, the plan cycle; writes only to a real SIM key and only a size.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SimAllowanceApiTest {
    private fun card(slot: Int, sub: Int?, iccid: String?, embedded: Boolean) = SimCard(
        slot = slot, subscriptionId = sub, carrier = "Op$slot", displayName = null, mcc = null, mnc = null, country = null,
        number = "+34600000000", iccid = iccid, embedded = embedded, roaming = null, defaultData = slot == 0,
        defaultVoice = false, defaultSms = false, networkType = null, signalLevel = null,
    )
    private val cards = listOf(card(0, 3, "8934000011112222", false), card(1, 7, null, true))

    private class Fake(val m: MutableMap<String, MutableMap<String, String>> = mutableMapOf()) : SimAllowanceApi.Store {
        var refuse = false
        override fun load(key: String) = SimManual(m[key].orEmpty())
        override fun save(key: String, id: String, value: String): Boolean {
            if (refuse) return false
            m.getOrPut(key) { mutableMapOf() }[id] = value; return true
        }
    }

    private val utc = ZoneId.of("UTC")
    private val today = LocalDate.of(2026, 12, 2)

    @Test fun `allowances lists every SIM with its plan, bytes and cycle, and nothing secret`() {
        val s = Fake(mutableMapOf("iccid_8934000011112222" to mutableMapOf("dataAllowance" to "20 GB", "renewalDate" to "15"),
            "sub_7" to mutableMapOf("dataAllowance" to "unlimited")))
        val j = SimAllowanceApi.json(cards, s, today, utc)
        val a = j.getJSONArray("sims")
        assertEquals(2, a.length())
        val one = a.getJSONObject(0)
        assertEquals(3, one.getInt("subscriptionId"))
        assertEquals(SimAllowanceApi.opaque("iccid_8934000011112222"), one.getString("key"))
        assertEquals(20L shl 30, one.getLong("allowanceBytes"))
        assertFalse(one.getBoolean("unlimited"))
        assertEquals(LocalDate.of(2026, 11, 15).atStartOfDay(utc).toInstant().toEpochMilli(), one.getLong("cycleStartMs"))
        assertEquals(LocalDate.of(2026, 12, 15).atStartOfDay(utc).toInstant().toEpochMilli(), one.getLong("cycleEndMs"))
        val two = a.getJSONObject(1)
        assertTrue(two.getBoolean("unlimited")); assertTrue(two.isNull("allowanceBytes")); assertTrue(two.getBoolean("embedded"))
        // no number, no ICCID value, no PIN/PUK crosses
        val text = j.toString()
        assertFalse(text.contains("+34600000000")); assertFalse(text.contains("8934000011112222")); assertFalse(text.contains("pin", ignoreCase = true))
    }

    @Test fun `a SIM with no plan reads empty, not zero, and its cycle starts on the 1st`() {
        val one = SimAllowanceApi.json(cards, Fake(), today, utc).getJSONArray("sims").getJSONObject(0)
        assertEquals("", one.getString("allowance")); assertTrue(one.isNull("allowanceBytes")); assertFalse(one.getBoolean("unlimited"))
        assertEquals(LocalDate.of(2026, 12, 1).atStartOfDay(utc).toInstant().toEpochMilli(), one.getLong("cycleStartMs"))
        assertEquals(LocalDate.of(2027, 1, 1).atStartOfDay(utc).toInstant().toEpochMilli(), one.getLong("cycleEndMs"))
    }

    private val k7 = SimAllowanceApi.opaque("sub_7")

    @Test fun `allowance-set writes the one store, only for a real SIM and only a size`() {
        val s = Fake()
        assertTrue(SimAllowanceApi.set(cards, s, k7, "15 GB").getBoolean("ok"))
        assertEquals("15 GB", s.load("sub_7").dataAllowance)
        assertTrue(SimAllowanceApi.set(cards, s, k7, "Unlimited").getBoolean("ok"))
        assertEquals("unlimited", s.load("sub_7").dataAllowance)
        assertTrue(SimAllowanceApi.set(cards, s, k7, "").getBoolean("ok"))
        assertEquals("", s.load("sub_7").dataAllowance)
        // mutations: an unknown key, a non-size and a refusing store are all refused with a reason
        assertEquals("unknown SIM key", SimAllowanceApi.set(cards, s, SimAllowanceApi.opaque("sub_99"), "5 GB").getString("error"))
        assertFalse(SimAllowanceApi.set(cards, s, k7, "lots").getBoolean("ok"))
        s.refuse = true
        assertFalse(SimAllowanceApi.set(cards, s, k7, "5 GB").getBoolean("ok"))
        assertFalse(s.m.containsKey("sub_99"))
    }

    @Test fun `cycle end clamps to the month length`() {
        assertEquals(LocalDate.of(2027, 2, 28), SimAllowanceApi.cycleEnd(LocalDate.of(2027, 1, 31), "31"))
        assertEquals(LocalDate.of(2027, 1, 1), SimAllowanceApi.cycleEnd(LocalDate.of(2026, 12, 1), ""))
    }
}
