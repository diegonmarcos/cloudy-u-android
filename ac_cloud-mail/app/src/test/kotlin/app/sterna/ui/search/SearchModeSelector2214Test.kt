package app.sterna.ui.search

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.sterna.intel.IntelJson
import app.sterna.intel.SearchMode
import app.sterna.intel.SearchModes
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * #2214 M10 the search box's mode selector: Keyword | Semantic | Hybrid | Graph are ALL drawn; while search_semantic is off,
 * Semantic and Hybrid are grey (disabled, not hidden) with the reason written under the row, and a tap on them does nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-mdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchModeSelector2214Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _: Description ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    /** search_semantic off, search_graph on: the live state while the gateway memory fix is pending. */
    private val status = IntelJson.status(JSONObject("""{"service":"cloud-mail-intel-api","spend_usd":0,"modules":{
        "search_semantic":{"switch":false,"health":"off","counters":{}},
        "search_graph":{"switch":true,"health":"ok","counters":{}}}}"""))

    @Test fun `semantic and hybrid are grey with the reason and graph and keyword stay pickable`() {
        val modes = SearchModes.availability(status)
        val picked = mutableListOf<SearchMode>()
        compose.setContent { MaterialTheme { SearchModeSelector(modes, SearchMode.KEYWORD, null) { picked += it } } }
        compose.onNodeWithTag("$SEARCH_MODE_TAG-keyword").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithTag("$SEARCH_MODE_TAG-semantic").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithTag("$SEARCH_MODE_TAG-hybrid").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithTag("$SEARCH_MODE_TAG-graph").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("semantic, hybrid: search_semantic is switched off").assertIsDisplayed()
        compose.onNodeWithTag("$SEARCH_MODE_TAG-hybrid").performClick()
        compose.onNodeWithTag("$SEARCH_MODE_TAG-graph").performClick()
        assertEquals(listOf(SearchMode.GRAPH), picked)
    }

    @Test fun `an unreachable service greys out every mode but keyword and says why`() {
        val modes = SearchModes.availability(null)
        compose.setContent { MaterialTheme { SearchModeSelector(modes, SearchMode.KEYWORD, "Keyword search: graph answered unreachable") {} } }
        listOf("semantic", "hybrid", "graph").forEach { compose.onNodeWithTag("$SEARCH_MODE_TAG-$it").assertIsDisplayed().assertIsNotEnabled() }
        compose.onNodeWithText("semantic, hybrid, graph: ${SearchModes.UNREACHABLE}").assertIsDisplayed()
        compose.onNodeWithText("Keyword search: graph answered unreachable").assertIsDisplayed()
    }

    @Test fun `every mode is offered and the fallback is keyword with a note`() {
        val modes = SearchModes.availability(status)
        assertEquals(SearchMode.values().toList(), modes.map { it.mode })
        assertEquals(SearchMode.KEYWORD to "Keyword search: search_semantic is switched off", SearchModes.effective(SearchMode.HYBRID, modes))
        assertEquals(SearchMode.GRAPH to null, SearchModes.effective(SearchMode.GRAPH, modes))
    }

    @Test fun `hits are the service's mail ids in its order`() {
        assertEquals(listOf("e2", "e1"), SearchModes.hitIds(SearchMode.SEMANTIC, JSONObject("""{"results":[{"email_id":"e2"},{"email_id":"e1"},{"email_id":"e2"}]}""")))
        assertEquals(listOf("t9"), SearchModes.hitIds(SearchMode.GRAPH, JSONObject("""{"threads":[{"thread_id":"x","last_email_id":"t9"}]}""")))
    }

    @Test fun `the screen draws the selector from the view model and a grey mode cannot be set`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "build.json").isFile && File(it, "app").isDirectory }
        val screen = File(root, "app/src/main/kotlin/app/sterna/ui/search/SearchScreen.kt").readText()
        val vm = File(root, "app/src/main/kotlin/app/sterna/ui/search/SearchViewModel.kt").readText()
        assertTrue(screen.contains("SearchModeSelector(\n                modes = modes,"))
        assertTrue(screen.contains("enabled = a.available,"))
        assertTrue(vm.contains("if (_modes.value.firstOrNull { it.mode == m }?.available != true) return"))
        assertTrue(vm.contains("app.sterna.intel.SearchModes.effective(_mode.value, _modes.value)"))
    }
}
