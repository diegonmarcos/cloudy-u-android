package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.StoresBoard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2490 the browser's Dagu board: c3-infra-api's `/workflows/dagu` answer in the shape the APK's own Dagu read gives the board. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DaguApiTest {
    @Test fun `every DAG keeps its schedule, state and last run`() {
        val (body, why) = StoresBoard.daguFromApi(
            """{"dags":[{"name":"a","schedule":"*/5 * * * *","status":"succeeded","startedAt":"2026-12-31T00:00:00Z","finishedAt":"2026-12-31T00:01:00Z"},""" +
                """{"name":"b","schedule":"","status":"not_started","startedAt":null,"finishedAt":null},{"name":"c","status":"failed"}]}""",
        )
        assertNull(why)
        val d = StoresBoard.parseDagu(body)!!
        assertEquals(listOf("a", "b", "c"), d.dags.map { it.name })
        assertEquals(listOf("success", "idle", "failed"), d.dags.map { StoresBoard.daguState(it.status) })
        assertEquals("*/5 * * * *", d.dags[0].schedule)
        assertEquals(60_000L, d.dags[0].finishedMs - d.dags[0].startedMs)
        assertEquals(listOf("a", "c"), d.runs.map { it.name })
    }

    @Test fun `an API that could not read Dagu says why, never an empty board`() {
        assertEquals(null to "Dagu API 401", StoresBoard.daguFromApi("""{"dags":[],"error":"Dagu API 401"}"""))
        assertNull(StoresBoard.daguFromApi("<html>sign in</html>").first)
    }
}
