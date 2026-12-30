package com.diegonmarcos.cloudcalc

import android.content.ComponentName
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import com.diegonmarcos.cloudcalc.engine.CalcApi
import com.diegonmarcos.cloudcalc.ui.CalcTheme
import com.diegonmarcos.cloudcalc.ui.ExchangeMode
import com.diegonmarcos.cloudcalc.ui.ExchangeTags
import com.diegonmarcos.cloudcalc.ui.LocalCalcApi
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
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
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * #2079 Finance > Exchange: AC per field, grouping while typing, at most 2 decimals, and the screen opens at once on the cached
 * rates with an "Updating..." line while the engine is busy (it used to be read while composing, so a slow engine froze the page).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExchangeScreen2079Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    /** A fake engine whose listing and download can be held, like a real one busy fetching the rates. */
    private class SlowEngine : CalcApi {
        val perEur = mapOf("INR" to "100 INR", "USD" to "1.08 USD", "EUR" to "1 EUR", "GBP" to "0.84 GBP", "BRL" to "6.2 BRL")
        val itemsGate = CountDownLatch(0).let { java.util.concurrent.atomic.AtomicReference(it) }
        val fetchGate = java.util.concurrent.atomic.AtomicReference(CountDownLatch(0))
        override fun info() = "{}"
        override fun eval(expr: String, options: String): String {
            val r = perEur[expr.substringAfterLast(" ")] ?: return """{"ok":false,"result":"","messages":[]}"""
            return JSONObject().put("ok", true).put("result", r).put("messages", JSONArray()).toString()
        }
        override fun plot(expr: String, xmin: Double, xmax: Double, steps: Int) = "{}"
        override fun complete(prefix: String, max: Int) = "[]"
        override fun items(kind: String, category: String, max: Int): String {
            itemsGate.get().await(20, TimeUnit.SECONDS)
            return JSONArray(perEur.keys.map { JSONObject().put("name", it).put("title", "$it title").put("kind", "unit").put("category", category) }).toString()
        }
        override fun ratesInfo() = """{"time":1}"""   // 1970: always stale, so opening the page starts a download
        override fun fetchRates(): String { fetchGate.get().await(20, TimeUnit.SECONDS); return """{"ok":true,"time":1600000000}""" }
    }

    private val engine = SlowEngine()
    private val mode get() = Declarations.mode("exchange")!!
    private val prefs get() = RuntimeEnvironment.getApplication().getSharedPreferences(Exchange.PREFS, Context.MODE_PRIVATE)

    @Before fun fresh() {
        Locale.setDefault(Locale.US)
        prefs.edit().clear().commit()
        Fx.lastAttemptMs = 0L
    }

    private fun launch() {
        compose.setContent { CalcTheme { CompositionLocalProvider(LocalCalcApi provides engine) { ExchangeMode(mode) } } }
    }

    private fun waitText(tag: String, text: String) =
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(tag, useUnmergedTree = true).assertTextContains(text) }.isSuccess }

    @Test fun `the page opens while the engine is busy, on the cached rates, with an Updating line under the date`() {
        Exchange.RateCache(prefs).save(Exchange.Snap(mapOf("EUR" to 1.0, "INR" to 100.0, "USD" to 1.08, "GBP" to 0.84, "BRL" to 6.2), 1_700_000_000_000L))
        val items = CountDownLatch(1); val fetch = CountDownLatch(1)
        engine.itemsGate.set(items); engine.fetchGate.set(fetch)
        launch()
        // composed without waiting for the engine: the cached numbers and their date are on screen
        compose.onNodeWithTag(ExchangeTags.AMOUNT).assertTextContains("858.02")
        compose.onNodeWithTag(ExchangeTags.UPDATED).assertTextContains("Last updated:", substring = true)
        waitText(ExchangeTags.targetRate("USD"), "1 INR → 0.0108 USD")
        compose.onNodeWithTag(ExchangeTags.UPDATING, useUnmergedTree = true).assertTextContains("Cached rates · Updating…")
        items.countDown(); fetch.countDown()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag(ExchangeTags.UPDATING, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag(ExchangeTags.UPDATED).assertTextContains("Last updated:", substring = true)
    }

    @Test fun `without a device cache the Updating line still shows while the download runs`() {
        val fetch = CountDownLatch(1); engine.fetchGate.set(fetch)
        launch()
        // the engine's compiled-in rates answer the read (dated 1970 here), so the line may say "Cached rates · Updating…"
        compose.onNodeWithTag(ExchangeTags.UPDATING, useUnmergedTree = true).assertTextContains("Updating…", substring = true)
        fetch.countDown()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag(ExchangeTags.UPDATING, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun `AC clears the source field and every output reads a dash`() {
        launch()
        waitText(ExchangeTags.targetAmount("USD"), "9.27")
        compose.onNodeWithTag(ExchangeTags.CLEAR, useUnmergedTree = true).performClick()
        waitText(ExchangeTags.targetAmount("USD"), "—")
        compose.onNodeWithTag(ExchangeTags.targetAmount("EUR"), useUnmergedTree = true).assertTextContains("—")
        assertEquals("", prefs.getString("exchange_amount", null))
        assertEquals(0, prefs.getInt("exchange_active", -1))
    }

    @Test fun `AC exists on the first field only, the target cards carry none`() {
        launch()
        waitText(ExchangeTags.targetAmount("USD"), "9.27")
        assertEquals(1, compose.onAllNodesWithText("AC", useUnmergedTree = true).fetchSemanticsNodes().size)
        compose.onNodeWithTag(ExchangeTags.CLEAR, useUnmergedTree = true).assertExists()
        // a target box can still be the input: typing there converts from it
        compose.onNodeWithTag(ExchangeTags.targetAmount("EUR"), useUnmergedTree = true).performTextReplacement("50")
        waitText(ExchangeTags.AMOUNT, "5,000.00")
    }

    private fun launchGeo(country: String?) {
        compose.setContent { CalcTheme { CompositionLocalProvider(LocalCalcApi provides engine) { ExchangeMode(mode) { ExchangeGeo.currencyForCountry(country) } } } }
    }

    @Test fun `with the location permission the source currency follows the country`() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        launchGeo("BR")
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(ExchangeTags.SOURCE_CODE).assertTextContains("BRL", substring = true) }.isSuccess }
    }

    @Test fun `a source picked by hand is never overwritten by the location`() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        prefs.edit().putBoolean("exchange_source_manual", true).commit()
        launchGeo("BR")
        Thread.sleep(500)
        compose.onNodeWithTag(ExchangeTags.SOURCE_CODE).assertTextContains("INR", substring = true)
    }

    @Test fun `a country maps to its currency and an unknown one to none`() {
        assertEquals("BRL", ExchangeGeo.currencyForCountry("br"))
        assertEquals("EUR", ExchangeGeo.currencyForCountry("FR"))
        assertEquals("USD", ExchangeGeo.currencyForCountry("US"))
        assertEquals(null, ExchangeGeo.currencyForCountry(""))
        assertEquals(null, ExchangeGeo.currencyForCountry(null))
        assertEquals(null, ExchangeGeo.currencyForCountry("ZZ"))
    }

    @Test fun `the amounts are right-aligned with tabular figures`() {
        val src = java.io.File("src/commonMain/kotlin/com/diegonmarcos/cloudcalc/ui/ExchangeScreens.kt").readText()
        assertTrue(src.contains("TextAlign.End") && src.contains("fontFeatureSettings = \"tnum\""))
    }

    @Test fun `typing draws the thousands marks and keeps the value plain`() {
        launch()
        compose.onNodeWithTag(ExchangeTags.AMOUNT).performTextReplacement("1234567")
        waitText(ExchangeTags.AMOUNT, "1,234,567")
        assertEquals("1234567", prefs.getString("exchange_amount", null))
        waitText(ExchangeTags.targetAmount("USD"), "13,333.32")
    }

    @Test fun `a third decimal is not taken and every output shows 2 decimals`() {
        launch()
        compose.onNodeWithTag(ExchangeTags.AMOUNT).performTextReplacement("12.345")
        assertEquals("12.34", prefs.getString("exchange_amount", null))
        waitText(ExchangeTags.targetAmount("BRL"), "0.77")
        compose.onNodeWithTag(ExchangeTags.targetAmount("BRL"), useUnmergedTree = true).assertTextContains("0.77")
    }
}
