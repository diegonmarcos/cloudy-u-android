package com.diegonmarcos.superapp.fleetendpoints

import com.diegonmarcos.superapp.fleetendpoints.AppProfileContract as P
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2140 the metadata contract: fingerprint only, the three states, the four drift kinds, the json round trip, and the scoped GitHub entry. */
class AppProfileContractTest {
    private val secret = "tok-SECRET-value-123456"

    @Test fun `fingerprint is a short hash and never contains the value`() {
        val f = P.fingerprint(secret)
        assertEquals(8, f.length)
        assertFalse(secret.contains(f) || f.contains(secret))
        assertEquals("", P.fingerprint("  "))
        assertEquals(f, P.fingerprint("  $secret "))
    }

    @Test fun `states are valid expired missing`() {
        assertEquals(P.State.MISSING, P.state(false, 0, 100))
        assertEquals(P.State.VALID, P.state(true, 0, 100))
        assertEquals(P.State.VALID, P.state(true, 200, 100))
        assertEquals(P.State.EXPIRED, P.state(true, 50, 100))
    }

    @Test fun `drift names missing stale extra and expired`() {
        val vault = mapOf("a" to ("11111111" to 0L), "b" to ("22222222" to 0L), "c" to ("33333333" to 10L), "d" to ("" to 0L))
        val held = mapOf("b" to P.Held("99999999", 1), "c" to P.Held("33333333", 1), "z" to P.Held("55555555", 1))
        val rows = P.drift("app", setOf("a", "b", "c", "d"), vault, held, now = 100).associate { it.id to it.kind }
        assertEquals(P.Drift.MISSING, rows["a"])
        assertEquals(P.Drift.STALE, rows["b"])
        assertEquals(P.Drift.EXPIRED, rows["c"])
        assertEquals(P.Drift.MISSING, rows["d"])
        assertEquals(P.Drift.EXTRA, rows["z"])
        assertTrue(P.drift("app", setOf("a"), mapOf("a" to ("11111111" to 0L)), mapOf("a" to P.Held("11111111", 1)), 100).isEmpty())
    }

    @Test fun `json round trip keeps every field and carries no secret`() {
        val c = P.Cred("git.github_store_token", "GitHub", "token", "read", "api.github.com", "github.com", 1, 2, 3, 4, listOf("com.x"), P.fingerprint(secret), P.State.VALID, "n")
        val p = P.Profile("Name", "n@x", listOf("acc"), listOf("svc"), listOf(c), 9, listOf("git.github_store_token"))
        val json = P.toJson(p)
        assertTrue(P.carriesNone(json, listOf(secret)))
        assertEquals(p, P.parse(json))
        assertEquals(null, P.parse("not json"))
    }

    @Test fun `Store is declared for the scoped token and never for the classic one`() {
        assertEquals(listOf(AppCredentialsContract.PKG_STORE), AppCredentialsContract.entry(P.GITHUB_STORE_ID)!!.packages)
        assertFalse(AppCredentialsContract.PKG_STORE in AppCredentialsContract.entry("git.github_token")!!.packages)
        assertTrue(P.describe("git.github_token").scope.contains("over-scoped"))
        assertTrue(P.describe(P.GITHUB_STORE_ID).scope.contains("read only"))
    }

    @Test fun `every catalogue id has a description with an issuer and an audience`() {
        for (e in AppCredentialsContract.CATALOG) with(P.describe(e.id)) { assertTrue(e.id, issuer.isNotBlank() && audience.isNotBlank() && scope.isNotBlank()) }
    }
}
