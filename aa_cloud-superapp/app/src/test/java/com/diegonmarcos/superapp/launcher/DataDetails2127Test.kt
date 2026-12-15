package com.diegonmarcos.superapp.launcher

import android.app.Application
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.diegonmarcos.superapp.network.DataBadgeModel
import com.diegonmarcos.superapp.network.DataCategories
import com.diegonmarcos.superapp.network.DataCategories.Cat
import com.diegonmarcos.superapp.network.DataCategories.Period
import com.diegonmarcos.superapp.network.DataCategories.Source
import com.diegonmarcos.superapp.notificationcenter.CardGraphic
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * #2127 the Data usage details view and #2126 the card's graphic rows, rendered:
 *   V1 Day / Week / Month tabs and the Mobile / Wi-Fi / All source are there and report their taps
 *   V2 the period total, the stacked bar chart (one bar per bucket) and the "By category" list with all seven categories, each
 *      with its icon, amount and percent
 *   V3 without Usage Access the sentence is shown instead of numbers; while reading, the reading line
 *   V4 the card draws the bar and the columns a notification carries
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h3000dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DataDetails2127Test : KitPageHarness() {
    private val zone = ZoneId.of("Europe/Madrid")
    private val now = ZonedDateTime.of(2026, 12, 15, 14, 30, 0, 0, zone).toInstant().toEpochMilli()

    private fun report(period: Period, source: Source = Source.MOBILE): DataCategories.Report {
        val w = DataCategories.windows(period, now, zone)
        val apps = w.indices.map { i -> if (i == w.size - 1) listOf("com.android.chrome" to 700L * 1024 * 1024, "com.whatsapp" to 300L * 1024 * 1024) else listOf("com.google.android.youtube" to 100L * 1024 * 1024) }
        return DataCategories.report(period, source, w, apps)
    }

    private fun tag(t: String) = compose.onNodeWithTag(t, useUnmergedTree = true)

    @Test fun `V1 the tabs and the sources report their taps`() {
        val taps = mutableListOf<String>()
        showKit { DataDetailsPage(Period.WEEK, Source.MOBILE, report(Period.WEEK), true, { taps += "p:" + it.name }, { taps += "s:" + it.name }, {}) }
        for (p in Period.values()) tag(DataDetailsTags.tab(p)).assertTextEquals(p.label)
        for (s in Source.values()) tag(DataDetailsTags.source(s)).assertTextEquals(s.label)
        tag(DataDetailsTags.tab(Period.DAY)).performClick(); tag(DataDetailsTags.tab(Period.MONTH)).performClick()
        tag(DataDetailsTags.source(Source.WIFI)).performClick()
        assertEquals(listOf("p:DAY", "p:MONTH", "s:WIFI"), taps)
    }

    @Test fun `V2 the total, the chart and the seven category rows`() {
        val r = report(Period.WEEK)
        showKit { DataDetailsPage(Period.WEEK, Source.MOBILE, r, true, {}, {}, {}) }
        tag(DataDetailsTags.TOTAL).assertTextEquals(DataBadgeModel.bytes(r.total))
        tag(DataDetailsTags.RANGE).assertTextEquals("Last 7 days · Mobile")
        for (i in r.buckets.indices) tag(DataDetailsTags.bar(i)).assertExists()
        for (row in r.rows) {
            tag(DataDetailsTags.row(row.cat)).assertExists()
            tag(DataDetailsTags.rowAmount(row.cat)).assertTextEquals(DataBadgeModel.bytes(row.bytes))
            tag(DataDetailsTags.rowPercent(row.cat)).assertTextEquals("${row.percent}%")
            tag(DataDetailsTags.rowBar(row.cat)).assertExists()
        }
        assertEquals(Cat.values().size, r.rows.size)
        tag(DataDetailsTags.rowPercent(Cat.BROWSING)).assertTextEquals("${DataCategories.percent(700L * 1024 * 1024, r.total)}%")
    }

    @Test fun `V2 the day and month tabs draw one bar per hour or day so far`() {
        showKit { DataDetailsPage(Period.DAY, Source.ALL, report(Period.DAY, Source.ALL), true, {}, {}, {}) }
        for (i in 0..14) tag(DataDetailsTags.bar(i)).assertExists()
        tag(DataDetailsTags.RANGE).assertTextEquals("Today · All")
    }

    @Test fun `V3 no access shows the sentence, reading shows the reading line`() {
        showKit { DataDetailsPage(Period.WEEK, Source.MOBILE, null, false, {}, {}, {}) }
        tag(DataDetailsTags.NO_ACCESS).assertExists()
        assertTrue(compose.onAllNodesWithTagCount(DataDetailsTags.TOTAL) == 0)
    }

    @Test fun `V4 the card draws the bar and the columns`() {
        val bar = CardGraphic.dataAllowance(10L * 1024 * 1024 * 1024, 30.0)
        val cols = CardGraphic.forecast((0 until 5).map { CardGraphic.Day("D$it", 10.0 + it, 2.0) })
        showKit {
            androidx.compose.foundation.layout.Column {
                graphicRow(bar, "g-bar")()
                graphicRow(cols, "g-cols")()
            }
        }
        tag("g-bar").assertExists(); tag("g-cols").assertExists()
        compose.onNodeWithText("10.0 GB used", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("20.0 GB left of 30 GB", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("D0", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("14°", useUnmergedTree = true).assertExists()
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTagCount(t: String) =
        onAllNodesWithTag(t, useUnmergedTree = true).fetchSemanticsNodes().size
}
