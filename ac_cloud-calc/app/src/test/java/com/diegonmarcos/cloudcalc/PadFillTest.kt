package com.diegonmarcos.cloudcalc

import com.diegonmarcos.cloudcalc.ui.of
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onLast
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.diegonmarcos.cloudcalc.ui.CalcTags
import com.diegonmarcos.cloudcalc.ui.CalcTheme
import com.diegonmarcos.cloudcalc.ui.PadGrid
import com.diegonmarcos.cloudcalc.ui.PadPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runners.model.Statement
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The keypad fills the area it is given (key height grows with the container) and every key of every mode is still there. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PadFillTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    // Robolectric knows no ComponentActivity of this app until it is registered (the same chain CalcShellTest and ExchangeScreenTest use).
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

    /** The keys each expression mode had before the pad was made to fill its area (declared in build.json). */
    private val before = mapOf(
        "standard" to listOf("AC", "DEL", "( )", ")", "7", "8", "9", "/", "4", "5", "6", "*", "1", "2", "3", "-", "0", ".", "%", "+", "x²", "√", "^", "="),
        "scientific" to listOf("sin", "cos", "tan", "ln", "log", "asin", "acos", "atan", "eˣ", "10ˣ", "π", "e", "x!", "^", "√", "AC", "DEL", "(", ")", "/",
            "7", "8", "9", "*", "1/x", "4", "5", "6", "-", "|x|", "1", "2", "3", "+", "EE", "0", ".", ",", "%", "="),
        "programmer" to listOf("A", "B", "C", "D", "E", "F", "AND", "OR", "XOR", "<<", ">>", "mod", "AC", "DEL", "(", ")", "^", "/",
            "7", "8", "9", "*", "4", "5", "6", "-", "1", "2", "3", "+", "0", ".", "="),
        "cas" to listOf("solve", "d/dx", "∫", "factor", "x", "y", "=", ",", "^", "AC", "DEL", "(", ")", "/", "7", "8", "9", "*", "π",
            "4", "5", "6", "-", "e", "1", "2", "3", "+", "√", "0", ".", "∞", "="),
    )

    // The rule allows ONE setContent per test: the content is set once and driven by this state (mode, container height).
    private val shown = mutableStateOf<Pair<Declarations.Mode, Dp>?>(null)
    private var started = false

    private fun keyHeight(mode: Declarations.Mode, container: Dp): Dp {
        if (!started) {
            started = true
            compose.setContent {
                CalcTheme {
                    val pal = PadPalette.of(androidx.compose.ui.platform.LocalContext.current, dark = true)
                    shown.value?.let { (m, h) -> key(m.id, h) { Box(Modifier.fillMaxWidth().height(h)) { PadGrid(m.keys, pal) { } } } }
                }
            }
        }
        shown.value = mode to container
        compose.waitForIdle()
        return compose.onAllNodesWithTag(CalcTags.key(mode.keys.last().last().label)).onLast().getBoundsInRoot().height
    }

    @Test fun `key height grows with the container in every mode`() {
        before.keys.forEach { id ->
            val mode = Declarations.modes.first { it.id == id }
            val small = keyHeight(mode, 280.dp)
            val big = keyHeight(mode, 560.dp)
            assertTrue("$id: $small -> $big", big > small * 1.5f)
            // the rows share the container: the keys together cover most of it
            assertTrue("$id fills", big * mode.keys.size > 560.dp * 0.9f)
        }
    }

    @Test fun `every key that existed before still exists in every mode`() {
        before.forEach { (id, labels) ->
            val mode = Declarations.modes.first { it.id == id }
            assertEquals(id, labels.sorted(), mode.keys.flatten().map { it.label }.sorted())
        }
    }
}
