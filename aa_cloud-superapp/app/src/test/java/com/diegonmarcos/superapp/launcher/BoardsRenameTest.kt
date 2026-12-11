package com.diegonmarcos.superapp.launcher

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Boards > ME (was My-PM). #2090 (owner order 2026-12-11): the three cards this test pinned (MyBuro/MyFin, MyHealth, MyTrips with
 * their retired ids) were removed from the board; they are recorded verbatim in test/data/me-board-removed-2090.json and the
 * board is the four Trackers tables (MeBoard2090Test).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BoardsRenameTest {
    private fun myPm(): JSONArray {
        val root = JSONObject(File("../build.json").readText())
        val secs = root.getJSONObject("ui").getJSONArray("sections")
        for (i in 0 until secs.length()) secs.getJSONObject(i).let { if (it.optString("id") == "boards") return it.getJSONArray("stack_my-pm") }
        throw AssertionError("no boards section")
    }

    @Test fun `the three cards are removed and recorded`() {
        assertEquals(listOf("board_me_trackers"), (0 until myPm().length()).map { myPm().getJSONObject(it).getString("kind") })
        val rec = JSONObject(File("../test/data/me-board-removed-2090.json").readText()).getJSONArray("removed_panels")
        val gone = (0 until rec.length()).map { rec.getJSONObject(it).let { c -> c.getString("title") to c.getString("anchor") } }
        assertEquals(listOf("MyBuro/MyFin" to "myburo/myfin", "MyHealth" to "myhealth", "MyTrips" to "mytrips"), gone)
    }
}
