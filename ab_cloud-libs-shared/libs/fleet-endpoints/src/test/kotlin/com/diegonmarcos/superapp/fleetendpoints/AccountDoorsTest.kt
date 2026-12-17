package com.diegonmarcos.superapp.fleetendpoints

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2159 the doors resolve new first, old as the fallback: new only, old only, both (new wins), neither. */
class AccountDoorsTest {
    private fun ask(answers: Map<String, String?>): (String) -> String? = { answers[it] }
    private val ok: (String) -> Boolean = { it.startsWith("ok") }

    @Test fun `new only`() {
        assertEquals("ok-new", AccountDoors.resolve(AccountDoors.AUTHORITIES, ask(mapOf(AccountDoors.NEW_AUTHORITY to "ok-new")), ok))
    }

    @Test fun `old only`() {
        assertEquals("ok-old", AccountDoors.resolve(AccountDoors.AUTHORITIES, ask(mapOf(AccountDoors.OLD_AUTHORITY to "ok-old")), ok))
    }

    @Test fun `both answer and the new one wins`() {
        val both = mapOf(AccountDoors.NEW_AUTHORITY to "ok-new", AccountDoors.OLD_AUTHORITY to "ok-old")
        assertEquals("ok-new", AccountDoors.resolve(AccountDoors.AUTHORITIES, ask(both), ok))
    }

    @Test fun `neither answers`() {
        assertNull(AccountDoors.resolve(AccountDoors.AUTHORITIES, ask(emptyMap()), ok))
    }

    @Test fun `a refusing new door falls back to a usable old one, a refusal survives when old is silent`() {
        val refuseThenOk = mapOf(AccountDoors.NEW_AUTHORITY to "no-grant", AccountDoors.OLD_AUTHORITY to "ok-old")
        assertEquals("ok-old", AccountDoors.resolve(AccountDoors.AUTHORITIES, ask(refuseThenOk), ok))
        assertEquals("no-grant", AccountDoors.resolve(AccountDoors.AUTHORITIES, ask(mapOf(AccountDoors.NEW_AUTHORITY to "no-grant")), ok))
    }

    @Test fun `the names differ so both APKs can be installed`() {
        assertNotEquals(AccountDoors.NEW_AUTHORITY, AccountDoors.OLD_AUTHORITY)
        assertNotEquals(AccountDoors.NEW_AUTOFILL_AUTHORITY, AccountDoors.OLD_AUTOFILL_AUTHORITY)
        assertNotEquals(AccountDoors.NEW_ACTION_MAIL_OAUTH_CODE, AccountDoors.OLD_ACTION_MAIL_OAUTH_CODE)
        assertEquals(AccountDoors.NEW_AUTHORITY, AccountDoors.AUTHORITIES.first())
        assertEquals(FleetEndpointsContract.AUTHORITY, AccountDoors.OLD_AUTHORITY)
        assertTrue(AccountDoors.NEW_AUTHORITY.startsWith(AccountDoors.NEW_PACKAGE))
    }

    @Test fun `a present package or action is asked new first`() {
        assertEquals(AccountDoors.NEW_PACKAGE, AccountDoors.firstPresent(AccountDoors.PACKAGES) { true })
        assertEquals(AccountDoors.OLD_PACKAGE, AccountDoors.firstPresent(AccountDoors.PACKAGES) { it == AccountDoors.OLD_PACKAGE })
        assertNull(AccountDoors.firstPresent(AccountDoors.PACKAGES) { false })
    }
}
