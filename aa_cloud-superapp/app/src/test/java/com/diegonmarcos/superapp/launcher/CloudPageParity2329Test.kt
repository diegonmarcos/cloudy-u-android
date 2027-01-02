package com.diegonmarcos.superapp.launcher

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * #2329 owner correction: Cloud ▸ Apps ▸ Quickmarks is as it was before 879c610da8. Every group and tile of that commit's parent is
 * still declared in the same order (#2369 moved Browser to Primary), the page draws the declarations with no star and no Removed list,
 * and a cloud-quickmarks.json left on a phone is neither read nor touched.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
class CloudPageParity2329Test : KitPageHarness() {
    private val groups get() = Sections.byId("cloud")!!.tileGroups

    @Test fun `every group and tile from before is still declared in the same order`() {
        val before = JSONObject(File(System.getProperty("user.dir"), "../test/data/cloud-page-before-2329.json").readText()).getJSONArray("groups")
        val now = groups.associate { g -> g.title to g.tiles.map { it.id } }
        val titles = (0 until before.length()).map { before.getJSONObject(it).getString("title") }
        assertEquals(titles, groups.map { it.title }.filter { it in titles })
        for (i in 0 until before.length()) {
            val g = before.getJSONObject(i)
            val title = g.getString("title")
            val was = g.getJSONArray("tiles").let { a -> (0 until a.length()).map { a.getString(it) } }
                .filterNot { it == "browser" && title == "Data" }
                .filterNot { it == "ai-chat" }   // #2503 the bare Telegram link left AGI (Cloud SI > Topics > Telegram)
                .filterNot { it == "kg-store" }   // #2502 Cloud KG Store retired into Cloud Search
                .filterNot { title == "AGI" && it in setOf("tools-small-llms", "agi-sep-1", "agi-sep-3") }   // #2543 owner order: Tools left (retiring, #2542) and one divider is left
                .filterNot { it == "lnktree-sep-2" && title == "Projects" }   // #2500 Zirkusverse joins FinTerm, BioMed, CAD: the divider before it is gone, every tile stays
                .map { if (it == "circusverse") "zirkusverse" else it }   // #2500 the placeholder became the Zirkusverse app
            // #2543 owner order: AGI reads Search Code SI | MyTerm. Termnix Termux; every other tile stays, in the new order (pinned by WebyServicesRowTest)
            if (title == "AGI") assertEquals(title, was.toSet(), now.getValue(title).filter { it in was }.toSet().also { assertEquals(listOf("search", "code", "si", "agi-sep-2", "drive", "ai-tmx", "ai-termux"), now.getValue(title)) })
            else assertEquals(title, was, now.getValue(title).filter { it in was })
        }
        assertEquals("browser", now.getValue("Primary").first())
    }

    @Test fun `the page draws no star and no Removed list, and ignores the file the star version left`() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val left = File(ctx.filesDir, "launcher/cloud-quickmarks.json").apply { parentFile!!.mkdirs(); writeText("""{"removed":["extapp:cloud-nav"]}""") }
        showKit { GroupedTilesPage("cloud") {} }
        compose.onAllNodesWithTag(GroupedTilesFragment.tileTag("extapp:cloud-nav")).assertCountEquals(1)
        for (g in groups) {
            compose.onNodeWithTag(GroupedTilesFragment.TAG_LIST).performScrollToNode(hasTestTag(GroupedTilesFragment.groupTag(g.title)))
            compose.onAllNodesWithText("★").assertCountEquals(0)
        }
        compose.onAllNodesWithText("Removed (", substring = true).assertCountEquals(0)
        assertEquals("""{"removed":["extapp:cloud-nav"]}""", left.readText())
    }
}
