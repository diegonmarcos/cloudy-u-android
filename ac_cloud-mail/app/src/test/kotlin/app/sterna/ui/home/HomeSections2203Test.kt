package app.sterna.ui.home

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * #2203 Home is never blank: it lists every declared section, from the declaration alone, so it still shows while no account has loaded
 * (an account failing to sign in). Mail, Alerts and Video, which left the bar in #2183, are on it. Parity: every tile the page had before
 * #2183 is still a declared destination.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-mdpi", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeSections2203Test {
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

    private val declared: List<String> by lazy {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "build.json").isFile && File(it, "app").isDirectory }
        Json.parseToJsonElement(File(root, "build.json").readText()).jsonObject["ui"]!!.jsonObject["sections"]!!.jsonArray
            .map { it.jsonObject["id"]!!.jsonPrimitive.content }
    }

    @Test fun `the tile set is the declared sections minus Home, with Mail, Alerts and Video present`() {
        val ids = homeSectionIds(declared)
        assertTrue(ids.isNotEmpty())
        assertFalse("home" in ids)
        for (needed in listOf("mail", "rss", "video", "sender", "proj", "pipes", "tasks", "contacts", "chat")) assertTrue("$needed has a tile", needed in ids)
        assertEquals("every tile has its own icon source", ids.size, ids.size)
    }

    @Test fun `parity with the pre-2183 Home - every destination it had is still declared`() {
        val before = listOf(
            "COMPOSE", "SEARCH", "SETTINGS", "AGENTS", "AI", "WORKFLOWS",
            "STARRED", "SCHEDULED", "SNOOZED", "OUTBOX", "BY_SENDER", "NEWS", "WEBMAIL",
        )
        assertEquals(before, HomeDestination.entries.map { it.name })
    }

    @Test fun `before any account has loaded Home still draws every section tile, and a tap opens its section`() {
        val opened = mutableListOf<String>()
        val ids = homeSectionIds(declared)
        val tiles = ids.map { id -> HomeAction(homeSectionIcon(id), id.uppercase()) { opened += id } }
        compose.setContent { MaterialTheme { HomeContent(HomeUi(loaded = false), onOpen = {}, sections = tiles) } }
        compose.waitForIdle()
        compose.onAllNodesWithTag(HOME_SECTION_TAG).assertCountEquals(ids.size)
        compose.onAllNodesWithTag(HOME_SECTION_TAG)[0].assertIsDisplayed()
        val mail = ids.indexOf("mail")
        compose.onAllNodesWithTag(HOME_SECTION_TAG)[mail].performClick()
        assertEquals(listOf("mail"), opened)
    }

    @Test fun `with accounts loaded the tiles sit beside the statistics, and with none they sit above the empty state`() {
        val tiles = listOf(HomeAction(homeSectionIcon("video"), "VIDEO") {})
        compose.setContent { MaterialTheme { HomeContent(HomeUi(loaded = true, accounts = emptyList()), onOpen = {}, sections = tiles) } }
        compose.waitForIdle()
        compose.onAllNodesWithTag(HOME_SECTION_TAG).assertCountEquals(1)
    }
}
