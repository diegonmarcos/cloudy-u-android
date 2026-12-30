package com.diegonmarcos.cloudcalc

import com.diegonmarcos.cloudcalc.ui.of
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import com.diegonmarcos.cloudcalc.engine.CalcApi
import com.diegonmarcos.cloudcalc.ui.CalcPad
import com.diegonmarcos.cloudcalc.ui.CalcShell
import com.diegonmarcos.cloudcalc.ui.CalcState
import com.diegonmarcos.cloudcalc.ui.CalcTags
import com.diegonmarcos.cloudcalc.ui.CalcTheme
import com.diegonmarcos.cloudcalc.ui.PadPalette
import com.diegonmarcos.cloudcalc.ui.PadRole
import com.diegonmarcos.superapp.bottomnav.PageTabsTags
import org.json.JSONObject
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

/**
 * #2240 Calc ▸ Basic: operators coloured in the input, the result right-aligned, the last two calculations between the input and the
 * result (smaller, calculation left, result right), Configs ▸ Calc rounding on every Calc result and its History rows, and field
 * parity with the page before (#2240 before-screenshot: every tab, key, field and History behaviour still there).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CalcBasic2240Test {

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

    private class FakeEngine : CalcApi {
        override fun info() = """{"ok":true,"version":"fake"}"""
        override fun eval(expr: String, options: String): String =
            JSONObject().put("ok", true).put("result", when (expr) { "2+2" -> "4"; "1/7" -> "0.1428571429"; "2+3" -> "5"; else -> "42" })
                .put("messages", org.json.JSONArray()).toString()
        override fun plot(expr: String, xmin: Double, xmax: Double, steps: Int) = """{"ok":true,"x":[0,1,2],"y":[0,1,4]}"""
        override fun complete(prefix: String, max: Int) = "[]"
        override fun items(kind: String, category: String, max: Int) = "[]"
        override fun ratesInfo() = """{"sources":[],"time":0}"""
        override fun fetchRates() = """{"ok":false,"error":"offline","fetched":[],"failed":[],"time":0}"""
    }

    private val engine = FakeEngine()
    private val standard = Declarations.modes.first { it.id == "standard" }

    private fun launch(state: CalcState) {
        compose.setContent { CalcTheme { CalcShell(engine, state) } }
        compose.runOnIdle { state.tab = standard.tab; state.modeByTab[standard.tab] = standard.id }
        compose.waitForIdle()
    }

    private fun layout(n: SemanticsNodeInteraction): TextLayoutResult {
        val out = mutableListOf<TextLayoutResult>()
        n.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(out)
        return out.first()
    }

    private fun typeAndWait(state: CalcState, keys: List<String>, shown: String) {
        keys.forEach { compose.onNodeWithTag(CalcTags.key(it)).performClick() }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag(CalcTags.RESULT).fetchSemanticsNodes().isNotEmpty() &&
                runCatching { compose.onNodeWithTag(CalcTags.RESULT).assertTextContains(shown) }.isSuccess
        }
    }

    @Test fun `operators in the input are drawn in the operator keys' colour and = in the evaluate key's, digits plain`() {
        val palette = PadPalette.of(RuntimeEnvironment.getApplication(), dark = true)
        val a = CalcPad.coloured("12+3*4=x", palette)
        assertEquals("12+3*4=x", a.text)
        assertEquals(listOf(2 to palette.fill(PadRole.OPERATOR), 4 to palette.fill(PadRole.OPERATOR), 6 to palette.fill(PadRole.EVALUATE)),
            a.spanStyles.map { it.start to it.item.color })
        assertTrue(a.spanStyles.all { it.end == it.start + 1 })
        listOf('+', '-', '*', '/', '^', '%', '÷', '×', '−').forEach { assertEquals(it.toString(), PadRole.OPERATOR, CalcPad.inputRole(it)) }
        listOf('1', '.', '(', ')', 'x', ' ').forEach { assertEquals(it.toString(), null, CalcPad.inputRole(it)) }
        // On the screen: the field the pad types into draws the same spans.
        val state = CalcState(null)
        launch(state)
        listOf("7", "+", "8", "*", "2").forEach { compose.onNodeWithTag(CalcTags.key(it)).performClick() }
        compose.waitForIdle()
        val drawn = layout(compose.onNodeWithTag(CalcTags.INPUT)).layoutInput.text
        assertEquals("7+8*2", drawn.text)
        assertEquals(listOf(1 to palette.fill(PadRole.OPERATOR), 3 to palette.fill(PadRole.OPERATOR)), drawn.spanStyles.map { it.start to it.item.color })
    }

    @Test fun `the result is right-aligned and larger than the two history rows, which sit between the input and the result`() {
        val state = CalcState(null)
        state.remember(Logic.Entry(standard.id, "1+1", "2"), 10)
        state.remember(Logic.Entry(standard.id, "6*7", "42"), 10)
        state.remember(Logic.Entry(standard.id, "1/7", "0.1428571429"), 10)
        state.remember(Logic.Entry("scientific", "sin(1)", "0.8414709848"), 10)   // another mode's row stays out of Basic's tape
        launch(state)
        typeAndWait(state, listOf("2", "+", "2"), "= 4")
        // History order: the newest (0) next to the result, the one before (1) above it, nothing older, no other mode.
        compose.onNodeWithTag(CalcTags.tapeExpr(0)).assertTextContains("1/7")
        compose.onNodeWithTag(CalcTags.tapeResult(0)).assertTextContains("= 0.1428571")   // default: truncate at 7
        compose.onNodeWithTag(CalcTags.tapeExpr(1)).assertTextContains("6*7")
        compose.onNodeWithTag(CalcTags.tapeResult(1)).assertTextContains("= 42")
        assertTrue(compose.onAllNodesWithTag(CalcTags.tapeRow(2)).fetchSemanticsNodes().isEmpty())
        val input = compose.onNodeWithTag(CalcTags.INPUT).getBoundsInRoot()
        val older = compose.onNodeWithTag(CalcTags.tapeRow(1)).getBoundsInRoot()
        val newer = compose.onNodeWithTag(CalcTags.tapeRow(0)).getBoundsInRoot()
        val result = compose.onNodeWithTag(CalcTags.RESULT).getBoundsInRoot()
        assertTrue("input above the tape", input.bottom <= older.top)
        assertTrue("older row above the newer", older.bottom <= newer.top)
        assertTrue("tape above the result", newer.bottom <= result.top)
        // Calculation left, result right; the big result right-aligned.
        val row = layout(compose.onNodeWithTag(CalcTags.tapeExpr(0)))
        assertEquals(0f, row.getLineLeft(0), 1f)
        assertEquals(newer.right.value, compose.onNodeWithTag(CalcTags.tapeResult(0)).getBoundsInRoot().right.value, 1f)
        val big = layout(compose.onNodeWithTag(CalcTags.RESULT))
        assertEquals(big.size.width.toFloat(), big.getLineRight(0), 1f)
        assertTrue("the result is not left-aligned", big.getLineLeft(0) > 0f)
        // Today's result large, the two rows smaller.
        val small = layout(compose.onNodeWithTag(CalcTags.tapeResult(0))).layoutInput.style.fontSize.value
        assertTrue("result ${big.layoutInput.style.fontSize} > row $small", big.layoutInput.style.fontSize.value > small)
        // A tap on a row's calculation reuses it, like History.
        compose.onNodeWithTag(CalcTags.key("AC")).performClick()
        compose.onNodeWithTag(CalcTags.tapeExpr(1)).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(CalcTags.INPUT).assertTextContains("6*7")
    }

    @Test fun `= puts the calculation on the tape next to the result`() {
        val state = CalcState(null)
        launch(state)
        typeAndWait(state, listOf("2", "+", "3"), "= 5")
        compose.onNodeWithTag(CalcTags.key("=")).performClick()
        compose.waitUntil(5_000) { state.history.isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithTag(CalcTags.tapeExpr(0)).assertTextContains("2+3")
        compose.onNodeWithTag(CalcTags.tapeResult(0)).assertTextContains("= 5")
    }

    @Test fun `the rounding applies to the result, the tape and the History rows of Calc modes`() {
        val state = CalcState(null)
        state.remember(Logic.Entry(standard.id, "1/7", "0.1428571429"), 10)
        state.remember(Logic.Entry("scientific", "sin(1)", "0.8414709848"), 10)
        state.rounding = Rounding.Setting(Rounding.Mode.ROUND_UP, 2)
        launch(state)
        compose.onNodeWithTag(CalcTags.tapeResult(0)).assertTextContains("= 0.15")
        listOf("1", "/", "7").forEach { compose.onNodeWithTag(CalcTags.key(it)).performClick() }
        typeAndWait(state, emptyList(), "= 0.15")
        compose.runOnIdle { state.rounding = Rounding.Setting(Rounding.Mode.ROUND_DOWN, 3) }
        compose.waitForIdle()
        compose.onNodeWithTag(CalcTags.RESULT).assertTextContains("= 0.142")
        val history = Declarations.modes.first { it.kind == "history" }
        compose.runOnIdle { state.tab = history.tab; state.modeByTab[history.tab] = history.id }
        compose.waitForIdle()
        compose.onNodeWithTag(CalcTags.historyResult(0)).assertTextContains("= 0.841")
        compose.onNodeWithTag(CalcTags.historyResult(1)).assertTextContains("= 0.142")
        compose.onNodeWithTag(CalcTags.historyExpr(1)).assertTextContains("1/7")
        val h = layout(compose.onNodeWithTag(CalcTags.historyResult(1)))
        assertEquals(h.size.width.toFloat(), h.getLineRight(0), 1f)
        // The store keeps every digit.
        assertEquals("0.1428571429", state.history[1].result)
    }

    @Test fun `Configs - Calc picks the mode and the max decimals inside the limits, and keeps them across a restart`() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("round_2240", android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val state = CalcState(prefs)
        assertEquals(Rounding.Setting(Rounding.Mode.TRUNCATE, 7), state.rounding)
        compose.setContent { CalcTheme { CalcShell(engine, state) } }
        compose.runOnIdle { state.show("configs_calc") }
        compose.waitForIdle()
        compose.onNodeWithTag(CalcTags.ROUND_PAGE).assertExists()
        compose.onNodeWithTag(CalcTags.ROUND_DECIMALS).assertTextContains("7")
        compose.onNodeWithTag(CalcTags.roundPreview(0)).assertTextContains("= 0.1428571")
        compose.onNodeWithTag(CalcTags.ROUND_MODE).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(CalcTags.ROUND_MODE + "_round_down").performClick()
        compose.waitForIdle()
        assertEquals(Rounding.Mode.ROUND_DOWN, state.rounding.mode)
        compose.onNodeWithTag(CalcTags.ROUND_DECIMALS).performTextReplacement("16")   // above the limit: not taken
        compose.waitForIdle()
        assertEquals(7, state.rounding.decimals)
        compose.onNodeWithTag(CalcTags.ROUND_DECIMALS).performTextReplacement("3")
        compose.waitForIdle()
        assertEquals(Rounding.Setting(Rounding.Mode.ROUND_DOWN, 3), state.rounding)
        compose.onNodeWithTag(CalcTags.roundPreview(1)).assertTextContains("= -0.667")
        assertEquals(Rounding.Setting(Rounding.Mode.ROUND_DOWN, 3), CalcState(prefs).rounding)
        compose.onNodeWithTag(CalcTags.ROUND_DECIMALS).performTextReplacement("0")
        compose.waitForIdle()
        assertEquals(0, CalcState(prefs).rounding.decimals)
    }

    @Test fun `field parity with the page before - every tab, key, field and History link is still there`() {
        // The Calc page's tabs as the before-screenshot shows them.
        assertEquals(listOf("Basic", "Sci", "Prog", "CAS", "Phys"), Declarations.modesOf(standard.tab).map { it.short })
        // Basic's keypad exactly as before, row by row.
        assertEquals(
            listOf(listOf("AC", "DEL", "( )", ")"), listOf("7", "8", "9", "/"), listOf("4", "5", "6", "*"), listOf("1", "2", "3", "-"),
                listOf("0", ".", "%", "+"), listOf("x²", "√", "^", "=")),
            standard.keys.map { r -> r.map { it.label } },
        )
        val state = CalcState(null)
        launch(state)
        Declarations.modesOf(standard.tab).forEach { m -> compose.onNodeWithTag(PageTabsTags.tab(m.id)).assertExists(); assertTrue(m.short, compose.onAllNodesWithText(m.short).fetchSemanticsNodes().isNotEmpty()) }
        Declarations.modesOf(standard.tab).filter { it.kind == "expression" }.forEach { m ->
            compose.runOnIdle { state.modeByTab[m.tab] = m.id }
            compose.waitForIdle()
            listOf(CalcTags.DISPLAY, CalcTags.INPUT, CalcTags.PAD).forEach { compose.onNodeWithTag(it).assertExists() }
            m.keys.flatten().forEach { k -> assertTrue("${m.id} key ${k.label}", compose.onAllNodesWithTag(CalcTags.key(k.label)).fetchSemanticsNodes().isNotEmpty()) }
            (m.angleChoices + m.baseChoices).forEach { c -> assertTrue("${m.id} chip ${c.label}", compose.onAllNodesWithText(c.label).fetchSemanticsNodes().isNotEmpty()) }
        }
        // The History page keeps its list, filters, clear, per-row delete and both reuse taps.
        state.remember(Logic.Entry(standard.id, "6*7", "42"), 10)
        val history = Declarations.modes.first { it.kind == "history" }
        compose.runOnIdle { state.tab = history.tab; state.modeByTab[history.tab] = history.id }
        compose.waitForIdle()
        listOf(CalcTags.HISTORY_LIST, CalcTags.HISTORY_CLEAR, CalcTags.historyExpr(0), CalcTags.historyResult(0), CalcTags.historyDelete(0),
            CalcTags.historyFilter("all"), CalcTags.historyFilter("calc"), CalcTags.historyFilter("exchange")).forEach { compose.onNodeWithTag(it).assertExists() }
        compose.onNodeWithTag(CalcTags.historyResult(0)).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(CalcTags.INPUT).assertTextContains("42")
    }
}
