package com.diegonmarcos.cloudme

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * #2490 build.json::web.unavailable against the page files: every page whose screen is the phone itself is declared with a reason,
 * and nothing else is. A page that hosts another page's file counts as that page.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class Unavailable2490Test {
    private val phoneOnly = setOf("backup", "cache_manager", "profile_tab", "account_page")
    private val build = JSONObject(File("../build.json").readText())

    private fun fragments(file: File): List<JSONObject> = if (!file.isFile) emptyList()
    else JSONArray(file.readText()).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.filter { it.optString("kind") == "fragment" }

    private fun phoneOnly(file: File): Boolean = fragments(file).any {
        if (it.optString("id") == "hosted_page") phoneOnly(File("../data/ui/${it.optString("section")}/${it.optString("page")}.json"))
        else it.optString("id") in phoneOnly
    }

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

    private fun pages(section: String, list: JSONArray, under: String): List<Pair<String, File>> = list.objects().flatMap { p ->
        val id = p.getString("id")
        p.optJSONArray("pages")?.let { pages(section, it, "$under$id/") } ?: listOf(id to File("../data/ui/$section/$under$id.json"))
    }

    @Test fun `every page that is the phone itself is declared, with a reason, and no other`() {
        val declared = build.getJSONObject("web").getJSONArray("unavailable").objects()
        val all = build.getJSONObject("ui").getJSONArray("sections").objects().flatMap { s -> s.optJSONArray("pages")?.let { pages(s.getString("id"), it, "") }.orEmpty() }
        val expected = all.filter { phoneOnly(it.second) }.map { it.first }.toSet()
        assertTrue("no phone-only page found", expected.isNotEmpty())
        assertEquals(expected.sorted(), declared.map { it.getString("page") }.sorted())
        declared.forEach { assertTrue("${it.getString("page")} has no reason or seam", it.getString("reason").length > 20 && it.getString("seam").isNotBlank()) }
    }

    @Test fun `the web reads the declaration it is given`() {
        val read = unavailableReasons(build.getJSONObject("web").getJSONArray("unavailable").toString())
        assertEquals(build.getJSONObject("web").getJSONArray("unavailable").length(), read.size)
        assertEquals("build.json::web.unavailable", build.getJSONObject("web").getJSONObject("docs").getString("unavailable.json"))
    }
}
