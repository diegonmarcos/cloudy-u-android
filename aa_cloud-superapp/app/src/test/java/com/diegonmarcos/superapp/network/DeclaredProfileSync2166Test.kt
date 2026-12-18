package com.diegonmarcos.superapp.network

import android.app.Application
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2166 a changed declared mesh profile reaches the phone by itself: which profile is rewritten, which is re-activated, which phone's block is read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DeclaredProfileSync2166Test {
    private val hub = "Bnyf83VpvGY4BjcjQEXgutNEzx9OXMltHIcKNh7cKkc="
    private val lost = "vV/phXUwnCjxACQ5Df11Uw47BzJaK4r85jPYMu2HmDc="

    private fun conf(address: String, vararg peers: Pair<String, String>) = buildString {
        appendLine("# wg-v4-split"); appendLine("[Interface]"); appendLine("PrivateKey = <PROVIDED_BY_DEVICE>")
        appendLine("Address = $address"); appendLine("DNS = 10.0.0.1, 10.1.0.1")
        peers.forEach { (k, ips) -> appendLine(); appendLine("[Peer]"); appendLine("PublicKey = $k"); appendLine("Endpoint = 129.151.228.66:51821"); appendLine("AllowedIPs = $ips") }
    }

    private val a37 = "10.0.0.10/24, 10.1.0.12/24, fd0c:1d00::10/64, fd0c:1d01::12/64"
    private val s21 = "10.0.0.9/24, 10.1.0.9/24, fd0c:1d00::9/64, fd0c:1d01::9/64"
    private val oneHop = "10.0.0.0/24, fd0c:1d00::/64, 10.1.0.0/24, fd0c:1d01::/64"

    private fun declared(): String = JSONObject().put("profiles", JSONObject()
        .put("samsung-s21plus", JSONObject().put("v4-split", JSONObject().put("config_text", conf(s21, hub to oneHop))))
        .put("samsung-a37", JSONObject()
            .put("v4-split", JSONObject().put("name", "wg-v4-split").put("config_text", conf(a37, hub to oneHop)))
            .put("v4-full", JSONObject().put("name", "wg-v4-full").put("config_text", conf(a37, hub to "0.0.0.0/0"))))).toString()

    private val old = conf(a37, lost to "10.0.0.0/24, fd0c:1d00::/64", hub to "10.1.0.0/24, fd0c:1d01::/64").replace("<PROVIDED_BY_DEVICE>", "SECRETSECRETSECRETSECRETSECRETSECRETSECRET=")

    @Test fun `a two-peer stored profile is replaced by the declared single peer and re-activated`() {
        val p = DeclaredProfileSync.plan(declared(), a37, mapOf("config-v4-split" to old), "config-v4-split", "config-v4-split", setOf(lost, hub))
        assertEquals("samsung-a37", p.device)
        assertEquals(listOf("config-v4-split"), p.changed)
        assertEquals("config-v4-split", p.reactivate)
        assertEquals(setOf(hub), DeclaredProfileSync.peerKeysOf(p.profiles.getValue("config-v4-split")))
        assertFalse("the key never lands in the stored text", p.profiles.getValue("config-v4-split").contains("SECRET"))
    }

    @Test fun `a phone that already matches is left alone`() {
        val stored = mapOf("config-v4-split" to WireGuardPrefs.stripPrivateKey(conf(a37, hub to oneHop)))
        val p = DeclaredProfileSync.plan(declared(), a37, stored, "config-v4-split", "config-v4-split", setOf(hub))
        assertTrue(p.changed.isEmpty()); assertNull(p.reactivate)
    }

    @Test fun `stored text right but the live tunnel still holds the old peers re-activates`() {
        val stored = mapOf("config-v4-split" to WireGuardPrefs.stripPrivateKey(conf(a37, hub to oneHop)))
        val p = DeclaredProfileSync.plan(declared(), a37, stored, "config-v4-split", "config-v4-split", setOf(lost, hub))
        assertTrue(p.changed.isEmpty()); assertEquals("config-v4-split", p.reactivate)
    }

    @Test fun `no stored set at all, the tunnel that is up names the profile`() {
        val p = DeclaredProfileSync.plan(declared(), a37, emptyMap(), "", "config-v4-split", setOf(lost, hub))
        assertEquals(listOf("config-v4-split"), p.changed); assertEquals("config-v4-split", p.reactivate)
        assertEquals(setOf("config-v4-split"), p.profiles.keys)
    }

    @Test fun `a non-active profile is rewritten but not activated`() {
        val p = DeclaredProfileSync.plan(declared(), a37, mapOf("config-v4-split" to old, "config-v4-full" to old), "config-v4-split", "config-v4-split", setOf(hub))
        assertEquals(setOf("config-v4-split", "config-v4-full"), p.changed.toSet())
        assertEquals("config-v4-split", p.reactivate)
    }

    @Test fun `another phone's block is never applied`() {
        val p = DeclaredProfileSync.plan(declared(), s21, mapOf("config-v4-split" to old), "config-v4-split", "config-v4-split", setOf(hub))
        assertEquals("samsung-s21plus", p.device)
        assertTrue(DeclaredProfileSync.addressesOf(p.profiles.getValue("config-v4-split")).contains("10.0.0.9"))
    }

    @Test fun `an address no block carries, or unreadable text, changes nothing`() {
        assertNull(DeclaredProfileSync.plan(declared(), "10.0.0.77/24", mapOf("config-v4-split" to old), "config-v4-split", "x", emptySet()).device)
        val p = DeclaredProfileSync.plan("not json", a37, mapOf("config-v4-split" to old), "config-v4-split", "x", emptySet())
        assertNull(p.device); assertTrue(p.changed.isEmpty()); assertNull(p.reactivate)
    }
}
