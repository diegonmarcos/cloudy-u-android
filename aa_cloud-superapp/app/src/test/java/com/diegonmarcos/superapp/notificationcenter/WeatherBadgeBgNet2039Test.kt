package com.diegonmarcos.superapp.notificationcenter

import com.diegonmarcos.superapp.core.BackgroundNet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2039 (audit #2029 B13) the weather badge's forecast fetch is BackgroundNet job weather-badge: declared (metered allowed, KB per
 * 4 h window), refused with no network before any connection, its bytes counted. The wiring check is proven by planted defects.
 */
class WeatherBadgeBgNet2039Test {
    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "build.json").isFile && File(it, "app").isDirectory }
    private val svc = "app/src/main/java/com/diegonmarcos/superapp/notificationcenter/WeatherBadgeService.kt"

    private fun wiring(src: String, buildJson: String): List<String> {
        val bad = mutableListOf<String>()
        fun need(c: Boolean, what: String) { if (!c) bad += what }
        val fetch = src.substringAfter("private fun fetchToday(").substringBefore("data class ").substringBefore("private fun coords(")
        need("BackgroundNet.http(this, URL(WeatherModel.apiUrl(loc.lat, loc.lon)), JOB_WEATHER_BADGE, userInitiated = false)" in fetch, "the fetch does not open a BackgroundNet run")
        need("openConnection()" !in fetch, "the fetch opens its own connection")
        need("http.input().bufferedReader()" in fetch && "conn.inputStream" !in fetch, "the body is not counted")
        need("http.close()" in fetch && "conn.disconnect()" !in fetch, "the run is not closed (no ledger row)")
        need("const val JOB_WEATHER_BADGE = \"weather-badge\"" in src, "the job id")
        need(Regex(""""id":\s*"weather-badge",\s*"metered":\s*"allowed"""").containsMatchIn(buildJson), "build.json does not declare weather-badge allowed")
        return bad
    }

    @Test fun theFetchGoesThroughBackgroundNet() =
        assertEquals(emptyList<String>(), wiring(File(root, svc).readText(), File(root, "build.json").readText()))

    @Test fun eachPlantedDefectIsCaught() {
        val src = File(root, svc).readText()
        val bj = File(root, "build.json").readText()
        val mutants = listOf(
            "BackgroundNet.http(this, URL(WeatherModel.apiUrl(loc.lat, loc.lon)), JOB_WEATHER_BADGE, userInitiated = false)" to "BackgroundNet.http(this, URL(WeatherModel.apiUrl(loc.lat, loc.lon)), \"other\", userInitiated = false)",
            "http.input().bufferedReader()" to "conn.inputStream.bufferedReader()",
            "http.close()" to "conn.disconnect()",
            "const val JOB_WEATHER_BADGE = \"weather-badge\"" to "const val JOB_WEATHER_BADGE = \"weather\"",
        )
        for ((from, to) in mutants) {
            assertTrue("mutant pattern missing: $from", from in src)
            assertTrue("planted defect survived: $from", wiring(src.replaceFirst(from, to), bj).isNotEmpty())
        }
        val badJson = bj.replaceFirst("\"id\": \"weather-badge\", \"metered\": \"allowed\"", "\"id\": \"weather-badge\", \"metered\": \"never\"")
        assertTrue(badJson != bj)
        assertTrue("planted defect survived: the declaration", wiring(src, badJson).isNotEmpty())
    }

    @Test fun theJobIsDeclaredAllowedAndRefusedWithNoNetwork() {
        val id = WeatherBadgeService.JOB_WEATHER_BADGE
        val job = BackgroundNet.job(id)
        assertNotNull("$id missing from BG_NET_JOBS", job)
        assertEquals(BackgroundNet.Metered.ALLOWED, job!!.metered)
        assertTrue(BackgroundNet.decide(job, id, BackgroundNet.Net.METERED, false, 0, 0).allowed)
        assertFalse(BackgroundNet.decide(job, id, BackgroundNet.Net.NONE, false, 0, 0).allowed)
    }
}
