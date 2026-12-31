package com.diegonmarcos.cloudsuperintel

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** #2503 The Code section as the app decodes it lists exactly Cloud Code's top nav, read from Cloud Code's own build.json. */
class CodeLinksTest {
    private val cloudCode = JSONObject(File("../../ac_cloud-code/build.json").readText())
    private val ui = cloudCode.getJSONObject("ui")

    private fun strings(key: String): List<String> = ui.getJSONArray(key).let { a -> (0 until a.length()).map { a.getString(it) } }

    private fun entry(id: String): JSONObject = ui.getJSONArray("sections").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("id") == id } }

    @Test fun theTwoListsMatch() {
        val top = strings("bottom_nav") + strings("parent_pages")
        val code = CodeLinks.fromSections(Data.sectionsJson())
        assertEquals(top.map { entry(it).getString("label") }, code.pages.map { it.label })
        assertEquals(top.map { "acode://page/$it" }, code.pages.map { it.link })
        assertEquals(
            top.map { id ->
                val p = entry(id).optJSONArray("pages")
                (0 until (p?.length() ?: 0)).map { "acode://page/" + p!!.getJSONObject(it).getString("id") }
            },
            code.pages.map { c -> c.children.map { it.link } },
        )
        assertEquals(cloudCode.getJSONObject("android").getString("application_id"), code.app)
    }
}
