package com.diegonmarcos.cloudme

import com.diegonmarcos.superapp.vcard.QrCode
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
        val own = listOf("title", "subtitle", "label", "value", "text", "by", "body").map { o.str(it) }
        val cells = o.list("cells").map { it.text } + o.list("columns").map { it.text }
        val nested = listOf("items", "rows", "links", "meta").flatMap { k -> o.objs(k).flatMap(::fields) } + ((o["link"] as? JsonObject)?.let(::fields) ?: emptyList())
        // headings and bodies are drawn with their section markers as plain labels ([unmark])
        return (own.map(::unmark) + cells + nested).filter { it.isNotBlank() }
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

    @Test fun `the photos the web page reads at run time are the ones the APK packs`() {
        val web = JsonObject(parseJson(BuroLlcTestData.text("build.json")) as JsonObject)["web"] as JsonObject
        val remote = web["remote_images"] as JsonObject
        val folder = remote.str("folder")
        assertTrue("the base does not end in the packed folder: ${remote.str("base")}", remote.str("base").endsWith("/ac_cloud-me/$folder/"))
        val page = BuroLlcTestData.text("data/${remote.str("page")}")
        assertTrue("the page no longer names its photo folder", page.contains("var P='${folder.substringAfterLast('/')}/'"))
        val packed = (web["static_assets"] as JsonObject).values.flatMap { (it as JsonArray).map { e -> e.text } }
        assertTrue("$folder is also packed into the web page", folder !in packed)
    }

    @Test fun `the shared QR encoder's codes decode at every length`() {
        val decoder = com.google.zxing.qrcode.decoder.Decoder()
        for (n in listOf(1, 14, 15, 60, 120, 213, 214, 500, 1500)) {
            val s = "https://x.test/".repeat(n / 15 + 1).take(n)
            assertEquals("$n bytes", s, decoder.decode(QrCode.matrix(s)).text)
        }
    }

    @Test fun `every declared ledger is read with all its fields and records`() {
        var seen = 0
        for ((path, blocks) in pages()) for (b in blocks.filter { it.str("kind") == "ledger" }) for (l in b.objs("ledgers")) {
            seen++
            val d = LedgerDef.parse(l)
            assertEquals(path, l.str("collection"), d.collection)
            assertEquals("$path fields", l.objs("fields").map { it.str("id") to it.list("options").map { o -> o.text } }, d.fields.map { it.id to it.options })
            assertEquals("$path records", listOf("builtin", "suggestions", "seed").map { l.objs(it).map { r -> r.keys } }, listOf(d.builtin, d.suggestions, d.seed).map { rows -> rows.map { it.keys } })
            assertEquals("$path buttons", listOf(l.str("move_to"), l.str("move_stamp")), listOf(d.moveTo, d.moveStamp))
        }
        assertTrue("no ledger is declared", seen > 30)
    }

    @Test fun `every Achieves tab draws its declared and seeded done items over an empty store`() {
        val tabs = pages().flatMap { it.second }.filter { it.str("kind") == "ledger" && it.str("view") == "done_plan" }
        assertTrue("no Achieves tab is declared", tabs.size >= 6)
        val store = HashMap<String, LedgerData>()
        val host = LedgerHost({ store[it] ?: LedgerData() }, { name, d -> store[name] = d })
        val ink = androidx.compose.ui.graphics.Color.White
        val palette = com.diegonmarcos.superapp.uikit.KitPalette(MeColors.surface, MeColors.surfaceHigh, ink, MeColors.textDim, MeColors.primary, MeColors.outline, MeColors.onPrimary)
        compose.setContent { com.diegonmarcos.superapp.uikit.CloudKitTheme(palette) { Column(Modifier.verticalScroll(rememberScrollState())) { tabs.forEach { ExperiencesView(it, host) } } } }
        compose.waitForIdle()
        val titles = tabs.flatMap { tab ->
            val defs = tab.objs("ledgers").map { LedgerDef.parse(it) }
            val done = ExperiencesModel.doneDef(defs) ?: return@flatMap emptyList()
            (done.builtin + done.seed).mapNotNull { it[done.fields.first().id] } + tab.str("title")
        }
        val missing = titles.filter { it.isNotBlank() }.distinct().filter { compose.onAllNodesWithText(it, substring = true).fetchSemanticsNodes().isEmpty() }
        assertEquals("items a tab declares and the screen does not show", emptyList<String>(), missing)
    }

    @Test fun `the shared repository tree draws every project of every area page and opens its repositories`() {
        val app = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.first { java.io.File(it, "data/ui").isDirectory }
        val outline = RepoOutline.parse(java.io.File(app, "data/repos/repos.outline.json").readText())
        val ui = (parseJson(BuroLlcTestData.text("build.json")) as JsonObject)["ui"] as JsonObject
        val config = RepoTreeConfig.parse(ui["repo_tree"] as JsonObject)
        val roots = config.shown(outline)
        assertTrue("no area is shown", roots.isNotEmpty())
        var open: Set<String> = roots.flatMap { it.containerCodes() }.toSet()
        val rows = RepoTreeModel(open).rows(roots)
        assertEquals("every repository is a row once all is open", roots.flatMap { it.leaves() }.size, rows.count { it.node.repo != null })
        compose.setContent { RepoTreeView(roots, { open }, { open = it }, {}) }
        compose.waitForIdle()
        assertTrue("the first area is not drawn", compose.onAllNodesWithText(roots.first().label, substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun `every hosted page resolves to a page file, under its containers`() {
        val ui = (parseJson(BuroLlcTestData.text("build.json")) as JsonObject)["ui"] as JsonObject
        val nav = com.diegonmarcos.superapp.bottomnav.NavDecl.parse((ui["sections"] as JsonArray).toString())
        val files = pages().map { it.first }.toSet()
        var seen = 0
        for ((from, blocks) in pages()) for (b in blocks.filter { it.str("id") == "hosted_page" }) {
            seen++
            val (host, id) = b.str("section") to b.str("page")
            val path = "data/ui/" + pagePath(host, nav.section(host)?.path(id).orEmpty(), id) + ".json"
            assertTrue("$from hosts $path, which is no file", path in files)
        }
        assertTrue("no hosted page is declared", seen > 5)
    }
}
