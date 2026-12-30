package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.SourceStatus
import com.diegonmarcos.cloudc3.pages.StoresBoard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2496 the Containers page says where each source stands in one line, and keeps the whole error text behind "details". */
class SourceStatus2496Test {
    private val error = "NETWORK: mesh c3-infra-api.mesh: NETWORK Could not reach http://c3-infra-api.mesh/x - UnknownHostException | public: NO_TOKEN No fleet bearer"

    @Test
    fun `a failed source is one short line and keeps every word in its details`() {
        val s = SourceStatus.of(listOf("docker on oci-mail" to "k"), mapOf("k" to StoresBoard.Read("{}", 1_000L, error, source = "mesh"))).single()
        assertEquals("mesh unreachable; public route: no fleet bearer on this phone", s.reason)
        assertEquals(error, s.details)
        val line = s.line(7_201L)
        assertEquals("docker on oci-mail \u00B7 not reached: ${s.reason} \u00B7 data 2h ago via mesh", line)
    }

    @Test
    fun `a reached source says its route and age, an unread one says so`() {
        val (ok, none) = SourceStatus.of(listOf("ship progress" to "a", "deploy log" to "b"), mapOf("a" to StoresBoard.Read("{}", 1_000L, source = "public")))
        assertEquals("ship progress \u00B7 reached via public \u00B7 data just now", ok.line(1L))
        assertTrue(none.line(1L), none.line(1L) == "deploy log \u00B7 reading... \u00B7 no data")
    }
}
