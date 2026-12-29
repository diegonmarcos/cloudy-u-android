package com.diegonmarcos.cloudshopping

import com.diegonmarcos.fleet.platform.FleetFmt
import kotlin.math.roundToInt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** One filter tab of a page (assets/shop/shop.json): which items it keeps. A tab naming no filter keeps everything. */
data class Tab(
    val id: String, val label: String, val icon: String,
    val tag: String = "", val group: String = "", val deal: Boolean = false, val minDiscount: Int = 0,
)

/** One mock listing: a price, an optional earlier price (a deal when above the price) and the tags the tabs filter by. */
data class Item(
    val id: String, val title: String, val subtitle: String, val price: Double, val unit: String,
    val oldPrice: Double?, val tags: List<String>,
) {
    val discount: Int get() = Shop.discount(price, oldPrice)
    val isDeal: Boolean get() = discount > 0
}

/** The data of one page: `feed` aggregates the deals of every other page, `list` shows [items]. */
data class PageData(val kind: String, val tabs: List<Tab>, val items: List<Item>)

/** A row on screen: the item and the page it comes from. */
data class Row(val pageId: String, val item: Item)

data class ShopData(
    val bottomLabels: Boolean, val currency: String, val searchTabs: List<Tab>, val pages: Map<String, PageData>,
)

/** The mock data and what is done with it: parse, filter, aggregate the Feed, search. Pure, so the JVM suite covers it. */
object Shop {
    const val KIND_FEED = "feed"
    const val KIND_LIST = "list"

    fun parse(json: String): ShopData {
        val root = Json.parseToJsonElement(json).jsonObject
        val chrome = root.obj("chrome") ?: JsonObject(emptyMap())
        val pages = LinkedHashMap<String, PageData>()
        for ((id, e) in root.obj("pages").orEmpty()) {
            val p = e.jsonObject
            pages[id] = PageData(p.str("kind") ?: KIND_LIST, tabs(p["tabs"]), items(p["items"]))
        }
        return ShopData(
            chrome.bool("bottom_labels", true), chrome.str("currency").orEmpty(),
            tabs(root.obj("search")?.get("tabs")), pages,
        )
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.bool(key: String, default: Boolean): Boolean = str(key)?.lowercase()?.toBooleanStrictOrNull() ?: default
    private fun JsonObject.id(): String = requireNotNull(str("id")) { "shop.json: no id in $this" }
    private fun JsonObject.number(key: String): Double = requireNotNull(str(key)?.toDoubleOrNull()) { "shop.json: $key is not a number in $this" }
    private fun objects(a: JsonElement?): List<JsonObject> = (a as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun tabs(a: JsonElement?): List<Tab> = objects(a).map { o ->
        Tab(
            o.id(), o.str("label").orEmpty(), o.str("icon").orEmpty(), o.str("tag").orEmpty(), o.str("group").orEmpty(),
            o.bool("deal", false), o.str("min_discount")?.toDoubleOrNull()?.toInt() ?: 0,
        )
    }

    private fun items(a: JsonElement?): List<Item> = objects(a).map { o ->
        Item(
            o.id(), o.str("title").orEmpty(), o.str("subtitle").orEmpty(), o.number("price"), o.str("unit").orEmpty(),
            if ("old_price" in o) o.number("old_price") else null,
            (o["tags"] as? JsonArray).orEmpty().map { (it as JsonPrimitive).content },
        )
    }

    /** The whole-percent saving of [price] against [old]; 0 when there is no earlier price or it is not above the price. */
    fun discount(price: Double, old: Double?): Int =
        if (old == null || old <= 0.0 || old <= price) 0 else ((old - price) / old * 100.0).roundToInt()

    /** True when [item] of a page in [group] passes every filter [tab] names. */
    fun keeps(tab: Tab, item: Item, group: String): Boolean =
        (tab.tag.isEmpty() || tab.tag in item.tags) && (tab.group.isEmpty() || tab.group == group) &&
            (!tab.deal || item.isDeal) && (tab.minDiscount <= 0 || item.discount >= tab.minDiscount)

    private fun selected(tabs: List<Tab>, tabId: String?): Tab = tabs.firstOrNull { it.id == tabId } ?: tabs.firstOrNull() ?: Tab("", "", "")

    /** A list page's rows under one of its tabs, in the data's order. */
    fun rows(data: ShopData, pageId: String, tabId: String?, groupOf: Map<String, String>): List<Row> {
        val page = data.pages[pageId] ?: return emptyList()
        val tab = selected(page.tabs, tabId)
        return page.items.filter { keeps(tab, it, groupOf[pageId].orEmpty()) }.map { Row(pageId, it) }
    }

    /** Every deal of every page, the biggest saving first, under one of the Feed's tabs. */
    fun feed(data: ShopData, pageId: String, tabId: String?, groupOf: Map<String, String>): List<Row> {
        val tab = selected(data.pages[pageId]?.tabs.orEmpty(), tabId)
        return data.pages.filter { it.value.kind == KIND_LIST }.flatMap { (id, p) ->
            p.items.filter { it.isDeal && keeps(tab, it, groupOf[id].orEmpty()) }.map { Row(id, it) }
        }.sortedByDescending { it.item.discount }
    }

    /** Every item of every page whose title, subtitle or tag holds [query] (case-insensitive, each word), under one of the Search tabs. */
    fun search(data: ShopData, query: String, tabId: String?, groupOf: Map<String, String>): List<Row> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val tab = selected(data.searchTabs, tabId)
        return data.pages.filter { it.value.kind == KIND_LIST }.flatMap { (id, p) ->
            p.items.filter { keeps(tab, it, groupOf[id].orEmpty()) && words.all { w -> matches(it, w) } }.map { Row(id, it) }
        }
    }

    private fun matches(item: Item, word: String): Boolean =
        item.title.lowercase().contains(word) || item.subtitle.lowercase().contains(word) || item.tags.any { it.lowercase().contains(word) }

    /** A price as shown: whole numbers without decimals, otherwise two, then the unit. */
    fun price(item: Item, currency: String): String {
        val n = if (item.price % 1.0 == 0.0) item.price.toLong().toString() else FleetFmt.fixed(item.price, 2)
        return listOf(n, item.unit.ifEmpty { currency }).joinToString(" ")
    }
}
