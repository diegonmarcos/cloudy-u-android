package com.diegonmarcos.superapp.perms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2104 the vault-grant rows of an app's own Perms page: state, action, reason, and the dataset entry that declares them. */
class VaultGrantsTest {
    private val g = GrantDecl("fleet.bearer", "Fleet bearer", "The public fallback token.")

    @Test fun heldIsGrantedWithNoAction() {
        val i = VaultGrants.item(g, VaultGrants.State.HELD)
        assertEquals("grant:fleet.bearer", i.id); assertEquals(PermState.GRANTED, i.state); assertNull(i.action); assertEquals("The public fallback token.", i.reason)
    }

    @Test fun notHeldIsMissingWithAGrantAction() {
        val i = VaultGrants.item(g, VaultGrants.State.NOT_HELD)
        assertEquals(PermState.DENIED, i.state); assertEquals(PermAction.GRANT, i.action); assertTrue(i.missing); assertTrue("background" in i.detail)
    }

    @Test fun unavailableSaysWhy() {
        val i = VaultGrants.item(g, VaultGrants.State.UNAVAILABLE)
        assertEquals(PermState.NOT_APPLICABLE, i.state); assertNull(i.action); assertTrue("not installed" in i.detail)
    }

    @Test fun datasetEntryCarriesTheGrants() {
        val d = AppPermsDecl.parse("""{"needs":["camera"],"grants":[{"id":"fleet.bearer","label":"Fleet bearer","why":"w"}]}""")
        assertEquals(listOf(GrantDecl("fleet.bearer", "Fleet bearer", "w")), d.grants)
        assertTrue(AppPermsDecl.parse("""{"needs":[]}""").grants.isEmpty())
    }
}
