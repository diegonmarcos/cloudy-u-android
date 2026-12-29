package com.diegonmarcos.fleet.platform

import android.app.Application
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** #2279 the same [FleetDb] contract as the browser's (web/platform FleetDbTest), on the SQLite of [AndroidFleetDb]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AndroidFleetDbTest {
    private fun open(name: String) = AndroidFleetDb(RuntimeEnvironment.getApplication(), name)

    @Test fun contract() = runBlocking { contract(open("contract-test")) }

    @Test fun keepsRowsAcrossOpens() = runBlocking {
        open("reopen-test").put("t", "k", "v")
        assertEquals("v", open("reopen-test").get("t", "k"))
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
        assertEquals(emptyList<Pair<String, String>>(), db.rows("t"))
        assertEquals("other table", db.get("u", "a/1"))
    }
}
