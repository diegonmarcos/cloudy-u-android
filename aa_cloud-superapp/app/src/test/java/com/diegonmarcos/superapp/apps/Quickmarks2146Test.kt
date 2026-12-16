package com.diegonmarcos.superapp.apps

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2146 Phone > Quickmarks: every group declares a real-object icon (build.json phone_app_groups[].icon_obj) that exists as a VectorDrawable
 * with a source SVG beside it, is distinct per group, is never the folder icon, and the page reads it from the declaration. Nothing declared
 * before is lost (group titles and folder labels are pinned against the #1956 baseline). The quickmarks-2146-mutation workflow breaks each
 * property once and reads the named test from the XML.
 */
class Quickmarks2146Test {
    private val app = File(System.getProperty("user.dir"), "..")
    private val bj = JSONObject(File(app, "build.json").readText())
    private val sections: JSONArray = bj.getJSONObject("ui").getJSONArray("sections")
    private fun objs(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) }
    private val phone = objs(objs(sections).first { it.has("phone_app_groups") }.getJSONArray("phone_app_groups"))
    private val drawables = File(app, "app/src/main/res/drawable")
    private val svgs = File(app, "app/src/main/svg/quickmarks-objects")
    private val declared = phone.associate { it.getString("title") to it.optString("icon_obj") }

    @Test fun `every quickmarks group declares an object icon`() {
        assertEquals(emptyList<String>(), declared.filterValues { it.isBlank() }.keys.toList())
        assertEquals(9, declared.size)
    }

    @Test fun `every declared object icon exists as a drawable with a source svg`() {
        val missing = declared.values.filter { it.isNotBlank() }.filter { !File(drawables, "$it.xml").isFile || !File(svgs, it.removePrefix("ic_qm_obj_") + ".svg").isFile }
        assertEquals(emptyList<String>(), missing)
        for (n in declared.values) assertTrue(n, File(drawables, "$n.xml").readText().let { it.contains("<vector") && it.contains("android:pathData") })
    }

    @Test fun `no quickmarks group falls back to the folder icon`() {
        val folderish = declared.filterValues { it.isBlank() || it == "ic_p_folder" || it.contains("folder", ignoreCase = true) || !it.startsWith("ic_qm_obj_") }
        assertEquals(emptyMap<String, String>(), folderish)
    }

    @Test fun `every group has its own distinct object`() {
        assertEquals(declared.values.size, declared.values.toSet().size)
    }

    @Test fun `object icons are multi-colour layered artwork`() {
        val flat = declared.values.filter { n -> File(drawables, "$n.xml").readText().let { x ->
            Regex("<path ").findAll(x).count() < 8 || Regex("#[0-9A-Fa-f]{6,8}").findAll(x).map { it.value.uppercase() }.toSet().size < 5 } }
        assertEquals(emptyList<String>(), flat)
    }

    @Test fun `the page reads the icon from the declaration and not from code`() {
        val k = File(app, "app/src/main/java/com/diegonmarcos/superapp/apps/SuitePhoneAppsFragment.kt").readText()
        assertTrue(k.contains("o.optString(\"icon_obj\")"))
        assertTrue(k.contains("GroupHeading(group.title, group.iconObj)"))
        assertTrue("no object drawable is named in Kotlin", !k.contains("ic_qm_obj_"))
    }

    @Test fun `every folder tile shows its group object and never the folder glyph`() {
        val k = File(app, "app/src/main/java/com/diegonmarcos/superapp/apps/SuitePhoneAppsFragment.kt").readText()
        assertTrue(k.contains("LocalGroupObject provides group.iconObj"))
        assertTrue("the object is drawn before any other face", k.indexOf("if (objRes != 0) Image(") in 1 until k.indexOf("else if (cover?.icon != null)"))
        val noObject = phone.filter { g -> objs(g.optJSONArray("folders")).isNotEmpty() && g.optString("icon_obj").isBlank() }.map { it.getString("title") }
        assertEquals(emptyList<String>(), noObject)
    }

    @Test fun `every group and folder declared before is still present`() {
        val before = JSONObject(File(app, "test/data/phone-quickmarks-before-1956.json").readText()).getJSONObject("folders")
        val labels = phone.flatMap { g -> objs(g.optJSONArray("folders")).map { g.getString("title") + "/" + it.getString("label") } }.toSet()
        val renamed = mapOf("Data/Agenda" to "Data/Tasks")
        val lost = before.keys().asSequence().filter { (renamed[it] ?: it) !in labels }.toList()
        assertEquals(emptyList<String>(), lost)
    }
}
