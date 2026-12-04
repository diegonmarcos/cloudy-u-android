package com.diegonmarcos.superapp.fleetconfigs

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.diegonmarcos.superapp.themebg.ThemeBackground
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
 * #2038 the shared ConfigsTable's optional row tap (add-only): a table without row actions is drawn and behaves as before (no row is a
 * button, no › column); with row actions a tap opens the row's detail (every column, untruncated, then its actions), a second tap closes
 * it, a row with no actions (a Total line) stays a plain line, and an action runs its own callback. Mutations:
 * .github/workflows/configs-table-rows-2038-mutation.yml.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConfigsTableRows2038Test {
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

    private val header = listOf("Page", "Declared", "On disk", "%", "State")
    private val rows = listOf(
        listOf("a-very-long-page-identifier-that-the-table-cuts", "11.2 kB", "10.5 kB", "94", "complete"),
        listOf("beta", "2.0 kB", "…", "–", "incomplete"),
        listOf("Total (2)", "13.2 kB", "10.5 kB", "", ""),
    )

    private fun clickables(): Int = compose.onRoot(useUnmergedTree = true).fetchSemanticsNode().let { root ->
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode): Int = (if (n.config.getOrNull(SemanticsActions.OnClick) != null) 1 else 0) + n.children.sumOf { walk(it) }
        walk(root)
    }

    @Test fun `a table without row actions is drawn as before, no row is a button and no mark column`() {
        compose.setContent { ConfigsTable(header, rows, ThemeBackground.colors(true)) }
        compose.waitForIdle()
        assertEquals("no row of a plain table is clickable", 0, clickables())
        compose.onAllNodesWithText("›").assertCountEquals(0)
        for (i in rows.indices) compose.onNodeWithTag(ConfigsTableTags.row(i)).assertDoesNotExist()
    }

    @Test fun `a tap opens the row's detail with every column and its actions, a second tap closes it`() {
        val ran = mutableListOf<String>()
        compose.setContent {
            ConfigsTable(header, rows, ThemeBackground.colors(true), rowActions = { i ->
                if (i >= 2) emptyList() else listOf(
                    ConfigsRowAction("Refresh", "act-refresh-$i") { ran += "refresh:$i" },
                    ConfigsRowAction("Clear", "act-clear-$i") { ran += "clear:$i" },
                    ConfigsRowAction("Open", "act-open-$i") { ran += "open:$i" },
                )
            })
        }
        compose.waitForIdle()
        // two rows carry actions: each is a button with a ›; the Total line is not
        assertEquals(2, clickables())
        compose.onAllNodesWithText("›").assertCountEquals(2)
        compose.onNodeWithTag(ConfigsTableTags.row(2)).assertDoesNotExist()
        compose.onNodeWithTag(ConfigsTableTags.detail(ConfigsTableTags.row(0))).assertDoesNotExist()
        compose.onNodeWithTag(ConfigsTableTags.row(0)).performClick()
        compose.waitForIdle()
        val detail = ConfigsTableTags.detail(ConfigsTableTags.row(0))
        compose.onNodeWithTag(detail).assertExists()
        // every column of the row, label and full value (the table line truncates the first cell)
        for ((k, v) in header.zip(rows[0])) {
            compose.onNode(hasText(k) and hasAnyAncestor(hasTestTag(detail)), useUnmergedTree = true).assertExists("detail lacks label $k")
            compose.onNode(hasText(v) and hasAnyAncestor(hasTestTag(detail)), useUnmergedTree = true).assertExists("detail lacks value $v")
        }
        compose.onNodeWithTag("act-open-0").performClick()
        compose.onNodeWithTag("act-clear-0").performClick()
        compose.onNodeWithTag("act-refresh-0").performClick()
        assertEquals(listOf("open:0", "clear:0", "refresh:0"), ran)
        // one row open at a time
        compose.onNodeWithTag(ConfigsTableTags.row(1)).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(detail).assertDoesNotExist()
        compose.onNodeWithTag(ConfigsTableTags.detail(ConfigsTableTags.row(1))).assertExists()
        compose.onNodeWithTag("act-open-1").assertExists()
        // a second tap closes it
        compose.onNodeWithTag(ConfigsTableTags.row(1)).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(ConfigsTableTags.detail(ConfigsTableTags.row(1))).assertDoesNotExist()
        assertTrue(compose.onNodeWithTag(ConfigsTableTags.row(1)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Role) != null)
    }
}
