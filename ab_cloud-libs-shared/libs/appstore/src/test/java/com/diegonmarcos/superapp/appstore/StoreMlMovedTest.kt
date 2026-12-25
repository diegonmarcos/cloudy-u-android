package com.diegonmarcos.superapp.appstore

import com.diegonmarcos.superapp.updater.Fleet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2336 Cloud Store lists no ML package: every member of the two ML groups has moved to Cloud SuperIntel, and only those. */
class StoreMlMovedTest {
    private val fleet = listOf("aa_cloud-superapp/data/constellation-fleet.json", "../../../aa_cloud-superapp/data/constellation-fleet.json")
        .map(::File).first { it.isFile }.readText()

    @Test fun theMovedRowsAreTheMlLibsAndNothingElse() {
        val moved = Fleet.movedIds(fleet)
        assertEquals(24, moved.size)
        assertTrue(moved.all { it.startsWith("lib-ml-") })
        val apps = org.json.JSONObject(fleet).getJSONArray("apps")
        val ml = (0 until apps.length()).map { apps.getJSONObject(it).getString("id") }.filter { it.startsWith("lib-ml-") }
        assertTrue("no ML package is left for Store", ml.isNotEmpty() && ml.all { it in moved })
    }

    @Test fun aGroupWithoutMovedToKeepsItsRows() {
        assertEquals(emptySet<String>(), Fleet.movedIds(fleet.replace("\"moved_to\"", "\"was\"")))
    }
}
