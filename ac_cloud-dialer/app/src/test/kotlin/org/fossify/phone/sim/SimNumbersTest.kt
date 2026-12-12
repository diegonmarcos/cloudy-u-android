package org.fossify.phone.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2102 the line number per SIM: getPhoneNumber on API 33+ with READ_PHONE_NUMBERS, then getLine1Number, then the SubscriptionInfo number. */
class SimNumbersTest {
    private fun r(sdk: Int, numbers: Boolean, state: Boolean, m: String?, l: String?, i: String?, calls: MutableList<String> = mutableListOf()) =
        SimNumbers.resolve(sdk, numbers, state, { calls += "m"; m }, { calls += "l"; l }, { calls += "i"; i })

    @Test fun permissionGrantedOnApi33ReadsGetPhoneNumberFirst() {
        val calls = mutableListOf<String>()
        assertEquals("+94771234567", r(33, true, true, "+94771234567", "0771111111", "0772222222", calls))
        assertEquals(listOf("m"), calls)
    }

    @Test fun fallsBackToLine1ThenTheSubscriptionNumber() {
        assertEquals("0771111111", r(34, true, true, "", "0771111111", "0772222222"))
        assertEquals("0772222222", r(34, true, true, null, " ", "0772222222"))
        assertNull(r(34, true, true, null, null, null))
    }

    @Test fun withoutTheNumbersGrantGetPhoneNumberIsNeverCalled() {
        val calls = mutableListOf<String>()
        assertEquals("0771111111", r(34, false, true, "+94000", "0771111111", "x", calls))
        assertTrue("m" !in calls)
        val none = mutableListOf<String>()
        assertEquals("0772222222", r(34, false, false, "+94000", "0771111111", "0772222222", none))
        assertEquals(listOf("i"), none)
    }

    @Test fun beforeApi33TheManagerCallIsSkipped() {
        val calls = mutableListOf<String>()
        assertEquals("0771111111", r(32, true, true, "+94000", "0771111111", null, calls))
        assertTrue("m" !in calls)
    }

    @Test fun aSourceThatThrowsFallsThrough() {
        assertEquals("0772222222", SimNumbers.resolve(34, true, true, { error("no") }, { null }, { "0772222222" }))
    }

    @Test fun naLinesLinkToTheirPermsRow() {
        assertEquals("phone_numbers", SimPermsLink.target("n/a (needs Phone numbers permission or carrier privileges)"))
        assertEquals("phone_state", SimPermsLink.target("n/a (needs Phone state)"))
        assertEquals("fine_location", SimPermsLink.target("n/a (needs the Location permission, Android hides cell info without it)"))
        assertEquals("phone_state", SimPermsLink.target("n/a (needs the Phone state permission)"))
        assertNull(SimPermsLink.target("n/a (needs carrier privileges)"))
        assertNull(SimPermsLink.target("Granted"))
    }
}
