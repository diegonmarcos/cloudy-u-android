package app.sterna.ui.intel

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2214 M9-M11 the Intelligence section's nav shape: declared in build.json::ui with three groups of three pages (Smart Folders,
 * Search, OpenRouter) that [IntelPages] mirrors, off the bar and opened from the dropdown (offBarItem), one route `intel` served
 * by SternaApp, its pages row options of that route (never routes), drawn on the shared NavBarTopSecondRows like the tag pages.
 */
class IntelNav2214Test {
    private val root: File by lazy {
        generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "build.json").isFile && File(it, "app").isDirectory }
    }
    private val ui: JsonObject by lazy { Json.parseToJsonElement(File(root, "build.json").readText()).jsonObject["ui"]!!.jsonObject }
    private val section: JsonObject by lazy {
        ui["sections"]!!.jsonArray.map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == IntelPages.SECTION }
    }
    private fun src(path: String) = File(root, "app/src/main/kotlin/app/sterna/$path").readText()

    @Test fun `the section declares the three rows IntelPages mirrors`() {
        val groups = section["groups"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("Smart Folders", "Search", "OpenRouter"), groups.map { it["label"]!!.jsonPrimitive.content })
        assertEquals(IntelPages.ROWS, groups.map { g -> g["pages"]!!.jsonArray.map { it.jsonPrimitive.content } })
        assertEquals(IntelPages.ALL, section["pages"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content })
        assertEquals("horizontal_two_rows", section["nav_mode"]!!.jsonPrimitive.content)
    }

    @Test fun `the page labels are the plan's`() {
        val labels = section["pages"]!!.jsonArray.map { it.jsonObject["label"]!!.jsonPrimitive.content }
        assertEquals(listOf("Folder design", "ML libs & models", "Costs", "Semantic", "Knowledge graph", "Models & costs", "Token", "Budgets", "Spend"), labels)
    }

    @Test fun `it is off the bar and its first page is the served route`() {
        assertFalse(ui["bottom_nav"]!!.jsonArray.map { it.jsonPrimitive.content }.contains(IntelPages.SECTION))
        assertEquals(IntelPages.SECTION, section["pages"]!!.jsonArray[0].jsonObject["id"]!!.jsonPrimitive.content)
        assertFalse(section["pages"]!!.jsonArray[0].jsonObject.containsKey("action"))
        val app = src("ui/SternaApp.kt")
        assertTrue(app.contains("composable(\"intel\") { app.sterna.ui.intel.IntelRoute(nav) }"))
        IntelPages.ALL.drop(1).forEach { assertFalse("$it is a row option, not a route", app.contains("composable(\"$it\")")) }
    }

    @Test fun `the dropdown opens the section through offBarItem and never navigates to a page id`() {
        val bar = src("ui/MailBottomNav.kt")
        assertTrue(bar.contains("!app.sterna.ui.intel.IntelPages.isSection(e.sectionId)"))
        assertTrue(bar.contains("?: offBarItem(e.sectionId)?.let { item ->"))
        assertTrue(bar.contains("\"intel\" -> R.string.nav_bar_intel"))
    }

    @Test fun `the rows are the shared NavBarTopSecondRows inside the shared bar`() {
        val route = src("ui/intel/IntelRoute.kt")
        assertTrue(route.contains("import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRows"))
        assertTrue(route.contains("BottomNavBar(nav = nav, currentRoute = IntelPages.SECTION)"))
        assertTrue(route.contains("mailNav.section(IntelPages.SECTION)"))
    }

    @Test fun `the app never changes a switch or starts a reindex`() {
        val sources = File(root, "app/src/main/kotlin/app/sterna/intel").listFiles()!!.map { it.readText() } +
            File(root, "app/src/main/kotlin/app/sterna/ui/intel").listFiles()!!.map { it.readText() }
        sources.forEach { s ->
            assertFalse(s.contains("intel(\"switches\")") || s.contains("/v1/intel/switches") || s.contains("intel(\"reindex\")"))
        }
    }

    @Test fun `the app holds no key and draws only held and last four`() {
        val content = src("ui/intel/IntelPageContent.kt")
        assertTrue(content.contains("DecisionsLink.openKeySettings(context, \"openrouter\", context.packageName)"))
        listOf("revealAiKey", "keys_put", "/v1/admin/keys/").forEach { k ->
            assertFalse(k, (src("intel/IntelRepository.kt") + content).contains(k))
        }
    }
}
