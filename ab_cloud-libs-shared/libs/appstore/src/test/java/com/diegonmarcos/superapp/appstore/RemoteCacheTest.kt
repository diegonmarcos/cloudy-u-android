package com.diegonmarcos.superapp.appstore

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** #2141 The persistent cache of every remote view: survives a restart, moves its time on a 304, is bounded, and a corrupt file is a miss. */
class RemoteCacheTest {
    private lateinit var dir: File

    @Before fun setUp() { RemoteCache.detach(); dir = Files.createTempDirectory("remote-cache").toFile(); RemoteCache.init(dir); RemoteCache.maxEntries = 400; RemoteCache.maxBytes = 12L * 1024 * 1024 }
    @After fun tearDown() { RemoteCache.detach(); dir.deleteRecursively(); RemoteCache.maxEntries = 400; RemoteCache.maxBytes = 12L * 1024 * 1024 }

    @Test fun anAnswerSurvivesARestartWithItsEtagAndFetchTime() {
        RemoteCache.put("https://api/x", "\"abc\"", """{"a":1}""", 1_000)
        RemoteCache.detach(); RemoteCache.init(dir)   // a new process: memory is empty, the disk is not
        val e = RemoteCache.get("https://api/x")!!
        assertEquals("\"abc\"", e.etag); assertEquals(1_000L, e.fetchedAt); assertEquals("""{"a":1}""", e.body)
    }

    @Test fun aNotModifiedMovesTheTimeAndKeepsTheBody() {
        RemoteCache.put("k", "e1", "body", 100)
        RemoteCache.touch("k", 900)
        val e = RemoteCache.get("k")!!
        assertEquals(900L, e.fetchedAt); assertEquals("body", e.body); assertEquals("e1", e.etag)
    }

    @Test fun anAnswerWithoutAnEtagIsStillKeptForTheOfflineView() {
        RemoteCache.put("k", null, "b", 5)
        assertNull(RemoteCache.get("k")!!.etag)
    }

    @Test fun theNumberOfEntriesIsBoundedAndTheOldestFetchGoesFirst() {
        RemoteCache.maxEntries = 5
        for (i in 1..9) RemoteCache.put("k$i", null, "b$i", i * 10L)
        val (n, _) = RemoteCache.stats()
        assertEquals(5, n)
        RemoteCache.detach(); RemoteCache.init(dir)
        assertNull("the oldest fetch was evicted", RemoteCache.get("k1"))
        assertNotNull("the newest is kept", RemoteCache.get("k9"))
    }

    @Test fun theBytesOnDiskAreBounded() {
        RemoteCache.maxBytes = 3_000
        for (i in 1..10) RemoteCache.put("k$i", null, "x".repeat(900), i * 10L)
        assertTrue(RemoteCache.stats().second <= 3_000)
        assertTrue(RemoteCache.stats().first < 10)
    }

    @Test fun aBodyOverTheEntryLimitIsNotKept() {
        RemoteCache.maxEntryBytes = 100
        try {
            RemoteCache.put("big", null, "x".repeat(500), 1)
            assertNull(RemoteCache.get("big"))
        } finally { RemoteCache.maxEntryBytes = 2L * 1024 * 1024 }
    }

    @Test fun aCorruptFileIsAMissNotACrash() {
        RemoteCache.put("k", null, "b", 1)
        RemoteCache.detach()
        dir.listFiles()!!.forEach { it.writeText("{not json") }
        RemoteCache.init(dir)
        assertNull(RemoteCache.get("k"))
    }

    @Test fun withoutADirectoryItIsAnInMemoryCache() {
        RemoteCache.detach()
        RemoteCache.put("m", "e", "b", 7)
        assertEquals("b", RemoteCache.get("m")!!.body)
    }
}
