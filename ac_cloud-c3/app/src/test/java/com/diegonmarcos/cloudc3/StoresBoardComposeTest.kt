package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.diegonmarcos.cloudc3.pages.StoresBoard
import com.diegonmarcos.cloudc3.pages.StoresBoard.Fact
import com.diegonmarcos.cloudc3.pages.StoresBoard.Line
import com.diegonmarcos.cloudc3.pages.StoresBoard.Row
import com.diegonmarcos.cloudc3.pages.StoresBoard.Section
import com.diegonmarcos.cloudc3.pages.StoresBoard.Tone
import com.diegonmarcos.cloudc3.pages.StoresBoardScreen
import com.diegonmarcos.cloudc3.pages.StoresBoardTags
import com.diegonmarcos.cloudc3.pages.StoresDetailHost
import com.diegonmarcos.cloudc3.pages.StoresUi
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import org.junit.Assert.assertEquals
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
 * #2168 Stores, DRAWN: the one header (headline, "as of" stamp of the kept answer, the real refresh error beside it, the counts that filter, Refresh), the one row (a dot that says
 * its state, title, reason, metric), the one detail sheet (facts, sections with their lines, an action), and "Load more". The detail is drawn inline (the phone draws it in a bottom sheet).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1200dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StoresBoardComposeTest {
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

    private val palette = KitPalette(Color.Black, Color.DarkGray, Color.White, Color.LightGray, Color.Cyan, Color.Gray, Color.Black)
    private val now = 1_800_000_000_000L
    private val inline: StoresDetailHost = { _, content -> content() }

    private val failed = Row("b:1", "", "failed", Tone.BAD, "oci-apps", "failed  oci-apps  #5388", "15m", 100, listOf(Fact("Run", "#5388"), Fact("Commit", "2ca1ad6")),
        listOf(Section("Job steps", listOf(Line(Tone.BAD, "12. Ship via cloud-builder  failure")))), action = "Do it")
    private val ok = Row("b:2", "", "pushed", Tone.OK, "gcp-proxy", "pushed  gcp-proxy  #5388", "3m", 90)

    private fun board(rows: List<Row>, errors: List<String> = emptyList(), more: Boolean = false, asOf: Long = now - 300_000) =
        StoresBoard.Board("builds", "Builds  1 failed", StoresBoard.BUILD_STATES, rows, StoresBoard.Stamp(asOf, errors, false), more)

    private fun show(b: StoresBoard.Board, onRefresh: () -> Unit = {}, onMore: () -> Unit = {}, onAction: (Row) -> Unit = {}) = compose.setContent {
        CloudKitTheme(palette) { StoresBoardScreen(StoresUi(b, now), onRefresh, onMore, onAction = onAction, detailHost = inline) }
    }

    @Test fun `the header stamps the kept answer, prints the real refresh error beside it, counts every state and refreshes`() {
        var refreshed = 0
        show(board(listOf(failed, ok), listOf("/ship/progress: HTTP 502")), onRefresh = { refreshed++ })
        compose.onNodeWithTag(StoresBoardTags.HEADLINE).assertTextEquals("Builds  1 failed")
        compose.onNodeWithTag(StoresBoardTags.STAMP).assertTextContains("as of ", substring = true)
        compose.onNodeWithTag(StoresBoardTags.STAMP).assertTextContains("(5m ago)", substring = true)
        compose.onNodeWithText("refresh failed, /ship/progress: HTTP 502").assertExists()
        compose.onNodeWithTag(StoresBoardTags.row("b:1")).assertExists()
        compose.onNodeWithTag(StoresBoardTags.filter(null)).assertTextEquals("All 2")
        compose.onNodeWithTag(StoresBoardTags.filter("failed")).assertTextEquals("Failed 1")
        compose.onNodeWithTag(StoresBoardTags.filter("pushed")).assertTextEquals("Pushed 1")
        compose.onNodeWithTag(StoresBoardTags.filter("queued")).assertTextEquals("Queued 0")
        compose.onNodeWithTag(StoresBoardTags.REFRESH).performClick()
        assertEquals(1, refreshed)
    }

    @Test fun `every row is the one pattern and a count is the state filter`() {
        show(board(listOf(failed, ok)))
        compose.onNodeWithTag(StoresBoardTags.dot("b:1"), useUnmergedTree = true).assertContentDescriptionEquals("failed")
        compose.onNodeWithTag(StoresBoardTags.row("b:1")).assertTextContains("oci-apps")
        compose.onNodeWithTag(StoresBoardTags.row("b:1")).assertTextContains("15m")
        compose.onNodeWithTag(StoresBoardTags.filter("failed")).performClick()
        compose.onNodeWithTag(StoresBoardTags.row("b:1")).assertExists()
        compose.onNodeWithTag(StoresBoardTags.row("b:2")).assertDoesNotExist()
        compose.onNodeWithTag(StoresBoardTags.filter(null)).performClick()
        compose.onNodeWithTag(StoresBoardTags.row("b:2")).assertExists()
    }

    @Test fun `a row opens its detail with every fact, its section lines and its action`() {
        var acted: Row? = null
        show(board(listOf(failed, ok)), onAction = { acted = it })
        compose.onNodeWithTag(StoresBoardTags.row("b:1")).performClick()
        compose.onNodeWithTag(StoresBoardTags.DETAIL).assertExists()
        compose.onNodeWithTag(StoresBoardTags.fact("Run"), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(StoresBoardTags.fact("Commit"), useUnmergedTree = true).assertExists()
        compose.onNodeWithText("#5388").assertExists()
        compose.onNodeWithText("2ca1ad6").assertExists()
        compose.onNodeWithText("12. Ship via cloud-builder  failure").assertExists()
        compose.onNodeWithTag(StoresBoardTags.DETAIL_ACTION).performClick()
        assertEquals("b:1", acted?.id)
        compose.onNodeWithTag(StoresBoardTags.DETAIL_CLOSE).performClick()
        compose.onNodeWithTag(StoresBoardTags.DETAIL).assertDoesNotExist()
    }

    @Test fun `Load more is offered only when the board says so and asks for more`() {
        var more = 0
        show(board(listOf(ok), more = true), onMore = { more++ })
        compose.onNodeWithTag(StoresBoardTags.MORE).performClick()
        assertEquals(1, more)
    }

    @Test fun `with no refresh error nothing is printed beside the stamp`() {
        show(board(listOf(ok)))
        compose.onNodeWithTag(StoresBoardTags.ERRORS).assertDoesNotExist()
        compose.onNodeWithTag(StoresBoardTags.MORE).assertDoesNotExist()
    }
}
