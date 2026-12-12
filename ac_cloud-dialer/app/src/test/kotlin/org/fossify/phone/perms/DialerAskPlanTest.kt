package org.fossify.phone.perms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2102 Cloud Dialer asks for every permission itself, and every runtime or special permission of its manifest has a request path in its own code. */
class DialerAskPlanTest {
    private val manifest = File("src/main/AndroidManifest.xml").readText()
    private val declared: Set<String> = Regex("<uses-permission\\s+android:name=\"([^\"]+)\"").findAll(manifest)
        .map { it.groupValues[1] }.toSet() + Regex("<uses-permission\\s*[\\r\\n]+\\s*android:name=\"([^\"]+)\"").findAll(manifest).map { it.groupValues[1] }.toSet()

    /** Declared in the manifest and NOT runtime or special (install-time normal, signature, or removed): no request path is possible or needed. */
    private val installTime = setOf(
        "android.permission.ACCESS_NETWORK_STATE", "android.permission.CALL_PRIVILEGED", "android.permission.CHANGE_NETWORK_STATE",
        "android.permission.FOREGROUND_SERVICE", "android.permission.INTERNET", "android.permission.MANAGE_OWN_CALLS",
        "android.permission.MODIFY_AUDIO_SETTINGS", "android.permission.READ_SYNC_SETTINGS", "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION",
        "android.permission.VIBRATE", "android.permission.WAKE_LOCK", "android.telecom.action.CONFIGURE_PHONE_ACCOUNT",
        "android.permission.USE_FINGERPRINT", "android.permission.WRITE_SYNC_SETTINGS",
    )

    @Test fun everyRuntimeOrSpecialManifestPermissionHasARequestPath() {
        assertTrue("manifest not read", declared.size > 20)
        val gated = declared - installTime
        val missing = gated - DialerAskPlan.covered()
        assertTrue("no request path in DialerAskPlan for: $missing (add a step, or list it as install-time with its protection level)", missing.isEmpty())
    }

    @Test fun theDefaultDialerRoleAndTheVaultGrantAreSteps() {
        assertTrue(DialerAskPlan.STEPS.any { it.kind == AskKind.ROLE && it.role == "android.app.role.DIALER" })
        assertTrue(DialerAskPlan.STEPS.any { it.kind == AskKind.VAULT && it.id == "sim_secrets" })
        assertEquals(DialerAskPlan.STEPS.map { it.id }.distinct(), DialerAskPlan.STEPS.map { it.id })
        assertTrue(DialerAskPlan.STEPS.all { it.why.length > 15 })
    }

    @Test fun theSequenceStartsWithThePhoneGrantsAndEndsWithTheVault() {
        assertEquals("phone", DialerAskPlan.STEPS.first().id)
        assertTrue(DialerAskPlan.STEPS.first().permissions.containsAll(listOf("android.permission.READ_PHONE_STATE", "android.permission.READ_PHONE_NUMBERS")))
        assertEquals(AskKind.VAULT, DialerAskPlan.STEPS.last().kind)
        val ids = DialerAskPlan.STEPS.map { it.id }
        assertTrue(ids.indexOf("notifications") < ids.indexOf("default_dialer"))
    }

    @Test fun anUpdateThatAddsAStepAsksOnlyForIt() {
        val all = DialerAskPlan.STEPS.map { it.id }.toSet()
        assertTrue(DialerAskPlan.pending({ false }, all - "location").map { it.id } == listOf("location"))
        assertTrue(DialerAskPlan.pending({ true }, emptySet()).isEmpty())
        assertEquals(all.size, DialerAskPlan.pending({ false }, emptySet()).size)
    }

    @Test fun notificationsAreOnlyAskedFromApi33() {
        val n = DialerAskPlan.STEPS.first { it.id == "notifications" }
        assertTrue(DialerAskPlan.applicable(n, 32).isEmpty())
        assertEquals(1, DialerAskPlan.applicable(n, 33).size)
    }

    @Test fun permanentDenialOffersAppSettings() {
        assertTrue(DialerAskPlan.permanentlyDenied(true, listOf("p"), { false }))
        assertFalse(DialerAskPlan.permanentlyDenied(false, listOf("p"), { false }))
        assertFalse(DialerAskPlan.permanentlyDenied(true, listOf("p"), { true }))
        assertFalse(DialerAskPlan.permanentlyDenied(true, emptyList(), { false }))
    }
}
