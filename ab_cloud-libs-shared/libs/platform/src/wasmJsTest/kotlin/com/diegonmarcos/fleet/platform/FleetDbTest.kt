package com.diegonmarcos.fleet.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

/** #2279 the one contract of [FleetDb], on the in-memory database and on the browser's IndexedDB (headless Chrome). */
class FleetDbTest {
    @Test fun memory() = runTest { contract(MemoryFleetDb()) }

    @Test fun indexedDb() = runTest { contract(WasmFleetDb("contract-test")) }

    @Test fun indexedDbKeepsRowsAcrossOpens() = runTest {
        WasmFleetDb("reopen-test").put("t", "k", "v")
        assertEquals("v", WasmFleetDb("reopen-test").get("t", "k"))
    }

    private suspend fun contract(db: FleetDb) {
        db.clear("t"); db.clear("u")
        assertNull(db.get("t", "a"))
        db.put("t", mapOf("b/2" to "two", "a/1" to "one \"quoted\" \u00e9", "b/1" to ""))
        db.put("u", "a/1", "other table")
        assertEquals("one \"quoted\" \u00e9", db.get("t", "a/1"))
        assertEquals("", db.get("t", "b/1"))
        assertEquals(listOf("a/1", "b/1", "b/2"), db.rows("t").map { it.first })
        assertEquals(listOf("b/1" to "", "b/2" to "two"), db.rows("t", "b/"))
        db.put("t", "b/2", "again")
        assertEquals("again", db.get("t", "b/2"))
        db.delete("t", "b/2")
        assertNull(db.get("t", "b/2"))
        db.clear("t")
        assertEquals(emptyList(), db.rows("t"))
        assertEquals("other table", db.get("u", "a/1"))
    }
}
