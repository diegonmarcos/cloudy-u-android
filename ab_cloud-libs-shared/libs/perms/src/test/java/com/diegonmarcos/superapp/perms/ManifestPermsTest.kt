package com.diegonmarcos.superapp.perms

import android.content.pm.PermissionInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2104 manifest parity rows: protection level, real state, action and reason for every kind of merged-manifest permission. */
class ManifestPermsTest {
    private val normal = PermissionInfo.PROTECTION_NORMAL
    private val dangerous = PermissionInfo.PROTECTION_DANGEROUS
    private val signature = PermissionInfo.PROTECTION_SIGNATURE

    @Test fun normalIsGrantedAtInstallWithNoAction() {
        val i = ManifestPerms.item("android.permission.INTERNET", "Internet", "why", normal, granted = true)
        assertEquals(PermItemKind.INSTALL, i.kind); assertEquals(PermState.GRANTED, i.state); assertNull(i.action)
        assertTrue(i.detail.startsWith("normal")); assertTrue("granted at install" in i.detail); assertEquals("why", i.reason)
    }

    @Test fun dangerousMissingHasAGrantAction() {
        val i = ManifestPerms.item("android.permission.CALL_PHONE", "Call phone", "why", dangerous, granted = false)
        assertEquals(PermItemKind.RUNTIME, i.kind); assertEquals(PermState.DENIED, i.state); assertEquals(PermAction.GRANT, i.action)
        assertEquals("android.permission.CALL_PHONE", i.permission); assertTrue(i.missing)
    }

    @Test fun dangerousGrantedHasNoAction() {
        val i = ManifestPerms.item("android.permission.CALL_PHONE", "Call phone", "why", dangerous, granted = true)
        assertEquals(PermState.GRANTED, i.state); assertNull(i.action)
    }

    @Test fun signatureShowsItsLevelAndWhyItIsNotHeld() {
        val i = ManifestPerms.item("com.x.permission.Y", "Y", "why", signature, granted = false)
        assertEquals(PermItemKind.INSTALL, i.kind); assertEquals(PermState.DENIED, i.state); assertNull(i.action)
        assertTrue(i.detail.startsWith("signature")); assertTrue("signed with the key" in i.detail)
    }

    @Test fun undefinedHereIsNotApplicableWithItsReason() {
        val i = ManifestPerms.item("android.permission.NEW_ONE", "New one", "why", -1, granted = false)
        assertEquals(PermState.NOT_APPLICABLE, i.state); assertNotNull(i.detail); assertTrue("not defined" in i.detail)
    }

    @Test fun levelWords() {
        assertEquals("normal", ManifestPerms.level(normal)); assertEquals("dangerous (runtime)", ManifestPerms.level(dangerous))
        assertEquals("signature", ManifestPerms.level(signature))
        assertEquals("signature|privileged", ManifestPerms.level(signature or PermissionInfo.PROTECTION_FLAG_PRIVILEGED))
        assertEquals("internal", ManifestPerms.level(PermissionInfo.PROTECTION_INTERNAL))
    }
}
