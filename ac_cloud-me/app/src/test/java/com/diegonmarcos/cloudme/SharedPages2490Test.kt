package com.diegonmarcos.cloudme

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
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
 * #2490 field parity of the pages the APK and the web page draw with the same commonMain code: every text field of every declared block of a
 * shared kind is on screen, every `fragment web` block keeps its address and its views, and every bundled page it names is served to the web.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SharedPages2490Test {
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

    /** The app directory's page files, as blocks. */
    private fun pages(): List<Pair<String, List<JsonObject>>> {
        val app = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "data/ui").isDirectory }
        return java.io.File(app, "data/ui").walkTopDown().filter { it.extension == "json" }.sortedBy { it.path }.mapNotNull { f ->
            (parseJson(f.readText()) as? JsonArray)?.let { f.relativeTo(app).path to it.filterIsInstance<JsonObject>() }
        }.toList()
    }

    private fun fields(o: JsonObject): List<String> {
        val own = listOf("title", "subtitle", "label", "value", "text", "by").map { o.str(it) } + unmark(o.str("body"))
        val cells = o.list("cells").map { it.text } + o.list("columns").map { it.text }
        val nested = listOf("items", "rows", "links", "meta").flatMap { k -> o.objs(k).flatMap(::fields) } + ((o["link"] as? JsonObject)?.let(::fields) ?: emptyList())
        return (own + cells + nested).filter { it.isNotBlank() }
    }

    @Test fun `every field of every shared block is drawn`() {
        val blocks = pages().flatMap { it.second }.filter { it.str("kind") in SHARED_BLOCK_KINDS }
        assertTrue("no shared block is declared", blocks.size > 20)
        compose.setContent { Column(Modifier.verticalScroll(rememberScrollState())) { blocks.forEach { SharedBlock(it) } } }
        compose.waitForIdle()
        val missing = blocks.flatMap(::fields).distinct().filter { compose.onAllNodesWithText(it, substring = true).fetchSemanticsNodes().isEmpty() }
        assertEquals("fields a page declares and the screen does not show", emptyList<String>(), missing)
    }

    @Test fun `every embedded page keeps its address and views in the browser`() {
        val web = JsonObject(parseJson(BuroLlcTestData.text("build.json")) as JsonObject)["web"] as JsonObject
        val served = (web["static_assets"] as JsonObject)["web"] as JsonArray
        val rules = embedRules((((parseJson(BuroLlcTestData.text("build.json")) as JsonObject)["ui"] as JsonObject)["lnktree_cache"] as JsonObject).toString())
        assertTrue("no embed rule is read", rules.isNotEmpty())
        var seen = 0
        for ((path, blocks) in pages()) for (b in blocks.filter { it.str("kind") == "fragment" && it.str("id") == "web" && it.str("inject").isEmpty() }) {
            seen++
            val e = Embed.of(b, rules)
            val url = b.str("url")
            if (url.startsWith("https://")) assertTrue("$path lost its address: ${e.url}", e.url.substringBefore('?') == url.substringBefore('?'))
            else assertTrue("$path embeds $url, which the web page does not serve", served.any { it.text == "data/web/$url" })
            assertEquals("$path lost a view", b.list("views").map { it.text }.toSet(), e.views.toSet())
        }
        assertTrue("no embedded page is declared", seen > 50)
    }

    @Test fun `the shared QR encoder's codes decode at every length`() {
        val decoder = com.google.zxing.qrcode.decoder.Decoder()
        for (n in listOf(1, 14, 15, 60, 120, 213, 214, 500, 1500)) {
            val s = "https://x.test/".repeat(n / 15 + 1).take(n)
            assertEquals("$n bytes", s, decoder.decode(QrCode.matrix(s)).text)
        }
    }
}
