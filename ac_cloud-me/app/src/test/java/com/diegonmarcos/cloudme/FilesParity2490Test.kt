package com.diegonmarcos.cloudme

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.serialization.json.JsonObject
import org.json.JSONArray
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
import java.io.File

/**
 * #2490 field parity of the file tree moved to commonMain: the rules of the Android screen it replaced are kept here as they were,
 * and both walk the real data/files tree under every declared files fragment; then the shared view draws what they name.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h2000dp")
class FilesParity2490Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** The test application declares no activity: the host of the compose rule is added before the rule starts it. */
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

    private val tree = File("../data/files")
    private val source = object : FileSource {
        override fun list(path: String): List<String> = File(tree, path).list()?.toList().orEmpty()
        override fun text(path: String): String = File(tree, path).readText()
    }
    // #2536 ID draws the wallet records as cards now: the files fragments the removed pages declared are read from the before-fixture
    private val blocks: List<JSONObject> = JSONObject(File("../test/fixtures/id-pay-before-2536.json").readText()).getJSONObject("pages")
        .let { pages -> pages.keys().asSequence().sorted().map { pages.getJSONArray(it) }.toList() }
        .flatMap { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
        .filter { it.optString("kind") == "fragment" && it.optString("id") == "files" }

    private fun decl(block: JSONObject) = FilesDecl.of(parseJson(block.toString()) as JsonObject)

    @Test fun `every folder lists, counts, labels and titles as before`() {
        assertTrue("no page declares a files fragment", blocks.isNotEmpty())
        var files = 0
        blocks.forEach { block ->
            val decl = decl(block)
            val root = block.optString("root")
            val order = block.optJSONArray("order").let { a -> (0 until (a?.length() ?: 0)).map { a!!.optString(it) } }
            val labels = block.optJSONObject("labels")?.let { o -> o.keys().asSequence().associateWith { o.optString(it) } }.orEmpty()
            assertEquals(root, decl.root)
            fun walk(path: String) {
                val full = if (path.isEmpty()) root else "$root/$path"
                val entries = decl.entries(source, full)
                assertEquals("entries of $full", oldList(full, order), entries)
                assertEquals("records under $full", oldCount(full, order), decl.leaves(source, full))
                assertEquals("crumb of $full", oldCrumb(root, path, labels), decl.crumb(path))
                if (entries == null) files++
                entries?.forEach { name ->
                    assertEquals("label of $name", oldLabel(name, labels), decl.label(name))
                    walk(if (path.isEmpty()) name else "$path/$name")
                }
            }
            walk("")
        }
        assertTrue("the walk read no file", files > 0)
    }

    @Test fun `the shared view draws each entry with its count, opens folders and shows a file`() {
        val block = blocks.first { it.optString("root") == "wallet" }
        val decl = decl(block)
        var path by mutableStateOf("")
        compose.setContent { FilesView(decl, source, path, { path = it }) }
        compose.onNodeWithText("Pay").assertExists()
        compose.onNodeWithText("Vcards").assertExists()
        compose.onNodeWithText("IDs").performClick()
        assertEquals("ids", path)
        compose.onNodeWithText("↑  ${decl.label("wallet")}  ›  IDs").performClick()
        assertEquals("", path)

        val card = source.list("wallet/vcards").sorted().first()
        compose.onNodeWithText("Vcards").performClick()
        compose.onNodeWithText(decl.label(card)).performClick()
        assertEquals("vcards/$card", path)
        compose.onNodeWithText(card).assertExists()
        compose.onNodeWithText(source.text("wallet/vcards/$card")).assertExists()
    }

    // ── the code this replaced, verbatim but for reading a directory in place of AssetManager ──
    private fun oldList(p: String, order: List<String>): List<String>? {
        val names = source.list(p)
        if (names.isEmpty() && p.substringAfterLast('/').contains('.')) return null
        return names.sortedWith(compareBy<String>({ rank(order, it) }, { it.lowercase() }))
    }

    private fun rank(order: List<String>, name: String): Int =
        order.indexOf(name.substringBeforeLast('.')).let { if (it < 0) order.size else it }

    private fun oldCount(p: String, order: List<String>): Int {
        val names = oldList(p, order) ?: return 1
        return names.sumOf { oldCount("$p/$it", order) }
    }

    private fun oldLabel(name: String, labels: Map<String, String>): String {
        val bare = name.substringBeforeLast('.')
        return labels[bare] ?: bare.replace('_', ' ').replace('-', ' ').replaceFirstChar { it.uppercase() }
    }

    private fun oldCrumb(root: String, path: String, labels: Map<String, String>): String =
        (listOf(oldLabel(root.substringAfterLast('/'), labels)) + path.split('/').filter { it.isNotEmpty() }.map { oldLabel(it, labels) })
            .joinToString("  ›  ")
            .let { if (path.isEmpty()) it else "↑  $it" }
}
