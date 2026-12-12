package com.diegonmarcos.superapp.perms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2104 the in-context grant request: ask once, retry once, never loop, never ask when the call was not refused. */
class GrantRetryTest {
    @Test fun refusedThenHeldRunsTheCallAgain() {
        var calls = 0; var asks = 0
        val r = GrantRetry.ensureWith("p:g", { calls++; if (calls == 1) "no grant" else "ok" }, { it == "no grant" }, { asks++; true }, mutableSetOf())
        assertEquals("ok", r); assertEquals(2, calls); assertEquals(1, asks)
    }

    @Test fun anAnsweredCallNeverAsks() {
        var asks = 0
        assertEquals("ok", GrantRetry.ensureWith("p:g", { "ok" }, { it == "no grant" }, { asks++; true }, mutableSetOf()))
        assertEquals(0, asks)
    }

    @Test fun theSameGrantIsAskedOncePerProcess() {
        var asks = 0; val seen = mutableSetOf<String>()
        repeat(3) { GrantRetry.ensureWith("p:g", { "no grant" }, { true }, { asks++; false }, seen) }
        assertEquals(1, asks)
    }

    @Test fun aDeniedAskLeavesTheFirstAnswer() {
        assertEquals("no grant", GrantRetry.ensureWith("p:g", { "no grant" }, { true }, { false }, mutableSetOf()))
    }

    @Test fun onlyNoGrantIsARefusalToAskFor() {
        assertTrue(GrantRetry.isNoGrant("no grant for com.x")); assertFalse(GrantRetry.isNoGrant("bad key")); assertFalse(GrantRetry.isNoGrant(null))
    }
}
