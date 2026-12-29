package com.diegonmarcos.watchtower

import androidx.compose.ui.graphics.Color
import com.diegonmarcos.fleet.platform.FleetResources
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

/** #2463 field parity of the Kotlin Multiplatform port: the same declaration in, the same blocks and texts out as the Android-only screen drew. */
class WatchtowerParityTest {
    private val declared = File("src/main/res/values/strings.xml").let { f ->
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).getElementsByTagName("string")
        (0 until nodes.length).map { nodes.item(it) as Element }.associate { it.getAttribute("name") to it.textContent.replace("\\'", "'") }
    }
    private val drawn = mutableSetOf<String>()
    private val res = object : FleetResources {
        override fun string(name: String): String? = declared[name].also { drawn += name }
        override fun color(name: String): Color? = null
    }

    @Test fun appConfigCarriesTheWholeAnalyticsBlock() {
        val block = Json.parseToJsonElement(File("../build.json").readText()).jsonObject.getValue("analytics")
        assertEquals(block, Json.parseToJsonElement(AppConfig.ANALYTICS_JSON))
        assertEquals(
            Config(listOf(RepoRef("o", "r", "r"), RepoRef("o", "s", "S")), windowRuns = 30, cacheMinutes = 15),
            parseConfig("""{"repos":[{"owner":"o","repo":"r"},{"owner":"o","repo":"s","label":"S"}]}"""),
        )
    }

    private val body = """{"workflow_runs":[
        {"id":4,"name":"Ship","event":"push","head_branch":"main","head_sha":"b","conclusion":"success","status":"completed","created_at":"2026-01-01T00:00:00Z"},
        {"id":3,"name":"Ship","event":"push","head_branch":"main","head_sha":"a","conclusion":"failure","status":"completed","created_at":"2025-12-31T00:00:00Z"},
        {"id":2,"name":"Lint","event":"schedule","head_sha":"a","conclusion":"failure","status":"completed","created_at":"2025-12-31T00:00:00Z"},
        {"id":1,"name":"Lint","event":"schedule","head_sha":"a","conclusion":null,"status":"in_progress","created_at":"2025-12-31T00:00:00Z"}]}"""

    @Test fun everyBlockAndTextOfTheScreenIsStillDrawn() {
        val runs = parseRuns(body)
        assertEquals(listOf(false, true, false, false), runs.map { it.superseded })
        assertEquals("", runs.last().conclusion)
        val now = runs.first().tsMillis + 7_200_000
        val a = RepoRef("o", "r", "R")
        val b = RepoRef("o", "s", "S")
        val items = render(res, listOf(a to Fetched(runs, Status.OK, stale = true), b to Fetched(emptyList(), Status.RATE_LIMITED, false)), now)
        val line = "4 runs  ·  50% green  ·  1 failed  ·  last green 2h ago  ·  1 superseded"
        assertEquals(
            listOf(
                WtItem.Caption("Showing the last cached counts — the live fetch failed."),
                WtItem.Header("Fleet"),
                WtItem.StatRow(null, line),
                WtItem.StatRow("R  ·  o/r", line),
                WtItem.StatLine("S  ·  o/s", "Rate limited — GitHub's anonymous 60 requests/hour quota is spent. Retry in a few minutes."),
                WtItem.Header("By workflow · worst first"),
                WtItem.StatLine("Lint", "0/1 green", bad = true),
                WtItem.StatLine("Ship", "1/1 green"),
                WtItem.Refresh,
            ),
            items,
        )
        for (s in listOf(Status.UNREACHABLE, Status.OK)) render(res, listOf(a to Fetched(emptyList(), s, false)), now)
        render(res, listOf(a to Fetched(listOf(Run("W", "", "queued", 0L)), Status.OK, false)), now)
        // The header, the subtitle, the loading line and the refresh button are drawn by the composable itself.
        assertEquals(declared.keys - setOf("app_name", "screen_subtitle", "loading", "refresh"), drawn)
    }
}
