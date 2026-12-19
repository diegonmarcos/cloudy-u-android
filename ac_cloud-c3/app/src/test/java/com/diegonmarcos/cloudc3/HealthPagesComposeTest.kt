package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.diegonmarcos.cloudc3.pages.ContainersModel
import com.diegonmarcos.cloudc3.pages.HealthBoard
import com.diegonmarcos.cloudc3.pages.HealthBoard.Fact
import com.diegonmarcos.cloudc3.pages.HealthBoard.Tone
import com.diegonmarcos.cloudc3.pages.HealthDetailHost
import com.diegonmarcos.cloudc3.pages.HealthPageScreen
import com.diegonmarcos.cloudc3.pages.HealthPageTags
import com.diegonmarcos.cloudc3.pages.HealthPageUi
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import java.io.File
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
 * #2155 Obsv > Health, DRAWN: the one header (verdict or page name, as-of stamp, the real refresh errors, the counts that filter, Refresh), the
 * one row (status dot with its word, title, reason, metric), the one detail (facts, the row's action or link), and Summary handing a tap to the
 * row's own page. The detail is drawn inline here (the phone draws the same content in a bottom sheet).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1200dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HealthPagesComposeTest {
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
    private val inline: HealthDetailHost = { _, content -> content() }

    private val down = HealthBoard.Row("vm:a", HealthBoard.INFRA, Tone.DOWN, "vm-a", "unreachable: ssh timeout", "2h", HealthBoard.VMS, listOf(Fact("Probe error", "ssh timeout")))
    private val up = HealthBoard.Row("vm:b", HealthBoard.INFRA, Tone.UP, "vm-b", "34 ms · memory 40%", "99% 24h", HealthBoard.VMS)
    private val unread = HealthBoard.Row("vm:c", HealthBoard.INFRA, Tone.UNKNOWN, "vm-c", "not in the poller snapshot", "", HealthBoard.VMS)

    private fun board(page: String, rows: List<HealthBoard.Row>, errors: List<String> = emptyList()) =
        HealthBoard.Board(page, rows, HealthBoard.counts(rows), HealthBoard.Stamp(now - 300_000, errors, false), HealthBoard.label(page), HealthBoard.toneOf(rows))

    private fun show(
        b: HealthBoard.Board, onRefresh: () -> Unit = {}, onOpen: (String, String?) -> Unit = { _, _ -> }, onAction: (HealthBoard.Row) -> Unit = {},
        onOpenUrl: (String) -> Unit = {}, focus: String? = null, onFocusTaken: () -> Unit = {}, busy: Boolean = false, note: String = "",
    ) = compose.setContent {
        CloudKitTheme(palette) { HealthPageScreen(HealthPageUi(b, now, busy, note), onRefresh, onOpen, onAction, onOpenUrl, focus, onFocusTaken, inline) }
    }

    @Test fun `the header names the page, stamps the answer, prints the real refresh error, counts every state and refreshes`() {
        var refreshed = 0
        show(board(HealthBoard.INFRA, listOf(down, up, unread), listOf("VM uptime: NETWORK: mesh unreachable")), onRefresh = { refreshed++ })
        compose.onNodeWithTag(HealthPageTags.HEADLINE).assertTextEquals("Infra")
        compose.onNodeWithTag(HealthPageTags.STAMP).assertTextContains("as of ", substring = true)
        compose.onNodeWithTag(HealthPageTags.STAMP).assertTextContains("(5m ago)", substring = true)
        compose.onNodeWithTag(HealthPageTags.ERRORS).assertExists()
        compose.onNodeWithText("refresh failed, VM uptime: NETWORK: mesh unreachable").assertExists()
        compose.onNodeWithTag(HealthPageTags.filter(null)).assertTextEquals("All 3")
        compose.onNodeWithTag(HealthPageTags.filter(Tone.DOWN)).assertTextEquals("Down 1")
        compose.onNodeWithTag(HealthPageTags.filter(Tone.WARN)).assertTextEquals("Degraded 0")
        compose.onNodeWithTag(HealthPageTags.filter(Tone.UP)).assertTextEquals("Up 1")
        compose.onNodeWithTag(HealthPageTags.filter(Tone.UNKNOWN)).assertTextEquals("Not read 1")
        compose.onNodeWithTag(HealthPageTags.REFRESH).assertTextEquals("Refresh")
        compose.onNodeWithTag(HealthPageTags.REFRESH).performClick()
        assertEquals(1, refreshed)
    }

    @Test fun `a refresh in flight says so and a page with no failed source prints no error`() {
        show(board(HealthBoard.APPS, listOf(up)), busy = true)
        compose.onNodeWithTag(HealthPageTags.REFRESH).assertTextEquals("Refreshing...")
        compose.onNodeWithTag(HealthPageTags.ERRORS).assertDoesNotExist()
        compose.onNodeWithTag(HealthPageTags.NOTE).assertDoesNotExist()
    }

    @Test fun `every row is the one pattern - a dot that says its state, title, reason, metric - under its group`() {
        show(board(HealthBoard.INFRA, listOf(down, up, unread)))
        listOf(down, up, unread).forEach { r ->
            compose.onNodeWithTag(HealthPageTags.row(r.id)).assertExists()
            compose.onNodeWithTag(HealthPageTags.dot(r.id), useUnmergedTree = true).assertContentDescriptionEquals(r.tone.word)
            compose.onNodeWithTag(HealthPageTags.row(r.id)).assertTextContains(r.title)
            compose.onNodeWithTag(HealthPageTags.row(r.id)).assertTextContains(r.reason)
        }
        compose.onNodeWithTag(HealthPageTags.row(down.id)).assertTextContains("2h")
        compose.onNodeWithTag(HealthPageTags.row(up.id)).assertTextContains("99% 24h")
        compose.onNodeWithTag(HealthPageTags.group(HealthBoard.VMS)).assertExists()
        compose.onNodeWithText("1 down · 1 not read · 1 up").assertExists()
    }

    @Test fun `a count is the state filter - only the rows of that state stay, All brings them back`() {
        show(board(HealthBoard.INFRA, listOf(down, up, unread)))
        compose.onNodeWithTag(HealthPageTags.filter(Tone.DOWN)).performClick()
        compose.onNodeWithTag(HealthPageTags.row(down.id)).assertExists()
        compose.onNodeWithTag(HealthPageTags.row(up.id)).assertDoesNotExist()
        compose.onNodeWithTag(HealthPageTags.row(unread.id)).assertDoesNotExist()
        compose.onNodeWithTag(HealthPageTags.filter(Tone.WARN)).performClick()
        compose.onNodeWithTag(HealthPageTags.EMPTY).assertTextEquals("No row is in this state.")
        compose.onNodeWithTag(HealthPageTags.filter(null)).performClick()
        listOf(down, up, unread).forEach { compose.onNodeWithTag(HealthPageTags.row(it.id)).assertExists() }
    }

    @Test fun `a tap opens the row's detail with its facts, Close closes it, and an area page never leaves itself`() {
        val opened = mutableListOf<Pair<String, String?>>()
        show(board(HealthBoard.INFRA, listOf(down, up)), onOpen = { p, r -> opened += p to r })
        compose.onNodeWithTag(HealthPageTags.DETAIL).assertDoesNotExist()
        compose.onNodeWithTag(HealthPageTags.row(down.id)).performClick()
        compose.onNodeWithTag(HealthPageTags.DETAIL).assertExists()
        compose.onNodeWithTag(HealthPageTags.fact("Probe error"), useUnmergedTree = true).assertExists()
        compose.onNodeWithText("ssh timeout").assertExists()
        compose.onNodeWithTag(HealthPageTags.DETAIL_ACTION).assertDoesNotExist()
        compose.onNodeWithTag(HealthPageTags.DETAIL_OPEN).assertDoesNotExist()
        compose.onNodeWithTag(HealthPageTags.DETAIL_CLOSE).performClick()
        compose.onNodeWithTag(HealthPageTags.DETAIL).assertDoesNotExist()
        assertEquals(emptyList<Pair<String, String?>>(), opened)
    }

    @Test fun `an engine row's detail carries its Run and a service row's its link, and each calls back with that row`() {
        val ran = mutableListOf<String>()
        val urls = mutableListOf<String>()
        val engine = HealthBoard.Row("engine:mail", HealthBoard.ENGINES, Tone.DOWN, "cloud-mail-health-full", "FAIL · pass 48 · warn 21 · fail 8", "5h ago", "Report engines", listOf(Fact("About", "mail full test")), action = "Run")
        val site = HealthBoard.Row("svc:web", HealthBoard.ENGINES, Tone.UP, "site", "HTTP 200", "120 ms", "Report engines", url = "https://site.example.org/")
        show(board(HealthBoard.ENGINES, listOf(engine, site)), onAction = { ran += it.id }, onOpenUrl = { urls += it }, note = "the API accepted mail")
        compose.onNodeWithTag(HealthPageTags.NOTE).assertTextEquals("the API accepted mail")
        compose.onNodeWithTag(HealthPageTags.row(engine.id)).performClick()
        compose.onNodeWithTag(HealthPageTags.DETAIL_ACTION).assertTextEquals("Run")
        compose.onNodeWithTag(HealthPageTags.DETAIL_ACTION).performScrollTo().performClick()
        assertEquals(listOf("engine:mail"), ran)
        compose.onNodeWithTag(HealthPageTags.DETAIL_CLOSE).performClick()
        compose.onNodeWithTag(HealthPageTags.row(site.id)).performClick()
        compose.onNodeWithTag(HealthPageTags.DETAIL_ACTION).assertDoesNotExist()
        compose.onNodeWithTag(HealthPageTags.DETAIL_OPEN).performScrollTo().performClick()
        assertEquals(listOf("https://site.example.org/"), urls)
    }

    @Test fun `Summary shows the verdict, counts without a filter, and hands a tap to the row's own page`() {
        val opened = mutableListOf<Pair<String, String?>>()
        val area = HealthBoard.Row(HealthBoard.areaRowId(HealthBoard.INFRA), HealthBoard.INFRA, Tone.DOWN, "Infra", "1 down · 1 up", "10:00", HealthBoard.AREAS_GROUP)
        val problem = down.copy(title = "Infra · vm-a", group = HealthBoard.PROBLEMS_GROUP)
        val b = HealthBoard.Board(HealthBoard.SUMMARY, listOf(area, problem), HealthBoard.counts(listOf(down, up)), HealthBoard.Stamp(now - 60_000, emptyList(), false), "Down", Tone.DOWN,
            "Last probe run 10:00 (3m ago) by the c3 API prober · apps 1 up, 1 down · websites 1 up, 0 down")
        show(b, onOpen = { p, r -> opened += p to r })
        compose.onNodeWithTag(HealthPageTags.HEADLINE).assertTextEquals("Down")
        compose.onNodeWithTag(HealthPageTags.PROBE).assertTextContains("by the c3 API prober", substring = true)
        compose.onNodeWithTag(HealthPageTags.filter(null)).assertDoesNotExist()
        compose.onNodeWithTag(HealthPageTags.filter(Tone.DOWN)).assertTextEquals("Down 1")
        compose.onNodeWithTag(HealthPageTags.row(area.id)).performClick()
        compose.onNodeWithTag(HealthPageTags.row(problem.id)).performClick()
        assertEquals(listOf<Pair<String, String?>>(HealthBoard.INFRA to null, HealthBoard.INFRA to "vm:a"), opened)
        compose.onNodeWithTag(HealthPageTags.DETAIL).assertDoesNotExist()
    }

    @Test fun `the row Summary asked for opens its detail on arrival, once`() {
        var taken = 0
        show(board(HealthBoard.INFRA, listOf(down, up)), focus = up.id, onFocusTaken = { taken++ })
        compose.waitForIdle()
        compose.onNodeWithTag(HealthPageTags.DETAIL).assertExists()
        compose.onNode(hasText("vm-b") and hasAnyAncestor(hasTestTag(HealthPageTags.DETAIL))).assertExists()
        assertEquals(1, taken)
    }

    @Test fun `each of the nine pages draws from the declared fleet with nothing read - every row not read, no row up or down`() {
        val vms = FleetFixtures.slice().vms.filter { it.wgIp != null }
        val entries = ContainersModel.parse(File(FleetFixtures.moduleDir(), "data/containers_declared.json").readText())!!.entries
        var page by mutableStateOf(HealthBoard.SUMMARY)
        compose.setContent { CloudKitTheme(palette) { HealthPageScreen(HealthPageUi(HealthBoard.build(page, HealthBoard.In(vms, entries, emptyMap(), now)), now), {}, { _, _ -> }, detailHost = inline) } }
        HealthBoard.PAGES.forEach { p ->
            page = p
            compose.waitForIdle()
            compose.onNodeWithTag(HealthPageTags.ROOT).assertExists()
            compose.onNodeWithTag(HealthPageTags.HEADLINE).assertTextEquals(if (p == HealthBoard.SUMMARY) "Not read" else HealthBoard.label(p))
            compose.onNodeWithTag(HealthPageTags.STAMP).assertTextEquals(if (p == HealthBoard.SEC) "not read" else "reading...")   // #2206 Sec has no source to read
            compose.onNodeWithTag(HealthPageTags.filter(Tone.UP)).assertTextEquals("Up 0")
            compose.onNodeWithTag(HealthPageTags.filter(Tone.DOWN)).assertTextEquals("Down 0")
        }
    }
}
