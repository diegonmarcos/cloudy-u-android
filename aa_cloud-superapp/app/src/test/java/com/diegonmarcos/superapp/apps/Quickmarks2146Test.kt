package com.diegonmarcos.superapp.apps

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2146 Phone > Quickmarks: every FOLDER tile declares its own real-object icon (build.json phone_app_groups[].folders[].icon_obj), which exists as a
 * multi-colour VectorDrawable with a source SVG beside it, is distinct per folder and never the folder glyph. The object is the whole tile face (no
 * frame behind it), group headings stay plain text, and the page reads the icon from the declaration. Nothing declared before is lost. The
 * quickmarks-2146-mutation workflow breaks each property once and reads the named test from the XML.
 */
class Quickmarks2146Test {
    private val app = File(System.getProperty("user.dir"), "..")
    private val bj = JSONObject(File(app, "build.json").readText())
    private val sections: JSONArray = bj.getJSONObject("ui").getJSONArray("sections")
    private fun objs(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) }
    private val phone = objs(objs(sections).first { it.has("phone_app_groups") }.getJSONArray("phone_app_groups"))
    private val drawables = File(app, "app/src/main/res/drawable")
    private val svgs = File(app, "app/src/main/svg/quickmarks-objects")
    private val kt = File(app, "app/src/main/java/com/diegonmarcos/superapp/apps/SuitePhoneAppsFragment.kt").readText()
    /** "Group/Folder" to its declared icon_obj ("" = none). Every folder of every group, nothing filtered. */
    private val declared: Map<String, String> = phone.flatMap { g -> objs(g.optJSONArray("folders")).map { g.getString("title") + "/" + it.getString("label") to it.optString("icon_obj") } }.toMap()

    @Test fun `every quickmarks folder declares its own object icon`() {
        assertEquals(emptyList<String>(), declared.filterValues { it.isBlank() }.keys.toList())
        assertEquals(45, declared.size)
    }

    @Test fun `every declared object icon exists as a drawable with a source svg`() {
        val missing = declared.values.filter { it.isNotBlank() }.filter { !File(drawables, "$it.xml").isFile || !File(svgs, it.removePrefix("ic_qm_obj_") + ".svg").isFile }
        assertEquals(emptyList<String>(), missing)
        for (n in declared.values) assertTrue(n, File(drawables, "$n.xml").readText().let { it.contains("<vector") && it.contains("android:pathData") })
    }

    @Test fun `no quickmarks folder falls back to the folder icon`() {
        val folderish = declared.filterValues { it.isBlank() || it == "ic_p_folder" || it.contains("folder", ignoreCase = true) || !it.startsWith("ic_qm_obj_") }
        assertEquals(emptyMap<String, String>(), folderish)
    }

    @Test fun `every folder has its own distinct object`() {
        val dup = declared.entries.groupBy({ it.value }, { it.key }).filterValues { it.size > 1 }
        assertEquals(emptyMap<String, List<String>>(), dup)
    }

    @Test fun `object icons are multi-colour layered artwork`() {
        val flat = declared.values.distinct().filter { n -> File(drawables, "$n.xml").readText().let { x ->
            Regex("<path ").findAll(x).count() < 8 || Regex("#[0-9A-Fa-f]{6,8}").findAll(x).map { it.value.uppercase() }.toSet().size < 5 } }
        assertEquals(emptyList<String>(), flat)
    }

    @Test fun `the page reads each folder icon from its declaration and not from code`() {
        assertTrue(kt.contains("fo.optString(\"icon_obj\")"))
        assertTrue(kt.contains("LocalFolderObject provides folder.iconObj"))
        assertTrue("no object drawable is named in Kotlin", !kt.contains("ic_qm_obj_"))
    }

    @Test fun `every folder tile shows its own object and never the group object or the folder glyph`() {
        assertTrue(!kt.contains("LocalGroupObject"))
        assertTrue("the object is drawn before any other face", kt.indexOf("if (objRes != 0) Image(") in 1 until kt.indexOf("if (cover?.icon != null)"))
        assertTrue(phone.none { it.has("icon_obj") })
    }

    @Test fun `group headings are plain text with no object`() {
        assertTrue(kt.contains("PhoneSubhead(group.title)"))
        assertTrue(!kt.contains("GroupHeading"))
        assertTrue(!kt.contains("groupobj"))
    }

    @Test fun `a folder tile draws its object alone with no frame or background behind it`() {
        val face = kt.substringAfter("qm2146:frameless-begin").substringBefore("qm2146:frameless-end")
        assertTrue(face.contains("Image(painterResource(objRes)"))
        for (bad in listOf("background(", "border(", "clip(", "padding(", "Box(", "surface")) assertTrue("frame piece $bad behind the object", !face.contains(bad))
    }

    @Test fun `every group and folder declared before is still present`() {
        val before = JSONObject(File(app, "test/data/phone-quickmarks-before-1956.json").readText()).getJSONObject("folders")
        val labels = phone.flatMap { g -> objs(g.optJSONArray("folders")).map { g.getString("title") + "/" + it.getString("label") } }.toSet()
        val renamed = mapOf("Data/Agenda" to "Data/Tasks")
        val lost = before.keys().asSequence().filter { (renamed[it] ?: it) !in labels }.toList()
        assertEquals(emptyList<String>(), lost)
    }
}
