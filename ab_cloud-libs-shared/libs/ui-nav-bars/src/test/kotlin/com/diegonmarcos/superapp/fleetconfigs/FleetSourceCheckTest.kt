package com.diegonmarcos.superapp.fleetconfigs

import java.net.SocketTimeoutException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Settings > Source's reading: one variant at a time, and only a 404 makes one "Unavailable". */
@RunWith(RobolectricTestRunner::class)
class FleetSourceCheckTest {
    private val c3 = UpdateDecl("o/r", "latest", mapOf("arm64-v8a" to "Cloud-C3.apk"), "ac_cloud-c3", webSlug = "cloud-c3")
    private val arm = FleetBuildOption(FleetBuildKind.BinApk, FleetArch.Arm)
    private val js = FleetBuildOption(FleetBuildKind.HtmlJs, null)

    private fun check(probe: (String) -> FleetReply) = runBlocking { checkBuilds(c3, "1.0", 5L) { probe(it) } }

    private fun states(r: FleetChecked) = FleetBuildOption.ALL.map { rowState(r.seen[it], it in r.failed, "x", false, false) }.toSet()

    @Test fun `mutant - a timeout marks no row Unavailable`() {
        val r = check { throw SocketTimeoutException("timeout") }
        assertEquals(setOf("Could not check"), states(r))
        assertEquals("timeout", r.failed[arm])
        assertEquals(setOf("Could not check"), states(check { FleetReply(503) }))
        assertEquals(setOf("Unavailable"), states(check { FleetReply(404) }))
    }

    @Test fun `each variant is read from its own sidecars, retried once`() {
        var first = true
        val r = check { url ->
            when {
                url.endsWith("/Cloud-C3.apk.source") && first -> { first = false; throw SocketTimeoutException("timeout") }
                url.endsWith("/Cloud-C3.apk.source") -> FleetReply(200, "a".repeat(40), "Thu, 31 Dec 2026 06:20:17 GMT")
                url.endsWith("/Cloud-C3.html.zip.sha256") -> FleetReply(200)
                url.endsWith("/Cloud-C3-x86_64.apk.source") -> throw SocketTimeoutException("timeout")
                else -> FleetReply(404)
            }
        }
        val apk = r.seen.getValue(arm).published!!
        assertEquals("2026-12-31" to "a".repeat(40), apk.date to apk.sha)
        assertEquals("https://github.com/o/r/releases/download/latest/Cloud-C3.apk", apk.url)
        assertEquals(false, r.seen.getValue(js).published!!.sidecar)
        assertNull(r.seen.getValue(FleetBuildOption(FleetBuildKind.HtmlWasm, null)).published)
        assertEquals(setOf("Bin-Apk X86"), r.failed.keys.map { it.label }.toSet())
        assertEquals(r.seen, seenOf(storeSeen(r.seen)))
    }

    @Test fun `a live page makes a web row available and the age reads in words`() {
        assertEquals("Available", rowState(null, true, "x", false, true))
        assertEquals("https://diegonmarcos.github.io/cloud-web/apps/cloud-c3/", livePage(c3))
        assertEquals("3 h ago", ageLabel(3 * 3_600_000L + 5))
    }
}
