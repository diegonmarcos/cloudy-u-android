package com.diegonmarcos.cloudme

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.diegonmarcos.cloudme.money.Csv
import com.diegonmarcos.cloudme.money.MoneyStore
import com.diegonmarcos.cloudme.money.Tx
import com.diegonmarcos.superapp.navbartop2.SecondRowTags
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * #2409 Pers > Trackers > Money, DRAWN: the switch is part of the hero, every field of the #2403 page is still there (its two generated
 * page files are the list), and what has no data says so.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MoneyPage2409Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    private val app get() = RuntimeEnvironment.getApplication()
    private val realFetch = MoneyStore.fetch

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                MoneyStore.fetch = { _, _, _ -> null }
                base.evaluate()
            }
        }
    }).around(compose)

    @After fun restore() { MoneyStore.fetch = realFetch }

    private fun show(page: String = "trk-money") {
        val fetched: suspend (String) -> Result<Unit> = { Result.success(Unit) }
        compose.setContent {
            CompositionLocalProvider(LocalPageFetch provides fetched) {
                CloudKitTheme(KitPalette(Color.Black, Color.DarkGray, Color.White, Color.LightGray, Color.Magenta, Color.Gray, Color.Black)) { SectionScreen("pers", page) }
            }
        }
        compose.waitForIdle()
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun shows(text: String) = assertTrue("'$text' is not on the page", compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    private fun inside(tag: String, text: String) =
        assertTrue("'$text' is not under $tag", compose.onAllNodes(hasText(text, substring = true) and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())

    /** The #2403 page as it was: its generated block files, still in the tree. */
    private fun old(id: String): List<org.json.JSONObject> {
        val a = JSONArray(app.assets.open("pers/trackers-top/trk-money/$id.json").bufferedReader().use { it.readText() })
        return (0 until a.length()).map { a.getJSONObject(it) }
    }

    private fun cells(table: org.json.JSONObject): List<List<String>> {
        val rows = table.getJSONArray("rows")
        return (0 until rows.length()).map { i -> rows.getJSONObject(i).getJSONArray("cells").let { c -> (0 until c.length()).map(c::getString) } }
    }

    @Test fun `the switch is three words of the hero, scrolls with it and flips the page`() {
        show()
        val words = listOf("trk-money-analytics" to "Analytics", "trk-money-statements" to "Statements", "trk-money-portfolio" to "Portfolio")
        for ((id, label) in words) {
            compose.onNodeWithTag("me:money:switch:$id", useUnmergedTree = true).assertExists()
            inside("me:money:hero", label)
            inside("me:money:page", label)
            compose.onNodeWithTag(SecondRowTags.tab(id)).assertDoesNotExist()
        }
        compose.onNodeWithTag("me:money:switch:trk-money-analytics").assertIsSelected()
        compose.onNodeWithTag("me:money:treemap").assertExists()
        tap("me:money:switch:trk-money-statements")
        compose.onNodeWithTag("me:money:switch:trk-money-statements").assertIsSelected()
        compose.onNodeWithTag("me:money:stream").assertExists()
        compose.onNodeWithTag("me:money:treemap").assertDoesNotExist()
        tap("me:money:switch:trk-money-portfolio")
        compose.onNodeWithTag("me:money:portfolio:empty").assertExists()
        tap("me:money:switch:trk-money-analytics")
        compose.onNodeWithTag("me:money:treemap").assertExists()
    }

    @Test fun `a deep link to a part opens on it`() {
        show("trk-money-portfolio")
        compose.onNodeWithTag("me:money:switch:trk-money-portfolio").assertIsSelected()
    }

    @Test fun `Analytics keeps the notice, every category with total and share, every date and total, every month`() {
        show()
        val blocks = old("trk-money-analytics")
        shows(blocks[0].getString("title"))
        shows(blocks[0].getString("body"))
        tap("me:money:table:category")
        tap("me:money:table:day")
        val tables = blocks.filter { it.optString("kind") == "table" }
        assertEquals(3, tables.size)
        tables.forEach { t -> cells(t).forEach { row -> row.forEach(::shows) } }
    }

    @Test fun `Statements keeps every payment with its date, merchant, category, amount, daily and month totals`() {
        show("trk-money-statements")
        val blocks = old("trk-money-statements")
        shows(blocks[0].getString("title"))
        shows(blocks[0].getString("body"))
        val day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)
        var payments = 0
        for (table in blocks.filter { it.optString("kind") == "table" }) {
            shows(table.getString("title"))
            for (row in cells(table)) {
                if (row[1] == "Month total") { shows("Month total ${row[2]}"); continue }
                payments++
                val (merchant, category) = row[1].split(" / ")
                shows(LocalDate.parse(row[0]).format(day))
                shows(merchant)
                assertTrue(compose.onAllNodes(hasText(category, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
                shows("\u2212" + row[2])
                shows(row[3])
            }
        }
        assertEquals(payments, compose.onAllNodesWithTag("me:money:tx").fetchSemanticsNodes().size)
    }

    @Test fun `what has no data shows a dash and the reason`() {
        show()
        for (key in listOf("income", "net", "savings")) {
            inside("me:money:kpi:$key", "\u2014")
            inside("me:money:kpi:$key", "no income declared")
        }
        inside("me:money:methods", "no payment method in the source")
    }

    @Test fun `Portfolio is empty with an import until there are positions, and shows none of the mock's figures`() {
        show("trk-money-portfolio")
        compose.onNodeWithTag("me:money:positions").assertExists()
        inside("me:money:portfolio:empty", "ticker, quantity, cost")
        compose.onNodeWithTag("me:money:holdings").assertDoesNotExist()
        assertTrue(compose.onAllNodes(hasText("527", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    @Test fun `imported positions are priced, drawn and rebalanced, and missing figures say why`() {
        File(app.filesDir, "money").mkdirs()
        File(app.filesDir, "money/positions.csv").writeText("ticker,quantity,cost,sleeve,price\nAAA,10,80,growth,\nBND,1,900,em_fixed_income,1000\n")
        val from = LocalDate.now().minusDays(40)
        val bars = (0..40).joinToString(",", "{\"bars\":[", "]}") { "{\"t\":\"${from.plusDays(it.toLong())}\",\"c\":${100 + it % 2}}" }
        MoneyStore.fetch = { _, _, args -> if (args["symbol"] == "AAA") bars else null }
        show("trk-money-portfolio")
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("me:money:holdings").fetchSemanticsNodes().isNotEmpty() }
        inside("me:money:holding:AAA", "1 000")
        inside("me:money:holding:BND", "1 000")
        inside("me:money:rebalance", "sell $600 Growth")
        inside("me:money:rebalance", "buy $200 EM fixed income")
        inside("me:money:kpi:return", "history starts")
        inside("me:money:kpi:duration", "no duration")
        inside("me:money:kpi:beta", "no market index history")
    }

    @Test fun `an imported statement replaces the sample and its months only`() {
        val csv = "date,merchant,category,amount\n2026-11-02,\"Shop, Ltd\",Food,12.50\nbad,line,x,1\n"
        val (rows, refused) = Csv.payments(csv)
        assertEquals(listOf(Tx(LocalDate.parse("2026-11-02"), "Shop, Ltd", "Food", 12.5)), rows)
        assertEquals(1, refused)
        MoneyStore.importStatement(app, csv)
        assertEquals(rows to false, MoneyStore.payments(app))
        MoneyStore.importStatement(app, "date,merchant,category,amount\n2026-12-01,B,Food,1\n")
        MoneyStore.importStatement(app, csv)
        assertEquals(listOf("Shop, Ltd", "B"), MoneyStore.payments(app).first.map { it.merchant })
        assertEquals(MoneyStore.payments(app).first, Csv.payments(Csv.statement(MoneyStore.payments(app).first)).first)
    }
}
