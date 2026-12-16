package com.diegonmarcos.superapp.appstore

import com.diegonmarcos.superapp.updater.Fleet
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** #2141 Releases data is kept on disk with its time; a failed check never replaces a known status. */
class ReleasesCacheTest {
    @Before fun setUp() { RemoteCache.detach(); ReleasesCache.reset() }
    @After fun tearDown() { RemoteCache.detach(); ReleasesCache.reset() }

    @Test fun everyKindOfStatusSurvivesAnEncodeDecodeRound() {
        val m = mapOf(
            "a" to Fleet.State.Installed("1.2.3", 123L, "abcdef012345", 1_000L),
            "b" to Fleet.State.UpdateAvailable("2.0", "ffff00001111", 2_000L, "release"),
            "c" to Fleet.State.UpdateAvailable(null, "aaaa", 5L, "ghcr"),
            "d" to Fleet.State.Missing(3_000L),
            "e" to Fleet.State.Blocked(),
        )
        val r = ReleasesCache.decode(ReleasesCache.encode(m, 777))!!
        assertEquals(777L, r.at)
        val a = r.states["a"] as Fleet.State.Installed
        assertEquals("1.2.3", a.versionName); assertEquals(123L, a.versionCode); assertEquals("abcdef012345", a.sha12); assertEquals(1_000L, a.bytes)
        val b = r.states["b"] as Fleet.State.UpdateAvailable
        assertEquals("2.0", b.versionName); assertEquals("ffff00001111", b.remoteDigest12); assertEquals("release", b.source); assertEquals(2_000L, b.bytes)
        assertNull((r.states["c"] as Fleet.State.UpdateAvailable).versionName)
        assertEquals(3_000L, (r.states["d"] as Fleet.State.Missing).bytes)
        assertTrue(r.states["e"] is Fleet.State.Blocked)
    }

    @Test fun anErrorIsNeverPersisted() {
        val j = ReleasesCache.encode(mapOf("x" to Fleet.State.Error("registry refused"), "y" to Fleet.State.Missing(1)), 1)
        val r = ReleasesCache.decode(j)!!
        assertFalse("x" in r.states); assertTrue("y" in r.states)
    }

    @Test fun aFailedCheckKeepsTheKnownStatus() {
        val known = Fleet.State.Installed("1", 1L, "s", 1L)
        assertTrue(ReleasesCache.keep(known, Fleet.State.Error("offline")))
        assertFalse("with nothing known the error is all there is", ReleasesCache.keep(null, Fleet.State.Error("offline")))
        assertFalse("an error does not protect an error", ReleasesCache.keep(Fleet.State.Error("old"), Fleet.State.Error("new")))
        assertFalse("a real answer always replaces", ReleasesCache.keep(known, Fleet.State.Missing(0)))
    }

    @Test fun recordedStatusesAreRestoredWithTheirFetchTime() {
        ReleasesCache.record("a", Fleet.State.Installed("1", 1L, "s", 1L), 100)
        ReleasesCache.record("b", Fleet.State.Missing(5), 200)
        ReleasesCache.record("c", Fleet.State.Error("x"), 300)   // not recorded
        val r = ReleasesCache.restore()!!
        assertEquals(setOf("a", "b"), r.states.keys)
        assertEquals(200L, r.at)
    }

    @Test fun garbageDecodesToNothing() { assertNull(ReleasesCache.decode("not json")) }
}
