package com.diegonmarcos.cloudshopping

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** #2463 field parity of the Kotlin Multiplatform port: every field of shop.json and every declared nav entry, read as org.json reads them. */
class KmpParityTest {
    private fun objects(a: JSONArray?): List<JSONObject> = (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) }

    private fun tabs(a: JSONArray?): List<Tab> = objects(a).map { o ->
        Tab(o.getString("id"), o.optString("label"), o.optString("icon"), o.optString("tag"), o.optString("group"), o.optBoolean("deal"), o.optInt("min_discount"))
    }

    private fun items(a: JSONArray?): List<Item> = objects(a).map { o ->
        val tags = o.optJSONArray("tags")
        Item(
            o.getString("id"), o.optString("title"), o.optString("subtitle"), o.getDouble("price"), o.optString("unit"),
            if (o.has("old_price")) o.getDouble("old_price") else null, (0 until (tags?.length() ?: 0)).map { tags!!.getString(it) },
        )
    }

    @Test fun everyFieldOfTheShopDataIsRead() {
        val text = File("src/debug/assets/shop/shop.json").readText()
        val root = JSONObject(text)
        val pages = root.getJSONObject("pages")
        val expected = ShopData(
            root.getJSONObject("chrome").optBoolean("bottom_labels", true),
            root.getJSONObject("chrome").optString("currency"),
            tabs(root.getJSONObject("search").getJSONArray("tabs")),
            pages.keys().asSequence().toList().associateWith { id ->
                val p = pages.getJSONObject(id)
                PageData(p.optString("kind", Shop.KIND_LIST), tabs(p.optJSONArray("tabs")), items(p.optJSONArray("items")))
            },
        )
        assertEquals(expected, Shop.parse(text))
    }

    @Test fun theBakedNavigationIsTheDeclaredOne() {
        val ui = JSONObject(File("../build.json").readText()).getJSONObject("ui")
        assertEquals(Data.bottomNav(), Decl.nav.bottomNav)
        assertEquals(ui.getString("default_section"), Decl.nav.defaultSection)
        assertEquals(objects(ui.getJSONArray("sections")).map { it.getString("id") to it.optString("label") }, Decl.nav.sections.map { it.id to it.label })
        val shop = requireNotNull(Decl.nav.section(Decl.SECTION_SHOP))
        val declared = objects(ui.getJSONArray("sections")).first { it.getString("id") == Decl.SECTION_SHOP }
        assertEquals(
            objects(declared.getJSONArray("pages")).map { Triple(it.getString("id"), it.optString("label"), it.optString("icon")) }.toSet(),
            shop.allPages().map { Triple(it.id, it.label, it.icon) }.toSet(),
        )
        assertEquals(Data.groupOf(), Decl.groupOf())
    }
}
