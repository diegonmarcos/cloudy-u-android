package com.diegonmarcos.cloudcalc

import com.diegonmarcos.superapp.bottomnav.NavDecl
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * build.json::ui, decoded once, for the APK and the web page (#2350). [platformDeclSource] hands over ui.bottom_nav + ui.sections (with their
 * `pages`) + ui.default_section, ui.tile_columns and ui.modes: Android from the BuildConfig app/build.gradle bakes (src/main), the web from
 * the documents build.json::web.docs names (src/wasmJsMain). This object is their only reader,
 * so no section id, page id, mode id, key, form or category is spelled anywhere in Kotlin. #868
 * the navigation is libs:bottomnav's [NavDecl]: the sections are the island, a section's pages
 * are the old "tabs". [parseNav] / [parseModes] are pure so the JVM suite runs them against this
 * repository's own build.json.
 */
/** The texts [Declarations] is built from: ui.sections and ui.modes as JSON, ui.bottom_nav as a JSON array or comma list. */
data class DeclSource(val sections: String, val bottomNav: String, val defaultSection: String, val tileColumns: Int, val modes: String)

/** The base64 blobs of the APK's BuildConfig, as text. */
@OptIn(ExperimentalEncodingApi::class)
internal fun declText(b64: String): String = Base64.decode(b64).decodeToString()

internal expect fun platformDeclSource(): DeclSource

object Declarations {
    private val source: DeclSource by lazy { platformDeclSource() }

    /** #770/#868 a top-level section (Calculator, Measure, Jev): a bottom-nav item; its pages (tabs) are the top strip. */
    data class Section(val id: String, val label: String, val icon: String)
    data class Tab(val id: String, val label: String, val icon: String, val section: String)

    /** A keypad key: [label] is drawn, [insert] is typed. AC, DEL and = are the three actions. */
    data class Key(val label: String, val insert: String) {
        val action: Action? get() = when (label) {
            "AC" -> Action.CLEAR
            "DEL" -> Action.DELETE
            "=" -> Action.EVALUATE
            else -> null
        }
    }
    enum class Action { CLEAR, DELETE, EVALUATE }

    /** A choice field's option: [value] is what the form holds (and an expression sees), [label] what the menu shows. */
    data class Option(val value: String, val label: String)
    /**
     * A form field. [type] picks its widget: text (default), date (a tappable calendar; [rangeEnd] names the field that ends a RANGE
     * started here, [calendarOpen] opens the calendar at once), toggle ("true"/"false"), choice ([options], or [optionsFrom] a
     * data source the screen resolves; [defaultFrom] a device value the default comes from).
     */
    data class Field(
        val id: String, val label: String, val default: String,
        val type: String = "text", val options: List<Option> = emptyList(), val optionsFrom: String = "",
        val defaultFrom: String = "", val rangeEnd: String = "", val calendarOpen: Boolean = false,
    )
    /** An engine output has an [expr]; one the app counts has a [calc] (and a [metric]); [labelOn]/[labelOff] follow the form's end toggle. */
    data class Output(
        val label: String, val expr: String,
        val calc: String = "", val metric: String = "", val labelOn: String = "", val labelOff: String = "",
    )
    /** #1377 a form with a [view] draws that screen (ui/ToolScreens.kt) instead of its fields and outputs. */
    data class Form(val id: String, val label: String, val fields: List<Field>, val outputs: List<Output>, val bind: Map<String, String> = emptyMap(), val view: String = "")

    /** One chip of a choice row: picking it sets eval option [key] to [value]. */
    data class Choice(val label: String, val key: String, val value: Int)
    data class CatalogSource(val kind: String, val category: String)
    data class Plot(val default: String, val xmin: Double, val xmax: Double, val steps: Int)
    /** A unit the app converts itself (Network / Data): [factor] is how many base units (bit, bit/s) one of it is. */
    data class DataUnit(val name: String, val label: String, val factorText: String)
    /** One category of a data_converter: its units in picker order and the pair it opens on. */
    data class UnitSet(val category: String, val from: String, val to: String, val units: List<DataUnit>) {
        fun unit(name: String): DataUnit? = units.firstOrNull { it.name == name }
    }
    /** The "how long to transfer" chip: a size from the [size] set over a rate from the [rate] set. */
    data class Transfer(val category: String, val size: String, val rate: String, val sizeValue: String, val sizeUnit: String, val rateValue: String, val rateUnit: String)
    /** #772 the sample rate and the calibration offset are build.json::sound's, shared by every sound mode. */
    data class Meter(val fftSize: Int, val refreshMs: Int, val aWeighting: Boolean)

    data class Mode(
        val id: String,
        val label: String,
        val tab: String,
        val kind: String,
        /** The engine's eval options, as the JSON the engine parses (libs/calc EvalOptions). */
        val options: String,
        val keys: List<List<Key>>,
        val angleChoices: List<Choice>,
        val baseChoices: List<Choice>,
        val showBases: List<Choice>,
        val forms: List<Form>,
        val categories: List<String>,
        val rates: Boolean,
        /** The currencies pinned first, shown in the matrix and kept fresh (build.json::ui.modes[currency].favourites). */
        val favourites: List<String>,
        val defaults: Map<String, String>,
        val catalog: List<CatalogSource>,
        val plot: Plot?,
        val meter: Meter?,
        val historyMax: Int,
        /** A Clock mode's `clock` object as JSON (#768); CalcClockHost hands it to libs:clock-tools (ClockConfig.parse), nothing else reads it. */
        val clock: String,
        /** The mode-row icon name (IconCatalog) and its short label; blank = the page's icon and the label. */
        val icon: String = "",
        val short: String = "",
        /** A data_converter's own units (build.json::ui.modes[].unit_sets), exact factors, no engine. */
        val unitSets: List<UnitSet> = emptyList(),
        val transfer: Transfer? = null,
        /** Search terms of a Convert mode ("term", "term|unit" or "term|unit|category"): what ConvertSearch finds besides its label, categories and units. */
        val search: List<String> = emptyList(),
        /** The mode's own `spec` object as JSON: what a Toolkit or Sensors mode reads (its group, sensor ids, limits, deep-link pages); "{}" when it declares none. */
        val spec: String = "{}",
    )

    val nav: NavDecl by lazy {
        runCatching { parseNav(source.sections, source.bottomNav, source.defaultSection) }.getOrDefault(NavDecl.EMPTY)
    }
    /** The page the first row's AI button opens (#1893: the AI page is gone; Ask Jev, the app's AI helper, is under Calc). */
    const val ASK_TAB = "ask"

    /** #1893 one node of ui.sections[home].hierarchy: a group (children) and/or a set of pages (tools, ids of ui.sections[].pages). */
    data class HNode(val id: String, val label: String, val icon: String, val pages: List<String>, val children: List<HNode>) {
        /** Every page of this node and below, in tree order. */
        fun allPages(): List<String> = pages + children.flatMap { it.allPages() }
    }

    /** #1893 icons per row on Home (ui.tile_columns, the key Cloud SuperApp's Cloud grids read). */
    val tileColumns: Int get() = source.tileColumns.coerceAtLeast(1)

    /** #1893 THE tool hierarchy (ui.sections[home].hierarchy.nodes): what Home draws and the navigation follows. */
    val hierarchy: List<HNode> by lazy { hierarchyIn(source.sections) }

    /** #1909 one entry of the Home tree: a [HomeGroup] (a heading) or a [HomeLeaf] (a tile). */
    sealed interface HomeItem { val label: String }
    data class HomeGroup(val id: String, override val label: String, val items: List<HomeItem>) : HomeItem {
        /** Every tile below this group, in tree order. */
        fun leaves(): List<HomeLeaf> = items.flatMap { if (it is HomeGroup) it.leaves() else listOf(it as HomeLeaf) }
    }
    /** A tile: [id] is the page id for a one-mode page, "page:mode" for a mode of a several-mode page; [mode] null = the page itself. */
    data class HomeLeaf(val id: String, override val label: String, val icon: String, val page: String, val mode: String?) : HomeItem

    /** #1909 the Home tree, derived from the hierarchy and the pages/modes declarations: one group per node, a page with several modes is a group of one tile per mode, no hand list. */
    val homeTree: List<HomeGroup> by lazy { homeTreeOf(hierarchy, tabs, modes) }

    fun homeTreeOf(nodes: List<HNode>, tabs: List<Tab>, modes: List<Mode>): List<HomeGroup> = nodes.map { n ->
        HomeGroup(n.id, n.label, n.pages.flatMap { pageItems(it, n, tabs, modes) } + homeTreeOf(n.children, tabs, modes))
    }

    private fun pageItems(page: String, node: HNode, tabs: List<Tab>, modes: List<Mode>): List<HomeItem> {
        val t = tabs.first { it.id == page }
        val ms = modes.filter { it.tab == page }
        fun leaf(m: Mode) = HomeLeaf("$page:${m.id}", m.label, m.icon.ifEmpty { t.icon }, page, m.id)
        return when {
            ms.size <= 1 -> listOf(HomeLeaf(page, t.label, t.icon, page, null))
            node.pages.size == 1 && t.label == node.label -> ms.map(::leaf)
            else -> listOf(HomeGroup("page_$page", t.label, ms.map(::leaf)))
        }
    }

    /** [sections] is ui.sections' JSON; the tree is the `home` section's `hierarchy.nodes`. */
    fun hierarchyIn(sections: String): List<HNode> =
        array(sections).objects().firstOrNull { it.text("id") == "home" }
            ?.obj("hierarchy")?.arr("nodes")?.objects()?.map(::hnode).orEmpty()
    private fun hnode(o: JsonObject): HNode = HNode(
        o.need("id"), o.need("label"), o.text("icon"),
        o.arr("pages").strings(),
        o.arr("children").objects().map(::hnode),
    )
    /** The bar's sections, in `ui.bottom_nav` order. */
    val sections: List<Section> by lazy { sectionsOf(nav) }
    /** Every page of every section, in declared order (what #770 called ui.tabs). */
    val tabs: List<Tab> by lazy { tabsIn(nav) }
    val modes: List<Mode> by lazy { parseModes(source.modes) }
    /** The page of the section that is NOT on the bar (Configs): the round top-right button opens it. Null when every section is on the bar.
     *  #2499 Home is off the bar too (the first row's Home opens it) and is not Configs. */
    val configsTab: Tab? get() = nav.sections.firstOrNull { it.id !in nav.bottomNav && it.id != "home" }?.let { s -> tabs.firstOrNull { it.section == s.id } }
    /** Where the app opens: the default section's first page. */
    val defaultTab: String get() = nav.default()?.pages?.firstOrNull()?.id ?: tabs.first().id

    /** #1409 an old page id (ui.sections[].pages[].redirect_from, e.g. the retired Tools) -> the page that replaced it. */
    val redirects: Map<String, String> by lazy { redirectsIn(source.sections) }
    /** [tab], or the page that replaced it. */
    fun resolve(tab: String): String = redirects[tab] ?: tab
    fun redirectsIn(sections: String): Map<String, String> = array(sections).objects().flatMap { s ->
        s.arr("pages").objects().flatMap { p -> p.arr("redirect_from").strings().map { it to p.need("id") } }
    }.toMap()

    fun modesOf(tab: String): List<Mode> = modes.filter { it.tab == tab }
    fun tabsOf(section: String): List<Tab> = tabs.filter { it.section == section }
    fun sectionOf(tab: String): String = tabs.firstOrNull { it.id == tab }?.section ?: sections.first().id
    fun mode(id: String): Mode? = modes.firstOrNull { it.id == id }

    fun sectionsOf(nav: NavDecl): List<Section> = nav.bottomSections().map { Section(it.id, it.label, it.icon) }

    fun tabsIn(nav: NavDecl): List<Tab> =
        nav.sections.flatMap { s -> s.pages.map { Tab(it.id, it.label, it.icon, s.id) } }

    /** [sections] is ui.sections' JSON, [bottomNav] ui.bottom_nav as a comma list. */
    fun parseNav(sections: String, bottomNav: String, defaultSection: String): NavDecl =
        NavDecl.parse(sections, bottomNav, defaultSection)

    fun parseModes(json: String): List<Mode> = array(json).objects().map { m ->
        Mode(
            id = m.need("id"),
            label = m.need("label"),
            tab = m.need("tab"),
            kind = m.need("kind"),
            options = (m.obj("options") ?: EMPTY).toString(),
            keys = m.arr("keys").map { row -> (row as JsonArray).map(::key) },
            angleChoices = choices(m.arr("angle_choices")),
            baseChoices = choices(m.arr("base_choices")),
            showBases = choices(m.arr("show_bases")),
            forms = m.arr("forms").objects().map { f ->
                Form(
                    f.need("id"), f.need("label"),
                    f.getValue("fields").let { it as JsonArray }.objects().map { fld ->
                        Field(
                            fld.need("id"), fld.need("label"), fld.text("default"),
                            type = fld.text("type", "text"),
                            options = fld.arr("options").objects().map { Option(it.need("value"), it.need("label")) },
                            optionsFrom = fld.text("options_from"), defaultFrom = fld.text("default_from"),
                            rangeEnd = fld.text("range_end"), calendarOpen = fld.text("calendar_open").toBoolean(),
                        )
                    },
                    f.getValue("outputs").let { it as JsonArray }.objects().map {
                        Output(it.need("label"), it.text("expr"), it.text("calc"), it.text("metric"), it.text("label_on"), it.text("label_off"))
                    },
                    f.obj("bind")?.let { b -> b.keys.associateWith { k -> b.need(k) } } ?: emptyMap(),
                    f.text("view"),
                )
            },
            categories = m.arr("categories").strings(),
            rates = m.text("rates").toBoolean(),
            favourites = m.arr("favourites").strings(),
            defaults = m.obj("default")?.let { d -> d.keys.associateWith { d.need(it) } } ?: emptyMap(),
            catalog = m.arr("catalog").objects().map { CatalogSource(it.need("kind"), it.need("category")) },
            plot = m.obj("plot")?.let {
                Plot(it.text("default"), it.number("xmin") ?: -10.0, it.number("xmax") ?: 10.0, it.number("steps")?.toInt() ?: 200)
            },
            meter = m.obj("meter")?.let {
                Meter(it.number("fft_size")?.toInt() ?: 4096, it.number("refresh_ms")?.toInt() ?: 100, it.text("a_weighting", "true").toBoolean())
            },
            historyMax = m.obj("history")?.number("max_entries")?.toInt() ?: 200,
            clock = (m.obj("clock") ?: EMPTY).toString(),
            icon = m.text("icon"),
            short = m.text("short"),
            unitSets = m.arr("unit_sets").objects().map { u ->
                UnitSet(
                    u.need("category"), u.need("from"), u.need("to"),
                    u.getValue("units").let { it as JsonArray }.objects().map { DataUnit(it.need("name"), it.need("label"), it.need("factor")) },
                )
            },
            search = m.arr("search").strings(),
            spec = (m.obj("spec") ?: EMPTY).toString(),
            transfer = m.obj("transfer")?.let { t ->
                val d = t.obj("default") ?: EMPTY
                Transfer(
                    t.need("category"), t.need("size"), t.need("rate"),
                    d.text("size", "1"), d.text("size_unit"), d.text("rate", "1"), d.text("rate_unit"),
                )
            },
        )
    }

    private fun key(v: JsonElement): Key =
        if (v is JsonObject) Key(v.need("label"), v.text("insert")) else v.asText().let { Key(it, it) }

    /** A choice object is {label, <option>: value}; the one non-label field names the option. */
    private fun choices(a: JsonArray): List<Choice> = a.objects().map { c ->
        val k = c.keys.first { it != "label" }
        Choice(c.need("label"), k, c.need(k).toInt())
    }

    private val EMPTY = JsonObject(emptyMap())

    /** [json] as an array, without the `_doc*` comment keys (app/build.gradle drops them before baking; the web documents still carry them). */
    private fun array(json: String): JsonArray = undoc(Json.parseToJsonElement(json)) as JsonArray
    private fun undoc(e: JsonElement): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.filterKeys { !it.startsWith("_doc") }.mapValues { undoc(it.value) })
        is JsonArray -> JsonArray(e.map(::undoc))
        else -> e
    }

    private fun JsonElement.asText(): String = if (this is JsonPrimitive) content else toString()
    private fun JsonObject.need(key: String): String = getValue(key).asText()
    private fun JsonObject.text(key: String, fallback: String = ""): String = this[key]?.asText() ?: fallback
    private fun JsonObject.number(key: String): Double? = this[key]?.asText()?.toDoubleOrNull()
    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray = this[key] as? JsonArray ?: JsonArray(emptyList())
    private fun JsonArray.objects(): List<JsonObject> = map { it as JsonObject }
    private fun JsonArray.strings(): List<String> = map { it.asText() }
}
